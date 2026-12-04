// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.pdf.mupdf

import com.google.common.truth.Truth.assertThat
import java.util.concurrent.TimeUnit
import kotlin.system.measureNanoTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test

class MuPdfCancellationTest {
    @Before
    fun requireHostEngine() = assumeHostEngine()

    @Test
    fun `a cancelled rendering leaves the document usable`() = runBlocking<Unit> {
        openTestPdf(SCANNED).use { document ->
            // A large rendering, cancelled right away.
            val rendering =
                async(Dispatchers.Default) {
                    document.render(0, RenderSpec(wholePage, 8f, 4760, 6736), PixelSink { _, _ -> })
                }
            rendering.cancelAndJoin()

            assertThat(
                runCatching {
                    rendering.await()
                }.exceptionOrNull(),
            ).isInstanceOf(CancellationException::class.java)
            assertThat(document.pageSize(1).width).isGreaterThan(0f)
        }
    }

    @Test
    fun `cancelling a rendering in progress aborts it`() = runBlocking<Unit> {
        val dispatchers = SignallingDispatcherFactory()
        val document = engine(dispatchers).open(TestAssets.source(SCANNED)).getOrThrow() as MuPdfDocument
        document.use {
            // Eight times the page, about 32 bands: long enough to be measured on any machine.
            val spec = RenderSpec(wholePage, 8f, 4760, 6736)
            val discard = PixelSink { _, _ -> }
            // The first rendering decodes the scan into MuPDF's store; the second one is the reference.
            document.render(0, spec, discard)
            val complete = measureNanoTime { document.render(0, spec, discard) }

            val started = dispatchers.armNextTaskStart()
            val rendering = async(Dispatchers.Default) { document.render(0, spec, discard) }
            assertThat(started.await(TASK_START_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue()
            val cancelled =
                measureNanoTime {
                    rendering.cancelAndJoin()
                    // Queued behind the rendering on the document thread: back only once it stops.
                    document.pageSize(1)
                }

            assertThat(runCatching { rendering.await() }.exceptionOrNull())
                .isInstanceOf(CancellationException::class.java)
            // Without the abort, the document thread would finish the whole drawing first.
            assertThat(cancelled).isLessThan(complete / 2)
        }
    }

    private companion object {
        const val SCANNED = "pdfs/scanned_images_only.pdf"
        const val TASK_START_TIMEOUT_SECONDS = 10L
    }
}
