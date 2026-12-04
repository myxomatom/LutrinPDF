// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.pdf.mupdf

import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.Rect
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.myxomatom.lutrin.core.domain.pdf.PdfRect
import io.github.myxomatom.lutrin.core.domain.pdf.RenderOptions
import io.github.myxomatom.lutrin.core.domain.settings.DocumentColorMode
import io.github.myxomatom.lutrin.core.pdf.DocumentSource
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Rendering band by band (audit A2 and A4, ADR 0034): never the whole target twice in memory, the
 * same pixels as a single pass, and every pixel written on the document thread.
 */
class MuPdfBandRenderingTest {
    @Before
    fun requireHostEngine() = assumeHostEngine()

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `renders a page in bands identical to a single pass`() = runTest {
        openTestPdf("pdfs/mixed_page_sizes.pdf").use { document ->
            for (index in 0 until document.pageCount) {
                val size = document.pageSize(index)
                val page = PdfRect(0f, 0f, size.width, size.height)
                val width = (size.width * SCALE).toInt()
                val height = (size.height * SCALE).toInt()
                for (mode in listOf(DocumentColorMode.NORMAL, DocumentColorMode.NIGHT)) {
                    val spec = RenderSpec(page, SCALE, width, height, RenderOptions(mode))

                    val single = document.renderPixels(index, spec, bandPixels = Int.MAX_VALUE)
                    val banded = document.renderPixels(index, spec, bandPixels = width * ODD_BAND_ROWS)

                    assertWithMessage("page $index, $mode").that(banded.contentEquals(single)).isTrue()
                }
            }
        }
    }

    @Test
    fun `a band boundary inside a glyph is seamless`() = runTest {
        openTestPdf("pdfs/simple_1page.pdf").use { document ->
            // The title at four times its size: one-row bands cut every glyph many times over.
            val spec = RenderSpec(PdfRect(60f, 60f, 400f, 110f), 4f, 1360, 200)

            val single = document.renderPixels(0, spec, bandPixels = Int.MAX_VALUE)
            val banded = document.renderPixels(0, spec, bandPixels = spec.width)

            assertThat(single.any { it != WHITE }).isTrue()
            assertThat(banded.contentEquals(single)).isTrue()
        }
    }

    @Test
    fun `a very tall page is drawn without ever holding more than a band`() = runTest {
        // 595 × 6 000 pt at 1 440 px wide: 1 440 × 14 521 px, 84 MB as one array (audit A2).
        val document = engine().open(DocumentSource.FromFile(tallPagePdf())).getOrThrow() as MuPdfDocument
        document.use {
            val spec = RenderSpec(PdfRect(0f, 0f, TALL_WIDTH, TALL_HEIGHT), TALL_SCALE, 1440, 14521)
            val sink = RecordingSink()

            document.render(0, spec, sink)

            assertThat(sink.writes.maxOf { it.size }).isAtMost(BAND_PIXELS)
            assertThat(sink.writes.sumOf { it.size }).isEqualTo(spec.width * spec.height)
            assertThat(sink.writes.map { it.top }).isInStrictOrder()
        }
    }

    @Test
    fun `writes the pixels on the document thread, never on the calling thread`() = runTest {
        openTestPdf("pdfs/simple_1page.pdf").use { document ->
            val caller = Thread.currentThread()
            val sink = RecordingSink()

            document.render(0, RenderSpec(wholePage, 2f, 1190, 1684), sink)

            assertThat(sink.writes).isNotEmpty()
            assertThat(sink.writes.map { it.thread }).doesNotContain(caller)
            assertThat(sink.writes.all { it.thread.name.startsWith("lutrin-pdf-") }).isTrue()
        }
    }

    /** A one-page PDF of [TALL_WIDTH] × [TALL_HEIGHT] points, with ink from top to bottom. */
    private fun tallPagePdf() = folder.newFile("tall_page.pdf").also { file ->
        val pdf = PDFDocument()
        try {
            val contents = "0 g 50 50 495 5900 re f 1 g 100 100 395 5800 re f"
            val page = pdf.addPage(Rect(0f, 0f, TALL_WIDTH, TALL_HEIGHT), 0, pdf.newDictionary(), contents)
            pdf.insertPage(-1, page)
            pdf.save(file.absolutePath, "")
        } finally {
            pdf.destroy()
        }
    }

    private companion object {
        const val WHITE = -1 // 0xFFFFFFFF
        const val SCALE = 1.5f

        /** Rows of a band in the identity test: odd, so that bands never line up with anything. */
        const val ODD_BAND_ROWS = 37
        const val TALL_WIDTH = 595f
        const val TALL_HEIGHT = 6000f
        const val TALL_SCALE = 1440f / TALL_WIDTH
    }
}
