// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.domain.memory

/**
 * How much memory the system asks the app to give back (`ComponentCallbacks2.onTrimMemory`), as
 * the PDF engine and the caches of the reader understand it: no Android level crosses `core:pdf`
 * or `feature:reader`. Lives in `core:domain` since the signal that carries it ([MemoryPressureSignal])
 * is not specific to PDF (ADR 0034, amended).
 */
enum class MemoryPressure {
    /** The app left the screen, or memory runs low: free about half of what can be rebuilt. */
    MODERATE,

    /** The app is in the background, among the first to be killed: free everything that can be rebuilt. */
    CRITICAL,
}
