package com.koma.reader.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.os.Build
import android.util.LruCache
import java.io.ByteArrayInputStream

/**
 * Bounded LRU cache for reader pages supporting native-resolution vertical tiling
 * for tall webtoon/manhwa strips (e.g., 800x10000+ px) via [BitmapRegionDecoder].
 *
 * Holds at most [maxPages] decoded pages (default 4) so RAM stays flat.
 */
class PageBitmapCache(maxPages: Int = 4) {

    data class DecodedPage(
        val tiles: List<Bitmap>,
        val originalWidth: Int,
        val originalHeight: Int
    ) {
        val isRecycled: Boolean
            get() = tiles.isEmpty() || tiles.any { it.isRecycled }
    }

    data class TilePlan(
        val widthSampleSize: Int,
        val slices: List<IntRange>
    )

    private val cache = object : LruCache<Int, DecodedPage>(maxPages) {}

    fun get(pageIndex: Int): DecodedPage? {
        val existing = cache.get(pageIndex) ?: return null
        return if (existing.isRecycled) null else existing
    }

    fun decodeAndPut(pageIndex: Int, bytes: ByteArray): DecodedPage? {
        get(pageIndex)?.let { return it }
        val page = decodeTiledPage(bytes) ?: return null
        cache.put(pageIndex, page)
        return page
    }

    fun clear() {
        cache.evictAll()
    }

    companion object {
        const val DEFAULT_TILE_HEIGHT = 2048
        const val MAX_TEXTURE_DIM = 4096

        /**
         * Pure, JVM-testable tiling plan:
         * - Downsamples width ONLY if [width] > [maxTextureDim] (never because of tall [height]).
         * - Splits [height] into contiguous vertical strips of at most [tileHeight] pixels.
         */
        fun computeTilePlan(
            width: Int,
            height: Int,
            tileHeight: Int = DEFAULT_TILE_HEIGHT,
            maxTextureDim: Int = MAX_TEXTURE_DIM
        ): TilePlan {
            require(width > 0 && height > 0) { "Image dimensions must be positive ($width x $height)" }
            require(tileHeight > 0 && maxTextureDim > 0) { "Tile height and maxTextureDim must be positive" }

            var widthSampleSize = 1
            while (width / widthSampleSize > maxTextureDim) {
                widthSampleSize *= 2
            }

            if (height <= tileHeight) {
                return TilePlan(
                    widthSampleSize = widthSampleSize,
                    slices = listOf(0..height)
                )
            }

            val slices = mutableListOf<IntRange>()
            var top = 0
            while (top < height) {
                val bottom = (top + tileHeight).coerceAtMost(height)
                slices.add(top..bottom)
                top = bottom
            }
            return TilePlan(widthSampleSize = widthSampleSize, slices = slices)
        }

        fun decodeTiledPage(bytes: ByteArray): DecodedPage? {
            if (bytes.isEmpty()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val width = bounds.outWidth
            val height = bounds.outHeight
            if (width <= 0 || height <= 0) return null

            val plan = computeTilePlan(width, height)

            // Tall webtoon/manhwa strip: decode in native-resolution vertical tiles
            if (plan.slices.size > 1) {
                val tiled = decodeWithRegionDecoder(bytes, width, height, plan)
                if (tiled != null) return tiled
            }

            // Single-tile page or format unsupported by BitmapRegionDecoder (e.g., GIF/AVIF)
            val fallback = decodeSafeFallback(bytes, width, height) ?: return null
            return DecodedPage(
                tiles = listOf(fallback),
                originalWidth = width,
                originalHeight = height
            )
        }

        private fun decodeWithRegionDecoder(
            bytes: ByteArray,
            width: Int,
            height: Int,
            plan: TilePlan
        ): DecodedPage? {
            var decoder: BitmapRegionDecoder? = null
            val tiles = ArrayList<Bitmap>(plan.slices.size)
            try {
                decoder = createRegionDecoder(bytes) ?: return null
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = plan.widthSampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                for (slice in plan.slices) {
                    val rect = Rect(0, slice.first, width, slice.last)
                    val tile = decoder.decodeRegion(rect, opts)
                    if (tile == null) {
                        tiles.forEach { it.recycle() }
                        return null
                    }
                    tiles.add(tile)
                }
                return DecodedPage(
                    tiles = tiles,
                    originalWidth = width,
                    originalHeight = height
                )
            } catch (_: Throwable) {
                tiles.forEach { runCatching { it.recycle() } }
                return null
            } finally {
                runCatching { decoder?.recycle() }
            }
        }

        @Suppress("DEPRECATION")
        private fun createRegionDecoder(bytes: ByteArray): BitmapRegionDecoder? {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                BitmapRegionDecoder.newInstance(ByteArrayInputStream(bytes))
            } else {
                BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
            }
        }

        private fun decodeSafeFallback(bytes: ByteArray, width: Int, height: Int): Bitmap? {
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
