// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.pdf.mupdf

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher

/**
 * Renders into one array, as the reader renders into its bitmap: the whole rendering at once, which
 * the tests compare pixel by pixel. Production code never holds such an array (ADR 0034).
 */
internal suspend fun MuPdfDocument.renderPixels(
    index: Int,
    spec: RenderSpec,
    bandPixels: Int = BAND_PIXELS,
): IntArray {
    val pixels = IntArray(spec.width * spec.height)
    render(index, spec, { band, top -> band.copyInto(pixels, top * spec.width) }, bandPixels)
    return pixels
}

/** One call of a [PixelSink]: how many pixels, from which row, on which thread. */
internal data class BandWrite(val size: Int, val top: Int, val thread: Thread)

/** A [PixelSink] that keeps no pixel, only what each write looked like. */
internal class RecordingSink : PixelSink {
    /** Every write, in order. */
    val writes: MutableList<BandWrite> = CopyOnWriteArrayList()

    override fun write(pixels: IntArray, top: Int) {
        writes += BandWrite(pixels.size, top, Thread.currentThread())
    }
}

/**
 * Dispatcher factory whose document threads report when they start a task, so that a test knows a
 * rendering has reached the document thread without sleeping.
 */
internal class SignallingDispatcherFactory : DocumentDispatcherFactory {
    private val counter = AtomicInteger()
    private val nextStart = AtomicReference<CountDownLatch?>(null)

    /** Returns a latch released when the next task starts on a document thread. */
    fun armNextTaskStart(): CountDownLatch = CountDownLatch(1).also(nextStart::set)

    override fun create(): ExecutorCoroutineDispatcher = object : ThreadPoolExecutor(
        1,
        1,
        0L,
        TimeUnit.MILLISECONDS,
        LinkedBlockingQueue(),
        { task -> Thread(task, "lutrin-pdf-test-${counter.incrementAndGet()}").apply { isDaemon = true } },
    ) {
        override fun beforeExecute(thread: Thread, task: Runnable) {
            nextStart.getAndSet(null)?.countDown()
        }
    }.asCoroutineDispatcher()
}
