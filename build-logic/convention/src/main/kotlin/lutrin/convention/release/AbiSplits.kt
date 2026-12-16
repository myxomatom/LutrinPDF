// SPDX-License-Identifier: GPL-3.0-or-later
package lutrin.convention.release

/**
 * Tells whether the per-ABI APK splits apply to a build, from the tasks requested on the command
 * line (`gradle.startParameter.taskNames`).
 *
 * Why: AGP refuses to build an Android App Bundle while ABI splits are enabled (with resource
 * shrinking, `buildReleasePreBundle` finds one shrunk resource file per ABI, issue 402800800), and
 * Google Play splits a bundle by ABI itself. So the splits are turned off when a bundle task is
 * requested, and kept for every other build (the per-ABI APKs of GitHub and F-Droid, ADR 0035).
 * Asking for APKs and a bundle in the same build would silently produce one universal APK instead
 * of the per-ABI ones: that is refused.
 *
 * @param requestedTasks task names or paths as typed, for example `:app:bundleRelease` or `assemble`.
 * @return false when a bundle task is requested, true otherwise.
 * @throws IllegalArgumentException if both a bundle task and an assemble task are requested.
 */
fun abiSplitsEnabled(requestedTasks: List<String>): Boolean {
    val names = requestedTasks.map { it.substringAfterLast(':').lowercase() }
    val bundle = names.any { it.startsWith("bundle") }
    require(!(bundle && names.any { it.startsWith("assemble") })) {
        "Build the APKs (assemble…) and the bundle (bundle…) in two separate Gradle runs (ADR 0035)."
    }
    return !bundle
}
