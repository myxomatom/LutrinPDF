// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.recents

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.myxomatom.lutrin.core.data.db.LutrinDatabase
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
 * Removal of the recent entries whose document can no longer be read (ADR 0015 amended). The
 * entries are put in the table directly, as an earlier process of the app left them: the
 * repository under test has not opened them, so only what the system says (and what was stored
 * with them) keeps them.
 */
@RunWith(AndroidJUnit4::class)
class RoomRecentDocumentsRepositoryPurgeTest {
    @get:Rule
    val folder = TemporaryFolder()

    /**
     * What the system says: [persisted] are the permissions it keeps across restarts, [granted]
     * the temporary grants it holds right now besides them. [persistable] decides what `keep`
     * answers.
     */
    private class FakeAccess : DocumentAccess {
        val released = CopyOnWriteArrayList<String>()
        val persisted = mutableSetOf<String>()
        val granted = mutableSetOf<String>()
        var persistable = true

        override suspend fun details(uri: String): DocumentDetails = DocumentDetails(displayName = "Contrat.pdf")

        override suspend fun keep(uri: String): Boolean = persistable.also { if (it) persisted += uri }

        override suspend fun persistedUris(): Set<String> = persisted.toSet()

        override suspend fun isGranted(uri: String): Boolean = uri in granted || uri in persisted

        override suspend fun release(uri: String) {
            released += uri
        }
    }

    private val access = FakeAccess()
    private var database: LutrinDatabase? = null
    private val thumbnailDirectory get() = File(folder.root, "thumbnails")

    @After
    fun tearDown() {
        database?.close()
    }

