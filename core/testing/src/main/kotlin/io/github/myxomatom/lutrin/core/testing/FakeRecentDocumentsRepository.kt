// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.testing

import io.github.myxomatom.lutrin.core.domain.localcopy.LocalCopyResult
import io.github.myxomatom.lutrin.core.domain.pdf.PageRotation
import io.github.myxomatom.lutrin.core.domain.recents.DocumentOpening
import io.github.myxomatom.lutrin.core.domain.recents.RecentDocument
import io.github.myxomatom.lutrin.core.domain.recents.RecentDocumentsRepository
import io.github.myxomatom.lutrin.core.domain.recents.documentIdFor
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Date of the fake clock used by default: 9 November 2026, 20:41 UTC. */
val FAKE_NOW: Instant = Instant.parse("2026-11-09T20:41:00Z")

/**
 * In-memory [RecentDocumentsRepository] for tests: keeps the order and the limit of the real
 * one, and records the calls that have no visible state.
 *
 * @param initial entries before any change, most recent first.
 * @property clock date given to recorded openings.
 */
@Suppress("TooManyFunctions") // Implements every operation of the repository.
class FakeRecentDocumentsRepository(
    initial: List<RecentDocument> = emptyList(),
    var clock: Clock = Clock.fixed(FAKE_NOW, ZoneOffset.UTC),
) : RecentDocumentsRepository {
    private val state = MutableStateFlow(initial)

    /** Every call to [updateThumbnail], in order. */
    val thumbnailRequests: MutableList<ThumbnailRequest> = CopyOnWriteArrayList()

    /** Every call to [saveLastPage], in order, as `(uri, page)`. */
    val savedPages: MutableList<Pair<String, Int>> = CopyOnWriteArrayList()

    /** Every call to [saveRotation], in order, as `(uri, rotation)`. */
    val savedRotations: MutableList<Pair<String, PageRotation>> = CopyOnWriteArrayList()

    /** Every call to [remove], in order, as `(documentId, openedAt)`. */
    val removals: MutableList<Pair<String, Instant?>> = CopyOnWriteArrayList()

    /** URIs received with a temporary access only: [recordOpening] marks their entries temporary. */
    val temporaryUris: MutableSet<String> = mutableSetOf()

    /**
     * URIs whose document is no longer readable, as the system would say: [purgeInaccessible]
     * removes the temporary entries among them, and only those.
     */
    val inaccessibleUris: MutableSet<String> = mutableSetOf()

    /** Number of calls to [purgeInaccessible]. */
    var purgeCount: Int = 0
        private set

    /** Every call to [keepLocalCopy], in order, as `(uri, folder)`. */
    val copyRequests: MutableList<Pair<String, String?>> = CopyOnWriteArrayList()

    /** URIs of the local copies, by URI of the entry: what [readableUri] answers. */
    val localCopies: MutableMap<String, String> = mutableMapOf()

    /**
     * What [keepLocalCopy] answers; a copy is recorded only for [LocalCopyResult.Copied] and
     * [LocalCopyResult.Reused].
     */
    var copyResult: LocalCopyResult = LocalCopyResult.Copied

    /** Bytes taken by the copies, as [localCopiesSize] emits them; set it to simulate copies. */
    val copiesSize: MutableStateFlow<Long> = MutableStateFlow(0L)

    /** Number of calls to [deleteLocalCopies]. */
    var deleteCopiesCount: Int = 0
        private set

    /** Number of calls to [clear]. */
    var clearCount: Int = 0
        private set

    /** What [updateThumbnail] answers. */
    var thumbnailResult: Boolean = true

    /** When `true`, [recordOpening] stores nothing and returns `null`, like a full storage. */
    var failRecording: Boolean = false

    /**
     * One call to [updateThumbnail].
     *
     * @property documentId the entry.
     * @property onlyIfOutdated the flag given.
     */
    data class ThumbnailRequest(val documentId: String, val onlyIfOutdated: Boolean)

    /** Current entries; a [StateFlow], so tests can read [StateFlow.value] directly. */
    override val recentDocuments: StateFlow<List<RecentDocument>> = state

    /** Looks the entry up in memory. */
    override suspend fun findByUri(uri: String): RecentDocument? = state.value.firstOrNull { it.uri == uri }

    /**
     * Moves or adds the entry to the top, keeping at most [RecentDocument.MAX_COUNT] entries; a
     * protected opening drops the thumbnail, like the real repository (ADR 0017).
     */
    override suspend fun recordOpening(opening: DocumentOpening): RecentDocument? {
        if (failRecording) return null
        val previous = findByUri(opening.uri)
        val entry =
            RecentDocument(
                documentId = documentIdFor(opening.uri),
                uri = opening.uri,
                displayName = previous?.displayName ?: opening.fallbackName,
                sizeBytes = previous?.sizeBytes,
                pageCount = opening.pageCount,
                lastOpenedAt = clock.instant(),
                lastPage = opening.page,
                thumbnailPath = previous?.thumbnailPath?.takeUnless { opening.isProtected },
                thumbnailDrawnAt = previous?.thumbnailDrawnAt?.takeUnless { opening.isProtected },
                isProtected = opening.isProtected,
                rotation = previous?.rotation ?: PageRotation.NONE,
                isTemporary = opening.uri in temporaryUris,
            )
        state.value = (listOf(entry) + state.value.filterNot { it.uri == opening.uri }).take(RecentDocument.MAX_COUNT)
        return entry
    }

    /** Records the call in [savedPages] and updates the entry, if any. */
    override suspend fun saveLastPage(uri: String, page: Int) {
        savedPages += uri to page
        state.value = state.value.map { if (it.uri == uri) it.copy(lastPage = page) else it }
    }

    /** Records the call in [savedRotations] and updates the entry, if any. */
    override suspend fun saveRotation(uri: String, rotation: PageRotation) {
        savedRotations += uri to rotation
        state.value = state.value.map { if (it.uri == uri) it.copy(rotation = rotation) else it }
    }

    /** Records the call in [thumbnailRequests] and returns [thumbnailResult]. */
    override suspend fun updateThumbnail(documentId: String, onlyIfOutdated: Boolean): Boolean {
        thumbnailRequests += ThumbnailRequest(documentId, onlyIfOutdated)
        return thumbnailResult
    }

    /**
     * Records the call in [removals] and drops the entry, unless it was opened again since
     * [openedAt]. Like the real repository, removing an unknown entry is a no-op.
     */
    override suspend fun remove(documentId: String, openedAt: Instant?): Boolean {
        removals += documentId to openedAt
        val before = state.value
        state.value =
            before.filterNot { it.documentId == documentId && (openedAt == null || it.lastOpenedAt == openedAt) }
        return state.value.size != before.size
    }

    /** Counts the call in [clearCount] and empties the list. */
    override suspend fun clear(): Int {
        clearCount++
        return state.value.size.also { state.value = emptyList() }
    }

    /**
     * Counts the call in [purgeCount] and drops the temporary entries whose URI is in
     * [inaccessibleUris]; an entry that is not temporary is never dropped, like the real one.
     */
    override suspend fun purgeInaccessible(): Int {
        purgeCount++
        val before = state.value
        state.value = before.filterNot { it.isTemporary && it.uri in inaccessibleUris }
        return before.size - state.value.size
    }

    /**
     * Records the call in [copyRequests] and answers [copyResult]. A temporary entry that gets a
     * copy is then read from it ([readableUri]) and no longer temporary, like the real one.
     */
    override suspend fun keepLocalCopy(uri: String, folder: String?): LocalCopyResult {
        copyRequests += uri to folder
        val copied = copyResult == LocalCopyResult.Copied || copyResult == LocalCopyResult.Reused
        val entry = findByUri(uri)?.takeIf { it.isTemporary }
        if (!copied || entry == null) return if (entry == null) LocalCopyResult.NotNeeded else copyResult
        localCopies[uri] = "content://fake.localcopies/${entry.documentId}.pdf"
        state.value = state.value.map { if (it.uri == uri) it.copy(isTemporary = false, hasLocalCopy = true) else it }
        return copyResult
    }

    /** The URI of the copy recorded in [localCopies], otherwise [uri]. */
    override suspend fun readableUri(uri: String): String = localCopies[uri] ?: uri

    /** Emits [copiesSize]. */
    override val localCopiesSize: StateFlow<Long> = copiesSize

    /**
     * Counts the call in [deleteCopiesCount], forgets every copy and empties [copiesSize]: the
     * entries that relied on one are temporary again, and those in [inaccessibleUris] leave.
     */
    override suspend fun deleteLocalCopies(): Int {
        deleteCopiesCount++
        localCopies.clear()
        copiesSize.value = 0L
        state.value = state.value.map { if (it.hasLocalCopy) it.copy(isTemporary = true, hasLocalCopy = false) else it }
        val before = state.value
        state.value = before.filterNot { it.isTemporary && it.uri in inaccessibleUris }
        return before.size - state.value.size
    }
}
