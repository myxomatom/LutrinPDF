// SPDX-License-Identifier: GPL-3.0-or-later
package lutrin.convention.release

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class ReleaseVersionTest {
    @Test
    fun `base version code packs major minor and patch`() {
        assertThat(baseVersionCode("1.0.0")).isEqualTo(10_000)
        assertThat(baseVersionCode("1.2.3")).isEqualTo(10_203)
        assertThat(baseVersionCode("0.1.0")).isEqualTo(100)
    }

    @Test
    fun `bundle of 1_0_0 is 100000 and APKs add their ABI rank`() {
        assertThat(bundleVersionCode("1.0.0")).isEqualTo(100_000)
        assertThat(apkVersionCode("1.0.0", "armeabi-v7a")).isEqualTo(100_001)
        assertThat(apkVersionCode("1.0.0", "arm64-v8a")).isEqualTo(100_002)
        assertThat(apkVersionCode("1.0.0", "x86_64")).isEqualTo(100_003)
    }

    @Test
    fun `every APK of a release is above its bundle and below the next bundle`() {
        val releases = listOf("1.0.0", "1.0.1", "1.0.99", "1.1.0", "1.99.99", "2.0.0")
        releases.zipWithNext().forEach { (current, next) ->
            ABI_VERSION_CODE_RANKS.keys.forEach { abi ->
                assertThat(apkVersionCode(current, abi)).isGreaterThan(bundleVersionCode(current))
                assertThat(apkVersionCode(current, abi)).isLessThan(bundleVersionCode(next))
            }
        }
    }

    @Test
    fun `64-bit arm APK is above the 32-bit one`() {
        assertThat(apkVersionCode("1.0.0", "arm64-v8a")).isGreaterThan(apkVersionCode("1.0.0", "armeabi-v7a"))
    }

    @Test
    fun `largest accepted version stays under the Google Play limit`() {
        assertThat(apkVersionCode("20999.99.99", "x86_64")).isAtMost(2_100_000_000)
    }

    @Test
    fun `rejects names that are not MAJOR_MINOR_PATCH`() {
        listOf("1.0", "1.0.0-rc1", "v1.0.0", "1.0.0.1", "01.0.0", "", "a.b.c").forEach { name ->
            assertThrows(IllegalArgumentException::class.java) { baseVersionCode(name) }
        }
    }

    @Test
    fun `rejects minor or patch above 99 and major above 20999`() {
        listOf("1.100.0", "1.0.100", "21000.0.0", "99999999999.0.0").forEach { name ->
            assertThrows(IllegalArgumentException::class.java) { baseVersionCode(name) }
        }
    }

    @Test
    fun `rejects an unknown ABI`() {
        assertThrows(IllegalArgumentException::class.java) { apkVersionCode("1.0.0", "x86") }
    }
}
