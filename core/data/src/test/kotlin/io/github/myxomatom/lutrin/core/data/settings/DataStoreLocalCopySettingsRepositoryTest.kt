// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.myxomatom.lutrin.core.domain.localcopy.LocalCopySettings
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** Under Robolectric for the same reason as [DataStoreSettingsRepositoryTest]. */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class DataStoreLocalCopySettingsRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun TestScope.repository(file: File = File(folder.root, "settings.preferences_pb")) =
        DataStoreLocalCopySettingsRepository(
            PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file }),
        )

    @Test
    fun `the copy is off and private by default`() = runTest(UnconfinedTestDispatcher()) {
        val settings = repository().settings.first()

        assertThat(settings).isEqualTo(LocalCopySettings())
        assertThat(settings.enabled).isFalse()
    }

    @Test
    fun `stores the option and the folder`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()

        repository.setEnabled(true)
        repository.setFolder(FOLDER)

        assertThat(repository.settings.first()).isEqualTo(LocalCopySettings(enabled = true, folder = FOLDER))
    }

    @Test
    fun `a lost folder goes back to the private storage until a location is chosen`() =
        runTest(UnconfinedTestDispatcher()) {
            val repository = repository()
            repository.setFolder(FOLDER)

            repository.markFolderLost()
            assertThat(repository.settings.first()).isEqualTo(LocalCopySettings(folderLost = true))

            repository.setFolder(null)
            assertThat(repository.settings.first()).isEqualTo(LocalCopySettings())
        }

    private companion object {
        const val FOLDER = "content://com.android.externalstorage.documents/tree/primary%3ALutrin"
    }
}
