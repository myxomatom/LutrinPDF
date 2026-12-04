// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin

import android.content.ComponentCallbacks2
import android.content.res.Configuration
import io.github.myxomatom.lutrin.core.domain.dispatchers.ApplicationScope
import io.github.myxomatom.lutrin.core.domain.memory.MemoryPressure
import io.github.myxomatom.lutrin.core.domain.memory.MemoryPressurePublisher
import io.github.myxomatom.lutrin.core.pdf.PdfEngine
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Passes the memory pressure reported by the system on to the PDF engine (audit A3, ADR 0034):
 * the engine then empties part or all of its native cache. It also publishes it on [signal], which
 * the reader follows to shrink its caches of bitmaps. Registered by [LutrinApplication].
 *
 * The callbacks arrive on the main thread; the engine is trimmed on [scope], off that thread.
 * Creating the engine loads nothing: its native library is only loaded with the first document.
 *
 * @param scope the application scope, on the default dispatcher.
 */
class MemoryTrimmer
@Inject
constructor(
    private val engine: PdfEngine,
    private val signal: MemoryPressurePublisher,
    @ApplicationScope private val scope: CoroutineScope,
) : ComponentCallbacks2 {
    /**
     * Shrinks the engine's cache by half while the app runs or has just left the screen, and
     * empties it once the app is in the background, among the first processes to be killed.
     */
    override fun onTrimMemory(level: Int) {
        val isInBackground = level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        trim(if (isInBackground) MemoryPressure.CRITICAL else MemoryPressure.MODERATE)
    }

    /** Empties the engine's cache: the whole system is short of memory. */
    @Suppress("OVERRIDE_DEPRECATION") // Still called before API 34, where onTrimMemory may not be.
    override fun onLowMemory() = trim(MemoryPressure.CRITICAL)

    /** Nothing to do: the engine's cache does not depend on the configuration. */
    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    private fun trim(pressure: MemoryPressure) {
        // Without delay: the screen frees its bitmaps on the main thread, where the system calls us.
        signal.publish(pressure)
        scope.launch { engine.trimMemory(pressure) }
    }
}