    private fun TestScope.repository(): RoomRecentDocumentsRepository {
        val db = inMemoryDatabase().also { database = it }
        return RoomRecentDocumentsRepository(
            dao = db.recentDocumentDao(),
            access = access,
            thumbnails = ThumbnailStore(thumbnailDirectory),
            renderer = { _, _ -> false },
            copies = FakeLocalCopyStore(folder.root),
            clock = Clock.fixed(Instant.parse("2026-11-09T20:41:00Z"), ZoneOffset.UTC),
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
    }

    private fun dao(): RecentDocumentDao = checkNotNull(database).recentDocumentDao()

    private fun opening(id: Int) = DocumentOpening(uri(id), pageCount = 8, page = 0, fallbackName = "document$id.pdf")

    private fun thumbnailFile(name: String) = File(thumbnailDirectory, name).also {
        it.parentFile?.mkdirs()
        it.writeBytes(byteArrayOf(1, 2, 3))
    }

    /** Puts an entry in the table as an earlier process left it: the repository has not opened it. */
    private suspend fun insert(
        id: Int,
        grant: AccessGrant,
        lastPage: Int = 0,
        rotation: Int = 0,
        thumbnail: String? = null,
        openedAt: Long = 1_000,
    ) {
        dao().upsert(
            RecentDocumentEntity(
                documentId = documentIdFor(uri(id)),
                uri = uri(id),
                displayName = "Document $id",
                sizeBytes = null,
                pageCount = 8,
                lastOpenedAt = openedAt,
                lastPage = lastPage,
                thumbnailFile = thumbnail,
                thumbnailDrawnAt = thumbnail?.let { openedAt },
                rotation = rotation,
                accessGrant = grant,
            ),
        )
    }

    @Test
    fun `purging removes a temporary entry whose access is gone, with its page, rotation and thumbnail`() = runTest {
        val repository = repository()
        insert(1, AccessGrant.TEMPORARY, lastPage = 5, rotation = 90, thumbnail = "1.png")
        val picture = thumbnailFile("1.png")

        val removed = repository.purgeInaccessible()

        assertThat(removed).isEqualTo(1)
        assertThat(repository.recentDocuments.first()).isEmpty()
        assertThat(repository.findByUri(uri(1))).isNull()
        assertThat(picture.exists()).isFalse()
        assertThat(access.released).containsExactly(uri(1))
    }

    @Test
    fun `a purged document opened again starts without its old page and rotation`() = runTest {
        val repository = repository()
        insert(1, AccessGrant.TEMPORARY, lastPage = 5, rotation = 90)
        repository.purgeInaccessible()

        val recorded = repository.recordOpening(opening(1))

        assertThat(recorded?.lastPage).isEqualTo(0)
        assertThat(recorded?.rotation).isEqualTo(PageRotation.NONE)
    }

    @Test
    fun `purging keeps a document opened since the process started, however the system answers`() = runTest {
        val repository = repository()
        access.persistable = false
        repository.recordOpening(opening(1))

        val removed = repository.purgeInaccessible()

        assertThat(removed).isEqualTo(0)
        assertThat(repository.findByUri(uri(1))).isNotNull()
    }

    @Test
    fun `purging keeps a temporary entry while the system still grants its access`() = runTest {
        val repository = repository()
        insert(1, AccessGrant.TEMPORARY)
        access.granted += uri(1)

        assertThat(repository.purgeInaccessible()).isEqualTo(0)

        assertThat(repository.findByUri(uri(1))).isNotNull()
        access.granted.clear()
        assertThat(repository.purgeInaccessible()).isEqualTo(1)
    }

    @Test
    fun `purging never removes an entry with a persistent permission, even when its file is gone`() = runTest {
        val repository = repository()
        insert(1, AccessGrant.PERSISTENT)

        assertThat(repository.purgeInaccessible()).isEqualTo(0)

        assertThat(repository.findByUri(uri(1))).isNotNull()
        assertThat(access.released).isEmpty()
    }

    @Test
    fun `purging removes only the dead entries of a mixed list`() = runTest {
        val repository = repository()
        insert(1, AccessGrant.PERSISTENT, openedAt = 3_000)
        insert(2, AccessGrant.TEMPORARY, openedAt = 2_000)
        insert(3, AccessGrant.TEMPORARY, openedAt = 1_000)
        access.granted += uri(2)

        assertThat(repository.purgeInaccessible()).isEqualTo(1)

        assertThat(repository.recentDocuments.first().map { it.uri }).containsExactly(uri(1), uri(2)).inOrder()
    }

    @Test
    fun `purging an empty list removes nothing`() = runTest {
        assertThat(repository().purgeInaccessible()).isEqualTo(0)
    }

    @Test
    fun `an entry of an older schema with a persisted permission stays and becomes persistent`() = runTest {
        val repository = repository()
        insert(1, AccessGrant.UNKNOWN)
        access.persisted += uri(1)

        assertThat(repository.purgeInaccessible()).isEqualTo(0)

        assertThat(dao().findById(documentIdFor(uri(1)))?.accessGrant).isEqualTo(AccessGrant.PERSISTENT)
        assertThat(repository.findByUri(uri(1))?.isTemporary).isFalse()
    }

    @Test
    fun `an entry of an older schema without permission nor grant is removed`() = runTest {
        val repository = repository()
        insert(1, AccessGrant.UNKNOWN, thumbnail = "1.png")
        val picture = thumbnailFile("1.png")

        assertThat(repository.purgeInaccessible()).isEqualTo(1)

        assertThat(repository.findByUri(uri(1))).isNull()
        assertThat(picture.exists()).isFalse()
    }

    @Test
    fun `an entry of an older schema still granted by the system stays and becomes temporary`() = runTest {
        val repository = repository()
        insert(1, AccessGrant.UNKNOWN)
        access.granted += uri(1)

        assertThat(repository.purgeInaccessible()).isEqualTo(0)

        assertThat(repository.findByUri(uri(1))?.isTemporary).isTrue()
    }

    @Test
    fun `purging an entry opened again meanwhile keeps the new entry`() = runTest {
        val repository = repository()
        insert(1, AccessGrant.TEMPORARY)
        access.persistable = false
        repository.recordOpening(opening(1))

        assertThat(repository.purgeInaccessible()).isEqualTo(0)

        assertThat(repository.findByUri(uri(1))?.isTemporary).isTrue()
    }

    private companion object {
        fun uri(id: Int) = "content://com.example.files/document/$id"
    }
}
