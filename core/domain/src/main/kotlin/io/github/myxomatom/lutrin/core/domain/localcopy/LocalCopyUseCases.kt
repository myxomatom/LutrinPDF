// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.domain.localcopy

import io.github.myxomatom.lutrin.core.domain.recents.RecentDocumentsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/**
 * Observes the settings of the local copy (ADR 0033).
 *
 * @param repository where the settings are stored.
 */
class ObserveLocalCopySettingsUseCase @Inject constructor(private val repository: LocalCopySettingsRepository) {
    /** @return the current settings, then every change. */
    operator fun invoke(): Flow<LocalCopySettings> = repository.settings
}

/**
 * Turns the local copy of documents received with a temporary access on or off (ADR 0033).
 *
 * @param repository where the settings are stored.
 */
class SetLocalCopyEnabledUseCase @Inject constructor(private val repository: LocalCopySettingsRepository) {
    /** @param enabled whether such documents are copied from now on. */
    suspend operator fun invoke(enabled: Boolean) {
        repository.setEnabled(enabled)
    }
}

/**
 * Chooses where the next copies go (ADR 0033): a folder picked by the user, whose permission is
 * then persisted, or the private storage of the app. The permission on the folder chosen before
 * is given back. The copies already made stay where they are.
 *
 * @param settings where the choice is stored.
 * @param folders the persisted permissions on folders.
 */
class ChooseLocalCopyFolderUseCase @Inject constructor(
    private val settings: LocalCopySettingsRepository,
    private val folders: LocalCopyFolders,
) {
    /**
     * @param folder tree URI returned by the folder picker, or `null` for the private storage.
     * @return whether the choice was stored; `false` when the permission on [folder] could not be
     *   persisted, the location then being unchanged.
     */
    suspend operator fun invoke(folder: String?): Boolean {
        if (folder != null && !folders.take(folder)) return false
        val previous = settings.settings.first().folder
        settings.setFolder(folder)
        if (previous != null && previous != folder) folders.release(previous)
        return true
    }
}

/**
 * Checks that the folder chosen for the copies can still be written to, and goes back to the
 * private storage when it cannot (deleted folder, permission revoked; ADR 0033). The settings then
 * tell the user ([LocalCopySettings.folderLost]).
 *
 * @param settings where the location is stored.
 * @param folders tells whether a folder is still usable.
 */
class CheckLocalCopyFolderUseCase @Inject constructor(
    private val settings: LocalCopySettingsRepository,
    private val folders: LocalCopyFolders,
) {
    /** @return whether the app had to go back to the private storage. */
    suspend operator fun invoke(): Boolean {
        val folder = settings.settings.first().folder ?: return false
        val lost = !folders.isUsable(folder)
        if (lost) {
            settings.markFolderLost()
            folders.release(folder)
        }
        return lost
    }
}

/**
 * The name of the folder chosen for the copies, to show in the settings (ADR 0033).
 *
 * @param folders asks the provider of the folder.
 */
class GetLocalCopyFolderNameUseCase @Inject constructor(private val folders: LocalCopyFolders) {
    /**
     * @param folder tree URI of the folder.
     * @return its name, or `null` when its provider gives none.
     */
    suspend operator fun invoke(folder: String): String? = folders.name(folder)
}

/**
 * Copies a document received with a temporary access, once it has opened, when the user turned
 * the option on (F11, ADR 0033). A document whose permission is persisted is never copied. When
 * the chosen folder cannot be written to, the app goes back to the private storage, tells the
 * user through the settings, and copies there.
 *
 * @param settings whether to copy, and where.
 * @param recents where the entry and its copy are stored.
 * @param folders gives back the permission of a lost folder.
 */
class KeepLocalCopyUseCase @Inject constructor(
    private val settings: LocalCopySettingsRepository,
    private val recents: RecentDocumentsRepository,
    private val folders: LocalCopyFolders,
) {
    /**
     * @param uri the URI the document was received with, while its access is still granted.
     * @return what was done; [LocalCopyResult.Disabled] when the option is off.
     */
    suspend operator fun invoke(uri: String): LocalCopyResult {
        val current = settings.settings.first()
        if (!current.enabled) return LocalCopyResult.Disabled
        return if (recents.findByUri(uri)?.isTemporary == true) copy(uri, current.folder) else LocalCopyResult.NotNeeded
    }

    /** Copies to [folder], or to the private storage when [folder] turns out to be lost. */
    private suspend fun copy(uri: String, folder: String?): LocalCopyResult {
        val result = recents.keepLocalCopy(uri, folder)
        if (folder == null || result != LocalCopyResult.FolderUnavailable) return result
        settings.markFolderLost()
        folders.release(folder)
        return recents.keepLocalCopy(uri, folder = null)
    }
}

/**
 * Observes the room taken by the local copies (ADR 0033), for the settings.
 *
 * @param recents where the copies are recorded.
 */
class ObserveLocalCopiesSizeUseCase @Inject constructor(private val recents: RecentDocumentsRepository) {
    /** @return the bytes taken by the copies, then every change. */
    operator fun invoke(): Flow<Long> = recents.localCopiesSize
}

/**
 * Deletes every local copy (« Supprimer les copies », ADR 0033). The entries that relied on a copy
 * are temporary again: those whose access has ended leave the list.
 *
 * @param recents where the copies are recorded.
 */
class DeleteLocalCopiesUseCase @Inject constructor(private val recents: RecentDocumentsRepository) {
    /** @return the number of entries removed from the list. */
    suspend operator fun invoke(): Int = recents.deleteLocalCopies()
}
