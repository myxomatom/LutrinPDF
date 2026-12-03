// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.recents

import java.io.File

/**
 * A document copied to a temporary file of the app, its digest known, not yet in place
 * (ADR 0033).
 *
 * @property file the temporary file, in the cache directory of the app; deleted by
 *   [LocalCopyStore.discard].
 * @property sha256 SHA-256 of the content, in lowercase hexadecimal.
 * @property size number of bytes copied.
 */
internal data class StagedCopy(val file: File, val sha256: String, val size: Long)

/** What became of the first step of a copy: reading the document into a temporary file. */
internal sealed interface StageResult {
    /** The document is in [copy], complete. */
    data class Staged(val copy: StagedCopy) : StageResult

    /** The document is larger than the limit: nothing is kept. */
    data object TooLarge : StageResult

    /** The storage ran short of free space: nothing is kept. */
    data object NotEnoughSpace : StageResult

    /** The document could not be read, or the file not written: nothing is kept. */
    data object Failed : StageResult
}

/** What became of the second step of a copy: putting the temporary file in place. */
internal sealed interface PlaceResult {
    /** The copy is in place, readable from [uri]. */
    data class Placed(val uri: String) : PlaceResult

    /** The chosen folder is deleted or no longer granted: nothing was written to it. */
    data object FolderUnavailable : PlaceResult

    /** The copy could not be written: nothing is left behind. */
    data object Failed : PlaceResult
}

/**
 * Where the local copies of documents received with a temporary access are written (ADR 0033):
 * the private storage of the app, or a folder chosen by the user. A copy is made in two steps,
 * so that the repository can look for an existing copy of the same content between them: [stage]
 * reads the document into a temporary file while computing its digest, then [place] puts that
 * file where the copies go, or [discard] drops it.
 *
 * Every function runs its I/O on the injected I/O dispatcher, never logs a name or a path, and
 * leaves no partial file behind on a failure or a cancellation.
 */
internal interface LocalCopyStore {
    /**
     * Copies the bytes of [sourceUri], as they are, into a temporary file, computing their SHA-256
     * in the same pass. An encrypted document stays encrypted: nothing is ever decrypted.
     *
     * @param sourceUri the document, while its access is granted.
     * @param expectedSize its size as its provider gives it, to refuse at once a document too
     *   large or a storage too full; `null` when unknown, the limits then being checked as the
     *   bytes come.
     */
    suspend fun stage(sourceUri: String, expectedSize: Long?): StageResult

    /**
     * Puts [staged] where the copies go. A file that exists already is never overwritten.
     *
     * @param staged the result of [stage]; its temporary file is left to [discard].
     * @param name name of the document, without extension, for the file of the copy.
     * @param folder tree URI of the folder chosen by the user, or `null` for the private storage.
     */
    suspend fun place(staged: StagedCopy, name: String, folder: String?): PlaceResult

    /** Deletes the temporary file of [staged], if it is still there. */
    suspend fun discard(staged: StagedCopy)

    /** Whether the copy read from [copyUri] still exists. Never throws. */
    suspend fun exists(copyUri: String): Boolean

    /** Deletes the copy read from [copyUri]; a copy already gone is not an error. */
    suspend fun delete(copyUri: String)
}
