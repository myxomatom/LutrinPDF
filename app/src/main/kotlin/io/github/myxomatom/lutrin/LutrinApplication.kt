// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * Application entry point; hosts the Hilt dependency graph (ADR 0002) and passes the memory
 * pressure reported by the system on to the PDF engine ([MemoryTrimmer], ADR 0034).
 */
@HiltAndroidApp
class LutrinApplication : Application() {
    /** Forwards `onTrimMemory` to the PDF engine; injected by Hilt in [onCreate]. */
    @Inject
    lateinit var memoryTrimmer: MemoryTrimmer

    /** Registers [memoryTrimmer] with the system. */
    override fun onCreate() {
        super.onCreate()
        registerComponentCallbacks(memoryTrimmer)
    }
}
