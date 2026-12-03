// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.recents

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment

/**
 * What [ContentResolverLocalCopyFolders] says of folders it was not granted (ADR 0033): the
 * system picker cannot run under Robolectric, so a granted folder is tried on a device only
 * (`docs/verification-appareil-m5.md`).
 */
@RunWith(AndroidJUnit4::class)
class ContentResolverLocalCopyFoldersTest {
    private fun TestScope.folders() = ContentResolverLocalCopyFolders(
        RuntimeEnvironment.getApplication().contentResolver,
        StandardTestDispatcher(testScheduler),
    )

    @Test
    fun `a granted folder that its provider does not serve any more is not usable`() = runTest {
        val folders = folders()
        folders.take(FOLDER)

        assertThat(folders.isUsable(FOLDER)).isFalse()
    }

    @Test
    fun `a folder never granted, or deleted, is not usable and has no name`() = runTest {
        assertThat(folders().isUsable(FOLDER)).isFalse()
        assertThat(folders().name(FOLDER)).isNull()
        assertThat(folders().name("content://not-a-tree")).isNull()
    }

    @Test
    fun `giving back a folder never granted is not an error`() = runTest {
        folders().release(FOLDER)
    }

    private companion object {
        const val FOLDER = "content://com.example.docs/tree/primary%3ALutrin"
    }
}
