// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.recents

import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertThrows
import org.junit.Test

class HashingCopierTest {
    @Test
    fun `copies every byte and computes their SHA-256 in the same pass`() = runTest {
        val output = ByteArrayOutputStream()

        val copy = copyHashing(ByteArrayInputStream("abc".toByteArray()), output, maxBytes = 10)

        assertThat(output.toString(Charsets.US_ASCII.name())).isEqualTo("abc")
        assertThat(copy).isEqualTo(HashedCopy(ABC_SHA256, size = 3))
    }

    @Test
    fun `copies a document larger than one block unchanged`() = runTest {
        val bytes = ByteArray(200_000) { (it % 251).toByte() }
        val output = ByteArrayOutputStream()

        val copy = copyHashing(ByteArrayInputStream(bytes), output, maxBytes = bytes.size.toLong())

        assertThat(output.toByteArray()).isEqualTo(bytes)
        assertThat(copy.sha256).isEqualTo(FakeLocalCopyStore.sha256(bytes))
        assertThat(copy.size).isEqualTo(200_000)
    }

    @Test
    fun `an empty source gives the digest of nothing`() = runTest {
        val copy = copyHashing(ByteArrayInputStream(ByteArray(0)), ByteArrayOutputStream(), maxBytes = 0)

        assertThat(copy).isEqualTo(HashedCopy(EMPTY_SHA256, size = 0))
    }

    @Test
    fun `a source larger than the limit stops the copy`() = runTest {
        val error = runCatching {
            copyHashing(ByteArrayInputStream(ByteArray(11)), ByteArrayOutputStream(), maxBytes = 10)
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(CopyTooLargeException::class.java)
    }

    @Test
    fun `the space check can stop the copy`() = runTest {
        val error = runCatching {
            copyHashing(ByteArrayInputStream(ByteArray(10)), ByteArrayOutputStream(), maxBytes = 10) {
                throw CopyOutOfSpaceException()
            }
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(CopyOutOfSpaceException::class.java)
    }

    @Test
    fun `a cancelled copy stops between two blocks`() = runTest {
        val job = Job()
        var reads = 0
        val endless =
            object : InputStream() {
                override fun read(): Int = 0

                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    // Cancelled while the first block is read: the second one never is.
                    if (++reads == 1) job.cancel()
                    return length
                }
            }

        assertThrows(CancellationException::class.java) {
            kotlinx.coroutines.runBlocking {
                withContext(job) { copyHashing(endless, ByteArrayOutputStream(), maxBytes = Long.MAX_VALUE) }
            }
        }
        assertThat(reads).isEqualTo(1)
    }

    @Test
    fun `bytes are written in lowercase hexadecimal`() {
        assertThat(byteArrayOf(0, 15, -1).toHex()).isEqualTo("000fff")
    }

    private companion object {
        const val ABC_SHA256 = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        const val EMPTY_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
    }
}
