// SPDX-License-Identifier: GPL-3.0-or-later
package lutrin.convention.release

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ReleaseSigningTest {
    private val fullEnvironment =
        mapOf(
            "LUTRIN_KEYSTORE_FILE" to "/tmp/release.jks",
            "LUTRIN_KEYSTORE_PASSWORD" to "store-secret",
            "LUTRIN_KEY_ALIAS" to "lutrin",
            "LUTRIN_KEY_PASSWORD" to "key-secret",
        )

    private val fullProperties =
        mapOf(
            "storeFile" to "keys/local.jks",
            "storePassword" to "local-store",
            "keyAlias" to "local",
            "keyPassword" to "local-key",
        )

    @Test
    fun `nothing set leaves the release unsigned`() {
        assertThat(resolveReleaseSigning({ null }, emptyMap())).isEqualTo(SigningResolution.Unsigned)
    }

    @Test
    fun `blank values count as missing`() {
        val blank = fullEnvironment.mapValues { " " }

        assertThat(resolveReleaseSigning(blank::get, emptyMap())).isEqualTo(SigningResolution.Unsigned)
    }

    @Test
    fun `environment variables alone sign the release`() {
        val resolution = resolveReleaseSigning(fullEnvironment::get, emptyMap())

        val signing = (resolution as SigningResolution.Signed).signing
        assertThat(signing.storeFile).isEqualTo("/tmp/release.jks")
        assertThat(signing.storePassword).isEqualTo("store-secret")
        assertThat(signing.keyAlias).isEqualTo("lutrin")
        assertThat(signing.keyPassword).isEqualTo("key-secret")
    }

    @Test
    fun `properties file alone signs the release`() {
        val resolution = resolveReleaseSigning({ null }, fullProperties)

        val signing = (resolution as SigningResolution.Signed).signing
        assertThat(signing.storeFile).isEqualTo("keys/local.jks")
        assertThat(signing.keyPassword).isEqualTo("local-key")
    }

    @Test
    fun `environment wins over the properties file, setting by setting`() {
        val environment = mapOf("LUTRIN_KEY_ALIAS" to "from-env")

        val signing = (resolveReleaseSigning(environment::get, fullProperties) as SigningResolution.Signed).signing

        assertThat(signing.keyAlias).isEqualTo("from-env")
        assertThat(signing.storePassword).isEqualTo("local-store")
    }

    @Test
    fun `partial settings are reported as incomplete with the missing ones`() {
        val environment = fullEnvironment - "LUTRIN_KEY_PASSWORD" - "LUTRIN_KEYSTORE_PASSWORD"

        val resolution = resolveReleaseSigning(environment::get, emptyMap())

        assertThat(resolution)
            .isEqualTo(SigningResolution.Incomplete(listOf(SigningSetting.STORE_PASSWORD, SigningSetting.KEY_PASSWORD)))
    }

    @Test
    fun `toString never shows the passwords`() {
        val signing = (resolveReleaseSigning(fullEnvironment::get, emptyMap()) as SigningResolution.Signed).signing

        assertThat(signing.toString()).doesNotContain("store-secret")
        assertThat(signing.toString()).doesNotContain("key-secret")
        assertThat(signing.toString()).contains("lutrin")
    }

    @Test
    fun `parses a properties file and trims values`() {
        val text = listOf("# comment", "storeFile = C:/keys/release.jks", "keyAlias=lutrin  ").joinToString("\n")

        assertThat(parseSigningProperties(text))
            .containsExactly("storeFile", "C:/keys/release.jks", "keyAlias", "lutrin")
    }
}
