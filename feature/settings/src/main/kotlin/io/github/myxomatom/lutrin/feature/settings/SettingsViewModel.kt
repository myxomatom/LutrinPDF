// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.myxomatom.lutrin.core.domain.dispatchers.ApplicationScope
import io.github.myxomatom.lutrin.core.domain.recents.ClearRecentDocumentsUseCase
import io.github.myxomatom.lutrin.core.domain.recents.ObserveRecentDocumentsUseCase
import io.github.myxomatom.lutrin.core.domain.settings.AppLanguage
import io.github.myxomatom.lutrin.core.domain.settings.AppSettings
import io.github.myxomatom.lutrin.core.domain.settings.AppTheme
import io.github.myxomatom.lutrin.core.domain.settings.GetAppLanguageUseCase
import io.github.myxomatom.lutrin.core.domain.settings.ObserveSettingsUseCase
import io.github.myxomatom.lutrin.core.domain.settings.SetAppLanguageUseCase
import io.github.myxomatom.lutrin.core.domain.settings.SetAppThemeUseCase
import io.github.myxomatom.lutrin.core.domain.settings.SetDynamicColorUseCase
import io.github.myxomatom.lutrin.core.domain.settings.SetFollowDarkThemeUseCase
import io.github.myxomatom.lutrin.core.domain.settings.SetHideProtectedFromRecentsUseCase
import io.github.myxomatom.lutrin.core.domain.settings.SetIgnoreDocumentRestrictionsUseCase
import io.github.myxomatom.lutrin.core.domain.settings.SetKeepScreenOnUseCase
import io.github.myxomatom.lutrin.core.domain.settings.SetPagePreviewUseCase
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** How long the settings keep being observed after the screen stops (configuration change). */
private const val STOP_TIMEOUT_MS = 5_000L

/**
 * What the settings screen (E3) shows.
 *
 * @property loading whether the stored settings are still being read.
 * @property dynamicColor whether colours follow the wallpaper.
 * @property pagePreview whether dragging the page slider of the reader previews the page aimed
 *   at, the document moving there only on release (ADR 0018).
 * @property ignoreDocumentRestrictions whether the reader copies the text and prints documents
 *   whose author forbids it (ADR 0024, ADR 0026); off by default.
 * @property recentCount number of documents in the recent list; « Vider les récents » is
 *   disabled at 0, and when the list cannot be read.
 * @property appTheme light, dark or the system theme for the interface (ADR 0028).
 * @property followDarkTheme whether documents turn to night while the app is dark, until colours
 *   are chosen in the reader (ADR 0028); off by default.
 * @property keepScreenOn whether the screen stays on while a document is shown (ADR 0029); off by
 *   default.
 * @property appLanguage the language chosen for the app (F19, ADR 0029); `null` while it is read,
 *   and when the system does not let the app choose its language (before Android 13): the row is
 *   then not shown.
 * @property hideProtectedFromRecents whether a document opened with its password hides its preview in
 *   the recent apps and blocks screenshots while it is read (S4, ADR 0017); on by default.
 * @property localCopy the local copy of documents received with a temporary access (ADR 0033).
 */
data class SettingsUiState(
    val loading: Boolean = true,
    val dynamicColor: Boolean = AppSettings.DEFAULT_DYNAMIC_COLOR,
    val pagePreview: Boolean = AppSettings.DEFAULT_PAGE_PREVIEW,
    val ignoreDocumentRestrictions: Boolean = AppSettings.DEFAULT_IGNORE_DOCUMENT_RESTRICTIONS,
    val recentCount: Int = 0,
    val appTheme: AppTheme = AppSettings.DEFAULT_APP_THEME,
    val followDarkTheme: Boolean = false,
    val keepScreenOn: Boolean = AppSettings.DEFAULT_KEEP_SCREEN_ON,
    val appLanguage: AppLanguage? = null,
    val hideProtectedFromRecents: Boolean = AppSettings.DEFAULT_HIDE_PROTECTED_FROM_RECENTS,
    val localCopy: LocalCopyUiState = LocalCopyUiState(),
)

