// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.feature.reader.render

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.myxomatom.lutrin.core.domain.memory.MemoryPressure
import io.github.myxomatom.lutrin.core.domain.pdf.RenderOptions
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BitmapCacheTrimTest {
    private val bytesPerBitmap = SIDE * SIDE * 4L
    private val cache = BitmapCache(maxBytes = 16 * bytesPerBitmap)

    private fun key(page: Int) = RenderKey(page, SIDE, RenderOptions.ORIGINAL)

    private fun bitmap(): Bitmap = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)

    /** Fills the cache with [count] bitmaps, page 0 the least recently used. */
    private fun fill(count: Int): List<Bitmap> = (0 until count).map { page ->
        bitmap().also { cache[key(page)] = it }
    }

    @Test
    fun `moderate pressure halves the cache and keeps the most recent renderings`() {
        val bitmaps = fill(8)

        cache.trim(MemoryPressure.MODERATE)

        assertThat(cache.sizeBytes).isEqualTo((4 * bytesPerBitmap).toInt())
        assertThat((0..3).map { cache[key(it)] }).containsExactly(null, null, null, null)
        assertThat((4..7).map { cache[key(it)] }).containsExactlyElementsIn(bitmaps.drop(4)).inOrder()
    }

    @Test
    fun `a rendering read recently survives a moderate trim over older ones`() {
        val bitmaps = fill(4)
        cache[key(0)] // page 0 becomes the most recent

        cache.trim(MemoryPressure.MODERATE)

        assertThat(cache[key(0)]).isSameInstanceAs(bitmaps[0])
        assertThat(cache[key(1)]).isNull()
    }

    @Test
    fun `critical pressure empties the cache`() {
        fill(6)

        cache.trim(MemoryPressure.CRITICAL)

        assertThat(cache.sizeBytes).isEqualTo(0)
        assertThat(cache[key(5)]).isNull()
    }

    @Test
    fun `trimming an empty cache does nothing`() {
        cache.trim(MemoryPressure.MODERATE)
        cache.trim(MemoryPressure.CRITICAL)

        assertThat(cache.sizeBytes).isEqualTo(0)
    }

    @Test
    fun `evicted bitmaps are recycled`() {
        val bitmaps = fill(4)

        cache.trim(MemoryPressure.MODERATE)

        assertThat(bitmaps.map { it.isRecycled }).containsExactly(true, true, false, false).inOrder()
        cache.trim(MemoryPressure.CRITICAL)
        assertThat(bitmaps.all { it.isRecycled }).isTrue()
    }

    @Test
    fun `a bitmap being displayed is never recycled, even when evicted`() {
        val bitmaps = fill(4)
        cache.retain(bitmaps[0])
        cache.retain(bitmaps[3])

        cache.trim(MemoryPressure.CRITICAL)

        assertThat(bitmaps.map { it.isRecycled }).containsExactly(false, true, true, false).inOrder()
        assertThat(cache.sizeBytes).isEqualTo(0)
    }

    @Test
    fun `a bitmap evicted while displayed is recycled once it is released`() {
        val bitmap = fill(1).single()
        cache.retain(bitmap)
        cache.trim(MemoryPressure.CRITICAL)

        cache.release(bitmap)

        assertThat(bitmap.isRecycled).isTrue()
    }

    @Test
    fun `a bitmap shown twice is recycled only after both releases`() {
        val bitmap = fill(1).single()
        cache.retain(bitmap)
        cache.retain(bitmap)
        cache.trim(MemoryPressure.CRITICAL)

        cache.release(bitmap)
        assertThat(bitmap.isRecycled).isFalse()
        cache.release(bitmap)
        assertThat(bitmap.isRecycled).isTrue()
    }

    @Test
    fun `releasing a bitmap still in the cache does not recycle it`() {
        val bitmap = fill(1).single()
        cache.retain(bitmap)

        cache.release(bitmap)

        assertThat(bitmap.isRecycled).isFalse()
        assertThat(cache[key(0)]).isSameInstanceAs(bitmap)
    }

    @Test
    fun `a cache that does not recycle leaves evicted bitmaps to the garbage collector`() {
        val previews = BitmapCache(maxBytes = 4 * bytesPerBitmap, recycleOnTrim = false)
        val bitmap = bitmap().also { previews[key(0)] = it }

        previews.trim(MemoryPressure.CRITICAL)

        assertThat(previews.sizeBytes).isEqualTo(0)
        assertThat(bitmap.isRecycled).isFalse()
    }

    private companion object {
        const val SIDE = 100
    }
}
