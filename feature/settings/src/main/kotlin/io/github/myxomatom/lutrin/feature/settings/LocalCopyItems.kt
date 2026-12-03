// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.feature.settings

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role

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

/**
 * The rows of the local copy in « Données et confidentialité » (ADR 0033): the option, off by
 * default and explained; when it is on, the location of the copies, with the warning of a lost
 * folder; and « Supprimer les copies », with the room they take, shown whenever copies exist
 * (the option may have been turned off since).
 */
@Composable
internal fun LocalCopyItems(state: LocalCopyUiState, actions: LocalCopyActions) {
    Column {
        SwitchItem(
            title = stringResource(R.string.settings_local_copy),
            summary = stringResource(R.string.settings_local_copy_summary),
            checked = state.enabled,
            onCheckedChange = actions.onEnabledChange,
        )
        if (state.folderLost) FolderLostItem()
        if (state.enabled) LocationItem(state, actions)
        DeleteCopiesItem(state.sizeBytes, actions.onDeleteCopies)
    }
}

/** Tells the user that the chosen folder was lost and the copies went back to the app storage. */
@Composable
private fun FolderLostItem() {
    ListItem(
        headlineContent = { Text(stringResource(R.string.settings_local_copy_folder_lost)) },
        leadingContent = { Icon(Icons.Outlined.Warning, contentDescription = null) },
        colors =
            ListItemDefaults.colors(
                headlineColor = MaterialTheme.colorScheme.error,
                leadingIconColor = MaterialTheme.colorScheme.error,
            ),
        modifier = Modifier.padding(horizontal = SettingsGutter - LIST_ITEM_INSET),
    )
}

/** « Emplacement des copies »: the current location; a dialog lets the user change it. */
@Composable
private fun LocationItem(state: LocalCopyUiState, actions: LocalCopyActions) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(stringResource(R.string.settings_local_copy_location)) },
        supportingContent = { Text(locationName(state)) },
        modifier =
            Modifier
                .clickable(role = Role.Button) { choosing = true }
                .padding(horizontal = SettingsGutter - LIST_ITEM_INSET),
    )
    if (choosing) {
        LocationDialog(
            usesFolder = state.usesFolder,
            onPrivate = {
                choosing = false
                actions.onUsePrivateStorage()
            },
            onFolder = {
                choosing = false
                actions.onPickFolder()
            },
            onDismiss = { choosing = false },
        )
    }
}

@Composable
private fun locationName(state: LocalCopyUiState): String = when {
    !state.usesFolder -> stringResource(R.string.settings_local_copy_location_private)
    state.folderName == null -> stringResource(R.string.settings_local_copy_location_folder_unnamed)
    else -> stringResource(R.string.settings_local_copy_location_folder, state.folderName)
}

@Composable
private fun LocationDialog(usesFolder: Boolean, onPrivate: () -> Unit, onFolder: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_local_copy_location)) },
        text = {
            Column(Modifier.selectableGroup()) {
                LocationChoice(
                    title = stringResource(R.string.settings_local_copy_location_private),
                    summary = stringResource(R.string.settings_local_copy_location_private_summary),
                    selected = !usesFolder,
                    onClick = onPrivate,
                )
                LocationChoice(
                    title = stringResource(R.string.settings_local_copy_location_pick),
                    summary = stringResource(R.string.settings_local_copy_location_pick_summary),
                    selected = usesFolder,
                    onClick = onFolder,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_local_copy_location_cancel)) }
        },
    )
}

/** A choice of the location dialog: the whole row selects it, as one accessible radio button. */
@Composable
private fun LocationChoice(title: String, summary: String, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(summary) },
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    )
}

/**
 * « Supprimer les copies », with the room the copies take; confirmed by a dialog, since the copies
 * cannot be made again once the access has ended. Disabled while there is none.
 */
@Composable
private fun DeleteCopiesItem(sizeBytes: Long, onDelete: () -> Unit) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    val enabled = sizeBytes > 0
    val size = Formatter.formatShortFileSize(LocalContext.current, sizeBytes)
    ListItem(
        headlineContent = { Text(stringResource(R.string.settings_local_copy_delete)) },
        supportingContent = {
            Text(
                if (enabled) {
                    stringResource(R.string.settings_local_copy_size, size)
                } else {
                    stringResource(R.string.settings_local_copy_none)
                },
            )
        },
        leadingContent = { Icon(Icons.Outlined.Delete, contentDescription = null) },
        modifier =
            Modifier
                .clickable(enabled = enabled, role = Role.Button) { confirming = true }
                .padding(horizontal = SettingsGutter - LIST_ITEM_INSET)
                .alpha(if (enabled) 1f else DISABLED_ALPHA),
    )
    if (confirming && enabled) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            icon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
            title = { Text(stringResource(R.string.settings_local_copy_delete_title)) },
            text = { Text(stringResource(R.string.settings_local_copy_delete_message, size)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        onDelete()
                    },
                ) { Text(stringResource(R.string.settings_local_copy_delete_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) {
                    Text(stringResource(R.string.settings_local_copy_delete_cancel))
                }
            },
        )
    }
}
