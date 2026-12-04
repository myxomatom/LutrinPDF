// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.domain.memory

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * The memory pressure reported by the system (`onTrimMemory`, `onLowMemory`), as a stream the
 * screens can follow without referencing Android (ADR 0034, amended). Hot and without replay: a
 * collector only sees the pressure signalled while it collects, an old one means nothing later.
 */
interface MemoryPressureSignal {
    /** Each pressure signalled by the system, while collected. Never completes. */
    val pressure: Flow<MemoryPressure>

    /** A signal that never fires, for code run without an application (tests, previews). */
    companion object {
        /** Never emits. */
        val None: MemoryPressureSignal =
            object : MemoryPressureSignal {
                override val pressure: Flow<MemoryPressure> = emptyFlow()
            }
    }
}

/** The side of the signal that reports pressure: only the component that listens to the system uses it. */
interface MemoryPressurePublisher {
    /** Tells every collector of [MemoryPressureSignal.pressure] that the system wants memory back. */
    fun publish(pressure: MemoryPressure)
}
