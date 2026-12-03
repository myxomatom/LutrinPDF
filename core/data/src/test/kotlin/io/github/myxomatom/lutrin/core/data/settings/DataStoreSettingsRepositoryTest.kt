// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.github.myxomatom.lutrin.core.domain.settings.AppSettings
import io.github.myxomatom.lutrin.core.domain.settings.AppTheme
import io.github.myxomatom.lutrin.core.domain.settings.DocumentColorMode
import io.github.myxomatom.lutrin.core.domain.settings.DocumentColors
import io.github.myxomatom.lutrin.core.domain.settings.FitMode
import io.github.myxomatom.lutrin.core.domain.settings.ScrollMode
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * Runs under Robolectric on purpose: DataStore replaces its file with `Files.move` only when
 * `Build.VERSION.SDK_INT` is at least 26, and falls back to `File.renameTo` otherwise. On a plain
 * JVM the stubbed SDK_INT is 0, and `renameTo` cannot overwrite a file on Windows, so every
 * second write failed there.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class DataStoreSettingsRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun TestScope.repository(file: File = File(folder.root, "settings.preferences_pb")) =
        DataStoreSettingsRepository(
            PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file }),
        )

    @Test
    fun `reads the defaults when nothing is stored`() = runTest(UnconfinedTestDispatcher()) {
        val settings = repository().settings.first()

        assertThat(settings).isEqualTo(AppSettings())
        assertThat(settings.dynamicColor).isTrue()
        assertThat(settings.scrollMode).isEqualTo(ScrollMode.CONTINUOUS)
        assertThat(settings.pagePreview).isTrue()
    }

    @Test
    fun `stores the dynamic colour choice and emits every change`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()

        repository.settings.test {
            assertThat(awaitItem().dynamicColor).isTrue()
            repository.setDynamicColor(false)
            assertThat(awaitItem().dynamicColor).isFalse()
            repository.setDynamicColor(true)
            assertThat(awaitItem().dynamicColor).isTrue()
        }
    }

    @Test
    fun `does not emit again when the value does not change`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()

        repository.settings.test {
            assertThat(awaitItem().dynamicColor).isTrue()
            repository.setDynamicColor(true)
            expectNoEvents()
        }
    }

    @Test
    fun `keeps the choice in the file`() = runTest(UnconfinedTestDispatcher()) {
        val file = File(folder.root, "kept.preferences_pb")
        // DataStore allows one active instance per file: close the first one before reopening.
        val firstScope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        DataStoreSettingsRepository(PreferenceDataStoreFactory.create(scope = firstScope, produceFile = { file }))
            .setDynamicColor(false)
        firstScope.cancel()

        assertThat(file.exists()).isTrue()
        assertThat(repository(file).settings.first().dynamicColor).isFalse()
    }

    @Test
    fun `stores the scroll mode and emits every change`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()

        repository.settings.test {
            assertThat(awaitItem().scrollMode).isEqualTo(ScrollMode.CONTINUOUS)
            repository.setScrollMode(ScrollMode.PAGED)
            assertThat(awaitItem()).isEqualTo(AppSettings(dynamicColor = true, scrollMode = ScrollMode.PAGED))
            repository.setScrollMode(ScrollMode.CONTINUOUS)
            assertThat(awaitItem().scrollMode).isEqualTo(ScrollMode.CONTINUOUS)
        }
    }

    @Test
    fun `changing one setting keeps the other`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()

        repository.setScrollMode(ScrollMode.PAGED)
        repository.setDynamicColor(false)

        val expected = AppSettings(dynamicColor = false, scrollMode = ScrollMode.PAGED)
        assertThat(repository.settings.first()).isEqualTo(expected)
    }

    @Test
    fun `keeps the scroll mode in the file`() = runTest(UnconfinedTestDispatcher()) {
        val file = File(folder.root, "scroll.preferences_pb")
        val firstScope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        DataStoreSettingsRepository(PreferenceDataStoreFactory.create(scope = firstScope, produceFile = { file }))
            .setScrollMode(ScrollMode.PAGED)
        firstScope.cancel()

        assertThat(repository(file).settings.first().scrollMode).isEqualTo(ScrollMode.PAGED)
    }

    @Test
    fun `an unknown stored scroll mode reads as the default`() = runTest(UnconfinedTestDispatcher()) {
        val file = File(folder.root, "odd.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
        // A value written by a future version, or a damaged file.
        dataStore.edit { it[stringPreferencesKey("scroll_mode")] = "spiral" }

        assertThat(DataStoreSettingsRepository(dataStore).settings.first().scrollMode).isEqualTo(ScrollMode.CONTINUOUS)
    }

    @Test
    fun `stored values of the scroll modes are stable`() {
        // Written on the users' devices: changing them would reset everyone's choice.
        assertThat(ScrollMode.CONTINUOUS.storedValue).isEqualTo("continuous")
        assertThat(ScrollMode.PAGED.storedValue).isEqualTo("paged")
        assertThat(ScrollMode.entries.map { scrollModeOf(it.storedValue) }).isEqualTo(ScrollMode.entries)
        assertThat(scrollModeOf(null)).isEqualTo(ScrollMode.CONTINUOUS)
    }

    @Test
    fun `stores the page preview choice and emits every change`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()

        repository.settings.test {
            assertThat(awaitItem().pagePreview).isTrue()
            repository.setPagePreview(false)
            assertThat(awaitItem()).isEqualTo(AppSettings(pagePreview = false))
            repository.setPagePreview(true)
            assertThat(awaitItem().pagePreview).isTrue()
        }
    }

    @Test
    fun `changing the page preview keeps the other settings`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()

        repository.setScrollMode(ScrollMode.PAGED)
        repository.setDynamicColor(false)
        repository.setPagePreview(false)

        val expected = AppSettings(dynamicColor = false, scrollMode = ScrollMode.PAGED, pagePreview = false)
        assertThat(repository.settings.first()).isEqualTo(expected)
    }

    @Test
    fun `keeps the page preview choice in the file`() = runTest(UnconfinedTestDispatcher()) {
        val file = File(folder.root, "preview.preferences_pb")
        val firstScope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        DataStoreSettingsRepository(PreferenceDataStoreFactory.create(scope = firstScope, produceFile = { file }))
            .setPagePreview(false)
        firstScope.cancel()

        assertThat(repository(file).settings.first().pagePreview).isFalse()
    }

    @Test
    fun `the page preview is stored under a stable key`() = runTest(UnconfinedTestDispatcher()) {
        // Written on the users' devices: renaming the key would turn the preview back on for everyone.
        val file = File(folder.root, "key.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
        dataStore.edit { it[booleanPreferencesKey("page_preview")] = false }

        assertThat(DataStoreSettingsRepository(dataStore).settings.first().pagePreview).isFalse()
    }

    @Test
    fun `stores the copy restriction choice and emits every change`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()

        repository.settings.test {
            assertThat(awaitItem().ignoreDocumentRestrictions).isFalse()
            repository.setIgnoreDocumentRestrictions(true)
            assertThat(awaitItem()).isEqualTo(AppSettings(ignoreDocumentRestrictions = true))
            repository.setIgnoreDocumentRestrictions(false)
            assertThat(awaitItem().ignoreDocumentRestrictions).isFalse()
        }
    }

    @Test
    fun `a file written before the copy restriction setting reads it as respected`() =
        runTest(UnconfinedTestDispatcher()) {
            // No migration: a file of an older version has every other key, but not this one.
            val file = File(folder.root, "older.preferences_pb")
            val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
            dataStore.edit {
                it[booleanPreferencesKey("dynamic_color")] = false
                it[booleanPreferencesKey("page_preview")] = false
            }

            val settings = DataStoreSettingsRepository(dataStore).settings.first()

            assertThat(settings).isEqualTo(AppSettings(dynamicColor = false, pagePreview = false))
            assertThat(settings.ignoreDocumentRestrictions).isFalse()
        }

    @Test
    fun `the copy restriction choice is stored under a stable key`() = runTest(UnconfinedTestDispatcher()) {
        // Written on the users' devices: renaming the key would silently respect the restriction again.
        val file = File(folder.root, "copy.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
        dataStore.edit { it[booleanPreferencesKey("ignore_copy_restriction")] = true }

        assertThat(DataStoreSettingsRepository(dataStore).settings.first().ignoreDocumentRestrictions).isTrue()
    }

    @Test
    fun `changing the copy restriction keeps the other settings`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()

        repository.setScrollMode(ScrollMode.PAGED)
        repository.setIgnoreDocumentRestrictions(true)

        val expected = AppSettings(scrollMode = ScrollMode.PAGED, ignoreDocumentRestrictions = true)
        assertThat(repository.settings.first()).isEqualTo(expected)
    }

    @Test
    fun `stores the app theme and emits every change`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()

        repository.settings.test {
            assertThat(awaitItem().appTheme).isEqualTo(AppTheme.SYSTEM)
            repository.setAppTheme(AppTheme.DARK)
            assertThat(awaitItem()).isEqualTo(AppSettings(appTheme = AppTheme.DARK))
            repository.setAppTheme(AppTheme.LIGHT)
            assertThat(awaitItem().appTheme).isEqualTo(AppTheme.LIGHT)
            repository.setAppTheme(AppTheme.SYSTEM)
            assertThat(awaitItem()).isEqualTo(AppSettings())
        }
    }

    @Test
    fun `stores the document colours, and forgets them`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()

        repository.settings.test {
            assertThat(awaitItem().documentColors).isEqualTo(DocumentColors())
            repository.setDocumentColorMode(DocumentColorMode.SEPIA)
            assertThat(awaitItem().documentColors).isEqualTo(DocumentColors(chosen = DocumentColorMode.SEPIA))
            repository.setDocumentColorMode(DocumentColorMode.NORMAL)
            assertThat(awaitItem().documentColors.chosen).isEqualTo(DocumentColorMode.NORMAL)
            repository.setDocumentColorMode(null)
            assertThat(awaitItem()).isEqualTo(AppSettings())
        }
    }

    @Test
    fun `stores the dark theme follow and keeps the other settings`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()

        repository.setAppTheme(AppTheme.DARK)
        repository.setDocumentColorMode(DocumentColorMode.NIGHT)
        repository.setFollowDarkTheme(true)

        val expected =
            AppSettings(
                appTheme = AppTheme.DARK,
                documentColors = DocumentColors(chosen = DocumentColorMode.NIGHT, followDarkTheme = true),
            )
        assertThat(repository.settings.first()).isEqualTo(expected)
        repository.setFollowDarkTheme(false)
        assertThat(repository.settings.first().documentColors.followDarkTheme).isFalse()
    }

    @Test
    fun `keeps the theme and the document colours in the file`() = runTest(UnconfinedTestDispatcher()) {
        val file = File(folder.root, "colors.preferences_pb")
        val firstScope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        DataStoreSettingsRepository(PreferenceDataStoreFactory.create(scope = firstScope, produceFile = { file }))
            .run {
                setAppTheme(AppTheme.LIGHT)
                setDocumentColorMode(DocumentColorMode.NIGHT)
                setFollowDarkTheme(true)
            }
        firstScope.cancel()

        val settings = repository(file).settings.first()

        assertThat(settings.appTheme).isEqualTo(AppTheme.LIGHT)
        assertThat(settings.documentColors).isEqualTo(DocumentColors(DocumentColorMode.NIGHT, followDarkTheme = true))
    }

    @Test
    fun `theme and colours are stored under stable keys and values`() = runTest(UnconfinedTestDispatcher()) {
        // Written on the devices of the users: renaming a key or a value would reset every choice.
        val file = File(folder.root, "stable.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
        dataStore.edit {
            it[stringPreferencesKey("app_theme")] = "dark"
            it[stringPreferencesKey("document_colors")] = "sepia"
            it[booleanPreferencesKey("follow_dark_theme")] = true
        }

        val settings = DataStoreSettingsRepository(dataStore).settings.first()

        assertThat(settings.appTheme).isEqualTo(AppTheme.DARK)
        assertThat(settings.documentColors).isEqualTo(DocumentColors(DocumentColorMode.SEPIA, followDarkTheme = true))
        assertThat(AppTheme.entries.map { it.storedValue }).containsExactly("light", "dark", "system").inOrder()
        assertThat(DocumentColorMode.entries.map { it.storedValue })
            .containsExactly("normal", "night", "sepia")
            .inOrder()
    }

    @Test
    fun `unknown stored theme and colours read as the defaults`() = runTest(UnconfinedTestDispatcher()) {
        // Values written by a future version, or a damaged file.
        val file = File(folder.root, "unknown.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
        dataStore.edit {
            it[stringPreferencesKey("app_theme")] = "purple"
            it[stringPreferencesKey("document_colors")] = "negative"
        }

        assertThat(DataStoreSettingsRepository(dataStore).settings.first()).isEqualTo(AppSettings())
    }

    @Test
    fun `stores the fit mode, the screen and the orientation and keeps the other settings`() =
        runTest(UnconfinedTestDispatcher()) {
            val repository = repository()

            repository.setFitMode(FitMode.PAGE)
            repository.setKeepScreenOn(true)
            repository.setLockOrientation(true)

            assertThat(repository.settings.first())
                .isEqualTo(AppSettings(chosenFitMode = FitMode.PAGE, keepScreenOn = true, lockOrientation = true))
        }

    @Test
    fun `no fit mode is chosen, the screen sleeps and the orientation is free until the user decides`() =
        runTest(UnconfinedTestDispatcher()) {
            val settings = repository().settings.first()

            assertThat(settings.chosenFitMode).isNull()
            assertThat(settings.keepScreenOn).isFalse()
            assertThat(settings.lockOrientation).isFalse()
        }

    @Test
    fun `hiding protected documents is on by default and can be turned off`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()
        assertThat(repository.settings.first().hideProtectedFromRecents).isTrue()

        repository.setHideProtectedFromRecents(false)

        assertThat(repository.settings.first()).isEqualTo(AppSettings(hideProtectedFromRecents = false))
    }

    @Test
    fun `hiding protected documents is stored under a stable key`() = runTest(UnconfinedTestDispatcher()) {
        val file = File(folder.root, "hide-stable.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
        dataStore.edit { it[booleanPreferencesKey("hide_protected_from_recents")] = false }

        assertThat(DataStoreSettingsRepository(dataStore).settings.first().hideProtectedFromRecents).isFalse()
    }

    @Test
    fun `keeps the reading options in the file`() = runTest(UnconfinedTestDispatcher()) {
        val file = File(folder.root, "reading.preferences_pb")
        val firstScope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        DataStoreSettingsRepository(PreferenceDataStoreFactory.create(scope = firstScope, produceFile = { file }))
            .run {
                setFitMode(FitMode.WIDTH)
                setKeepScreenOn(true)
                setLockOrientation(true)
            }
        firstScope.cancel()

        val settings = repository(file).settings.first()

        assertThat(settings.chosenFitMode).isEqualTo(FitMode.WIDTH)
        assertThat(settings.keepScreenOn).isTrue()
        assertThat(settings.lockOrientation).isTrue()
    }

    @Test
    fun `reading options are stored under stable keys and values`() = runTest(UnconfinedTestDispatcher()) {
        val file = File(folder.root, "reading-stable.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
        dataStore.edit {
            it[stringPreferencesKey("fit_mode")] = "page"
            it[booleanPreferencesKey("keep_screen_on")] = true
            it[booleanPreferencesKey("lock_orientation")] = true
        }

        val settings = DataStoreSettingsRepository(dataStore).settings.first()

        assertThat(settings.chosenFitMode).isEqualTo(FitMode.PAGE)
        assertThat(settings.keepScreenOn).isTrue()
        assertThat(settings.lockOrientation).isTrue()
        assertThat(FitMode.entries.map { it.storedValue }).containsExactly("width", "page").inOrder()
    }

    @Test
    fun `an unknown stored fit mode reads as no choice`() = runTest(UnconfinedTestDispatcher()) {
        val file = File(folder.root, "fit-unknown.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
        dataStore.edit { it[stringPreferencesKey("fit_mode")] = "fill" }

        assertThat(DataStoreSettingsRepository(dataStore).settings.first().chosenFitMode).isNull()
    }
}
