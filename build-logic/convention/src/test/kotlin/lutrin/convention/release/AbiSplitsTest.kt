// SPDX-License-Identifier: GPL-3.0-or-later
package lutrin.convention.release

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class AbiSplitsTest {
    @Test
    fun `splits stay enabled for APK builds and checks`() {
        assertThat(abiSplitsEnabled(listOf(":app:assembleRelease"))).isTrue()
        assertThat(abiSplitsEnabled(listOf("check", ":dokkaGenerate"))).isTrue()
        assertThat(abiSplitsEnabled(emptyList())).isTrue()
    }

    @Test
    fun `splits are disabled when a bundle is requested, whatever the spelling`() {
        assertThat(abiSplitsEnabled(listOf(":app:bundleRelease"))).isFalse()
        assertThat(abiSplitsEnabled(listOf("app:bundleRelease"))).isFalse()
        assertThat(abiSplitsEnabled(listOf("bundle"))).isFalse()
        assertThat(abiSplitsEnabled(listOf(":app:BundleRelease"))).isFalse()
    }

    @Test
    fun `refuses APKs and bundle in the same build`() {
        assertThrows(IllegalArgumentException::class.java) {
            abiSplitsEnabled(listOf(":app:assembleRelease", ":app:bundleRelease"))
        }
    }
}
