// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.pdf.mupdf

import com.artifex.mupdf.fitz.ColorSpace
import com.artifex.mupdf.fitz.Cookie
import com.artifex.mupdf.fitz.DisplayList
import com.artifex.mupdf.fitz.DisplayListDevice
import com.artifex.mupdf.fitz.DrawDevice
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.Page
import com.artifex.mupdf.fitz.Pixmap
import com.artifex.mupdf.fitz.Rect
import io.github.myxomatom.lutrin.core.domain.pdf.AffineTransform
import io.github.myxomatom.lutrin.core.domain.pdf.PageSize
import io.github.myxomatom.lutrin.core.domain.pdf.PdfRect
import io.github.myxomatom.lutrin.core.domain.pdf.RenderOptions
import io.github.myxomatom.lutrin.core.domain.settings.DocumentColorMode
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/** White opaque value for every byte of a BGRA pixmap. */
private const val OPAQUE_WHITE = 0xFF

/** The red, green and blue bytes of an ARGB colour, as `Pixmap.tint` expects them. */
private const val RGB_MASK = 0xFFFFFF

/**
 * Most pixels drawn at once (ADR 0034): 1 Mi pixels, that is 4 MiB in the native band and 4 MiB in
 * its copy on the Java heap, whatever the size of the target. A page shown on a phone takes two to
 * four bands; a page as tall as a roll, as many as it needs, without ever holding it whole twice.
 */
internal const val BAND_PIXELS = 1 shl 20

/**
 * What to render: the pixel ([0], [0]) shows the point ([region] left, top) of the page, one
 * point covers [scale] pixels, and the result is [width] × [height] pixels, drawn with [options]
 * (ADR 0028). With a rotation ([RenderOptions.rotation], F27), [region] is in the display space of
 * the turned page (ADR 0032).
 */
internal data class RenderSpec(
    val region: PdfRect,
    val scale: Float,
    val width: Int,
    val height: Int,
    val options: RenderOptions = RenderOptions.ORIGINAL,
) {
    init {
        require(width > 0 && height > 0 && scale > 0f) { "Invalid render size ${width}x$height at scale $scale" }
    }
}

/**
 * Receives a rendering band by band (ADR 0034), on the document thread: for the reader, the
 * [android.graphics.Bitmap] being drawn; in the JVM tests, an array.
 */
internal fun interface PixelSink {
    /**
     * Writes one band: [pixels] are ARGB colours, row by row, as wide as the rendering, and go to
     * the rows from [top] down. The array is not kept by the caller after this call.
     */
    fun write(pixels: IntArray, top: Int)
}

/**
 * Lets the caller's thread stop a drawing under way on the document thread: [abort] stops MuPDF
 * inside the current band (through its [Cookie]) and the remaining bands are skipped.
 *
 * The [Cookie] is the one MuPDF object deliberately created and destroyed on the caller's thread
 * rather than on the document thread (ADR 0007): a plain native counter block, tied to no
 * document, that MuPDF designed to be shared between threads. [close] destroys it, once the
 * drawing is over.
 */
internal class RenderAbort : Closeable {
    /** Passed to MuPDF, which checks it while drawing. */
    val cookie: Cookie = Cookie()

    private val aborted = AtomicBoolean(false)

    /** Whether [abort] was called. */
    val isAborted: Boolean get() = aborted.get()

    /** Stops the drawing as soon as possible; safe from any thread, and more than once. */
    fun abort() {
        aborted.set(true)
        cookie.abort()
    }

    override fun close() = cookie.destroy()
}

/**
 * Draws this page band by band into [sink] (ADR 0034): never more than [bandPixels] pixels at once,
 * neither in native memory nor on the Java heap. A rendering that fits in one band is drawn
 * straight from the page; a taller one is first recorded as a display list, so that each band
 * replays the drawing operations without reading the page again. Must run on the thread of the
 * page's document. Returns early, with the sink partly written, once [abort] is aborted.
 *
 * @throws RuntimeException from MuPDF if the page cannot be drawn; the sink may then have received
 *   the first bands.
 */
