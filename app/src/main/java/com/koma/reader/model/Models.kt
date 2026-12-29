package com.koma.reader.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class ReadingMode(val label: String) {
    VERTICAL("Vertical (0px Gap)"),
    PAGED_RTL("Paged (RTL)"),
    PAGED_LTR("Paged (LTR)")
}

enum class LibraryFilter(val label: String) {
    ALL("All"),
    UNREAD_ONLY("Unread Only")
}

enum class LibrarySort(val label: String) {
    RECENT("Recent"),
    TITLE_ASC("A–Z"),
    UNREAD_COUNT("Unread Count")
}

data class ChapterItem(
    val id: String,
    val seriesId: String,
    val title: String,
    val fileName: String,
    val uriString: String,
    val lastModified: Long,
    val sizeBytes: Long,
    val isRead: Boolean = false,
    val lastReadPage: Int = 0,
    val totalPages: Int = 0,
    val incompleteReason: String? = null
)

data class SeriesItem(
    val id: String,
    val title: String,
    val folderUriString: String,
    val sourceLabel: String? = null,
    val explicitCoverUriString: String? = null,
    val cachedCoverPath: String? = null,
    val coverRevision: Int = 0,
    val chapters: List<ChapterItem> = emptyList(), // Naturally sorted ascending (Ch 1, Ch 2, ...)
    val lastModified: Long = 0L
) {
    val totalChapters: Int
        get() = chapters.size

    val unreadCount: Int
        get() = computeUnreadCount(chapters)

    val resumeChapter: ChapterItem?
        get() = findResumeChapter(chapters)
}

data class UpdateEntry(
    val seriesId: String,
    val seriesTitle: String,
    val seriesCoverPath: String?,
    val seriesCoverRevision: Int = 0,
    val chapter: ChapterItem
)

data class UpdateSection(
    val title: String, // "Today" or "Earlier"
    val entries: List<UpdateEntry>
)

fun computeUnreadCount(chapters: List<ChapterItem>): Int {
    return chapters.count { !it.isRead }
}

/**
 * Returns the lowest-numbered (first in ascending natural order) unread chapter.
 * If all chapters are read, falls back to the first chapter.
 */
fun findResumeChapter(chaptersAscending: List<ChapterItem>): ChapterItem? {
    if (chaptersAscending.isEmpty()) return null
    return chaptersAscending.firstOrNull { !it.isRead } ?: chaptersAscending.first()
}

/**
 * Groups update entries into "Today" (same local calendar day or within last 24h)
 * and "Earlier", preserving descending lastModified order within each section.
 */
fun groupUpdatesByRecency(
    entries: List<UpdateEntry>,
    nowMillis: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault()
): List<UpdateSection> {
    if (entries.isEmpty()) return emptyList()
    val sorted = entries.sortedByDescending { it.chapter.lastModified }
    val todayDate: LocalDate = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
    val twentyFourHoursAgo = nowMillis - 24L * 60L * 60L * 1000L

    val todayList = mutableListOf<UpdateEntry>()
    val earlierList = mutableListOf<UpdateEntry>()

    for (entry in sorted) {
        val ts = entry.chapter.lastModified
        val entryDate = Instant.ofEpochMilli(ts).atZone(zoneId).toLocalDate()
        if (entryDate == todayDate || ts >= twentyFourHoursAgo) {
            todayList.add(entry)
        } else {
            earlierList.add(entry)
        }
    }

    val sections = mutableListOf<UpdateSection>()
    if (todayList.isNotEmpty()) {
        sections.add(UpdateSection("Today", todayList))
    }
    if (earlierList.isNotEmpty()) {
        sections.add(UpdateSection("Earlier", earlierList))
    }
    return sections
}
