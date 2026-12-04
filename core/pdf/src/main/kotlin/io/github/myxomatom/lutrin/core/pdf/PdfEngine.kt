// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.pdf

import android.graphics.Bitmap
import android.net.Uri
import io.github.myxomatom.lutrin.core.domain.memory.MemoryPressure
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
import io.github.myxomatom.lutrin.core.domain.settings.DocumentColorMode
import java.io.Closeable
import java.io.File
import kotlinx.coroutines.flow.Flow

/**
 * Opens PDF documents. The only entry point to the PDF engine (ADR 0001): no MuPDF type is
 * visible outside `core:pdf`.
 */
interface PdfEngine {
    /**
     * Opens a document.
     *
     * @param source where to read the document from.
     * @param password user password of an encrypted document; kept in memory only for this call.
     * @return the open document, to be closed by the caller; or a failure holding a [PdfError]:
     *   [PdfError.PasswordRequired], [PdfError.IncorrectPassword], [PdfError.UnsupportedFormat],
     *   [PdfError.Unreadable] or [PdfError.NotAccessible].
     */
    suspend fun open(source: DocumentSource, password: String? = null): Result<PdfDocument>

    /**
     * Gives memory back to the system (audit A3, ADR 0034): empties part or all of the engine's
     * cache of decoded images, fonts and glyphs, which the next renderings rebuild as needed. Open
     * documents stay usable. Does nothing before the first document is opened.
     *
     * Safe to call from any thread, while documents are drawn: the cache is shared by every
     * document and guarded by the engine's own locks, and what a drawing in progress uses is kept.
     * It may take a few milliseconds: call it off the main thread.
     */
    fun trimMemory(pressure: MemoryPressure)
}

/** Where a document is read from. */
sealed interface DocumentSource {
    /**
     * A file the app can read directly (for example in its cache).
     *
     * @property file the PDF file.
     */
    data class FromFile(val file: File) : DocumentSource

    /**
     * A document granted through the Storage Access Framework or an incoming intent.
     *
     * @property uri `content://` (or `file://`) URI of the document.
     */
    data class FromUri(val uri: Uri) : DocumentSource

    /**
     * A document already in memory.
     *
     * @property bytes content of the PDF file.
     */
    class FromBytes(val bytes: ByteArray) : DocumentSource
}

/**
 * An open PDF document. Every function is safe to call from any thread or coroutine: calls are
 * serialised on a thread dedicated to the document. Functions taking a page index throw
 * [PdfError.PageOutOfRange] when it is outside `0 until pageCount`, and every function throws
 * [PdfError.Closed] after [close].
 *
 * A document that opens may still hold pages that cannot be loaded: a damaged page, a page
 * missing from a page tree whose `/Count` claims more pages than it has, or native memory
 * exhausted while loading it. Every function taking a page index ([pageSize], [renderPage],
 * [selectText], [isOnText], [links]) then throws [PdfError.Unreadable] for that page, and the
 * document stays usable: the other pages can still be read, and [close] releases it normally.
 * Callers must expect it (`SPEC.md` §3, ADR 0031).
 */
interface PdfDocument : Closeable {
    /** Number of pages, at least 1. */
    val pageCount: Int

    /** Document properties (F16). */
    val metadata: PdfMetadata

    /**
     * Whether the document lets its readers copy its text (F08): `false` when its author
     * restricted copying through the permissions of an encrypted document (a document opened
     * with its owner password has every permission). The engine only reports the permission;
     * enforcing it is the caller's decision (ADR 0020).
     */
    val canCopyText: Boolean

    /**
     * Whether the document lets its readers print it (F15): `false` when its author restricted
     * printing through the permissions of an encrypted document (a document opened with its owner
     * password has every permission). Like [canCopyText], the engine only reports the permission;
     * enforcing it is the caller's decision (ADR 0026).
     */
    val canPrint: Boolean

    /**
     * Size of the page at [index], rotation applied, in points.
     *
     * @throws PdfError.Unreadable if the page cannot be loaded.
     */
    suspend fun pageSize(index: Int): PageSize

