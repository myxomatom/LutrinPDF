// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.recents

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.myxomatom.lutrin.core.domain.localcopy.MAX_LOCAL_COPY_BYTES
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.function.Supplier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * The copies of [ContentResolverLocalCopyStore] (ADR 0033): byte for byte with their digest, never
 * a partial file, never an overwrite, limits of size and free space. The documents are served by
 * Robolectric's content resolver; the folders of the user cannot be, except a folder that is not
 * granted.
 */
@RunWith(AndroidJUnit4::class)
class ContentResolverLocalCopyStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val contentResolver = RuntimeEnvironment.getApplication().contentResolver
    private val directories by lazy { LocalCopyDirectories(File(folder.root, "copies"), File(folder.root, "partial")) }

    /** Free bytes of the storage, as the store sees them. */
    private var free = Long.MAX_VALUE / 2

    private val uris =
        object : PrivateCopyUris {
            override fun uriFor(file: File): String =
                "content://$AUTHORITY/local_copies/" + file.relativeTo(directories.copies).invariantSeparatorsPath

            override fun fileFor(uri: String): File? = privateCopyFile(uri, AUTHORITY, directories.copies)
        }

    private fun TestScope.store() = ContentResolverLocalCopyStore(
        contentResolver = contentResolver,
        directories = directories,
        privateUris = uris,
        freeSpace = { free },
        ioDispatcher = StandardTestDispatcher(testScheduler),
    )

    private fun serve(name: String, supplier: () -> InputStream): String {
        val uri = Uri.parse("content://com.example.mail/attachment/$name")
        shadowOf(contentResolver).registerInputStreamSupplier(uri, Supplier(supplier))
        return uri.toString()
    }

    private fun serve(name: String, bytes: ByteArray) = serve(name) { ByteArrayInputStream(bytes) }

    private fun partialFiles(): List<File> = directories.partial.listFiles().orEmpty().toList()

    @Test
    fun `staging copies the bytes as they are, with their SHA-256`() = runTest {
        val uri = serve("facture", PDF)

        val staged = store().stage(uri, expectedSize = PDF.size.toLong())

        val copy = (staged as StageResult.Staged).copy
        assertThat(copy.file.readBytes()).isEqualTo(PDF)
        assertThat(copy.sha256).isEqualTo(FakeLocalCopyStore.sha256(PDF))
        assertThat(copy.size).isEqualTo(PDF.size.toLong())
        assertThat(copy.file.parentFile).isEqualTo(directories.partial)
    }

    @Test
    fun `an encrypted document is copied still encrypted`() = runTest {
        val encrypted = "%PDF-1.7\n/Encrypt 5 0 R\n\u0001ÿ\u0080".toByteArray(Charsets.ISO_8859_1)
        val uri = serve("chiffre", encrypted)

        val staged = store().stage(uri, expectedSize = null) as StageResult.Staged

        assertThat(staged.copy.file.readBytes()).isEqualTo(encrypted)
    }

    @Test
    fun `a document announced larger than the limit is not read`() = runTest {
        var opened = false
        val uri = serve("enorme") { ByteArrayInputStream(PDF).also { opened = true } }

        val staged = store().stage(uri, expectedSize = MAX_LOCAL_COPY_BYTES + 1)

        assertThat(staged).isEqualTo(StageResult.TooLarge)
        assertThat(opened).isFalse()
    }

    @Test
    fun `a storage without room for the announced size is refused at once`() = runTest {
        free = ContentResolverLocalCopyStore.SPACE_RESERVE_BYTES + 10
        val uri = serve("facture", PDF)

        assertThat(store().stage(uri, expectedSize = 11)).isEqualTo(StageResult.NotEnoughSpace)
        assertThat(partialFiles()).isEmpty()
    }

    @Test
    fun `a storage that fills up during the copy stops it without a partial file`() = runTest {
        free = ContentResolverLocalCopyStore.SPACE_RESERVE_BYTES - 1
        val uri = serve("facture", PDF)

        assertThat(store().stage(uri, expectedSize = null)).isEqualTo(StageResult.NotEnoughSpace)
        assertThat(partialFiles()).isEmpty()
    }

    @Test
    fun `a document whose access ended is not copied`() = runTest {
        val uri = serve("revoque") { throw SecurityException("Grant gone") }

        assertThat(store().stage(uri, expectedSize = null)).isEqualTo(StageResult.Failed)
        assertThat(partialFiles()).isEmpty()
    }

    @Test
    fun `a read that fails half-way leaves no partial file`() = runTest {
        val uri =
            serve("coupe") {
                object : InputStream() {
                    var served = false

                    override fun read(): Int = throw java.io.IOException("Provider died")

                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        if (served) throw java.io.IOException("Provider died")
                        served = true
                        return length.coerceAtMost(10)
                    }
                }
            }

        assertThat(store().stage(uri, expectedSize = null)).isEqualTo(StageResult.Failed)
        assertThat(partialFiles()).isEmpty()
    }

    @Test
    fun `a cancelled copy leaves no partial file`() = runTest {
        val job = Job()
        val uri =
            serve("annule") {
                object : InputStream() {
                    override fun read(): Int = 0

                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        job.cancel()
                        return length
                    }
                }
            }
        val store =
            ContentResolverLocalCopyStore(contentResolver, directories, uris, { free }, Dispatchers.Unconfined)

        assertThrows(CancellationException::class.java) {
            runBlocking { withContext(job) { store.stage(uri, expectedSize = null) } }
        }
        assertThat(partialFiles()).isEmpty()
    }

    @Test
    fun `a partial file left by a dead process is deleted by the next copy`() = runTest {
        directories.partial.mkdirs()
        val leftover = File(directories.partial, "old.partial").apply { writeBytes(PDF) }

        store().stage(serve("facture", PDF), expectedSize = null)

        assertThat(leftover.exists()).isFalse()
    }

    @Test
    fun `placing in the private storage moves the file under its digest, with the name of the document`() = runTest {
        val store = store()
        val staged = (store.stage(serve("facture", PDF), null) as StageResult.Staged).copy

        val placed = store.place(staged, "Facture: mars/avril", folder = null)

        val file = File(directories.copies, "${staged.sha256}/Facture_ mars_avril.pdf")
        assertThat(placed).isEqualTo(PlaceResult.Placed(uris.uriFor(file)))
        assertThat(file.readBytes()).isEqualTo(PDF)
        assertThat(staged.file.exists()).isFalse()
        assertThat(store.exists(uris.uriFor(file))).isTrue()
    }

    @Test
    fun `a copy of the same content already in place is reused, never overwritten`() = runTest {
        val store = store()
        val staged = (store.stage(serve("facture", PDF), null) as StageResult.Staged).copy
        val existing = File(directories.copies, "${staged.sha256}/Ancienne.pdf").apply {
            parentFile?.mkdirs()
            writeBytes(PDF)
            setLastModified(1_000)
        }

        val placed = store.place(staged, "Facture", folder = null)

        assertThat(placed).isEqualTo(PlaceResult.Placed(uris.uriFor(existing)))
        assertThat(existing.lastModified()).isEqualTo(1_000)
        assertThat(existing.parentFile?.list()?.toList()).containsExactly("Ancienne.pdf")
    }

    @Test
    fun `a folder that is not granted is unavailable and receives nothing`() = runTest {
        val store = store()
        val staged = (store.stage(serve("facture", PDF), null) as StageResult.Staged).copy

        val placed = store.place(staged, "Facture", folder = "content://com.example.docs/tree/primary%3ALutrin")

        assertThat(placed).isEqualTo(PlaceResult.FolderUnavailable)
    }

    @Test
    fun `deleting a private copy removes its file and its directory`() = runTest {
        val store = store()
        val staged = (store.stage(serve("facture", PDF), null) as StageResult.Staged).copy
        val uri = (store.place(staged, "Facture", folder = null) as PlaceResult.Placed).uri

        store.delete(uri)

        assertThat(store.exists(uri)).isFalse()
        assertThat(File(directories.copies, staged.sha256).exists()).isFalse()
        // Deleting it again is not an error.
        store.delete(uri)
    }

    @Test
    fun `discarding deletes the temporary file`() = runTest {
        val store = store()
        val staged = (store.stage(serve("facture", PDF), null) as StageResult.Staged).copy

        store.discard(staged)

        assertThat(staged.file.exists()).isFalse()
    }

    @Test
    fun `a copy in a folder that is gone does not exist`() = runTest {
        assertThat(store().exists("content://com.example.docs/tree/x/document/y")).isFalse()
    }

    @Test
    fun `a URI of the provider that leaves the directory of the copies designates nothing`() {
        assertThat(privateCopyFile("content://$AUTHORITY/local_copies/..%2F..%2Fsecret", AUTHORITY, directories.copies))
            .isNull()
        assertThat(privateCopyFile("content://other/local_copies/a/b.pdf", AUTHORITY, directories.copies)).isNull()
        assertThat(privateCopyFile("content://$AUTHORITY/thumbnails/a.png", AUTHORITY, directories.copies)).isNull()
        assertThat(privateCopyFile("content://$AUTHORITY/local_copies/a/b.pdf", AUTHORITY, directories.copies))
            .isEqualTo(File(directories.copies, "a/b.pdf"))
    }

    @Test
    fun `file names keep the name of the document without what file systems refuse`() {
        assertThat(safeFileName("Facture: mars/avril")).isEqualTo("Facture_ mars_avril")
        assertThat(safeFileName("..cache")).isEqualTo("cache")
        assertThat(safeFileName("   ")).isEqualTo("document")
        assertThat(safeFileName("a".repeat(200))).hasLength(80)
        assertThat(safeFileName("合同 2026")).isEqualTo("合同 2026")
    }

    private companion object {
        const val AUTHORITY = "test.localcopies"
        val PDF = "%PDF-1.7\nun document\n%%EOF".toByteArray()
    }
}
