// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.recents

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.myxomatom.lutrin.core.data.db.LutrinDatabase
import io.github.myxomatom.lutrin.core.domain.localcopy.LocalCopyResult
import io.github.myxomatom.lutrin.core.domain.pdf.PageRotation
import io.github.myxomatom.lutrin.core.domain.recents.DocumentOpening
import io.github.myxomatom.lutrin.core.domain.recents.documentIdFor
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * Local copies of the documents received with a temporary access (ADR 0033): which entries are
 * copied, the reuse of a copy of the same content, the count of the entries that use a copy, and
 * what becomes of the entries when the copies are deleted.
 */
@RunWith(AndroidJUnit4::class)
class RoomRecentDocumentsRepositoryLocalCopyTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** Every URI is temporary unless it is in [persisted]; [granted] are the grants still held. */
    private class FakeAccess : DocumentAccess {
        val persisted = mutableSetOf<String>()
        val granted = mutableSetOf<String>()

        override suspend fun details(uri: String): DocumentDetails =
            if (uri in granted || uri in persisted) DocumentDetails("Facture.pdf", 27) else DocumentDetails()

        override suspend fun keep(uri: String): Boolean = uri in persisted

        override suspend fun persistedUris(): Set<String> = persisted.toSet()

        override suspend fun isGranted(uri: String): Boolean = uri in granted || uri in persisted

        override suspend fun release(uri: String) = Unit
    }

    private val access = FakeAccess()
    private val copies by lazy { FakeLocalCopyStore(folder.root) }
    private val rendered = CopyOnWriteArrayList<String>()
    private var database: LutrinDatabase? = null

    @After
    fun tearDown() {
        database?.close()
    }

    private fun TestScope.repository(): RoomRecentDocumentsRepository {
        val db = inMemoryDatabase().also { database = it }
        return RoomRecentDocumentsRepository(
            dao = db.recentDocumentDao(),
            access = access,
            thumbnails = ThumbnailStore(File(folder.root, "thumbnails")),
            renderer = { uri, destination ->
                rendered += uri
                destination.parentFile?.mkdirs()
                destination.writeBytes(byteArrayOf(1))
                true
            },
            copies = copies,
            clock = Clock.fixed(Instant.parse("2026-12-03T10:00:00Z"), ZoneOffset.UTC),
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
    }

    /** A document received in a temporary grant that is still valid, with [bytes] as content. */
    private suspend fun RoomRecentDocumentsRepository.receive(id: Int, bytes: ByteArray = PDF) {
        access.granted += uri(id)
        copies.sources[uri(id)] = bytes
        recordOpening(DocumentOpening(uri(id), pageCount = 8, page = 0, fallbackName = "document$id.pdf"))
    }

    /** The temporary grant of [id] ends, as when its task is closed. */
    private fun revoke(id: Int) {
        access.granted -= uri(id)
        copies.sources -= uri(id)
    }

    @Test
    fun `a temporary document gets a copy and is read from it`() = runTest {
        val repository = repository()
        repository.receive(1)

        val result = repository.keepLocalCopy(uri(1), folder = null)

        assertThat(result).isEqualTo(LocalCopyResult.Copied)
        val copyUri = copies.files.keys.single()
        assertThat(copies.files[copyUri]).isEqualTo(PDF)
        assertThat(copyUri).isEqualTo("${FakeLocalCopyStore.PRIVATE}/${FakeLocalCopyStore.sha256(PDF)}/Facture.pdf")
        assertThat(repository.readableUri(uri(1))).isEqualTo(copyUri)
        val entry = repository.findByUri(uri(1))
        assertThat(entry?.hasLocalCopy).isTrue()
        assertThat(entry?.isTemporary).isFalse()
        assertThat(entry?.uri).isEqualTo(uri(1))
        assertThat(entry?.displayName).isEqualTo("Facture")
        assertThat(repository.localCopiesSize.first()).isEqualTo(PDF.size.toLong())
    }

    @Test
    fun `the copy goes to the folder chosen by the user`() = runTest {
        val repository = repository()
        repository.receive(1)

        repository.keepLocalCopy(uri(1), folder = FOLDER)

        assertThat(copies.placements).containsExactly("Facture" to FOLDER)
        assertThat(repository.readableUri(uri(1))).startsWith(FOLDER)
    }

    @Test
    fun `a document whose permission is persisted is never copied`() = runTest {
        val repository = repository()
        access.persisted += uri(1)
        repository.receive(1)

        assertThat(repository.keepLocalCopy(uri(1), folder = null)).isEqualTo(LocalCopyResult.NotNeeded)
        assertThat(copies.placements).isEmpty()
        assertThat(repository.readableUri(uri(1))).isEqualTo(uri(1))
    }

    @Test
    fun `a document out of the list, or already copied, is not copied`() = runTest {
        val repository = repository()
        assertThat(repository.keepLocalCopy(uri(1), folder = null)).isEqualTo(LocalCopyResult.NotNeeded)
        repository.receive(1)
        repository.keepLocalCopy(uri(1), folder = null)

        assertThat(repository.keepLocalCopy(uri(1), folder = null)).isEqualTo(LocalCopyResult.NotNeeded)
        assertThat(copies.placements).hasSize(1)
    }

    @Test
    fun `the same content received twice shares one copy`() = runTest {
        val repository = repository()
        repository.receive(1)
        repository.receive(2)
        repository.keepLocalCopy(uri(1), folder = null)

        val second = repository.keepLocalCopy(uri(2), folder = null)

        assertThat(second).isEqualTo(LocalCopyResult.Reused)
        assertThat(copies.files).hasSize(1)
        assertThat(repository.readableUri(uri(2))).isEqualTo(repository.readableUri(uri(1)))
        assertThat(repository.localCopiesSize.first()).isEqualTo(PDF.size.toLong())
        // The temporary files of both copies are gone.
        assertThat(folder.root.listFiles { file -> file.name.endsWith(".partial") }).isEmpty()
    }

    @Test
    fun `different contents get their own copies`() = runTest {
        val repository = repository()
        repository.receive(1)
        repository.receive(2, OTHER)

        repository.keepLocalCopy(uri(1), folder = null)
        repository.keepLocalCopy(uri(2), folder = null)

        assertThat(copies.files).hasSize(2)
        assertThat(repository.localCopiesSize.first()).isEqualTo((PDF.size + OTHER.size).toLong())
    }

    @Test
    fun `a shared copy is deleted with the last entry that uses it`() = runTest {
        val repository = repository()
        repository.receive(1)
        repository.receive(2)
        repository.keepLocalCopy(uri(1), folder = null)
        repository.keepLocalCopy(uri(2), folder = null)
        val copyUri = copies.files.keys.single()

        repository.remove(documentIdFor(uri(1)))
        assertThat(copies.files).containsKey(copyUri)

        repository.remove(documentIdFor(uri(2)))
        assertThat(copies.files).isEmpty()
        assertThat(copies.deleted).containsExactly(copyUri)
        assertThat(repository.localCopiesSize.first()).isEqualTo(0)
    }

    @Test
    fun `clearing the list deletes the copies`() = runTest {
        val repository = repository()
        repository.receive(1)
        repository.keepLocalCopy(uri(1), folder = null)

        repository.clear()

        assertThat(copies.files).isEmpty()
    }

    @Test
    fun `a copied entry stays in the list once its temporary access is gone`() = runTest {
        val repository = repository()
        repository.receive(1)
        repository.keepLocalCopy(uri(1), folder = null)
        revoke(1)

        val removed = newProcess().purgeInaccessible()

        assertThat(removed).isEqualTo(0)
        assertThat(checkNotNull(database).recentDocumentDao().findByUri(uri(1))?.accessGrant)
            .isEqualTo(AccessGrant.LOCAL_COPY)
    }

    @Test
    fun `a copied entry whose copy file is gone is purged`() = runTest {
        val repository = repository()
        repository.receive(1)
        repository.keepLocalCopy(uri(1), folder = null)
        revoke(1)
        copies.files.clear()

        val purged = newProcess()
        assertThat(purged.purgeInaccessible()).isEqualTo(1)
        assertThat(purged.findByUri(uri(1))).isNull()
    }

    @Test
    fun `page, rotation and thumbnail survive the copy and the reopening from the copy`() = runTest {
        val repository = repository()
        repository.receive(1)
        repository.saveLastPage(uri(1), 5)
        repository.saveRotation(uri(1), PageRotation.QUARTER)
        repository.updateThumbnail(documentIdFor(uri(1)), onlyIfOutdated = false)
        val thumbnail = repository.findByUri(uri(1))?.thumbnailPath
        repository.keepLocalCopy(uri(1), folder = null)
        revoke(1)

        // Opened again from the library: the reader reads the copy, the entry keeps its URI.
        val reopened = repository.recordOpening(DocumentOpening(uri(1), pageCount = 8, page = 5, fallbackName = "x"))

        assertThat(reopened?.lastPage).isEqualTo(5)
        assertThat(reopened?.rotation).isEqualTo(PageRotation.QUARTER)
        assertThat(reopened?.thumbnailPath).isEqualTo(thumbnail)
        assertThat(reopened?.displayName).isEqualTo("Facture")
        assertThat(reopened?.sizeBytes).isEqualTo(27)
        assertThat(reopened?.hasLocalCopy).isTrue()
        assertThat(repository.readableUri(uri(1))).isEqualTo(copies.files.keys.single())
    }

    @Test
    fun `the thumbnail of a copied entry is drawn from its copy`() = runTest {
        val repository = repository()
        repository.receive(1)
        repository.keepLocalCopy(uri(1), folder = null)
        revoke(1)

        repository.updateThumbnail(documentIdFor(uri(1)), onlyIfOutdated = false)

        assertThat(rendered).containsExactly(copies.files.keys.single())
    }

    @Test
    fun `a copied document picked later in the system picker gives its copy back`() = runTest {
        val repository = repository()
        repository.receive(1)
        repository.keepLocalCopy(uri(1), folder = null)
        access.persisted += uri(1)

        val reopened = repository.recordOpening(DocumentOpening(uri(1), pageCount = 8, page = 0, fallbackName = "x"))

        assertThat(reopened?.hasLocalCopy).isFalse()
        assertThat(copies.files).isEmpty()
        assertThat(repository.readableUri(uri(1))).isEqualTo(uri(1))
    }

    @Test
    fun `deleting the copies removes the entries whose access is gone and keeps the others`() = runTest {
        val repository = repository()
        repository.receive(1)
        repository.receive(2, OTHER)
        repository.keepLocalCopy(uri(1), folder = null)
        repository.keepLocalCopy(uri(2), folder = null)
        revoke(1)
        val fresh = newProcess()

        val removed = fresh.deleteLocalCopies()

        assertThat(removed).isEqualTo(1)
        assertThat(copies.files).isEmpty()
        assertThat(fresh.findByUri(uri(1))).isNull()
        val kept = fresh.findByUri(uri(2))
        assertThat(kept?.isTemporary).isTrue()
        assertThat(kept?.hasLocalCopy).isFalse()
        assertThat(fresh.readableUri(uri(2))).isEqualTo(uri(2))
        assertThat(fresh.localCopiesSize.first()).isEqualTo(0)
    }

    @Test
    fun `deleting the copies when there is none removes nothing`() = runTest {
        val repository = repository()
        repository.receive(1)

        assertThat(repository.deleteLocalCopies()).isEqualTo(0)
        assertThat(repository.findByUri(uri(1))).isNotNull()
    }

    @Test
    fun `a failed copy is reported and records nothing`() = runTest {
        val repository = repository()
        repository.receive(1)

        for ((failure, result) in STAGE_FAILURES) {
            copies.stageFailure = failure
            assertThat(repository.keepLocalCopy(uri(1), folder = null)).isEqualTo(result)
        }
        assertThat(repository.findByUri(uri(1))?.isTemporary).isTrue()
        assertThat(copies.placements).isEmpty()
    }

    @Test
    fun `a lost folder is reported and keeps nothing`() = runTest {
        val repository = repository()
        repository.receive(1)
        copies.lostFolders += FOLDER

        assertThat(repository.keepLocalCopy(uri(1), folder = FOLDER)).isEqualTo(LocalCopyResult.FolderUnavailable)
        assertThat(repository.findByUri(uri(1))?.hasLocalCopy).isFalse()
        assertThat(folder.root.listFiles { file -> file.name.endsWith(".partial") }).isEmpty()
    }

    @Test
    fun `a copy whose entry left the list while it was made is deleted`() = runTest {
        val repository = repository()
        repository.receive(1)
        // The entry leaves the list between the reading of the document and the recording of its copy.
        copies.onPlace = { checkNotNull(database).recentDocumentDao().delete(documentIdFor(uri(1))) }

        repository.keepLocalCopy(uri(1), folder = null)

        assertThat(copies.files).isEmpty()
        assertThat(copies.deleted).hasSize(1)
    }

    /** The same database seen by a repository of a new process: nothing opened in it yet. */
    private fun TestScope.newProcess(): RoomRecentDocumentsRepository = RoomRecentDocumentsRepository(
        dao = checkNotNull(database).recentDocumentDao(),
        access = access,
        thumbnails = ThumbnailStore(File(folder.root, "thumbnails")),
        renderer = { _, _ -> false },
        copies = copies,
        clock = Clock.fixed(Instant.parse("2026-12-03T11:00:00Z"), ZoneOffset.UTC),
        ioDispatcher = StandardTestDispatcher(testScheduler),
    )

    private companion object {
        const val FOLDER = "content://com.example.docs/tree/primary%3ALutrin"
        val PDF = "%PDF-1.7\nfacture\n%%EOF".toByteArray()
        val OTHER = "%PDF-1.7\nautre\n%%EOF".toByteArray()
        val STAGE_FAILURES =
            listOf(
                StageResult.TooLarge to LocalCopyResult.TooLarge,
                StageResult.NotEnoughSpace to LocalCopyResult.NotEnoughSpace,
                StageResult.Failed to LocalCopyResult.Failed,
            )

        fun uri(id: Int) = "content://com.example.mail/attachment/$id"
    }
}
