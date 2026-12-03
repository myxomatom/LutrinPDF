// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.domain.recents

import io.github.myxomatom.lutrin.core.domain.pdf.PageRotation
import java.time.Instant

/**
 * A document of the recent list (F11, `SPEC.md` §5), with where the user stopped reading it (F12).
 *
 * @property documentId stable, opaque identifier of the entry ([documentIdFor]); what the
 *   assistants use to designate the document (`SPEC.md` §2.4).
 * @property uri the `content://` URI the document was opened from.
 * @property displayName name shown to the user: the file name given by its provider, without
 *   the `.pdf` extension, or a fallback when the provider gives none.
 * @property sizeBytes size of the file in bytes, or `null` when the provider does not say.
 * @property pageCount number of pages when the document was last opened, at least 1.
 * @property lastOpenedAt when the document was last opened successfully.
 * @property lastPage zero-based page the user was on, within `0 until pageCount`.
 * @property thumbnailPath absolute path of the picture of the first page, or `null` when it was
 *   not drawn yet or its file is gone.
 * @property thumbnailDrawnAt when that picture was drawn, or `null` when there is none.
 * @property isProtected whether the document asked for a password when it was last opened (F10,
 *   ADR 0017). Such a document never gets a thumbnail: it cannot be opened without its password,
 *   which is never stored, and a picture of its first page would show what the password protects.
 * @property rotation rotation of the display chosen for this document (F27, ADR 0032), kept like the
 *   last page; [PageRotation.NONE] until the user turns the pages.
 * @property isTemporary whether the document was received with a temporary access only (most
 *   « Ouvrir avec » and « Partager », ADR 0015 amended): the entry is usable while that access
 *   lasts and is removed from the list afterwards. `false` for a document chosen in the system
 *   picker, whose permission is persisted, and for an entry whose kind of access is not known yet
 *   (entries of before schema version 4, until the library has checked them), and for an entry
 *   read from its local copy ([hasLocalCopy]).
 * @property hasLocalCopy whether the document is read from a local copy kept by the app (ADR 0033):
 *   it was received with a temporary access, and stays in the list as long as the copy exists.
 */
data class RecentDocument(
    val documentId: String,
    val uri: String,
    val displayName: String,
    val sizeBytes: Long?,
    val pageCount: Int,
    val lastOpenedAt: Instant,
    val lastPage: Int,
    val thumbnailPath: String?,
    val thumbnailDrawnAt: Instant? = null,
    val isProtected: Boolean = false,
    val rotation: PageRotation = PageRotation.NONE,
    val isTemporary: Boolean = false,
    val hasLocalCopy: Boolean = false,
) {
    /**
     * Whether the thumbnail has to be drawn (again): it is missing, or older than the last
     * opening, after which the file may have changed (ADR 0015). Never for a protected document
     * ([isProtected]), which is never drawn (ADR 0017).
     */
    val isThumbnailOutdated: Boolean
        get() = !isProtected && (thumbnailPath == null || thumbnailDrawnAt?.isBefore(lastOpenedAt) != false)

    /**
     * Whether the user stopped somewhere before the last page (ADR 0018): the library then shows
     * the page reached and a progress bar. A document of a single page, or read up to its last
     * page, is not in progress: the library shows its number of pages instead, with neither an
     * empty nor a full bar.
     */
    val isReadingInProgress: Boolean
        get() = lastPage < pageCount - 1

    /** Limits of the recent list. */
    companion object {
        /**
         * Most documents kept in the list (ADR 0015). Each one may hold a persisted read
         * permission, and Android keeps at most 128 of them per app (512 from Android 11): the
         * least recently opened entries, and their permissions, are released beyond this number.
         */
        const val MAX_COUNT: Int = 50
    }
}

/**
 * A document that the reader has just opened successfully, to add to the recent list.
 *
 * @property uri the URI the document was opened from.
 * @property pageCount its number of pages, at least 1.
 * @property page zero-based page the reader starts on.
 * @property fallbackName name to show when the provider gives no file name (document title or
 *   last segment of the URI).
 * @property isProtected whether the document could only be opened with a user password (F10,
 *   ADR 0017); a document restricted by its owner only, which opens without one, is not. The
 *   password itself is never part of an opening.
 */
data class DocumentOpening(
    val uri: String,
    val pageCount: Int,
    val page: Int,
    val fallbackName: String,
    val isProtected: Boolean = false,
)
