// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.recents

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import io.github.myxomatom.lutrin.core.domain.dispatchers.IoDispatcher
import io.github.myxomatom.lutrin.core.domain.localcopy.MAX_LOCAL_COPY_BYTES
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * The directories of the local copies (ADR 0033).
 *
 * @property copies where the copies of the private storage are kept: under `filesDir`, because the
 *   user asked for them to last (unlike a temporary file), never backed up (ADR 0004). One
 *   sub-directory per digest, holding one file named after the document.
 * @property partial where a copy is written while it is being made: under `cacheDir`, like every
 *   temporary file of the app (`AGENTS.md` §9). Emptied before each copy, so that a copy cut short
 *   by the death of the process is not left there.
 */
internal data class LocalCopyDirectories(val copies: File, val partial: File)

/**
 * The URIs of the copies of the private storage: served by the app's own `FileProvider`, so that
 * the reader, the printing and the sharing read them like any other document (ADR 0033).
 */
internal interface PrivateCopyUris {
    /** The `content://` URI of [file], a file under [LocalCopyDirectories.copies]. */
    fun uriFor(file: File): String

    /** The file of a URI given by [uriFor], or `null` for any other URI. */
    fun fileFor(uri: String): File?
}

/**
 * What the storage can still take.
 *
 * @property freeBytes free bytes of the file system of a directory.
 */
internal fun interface FreeSpace {
    /** @return the bytes the app can still write next to [directory]. */
    fun freeBytes(directory: File): Long
}

/**
 * [LocalCopyStore] reading the documents through the [ContentResolver], writing the copies of the
 * private storage as files and those of a folder chosen by the user through the Storage Access
 * Framework.
 *
 * A copy keeps [SPACE_RESERVE_BYTES] free on the storage: the device must not be filled by a copy
 * that nobody needs at once. The SAF has no atomic move between a private file and a folder of the
 * user: the complete temporary file is copied into a new document of the folder, which is
 * deleted if that copy fails or is cancelled.
 *
 * @param contentResolver reads the documents and writes to the folders.
 * @param directories where the copies and the temporary files go.
 * @param privateUris the URIs of the copies of the private storage.
 * @param freeSpace what the storage can still take; injected for the tests.
 * @param ioDispatcher where every I/O runs.
 */
