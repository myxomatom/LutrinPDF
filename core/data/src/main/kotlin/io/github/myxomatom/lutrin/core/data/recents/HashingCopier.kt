// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.recents

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Bytes read and written at once: large enough for throughput, small enough for the heap. */
private const val BUFFER_BYTES = 64 * 1024

/** Mask selecting the low byte of an `Int`, for the hexadecimal encoding. */
private const val BYTE_MASK = 0xFF

/** Radix of the encoding. */
private const val HEX_RADIX = 16

/** Hexadecimal digits of one byte. */
private const val HEX_WIDTH = 2

/** The bytes copied, and their digest. */
internal data class HashedCopy(val sha256: String, val size: Long)

/** The source holds more bytes than allowed: the copy stopped there. */
internal class CopyTooLargeException : IOException("Document larger than the copy limit")

/** The storage has not enough free space left: the copy stopped there. */
internal class CopyOutOfSpaceException : IOException("Not enough free space for the copy")

/**
 * Copies [input] to [output] byte for byte, computing their SHA-256 in the same pass (ADR 0033):
 * the source is read once. Checks for cancellation between two blocks, and lets [checkSpace] stop
 * the copy before the storage is full. Neither stream is closed.
 *
 * @param maxBytes most bytes allowed: one more stops the copy.
 * @param checkSpace called after each block with the number of bytes written so far; it throws
 *   [CopyOutOfSpaceException] to stop the copy.
 * @return the digest, in lowercase hexadecimal, and the number of bytes.
 * @throws CopyTooLargeException when [input] holds more than [maxBytes] bytes.
 * @throws IOException when reading or writing fails.
 * @throws kotlinx.coroutines.CancellationException when the calling coroutine is cancelled.
 */
internal suspend fun copyHashing(
    input: InputStream,
    output: OutputStream,
    maxBytes: Long,
    checkSpace: (written: Long) -> Unit = {},
): HashedCopy {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(BUFFER_BYTES)
    var size = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val read = input.read(buffer)
        if (read < 0) break
        size += read
        if (size > maxBytes) throw CopyTooLargeException()
        digest.update(buffer, 0, read)
        output.write(buffer, 0, read)
        checkSpace(size)
    }
    return HashedCopy(digest.digest().toHex(), size)
}

/** Lowercase hexadecimal encoding of these bytes. */
internal fun ByteArray.toHex(): String =
    joinToString("") { (it.toInt() and BYTE_MASK).toString(HEX_RADIX).padStart(HEX_WIDTH, '0') }
