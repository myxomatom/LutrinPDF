// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.myxomatom.lutrin.core.domain.localcopy.LocalCopySettings
import io.github.myxomatom.lutrin.core.domain.localcopy.LocalCopySettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * [LocalCopySettingsRepository] stored in the preferences file of the app, next to the other
 * settings (ADR 0033): never backed up nor sent anywhere (ADR 0004).
 *
 * @param dataStore the preferences file, shared with [DataStoreSettingsRepository].
 */
internal class DataStoreLocalCopySettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) : LocalCopySettingsRepository {
    override val settings: Flow<LocalCopySettings> =
        dataStore.data
            .map { preferences ->
                LocalCopySettings(
                    enabled = preferences[ENABLED] ?: LocalCopySettings.DEFAULT_ENABLED,
                    folder = preferences[FOLDER],
                    folderLost = preferences[FOLDER_LOST] ?: false,
                )
            }.distinctUntilChanged()

    override suspend fun setEnabled(enabled: Boolean) {
        dataStore.edit { it[ENABLED] = enabled }
    }

    override suspend fun setFolder(folder: String?) {
        dataStore.edit { preferences ->
            if (folder == null) preferences.remove(FOLDER) else preferences[FOLDER] = folder
            preferences.remove(FOLDER_LOST)
        }
    }

    override suspend fun markFolderLost() {
        dataStore.edit { preferences ->
            preferences.remove(FOLDER)
            preferences[FOLDER_LOST] = true
        }
    }

    private companion object {
        /** Key names are stored on the device: never rename them without a migration. */
        val ENABLED = booleanPreferencesKey("local_copy_enabled")

        /** Tree URI of the folder chosen for the copies; absent for the private storage. */
        val FOLDER = stringPreferencesKey("local_copy_folder")

        /** Whether the chosen folder was lost, until the user chooses a location again. */
        val FOLDER_LOST = booleanPreferencesKey("local_copy_folder_lost")
    }
}
