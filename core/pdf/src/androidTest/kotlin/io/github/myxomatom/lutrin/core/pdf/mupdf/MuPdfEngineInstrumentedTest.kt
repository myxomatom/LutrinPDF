// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.pdf.mupdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.Rect
import com.google.common.truth.Truth.assertThat
import io.github.myxomatom.lutrin.core.domain.pdf.PageRotation
import io.github.myxomatom.lutrin.core.domain.pdf.PdfDestination
import io.github.myxomatom.lutrin.core.domain.pdf.PdfError
import io.github.myxomatom.lutrin.core.domain.pdf.PdfLink
import io.github.myxomatom.lutrin.core.domain.pdf.PdfPoint
import io.github.myxomatom.lutrin.core.domain.pdf.PdfRect
import io.github.myxomatom.lutrin.core.domain.pdf.RenderOptions
import io.github.myxomatom.lutrin.core.domain.pdf.SearchOptions
import io.github.myxomatom.lutrin.core.domain.pdf.SelectionMode
import io.github.myxomatom.lutrin.core.domain.settings.DocumentColorMode
import io.github.myxomatom.lutrin.core.pdf.DocumentSource
import io.github.myxomatom.lutrin.core.pdf.PdfDocument
import io.github.myxomatom.lutrin.core.testing.TestFiles
import java.io.File
import java.io.FileNotFoundException
import java.time.Instant
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The real native library on a device: every PDF of the test set (`SPEC.md` §9), content URIs
 * and rendering into an Android [Bitmap].
 */