/**
 * State holder of the settings screen (E3).
 *
 * @param observeSettings reads the stored settings.
 * @param setDynamicColor stores the dynamic colour choice.
 * @param setPagePreview stores the page preview choice of the reader's slider.
 * @param observeRecentDocuments counts the recent documents.
 * @param clearRecentDocuments empties the recent list (« Vider les récents », ADR 0016).
 * @param applicationScope where the clearing runs: leaving the screen at once never stops it
 *   half-way.
 * @param setIgnoreDocumentRestrictions stores whether the restrictions of documents are ignored.
 * @param setAppTheme stores the theme of the interface (ADR 0028).
 * @param setFollowDarkTheme stores whether documents follow the dark theme (ADR 0028).
 * @param setKeepScreenOn stores whether the screen stays on in the reader (ADR 0029).
 * @param setHideProtectedFromRecents stores whether protected documents are hidden from the recent apps
 *   (S4, ADR 0017).
 * @param getAppLanguage reads the language chosen for the app, kept by the system (ADR 0029).
 * @param setAppLanguage changes the language of the app (ADR 0029).
 * @param localCopy the settings of the local copy (ADR 0033).
 */
// Dependencies injected by Hilt; one handler per row of the screen, each a single line.
@Suppress("LongParameterList", "TooManyFunctions")
@HiltViewModel
class SettingsViewModel @Inject constructor(
    observeSettings: ObserveSettingsUseCase,
    private val setDynamicColor: SetDynamicColorUseCase,
    private val setPagePreview: SetPagePreviewUseCase,
    observeRecentDocuments: ObserveRecentDocumentsUseCase,
    private val clearRecentDocuments: ClearRecentDocumentsUseCase,
    @param:ApplicationScope private val applicationScope: CoroutineScope,
    private val setIgnoreDocumentRestrictions: SetIgnoreDocumentRestrictionsUseCase,
    private val setAppTheme: SetAppThemeUseCase,
    private val setFollowDarkTheme: SetFollowDarkThemeUseCase,
    private val setKeepScreenOn: SetKeepScreenOnUseCase,
    private val setHideProtectedFromRecents: SetHideProtectedFromRecentsUseCase,
    private val getAppLanguage: GetAppLanguageUseCase,
    private val setAppLanguage: SetAppLanguageUseCase,
    private val localCopy: LocalCopySettingsController,
) : ViewModel() {
    /** The language of the app, kept by the system; `null` until read, and when it cannot be chosen. */
    private val appLanguage = MutableStateFlow<AppLanguage?>(null)

    /** Current state of the screen. */
    val uiState: StateFlow<SettingsUiState> =
        combine(
            observeSettings(),
            // A list that cannot be read cannot be cleared either: the action is disabled.
            observeRecentDocuments().map { it.size }.catch { emit(0) },
            appLanguage,
            localCopy.state,
        ) { settings, recentCount, language, copies ->
            SettingsUiState(
                loading = false,
                dynamicColor = settings.dynamicColor,
                pagePreview = settings.pagePreview,
                ignoreDocumentRestrictions = settings.ignoreDocumentRestrictions,
                recentCount = recentCount,
                appTheme = settings.appTheme,
                followDarkTheme = settings.documentColors.followDarkTheme,
                keepScreenOn = settings.keepScreenOn,
                appLanguage = language,
                hideProtectedFromRecents = settings.hideProtectedFromRecents,
                localCopy = copies,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SettingsUiState())

    init {
        viewModelScope.launch { appLanguage.value = getAppLanguage() }
        // A folder deleted, or whose access was revoked, since the last copy: told at once.
        viewModelScope.launch { localCopy.check() }
    }

    /**
     * Turns dynamic colours on or off; the whole app follows at once.
     *
     * @param enabled whether colours follow the wallpaper.
     */
    fun onDynamicColorChange(enabled: Boolean) {
        viewModelScope.launch { setDynamicColor(enabled) }
    }

    /**
     * Chooses the theme of the interface; the whole app follows at once (ADR 0028). The colours
     * of the documents do not change, unless they follow the dark theme.
     *
     * @param theme light, dark or the theme of the system.
     */
    fun onAppThemeChange(theme: AppTheme) {
        viewModelScope.launch { setAppTheme(theme) }
    }

    /**
     * Chooses whether documents turn to night while the app is dark (ADR 0028). Turning it on
     * forgets the colours chosen in the reader, so that it applies at once.
     *
     * @param enabled whether documents follow the dark theme of the app.
     */
    fun onFollowDarkThemeChange(enabled: Boolean) {
        viewModelScope.launch { setFollowDarkTheme(enabled) }
    }

    /**
     * Chooses whether the screen stays on while a document is shown (ADR 0029); an open reader
     * follows at once.
     *
     * @param enabled whether the reader keeps the screen awake.
     */
    fun onKeepScreenOnChange(enabled: Boolean) {
        viewModelScope.launch { setKeepScreenOn(enabled) }
    }

    /**
     * Chooses whether a document opened with its password hides its preview in the recent apps and
     * blocks screenshots while it is read (S4, ADR 0017); an open reader follows at once.
     *
     * @param enabled whether such documents make the window secure.
     */
    fun onHideProtectedFromRecentsChange(enabled: Boolean) {
        viewModelScope.launch { setHideProtectedFromRecents(enabled) }
    }

    /**
     * Chooses the language of the app (F19, ADR 0029): the system keeps the choice and restarts the
     * screens of the app in it. Ignored when the language cannot be chosen (before Android 13).
     *
     * @param language French, English or the language of the system.
     */
    fun onAppLanguageChange(language: AppLanguage) {
        // Shown at once; the system then restarts the screens of the app in the new language. The
        // ViewModel survives that restart, so the call below is not cut short.
        if (appLanguage.value == null) return
        appLanguage.value = language
        viewModelScope.launch { setAppLanguage(language) }
    }

    /**
     * Turns the page preview of the reader's slider on or off (ADR 0018); every document, open or
     * not, follows at once.
     *
     * @param enabled whether dragging the slider previews the page and moves only on release.
     */
    fun onPagePreviewChange(enabled: Boolean) {
        viewModelScope.launch { setPagePreview(enabled) }
    }

    /**
     * Chooses whether the reader copies the text and prints documents whose author forbids it
     * (ADR 0024, ADR 0026); an open document follows at once.
     *
     * @param enabled whether the copy and print restrictions of documents are ignored.
     */
    fun onIgnoreDocumentRestrictionsChange(enabled: Boolean) {
        viewModelScope.launch { setIgnoreDocumentRestrictions(enabled) }
    }

    /**
     * Empties the recent list, once the user confirmed it: every entry, its saved page, its
     * persisted permission and its thumbnail. The documents themselves are not touched.
     */
    fun onClearRecents() {
        applicationScope.launch { clearRecentDocuments() }
    }

    /**
     * Turns the local copy of documents received with a temporary access on or off (ADR 0033).
     * Turning it off keeps the copies already made: « Supprimer les copies » deletes them.
     *
     * @param enabled whether such documents are copied from now on.
     */
    fun onLocalCopyChange(enabled: Boolean) {
        viewModelScope.launch { localCopy.setEnabled(enabled) }
    }

    /**
     * Chooses where the next copies go (ADR 0033). A folder whose permission cannot be kept is
     * ignored: the location stays as it was.
     *
     * @param folder tree URI returned by the folder picker, or `null` for the private storage.
     */
    fun onLocalCopyFolderChosen(folder: String?) {
        viewModelScope.launch { localCopy.choose(folder) }
    }

    /**
     * Deletes every local copy, once the user confirmed it (ADR 0033). Runs in the application
     * scope: leaving the screen at once never stops it half-way.
     */
    fun onDeleteLocalCopies() {
        applicationScope.launch { localCopy.deleteCopies() }
    }
}
