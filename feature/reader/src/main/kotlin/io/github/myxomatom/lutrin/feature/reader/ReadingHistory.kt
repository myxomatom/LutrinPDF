// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.feature.reader

import io.github.myxomatom.lutrin.core.domain.dispatchers.ApplicationScope
import io.github.myxomatom.lutrin.core.domain.document.GetDocumentNameUseCase
import io.github.myxomatom.lutrin.core.domain.localcopy.KeepLocalCopyUseCase
import io.github.myxomatom.lutrin.core.domain.pdf.PageRotation
import io.github.myxomatom.lutrin.core.domain.recents.DocumentOpening
import io.github.myxomatom.lutrin.core.domain.recents.GetReadableUriUseCase
import io.github.myxomatom.lutrin.core.domain.recents.GetSavedRotationUseCase
import io.github.myxomatom.lutrin.core.domain.recents.GetStartPageUseCase
import io.github.myxomatom.lutrin.core.domain.recents.IsRecentDocumentUseCase
import io.github.myxomatom.lutrin.core.domain.recents.RecordDocumentOpeningUseCase
import io.github.myxomatom.lutrin.core.domain.recents.RemoveRecentDocumentUseCase
import io.github.myxomatom.lutrin.core.domain.recents.SaveLastPageUseCase
import io.github.myxomatom.lutrin.core.domain.recents.SaveRotationUseCase
import io.github.myxomatom.lutrin.core.domain.recents.documentIdFor
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * What the reader tells the recent list about one document (F11, F12, ADR 0015): where to start,
 * the opening itself, and the page the user is on; and, for a document that cannot be opened any
 * more, whether it is in the list and its removal (V8, ADR 0016). One instance per reader: it
 * remembers the last page it saved, so that it writes only when the page really changed.
 *
 * The page is saved [SAVE_DELAY] after the user stops changing page (never once per frame or
 * per page flicked through), and once more when the reader closes, in [applicationScope], which
 * outlives the reader. Saving a page never adds an entry: a document removed from the list
 * while a reader is open on it stays out of it.
 *
 * Nothing here ever sees the password of a protected document (ADR 0017): an opening only says
 * that one was needed.
 *
 * The rotation of the display (F27, ADR 0032) is kept the same way, at once when it changes: in
 * [applicationScope], once the opening is recorded (so that the recording never overwrites it).
 *
 * A document received with a temporary access is copied locally once its opening is recorded,
 * when the user turned the option on (ADR 0033): in [applicationScope], so that the reading never
 * waits for it and leaving the reader does not cut it short. A document that has a copy is read
 * from it ([readableUri]), while the recent list keeps knowing it by its URI.
 *
 * @param getStartPage chooses the first page: explicit, saved, or the first one.
 * @param getSavedRotation the rotation the document was last shown with.
 * @param saveRotation stores the rotation.
 * @param recordOpening adds the document to the recent list; its thumbnail is drawn later, by
 *   the library, so that it never competes with this opening (ADR 0015).
 * @param saveLastPage stores the page.
 * @param isRecentDocument tells whether a document is in the list.
 * @param removeRecentDocument removes a document from the list.
 * @param getReadableUri where to read a document from: its local copy, or its URI.
 * @param keepLocalCopy copies a document received with a temporary access, if the user asked for it.
 * @param getDocumentName names a document before it is open (password dialog).
 * @param applicationScope where the last write and the removal run once the reader is gone.
 */
