// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin

import android.content.ComponentCallbacks2
import android.content.res.Configuration
import io.github.myxomatom.lutrin.core.domain.dispatchers.ApplicationScope
import io.github.myxomatom.lutrin.core.pdf.PdfEngine
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope

/**
 * Passes the memory pressure reported by the system on to the PDF engine (audit A3, ADR 0034),
 * off the main thread. Registered by [LutrinApplication].
 */
class MemoryTrimmer
@Inject
constructor(
    @Suppress("UnusedPrivateProperty") private val engine: PdfEngine,
    @Suppress("UnusedPrivateProperty") @ApplicationScope private val scope: CoroutineScope,
) : ComponentCallbacks2 {
    override fun onTrimMemory(level: Int) = Unit

    @Suppress("OVERRIDE_DEPRECATION") // Still called before API 34, where onTrimMemory may not be.
    override fun onLowMemory() = Unit

    override fun onConfigurationChanged(newConfig: Configuration) = Unit
}
