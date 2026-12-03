// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.domain.localcopy

import com.google.common.truth.Truth.assertThat
import io.github.myxomatom.lutrin.core.domain.pdf.PageRotation
import io.github.myxomatom.lutrin.core.domain.recents.DocumentOpening
import io.github.myxomatom.lutrin.core.domain.recents.RecentDocument
import io.github.myxomatom.lutrin.core.domain.recents.RecentDocumentsRepository
import io.github.myxomatom.lutrin.core.domain.recents.documentIdFor
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Test

class LocalCopyUseCasesTest {
    private class InMemorySettings(initial: LocalCopySettings = LocalCopySettings()) : LocalCopySettingsRepository {
        override val settings: StateFlow<LocalCopySettings> = MutableStateFlow(initial)
        private val state get() = settings as MutableStateFlow

        override suspend fun setEnabled(enabled: Boolean) {
            state.value = state.value.copy(enabled = enabled)
        }

        override suspend fun setFolder(folder: String?) {
            state.value = state.value.copy(folder = folder, folderLost = false)
        }

        override suspend fun markFolderLost() {
            state.value = state.value.copy(folder = null, folderLost = true)
        }
    }

    private class InMemoryFolders : LocalCopyFolders {
        val persisted = mutableSetOf<String>()
        val usable = mutableSetOf<String>()
        val released = mutableListOf<String>()
        var persistable = true

        override suspend fun take(folder: String): Boolean = persistable.also { if (it) persisted += folder }

        override suspend fun release(folder: String) {
            released += folder
            persisted -= folder
        }

        override suspend fun isUsable(folder: String): Boolean = folder in usable

        override suspend fun name(folder: String): String? = folder.substringAfterLast('/')
    }

    /** Only what the local copy uses: the entries, and scripted answers of [keepLocalCopy]. */
    private class InMemoryRecents(vararg entries: RecentDocument) : RecentDocumentsRepository {
        override val recentDocuments: Flow<List<RecentDocument>> = flowOf(entries.toList())
        private val entries = entries.toList()
        val copyRequests = mutableListOf<Pair<String, String?>>()
        val answers = ArrayDeque<LocalCopyResult>()
        var deletions = 0

        override suspend fun findByUri(uri: String): RecentDocument? = entries.firstOrNull { it.uri == uri }

        override suspend fun keepLocalCopy(uri: String, folder: String?): LocalCopyResult {
            copyRequests += uri to folder
            return answers.removeFirstOrNull() ?: LocalCopyResult.Copied
        }

        override suspend fun readableUri(uri: String): String = uri

        override val localCopiesSize: Flow<Long> = flowOf(SIZE)

        override suspend fun deleteLocalCopies(): Int = 2.also { deletions++ }

        override suspend fun recordOpening(opening: DocumentOpening): RecentDocument? = null

        override suspend fun saveLastPage(uri: String, page: Int) = Unit

        override suspend fun saveRotation(uri: String, rotation: PageRotation) = Unit

        override suspend fun updateThumbnail(documentId: String, onlyIfOutdated: Boolean): Boolean = false

        override suspend fun remove(documentId: String, openedAt: Instant?): Boolean = false

        override suspend fun clear(): Int = 0

        override suspend fun purgeInaccessible(): Int = 0
    }

    private val folders = InMemoryFolders()

    @Test
    fun `the option is off by default`() = runTest {
        assertThat(LocalCopySettings().enabled).isFalse()
        assertThat(LocalCopySettings().folder).isNull()
    }

    @Test
    fun `nothing is copied while the option is off`() = runTest {
        val recents = InMemoryRecents(entry(URI, temporary = true))
        val keep = KeepLocalCopyUseCase(InMemorySettings(), recents, folders)

        assertThat(keep(URI)).isEqualTo(LocalCopyResult.Disabled)
        assertThat(recents.copyRequests).isEmpty()
    }

    @Test
    fun `a document whose permission is persisted is never copied`() = runTest {
        val recents = InMemoryRecents(entry(URI, temporary = false))
        val keep = KeepLocalCopyUseCase(InMemorySettings(LocalCopySettings(enabled = true)), recents, folders)

        assertThat(keep(URI)).isEqualTo(LocalCopyResult.NotNeeded)
        assertThat(recents.copyRequests).isEmpty()
    }

    @Test
    fun `a document that is not in the list is not copied`() = runTest {
        val recents = InMemoryRecents()
        val keep = KeepLocalCopyUseCase(InMemorySettings(LocalCopySettings(enabled = true)), recents, folders)

        assertThat(keep(URI)).isEqualTo(LocalCopyResult.NotNeeded)
    }

    @Test
    fun `a temporary document is copied to the private storage by default`() = runTest {
        val recents = InMemoryRecents(entry(URI, temporary = true))
        val keep = KeepLocalCopyUseCase(InMemorySettings(LocalCopySettings(enabled = true)), recents, folders)

        assertThat(keep(URI)).isEqualTo(LocalCopyResult.Copied)
        assertThat(recents.copyRequests).containsExactly(URI to null)
    }

    @Test
    fun `a temporary document is copied to the chosen folder`() = runTest {
        val recents = InMemoryRecents(entry(URI, temporary = true))
        val settings = InMemorySettings(LocalCopySettings(enabled = true, folder = FOLDER))
        val keep = KeepLocalCopyUseCase(settings, recents, folders)

        keep(URI)

        assertThat(recents.copyRequests).containsExactly(URI to FOLDER)
    }

