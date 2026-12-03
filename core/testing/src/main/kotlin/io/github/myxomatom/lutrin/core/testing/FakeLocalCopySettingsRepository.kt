// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.testing

import io.github.myxomatom.lutrin.core.domain.localcopy.LocalCopySettings
import io.github.myxomatom.lutrin.core.domain.localcopy.LocalCopySettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * In-memory [LocalCopySettingsRepository] for tests (ADR 0033).
 *
 * @param initial settings before any change.
 */
class FakeLocalCopySettingsRepository(initial: LocalCopySettings = LocalCopySettings()) : LocalCopySettingsRepository {
    private val state = MutableStateFlow(initial)

    /** Current settings; a [StateFlow], so tests can read [StateFlow.value] directly. */
    override val settings: StateFlow<LocalCopySettings> = state

    /** Changes the option in memory; [settings] emits the new value at once. */
    override suspend fun setEnabled(enabled: Boolean) {
        state.value = state.value.copy(enabled = enabled)
    }

    /** Changes the folder in memory and forgets that one was lost. */
    override suspend fun setFolder(folder: String?) {
        state.value = state.value.copy(folder = folder, folderLost = false)
    }

    /** Goes back to the private storage in memory, remembering that the folder was lost. */
    override suspend fun markFolderLost() {
        state.value = state.value.copy(folder = null, folderLost = true)
    }
}