@RunWith(AndroidJUnit4::class)
class MuPdfEngineInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val targetContext: Context = instrumentation.targetContext

    private val engine =
        MuPdfEngine(
            contentOpener = { uri ->
                targetContext.contentResolver.openFileDescriptor(uri, "r") ?: throw FileNotFoundException()
            },
            dispatchers = SingleThreadDocumentDispatcherFactory(),
            releaseFailures = LogReleaseFailureReporter(),
        )

    /** Copies a test asset (packaged in the test APK) into the app cache. */
    private fun copyAsset(path: String): File = File(targetContext.cacheDir, path.substringAfterLast('/')).apply {
        instrumentation.context.assets.open(path).use { input -> outputStream().use { input.copyTo(it) } }
    }

    @Test
    fun opensEveryValidPdf() = runTest {
        val expected =
            mapOf(
                TestFiles.Pdf.SIMPLE to 1,
                TestFiles.Pdf.LARGE to 600,
                TestFiles.Pdf.NESTED_OUTLINE to 6,
                TestFiles.Pdf.LINKS to 4,
                TestFiles.Pdf.FORM to 1,
                TestFiles.Pdf.SCANNED to 2,
                TestFiles.Pdf.MIXED_PAGE_SIZES to 5,
                TestFiles.Pdf.NON_LATIN to 1,
                TestFiles.Pdf.TEXT_SELECTION to 1,
                TestFiles.Pdf.MANY_HITS to 1,
                TestFiles.Pdf.ROTATED_DESTINATIONS to 3,
                TestFiles.Pdf.CORRUPTED_TRUNCATED to 1,
            )
        expected.forEach { (path, pages) ->
            engine.open(DocumentSource.FromFile(copyAsset(path))).getOrThrow().use {
                assertThat(it.pageCount).isEqualTo(pages)
            }
        }
    }

    @Test
    fun readsThePropertiesOfTheDocument() = runTest {
        engine.open(DocumentSource.FromFile(copyAsset(TestFiles.Pdf.MIXED_PAGE_SIZES))).getOrThrow().use { document ->
            with(document.metadata) {
                assertThat(title).isEqualTo("mixed_page_sizes.pdf")
                assertThat(author).isEqualTo("Lutrin test suite")
                assertThat(pageCount).isEqualTo(5)
                assertThat(format).isEqualTo("PDF 1.7")
                assertThat(creationDate).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"))
                assertThat(modificationDate).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"))
                assertThat(isEncrypted).isFalse()
            }
        }
    }

    @Test
    fun readsThePropertiesOfAnEncryptedDocumentOpenedWithItsPassword() = runTest {
        val source = DocumentSource.FromFile(copyAsset(TestFiles.Pdf.ENCRYPTED))
        engine.open(source, password = TestFiles.Pdf.ENCRYPTED_PASSWORD).getOrThrow().use { document ->
            assertThat(document.metadata.isEncrypted).isTrue()
            assertThat(document.metadata.format).startsWith("PDF")
            assertThat(document.metadata.pageCount).isEqualTo(document.pageCount)
        }
    }

    @Test
    fun reportsInvalidFilesWithoutCrashing() = runTest {
        suspend fun errorOf(path: String) = engine.open(DocumentSource.FromFile(copyAsset(path)))

        assertThat(
            errorOf(TestFiles.Pdf.CORRUPTED_GARBAGE).exceptionOrNull(),
        ).isInstanceOf(PdfError.Unreadable::class.java)
        assertThat(
            errorOf(TestFiles.Pdf.NOT_A_PDF).exceptionOrNull(),
        ).isInstanceOf(PdfError.UnsupportedFormat::class.java)
        assertThat(
            errorOf(TestFiles.Pdf.ENCRYPTED).exceptionOrNull(),
        ).isInstanceOf(PdfError.PasswordRequired::class.java)
    }

    @Test
    fun opensAnEncryptedPdfThroughAUri() = runTest {
        val uri = Uri.fromFile(copyAsset(TestFiles.Pdf.ENCRYPTED))

        engine.open(DocumentSource.FromUri(uri), TestFiles.Pdf.ENCRYPTED_PASSWORD).getOrThrow().use { document ->
            assertThat(document.metadata.isEncrypted).isTrue()
            assertThat(document.search("chiffré").toList()).isNotEmpty()
        }
    }

    /** Encrypted test documents → their user password (F10, ADR 0017). */
    private val userPasswords =
        mapOf(
            TestFiles.Pdf.ENCRYPTED_RC4 to TestFiles.Pdf.ENCRYPTED_RC4_PASSWORD,
            TestFiles.Pdf.ENCRYPTED_AES_128 to TestFiles.Pdf.ENCRYPTED_AES_128_PASSWORD,
            TestFiles.Pdf.ENCRYPTED to TestFiles.Pdf.ENCRYPTED_PASSWORD,
        )

    @Test
    fun asksForThePasswordOfEveryEncryptionMethod() = runTest {
        userPasswords.keys.forEach { path ->
            val uri = Uri.fromFile(copyAsset(path))

            assertThat(
                engine.open(DocumentSource.FromUri(uri)).exceptionOrNull(),
            ).isInstanceOf(PdfError.PasswordRequired::class.java)
        }
    }

    @Test
    fun refusesAWrongPasswordForEveryEncryptionMethod() = runTest {
        userPasswords.forEach { (path, password) ->
            val uri = Uri.fromFile(copyAsset(path))

            assertThat(
                engine.open(DocumentSource.FromUri(uri), password.uppercase()).exceptionOrNull(),
            ).isInstanceOf(PdfError.IncorrectPassword::class.java)
        }
    }

    @Test
    fun opensEveryEncryptionMethodWithItsPassword() = runTest {
        userPasswords.forEach { (path, password) ->
            val uri = Uri.fromFile(copyAsset(path))

            engine.open(DocumentSource.FromUri(uri), password).getOrThrow().use { document ->
                assertThat(document.metadata.isEncrypted).isTrue()
                assertThat(document.allText()).contains(password)
            }
        }
    }

    @Test
    fun opensADocumentRestrictedByItsOwnerOnlyWithoutAPassword() = runTest {
        val uri = Uri.fromFile(copyAsset(TestFiles.Pdf.OWNER_PASSWORD_ONLY))

        engine.open(DocumentSource.FromUri(uri)).getOrThrow().use { document ->
            assertThat(document.metadata.isEncrypted).isTrue()
            assertThat(document.pageCount).isEqualTo(1)
            // Its author restricted copying (ADR 0020): reported, not enforced, by the engine.
            assertThat(document.canCopyText).isFalse()
            // Printing too (ADR 0026): its permissions allow accessibility only.
            assertThat(document.canPrint).isFalse()
            assertThat(document.allText()).contains("Document restreint")
        }
    }

    @Test
    fun allowsCopyingTheTextOfAnUnrestrictedDocument() = runTest {
        open(TestFiles.Pdf.SIMPLE).use { assertThat(it.canCopyText).isTrue() }
    }

    @Test
    fun allowsPrintingAnUnrestrictedDocument() = runTest {
        open(TestFiles.Pdf.SIMPLE).use { assertThat(it.canPrint).isTrue() }
    }

    @Test
    fun readsOutlineDestinationsWithTheirPosition() = runTest {
        open(TestFiles.Pdf.LINKS).use { document ->
            val (middle, external) = document.outline()

            assertThat(middle.destination?.pageIndex).isEqualTo(3)
            assertThat(middle.destination?.y).isWithin(1f).of(MIDDLE_OF_PAGE)
            assertThat(external.destination).isNull()
            assertThat(external.uri).isEqualTo("https://example.org/sommaire")
        }
        open(TestFiles.Pdf.LARGE).use { document ->
            val outline = document.outline()

            assertThat(outline).hasSize(12)
            assertThat(outline.last().children.last().destination?.pageIndex).isEqualTo(590)
        }
    }

    @Test
    fun readsLinksWithTheirPositionAndRawUris() = runTest {
        open(TestFiles.Pdf.LINKS).use { document ->
            val links = document.links(1)
            val (middle, named) = links.filterIsInstance<PdfLink.Internal>().map { it.destination }

            assertThat(middle.pageIndex).isEqualTo(3)
            assertThat(middle.y).isWithin(1f).of(MIDDLE_OF_PAGE)
            assertThat(named.pageIndex).isEqualTo(2)
            assertThat(named.y).isWithin(1f).of(NAMED_DESTINATION_Y)
            assertThat(links.filterIsInstance<PdfLink.External>().map { it.uri })
                .containsExactly(
                    "mailto:lutrin@example.org",
                    "javascript:alert(1)",
                    "file:///sdcard/secret.pdf",
                    "file://annexe.html",
                ).inOrder()
        }
    }

    @Test
    fun searchReportsEveryPageAndFindsAHyphenatedWord() = runTest {
        open(TestFiles.Pdf.NESTED_OUTLINE).use { document ->
            val pages = document.search("section 2.2").toList()

            assertThat(pages.map { it.pageIndex }).containsExactly(0, 1, 2, 3, 4, 5).inOrder()
            assertThat(pages.flatMap { it.hits }.map { it.pageIndex }).containsExactly(3)
        }
        open(TestFiles.Pdf.TEXT_SELECTION).use { document ->
            val hit = document.search("bibliothèque").toList().flatMap { it.hits }.single()

            assertThat(hit.areas).hasSize(2)
            assertThat(hit.excerpt?.match).isEqualTo("bibliothèque")
        }
    }

    @Test
    fun searchStopsAtTheLimit() = runTest {
        open(TestFiles.Pdf.LARGE).use { document ->
            val pages = document.search("lutrin", SearchOptions(maxHits = 10)).toList()

            assertThat(pages.sumOf { it.hits.size }).isEqualTo(10)
            assertThat(pages.last().isLimitReached).isTrue()
        }
    }

    @Test
    fun searchesAndSelectsArabicText() = runTest {
        open(TestFiles.Pdf.TEXT_SELECTION).use { document ->
            val word = document.search("مكتبة").toList().flatMap { it.hits }.single().bounds
            val press = PdfPoint((word.left + word.right) / 2, (word.top + word.bottom) / 2)

            val selection = document.selectText(0, press, press, SelectionMode.Words)

            assertThat(selection.text).isEqualTo("مكتبة")
            assertThat(selection.quads).hasSize(1)
        }
    }

    @Test
    fun selectsAWordAndALine() = runTest {
        open(TestFiles.Pdf.TEXT_SELECTION).use { document ->
            // Inside "mot" on the first line of the body.
            val press = PdfPoint(98f, 136f)

            assertThat(document.selectText(0, press, press, SelectionMode.Words).text).isEqualTo("mot")
            assertThat(document.selectText(0, press, press, SelectionMode.Lines).text)
                .isEqualTo("Le mot suivant est coupé en fin de ligne : la biblio-")
        }
    }

    @Test
    fun resolvesDestinationsOnARotatedPage() = runTest {
        open(TestFiles.Pdf.ROTATED_DESTINATIONS).use { document ->
            val destinations = document.links(0).filterIsInstance<PdfLink.Internal>().map { it.destination }

            // FitH, FitV, FitR, XYZ, XYZ without x to the page turned by 90°, then FitH, FitR upright.
            assertThat(destinations)
                .containsExactly(
                    PdfDestination(1),
                    PdfDestination(1),
                    PdfDestination(1, x = 200f, y = 100f, width = 200f, height = 200f),
                    PdfDestination(1, x = 500f, y = 100f),
                    PdfDestination(1),
                    PdfDestination(2, y = 542f),
                    PdfDestination(2, x = 100f, y = 442f, width = 200f, height = 200f),
                ).inOrder()
        }
    }

    @Test
    fun searchReturnsEveryOccurrenceOfAPageAndStartsAtTheGivenPage() = runTest {
        open(TestFiles.Pdf.MANY_HITS).use { document ->
            val hits = document.search("lutrin", SearchOptions(maxHits = 5_000)).toList().flatMap { it.hits }

            assertThat(hits).hasSize(800)
        }
        open(TestFiles.Pdf.NESTED_OUTLINE).use { document ->
            val pages = document.search("section", startPage = 4).toList()

            assertThat(pages.map { it.pageIndex }).containsExactly(4, 5, 0, 1, 2, 3).inOrder()
        }
    }

    @Test
    fun tellsWhetherAPointIsOnTextAndPlacesTheHandles() = runTest {
        open(TestFiles.Pdf.TEXT_SELECTION).use { document ->
            val press = PdfPoint(98f, 136f)
            val selection = document.selectText(0, press, press, SelectionMode.Words)

            assertThat(document.isOnText(0, press)).isTrue()
            assertThat(document.isOnText(0, PdfPoint(20f, 20f))).isFalse()
            // 15 points under the last line of the body: out of the text, then within a tolerance.
            assertThat(document.isOnText(0, PdfPoint(98f, 195f))).isFalse()
            assertThat(document.isOnText(0, PdfPoint(98f, 195f), 25f)).isTrue()
            assertThat(document.selectText(0, checkNotNull(selection.start), checkNotNull(selection.end)).text)
                .isEqualTo("mot")
        }
    }

    @Test
    fun textFunctionsHandleEdgeCases() = runTest {
        val origin = PdfPoint(0f, 0f)
        open(TestFiles.Pdf.SCANNED).use { document ->
            assertThat(document.selectText(0, origin, PdfPoint(595f, 842f), SelectionMode.Lines).isEmpty).isTrue()
            assertThat(document.search("page").toList().flatMap { it.hits }).isEmpty()
            assertThat(document.search("   ").toList()).isEmpty()
            assertThat(runCatching { document.selectText(2, origin, origin) }.exceptionOrNull())
                .isInstanceOf(PdfError.PageOutOfRange::class.java)
        }
        val closed = open(TestFiles.Pdf.LINKS).apply { close() }
        assertThat(runCatching { closed.outline() }.exceptionOrNull()).isInstanceOf(PdfError.Closed::class.java)
        assertThat(runCatching { closed.selectText(0, origin, origin) }.exceptionOrNull())
            .isInstanceOf(PdfError.Closed::class.java)
    }

    private suspend fun open(path: String): PdfDocument =
        engine.open(DocumentSource.FromFile(copyAsset(path))).getOrThrow()

    /** The whole text of the first page. */
    private suspend fun PdfDocument.allText(): String =
        selectText(0, PdfPoint(0f, 0f), PdfPoint(PAGE_WIDTH, PAGE_HEIGHT)).text

    @Test
    fun reportsAMissingUriAsNotAccessible() = runTest {
        val uri = Uri.fromFile(File(targetContext.cacheDir, "absent.pdf"))

        assertThat(
            engine.open(DocumentSource.FromUri(uri)).exceptionOrNull(),
        ).isInstanceOf(PdfError.NotAccessible::class.java)
    }

    @Test
    fun rendersIntoABitmap() = runTest {
        engine.open(DocumentSource.FromFile(copyAsset(TestFiles.Pdf.SIMPLE))).getOrThrow().use { document ->
            val bitmap = Bitmap.createBitmap(298, 421, Bitmap.Config.ARGB_8888)
            document.renderPage(0, bitmap, PdfRect(0f, 0f, 595f, 842f), scale = 0.5f)

            assertThat(bitmap.getPixel(290, 415)).isEqualTo(Color.WHITE)
            val pixels = IntArray(bitmap.width * bitmap.height).also {
                bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            }
            assertThat(pixels.any { Color.red(it) < DARK }).isTrue()
            bitmap.recycle()
        }
    }

    @Test
    fun rendersInNightAndSepiaColours() = runTest {
        engine.open(DocumentSource.FromFile(copyAsset(TestFiles.Pdf.SIMPLE))).getOrThrow().use { document ->
            val bitmap = Bitmap.createBitmap(298, 421, Bitmap.Config.ARGB_8888)
            val page = PdfRect(0f, 0f, PAGE_WIDTH, PAGE_HEIGHT)

            document.renderPage(0, bitmap, page, scale = 0.5f, options = RenderOptions(DocumentColorMode.SEPIA))
            // The blank corner takes the paper of the mode, the text its ink (ADR 0028).
            assertThat(bitmap.getPixel(290, 415)).isEqualTo(DocumentColorMode.SEPIA.paper)
            assertThat(bitmap.pixels().any { it.isNear(DocumentColorMode.SEPIA.ink) }).isTrue()

            document.renderPage(0, bitmap, page, scale = 0.5f, options = RenderOptions(DocumentColorMode.NIGHT))
            assertThat(bitmap.getPixel(290, 415).isNear(DocumentColorMode.NIGHT.paper)).isTrue()
            assertThat(bitmap.pixels().any { it.isNear(DocumentColorMode.NIGHT.ink) }).isTrue()

            document.renderPage(0, bitmap, page, scale = 0.5f)
            assertThat(bitmap.getPixel(290, 415)).isEqualTo(Color.WHITE)
            bitmap.recycle()
        }
    }

    @Test
    fun rendersTurnedPages() = runTest {
        engine.open(DocumentSource.FromFile(copyAsset(TestFiles.Pdf.SIMPLE))).getOrThrow().use { document ->
            val straight = Bitmap.createBitmap(298, 421, Bitmap.Config.ARGB_8888)
            document.renderPage(0, straight, PdfRect(0f, 0f, PAGE_WIDTH, PAGE_HEIGHT), scale = 0.5f)
            val turned = Bitmap.createBitmap(421, 298, Bitmap.Config.ARGB_8888)
            val turnedPage = PdfRect(0f, 0f, PAGE_HEIGHT, PAGE_WIDTH)

            // A quarter turn (ADR 0032): the display is landscape, the ink is the same, turned.
            document.renderPage(0, turned, turnedPage, 0.5f, RenderOptions(rotation = PageRotation.QUARTER))
            val straightInk = straight.pixels().count { it.isInk() }
            assertThat(turned.pixels().count { it.isInk() }.toFloat() / straightInk).isWithin(INK_TOLERANCE).of(1f)
            // The blank bottom-right corner of the page is now at the bottom left.
            assertThat(turned.getPixel(5, 290)).isEqualTo(Color.WHITE)
            assertThat(straight.getPixel(290, 415)).isEqualTo(Color.WHITE)
            straight.recycle()
            turned.recycle()
        }
    }

    private fun Int.isInk(): Boolean =
        Color.red(this) < INK_LEVEL && Color.green(this) < INK_LEVEL && Color.blue(this) < INK_LEVEL

    private fun Bitmap.pixels(): IntArray = IntArray(width * height).also {
        getPixels(it, 0, width, 0, 0, width, height)
    }

    /** Whether every channel is within [COLOR_TOLERANCE] of [color]'s: night turns white into (4, 4, 4). */
    private fun Int.isNear(color: Int): Boolean = Math.abs(Color.red(this) - Color.red(color)) <= COLOR_TOLERANCE &&
        Math.abs(Color.green(this) - Color.green(color)) <= COLOR_TOLERANCE &&
        Math.abs(Color.blue(this) - Color.blue(color)) <= COLOR_TOLERANCE

    @Test
    fun aPageMissingFromThePageTreeIsUnreadableAndTheOthersStillRender() = runTest {
        open(TestFiles.Pdf.PAGE_TREE_COUNT_MISMATCH).use { document ->
            val page = PdfRect(0f, 0f, PAGE_WIDTH, PAGE_HEIGHT)
            val bitmap = Bitmap.createBitmap(298, 421, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.MAGENTA)

            val error = runCatching { document.renderPage(2, bitmap, page, scale = 0.5f) }

            assertThat(document.pageCount).isEqualTo(3)
            assertThat(error.exceptionOrNull()).isInstanceOf(PdfError.Unreadable::class.java)
            // Left as it was, and the next page renders into it.
            assertThat(bitmap.getPixel(0, 0)).isEqualTo(Color.MAGENTA)
            document.renderPage(1, bitmap, page, scale = 0.5f)
            assertThat(bitmap.getPixel(290, 415)).isEqualTo(Color.WHITE)
            bitmap.recycle()
        }
    }

    @Test
    fun rendersAVeryTallPageIntoABitmapWithoutRunningOutOfMemory() = runTest {
        // 595 × 6 000 pt at 1 440 px: an 84 MB bitmap, which the engine draws band by band
        // instead of copying it whole through the Java heap (audit A2, ADR 0034).
        val file = File(targetContext.cacheDir, "tall_page.pdf")
        val pdf = PDFDocument()
        try {
            val contents = "0 g 50 50 495 5900 re f 1 g 100 100 395 5800 re f"
            pdf.insertPage(-1, pdf.addPage(Rect(0f, 0f, PAGE_WIDTH, TALL_HEIGHT), 0, pdf.newDictionary(), contents))
            pdf.save(file.absolutePath, "")
        } finally {
            pdf.destroy()
        }
        engine.open(DocumentSource.FromFile(file)).getOrThrow().use { document ->
            val bitmap = Bitmap.createBitmap(TALL_WIDTH_PX, TALL_HEIGHT_PX, Bitmap.Config.ARGB_8888)
            try {
                document.renderPage(0, bitmap, PdfRect(0f, 0f, PAGE_WIDTH, TALL_HEIGHT), TALL_WIDTH_PX / PAGE_WIDTH)

                // The black frame at the top and at the very bottom: the last band is drawn too.
                assertThat(Color.red(bitmap.getPixel(TALL_WIDTH_PX / 2, TALL_FRAME_TOP_PX))).isLessThan(DARK)
                assertThat(Color.red(bitmap.getPixel(TALL_WIDTH_PX / 2, TALL_FRAME_BOTTOM_PX))).isLessThan(DARK)
                assertThat(bitmap.getPixel(TALL_WIDTH_PX / 2, TALL_HEIGHT_PX / 2)).isEqualTo(Color.WHITE)
            } finally {
                bitmap.recycle()
            }
        }
    }

    private companion object {
        const val DARK = 0x60
        const val COLOR_TOLERANCE = 6
        const val INK_LEVEL = 128
        const val INK_TOLERANCE = 0.05f
        const val PAGE_WIDTH = 595f
        const val PAGE_HEIGHT = 842f
        const val TALL_HEIGHT = 6000f
        const val TALL_WIDTH_PX = 1440
        const val TALL_HEIGHT_PX = 14521

        /** Rows of the black frame of the tall page, near its top and its bottom. */
        const val TALL_FRAME_TOP_PX = 181
        const val TALL_FRAME_BOTTOM_PX = 14340

        // Targets of the links of TestFiles.Pdf.LINKS, in points from the top of the page.
        const val MIDDLE_OF_PAGE = 421f
        const val NAMED_DESTINATION_Y = 100f
    }
}
