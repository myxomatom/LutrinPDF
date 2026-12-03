// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.domain.recents

import io.github.myxomatom.lutrin.core.domain.localcopy.LocalCopyResult
import io.github.myxomatom.lutrin.core.domain.pdf.PageRotation
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/**
 * The recent documents (F11) and their reading positions (F12), stored on the device only.
 *
 * Implementations keep at most [RecentDocument.MAX_COUNT] entries: when an opening adds one more,
 * the least recently opened entry leaves the list, and its read permission and thumbnail are
 * released with it. An entry removed by the user ([remove], [clear]) is released the same way, and
 * so is an entry whose document can no longer be read ([purgeInaccessible]).
 */
@Suppress("TooManyFunctions") // One function per operation on the list, its positions and its copies.
interface RecentDocumentsRepository {
    /** The recent documents, most recently opened first; emits again on every change. */
    val recentDocuments: Flow<List<RecentDocument>>

    /**
     * The entry of the document opened from [uri].
     *
     * @return the entry, or `null` when the document is not in the list.
     */
    suspend fun findByUri(uri: String): RecentDocument?

    /**
     * Adds the document to the top of the list, or moves it there with its new page count, page
     * and opening date. Keeps a persisted read permission on the URI when the system allows it
     * (documents of the system file picker); a document received from another app without such
     * a permission is recorded all the same, marked [RecentDocument.isTemporary], and is removed
     * by [purgeInaccessible] once its temporary access is gone (ADR 0015, amended).
     *
     * @param opening the document just opened.
     * @return the stored entry, or `null` when it could not be stored (storage full).
     */
    suspend fun recordOpening(opening: DocumentOpening): RecentDocument?

    /**
     * Remembers the page the user is on. Does nothing for a document that is not in the list.
     *
     * @param uri the document URI.
     * @param page zero-based page.
     */
    suspend fun saveLastPage(uri: String, page: Int)

    /**
     * Remembers the rotation of the display chosen for the document (F27, ADR 0032). Does nothing
     * for a document that is not in the list. A later [recordOpening] keeps it.
     *
     * @param uri the document URI.
     * @param rotation the rotation now shown.
     */
    suspend fun saveRotation(uri: String, rotation: PageRotation)

    /**
     * Draws the thumbnail of the first page of a recent document, off the main thread. The
     * document is opened for this alone, through the PDF engine.
     *
     * @param documentId the entry.
     * @param onlyIfOutdated when `true`, a thumbnail that is not [RecentDocument.isThumbnailOutdated]
     *   is kept and nothing is drawn.
     * @return whether the entry has a thumbnail afterwards; `false` when the entry is gone or the
     *   document cannot be read any more (file deleted, permission revoked).
     */
    suspend fun updateThumbnail(documentId: String, onlyIfOutdated: Boolean): Boolean

    /**
     * Removes an entry from the list (« Retirer des récents »): its row, with the page saved in
     * it, its persisted read permission and its thumbnail file. The document itself is never
     * touched. A permission that was never persisted and a thumbnail file already gone are not
     * errors. Its local copy (ADR 0033) is deleted too, unless another entry uses the same copy.
     *
     * @param documentId the entry.
     * @param openedAt when given, the entry is removed only if it was last opened at this date:
     *   a document opened again after the removal was asked (undo delay of the library) stays.
     * @return whether an entry was removed; `false` when it is not in the list, was opened again
     *   since [openedAt], or could not be removed (storage unavailable).
     */
    suspend fun remove(documentId: String, openedAt: Instant? = null): Boolean

    /**
     * Removes every entry (« Vider les récents »), each one as [remove] does.
     *
     * @return the number of entries removed; 0 when the list was already empty.
     */
    suspend fun clear(): Int

    /**
     * Removes the entries whose document cannot be read any more because the temporary access it
     * was received with is gone (`ContentResolver` grant of « Ouvrir avec » or « Partager »,
     * ADR 0015 amended), each one as [remove] does: row, saved page, rotation and thumbnail.
     *
     * An entry stays when its permission is persisted (picked in the system picker: such a
     * document that was deleted or moved keeps the V8 error screen, ADR 0016), when the system
     * still grants this app access to its URI, or when it was opened since the process started.
     * Entries recorded before the kind of access was stored are told apart by the persisted
     * permissions the system lists. Nothing is thrown when the storage is unavailable.
     *
     * An entry that has a local copy (ADR 0033) stays as long as the file of its copy exists.
     *
     * @return the number of entries removed; 0 when none was dead or the storage failed.
     */
    suspend fun purgeInaccessible(): Int

    /**
     * Copies the document of a temporary entry ([RecentDocument.isTemporary]) so that it stays
     * readable once its temporary access ends (ADR 0033). The bytes are copied as they are, in one
     * pass that also computes their SHA-256: an encrypted document stays encrypted. When a copy of
     * the same content already exists, it is reused instead. The copy is written to a temporary
     * file first and moved into place only once complete; a failure or a cancellation leaves no
     * partial file. An existing file is never overwritten.
     *
     * The entry keeps its URI, name, page, rotation and thumbnail; only where it is read from
     * changes ([readableUri]).
     *
     * @param uri the URI the document was received with, while its access is still granted.
     * @param folder tree URI of the folder chosen by the user, or `null` for the private storage.
     * @return what was done; never throws.
     */
    suspend fun keepLocalCopy(uri: String, folder: String?): LocalCopyResult

    /**
     * Where to read the document of [uri] from: the URI of its local copy when the entry has one,
     * otherwise [uri] itself (also when it is not in the list).
     */
    suspend fun readableUri(uri: String): String

    /** Bytes taken by the local copies, each file counted once; emits again on every change. */
    val localCopiesSize: Flow<Long>

    /**
     * Deletes every local copy (« Supprimer les copies », ADR 0033). An entry that relied on a copy
     * becomes temporary again; it then stays only if its temporary access still holds (as
     * [purgeInaccessible] decides), otherwise it is removed like any dead entry.
     *
     * @return the number of entries removed from the list.
     */
    suspend fun deleteLocalCopies(): Int
}
