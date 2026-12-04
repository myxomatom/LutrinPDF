// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.memory

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.github.myxomatom.lutrin.core.domain.memory.MemoryPressure
import kotlinx.coroutines.test.runTest
import org.junit.Test

class MemoryPressureRelayTest {
    private val relay = MemoryPressureRelay()

    @Test
    fun `a published pressure reaches every collector`() = runTest {
        relay.pressure.test {
            relay.pressure.test {
                relay.publish(MemoryPressure.MODERATE)

                assertThat(awaitItem()).isEqualTo(MemoryPressure.MODERATE)
            }
            assertThat(awaitItem()).isEqualTo(MemoryPressure.MODERATE)
        }
    }

    @Test
    fun `a pressure published with no collector is dropped, not replayed`() = runTest {
        relay.publish(MemoryPressure.CRITICAL)

        relay.pressure.test {
            relay.publish(MemoryPressure.MODERATE)

            assertThat(awaitItem()).isEqualTo(MemoryPressure.MODERATE)
        }
    }
}