    @Test
    fun `a lost folder sends the copy back to the private storage and tells the user`() = runTest {
        val recents = InMemoryRecents(entry(URI, temporary = true))
        recents.answers += LocalCopyResult.FolderUnavailable
        val settings = InMemorySettings(LocalCopySettings(enabled = true, folder = FOLDER))
        val keep = KeepLocalCopyUseCase(settings, recents, folders)

        val result = keep(URI)

        assertThat(result).isEqualTo(LocalCopyResult.Copied)
        assertThat(recents.copyRequests).containsExactly(URI to FOLDER, URI to null).inOrder()
        assertThat(settings.settings.value).isEqualTo(LocalCopySettings(enabled = true, folderLost = true))
        assertThat(folders.released).containsExactly(FOLDER)
    }

    @Test
    fun `a failure other than the folder is reported as is`() = runTest {
        val recents = InMemoryRecents(entry(URI, temporary = true))
        recents.answers += LocalCopyResult.NotEnoughSpace
        val settings = InMemorySettings(LocalCopySettings(enabled = true, folder = FOLDER))

        val result = KeepLocalCopyUseCase(settings, recents, folders)(URI)

        assertThat(result).isEqualTo(LocalCopyResult.NotEnoughSpace)
        assertThat(settings.settings.value.folder).isEqualTo(FOLDER)
    }

    @Test
    fun `choosing a folder persists its permission and gives back the previous one`() = runTest {
        val settings = InMemorySettings(LocalCopySettings(folder = "content://tree/old", folderLost = true))
        val choose = ChooseLocalCopyFolderUseCase(settings, folders)

        val chosen = choose(FOLDER)

        assertThat(chosen).isTrue()
        assertThat(settings.settings.value.folder).isEqualTo(FOLDER)
        assertThat(settings.settings.value.folderLost).isFalse()
        assertThat(folders.persisted).containsExactly(FOLDER)
        assertThat(folders.released).containsExactly("content://tree/old")
    }

    @Test
    fun `a folder whose permission cannot be persisted is not chosen`() = runTest {
        folders.persistable = false
        val settings = InMemorySettings()

        val chosen = ChooseLocalCopyFolderUseCase(settings, folders)(FOLDER)

        assertThat(chosen).isFalse()
        assertThat(settings.settings.value.folder).isNull()
    }

    @Test
    fun `choosing the private storage gives back the folder`() = runTest {
        val settings = InMemorySettings(LocalCopySettings(folder = FOLDER))

        ChooseLocalCopyFolderUseCase(settings, folders)(null)

        assertThat(settings.settings.value.folder).isNull()
        assertThat(folders.released).containsExactly(FOLDER)
    }

    @Test
    fun `choosing the same folder again keeps its permission`() = runTest {
        val settings = InMemorySettings(LocalCopySettings(folder = FOLDER))

        ChooseLocalCopyFolderUseCase(settings, folders)(FOLDER)

        assertThat(folders.released).isEmpty()
    }

    @Test
    fun `checking a usable folder changes nothing`() = runTest {
        folders.usable += FOLDER
        val settings = InMemorySettings(LocalCopySettings(folder = FOLDER))

        assertThat(CheckLocalCopyFolderUseCase(settings, folders)()).isFalse()
        assertThat(settings.settings.value.folder).isEqualTo(FOLDER)
    }

    @Test
    fun `checking a lost folder goes back to the private storage`() = runTest {
        val settings = InMemorySettings(LocalCopySettings(enabled = true, folder = FOLDER))

        assertThat(CheckLocalCopyFolderUseCase(settings, folders)()).isTrue()
        assertThat(settings.settings.value).isEqualTo(LocalCopySettings(enabled = true, folderLost = true))
        assertThat(folders.released).containsExactly(FOLDER)
    }

    @Test
    fun `checking without a folder does nothing`() = runTest {
        assertThat(CheckLocalCopyFolderUseCase(InMemorySettings(), folders)()).isFalse()
    }

    @Test
    fun `the other use cases forward to their repositories`() = runTest {
        val settings = InMemorySettings()
        val recents = InMemoryRecents()

        SetLocalCopyEnabledUseCase(settings)(true)

        assertThat(ObserveLocalCopySettingsUseCase(settings)().first().enabled).isTrue()
        assertThat(ObserveLocalCopiesSizeUseCase(recents)().first()).isEqualTo(SIZE)
        assertThat(DeleteLocalCopiesUseCase(recents)()).isEqualTo(2)
        assertThat(GetLocalCopyFolderNameUseCase(folders)(FOLDER)).isEqualTo("Lutrin")
    }

    @Test
    fun `a copy is at most 512 MiB`() {
        assertThat(MAX_LOCAL_COPY_BYTES).isEqualTo(536_870_912L)
    }

    private companion object {
        const val URI = "content://mail/attachment/1"
        const val FOLDER = "content://tree/Lutrin"
        const val SIZE = 4_096L

        fun entry(uri: String, temporary: Boolean) = RecentDocument(
            documentId = documentIdFor(uri),
            uri = uri,
            displayName = "Facture",
            sizeBytes = 1_024L,
            pageCount = 2,
            lastOpenedAt = Instant.parse("2026-12-03T10:00:00Z"),
            lastPage = 0,
            thumbnailPath = null,
            isTemporary = temporary,
        )
    }
}
