// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import io.github.myxomatom.lutrin.core.domain.document.IncomingIntent

/**
 * Optional `Int` extra of `ACTION_VIEW` (`SPEC.md` §2.4): the one-based page to open the
 * document at, as the user reads it. Ignored when it is not an `Int` or not positive; clamped to
 * the last page (ADR 0014).
 */
internal const val EXTRA_PAGE = "page"

/** Sentinel of [Intent.getIntExtra]: the extra holds another type than `Int`. */
private const val NO_PAGE = Int.MIN_VALUE

/**
 * Copies what [ParseIncomingDocumentUseCase][io.github.myxomatom.lutrin.core.domain.document.ParseIncomingDocumentUseCase]
 * checks out of this intent; nothing is validated here.
 *
 * @param receiverPackage package name of the app at run time.
 */
internal fun Intent.toIncomingIntent(receiverPackage: String): IncomingIntent {
    val extras = readExtras()
    return IncomingIntent(
        action = action,
        data = data?.toString(),
        stream = extras.stream,
        type = type,
        page = extras.page,
        receiverPackage = receiverPackage,
    )
}

/** The extras Lutrin reads: the shared document and the page to open it at. */
private data class IncomingExtras(val stream: String? = null, val page: Int? = null)

/**
 * Reads the extras. This activity is exported: another app may send a `Parcelable` of a class
 * Lutrin does not know, and unparcelling the extras then throws (`BadParcelableException`, or
 * another `RuntimeException`, mostly on API 26 to 32). A hostile intent must not be able to crash
 * the app (denial of service), so it is treated as having no extras; `action`, `data` and `type`
 * do not touch the extras and stay readable.
 */
@Suppress("TooGenericExceptionCaught") // Any RuntimeException of the unparcelling, by design.
private fun Intent.readExtras(): IncomingExtras = try {
    IncomingExtras(
        stream = IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java)?.toString(),
        page = pageExtra(),
    )
} catch (@Suppress("SwallowedException") _: RuntimeException) {
    IncomingExtras()
}

/** The [EXTRA_PAGE] extra, or `null` when absent or not an `Int`. */
private fun Intent.pageExtra(): Int? =
    if (hasExtra(EXTRA_PAGE)) getIntExtra(EXTRA_PAGE, NO_PAGE).takeUnless { it == NO_PAGE } else null
