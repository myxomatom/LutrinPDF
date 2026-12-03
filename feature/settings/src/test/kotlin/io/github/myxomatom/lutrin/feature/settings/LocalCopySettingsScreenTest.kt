// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.feature.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.myxomatom.lutrin.core.ui.theme.LutrinTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The rows of the local copy of received documents in « Données et confidentialité » (ADR 0033). */
@RunWith(AndroidJUnit4::class)
class LocalCopySettingsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val enabledChanges = mutableListOf<Boolean>()
    private var folderPicks = 0
    private var privateChoices = 0
    private var deletions = 0

    private fun show(localCopy: LocalCopyUiState) {
        composeRule.setContent {
            LutrinTheme(dynamicColor = false) {
                SettingsScreen(
                    state = SettingsUiState(loading = false, localCopy = localCopy),
                    dynamicColorSupported = true,
                    onDynamicColorChange = {},
                    onBack = {},
                    localCopyActions =
                        LocalCopyActions(
                            onEnabledChange = { enabledChanges += it },
                            onPickFolder = { folderPicks++ },
                            onUsePrivateStorage = { privateChoices++ },
                            onDeleteCopies = { deletions++ },
                        ),
                )
            }
        }
    }

    @Test
    fun `the copy is off by default, explained, and the row turns it on`() {
        show(LocalCopyUiState())

        composeRule.onNodeWithText("Keep a copy of received documents").performScrollTo().assertIsOff()
        composeRule.onNode(hasText("with a temporary access", substring = true)).performScrollTo().assertIsDisplayed()
        // No location to choose while nothing is copied.
        composeRule.onNodeWithText("Location of the copies").assertDoesNotExist()

        composeRule.onNodeWithText("Keep a copy of received documents").performClick()

        assertThat(enabledChanges).containsExactly(true)
    }

    @Test
    fun `when on, the copies go to the private storage until a folder is chosen`() {
        show(LocalCopyUiState(enabled = true))

        composeRule.onNodeWithText("Keep a copy of received documents").performScrollTo().assertIsOn()
        composeRule.onNodeWithText("Location of the copies").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("App storage (private)").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `the location dialog opens the folder picker`() {
        show(LocalCopyUiState(enabled = true))

        composeRule.onNodeWithText("Location of the copies").performScrollTo().performClick()
        composeRule.onNode(isDialog()).assertIsDisplayed()
        composeRule.onNode(hasText("App storage (private)") and hasText("Only Lutrin", substring = true).not())
        composeRule.onNodeWithText("Choose a folder…").performClick()

        assertThat(folderPicks).isEqualTo(1)
        composeRule.onNode(isDialog()).assertDoesNotExist()
    }

    @Test
    fun `a chosen folder is shown by its name and the private storage can be chosen back`() {
        show(LocalCopyUiState(enabled = true, folderName = "Lutrin", usesFolder = true))

        composeRule.onNodeWithText("Folder: Lutrin").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Location of the copies").performClick()
        composeRule.onNodeWithText("Choose a folder…").assertIsSelected()
        composeRule.onNodeWithText("Only Lutrin can read these copies. Never backed up.").performClick()

        assertThat(privateChoices).isEqualTo(1)
        assertThat(folderPicks).isEqualTo(0)
    }

    @Test
    fun `cancelling the location dialog changes nothing`() {
        show(LocalCopyUiState(enabled = true))

        composeRule.onNodeWithText("Location of the copies").performScrollTo().performClick()
        composeRule.onNodeWithText("Cancel").performClick()

        composeRule.onNode(isDialog()).assertDoesNotExist()
        assertThat(privateChoices + folderPicks).isEqualTo(0)
    }

    @Test
    fun `a lost folder is announced`() {
        show(LocalCopyUiState(enabled = true, folderLost = true))

        composeRule
            .onNodeWithText("The chosen folder can no longer be reached. New copies go to the app storage.")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `deleting the copies is disabled while there is none`() {
        show(LocalCopyUiState(enabled = true))

        composeRule.onNodeWithText("No copy").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Delete the copies").assertIsNotEnabled().performClick()

        composeRule.onNode(isDialog()).assertDoesNotExist()
        assertThat(deletions).isEqualTo(0)
    }

    @Test
    fun `deleting the copies shows their size and asks for confirmation, even with the option off`() {
        show(LocalCopyUiState(enabled = false, sizeBytes = 4_096))

        composeRule.onNode(hasText(" used", substring = true)).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Delete the copies").performClick()
        composeRule.onNodeWithText("Delete the copies?").assertIsDisplayed()
        composeRule.onNode(hasText("Documents whose original access has ended", substring = true)).assertIsDisplayed()
        assertThat(deletions).isEqualTo(0)

        composeRule.onNodeWithText("Delete").performClick()

        assertThat(deletions).isEqualTo(1)
        composeRule.onNode(isDialog()).assertDoesNotExist()
    }

    @Test
    fun `cancelling the deletion deletes nothing`() {
        show(LocalCopyUiState(sizeBytes = 4_096))

        composeRule.onNodeWithText("Delete the copies").performScrollTo().performClick()
        composeRule.onNodeWithText("Cancel").performClick()

        assertThat(deletions).isEqualTo(0)
    }

    @Test
    @Config(qualifiers = "fr")
    fun `the local copy is translated in French`() {
        show(LocalCopyUiState(enabled = true, sizeBytes = 4_096))

        composeRule.onNodeWithText("Garder une copie des documents reçus").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Stockage de l’application (privé)").performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasText("occupés", substring = true)).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Supprimer les copies").performClick()
        composeRule.onNodeWithText("Supprimer les copies ?").assertIsDisplayed()
    }
}
