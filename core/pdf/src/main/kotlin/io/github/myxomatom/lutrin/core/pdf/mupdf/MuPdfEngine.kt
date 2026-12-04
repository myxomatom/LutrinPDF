// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.pdf.mupdf

import android.net.Uri
import android.os.ParcelFileDescriptor
import com.artifex.mupdf.fitz.Context
import com.artifex.mupdf.fitz.Document
import io.github.myxomatom.lutrin.core.domain.memory.MemoryPressure
import io.github.myxomatom.lutrin.core.domain.pdf.PdfError
import io.github.myxomatom.lutrin.core.domain.pdf.PdfMetadata
import io.github.myxomatom.lutrin.core.pdf.DocumentSource
import io.github.myxomatom.lutrin.core.pdf.PdfDocument
import io.github.myxomatom.lutrin.core.pdf.PdfEngine
import java.io.Closeable
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import javax.inject.Inject
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.withContext

/** Share of MuPDF's store kept under moderate memory pressure, in percent of its current size. */
private const val MODERATE_STORE_PERCENT = 50

/** MIME type passed to MuPDF to pick its PDF handler for in-memory and stream sources. */
private const val PDF_MIME_TYPE = "application/pdf"

/** Opens the file descriptor of a content URI; abstracted so that the engine is testable. */
internal fun interface ContentOpener {
    /**
     * Opens [uri] for reading.
     *
     * @throws java.io.FileNotFoundException if the document no longer exists.
     * @throws SecurityException if the read permission was revoked.
     */
    fun open(uri: Uri): ParcelFileDescriptor
}

/**
 * [PdfEngine] backed by MuPDF (ADR 0001).
 *
 * @param releaseFailures receives the failures of closing a document, which never crash the app.
 */
internal class MuPdfEngine @Inject constructor(
    private val contentOpener: ContentOpener,
    private val dispatchers: DocumentDispatcherFactory,
    private val releaseFailures: ReleaseFailureReporter,
) : PdfEngine {
    /**
     * Loads MuPDF's native library, on the first document only: creating the engine stays cheap,
     * so that the app can hand it to its memory callbacks at startup (ADR 0034). MuPDF warnings
     * may quote document data: they never reach the system log.
     */
    private val nativeLibrary = lazy { Context.setLog(SilentLog) }

    /**
     * Shrinks MuPDF's store, shared by every document and guarded by MuPDF's own locks: safe on any
     * thread, while documents are drawn (a resource in use is never evicted). The JNI layer gives
     * the calling thread its own MuPDF context. Before the first document, the library is not even
     * loaded, and there is nothing to free.
     */
    override fun trimMemory(pressure: MemoryPressure) {
        if (!nativeLibrary.isInitialized()) return
        when (pressure) {
            MemoryPressure.MODERATE -> Context.shrinkStore(MODERATE_STORE_PERCENT)
            MemoryPressure.CRITICAL -> Context.emptyStore()
        }
    }

    override suspend fun open(source: DocumentSource, password: String?): Result<PdfDocument> {
        nativeLibrary.value
        val dispatcher = dispatchers.create()
        // Set on the document thread as soon as the document exists: if the caller is cancelled
        // while or right after it is built, withContext throws and drops its result, so this
        // reference is the only way to release the native document and its file descriptor.
        var opened: PdfDocument? = null
        return try {
            val document =
                releasingOnFailure(release = { (opened ?: dispatcher).close() }) {
                    withContext(dispatcher) { openOnDocumentThread(source, password, dispatcher).also { opened = it } }
                }
            Result.success(document)
        } catch (error: PdfError) {
            Result.failure(error)
        }
    }

    private fun openOnDocumentThread(
        source: DocumentSource,
        password: String?,
        dispatcher: ExecutorCoroutineDispatcher,
    ): PdfDocument {
        val (document, resources) = load(source)
        return releasingOnFailure(release = { releaseNative(document, resources) }) {
            val metadata = translatingMuPdfErrors { prepare(document, password) }
            val permissions =
                translatingMuPdfErrors {
                    DocumentPermissions(
                        canCopyText = document.hasPermission(Document.PERMISSION_COPY),
                        canPrint = document.hasPermission(Document.PERMISSION_PRINT),
                    )
                }
            MuPdfDocument(document, dispatcher, metadata, releaseFailures, permissions, resources)
        }
    }

    private fun releaseNative(document: Document, resources: Closeable?) {
        try {
            document.destroy()
        } finally {
            resources?.close()
        }
    }

    /** Unlocks the document, turns JavaScript off and reads its metadata. */
    private fun prepare(document: Document, password: String?): PdfMetadata {
        unlock(document, password)
        // PDF JavaScript is never run (AGENTS.md §9). asPDF() returns a wrapper holding its own
        // native reference to the document: destroy it here, on the document thread, or it would
        // keep the document and its file open until the garbage collector finalises it.
        document.asPDF()?.let { pdf ->
            try {
                pdf.disableJs()
            } finally {
                pdf.destroy()
            }
        }
        val pageCount = document.countPages()
        if (pageCount < 1) throw PdfError.Unreadable()
        return document.readMetadata(pageCount)
    }

    private fun load(source: DocumentSource): Pair<Document, Closeable?> = when (source) {
        is DocumentSource.FromFile -> {
            if (!source.file.canRead()) throw PdfError.NotAccessible()
            checkHeader(readSafely { source.file.inputStream().use { it.readUpTo(PDF_HEADER_SEARCH_LENGTH) } })
            translatingMuPdfErrors { Document.openDocument(source.file.absolutePath) } to null
        }

        is DocumentSource.FromBytes -> {
            checkHeader(source.bytes)
            translatingMuPdfErrors { Document.openDocument(source.bytes, PDF_MIME_TYPE) } to null
        }

        is DocumentSource.FromUri -> loadUri(source.uri)
    }

    private fun loadUri(uri: Uri): Pair<Document, Closeable?> {
        val descriptor = readSafely { contentOpener.open(uri) }
        return releasingOnFailure(release = descriptor::close) {
            val channel = FileInputStream(descriptor.fileDescriptor).channel
            val start = ByteBuffer.allocate(PDF_HEADER_SEARCH_LENGTH)
            readSafely { channel.read(start, 0) }
            checkHeader(start.array().copyOf(start.position()))
            val document =
                translatingMuPdfErrors { Document.openDocument(ChannelSeekableInputStream(channel), PDF_MIME_TYPE) }
            document to descriptor
        }
    }

    private fun checkHeader(start: ByteArray) {
        if (!hasPdfHeader(start)) throw PdfError.UnsupportedFormat()
    }

    private fun unlock(document: Document, password: String?) {
        if (!document.needsPassword()) return
        if (password == null) throw PdfError.PasswordRequired()
        if (!document.authenticatePassword(password)) throw PdfError.IncorrectPassword()
    }

    /** Turns I/O and permission failures into [PdfError.NotAccessible]. */
    private inline fun <T> readSafely(block: () -> T): T = try {
        block()
    } catch (error: IOException) {
        throw PdfError.NotAccessible(error)
    } catch (error: SecurityException) {
        throw PdfError.NotAccessible(error)
    }
}

/** Discards MuPDF's diagnostic output (`AGENTS.md` §1.8). */
private object SilentLog : Context.Log {
    override fun error(message: String?) = Unit

    override fun warning(message: String?) = Unit
}
