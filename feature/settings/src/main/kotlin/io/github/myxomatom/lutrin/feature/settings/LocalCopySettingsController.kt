// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.feature.settings

import io.github.myxomatom.lutrin.core.domain.localcopy.CheckLocalCopyFolderUseCase
import io.github.myxomatom.lutrin.core.domain.localcopy.ChooseLocalCopyFolderUseCase
import io.github.myxomatom.lutrin.core.domain.localcopy.DeleteLocalCopiesUseCase
import io.github.myxomatom.lutrin.core.domain.localcopy.GetLocalCopyFolderNameUseCase
import io.github.myxomatom.lutrin.core.domain.localcopy.ObserveLocalCopiesSizeUseCase
import io.github.myxomatom.lutrin.core.domain.localcopy.ObserveLocalCopySettingsUseCase
import io.github.myxomatom.lutrin.core.domain.localcopy.SetLocalCopyEnabledUseCase
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * What the settings show of the local copy of documents received with a temporary access
 * (ADR 0033).
 *
 * @property enabled whether such documents are copied; off by default.
 * @property folderName name of the folder chosen for the copies, or `null` for the private
 *   storage of the app (also while the name of a chosen folder is unknown, see [usesFolder]).
 * @property usesFolder whether a folder chosen by the user receives the copies.
 * @property folderLost whether the chosen folder was found gone, the copies going back to the
 *   private storage: the screen tells the user until they choose a location again.
 * @property sizeBytes bytes taken by the copies; « Supprimer les copies » is disabled at 0.
 */
data class LocalCopyUiState(
    val enabled: Boolean = false,
    val folderName: String? = null,
    val usesFolder: Boolean = false,
    val folderLost: Boolean = false,
    val sizeBytes: Long = 0L,
)

/**
 * The settings of the local copy for [SettingsViewModel] (ADR 0033): one dependency for the
 * ViewModel instead of seven use cases.
 *
 * @param observeSettings reads the option and the location.
 * @param setEnabled turns the option on or off.
 * @param chooseFolder stores the location, and the permission of a chosen folder.
 * @param checkFolder goes back to the private storage when the chosen folder is gone.
 * @param getFolderName names the chosen folder.
 * @param observeSize the bytes taken by the copies.
 * @param deleteCopies deletes every copy.
 */
@Suppress("LongParameterList") // Use cases injected by Hilt.
class LocalCopySettingsController @Inject constructor(
    private val observeSettings: ObserveLocalCopySettingsUseCase,
    private val setEnabled: SetLocalCopyEnabledUseCase,
    private val chooseFolder: ChooseLocalCopyFolderUseCase,
    private val checkFolder: CheckLocalCopyFolderUseCase,
    private val getFolderName: GetLocalCopyFolderNameUseCase,
    private val observeSize: ObserveLocalCopiesSizeUseCase,
    private val deleteCopies: DeleteLocalCopiesUseCase,
) {
    /** What the settings show, then every change; a size that cannot be read shows as 0. */
    val state: Flow<LocalCopyUiState> =
        combine(
            observeSettings(),
            observeSettings().map {
                it.folder
            }.distinctUntilChanged().map { folder -> folder?.let { getFolderName(it) } },
            observeSize().catch { emit(0L) },
        ) { settings, folderName, size ->
            LocalCopyUiState(
                enabled = settings.enabled,
                folderName = folderName.takeIf { settings.folder != null },
                usesFolder = settings.folder != null,
                folderLost = settings.folderLost,
                sizeBytes = size,
            )
        }

    /** Checks that the chosen folder is still there; goes back to the private storage otherwise. */
    suspend fun check() {
        checkFolder()
    }

    /** @param enabled whether documents received with a temporary access are copied. */
    suspend fun setEnabled(enabled: Boolean) {
        setEnabled.invoke(enabled)
    }

    /**
     * @param folder tree URI returned by the folder picker, or `null` for the private storage.
     * @return whether the location changed.
     */
    suspend fun choose(folder: String?): Boolean = chooseFolder(folder)

    /** Deletes every copy; the entries whose access has ended leave the recent list. */
    suspend fun deleteCopies() {
        deleteCopies.invoke()
    }
}

/**
 * What the rows of the local copy change (ADR 0033).
 *
 * @property onEnabledChange called with the new value of « Garder une copie des documents reçus ».
 * @property onPickFolder called when the user wants to choose a folder: the screen opens the
 *   folder picker of the system.
 * @property onUsePrivateStorage called when the user chooses the private storage of the app.
 * @property onDeleteCopies called once the user confirmed « Supprimer les copies ».
 */
class LocalCopyActions(
    val onEnabledChange: (Boolean) -> Unit = {},
    val onPickFolder: () -> Unit = {},
    val onUsePrivateStorage: () -> Unit = {},
    val onDeleteCopies: () -> Unit = {},
)