@Suppress("TooManyFunctions") // Two steps of a copy, two destinations, each in small functions.
internal class ContentResolverLocalCopyStore @Inject constructor(
    private val contentResolver: ContentResolver,
    private val directories: LocalCopyDirectories,
    private val privateUris: PrivateCopyUris,
    private val freeSpace: FreeSpace,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : LocalCopyStore {
    override suspend fun stage(sourceUri: String, expectedSize: Long?): StageResult = withContext(ioDispatcher) {
        when {
            expectedSize != null && expectedSize > MAX_LOCAL_COPY_BYTES -> StageResult.TooLarge
            expectedSize != null && !hasRoomFor(expectedSize) -> StageResult.NotEnoughSpace
            else -> stageNow(sourceUri)
        }
    }

    override suspend fun place(staged: StagedCopy, name: String, folder: String?): PlaceResult =
        withContext(ioDispatcher) {
            if (folder == null) placePrivately(staged, name) else placeInFolder(staged, name, folder.toUri())
        }

    override suspend fun discard(staged: StagedCopy) {
        withContext(NonCancellable + ioDispatcher) { staged.file.delete() }
    }

    override suspend fun exists(copyUri: String): Boolean = withContext(ioDispatcher) {
        privateUris.fileFor(copyUri)?.isFile ?: documentExists(copyUri.toUri())
    }

    override suspend fun delete(copyUri: String) {
        withContext(NonCancellable + ioDispatcher) {
            val file = privateUris.fileFor(copyUri)
            if (file != null) {
                file.delete()
                // The directory of the digest goes with its file.
                file.parentFile?.takeIf { it.parentFile == directories.copies }?.delete()
            } else {
                deleteDocument(copyUri.toUri())
            }
        }
    }

    private suspend fun stageNow(sourceUri: String): StageResult {
        val partial = newPartialFile() ?: return StageResult.Failed
        var result: StageResult = StageResult.Failed
        try {
            result = copyToPartial(sourceUri, partial)
        } finally {
            // A failure, or a cancellation, leaves nothing behind.
            if (result !is StageResult.Staged) partial.delete()
        }
        return result
    }

    private suspend fun copyToPartial(sourceUri: String, partial: File): StageResult = try {
        openSource(sourceUri)?.use { source ->
            val copy = partial.outputStream().use { copyHashing(source, it, MAX_LOCAL_COPY_BYTES, ::checkSpace) }
            StageResult.Staged(StagedCopy(partial, copy.sha256, copy.size))
        } ?: StageResult.Failed
    } catch (expected: CopyTooLargeException) {
        StageResult.TooLarge
    } catch (expected: CopyOutOfSpaceException) {
        StageResult.NotEnoughSpace
    } catch (expected: IOException) {
        // A write refused by a full storage says so; anything else is a failure of the source.
        if (hasRoomFor(0)) StageResult.Failed else StageResult.NotEnoughSpace
    }

    /**
     * A new temporary file, after the files left by a copy that the death of the process cut
     * short. The copies are made one at a time ([RoomRecentDocumentsRepository]), so none of the
     * files deleted here is being written.
     */
    private fun newPartialFile(): File? = try {
        Files.createDirectories(directories.partial.toPath())
        directories.partial.listFiles()?.forEach { it.delete() }
        File(directories.partial, UUID.randomUUID().toString() + PARTIAL_SUFFIX)
    } catch (expected: IOException) {
        null
    }

    private fun openSource(sourceUri: String): InputStream? = try {
        contentResolver.openInputStream(sourceUri.toUri())
    } catch (expected: FileNotFoundException) {
        null
    } catch (expected: SecurityException) {
        // The temporary access ended before the copy started.
        null
    }

    private fun checkSpace(written: Long) {
        if (written % SPACE_CHECK_BYTES < COPY_BLOCK_BYTES && !hasRoomFor(0)) throw CopyOutOfSpaceException()
    }

    private fun hasRoomFor(bytes: Long): Boolean =
        freeSpace.freeBytes(directories.partial.existingAncestor()) >= bytes + SPACE_RESERVE_BYTES

    private fun placePrivately(staged: StagedCopy, name: String): PlaceResult {
        val directory = File(directories.copies, staged.sha256)
        // Same content, same digest: a copy already there (from an entry removed meanwhile, say)
        // is the same document. It is used as it is, never overwritten.
        directory.listFiles()?.firstOrNull { it.isFile }?.let { return PlaceResult.Placed(privateUris.uriFor(it)) }
        val target = File(directory, safeFileName(name) + PDF_EXTENSION)
        return try {
            Files.createDirectories(directory.toPath())
            move(staged.file, target)
            PlaceResult.Placed(privateUris.uriFor(target))
        } catch (expected: IOException) {
            directory.delete()
            PlaceResult.Failed
        }
    }

    /**
     * Moves [source] to [target] in one step when the file system allows it. [target] does not
     * exist: its directory was empty, and the copies are made one at a time.
     */
    private fun move(source: File, target: File) {
        if (target.exists()) throw FileAlreadyExistsException(target.name)
        try {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (expected: AtomicMoveNotSupportedException) {
            // Another file system: a plain move, which refuses to replace an existing file.
            Files.move(source.toPath(), target.toPath())
        }
    }

    private suspend fun placeInFolder(staged: StagedCopy, name: String, folder: Uri): PlaceResult {
        val created = createDocument(folder, safeFileName(name)) ?: return PlaceResult.FolderUnavailable
        var result: PlaceResult = PlaceResult.Failed
        try {
            result = writeDocument(staged, created)
        } finally {
            // A failed or cancelled write leaves no partial document in the folder of the user.
            if (result !is PlaceResult.Placed) withContext(NonCancellable) { deleteDocument(created) }
        }
        return result
    }

    private suspend fun writeDocument(staged: StagedCopy, document: Uri): PlaceResult = try {
        contentResolver.openOutputStream(document, WRITE_MODE)?.use { output ->
            staged.file.inputStream().use { copyHashing(it, output, Long.MAX_VALUE) }
            PlaceResult.Placed(document.toString())
        } ?: PlaceResult.Failed
    } catch (expected: IOException) {
        PlaceResult.Failed
    } catch (expected: SecurityException) {
        PlaceResult.FolderUnavailable
    }

    /** A new document of [folder], or `null` when the folder is gone or no longer granted. */
    private fun createDocument(folder: Uri, name: String): Uri? {
        val writable = contentResolver.persistedUriPermissions.any { it.uri == folder && it.isWritePermission }
        if (!writable) return null
        return try {
            val root = DocumentsContract.getTreeDocumentId(folder)
            val parent = DocumentsContract.buildDocumentUriUsingTree(folder, root)
            // The provider makes the name unique: an existing document is never overwritten.
            DocumentsContract.createDocument(contentResolver, parent, PDF_MIME_TYPE, name)
        } catch (expected: FileNotFoundException) {
            null
        } catch (expected: SecurityException) {
            null
        } catch (expected: IllegalArgumentException) {
            // Not a tree URI, or one its provider does not know any more.
            null
        }
    }

    private fun documentExists(uri: Uri): Boolean = try {
        contentResolver.query(uri, EXISTS_COLUMNS, null, null, null)?.use { it.moveToFirst() } ?: false
    } catch (expected: SecurityException) {
        false
    } catch (expected: IllegalArgumentException) {
        false
    }

    private fun deleteDocument(uri: Uri) {
        try {
            DocumentsContract.deleteDocument(contentResolver, uri)
        } catch (expected: FileNotFoundException) {
            // Already gone.
        } catch (expected: SecurityException) {
            // The folder is no longer granted: the file stays, the app cannot reach it any more.
        } catch (expected: IllegalArgumentException) {
            // Not a document of a provider: nothing the app can delete.
        }
    }

    /** Limits of a copy. */
    companion object {
        /** Free space a copy always leaves on the storage: 64 MiB. */
        const val SPACE_RESERVE_BYTES: Long = 64L * 1024 * 1024

        /** How often the free space is checked during a copy: every MiB. */
        private const val SPACE_CHECK_BYTES: Long = 1024L * 1024

        /** Size of the blocks of [copyHashing]. */
        private const val COPY_BLOCK_BYTES: Long = 64L * 1024

        private const val PARTIAL_SUFFIX = ".partial"
        private const val PDF_EXTENSION = ".pdf"
        private const val PDF_MIME_TYPE = "application/pdf"
        private const val WRITE_MODE = "w"
        private val EXISTS_COLUMNS = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
    }
}

/** Longest name given to the file of a copy, in characters, without the extension. */
private const val MAX_FILE_NAME_LENGTH = 80

/** Name given to the file of a copy when the document has no usable name. */
private const val FALLBACK_FILE_NAME = "document"

/** Characters no file system or provider accepts in a name. */
private val FORBIDDEN_NAME_CHARACTERS = Regex("[\\u0000-\\u001f/\\\\:*?\"<>|]")

/**
 * A file name made from the name of a document: without the characters file systems refuse,
 * without leading dots (no hidden file), at most [MAX_FILE_NAME_LENGTH] characters.
 */
internal fun safeFileName(name: String): String =
    name.replace(FORBIDDEN_NAME_CHARACTERS, "_").trim().trimStart('.').take(MAX_FILE_NAME_LENGTH).trim()
        .ifEmpty { FALLBACK_FILE_NAME }

/** This directory if it exists, otherwise its closest existing parent: the free space is asked there. */
private fun File.existingAncestor(): File = generateSequence(this) { it.parentFile }.firstOrNull { it.exists() } ?: this
