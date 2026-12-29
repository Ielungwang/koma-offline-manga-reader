package com.koma.reader.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache

/**
 * Bounded LRU cache for reader page bitmaps.
 * Holds at most [maxPages] decoded bitmaps (default 5: current + prev/next 2)
 * and downscales only when dimensions exceed Android's safe 4096px GL texture limit.
 */
class PageBitmapCache(maxPages: Int = 5) {

    private val cache = object : LruCache<Int, Bitmap>(maxPages) {}

    fun get(pageIndex: Int): Bitmap? = cache.get(pageIndex)

    fun decodeAndPut(pageIndex: Int, bytes: ByteArray): Bitmap? {
        cache.get(pageIndex)?.let { existing ->
            if (!existing.isRecycled) return existing
        }
        val bitmap = decodeSafeBitmap(bytes) ?: return null
        cache.put(pageIndex, bitmap)
        return bitmap
    }

    fun clear() {
        cache.evictAll()
    }

    companion object {
        private const val MAX_TEXTURE_DIM = 4096

        fun decodeSafeBitmap(bytes: ByteArray): Bitmap? {
            if (bytes.isEmpty()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val width = bounds.outWidth
            val height = bounds.outHeight
            if (width <= 0 || height <= 0) return null

            var sampleSize = 1
            while (width / sampleSize > MAX_TEXTURE_DIM || height / sampleSize > MAX_TEXTURE_DIM) {
                sampleSize *= 2
            }

            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }
    }
}
