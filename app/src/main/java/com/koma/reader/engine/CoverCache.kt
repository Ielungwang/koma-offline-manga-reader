package com.koma.reader.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Generates and caches downscaled cover thumbnails under cacheDir/covers/.
 *
 * Cover priority:
 * 1. Explicit local cover.* file in the series folder (`explicit_<hash>.jpg`) — never overwritten
 * 2. Online-fetched cover (`online_<hash>.jpg`, max 480px width, 2:3 top-cropped)
 * 3. CBZ Page 1 fallback (`local_<hash>.jpg`, max 360px width, 2:3 top-cropped)
 */
object CoverCache {

    private const val LOCAL_MAX_WIDTH = 360
    private const val ONLINE_MAX_WIDTH = 480
    private const val JPEG_QUALITY = 85

    private fun coversDir(context: Context): File =
        File(context.cacheDir, "covers").apply { mkdirs() }

    private fun explicitCoverFile(context: Context, seriesId: String, explicitCoverUri: Uri): File {
        val key = sha1Hex("$seriesId|$explicitCoverUri")
        return File(coversDir(context), "explicit_$key.jpg")
    }

    private fun onlineCoverFile(context: Context, seriesId: String): File {
        val key = sha1Hex(seriesId)
        return File(coversDir(context), "online_$key.jpg")
    }

    private fun localFallbackFile(context: Context, seriesId: String, firstChapterUri: Uri?): File {
        val key = sha1Hex("$seriesId|${firstChapterUri?.toString().orEmpty()}")
        return File(coversDir(context), "local_$key.jpg")
    }

    fun getBestCachedCover(
        context: Context,
        seriesId: String,
        hasExplicitLocalCover: Boolean
    ): File? {
        if (!hasExplicitLocalCover) {
            val online = onlineCoverFile(context, seriesId)
            if (online.exists() && online.length() > 0L) return online
        }
        return null
    }

    fun hasOnlineCover(context: Context, seriesId: String): Boolean {
        val file = onlineCoverFile(context, seriesId)
        return file.exists() && file.length() > 0L
    }

    fun saveOnlineCover(
        context: Context,
        seriesId: String,
        imageBytes: ByteArray
    ): File? {
        if (imageBytes.isEmpty()) return null
        val outFile = onlineCoverFile(context, seriesId)
        val bitmap = decodeDownscaled(imageBytes, ONLINE_MAX_WIDTH) ?: return null
        return try {
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, fos)
            }
            outFile
        } catch (_: Throwable) {
            outFile.delete()
            null
        } finally {
            bitmap.recycle()
        }
    }

    fun deleteOnlineCover(context: Context, seriesId: String) {
        runCatching { onlineCoverFile(context, seriesId).delete() }
    }

    fun clearOnlineCovers(context: Context) {
        val dir = coversDir(context)
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.startsWith("online_")) {
                runCatching { file.delete() }
            }
        }
    }

    fun getOrCreateCoverPath(
        context: Context,
        seriesId: String,
        explicitCoverUri: Uri?,
        firstChapterUri: Uri?
    ): String? {
        // 1. Explicit local folder cover.jpg/.png/.webp always takes top priority
        if (explicitCoverUri != null) {
            val outFile = explicitCoverFile(context, seriesId, explicitCoverUri)
            if (outFile.exists() && outFile.length() > 0L) {
                return outFile.absolutePath
            }
            val bytes = try {
                context.contentResolver.openInputStream(explicitCoverUri)?.use { it.readBytes() }
            } catch (_: Throwable) {
                null
            }
            if (bytes != null && bytes.isNotEmpty()) {
                val saved = writeDownscaled(outFile, bytes, LOCAL_MAX_WIDTH)
                if (saved != null) return saved
            }
        }

        // 2. Cached online cover thumbnail (if already fetched previously)
        val online = onlineCoverFile(context, seriesId)
        if (online.exists() && online.length() > 0L) {
            return online.absolutePath
        }

        // 3. Fallback: Page 1 of the first naturally-sorted CBZ/ZIP chapter
        if (firstChapterUri == null) return null
        val fallbackFile = localFallbackFile(context, seriesId, firstChapterUri)
        if (fallbackFile.exists() && fallbackFile.length() > 0L) {
            return fallbackFile.absolutePath
        }

        val pageBytes = try {
            SeekableCbzReader.open(context, firstChapterUri).use { reader ->
                if (reader.pageCount > 0) reader.readPageBytes(0) else null
            }
        } catch (_: Throwable) {
            null
        }

        if (pageBytes == null || pageBytes.isEmpty()) return null
        return writeDownscaled(fallbackFile, pageBytes, LOCAL_MAX_WIDTH)
    }

    private fun writeDownscaled(outFile: File, imageBytes: ByteArray, maxWidth: Int): String? {
        val bitmap = decodeDownscaled(imageBytes, maxWidth) ?: return null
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
