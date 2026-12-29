package com.koma.reader.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Generates and caches downscaled cover thumbnails (max width 360px) under cacheDir/covers/.
 * Uses explicit cover.* file in the series folder if present; otherwise extracts Page 1
 * of the first naturally-sorted CBZ/ZIP chapter.
 */
object CoverCache {

    private const val TARGET_MAX_WIDTH = 360
    private const val JPEG_QUALITY = 85

    fun getOrCreateCoverPath(
        context: Context,
        seriesId: String,
        explicitCoverUri: Uri?,
        firstChapterUri: Uri?
    ): String? {
        val coversDir = File(context.cacheDir, "covers").apply { mkdirs() }
        val cacheKey = sha1Hex(seriesId + "|" + (explicitCoverUri?.toString() ?: firstChapterUri?.toString().orEmpty()))
        val outFile = File(coversDir, "$cacheKey.jpg")
        if (outFile.exists() && outFile.length() > 0L) {
            return outFile.absolutePath
        }

        val imageBytes: ByteArray? = try {
            if (explicitCoverUri != null) {
                context.contentResolver.openInputStream(explicitCoverUri)?.use { it.readBytes() }
            } else if (firstChapterUri != null) {
                SeekableCbzReader.open(context, firstChapterUri).use { reader ->
                    if (reader.pageCount > 0) reader.readPageBytes(0) else null
                }
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }

        if (imageBytes == null || imageBytes.isEmpty()) return null

        val bitmap = decodeDownscaled(imageBytes, TARGET_MAX_WIDTH) ?: return null
        return try {
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, fos)
            }
            outFile.absolutePath
        } catch (_: Throwable) {
            outFile.delete()
            null
        } finally {
            bitmap.recycle()
        }
    }

    private fun decodeDownscaled(bytes: ByteArray, maxWidth: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var inSampleSize = 1
        while (bounds.outWidth / (inSampleSize * 2) >= maxWidth) {
            inSampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            this.inPreferredConfig = Bitmap.Config.RGB_565
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
        val scaled = if (decoded.width <= maxWidth) {
            decoded
        } else {
            val targetHeight = (decoded.height.toFloat() * maxWidth / decoded.width).toInt().coerceAtLeast(1)
            val resized = Bitmap.createScaledBitmap(decoded, maxWidth, targetHeight, true)
            if (resized !== decoded) {
                decoded.recycle()
            }
            resized
        }

        val maxHeight = (maxWidth * 3) / 2
        if (scaled.height <= maxHeight) return scaled

        val cropped = Bitmap.createBitmap(scaled, 0, 0, scaled.width, maxHeight)
        if (cropped !== scaled) {
            scaled.recycle()
        }
        return cropped
    }

    private fun sha1Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
