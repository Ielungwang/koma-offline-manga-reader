package com.koma.reader.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Generates and caches downscaled cover thumbnails permanently under filesDir/covers/.
 *
 * Cover priority:
 * 1. Explicit local cover.* / folder.* file in the series folder (`explicit_<seriesHash>_<lastMod>_<uriHash8>.jpg`)
 * 2. Online-fetched cover (`online_<seriesHash>.jpg`, max 480px width, 2:3 top-cropped)
 * 3. CBZ Page 1 fallback (`local_<hash>.jpg`, max 360px width, 2:3 top-cropped)
 */
object CoverCache {

    private const val LOCAL_MAX_WIDTH = 360
    private const val ONLINE_MAX_WIDTH = 480
    private const val JPEG_QUALITY = 85

    @Volatile
    private var legacyMigrated = false

    private fun coversDir(context: Context): File {
        val persistentDir = File(context.filesDir, "covers").apply { mkdirs() }
        migrateLegacyCacheDirIfNeeded(context, persistentDir)
        return persistentDir
    }

    private fun migrateLegacyCacheDirIfNeeded(context: Context, persistentDir: File) {
        if (legacyMigrated) return
        synchronized(this) {
            if (legacyMigrated) return
            val legacyDir = File(context.cacheDir, "covers")
            if (legacyDir.exists() && legacyDir.isDirectory) {
                legacyDir.listFiles()?.forEach { oldFile ->
                    if (oldFile.isFile && oldFile.length() > 0L) {
                        val target = File(persistentDir, oldFile.name)
                        if (!target.exists()) {
                            if (!oldFile.renameTo(target)) {
                                runCatching {
                                    oldFile.copyTo(target, overwrite = false)
                                    oldFile.delete()
                                }
                            }
                        } else {
                            runCatching { oldFile.delete() }
                        }
                    }
                }
            }
            legacyMigrated = true
        }
    }

    private fun explicitCoverFile(
        context: Context,
        seriesId: String,
        explicitCoverUri: Uri,
        lastModified: Long
    ): File {
        val seriesHash = sha1Hex(seriesId)
        val uriHash8 = sha1Hex(explicitCoverUri.toString()).take(8)
        return File(coversDir(context), "explicit_${seriesHash}_${lastModified}_${uriHash8}.jpg")
    }

    private fun deleteOldExplicitCovers(context: Context, seriesId: String, keepFileName: String) {
        val prefix = "explicit_${sha1Hex(seriesId)}_"
        coversDir(context).listFiles()?.forEach { file ->
            if (file.isFile && file.name.startsWith(prefix) && file.name != keepFileName) {
                runCatching { file.delete() }
            }
        }
    }

    private fun onlineCoverFile(context: Context, seriesId: String): File {
        val key = sha1Hex(seriesId)
        return File(coversDir(context), "online_$key.jpg")
    }

    private fun localFallbackFile(context: Context, seriesId: String, firstChapterUri: Uri?): File {
        val key = sha1Hex("$seriesId|${firstChapterUri?.toString().orEmpty()}")
        return File(coversDir(context), "local_$key.jpg")
    }

    private fun isValidImageFile(file: File): Boolean {
        if (!file.exists() || file.length() <= 0L) return false
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            opts.outWidth > 0 && opts.outHeight > 0
        } catch (_: Throwable) {
            false
        }
    }

    fun getBestCachedCover(
        context: Context,
        seriesId: String,
        hasExplicitLocalCover: Boolean
    ): File? {
        if (!hasExplicitLocalCover) {
            val online = onlineCoverFile(context, seriesId)
            if (isValidImageFile(online)) return online
        }
        return null
    }

    fun hasOnlineCover(context: Context, seriesId: String): Boolean {
        return isValidImageFile(onlineCoverFile(context, seriesId))
    }

    fun saveOnlineCover(
        context: Context,
        seriesId: String,
        imageBytes: ByteArray
    ): File? {
        if (imageBytes.isEmpty()) return null
        val outFile = onlineCoverFile(context, seriesId)
        val savedPath = writeDownscaled(outFile, imageBytes, ONLINE_MAX_WIDTH) ?: return null
        return File(savedPath)
    }

    fun deleteOnlineCover(context: Context, seriesId: String) {
        runCatching { onlineCoverFile(context, seriesId).delete() }
    }

    fun getOrCreateCoverPath(
        context: Context,
        seriesId: String,
        explicitCoverUri: Uri?,
        firstChapterUri: Uri?,
        explicitCoverLastModified: Long = 0L
    ): String? {
        // 1. Explicit local folder cover.* / folder.* always takes top priority
        if (explicitCoverUri != null) {
            val outFile = explicitCoverFile(context, seriesId, explicitCoverUri, explicitCoverLastModified)
            if (isValidImageFile(outFile)) {
                return outFile.absolutePath
            }
            val bytes = try {
                context.contentResolver.openInputStream(explicitCoverUri)?.use { it.readBytes() }
            } catch (_: Throwable) {
                null
            }
            if (bytes != null && bytes.isNotEmpty()) {
                val saved = writeDownscaled(outFile, bytes, LOCAL_MAX_WIDTH)
                if (saved != null) {
                    deleteOldExplicitCovers(context, seriesId, keepFileName = outFile.name)
                    return saved
                }
            }
        }

        // 2. Cached online cover thumbnail (if already fetched previously)
        val online = onlineCoverFile(context, seriesId)
        if (isValidImageFile(online)) {
            return online.absolutePath
        }

        // 3. Fallback: Page 1 of the first naturally-sorted CBZ/ZIP chapter
        if (firstChapterUri == null) return null
        val fallbackFile = localFallbackFile(context, seriesId, firstChapterUri)
        if (isValidImageFile(fallbackFile)) {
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
        val tmpFile = File(outFile.parentFile, "${outFile.name}.tmp")
        return try {
            FileOutputStream(tmpFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, fos)
                fos.flush()
            }
            if (!tmpFile.renameTo(outFile)) {
                tmpFile.copyTo(outFile, overwrite = true)
                tmpFile.delete()
            }
            outFile.absolutePath
        } catch (_: Throwable) {
            runCatching { tmpFile.delete() }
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
