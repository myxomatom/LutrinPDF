// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.feature.reader

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.myxomatom.lutrin.core.domain.document.GetDocumentNameUseCase
import io.github.myxomatom.lutrin.core.domain.document.GetDocumentPropertiesUseCase
import io.github.myxomatom.lutrin.core.domain.localcopy.KeepLocalCopyUseCase
import io.github.myxomatom.lutrin.core.domain.pdf.PageRotation
import io.github.myxomatom.lutrin.core.domain.pdf.PageSize
import io.github.myxomatom.lutrin.core.domain.pdf.PdfError
import io.github.myxomatom.lutrin.core.domain.pdf.RenderOptions
import io.github.myxomatom.lutrin.core.domain.recents.GetReadableUriUseCase
import io.github.myxomatom.lutrin.core.domain.recents.GetSavedRotationUseCase
import io.github.myxomatom.lutrin.core.domain.recents.GetStartPageUseCase
import io.github.myxomatom.lutrin.core.domain.recents.IsRecentDocumentUseCase
import io.github.myxomatom.lutrin.core.domain.recents.RecentDocument
import io.github.myxomatom.lutrin.core.domain.recents.RecordDocumentOpeningUseCase
import io.github.myxomatom.lutrin.core.domain.recents.RemoveRecentDocumentUseCase
import io.github.myxomatom.lutrin.core.domain.recents.SaveLastPageUseCase
import io.github.myxomatom.lutrin.core.domain.recents.SaveRotationUseCase
import io.github.myxomatom.lutrin.core.domain.recents.documentIdFor
import io.github.myxomatom.lutrin.core.domain.settings.AppSettings
import io.github.myxomatom.lutrin.core.domain.settings.DocumentColorMode
import io.github.myxomatom.lutrin.core.domain.settings.DocumentColors
import io.github.myxomatom.lutrin.core.domain.settings.FitMode
import io.github.myxomatom.lutrin.core.domain.settings.ObserveSettingsUseCase
import io.github.myxomatom.lutrin.core.domain.settings.ScrollMode
import io.github.myxomatom.lutrin.core.domain.settings.SetDocumentColorModeUseCase
import io.github.myxomatom.lutrin.core.domain.settings.SetFitModeUseCase
import io.github.myxomatom.lutrin.core.domain.settings.SetLockOrientationUseCase
import io.github.myxomatom.lutrin.core.domain.settings.SetScrollModeUseCase
import io.github.myxomatom.lutrin.core.pdf.DocumentSource
import io.github.myxomatom.lutrin.core.testing.A4
import io.github.myxomatom.lutrin.core.testing.FAKE_NOW
import io.github.myxomatom.lutrin.core.testing.FakeDocumentInfoResolver
import io.github.myxomatom.lutrin.core.testing.FakeDocumentNameResolver
import io.github.myxomatom.lutrin.core.testing.FakeLocalCopyFolders
import io.github.myxomatom.lutrin.core.testing.FakeLocalCopySettingsRepository
import io.github.myxomatom.lutrin.core.testing.FakePdfDocument
import io.github.myxomatom.lutrin.core.testing.FakePdfEngine
import io.github.myxomatom.lutrin.core.testing.FakeRecentDocumentsRepository
import io.github.myxomatom.lutrin.core.testing.FakeSettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class ReaderViewModelTest {
    private val localCopySettings = FakeLocalCopySettingsRepository()

    private val dispatcher = StandardTestDispatcher()
    private val uri = "content://com.example.provider/document/contrat%20de%20location.pdf"

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private var recents = FakeRecentDocumentsRepository()

    private fun TestScope.newViewModel(
        engine: FakePdfEngine,
        settings: FakeSettingsRepository = FakeSettingsRepository(),
        page: Int? = null,
    ) = ReaderViewModel(
        SavedStateHandle(listOfNotNull(READER_URI_ARG to uri, page?.let { READER_PAGE_ARG to it }).toMap()),
        engine,
        dispatcher,
        dispatcher,
        ObserveSettingsUseCase(settings),
        SetScrollModeUseCase(settings),
        SetDocumentColorModeUseCase(settings),
        SetFitModeUseCase(settings),
        SetLockOrientationUseCase(settings),
        ReadingHistory(
            GetStartPageUseCase(recents),
            GetSavedRotationUseCase(recents),
            SaveRotationUseCase(recents),
            RecordDocumentOpeningUseCase(recents),
            SaveLastPageUseCase(recents),
            IsRecentDocumentUseCase(recents),
            RemoveRecentDocumentUseCase(recents),
            GetReadableUriUseCase(recents),
            KeepLocalCopyUseCase(localCopySettings, recents, FakeLocalCopyFolders()),
            GetDocumentNameUseCase(recents, FakeDocumentNameResolver()),
            // A child of the test, so that advanceUntilIdle runs the write done on closing.
            this,
        ),
        GetDocumentPropertiesUseCase(FakeDocumentInfoResolver()),
    )

    private fun TestScope.viewModel(
        engine: FakePdfEngine,
        settings: FakeSettingsRepository = FakeSettingsRepository(),
    ): ReaderViewModel = newViewModel(engine, settings).also { advanceUntilIdle() }

    private fun TestScope.openDocument(
        pageCount: Int = 3,
        settings: FakeSettingsRepository = FakeSettingsRepository(),
    ): ReaderViewModel = viewModel(
        FakePdfEngine(
            Result.success(
                FakePdfDocument(
                    pageSizes = List(pageCount) {
                        A4
                    },
                ),
            ),
        ),
        settings,
    )

    private val ReaderViewModel.ready: ReaderUiState.Ready get() = uiState.value as ReaderUiState.Ready

    @Test
    fun `starts loading and opens the document from its URI`() = runTest(dispatcher) {
        val engine = FakePdfEngine()
        val viewModel = newViewModel(engine)

        assertThat(viewModel.uiState.value).isEqualTo(ReaderUiState.Loading)
        advanceUntilIdle()

        val source = engine.openedSources.single() as DocumentSource.FromUri
        assertThat(source.uri.toString()).isEqualTo(uri)
        assertThat(viewModel.uiState.value).isInstanceOf(ReaderUiState.Ready::class.java)
    }

    @Test
    fun `ready state lists the page sizes and the title`() = runTest(dispatcher) {
        val document = FakePdfDocument(pageSizes = listOf(A4, A4), title = "Contrat")

        val state = viewModel(FakePdfEngine(Result.success(document))).uiState.value as ReaderUiState.Ready

        assertThat(state.title).isEqualTo("Contrat")
        assertThat(state.pageSizes).containsExactly(A4, A4)
    }

    @Test
    fun `falls back to the file name when the document has no title`() = runTest(dispatcher) {
        val document = FakePdfDocument(title = null)

        val state = viewModel(FakePdfEngine(Result.success(document))).uiState.value as ReaderUiState.Ready

        assertThat(state.title).isEqualTo("contrat de location.pdf")
    }

    @Test
    fun `maps every engine error to a reader error`() = runTest(dispatcher) {
        val cases =
            mapOf(
                PdfError.UnsupportedFormat() to ReaderError.UNSUPPORTED_FORMAT,
                PdfError.NotAccessible() to ReaderError.NOT_ACCESSIBLE,
                PdfError.Unreadable() to ReaderError.UNREADABLE,
                IllegalStateException("unexpected") to ReaderError.UNREADABLE,
            )
        cases.forEach { (error, expected) ->
            val state = viewModel(FakePdfEngine(Result.failure(error))).uiState.value

            assertThat(state).isEqualTo(ReaderUiState.Error(expected))
        }
    }

    @Test
    fun `closes the document when the reader goes away`() = runTest(dispatcher) {
        val document = FakePdfDocument()
        val store = ViewModelStore()
        store.put("reader", viewModel(FakePdfEngine(Result.success(document))))

        store.clear()

        assertThat(document.isClosed).isTrue()
    }

    @Test
    fun `a page whose size cannot be read takes the size of the previous page`() = runTest(dispatcher) {
        val small = PageSize(420f, 595f)
        val document = FakePdfDocument(pageSizes = listOf(A4, small, A4, A4)).apply { unreadablePages = setOf(2, 3) }

        val state = viewModel(FakePdfEngine(Result.success(document))).ready

        assertThat(state.pageSizes).containsExactly(A4, small, small, small).inOrder()
        assertThat(document.isClosed).isFalse()
    }

    @Test
    fun `an unreadable first page takes the A4 size`() = runTest(dispatcher) {
        val square = PageSize(500f, 500f)
        val document = FakePdfDocument(pageSizes = listOf(square, square)).apply { unreadablePages = setOf(0) }

        val state = viewModel(FakePdfEngine(Result.success(document))).ready

        assertThat(state.pageSizes).containsExactly(A4, square).inOrder()
    }

    @Test
    fun `a document without any readable page shows the unreadable error`() = runTest(dispatcher) {
        val document = FakePdfDocument().apply { unreadablePages = setOf(0, 1, 2) }

        val state = viewModel(FakePdfEngine(Result.success(document))).uiState.value

        assertThat(state).isEqualTo(ReaderUiState.Error(ReaderError.UNREADABLE))
        assertThat(document.isClosed).isTrue()
        assertThat(recents.recentDocuments.value).isEmpty()
    }

    @Test
    fun `the document identifier is the one of the recent list, known before opening`() = runTest(dispatcher) {
        // Never opened: the key of the thumbnail transition does not wait for the engine (ADR 0019).
        val viewModel = newViewModel(FakePdfEngine())

        assertThat(viewModel.documentId).isEqualTo(documentIdFor(uri))
        assertThat(viewModel.uiState.value).isEqualTo(ReaderUiState.Loading)
    }

    @Test
    fun `display name decodes the last path segment`() {
        assertThat(
            displayName("content://provider/tree/primary%3ADocs%2Frapport%20final.pdf"),
        ).isEqualTo("rapport final.pdf")
        assertThat(displayName("file:///sdcard/a.pdf")).isEqualTo("a.pdf")
    }

    @Test
    fun `starts on the first page, scrolling continuously by default`() = runTest(dispatcher) {
        val state = openDocument().ready

        assertThat(state.scrollMode).isEqualTo(ScrollMode.CONTINUOUS)
        assertThat(state.currentPage).isEqualTo(0)
    }

    @Test
    fun `exposes the stored scroll mode`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository(AppSettings(scrollMode = ScrollMode.PAGED))

        assertThat(openDocument(settings = settings).ready.scrollMode).isEqualTo(ScrollMode.PAGED)
    }

    @Test
    fun `choosing a scroll mode stores it and shows it`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        val viewModel = openDocument(settings = settings)

        viewModel.onScrollModeChange(ScrollMode.PAGED)
        advanceUntilIdle()

        assertThat(settings.settings.value.scrollMode).isEqualTo(ScrollMode.PAGED)
        assertThat(viewModel.ready.scrollMode).isEqualTo(ScrollMode.PAGED)
    }

    @Test
    fun `the pages fill the width when scrolling and show whole page by page until a fit is chosen`() =
        runTest(dispatcher) {
            val settings = FakeSettingsRepository()
            val viewModel = openDocument(settings = settings)

            assertThat(viewModel.ready.chosenFitMode).isNull()
            assertThat(viewModel.ready.fitMode).isEqualTo(FitMode.WIDTH)

            viewModel.onScrollModeChange(ScrollMode.PAGED)
            advanceUntilIdle()

            assertThat(viewModel.ready.fitMode).isEqualTo(FitMode.PAGE)
        }

    @Test
    fun `choosing a fit stores it and applies it in both scroll modes`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        val viewModel = openDocument(settings = settings)

        viewModel.onFitModeChange(FitMode.PAGE)
        advanceUntilIdle()

        assertThat(settings.settings.value.chosenFitMode).isEqualTo(FitMode.PAGE)
        assertThat(viewModel.ready.fitMode).isEqualTo(FitMode.PAGE)

        viewModel.onScrollModeChange(ScrollMode.PAGED)
        viewModel.onFitModeChange(FitMode.WIDTH)
        advanceUntilIdle()

        assertThat(viewModel.ready.fitMode).isEqualTo(FitMode.WIDTH)
    }

    @Test
    fun `the screen sleeps and the orientation is free by default`() = runTest(dispatcher) {
        val ready = openDocument().ready

        assertThat(ready.keepScreenOn).isFalse()
        assertThat(ready.lockOrientation).isFalse()
    }

    @Test
    fun `locking the orientation stores it and shows it`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        val viewModel = openDocument(settings = settings)

        viewModel.onLockOrientationChange(true)
        advanceUntilIdle()

        assertThat(settings.settings.value.lockOrientation).isTrue()
        assertThat(viewModel.ready.lockOrientation).isTrue()
    }

    @Test
    fun `keeping the screen on is followed live from the settings`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        val viewModel = openDocument(settings = settings)

        settings.setKeepScreenOn(true)
        advanceUntilIdle()

        assertThat(viewModel.ready.keepScreenOn).isTrue()
    }

    @Test
    fun `the document keeps its original colours by default, in the dark theme too`() = runTest(dispatcher) {
        val ready = openDocument().ready

        assertThat(ready.documentColors).isEqualTo(DocumentColors())
        assertThat(ready.renderOptions(darkTheme = false)).isEqualTo(RenderOptions.ORIGINAL)
        assertThat(ready.renderOptions(darkTheme = true)).isEqualTo(RenderOptions.ORIGINAL)
    }

    @Test
    fun `choosing the document colours stores them and draws the pages with them`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        val viewModel = openDocument(settings = settings)

        viewModel.onDocumentColorModeChange(DocumentColorMode.SEPIA)
        advanceUntilIdle()

        assertThat(settings.settings.value.documentColors.chosen).isEqualTo(DocumentColorMode.SEPIA)
        assertThat(viewModel.ready.renderOptions(darkTheme = true)).isEqualTo(RenderOptions(DocumentColorMode.SEPIA))
    }

    @Test
    fun `following the dark theme set elsewhere turns the open document to night in the dark theme`() =
        runTest(dispatcher) {
            val settings = FakeSettingsRepository()
            val viewModel = openDocument(settings = settings)

            settings.setFollowDarkTheme(true)
            advanceUntilIdle()

            val night = RenderOptions(DocumentColorMode.NIGHT)
            assertThat(viewModel.ready.renderOptions(darkTheme = true)).isEqualTo(night)
            assertThat(viewModel.ready.renderOptions(darkTheme = false)).isEqualTo(RenderOptions.ORIGINAL)
        }

    @Test
    fun `the page preview of the slider is on by default`() = runTest(dispatcher) {
        assertThat(openDocument().ready.pagePreview).isTrue()
    }

    @Test
    fun `exposes the stored page preview choice`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository(AppSettings(pagePreview = false))

        assertThat(openDocument(settings = settings).ready.pagePreview).isFalse()
    }

    @Test
    fun `the page preview choice made elsewhere reaches the open reader`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        val viewModel = openDocument(settings = settings)

        settings.setPagePreview(false)
        advanceUntilIdle()

        assertThat(viewModel.ready.pagePreview).isFalse()
    }

    @Test
    fun `switching scroll mode keeps the current page`() = runTest(dispatcher) {
        val viewModel = openDocument(pageCount = 5)

        viewModel.onPageChange(3)
        viewModel.onScrollModeChange(ScrollMode.PAGED)
        advanceUntilIdle()

        assertThat(viewModel.ready.scrollMode).isEqualTo(ScrollMode.PAGED)
        assertThat(viewModel.ready.currentPage).isEqualTo(3)

        viewModel.onScrollModeChange(ScrollMode.CONTINUOUS)
        advanceUntilIdle()

        assertThat(viewModel.ready.currentPage).isEqualTo(3)
    }

    @Test
    fun `switching scroll mode on the last page stays on it`() = runTest(dispatcher) {
        val viewModel = openDocument(pageCount = 3)

        viewModel.onPageChange(2)
        viewModel.onScrollModeChange(ScrollMode.PAGED)
        advanceUntilIdle()

        assertThat(viewModel.ready.currentPage).isEqualTo(2)
    }

    @Test
    fun `a reported page is clamped to the document`() = runTest(dispatcher) {
        val viewModel = openDocument(pageCount = 3)

        viewModel.onPageChange(7)
        advanceUntilIdle()
        assertThat(viewModel.ready.currentPage).isEqualTo(2)

        viewModel.onPageChange(-1)
        advanceUntilIdle()
        assertThat(viewModel.ready.currentPage).isEqualTo(0)
    }

    @Test
    fun `a one-page document always stays on its page`() = runTest(dispatcher) {
        val viewModel = openDocument(pageCount = 1)

        viewModel.onPageChange(1)
        viewModel.onScrollModeChange(ScrollMode.PAGED)
        advanceUntilIdle()

        assertThat(viewModel.ready.currentPage).isEqualTo(0)
        assertThat(viewModel.ready.scrollMode).isEqualTo(ScrollMode.PAGED)
    }

    @Test
    fun `a page reported before the document is open is ignored`() = runTest(dispatcher) {
        val viewModel = newViewModel(FakePdfEngine())

        viewModel.onPageChange(2)
        advanceUntilIdle()

        assertThat(viewModel.ready.currentPage).isEqualTo(0)
    }

    @Test
    fun `an error stays an error whatever the scroll mode`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        val viewModel = viewModel(FakePdfEngine(Result.failure(PdfError.Unreadable())), settings)

        viewModel.onScrollModeChange(ScrollMode.PAGED)
        viewModel.onPageChange(1)
        advanceUntilIdle()

        assertThat(viewModel.uiState.value).isEqualTo(ReaderUiState.Error(ReaderError.UNREADABLE))
        assertThat(settings.settings.value.scrollMode).isEqualTo(ScrollMode.PAGED)
    }

    private fun TestScope.openAtPage(page: Int?, pageCount: Int = 5): ReaderViewModel =
        newViewModel(FakePdfEngine(Result.success(FakePdfDocument(List(pageCount) { A4 }))), page = page)
            .also { advanceUntilIdle() }

    @Test
    fun `opens at the page given by the navigation`() = runTest(dispatcher) {
        assertThat(openAtPage(page = 3).ready.currentPage).isEqualTo(3)
    }

    @Test
    fun `opens at the first page without a page argument`() = runTest(dispatcher) {
        assertThat(openAtPage(page = null).ready.currentPage).isEqualTo(0)
    }

    @Test
    fun `a page beyond the document opens the last page`() = runTest(dispatcher) {
        assertThat(openAtPage(page = 5, pageCount = 5).ready.currentPage).isEqualTo(4)
        assertThat(openAtPage(page = Int.MAX_VALUE, pageCount = 5).ready.currentPage).isEqualTo(4)
    }

    @Test
    fun `a negative page opens the first page`() = runTest(dispatcher) {
        assertThat(openAtPage(page = -3).ready.currentPage).isEqualTo(0)
    }

    @Test
    fun `the first ready state already shows the requested page`() = runTest(dispatcher) {
        val viewModel = newViewModel(FakePdfEngine(Result.success(FakePdfDocument(List(5) { A4 }))), page = 2)
        val states = mutableListOf<ReaderUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect { states += it } }

        advanceUntilIdle()

        assertThat(states.filterIsInstance<ReaderUiState.Ready>().map { it.currentPage }).containsExactly(2)
    }

    // Recent documents and reading position (F11, F12, ADR 0015)

    private fun TestScope.openWithHistory(pageCount: Int = 5, page: Int? = null): ReaderViewModel {
        val document = FakePdfDocument(List(pageCount) { A4 }, title = "Contrat")
        return newViewModel(FakePdfEngine(Result.success(document)), page = page).also { advanceUntilIdle() }
    }

    private fun recordedPage(): Int? = recents.recentDocuments.value.firstOrNull { it.uri == uri }?.lastPage

    private fun recentEntry(lastPage: Int, pageCount: Int = 10) = RecentDocument(
        documentId = documentIdFor(uri),
        uri = uri,
        displayName = "Contrat",
        sizeBytes = null,
        pageCount = pageCount,
        lastOpenedAt = FAKE_NOW,
        lastPage = lastPage,
        thumbnailPath = null,
    )

    @Test
    fun `a successful opening is recorded with its start page, its thumbnail left to the library`() =
        runTest(dispatcher) {
            openWithHistory(pageCount = 5, page = 2)

            val entry = recents.recentDocuments.value.single()
            assertThat(entry.uri).isEqualTo(uri)
            assertThat(entry.pageCount).isEqualTo(5)
            assertThat(entry.lastPage).isEqualTo(2)
            assertThat(entry.displayName).isEqualTo("Contrat")
            assertThat(recents.thumbnailRequests).isEmpty()
        }

    @Test
    fun `a document without title is recorded under its file name`() = runTest(dispatcher) {
        viewModel(FakePdfEngine(Result.success(FakePdfDocument(title = null))))

        assertThat(recents.recentDocuments.value.single().displayName).isEqualTo("contrat de location.pdf")
    }

    @Test
    fun `a document that fails to open is not recorded`() = runTest(dispatcher) {
        listOf(PdfError.NotAccessible(), PdfError.Unreadable(), PdfError.PasswordRequired()).forEach { error ->
            viewModel(FakePdfEngine(Result.failure(error)))
        }

        assertThat(recents.recentDocuments.value).isEmpty()
        assertThat(recents.thumbnailRequests).isEmpty()
    }

    @Test
    fun `resumes at the saved page without an explicit page`() = runTest(dispatcher) {
        recents = FakeRecentDocumentsRepository(listOf(recentEntry(lastPage = 3)))

        assertThat(openWithHistory(pageCount = 10).ready.currentPage).isEqualTo(3)
    }

    @Test
    fun `an explicit page wins over the saved page`() = runTest(dispatcher) {
        recents = FakeRecentDocumentsRepository(listOf(recentEntry(lastPage = 3)))

        val viewModel = openWithHistory(pageCount = 10, page = 7)

        assertThat(viewModel.ready.currentPage).isEqualTo(7)
        assertThat(recordedPage()).isEqualTo(7)
    }

    @Test
    fun `a saved page beyond a document that got shorter opens its last page`() = runTest(dispatcher) {
        recents = FakeRecentDocumentsRepository(listOf(recentEntry(lastPage = 40, pageCount = 50)))

        val viewModel = openWithHistory(pageCount = 6)

        assertThat(viewModel.ready.currentPage).isEqualTo(5)
        assertThat(recents.recentDocuments.value.single().pageCount).isEqualTo(6)
    }

    @Test
    fun `the page is saved once the user stops changing page`() = runTest(dispatcher) {
        val viewModel = openWithHistory(pageCount = 10)

        viewModel.onPageChange(1)
        advanceTimeBy(ReadingHistory.SAVE_DELAY / 2)
        viewModel.onPageChange(2)
        viewModel.onPageChange(3)
        advanceTimeBy(ReadingHistory.SAVE_DELAY / 2)
        assertThat(recents.savedPages).isEmpty()

        advanceUntilIdle()

        assertThat(recents.savedPages).containsExactly(uri to 3)
        assertThat(recordedPage()).isEqualTo(3)
    }

    @Test
    fun `coming back to the saved page writes nothing`() = runTest(dispatcher) {
        val viewModel = openWithHistory(pageCount = 10)

        viewModel.onPageChange(4)
        viewModel.onPageChange(0)
        advanceUntilIdle()

        assertThat(recents.savedPages).isEmpty()
    }

    @Test
    fun `closing the reader saves the page shown last`() = runTest(dispatcher) {
        val store = ViewModelStore()
        val viewModel = openWithHistory(pageCount = 10).also { store.put("reader", it) }

        viewModel.onPageChange(6)
        store.clear()
        advanceUntilIdle()

        assertThat(recents.savedPages).containsExactly(uri to 6)
    }

    @Test
    fun `closing the reader on the saved page writes nothing more`() = runTest(dispatcher) {
        val store = ViewModelStore()
        val viewModel = openWithHistory(pageCount = 10).also { store.put("reader", it) }
        viewModel.onPageChange(6)
        advanceUntilIdle()

        store.clear()
        advanceUntilIdle()

        assertThat(recents.savedPages).containsExactly(uri to 6)
    }

    @Test
    fun `closing a reader that could not open the document saves nothing`() = runTest(dispatcher) {
        val store = ViewModelStore()
        store.put("reader", viewModel(FakePdfEngine(Result.failure(PdfError.NotAccessible()))))

        store.clear()
        advanceUntilIdle()

        assertThat(recents.savedPages).isEmpty()
    }

    @Test
    fun `a document the storage could not record is read without saving pages`() = runTest(dispatcher) {
        recents.failRecording = true
        val store = ViewModelStore()
        val viewModel = openWithHistory(pageCount = 10).also { store.put("reader", it) }

        viewModel.onPageChange(4)
        advanceUntilIdle()
        assertThat(viewModel.ready.currentPage).isEqualTo(4)
        store.clear()
        advanceUntilIdle()

        assertThat(recents.savedPages).isEmpty()
        assertThat(recents.thumbnailRequests).isEmpty()
    }

    @Test
    fun `a document is not turned until the user turns it`() = runTest(dispatcher) {
        val viewModel = openDocument()

        assertThat(viewModel.ready.rotation).isEqualTo(PageRotation.NONE)
        assertThat(viewModel.ready.renderOptions(darkTheme = false).rotation).isEqualTo(PageRotation.NONE)
        assertThat(viewModel.ready.displayPageSizes).isEqualTo(viewModel.ready.pageSizes)
    }

    @Test
    fun `each turn is a quarter clockwise, saved for the document, and the fourth comes back`() = runTest(dispatcher) {
        val viewModel = openWithHistory(pageCount = 10)

        val shown = List(4) {
            viewModel.onRotate()
            advanceUntilIdle()
            viewModel.ready.rotation
        }

        assertThat(shown)
            .containsExactly(
                PageRotation.QUARTER,
                PageRotation.HALF,
                PageRotation.THREE_QUARTERS,
                PageRotation.NONE,
            ).inOrder()
        assertThat(recents.savedRotations.map { it.second }).isEqualTo(shown)
        assertThat(recents.findByUri(uri)?.rotation).isEqualTo(PageRotation.NONE)
    }

    @Test
    fun `a turned document shows its pages with their sides swapped, the document keeping its sizes`() =
        runTest(dispatcher) {
            val viewModel = openDocument(pageCount = 2)

            viewModel.onRotate()
            advanceUntilIdle()

            assertThat(viewModel.ready.pageSizes).containsExactly(A4, A4)
            assertThat(
                viewModel.ready.displayPageSizes,
            ).containsExactly(PageSize(A4.height, A4.width), PageSize(A4.height, A4.width))
            assertThat(viewModel.ready.renderOptions(darkTheme = true).rotation).isEqualTo(PageRotation.QUARTER)
        }

    @Test
    fun `a document opens with the rotation saved with its reading position`() = runTest(dispatcher) {
        recents = FakeRecentDocumentsRepository(listOf(recentEntry(lastPage = 3).copy(rotation = PageRotation.HALF)))

        val viewModel = openWithHistory(pageCount = 10)

        assertThat(viewModel.ready.rotation).isEqualTo(PageRotation.HALF)
        assertThat(viewModel.ready.currentPage).isEqualTo(3)
        assertThat(recents.findByUri(uri)?.rotation).isEqualTo(PageRotation.HALF)
    }

    @Test
    fun `turning before the document is open does nothing`() = runTest(dispatcher) {
        val viewModel = newViewModel(FakePdfEngine())

        viewModel.onRotate()
        advanceUntilIdle()

        assertThat(viewModel.ready.rotation).isEqualTo(PageRotation.NONE)
        assertThat(recents.savedRotations).isEmpty()
    }

    @Test
    fun `a document the storage could not record still turns, without saving it`() = runTest(dispatcher) {
        recents.failRecording = true
        val viewModel = openWithHistory(pageCount = 10)

        viewModel.onRotate()
        advanceUntilIdle()

        assertThat(viewModel.ready.rotation).isEqualTo(PageRotation.QUARTER)
        assertThat(recents.savedRotations).isEmpty()
    }

    @Test
    fun `opening the same document twice keeps a single entry`() = runTest(dispatcher) {
        openWithHistory(pageCount = 10)
        openWithHistory(pageCount = 10)

        assertThat(recents.recentDocuments.value).hasSize(1)
    }

    // Removal from the error screen (V8, ADR 0016)

    @Test
    fun `a recent document that cannot be opened offers to remove it`() = runTest(dispatcher) {
        recents = FakeRecentDocumentsRepository(listOf(recentEntry(lastPage = 3)))

        val state = viewModel(FakePdfEngine(Result.failure(PdfError.NotAccessible()))).uiState.value

        assertThat(state).isEqualTo(ReaderUiState.Error(ReaderError.NOT_ACCESSIBLE, inRecents = true))
    }

    @Test
    fun `a document out of the recent list does not offer to remove it`() = runTest(dispatcher) {
        val state = viewModel(FakePdfEngine(Result.failure(PdfError.NotAccessible()))).uiState.value

        assertThat(state).isEqualTo(ReaderUiState.Error(ReaderError.NOT_ACCESSIBLE, inRecents = false))
    }

    @Test
    fun `removing from the error screen removes the entry, even once the reader is closed`() = runTest(dispatcher) {
        recents = FakeRecentDocumentsRepository(listOf(recentEntry(lastPage = 3)))
        val store = ViewModelStore()
        val viewModel = viewModel(FakePdfEngine(Result.failure(PdfError.Unreadable()))).also { store.put("reader", it) }

        viewModel.onRemoveFromRecents()
        store.clear()
        advanceUntilIdle()

        assertThat(recents.removals).containsExactly(documentIdFor(uri) to null)
        assertThat(recents.recentDocuments.value).isEmpty()
    }

    @Test
    fun `once removed, the error screen no longer offers it and a second removal does nothing`() = runTest(dispatcher) {
        recents = FakeRecentDocumentsRepository(listOf(recentEntry(lastPage = 3)))
        val viewModel = viewModel(FakePdfEngine(Result.failure(PdfError.NotAccessible())))

        viewModel.onRemoveFromRecents()
        advanceUntilIdle()
        viewModel.onRemoveFromRecents()
        advanceUntilIdle()

        assertThat(recents.removals).hasSize(1)
        assertThat(viewModel.uiState.value)
            .isEqualTo(ReaderUiState.Error(ReaderError.NOT_ACCESSIBLE, inRecents = false))
    }

    @Test
    fun `removal is ignored when the error screen does not offer it`() = runTest(dispatcher) {
        viewModel(FakePdfEngine(Result.failure(PdfError.NotAccessible()))).onRemoveFromRecents()
        openWithHistory().onRemoveFromRecents()
        advanceUntilIdle()

        assertThat(recents.removals).isEmpty()
        assertThat(recents.recentDocuments.value).hasSize(1)
    }

    @Test
    fun `a reader open on a document removed meanwhile keeps working and does not bring it back`() =
        runTest(dispatcher) {
            val store = ViewModelStore()
            val viewModel = openWithHistory(pageCount = 10).also { store.put("reader", it) }
            recents.remove(documentIdFor(uri))

            viewModel.onPageChange(4)
            advanceTimeBy(ReadingHistory.SAVE_DELAY.inWholeMilliseconds + 1)
            viewModel.onPageChange(7)
            store.clear()
            advanceUntilIdle()

            assertThat(recents.savedPages).containsExactly(uri to 4, uri to 7).inOrder()
            assertThat(recents.recentDocuments.value).isEmpty()
        }

    @Test
    fun `a document received temporarily is copied once opened when the option is on`() = runTest(dispatcher) {
        localCopySettings.setEnabled(true)
        recents.temporaryUris += uri

        viewModel(FakePdfEngine())

        assertThat(recents.copyRequests).containsExactly(uri to null)
        assertThat(recents.findByUri(uri)?.hasLocalCopy).isTrue()
    }

    @Test
    fun `nothing is copied while the option is off`() = runTest(dispatcher) {
        recents.temporaryUris += uri

        viewModel(FakePdfEngine())

        assertThat(recents.copyRequests).isEmpty()
    }

    @Test
    fun `a document picked in the system picker is never copied`() = runTest(dispatcher) {
        localCopySettings.setEnabled(true)

        viewModel(FakePdfEngine())

        assertThat(recents.copyRequests).isEmpty()
    }

    @Test
    fun `a document with a local copy is read, printed and shared from the copy`() = runTest(dispatcher) {
        val copy = "content://io.github.myxomatom.lutrin.localcopies/local_copies/abc/contrat.pdf"
        recents.localCopies[uri] = copy
        val engine = FakePdfEngine()

        val viewModel = viewModel(engine)

        assertThat((engine.openedSources.single() as DocumentSource.FromUri).uri.toString()).isEqualTo(copy)
        assertThat(viewModel.shareRequest()?.uri.toString()).isEqualTo(copy)
        // The recent list keeps knowing the document by the URI it was received with.
        assertThat(recents.recentDocuments.value.single().uri).isEqualTo(uri)
    }
}
