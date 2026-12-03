// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.recents

import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList

/**
 * In-memory [LocalCopyStore] for the tests of the repository: [sources] are the documents that can
 * be read, [files] the copies in place, keyed by their URI.
 *
 * @param directory where the temporary files of [stage] are written, so that [discard] is seen.
 */
internal class FakeLocalCopyStore(private val directory: File) : LocalCopyStore {
    /** Content of the documents that can be read, by URI. */
    val sources = mutableMapOf<String, ByteArray>()

    /** The copies in place, by URI. */
    val files = mutableMapOf<String, ByteArray>()

    /** Every URI given to [delete], in order. */
    val deleted: MutableList<String> = CopyOnWriteArrayList()

    /** Names and folders given to [place], in order. */
    val placements: MutableList<Pair<String, String?>> = CopyOnWriteArrayList()

    /** Folders that are gone: [place] answers [PlaceResult.FolderUnavailable] for them. */
    val lostFolders = mutableSetOf<String>()

    /** Run by [place] before it writes, to change the list while a copy is made. */
    var onPlace: suspend () -> Unit = {}

    /** What [stage] answers instead of reading, when set. */
    var stageFailure: StageResult? = null

    override suspend fun stage(sourceUri: String, expectedSize: Long?): StageResult {
        val bytes = sources[sourceUri]
        return stageFailure ?: bytes?.let {
            val file = File(directory, "staged-${files.size}-${placements.size}.partial").apply { writeBytes(it) }
            StageResult.Staged(StagedCopy(file, sha256(it), it.size.toLong()))
        } ?: StageResult.Failed
    }

    override suspend fun place(staged: StagedCopy, name: String, folder: String?): PlaceResult {
        placements += name to folder
        onPlace()
        if (folder != null && folder in lostFolders) return PlaceResult.FolderUnavailable
        val uri = (folder ?: PRIVATE) + "/${staged.sha256}/$name.pdf"
        files[uri] = staged.file.readBytes()
        return PlaceResult.Placed(uri)
    }

    override suspend fun discard(staged: StagedCopy) {
        staged.file.delete()
    }

    override suspend fun exists(copyUri: String): Boolean = copyUri in files

    override suspend fun delete(copyUri: String) {
        deleted += copyUri
        files.remove(copyUri)
    }

    /** Values shared with the tests. */
    companion object {
        /** Prefix of the URIs of the copies of the private storage. */
        const val PRIVATE = "content://test.localcopies/local_copies"

        /** SHA-256 of [bytes], in lowercase hexadecimal. */
        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()
    }
}
