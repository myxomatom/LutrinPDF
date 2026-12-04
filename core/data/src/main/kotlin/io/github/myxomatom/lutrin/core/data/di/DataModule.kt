// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.di

import android.content.ContentResolver
import android.content.Context
import android.os.storage.StorageManager
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.myxomatom.lutrin.core.data.db.LutrinDatabase
import io.github.myxomatom.lutrin.core.data.document.ContentResolverDocumentInfoResolver
import io.github.myxomatom.lutrin.core.data.document.ContentResolverDocumentNameResolver
import io.github.myxomatom.lutrin.core.data.document.ContentResolverDocumentTypeResolver
import io.github.myxomatom.lutrin.core.data.memory.MemoryPressureRelay
import io.github.myxomatom.lutrin.core.data.recents.ContentResolverDocumentAccess
import io.github.myxomatom.lutrin.core.data.recents.ContentResolverLocalCopyFolders
import io.github.myxomatom.lutrin.core.data.recents.ContentResolverLocalCopyStore
import io.github.myxomatom.lutrin.core.data.recents.DocumentAccess
import io.github.myxomatom.lutrin.core.data.recents.FileProviderCopyUris
import io.github.myxomatom.lutrin.core.data.recents.FreeSpace
import io.github.myxomatom.lutrin.core.data.recents.LocalCopyDirectories
import io.github.myxomatom.lutrin.core.data.recents.LocalCopyStore
import io.github.myxomatom.lutrin.core.data.recents.PdfThumbnailRenderer
import io.github.myxomatom.lutrin.core.data.recents.PrivateCopyUris
import io.github.myxomatom.lutrin.core.data.recents.RecentDocumentDao
import io.github.myxomatom.lutrin.core.data.recents.RoomRecentDocumentsRepository
import io.github.myxomatom.lutrin.core.data.recents.ThumbnailRenderer
import io.github.myxomatom.lutrin.core.data.recents.ThumbnailStore
import io.github.myxomatom.lutrin.core.data.settings.DataStoreLocalCopySettingsRepository
import io.github.myxomatom.lutrin.core.data.settings.DataStoreSettingsRepository
import io.github.myxomatom.lutrin.core.data.settings.LocaleManagerAppLanguageController
import io.github.myxomatom.lutrin.core.domain.dispatchers.IoDispatcher
import io.github.myxomatom.lutrin.core.domain.document.DocumentInfoResolver
import io.github.myxomatom.lutrin.core.domain.document.DocumentNameResolver
import io.github.myxomatom.lutrin.core.domain.document.DocumentTypeResolver
import io.github.myxomatom.lutrin.core.domain.localcopy.LocalCopyFolders
import io.github.myxomatom.lutrin.core.domain.localcopy.LocalCopySettingsRepository
import io.github.myxomatom.lutrin.core.domain.memory.MemoryPressurePublisher
import io.github.myxomatom.lutrin.core.domain.memory.MemoryPressureSignal
import io.github.myxomatom.lutrin.core.domain.recents.RecentDocumentsRepository
import io.github.myxomatom.lutrin.core.domain.settings.AppLanguageController
import io.github.myxomatom.lutrin.core.domain.settings.SettingsRepository
import java.io.File
import java.time.Clock
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

/** Provides the repositories of `core:data` to the rest of the app. */
@Module
@InstallIn(SingletonComponent::class)
@Suppress("TooManyFunctions") // One binding per repository or platform service of core:data.
internal abstract class DataModule {
    /** Settings stored with DataStore. */
    @Binds
    abstract fun bindSettingsRepository(repository: DataStoreSettingsRepository): SettingsRepository

    /** The language of the app, kept by the system (F19, ADR 0029). */
    @Binds
    abstract fun bindAppLanguageController(controller: LocaleManagerAppLanguageController): AppLanguageController

    /** MIME types of incoming documents, asked to their providers (ADR 0014). */
    @Binds
    abstract fun bindDocumentTypeResolver(resolver: ContentResolverDocumentTypeResolver): DocumentTypeResolver

    /** Names of documents, asked to their providers (password dialog, ADR 0017). */
    @Binds
    abstract fun bindDocumentNameResolver(resolver: ContentResolverDocumentNameResolver): DocumentNameResolver

    /** Names and sizes of the files of documents, asked to their providers (properties, ADR 0027). */
    @Binds
    abstract fun bindDocumentInfoResolver(resolver: ContentResolverDocumentInfoResolver): DocumentInfoResolver

    /** Recent documents and reading positions, stored with Room (ADR 0015). */
    @Binds
    abstract fun bindRecentDocumentsRepository(repository: RoomRecentDocumentsRepository): RecentDocumentsRepository

    /** Names, sizes and persisted permissions of documents, asked to their providers. */
    @Binds
    abstract fun bindDocumentAccess(access: ContentResolverDocumentAccess): DocumentAccess

