// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.pdf.mupdf

import android.graphics.Bitmap
import com.artifex.mupdf.fitz.Document
import io.github.myxomatom.lutrin.core.domain.pdf.OutlineItem
import io.github.myxomatom.lutrin.core.domain.pdf.PageSize
import io.github.myxomatom.lutrin.core.domain.pdf.PdfError
import io.github.myxomatom.lutrin.core.domain.pdf.PdfLink
import io.github.myxomatom.lutrin.core.domain.pdf.PdfMetadata
import io.github.myxomatom.lutrin.core.domain.pdf.PdfPoint
import io.github.myxomatom.lutrin.core.domain.pdf.PdfRect
import io.github.myxomatom.lutrin.core.domain.pdf.RenderOptions
import io.github.myxomatom.lutrin.core.domain.pdf.SearchOptions
import io.github.myxomatom.lutrin.core.domain.pdf.SearchPageResult
import io.github.myxomatom.lutrin.core.domain.pdf.SelectionMode
import io.github.myxomatom.lutrin.core.domain.pdf.TextSelection
import io.github.myxomatom.lutrin.core.pdf.PdfDocument
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * [PdfDocument] backed by MuPDF. All MuPDF objects are created, used and destroyed on
 * [dispatcher], a single thread owned by this document.
 *
 * @param releaseFailures receives the failures of [close], which never throws them.
 * @param permissions copy and print permissions read when the document was opened.
 * @param resources released after the document, e.g. the file descriptor of a content URI.
 */
