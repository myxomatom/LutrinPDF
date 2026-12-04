// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.testing

import io.github.myxomatom.lutrin.core.domain.memory.MemoryPressure
import io.github.myxomatom.lutrin.core.domain.memory.MemoryPressurePublisher
import io.github.myxomatom.lutrin.core.domain.memory.MemoryPressureSignal
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * A [MemoryPressureSignal] driven by the test: [publish] sends a pressure to the collectors,
 * and [published] keeps what was sent, to check what a component reported.
 */
class FakeMemoryPressureSignal :
    MemoryPressureSignal,
    MemoryPressurePublisher {
    private val shared = MutableSharedFlow<MemoryPressure>(extraBufferCapacity = 16)
    private val sent = mutableListOf<MemoryPressure>()

    /** Every pressure published by the test, while it is collected. */
    override val pressure: Flow<MemoryPressure> = shared.asSharedFlow()

    /** Every pressure published so far, in order. */
    val published: List<MemoryPressure> get() = sent.toList()

    /** Records [pressure] and sends it to the collectors. */
    override fun publish(pressure: MemoryPressure) {
        sent += pressure
        shared.tryEmit(pressure)
    }
}
