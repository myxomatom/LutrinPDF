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

/** The reader with the local copy of received documents (ADR 0033). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class ReaderViewModelLocalCopyTest {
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