internal class MuPdfDocument(
    private val document: Document,
    private val dispatcher: ExecutorCoroutineDispatcher,
    override val metadata: PdfMetadata,
    private val releaseFailures: ReleaseFailureReporter,
    private val permissions: DocumentPermissions = DocumentPermissions(),
    private val resources: Closeable? = null,
) : PdfDocument {
    override val canCopyText: Boolean = permissions.canCopyText

    override val canPrint: Boolean = permissions.canPrint

    override val pageCount: Int = metadata.pageCount

    private val closed = AtomicBoolean(false)

    // Accessed on the document thread only.
    private val pages = PageCache(document, pageCount)

    // Accessed on the document thread only.
    private val pageTexts = LastPageText(pages)

    override suspend fun pageSize(index: Int): PageSize = onDocumentThread {
        val bounds = pages[index].bounds.toPdfRect()
        PageSize(bounds.width, bounds.height)
    }

    override suspend fun renderPage(index: Int, target: Bitmap, region: PdfRect, scale: Float, options: RenderOptions) {
        require(target.isMutable && target.config == Bitmap.Config.ARGB_8888) {
            "Target must be a mutable ARGB_8888 bitmap"
        }
        val width = target.width
        val sink = PixelSink { pixels, top -> target.setPixels(pixels, 0, width, 0, top, width, pixels.size / width) }
        render(index, RenderSpec(region, scale, width, target.height, options), sink)
    }

    /**
     * Renders like [renderPage] into [sink], band by band (ADR 0034): the platform-free part of the
     * rendering, testable on the JVM. Every band is drawn and handed to [sink] on the document
     * thread, never on the caller's (audit A4).
     *
     * Cancelling the caller aborts the drawing at once: the abort is requested from the
     * cancellation itself, before the caller's dispatcher runs anything (audit A5a), and the
     * document thread stops within the band it is drawing.
     *
     * @param bandPixels most pixels drawn and handed to [sink] at once.
     * @throws PdfError.PageOutOfRange if [index] is not a page of the document.
     * @throws PdfError.Unreadable if the page cannot be loaded or drawn.
     * @throws PdfError.Closed if the document is closed.
     */
    internal suspend fun render(index: Int, spec: RenderSpec, sink: PixelSink, bandPixels: Int = BAND_PIXELS) {
        require(bandPixels > 0) { "A band holds at least one pixel" }
        RenderAbort().use { abort ->
            coroutineScope {
                val watcher =
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        suspendCancellableCoroutine<Unit> { waiting -> waiting.invokeOnCancellation { abort.abort() } }
                    }
                try {
                    onDocumentThread { pages[index].drawBands(spec, abort, sink, bandPixels) }
                } finally {
                    // Also aborts, harmlessly: the drawing is over, and the cookie still alive.
                    watcher.cancel()
                }
            }
        }
    }

    override suspend fun outline(): List<OutlineItem> = onDocumentThread {
        document.toOutlineItems(document.loadOutline())
    }

    override fun search(query: String, options: SearchOptions, startPage: Int): Flow<SearchPageResult> = flow {
        closed.ensureOpen()
        if (startPage !in 0 until pageCount) throw PdfError.PageOutOfRange(startPage, pageCount)
        if (query.isBlank()) return@flow
        val flags = options.toMuPdfFlags()
        var found = 0
        for (index in searchOrder(startPage, pageCount)) {
            val remaining = options.maxHits - found
            val hits = onDocumentThread {
                pages.withPageOutsideCache(index) { it.searchHits(index, query, flags, described = remaining) }
            }
            val isLimitReached = hits.size >= remaining
            emit(SearchPageResult(index, hits.take(remaining), isLimitReached))
            if (isLimitReached) break
            found += hits.size
        }
    }

    override suspend fun selectText(index: Int, start: PdfPoint, end: PdfPoint, mode: SelectionMode): TextSelection =
        onDocumentThread { pageTexts[index].select(index, start, end, mode) }

    override suspend fun isOnText(index: Int, point: PdfPoint, tolerance: Float): Boolean =
        onDocumentThread { pageTexts[index].isOnText(point, tolerance) }

    override suspend fun links(index: Int): List<PdfLink> = onDocumentThread {
        val links = pages[index].links.orEmpty()
        try {
            links.mapNotNull { document.toPdfLink(it) }
        } finally {
            links.forEach { it.destroy() }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            // Queued after any call already dispatched; the executor then stops its thread.
            // Each release step runs even if an earlier one fails.
            dispatcher.executor.execute {
                releaseFailures.reporting { pages.clear() }
                releaseFailures.reporting { document.destroy() }
                releaseFailures.reporting { resources?.close() }
            }
        } finally {
            dispatcher.close()
        }
    }

    /**
     * Runs [block] on the document thread, translating MuPDF failures into [PdfError].
     *
     * @throws PdfError.Closed if the document is or gets closed before [block] runs.
     */
    private suspend fun <T> onDocumentThread(block: () -> T): T {
        closed.ensureOpen()
        return try {
            withContext(dispatcher) {
                closed.ensureOpen()
                translatingMuPdfErrors(block)
            }
        } catch (error: CancellationException) {
            // If close() stops the thread between ensureOpen() and the dispatch, the executor
            // rejects the call and kotlinx.coroutines cancels it: report the real cause, unless
            // the caller itself was cancelled.
            if (closed.get() && currentCoroutineContext().isActive) {
                throw PdfError.Closed().apply { addSuppressed(error) }
            }
            throw error
        }
    }
}

/** Throws [PdfError.Closed] if this flag, set by `close`, is set. */
private fun AtomicBoolean.ensureOpen() {
    if (get()) throw PdfError.Closed()
}

/** Pages from [startPage] to the last one, then from the first one to the one before [startPage]. */
internal fun searchOrder(startPage: Int, pageCount: Int): List<Int> = (startPage until pageCount) + (0 until startPage)

/**
 * Permissions of a document, read once when it is opened (ADR 0020, ADR 0026): the engine reports
 * them and its callers enforce them.
 *
 * @property canCopyText whether the author lets readers copy the text.
 * @property canPrint whether the author lets readers print the document.
 */
internal data class DocumentPermissions(val canCopyText: Boolean = true, val canPrint: Boolean = true)