internal fun Page.drawBands(spec: RenderSpec, abort: RenderAbort, sink: PixelSink, bandPixels: Int = BAND_PIXELS) {
    val rows = (bandPixels / spec.width).coerceIn(1, spec.height)
    val transform = with(spec.transform(bounds.let { PageSize(it.x1 - it.x0, it.y1 - it.y0) })) {
        Matrix(a, b, c, d, e, f)
    }
    if (rows == spec.height) {
        drawBand(spec, 0, rows, sink) { device -> run(device, transform, abort.cookie) }
        return
    }
    val list = recordDisplayList(abort.cookie)
    try {
        var top = 0
        while (top < spec.height && !abort.isAborted) {
            val height = minOf(rows, spec.height - top)
            val scissor = Rect(0f, top.toFloat(), spec.width.toFloat(), (top + height).toFloat())
            drawBand(spec, top, height, sink) { device -> list.run(device, transform, scissor, abort.cookie) }
            top += height
        }
    } finally {
        list.destroy()
    }
}

/** Records the drawing operations of this page, once, in page space. */
private fun Page.recordDisplayList(cookie: Cookie): DisplayList {
    val list = DisplayList(bounds)
    return releasingOnFailure(release = list::destroy) {
        val device = DisplayListDevice(list)
        try {
            run(device, Matrix.Identity(), cookie)
            device.close()
        } finally {
            device.destroy()
        }
        list
    }
}

/**
 * Draws the rows [top] to [top] + [height] of the rendering with [draw], applies the colours of
 * the spec, and hands the band to [sink]. The pixmap starts at row [top] of the device space, so
 * that [draw] uses the transform of the whole rendering.
 */
private inline fun drawBand(spec: RenderSpec, top: Int, height: Int, sink: PixelSink, draw: (DrawDevice) -> Unit) {
    // BGRA bytes read as little-endian ints are exactly Android's ARGB_8888 colour ints.
    val pixmap = Pixmap(ColorSpace.DeviceBGR, 0, top, spec.width, height, true)
    try {
        pixmap.clear(OPAQUE_WHITE)
        val device = DrawDevice(pixmap)
        try {
            draw(device)
            device.close()
        } finally {
            device.destroy()
        }
        pixmap.applyColors(spec.options.colorMode)
        sink.write(pixmap.pixels, top)
    } finally {
        pixmap.destroy()
    }
}

/**
 * The matrix that draws the page of size [page] for this spec: the rotation of the display first
 * (from page space to display space, [io.github.myxomatom.lutrin.core.domain.pdf.PageRotation]),
 * then the shift to [RenderSpec.region] and the scale. MuPDF draws the page through it in one
 * pass, so a turned page costs no more than a straight one (ADR 0032).
 */
internal fun RenderSpec.transform(page: PageSize): AffineTransform {
    val turn = options.rotation.transform(page)
    return AffineTransform(
        a = turn.a * scale,
        b = turn.b * scale,
        c = turn.c * scale,
        d = turn.d * scale,
        e = (turn.e - region.left) * scale,
        f = (turn.f - region.top) * scale,
    )
}

/**
 * Applies the colours of [mode] to the drawn page, in place (F13, ADR 0028): two passes over the
 * pixels at most, never a second drawing of the page.
 * - Night inverts the lightness and keeps the hues (images stay recognisable, without turning to
 *   negatives), then maps black onto the night paper and white onto the night ink.
 * - Sepia maps black onto the sepia ink and white onto the sepia paper, each channel linearly: a
 *   plain colour filter.
 */
private fun Pixmap.applyColors(mode: DocumentColorMode) {
    when (mode) {
        DocumentColorMode.NORMAL -> Unit

        DocumentColorMode.NIGHT -> {
            invertLuminance()
            tint(mode.paper and RGB_MASK, mode.ink and RGB_MASK)
        }

        DocumentColorMode.SEPIA -> tint(mode.ink and RGB_MASK, mode.paper and RGB_MASK)
    }
}
