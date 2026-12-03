// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.domain.localcopy

import kotlinx.coroutines.flow.Flow

/**
 * The settings of the local copy of documents received with a temporary access (F11, ADR 0033).
 *
 * @property enabled whether such a document is copied once it has opened. Off by default, for
 *   privacy: nothing the user received is kept unless they ask for it.
 * @property folder the `content://` tree URI of the folder chosen by the user
 *   (`ACTION_OPEN_DOCUMENT_TREE`), or `null` for the private storage of the app.
 * @property folderLost whether the chosen folder was found deleted or no longer granted, so that
 *   the copies went back to the private storage: the settings tell the user until they choose a
 *   location again.
 */
data class LocalCopySettings(
    val enabled: Boolean = DEFAULT_ENABLED,
    val folder: String? = null,
    val folderLost: Boolean = false,
) {
    /** Default values. */
    companion object {
        /** No copy until the user turns the option on (ADR 0033). */
        const val DEFAULT_ENABLED: Boolean = false
    }
}

/** Reads and writes the [LocalCopySettings]. Implemented in `core:data` with DataStore. */
interface LocalCopySettingsRepository {
    /** Current settings, then every change; the defaults when nothing is stored. */
    val settings: Flow<LocalCopySettings>

    /**
     * Turns the local copy on or off. Turning it off copies nothing more; the copies already made
     * stay until the user deletes them (ADR 0033).
     *
     * @param enabled whether documents received with a temporary access are copied.
     */
    suspend fun setEnabled(enabled: Boolean)

    /**
     * Chooses where the next copies go, and forgets that a folder was lost.
     *
     * @param folder tree URI of a folder whose permission is persisted, or `null` for the private
     *   storage of the app.
     */
    suspend fun setFolder(folder: String?)

    /**
     * Goes back to the private storage because the chosen folder is deleted or no longer granted,
     * and remembers it ([LocalCopySettings.folderLost]) so that the user is told.
     */
    suspend fun markFolderLost()
}

/**
 * The folders the user chooses for the copies (`ACTION_OPEN_DOCUMENT_TREE`): their persisted
 * permissions and whether they can still be written to. Implemented in `core:data`.
 */
interface LocalCopyFolders {
    /**
     * Keeps the read and write permission on [folder] across restarts.
     *
     * @return whether the permission is persisted; `false` when the grant does not allow it.
     */
    suspend fun take(folder: String): Boolean

    /** Gives back the persisted permission on [folder]; nothing happens if there is none. */
    suspend fun release(folder: String)

    /**
     * Whether copies can still be written to [folder]: its permission is persisted and the folder
     * still exists. Never throws.
     */
    suspend fun isUsable(folder: String): Boolean

    /** The name of [folder] to show, or `null` when its provider does not give one. */
    suspend fun name(folder: String): String?
}

/** What became of a request to copy a document locally (ADR 0033). */
sealed interface LocalCopyResult {
    /** The document was copied: a new file now holds its content. */
    data object Copied : LocalCopyResult

    /** A copy of the same content (same SHA-256) already existed: the entry now uses it. */
    data object Reused : LocalCopyResult

    /** The option is off: nothing is copied. */
    data object Disabled : LocalCopyResult

    /**
     * Nothing to copy: the document is not in the recent list, its permission is persisted (picked
     * in the system picker), or it already has a copy.
     */
    data object NotNeeded : LocalCopyResult

    /** The document is larger than [MAX_LOCAL_COPY_BYTES]: it is not copied. */
    data object TooLarge : LocalCopyResult

    /** The storage has not enough free space for the copy: nothing is left behind. */
    data object NotEnoughSpace : LocalCopyResult

    /** The chosen folder is deleted or no longer granted: nothing was written to it. */
    data object FolderUnavailable : LocalCopyResult

    /** The document could not be read (access ended) or the copy failed: nothing is left behind. */
    data object Failed : LocalCopyResult
}

/**
 * Largest document copied locally: 512 MiB (ADR 0033). Well above the 200 MB document the reader
 * must open (`SPEC.md` §3), and low enough that one copy never fills the storage of a phone.
 */
const val MAX_LOCAL_COPY_BYTES: Long = 512L * 1024 * 1024
