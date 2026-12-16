// SPDX-License-Identifier: GPL-3.0-or-later
package lutrin.convention.release

import java.io.StringReader
import java.util.Properties

/** Name of the optional file, at the root of the project and ignored by git, that holds the signing settings. */
const val KEYSTORE_PROPERTIES_FILE = "keystore.properties"

/**
 * One setting of the release signing: the environment variable that gives it (CI) and its key in
 * [KEYSTORE_PROPERTIES_FILE] (local builds). The environment variable wins when both are set.
 *
 * @property environmentVariable name of the environment variable.
 * @property propertyKey key in [KEYSTORE_PROPERTIES_FILE].
 */
enum class SigningSetting(val environmentVariable: String, val propertyKey: String) {
    /** Path of the keystore; a relative path is resolved against the root of the project. */
    STORE_FILE("LUTRIN_KEYSTORE_FILE", "storeFile"),

    /** Password of the keystore. */
    STORE_PASSWORD("LUTRIN_KEYSTORE_PASSWORD", "storePassword"),

    /** Alias of the key in the keystore. */
    KEY_ALIAS("LUTRIN_KEY_ALIAS", "keyAlias"),

    /** Password of the key. */
    KEY_PASSWORD("LUTRIN_KEY_PASSWORD", "keyPassword"),
}

/**
 * Values that sign a release build. [toString] never shows the passwords, so that the object can
 * not leak them into a build log by accident.
 *
 * @property storeFile path of the keystore, as given (relative to the root of the project or absolute).
 * @property storePassword password of the keystore.
 * @property keyAlias alias of the key.
 * @property keyPassword password of the key.
 */
class ReleaseSigning(val storeFile: String, val storePassword: String, val keyAlias: String, val keyPassword: String) {
    override fun toString(): String = "ReleaseSigning(storeFile=$storeFile, keyAlias=$keyAlias, passwords hidden)"
}

/** Outcome of [resolveReleaseSigning]. */
sealed interface SigningResolution {
    /** No setting at all: the release build stays unsigned (CI checks, reproducible builds). */
    data object Unsigned : SigningResolution

    /** Every setting is there. */
    class Signed(val signing: ReleaseSigning) : SigningResolution

    /**
     * Some settings only: almost always a mistake, so the build fails instead of silently
     * producing an unsigned release.
     *
     * @property missing the settings that are missing.
     */
    data class Incomplete(val missing: List<SigningSetting>) : SigningResolution
}

/**
 * Reads the release signing settings from the environment, then from [KEYSTORE_PROPERTIES_FILE].
 * Blank values count as missing.
 *
 * @param environment returns the value of an environment variable, or null.
 * @param properties the content of [KEYSTORE_PROPERTIES_FILE] (empty when the file does not exist).
 * @return [SigningResolution.Unsigned] when nothing is set, [SigningResolution.Signed] when all four
 *   settings are set, [SigningResolution.Incomplete] otherwise.
 */
fun resolveReleaseSigning(environment: (String) -> String?, properties: Map<String, String>): SigningResolution {
    val values =
        SigningSetting.entries.associateWith { setting ->
            environment(setting.environmentVariable)?.takeIf(String::isNotBlank)
                ?: properties[setting.propertyKey]?.takeIf(String::isNotBlank)
        }
    val missing = values.filterValues { it == null }.keys.toList()
    return when (missing.size) {
        SigningSetting.entries.size -> SigningResolution.Unsigned

        0 ->
            SigningResolution.Signed(
                ReleaseSigning(
                    storeFile = values.getValue(SigningSetting.STORE_FILE).orEmpty(),
                    storePassword = values.getValue(SigningSetting.STORE_PASSWORD).orEmpty(),
                    keyAlias = values.getValue(SigningSetting.KEY_ALIAS).orEmpty(),
                    keyPassword = values.getValue(SigningSetting.KEY_PASSWORD).orEmpty(),
                ),
            )

        else -> SigningResolution.Incomplete(missing)
    }
}

/**
 * Parses the text of a `.properties` file.
 *
 * @param text the content of the file.
 * @return its keys and values; values are trimmed.
 */
fun parseSigningProperties(text: String): Map<String, String> {
    val properties = Properties().apply { load(StringReader(text)) }
    return properties.stringPropertyNames().associateWith { properties.getProperty(it).trim() }
}
