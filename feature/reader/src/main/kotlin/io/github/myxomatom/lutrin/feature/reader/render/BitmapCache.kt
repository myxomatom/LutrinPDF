// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.feature.reader.render

import android.graphics.Bitmap
import android.util.LruCache
import io.github.myxomatom.lutrin.core.domain.memory.MemoryPressure
import io.github.myxomatom.lutrin.core.domain.pdf.RenderOptions
import java.util.IdentityHashMap

/** Share of the app heap given to rendered pages (`SPEC.md` §3, Mémoire). */
private const val HEAP_SHARE = 4

/** Upper bound of the cache, whatever the heap: a few screens of pages are enough. */
private const val MAX_CACHE_BYTES = 128L * 1024 * 1024

/**
 * Identifies a base rendering.
 *
 * @property pageIndex zero-based page.
 * @property widthPx rendering width in pixels.
 * @property options how it was drawn (colours, ADR 0028): a rendering is never served for others.
 */
data class RenderKey(val pageIndex: Int, val widthPx: Int, val options: RenderOptions)

/**
 * Least-recently-used cache of rendered pages, bounded in bytes, that gives memory back under
 * pressure ([trim], ADR 0034).
 *
 * An eviction by [trim] recycles the bitmap at once, to free its pixels before the garbage
 * collector would: a short-lived screen full of pages is what the system is asking to release.
 * A bitmap the screen still draws must never be recycled (drawing a recycled bitmap throws), so
 * the screen declares what it shows: [retain] when it takes a bitmap, [release] when it lets it
 * go. A retained bitmap evicted meanwhile leaves the cache but stays intact until its last
 * [release]; the page stays on screen, only its next display renders it again. Other evictions
 * (capacity, [clear]) leave the bitmaps to the garbage collector, as before.
 *
 * Retaining and releasing are safe from any thread.
 *
 * @param maxBytes capacity, in bytes of pixel data.
 * @param recycleOnTrim whether [trim] recycles what it evicts; `false` for a cache whose bitmaps
 *   are shown without [retain], such as previews.
 */
class BitmapCache(
    maxBytes: Long = defaultMaxBytes(Runtime.getRuntime().maxMemory()),
    private val recycleOnTrim: Boolean = true,
) {
    /** Bitmaps removed by the trim under way, to recycle; `null` outside a trim. */
    @Volatile private var trimmed: MutableList<Bitmap>? = null
    private val holds = IdentityHashMap<Bitmap, Int>()
    private val orphans = IdentityHashMap<Bitmap, Unit>()

    private val cache =
        object : LruCache<RenderKey, Bitmap>(maxBytes.coerceIn(1, Int.MAX_VALUE.toLong()).toInt()) {
            override fun sizeOf(key: RenderKey, value: Bitmap): Int = value.allocationByteCount

            override fun entryRemoved(evicted: Boolean, key: RenderKey, oldValue: Bitmap, newValue: Bitmap?) {
                if (newValue !== oldValue) trimmed?.add(oldValue)
            }
        }

    /** Returns the cached rendering for [key], if any. */
    operator fun get(key: RenderKey): Bitmap? = cache.get(key)

    /** Stores a rendering. */
    operator fun set(key: RenderKey, bitmap: Bitmap) {
        cache.put(key, bitmap)
    }

    /** Bytes currently held. */
    val sizeBytes: Int get() = cache.size()

    /** Empties the cache, for example when memory runs low (`SPEC.md` §6). */
    fun clear() = cache.evictAll()

    /**
     * Declares that the screen shows [bitmap]: it is not recycled before the matching [release].
     * Every call needs its own [release].
     */
    fun retain(bitmap: Bitmap) {
        synchronized(holds) { holds[bitmap] = (holds[bitmap] ?: 0) + 1 }
    }

    /**
     * Ends one [retain] of [bitmap]. The last one recycles a bitmap that a trim evicted meanwhile.
     * Releasing a bitmap that is not retained does nothing.
     */
    fun release(bitmap: Bitmap) {
        val recycle =
            synchronized(holds) {
                val count = holds[bitmap] ?: return
                if (count > 1) {
                    holds[bitmap] = count - 1
                    false
                } else {
                    holds.remove(bitmap)
                    orphans.remove(bitmap) != null
                }
            }
        if (recycle) bitmap.recycle()
    }

    /**
     * Gives memory back: [MemoryPressure.MODERATE] evicts the least recently used renderings until
     * half of the bytes remain, [MemoryPressure.CRITICAL] evicts all. The renderings the screen
     * shows ([retain]) are not recycled, so nothing visible goes blank.
     */
    fun trim(pressure: MemoryPressure) {
        val evicted = mutableListOf<Bitmap>()
        trimmed = evicted
        try {
            when (pressure) {
                MemoryPressure.MODERATE -> cache.trimToSize(cache.size() / 2)
                MemoryPressure.CRITICAL -> cache.evictAll()
            }
        } finally {
            trimmed = null
        }
        if (recycleOnTrim) evicted.forEach(::recycleUnlessHeld)
    }

    private fun recycleUnlessHeld(bitmap: Bitmap) {
        val held =
            synchronized(holds) {
                (bitmap in holds).also { if (it) orphans[bitmap] = Unit }
            }
        if (!held) bitmap.recycle()
    }

    /** Default capacity of the cache, from the size of the heap. */
    companion object {
        /** A quarter of the heap, at most [MAX_CACHE_BYTES]. */
        fun defaultMaxBytes(maxMemory: Long): Long = (maxMemory / HEAP_SHARE).coerceAtMost(MAX_CACHE_BYTES)
    }
}