    /**
     * Draws part of a page into [target] (F02). The top-left pixel of [target] shows the point
     * ([region] left, top) of the page, and one point covers [scale] pixels; whatever falls
     * outside [target] is not drawn. Cancelling the calling coroutine aborts the rendering.
     *
     * [target] is written on the engine's own thread, band by band (ADR 0034): the caller must not
     * read, recycle or reuse it before this function returns. The engine never holds a second copy
     * of the whole target, so a very large [target] costs its own size and a few megabytes more.
     *
     * @param target mutable [Bitmap.Config.ARGB_8888] bitmap receiving the pixels.
     * @param region area of the page to draw, in page coordinates.
     * @param scale pixels per point (1 = 72 dpi).
     * @param options how to draw the page (ADR 0028): its colours, original by default. Night
     *   inverts the lightness, keeping hues, then maps the result onto the night paper and ink;
     *   sepia filters the colours onto its paper and ink ([DocumentColorMode]).
     * @throws PdfError.Unreadable if the page cannot be loaded or drawn; [target] may then hold
     *   the bands drawn before the failure.
     * @throws OutOfMemoryError if the Java heap has no room left for a band: the caller may empty
     *   its caches and try again later.
     */
    suspend fun renderPage(
        index: Int,
        target: Bitmap,
        region: PdfRect,
        scale: Float,
        options: RenderOptions = RenderOptions.ORIGINAL,
    )

    /**
     * Table of contents (F06); empty when the document has none. Entries whose destination
     * does not resolve keep their title, with a `null` destination.
     */
    suspend fun outline(): List<OutlineItem>

    /**
     * Searches the whole document, page by page (F07), from [startPage] to the last page, then
     * from the first page back to the one before [startPage]: the first results are the ones
     * after the page the reader shows. The flow is cold and stops at the first cancellation. It
     * emits one [SearchPageResult] per page searched, even without any occurrence, so that the
     * caller can follow the progress; it ends after every page is searched or once
     * [SearchOptions.maxHits] occurrences are found. A blank [query] emits nothing. Pages are
     * searched without evicting the pages kept for rendering.
     *
     * @param startPage zero-based page searched first.
     * @throws PdfError.Closed from the flow if the document is closed, even for a blank query.
     * @throws PdfError.PageOutOfRange from the flow if [startPage] is not a page of the document.
     */
    fun search(query: String, options: SearchOptions = SearchOptions(), startPage: Int = 0): Flow<SearchPageResult>

    /**
     * Selects the text of the page at [index] between two points (F08), for example where a
     * finger pressed and where it was released, or the two handles of a selection. The order
     * of the points does not matter; each one is first moved to the nearest character, so a
     * point beside the text still selects up to the edge of the closest line.
     *
     * @param start one end of the selection, in page coordinates.
     * @param end the other end; equal to [start] for a long press.
     * @param mode how the selection grows: [SelectionMode.Words] selects the whole word under a
     *   long press; [SelectionMode.Characters] gives an empty selection when both points are equal.
     * @return the selection, empty when the page has no text layer (scanned page). Its
     *   [TextSelection.start] and [TextSelection.end] place the handles, in reading order.
     * @throws PdfError.Unreadable if the page cannot be loaded.
     */
    suspend fun selectText(
        index: Int,
        start: PdfPoint,
        end: PdfPoint,
        mode: SelectionMode = SelectionMode.Characters,
    ): TextSelection

    /**
     * Whether [point] of the page at [index] lies on a line of text, or within [tolerance] of
     * one: `false` in a margin, between paragraphs, on an image or on a page without text layer.
     * Lets the reader ignore a long press outside the text, which [selectText] would otherwise
     * move to the nearest line.
     *
     * @param tolerance largest distance, in page points, from the box of a line (first to last
     *   character, line height) at which the point still counts: the reader turns the slop of a
     *   finger, in pixels, into points (ADR 0024). 0 (the default) is the exact box.
     * @throws PdfError.Unreadable if the page cannot be loaded.
     */
    suspend fun isOnText(index: Int, point: PdfPoint, tolerance: Float = 0f): Boolean

    /**
     * Links of the page at [index] (F09), in document order. Internal links whose destination
     * does not resolve are left out; external ones keep their URI as written, whatever its
     * scheme (ADR 0020).
     *
     * @throws PdfError.Unreadable if the page cannot be loaded.
     */
    suspend fun links(index: Int): List<PdfLink>
}
