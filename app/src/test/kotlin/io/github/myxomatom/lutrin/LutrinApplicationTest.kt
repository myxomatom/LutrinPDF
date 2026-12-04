// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin

import android.content.ComponentCallbacks2
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.myxomatom.lutrin.core.domain.memory.MemoryPressure
import io.github.myxomatom.lutrin.core.domain.memory.MemoryPressureSignal
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The real application, with its real Hilt graph: what [LutrinApplication] registers at start. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = LutrinApplication::class)
class LutrinApplicationTest {
    @Test
    fun `the application registers its memory trimmer, so a trim sent by the system reaches the reader`() =
        runTest(UnconfinedTestDispatcher()) {
            val application = ApplicationProvider.getApplicationContext<LutrinApplication>()
            val received = mutableListOf<MemoryPressure>()
            val job = launch { publishedSignal(application.memoryTrimmer).pressure.collect { received += it } }

            // The same call the system makes on the application, which relays it to what is registered.
            application.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
            job.cancel()

            assertThat(received).containsExactly(MemoryPressure.CRITICAL)
        }

    /**
     * The signal the trimmer publishes on, read from the trimmer itself: it is the one injected in
     * the reader, and a test cannot ask the Hilt graph of the real application for it.
     */
    private fun publishedSignal(trimmer: MemoryTrimmer): MemoryPressureSignal {
        val field = MemoryTrimmer::class.java.getDeclaredField("signal").apply { isAccessible = true }
        return field.get(trimmer) as MemoryPressureSignal
    }
}