@Suppress("LongParameterList") // Use cases injected by Hilt.
class ReadingHistory @Inject constructor(
    private val getStartPage: GetStartPageUseCase,
    private val getSavedRotation: GetSavedRotationUseCase,
    private val saveRotation: SaveRotationUseCase,
    private val recordOpening: RecordDocumentOpeningUseCase,
    private val saveLastPage: SaveLastPageUseCase,
    private val isRecentDocument: IsRecentDocumentUseCase,
    private val removeRecentDocument: RemoveRecentDocumentUseCase,
    private val getReadableUri: GetReadableUriUseCase,
    private val keepLocalCopy: KeepLocalCopyUseCase,
    private val getDocumentName: GetDocumentNameUseCase,
    @param:ApplicationScope private val applicationScope: CoroutineScope,
) {
    /** Whether the opening was recorded: `false` when it could not be, or once [follow] stopped first. */
    private val recorded = CompletableDeferred<Boolean>()

    /** Last page stored for the followed document; `null` until it is recorded. */
    private var savedPage: Int? = null

    /**
     * The page to open a document at: [requestedPage] when given, otherwise the saved page,
     * otherwise the first page; always within the document.
     *
     * @param uri the document.
     * @param requestedPage zero-based page asked by the navigation, or `null`.
     * @param pageCount number of pages of the open document.
     */
    suspend fun startPage(uri: String, requestedPage: Int?, pageCount: Int): Int =
        getStartPage(uri, requestedPage, pageCount)

    /**
     * Records [opening] in the recent list, then saves the pages of [currentPage] until the
     * calling coroutine is cancelled. Records nothing more if the opening could not be stored.
     *
     * @param opening the document just opened, with its start page.
     * @param currentPage the zero-based page shown, starting with the start page.
     */
    @OptIn(FlowPreview::class)
    suspend fun follow(opening: DocumentOpening, currentPage: Flow<Int>) {
        try {
            val entry = recordOpening(opening)
            recorded.complete(entry != null)
            entry ?: return
            savedPage = entry.lastPage
            // While the temporary access is still granted; the option is checked by the use case.
            if (entry.isTemporary) applicationScope.launch { keepLocalCopy(opening.uri) }
            currentPage.distinctUntilChanged().debounce(SAVE_DELAY).collect { save(opening.uri, it) }
        } finally {
            // Cancelled before the recording: a rotation waiting for it is dropped, never left hanging.
            recorded.complete(false)
        }
    }

    /**
     * Where to read the document from: its local copy when it has one (ADR 0033), otherwise
     * [uri] itself.
     *
     * @param uri the document, as the recent list knows it.
     */
    suspend fun readableUri(uri: String): String = getReadableUri(uri)

    /**
     * The rotation to show a document with: the one saved with its reading position, or none.
     *
     * @param uri the document.
     */
    suspend fun startRotation(uri: String): PageRotation = getSavedRotation(uri)

    /**
     * Saves [rotation] for the document, once its opening is recorded. Does not suspend: the write
     * runs in the application scope, so that a rotation chosen just before leaving is kept. Nothing
     * is saved for a document that could not be recorded.
     *
     * @param uri the document.
     * @param rotation the rotation now shown.
     */
    fun saveRotation(uri: String, rotation: PageRotation) {
        applicationScope.launch { if (recorded.await()) saveRotation.invoke(uri, rotation) }
    }

    /**
     * Saves [page] when the reader closes, if it was not saved yet. Does not suspend: the write
     * runs in the application scope.
     *
     * @param uri the document.
     * @param page zero-based page shown when the reader closes.
     */
    fun saveOnClose(uri: String, page: Int) {
        if (savedPage == null || savedPage == page) return
        savedPage = page
        applicationScope.launch { saveLastPage(uri, page) }
    }

    /**
     * Whether the document is in the recent list.
     *
     * @param uri the document.
     */
    suspend fun isRecent(uri: String): Boolean = isRecentDocument(uri)

    /**
     * The name of a document that is not open yet: its name in the recent list, or the one its
     * provider gives.
     *
     * @param uri the document.
     * @return the name, or `null` when none is known.
     */
    suspend fun documentName(uri: String): String? = getDocumentName(uri)

    /**
     * Removes the document from the recent list, with its saved page, permission and thumbnail
     * (« Retirer des récents » of V8). Does not suspend: the removal runs in the application
     * scope, so that it completes although the reader closes at once.
     *
     * @param uri the document.
     */
    fun remove(uri: String) {
        applicationScope.launch { removeRecentDocument(documentIdFor(uri)) }
    }

    private suspend fun save(uri: String, page: Int) {
        if (page == savedPage) return
        savedPage = page
        saveLastPage(uri, page)
    }

    /** Timing of the writes. */
    companion object {
        /** Quiet time after the last page change before the page is written. */
        val SAVE_DELAY = 1.seconds
    }
}
