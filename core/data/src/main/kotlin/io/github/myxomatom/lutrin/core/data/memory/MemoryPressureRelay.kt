// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.memory

import io.github.myxomatom.lutrin.core.domain.memory.MemoryPressure
import io.github.myxomatom.lutrin.core.domain.memory.MemoryPressurePublisher
import io.github.myxomatom.lutrin.core.domain.memory.MemoryPressureSignal
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Pressures kept for a slow collector: the latest one is the one that counts. */
private const val BUFFERED_PRESSURES = 1

/**
 * Carries the pressure from the component that listens to the system to the screens that free
 * memory: one instance for the app. Publishing never suspends and never fails; with no collector,
 * the pressure is dropped.
 */
@Singleton
class MemoryPressureRelay @Inject constructor() :
    MemoryPressureSignal,
    MemoryPressurePublisher {
    private val shared =
        MutableSharedFlow<MemoryPressure>(
            extraBufferCapacity = BUFFERED_PRESSURES,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    /** Every pressure published while it is collected. */
    override val pressure: Flow<MemoryPressure> = shared.asSharedFlow()

    /** Sends [pressure] to the current collectors, without waiting for them. */
    override fun publish(pressure: MemoryPressure) {
        shared.tryEmit(pressure)
    }
}
