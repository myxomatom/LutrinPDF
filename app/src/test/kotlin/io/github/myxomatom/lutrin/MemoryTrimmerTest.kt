// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin

import android.content.ComponentCallbacks2
import com.google.common.truth.Truth.assertThat
import io.github.myxomatom.lutrin.core.domain.memory.MemoryPressure
import io.github.myxomatom.lutrin.core.testing.FakeMemoryPressureSignal
import io.github.myxomatom.lutrin.core.testing.FakePdfEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MemoryTrimmerTest {
    private val engine = FakePdfEngine()
    private val signal = FakeMemoryPressureSignal()

    @Test
    fun `onTrimMemory forwards the pressure to the engine`() = runTest {
        val trimmer = trimmer()

        trimmer.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        trimmer.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        advanceUntilIdle()

        assertThat(engine.trimRequests).containsExactly(MemoryPressure.MODERATE, MemoryPressure.CRITICAL).inOrder()
    }

    @Test
    fun `a level below hiding the app, sent while it runs, is moderate`() = runTest {
        val trimmer = trimmer()

        trimmer.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN - 1)
        advanceUntilIdle()

        assertThat(engine.trimRequests).containsExactly(MemoryPressure.MODERATE)
    }

    @Test
    fun `any level from the background up empties the engine cache`() = runTest {
        val trimmer = trimmer()

        trimmer.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND + 1)
        advanceUntilIdle()

        assertThat(engine.trimRequests).containsExactly(MemoryPressure.CRITICAL)
    }

    @Test
    fun `onLowMemory empties the engine cache`() = runTest {
        val trimmer = trimmer()

        trimmer.onLowMemory()
        advanceUntilIdle()

        assertThat(engine.trimRequests).containsExactly(MemoryPressure.CRITICAL)
    }

    @Test
    fun `the engine is trimmed on the application scope, not on the calling thread`() = runTest {
        val trimmer = trimmer()

        trimmer.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)

        assertThat(engine.trimRequests).isEmpty()
        advanceUntilIdle()
        assertThat(engine.trimRequests).hasSize(1)
    }

    @Test
    fun `the pressure is published for the reader, at once and without waiting for the engine`() = runTest {
        val trimmer = trimmer()

        trimmer.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        trimmer.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        trimmer.onLowMemory()

        assertThat(signal.published)
            .containsExactly(MemoryPressure.MODERATE, MemoryPressure.CRITICAL, MemoryPressure.CRITICAL)
            .inOrder()
        assertThat(engine.trimRequests).isEmpty()
    }

    private fun TestScope.trimmer() = MemoryTrimmer(engine, signal, this)
}
