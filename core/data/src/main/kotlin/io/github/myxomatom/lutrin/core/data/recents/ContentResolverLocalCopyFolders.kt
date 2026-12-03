// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.recents

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import io.github.myxomatom.lutrin.core.domain.dispatchers.IoDispatcher
import io.github.myxomatom.lutrin.core.domain.localcopy.LocalCopyFolders
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * [LocalCopyFolders] of the Storage Access Framework: the folders come from
 * `ACTION_OPEN_DOCUMENT_TREE`, their read and write permission is persisted (ADR 0033).
 *
 * @param contentResolver keeps the permissions and asks the providers.
 * @param ioDispatcher where the system and the providers are called (IPC).
 */
internal class ContentResolverLocalCopyFolders @Inject constructor(
    private val contentResolver: ContentResolver,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : LocalCopyFolders {
    override suspend fun take(folder: String): Boolean = withContext(ioDispatcher) {
        try {
            contentResolver.takePersistableUriPermission(folder.toUri(), READ_WRITE)
            true
        } catch (expected: SecurityException) {
            // The picker did not grant a persistable permission: the folder is not chosen.
            false
        }
    }

    override suspend fun release(folder: String) {
        withContext(ioDispatcher) {
            try {
                contentResolver.releasePersistableUriPermission(folder.toUri(), READ_WRITE)
            } catch (expected: SecurityException) {
                // Nothing persisted any more: already given back, or revoked by the user.
            }
        }
    }

    override suspend fun isUsable(folder: String): Boolean = withContext(ioDispatcher) {
        val uri = folder.toUri()
        val granted =
            contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && it.isWritePermission }
        granted && rootDocumentColumn(uri, DocumentsContract.Document.COLUMN_DOCUMENT_ID) != null
    }

    override suspend fun name(folder: String): String? = withContext(ioDispatcher) {
        rootDocumentColumn(folder.toUri(), DocumentsContract.Document.COLUMN_DISPLAY_NAME)
    }

    /** A column of the root document of the tree [folder], or `null` when it cannot be read. */
    private fun rootDocumentColumn(folder: Uri, column: String): String? = try {
        val root = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        contentResolver.query(root, arrayOf(column), null, null, null)?.use { cursor ->
            cursor.takeIf { it.moveToFirst() && !it.isNull(0) }?.getString(0)
        }
    } catch (expected: SecurityException) {
        null
    } catch (expected: IllegalArgumentException) {
        // Not a tree URI, or a folder its provider does not know any more.
        null
    } catch (expected: UnsupportedOperationException) {
        null
    }

    private companion object {
        const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
