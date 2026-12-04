// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.pdf

/**
 * How much memory the system asks the app to give back (`ComponentCallbacks2.onTrimMemory`), as
 * [PdfEngine.trimMemory] understands it: no Android level and no MuPDF type crosses `core:pdf`
 * (ADR 0034).
 */
enum class MemoryPressure {
    /** The app left the screen, or memory runs low: free about half of what can be rebuilt. */
    MODERATE,

    /** The app is in the background, among the first to be killed: free everything that can be rebuilt. */
    CRITICAL,
}
