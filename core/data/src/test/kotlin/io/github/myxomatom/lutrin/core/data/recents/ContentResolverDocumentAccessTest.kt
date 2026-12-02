// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.recents

import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Process
import android.provider.OpenableColumns
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment

@RunWith(AndroidJUnit4::class)
class ContentResolverDocumentAccessTest {
    /** Describes documents by their last path segment: "named", "nameless", "empty", "denied", "unknown". */
    class DetailsProvider : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor? = when (uri.lastPathSegment) {
            "named" -> cursor(arrayOf("Contrat de location.pdf", 2_048L))
            "nameless" -> cursor(arrayOf(null, null))
            "empty" -> MatrixCursor(COLUMNS)
            "denied" -> throw SecurityException("No grant")
            "unknown" -> throw IllegalArgumentException("Unknown URI")
            else -> null
        }

        private fun cursor(row: Array<Any?>) = MatrixCursor(COLUMNS).apply { addRow(row) }

        override fun getType(uri: Uri): String? = null

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = 0

        private companion object {
            val COLUMNS = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        }
    }

    private val context: Context = RuntimeEnvironment.getApplication()
    private val contentResolver = context.contentResolver

    private fun TestScope.access(): ContentResolverDocumentAccess {
        Robolectric.buildContentProvider(DetailsProvider::class.java).create(AUTHORITY)
        return ContentResolverDocumentAccess(context, contentResolver, StandardTestDispatcher(testScheduler))
    }

    private fun uri(segment: String) = "content://$AUTHORITY/document/$segment"

    @Test
    fun `reads the name and size given by the provider`() = runTest {
        assertThat(access().details(uri("named"))).isEqualTo(DocumentDetails("Contrat de location.pdf", 2_048))
    }

    @Test
    fun `missing values, rows or providers give empty details`() = runTest {
        val access = access()

        listOf(uri("nameless"), uri("empty"), uri("null"), "content://com.example.missing/document/1").forEach {
            assertThat(access.details(it)).isEqualTo(DocumentDetails())
        }
    }

    @Test
    fun `a provider that refuses to answer gives empty details`() = runTest {
        val access = access()

        assertThat(access.details(uri("denied"))).isEqualTo(DocumentDetails())
        assertThat(access.details(uri("unknown"))).isEqualTo(DocumentDetails())
    }

    @Test
    fun `keeps and gives back the persisted read permission`() = runTest {
        val access = access()

        assertThat(access.keep(uri("named"))).isTrue()
        assertThat(contentResolver.persistedUriPermissions.map { it.uri.toString() }).containsExactly(uri("named"))

        access.release(uri("named"))
        assertThat(contentResolver.persistedUriPermissions).isEmpty()
    }

    @Test
    fun `releasing a permission that was never persisted does nothing`() = runTest {
        access().release(uri("named"))

        assertThat(contentResolver.persistedUriPermissions).isEmpty()
    }

    @Test
    fun `a temporary grant is not persisted and nothing is thrown`() = runTest {
        val access = ContentResolverDocumentAccess(context, RefusingResolver(), StandardTestDispatcher(testScheduler))

        assertThat(access.keep(uri("named"))).isFalse()
        access.release(uri("named"))
    }

    @Test
    fun `a permission persisted earlier still counts when the current grant is temporary`() = runTest {
        val first = ContentResolverDocumentAccess(context, contentResolver, StandardTestDispatcher(testScheduler))
        assertThat(first.keep(uri("named"))).isTrue()
        val refusing = ContentResolverDocumentAccess(context, RefusingResolver(), StandardTestDispatcher(testScheduler))

        // The shadow keeps one list of persisted permissions for every resolver of the application.
        assertThat(refusing.keep(uri("named"))).isTrue()
        assertThat(refusing.keep(uri("other"))).isFalse()
    }

    @Test
    fun `lists the persisted read permissions and nothing else`() = runTest {
        val access = access()
        assertThat(access.persistedUris()).isEmpty()

        access.keep(uri("named"))
        access.keep(uri("nameless"))

        assertThat(access.persistedUris()).containsExactly(uri("named"), uri("nameless"))
        access.release(uri("named"))
        assertThat(access.persistedUris()).containsExactly(uri("nameless"))
    }

    @Test
    fun `a URI is granted when the system says so for this process and for reading`() = runTest {
        val asked = mutableListOf<Triple<Uri, Int, Int>>()
        val system =
            object : ContextWrapper(context) {
                override fun checkUriPermission(uri: Uri, pid: Int, uid: Int, modeFlags: Int): Int {
                    asked += Triple(uri, pid, modeFlags)
                    val named = uri.lastPathSegment == "named"
                    return if (named) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
                }
            }
        val access = ContentResolverDocumentAccess(system, contentResolver, StandardTestDispatcher(testScheduler))

        assertThat(access.isGranted(uri("named"))).isTrue()
        assertThat(access.isGranted(uri("denied"))).isFalse()
        assertThat(asked.map { it.third }.toSet()).containsExactly(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        assertThat(asked.map { it.second }.toSet()).containsExactly(Process.myPid())
    }

    @Test
    fun `a system that refuses to answer means the URI is not granted`() = runTest {
        val system =
            object : ContextWrapper(context) {
                override fun checkUriPermission(uri: Uri, pid: Int, uid: Int, modeFlags: Int): Int =
                    throw SecurityException("Not allowed to ask")
            }
        val access = ContentResolverDocumentAccess(system, contentResolver, StandardTestDispatcher(testScheduler))

        assertThat(access.isGranted(uri("named"))).isFalse()
    }

    /** Answers like the system for a grant without `FLAG_GRANT_PERSISTABLE_URI_PERMISSION`. */
    private class RefusingResolver : ContentResolver(RuntimeEnvironment.getApplication()) {
        override fun takePersistableUriPermission(uri: Uri, modeFlags: Int): Unit =
            throw SecurityException("No persistable permission grants found")

        override fun releasePersistableUriPermission(uri: Uri, modeFlags: Int): Unit =
            throw SecurityException("No permission grants found")
    }

    private companion object {
        const val AUTHORITY = "com.example.files"
    }
}