    /** Thumbnails drawn through the PDF engine. */
    @Binds
    abstract fun bindThumbnailRenderer(renderer: PdfThumbnailRenderer): ThumbnailRenderer

    /** Settings of the local copy, in the same preferences file (ADR 0033). */
    @Binds
    abstract fun bindLocalCopySettingsRepository(
        repository: DataStoreLocalCopySettingsRepository,
    ): LocalCopySettingsRepository

    /** Local copies of documents received with a temporary access (ADR 0033). */
    @Binds
    abstract fun bindLocalCopyStore(store: ContentResolverLocalCopyStore): LocalCopyStore

    /** URIs of the copies of the private storage, served by the app's FileProvider (ADR 0033). */
    @Binds
    abstract fun bindPrivateCopyUris(uris: FileProviderCopyUris): PrivateCopyUris

    /** Folders chosen by the user for the copies (ADR 0033). */
    @Binds
    abstract fun bindLocalCopyFolders(folders: ContentResolverLocalCopyFolders): LocalCopyFolders

    /** The memory pressure reported by the system, followed by the reader (ADR 0034). */
    @Binds
    abstract fun bindMemoryPressureSignal(relay: MemoryPressureRelay): MemoryPressureSignal

    /** The same relay, seen by the component that listens to the system. */
    @Binds
    abstract fun bindMemoryPressurePublisher(relay: MemoryPressureRelay): MemoryPressurePublisher

    companion object {
        /** File name of the preferences, in the app's private files. */
        private const val SETTINGS_FILE = "settings"

        /** Directory of the thumbnails, in the app's files that are never backed up. */
        private const val THUMBNAILS_DIRECTORY = "thumbnails"

        /** Directory of the temporary files of a copy being made, in the cache (ADR 0033). */
        private const val PARTIAL_COPIES_DIRECTORY = "local_copy_partial"

        /** The time of the device, in its time zone. */
        @Provides
        fun provideClock(): Clock = Clock.systemDefaultZone()

        /**
         * The app's database. Room requires a single instance per file in the process, hence the
         * singleton; its queries run on the injected I/O dispatcher.
         */
        @Provides
        @Singleton
        fun provideDatabase(
            @ApplicationContext context: Context,
            @IoDispatcher ioDispatcher: CoroutineDispatcher,
        ): LutrinDatabase = Room
            .databaseBuilder(context, LutrinDatabase::class.java, LutrinDatabase.NAME)
            .setQueryCoroutineContext(ioDispatcher)
            .build()

        /** The table of recent documents. */
        @Provides
        fun provideRecentDocumentDao(database: LutrinDatabase): RecentDocumentDao = database.recentDocumentDao()

        /** Thumbnails under `noBackupFilesDir`: private, kept, never backed up (ADR 0015). */
        @Provides
        fun provideThumbnailStore(@ApplicationContext context: Context): ThumbnailStore =
            ThumbnailStore(File(context.noBackupFilesDir, THUMBNAILS_DIRECTORY))

        /**
         * Where the local copies go (ADR 0033): `filesDir/local_copies`, kept because the user asked
         * for them, excluded from every backup (ADR 0004), served by the app's FileProvider; and
         * the temporary files of a copy being made, in `cacheDir`.
         */
        @Provides
        fun provideLocalCopyDirectories(@ApplicationContext context: Context): LocalCopyDirectories =
            LocalCopyDirectories(
                copies = File(context.filesDir, FileProviderCopyUris.ROOT_NAME),
                partial = File(context.cacheDir, PARTIAL_COPIES_DIRECTORY),
            )

        /**
         * The space the app may still write next to a directory, as `StorageManager` reports it:
         * unlike `File.usableSpace`, it counts the cached data the system would clear for the app.
         */
        @Provides
        fun provideFreeSpace(@ApplicationContext context: Context): FreeSpace {
            val storage = context.getSystemService(StorageManager::class.java)
            // The store passes an existing directory, as getUuidForPath requires.
            return FreeSpace { directory -> storage.getAllocatableBytes(storage.getUuidForPath(directory)) }
        }

        /** The app's content resolver, to query the providers of documents sent by other apps. */
        @Provides
        fun provideContentResolver(@ApplicationContext context: Context): ContentResolver = context.contentResolver

        /**
         * The preferences file. DataStore requires a single instance per file in the process,
         * hence the singleton; its reads and writes run on the injected I/O dispatcher.
         */
        @Provides
        @Singleton
        fun provideSettingsDataStore(
            @ApplicationContext context: Context,
            @IoDispatcher ioDispatcher: CoroutineDispatcher,
        ): DataStore<Preferences> = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(ioDispatcher + SupervisorJob()),
            produceFile = { context.preferencesDataStoreFile(SETTINGS_FILE) },
        )
    }
}
