package com.koma.reader.engine

import java.util.Locale

/**
 * Filters ZIP/CBZ archive entries to valid readable manga/manhwa images only.
 */
object ImageEntryFilter {

    private val SUPPORTED_IMAGE_EXTENSIONS = setOf(
        "jpg", "jpeg", "webp", "png", "avif", "gif"
    )

    private val SUPPORTED_ARCHIVE_EXTENSIONS = setOf(
        "cbz", "zip"
    )

    private val COVER_FILENAMES = setOf(
        "cover.jpg", "cover.jpeg", "cover.png", "cover.webp"
    )

    fun isValidImageEntry(entryPath: String): Boolean {
        if (entryPath.isBlank()) return false
        val normalized = entryPath.replace('\\', '/')

        // Reject directories
        if (normalized.endsWith("/")) return false

        val segments = normalized.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return false

        // Reject __MACOSX/ folders and any hidden dot-files/dot-folders (.DS_Store, ._001.jpg, etc.)
        for (segment in segments) {
            if (segment.equals("__MACOSX", ignoreCase = true)) return false
            if (segment.startsWith(".")) return false
        }

        val fileName = segments.last()
        if (fileName.equals("thumbs.db", ignoreCase = true)) return false
        if (fileName.equals("desktop.ini", ignoreCase = true)) return false

        val dotIdx = fileName.lastIndexOf('.')
        if (dotIdx <= 0 || dotIdx == fileName.lastIndex) return false

        val ext = fileName.substring(dotIdx + 1).lowercase(Locale.ROOT)
        return ext in SUPPORTED_IMAGE_EXTENSIONS
    }

    fun isArchiveFileName(fileName: String): Boolean {
        if (fileName.isBlank() || fileName.startsWith(".")) return false
        val dotIdx = fileName.lastIndexOf('.')
        if (dotIdx <= 0 || dotIdx == fileName.lastIndex) return false
        val ext = fileName.substring(dotIdx + 1).lowercase(Locale.ROOT)
        return ext in SUPPORTED_ARCHIVE_EXTENSIONS
    }

    fun isExplicitCoverFileName(fileName: String): Boolean {
        return fileName.lowercase(Locale.ROOT) in COVER_FILENAMES
    }

    fun stripArchiveExtension(fileName: String): String {
        val dotIdx = fileName.lastIndexOf('.')
        return if (dotIdx > 0) fileName.substring(0, dotIdx) else fileName
    }
}
