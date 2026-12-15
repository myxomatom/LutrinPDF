// SPDX-License-Identifier: GPL-3.0-or-later
package lutrin.convention.release

/**
 * Rank of each published ABI in the last digit of a per-ABI APK version code (ADR 0035).
 * The order follows the preference of a device that supports several ABIs: a 64-bit build has a
 * higher code than the 32-bit one, so a device never "updates" from arm64-v8a to armeabi-v7a.
 */
val ABI_VERSION_CODE_RANKS: Map<String, Int> = mapOf("armeabi-v7a" to 1, "arm64-v8a" to 2, "x86_64" to 3)

/** Largest minor or patch number: each takes two decimal digits of the version code. */
private const val MAX_MINOR_OR_PATCH = 99

/** Largest major number that keeps the version code under Google Play's limit (2 100 000 000). */
private const val MAX_MAJOR = 20_999

private const val MAJOR_FACTOR = 10_000
private const val MINOR_FACTOR = 100

/** Room left for the ABI rank: the last decimal digit of every version code. */
private const val ABI_DIGIT_FACTOR = 10

private val SEMANTIC_VERSION = Regex("""(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)""")

/**
 * Version code shared by every build of a release, before the ABI digit:
 * `MAJOR * 10 000 + MINOR * 100 + PATCH` (1.0.0 gives 10 000, 1.2.3 gives 10 203).
 *
 * Deriving it from the version name means a release cannot be published with a new name and a
 * stale code, and the codes grow with semantic versions.
 *
 * @param versionName a plain semantic version, `MAJOR.MINOR.PATCH`, without suffix.
 * @return the base version code of the release.
 * @throws IllegalArgumentException if [versionName] is not `MAJOR.MINOR.PATCH`, if MINOR or PATCH
 *   is above 99, or if MAJOR is above 20 999.
 */
fun baseVersionCode(versionName: String): Int {
    val match = SEMANTIC_VERSION.matchEntire(versionName)
    requireNotNull(match) { "Version name '$versionName' must be MAJOR.MINOR.PATCH (ADR 0035)." }
    val (major, minor, patch) = match.groupValues.drop(1).map { it.toIntOrNull() ?: Int.MAX_VALUE }
    require(minor <= MAX_MINOR_OR_PATCH && patch <= MAX_MINOR_OR_PATCH) {
        "Minor and patch numbers of '$versionName' must not exceed $MAX_MINOR_OR_PATCH (ADR 0035)."
    }
    require(major <= MAX_MAJOR) { "Major number of '$versionName' must not exceed $MAX_MAJOR (ADR 0035)." }
    return major * MAJOR_FACTOR + minor * MINOR_FACTOR + patch
}

/**
 * Version code of the Android App Bundle sent to Google Play: [baseVersionCode] followed by the
 * digit 0. Play gives this code to every APK it generates from the bundle, so it must be lower than
 * the per-ABI APKs of the same release ([apkVersionCode]) and higher than those of earlier ones.
 *
 * @param versionName see [baseVersionCode].
 * @return the version code of the bundle (1.0.0 gives 100 000).
 * @throws IllegalArgumentException as [baseVersionCode].
 */
fun bundleVersionCode(versionName: String): Int = baseVersionCode(versionName) * ABI_DIGIT_FACTOR

/**
 * Version code of the APK of one ABI, published on GitHub (and later F-Droid): the bundle code plus
 * the ABI rank of [ABI_VERSION_CODE_RANKS] (1.0.0 for arm64-v8a gives 100 002).
 *
 * Moving between channels works at every later release: an APK of release N is above the bundle of
 * release N (installing it over the Play build is an update), and the bundle of release N + 1 is
 * above every APK of release N (Play offers the update).
 *
 * @param versionName see [baseVersionCode].
 * @param abi an ABI name of [ABI_VERSION_CODE_RANKS].
 * @return the version code of that APK.
 * @throws IllegalArgumentException as [baseVersionCode], or if [abi] is not a published ABI.
 */
fun apkVersionCode(versionName: String, abi: String): Int {
    val rank = requireNotNull(ABI_VERSION_CODE_RANKS[abi]) { "ABI '$abi' has no version code rank (ADR 0035)." }
    return bundleVersionCode(versionName) + rank
}
