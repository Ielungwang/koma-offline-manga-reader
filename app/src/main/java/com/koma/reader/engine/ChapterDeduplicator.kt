package com.koma.reader.engine

import com.koma.reader.model.ChapterItem

/**
 * Non-destructive chapter deduplicator:
 * - Rule 1: Duplicate exact chapter numbers (same base + decimal) keep the most complete file
 *   (largest sizeBytes, tie-breaker newest lastModified).
 * - Rule 2: If a whole chapter (e.g., 75) exists, decimal split parts (75.1, 75.2, ...) are hidden.
 * - Rule 3: If only decimal splits exist (no whole 75), the splits are preserved.
 * - Rule 4: Unnumbered chapters (e.g., Prologue, Special) are always preserved.
 *
 * Never deletes files from disk.
 */
object ChapterDeduplicator {

    data class ParsedChapterNumber(
        val base: Int,
        val decimal: String?
    )

    private val BRACKET_NOISE_REGEX = Regex("\\[[^\\]]*\\]|\\([^\\)]*\\)")
    private val KEYWORD_CHAPTER_REGEX =
        Regex("""(?i)(?:^|[\s._-])(?:chapters?|ch|episodes?|ep|#)\.?\s*0*(\d+)(?:\.(\d+))?""")
    private val VOLUME_PREFIX_REGEX =
        Regex("""(?i)(?:^|[\s._-])(?:volumes?|vol\.?)\s*\d+""")
    private val STANDALONE_NUMBER_REGEX =
        Regex("""(?:^|[\s._-])0*(\d+)(?:\.(\d+))?(?=$|[\s._-])""")

    fun parseChapterNumber(fileNameOrTitle: String): ParsedChapterNumber? {
        val withoutExt = ImageEntryFilter.stripArchiveExtension(fileNameOrTitle)
        val cleaned = BRACKET_NOISE_REGEX.replace(withoutExt, " ").trim()
        if (cleaned.isEmpty()) return null

        val keywordMatch = KEYWORD_CHAPTER_REGEX.find(cleaned)
        if (keywordMatch != null) {
            return toParsed(keywordMatch)
        }

        val withoutVolume = VOLUME_PREFIX_REGEX.replace(cleaned, " ").trim()
        val standaloneMatch = STANDALONE_NUMBER_REGEX.find(withoutVolume) ?: return null
        return toParsed(standaloneMatch)
    }

    private fun toParsed(match: MatchResult): ParsedChapterNumber? {
        val base = match.groupValues[1].toIntOrNull() ?: return null
        val rawDec = match.groupValues.getOrNull(2).orEmpty()
        val decimal = if (rawDec.isEmpty() || rawDec.all { it == '0' }) null else rawDec
        return ParsedChapterNumber(base = base, decimal = decimal)
    }

    fun deduplicate(chapters: List<ChapterItem>): List<ChapterItem> {
        if (chapters.size <= 1) return flagIncompleteChapters(chapters)

        val parsedPairs = chapters.map { chapter ->
            chapter to parseChapterNumber(chapter.fileName.ifBlank { chapter.title })
        }

        val bestByNumber = LinkedHashMap<ParsedChapterNumber, ChapterItem>()
        val unnumberedIds = HashSet<String>()

        for ((chapter, parsed) in parsedPairs) {
            if (parsed == null) {
                unnumberedIds.add(chapter.id)
                continue
            }
            val existing = bestByNumber[parsed]
            if (existing == null || isMoreComplete(candidate = chapter, current = existing)) {
                bestByNumber[parsed] = chapter
            }
        }

        // Whole chapters override decimal split parts for the same base chapter number
        val wholeBases = bestByNumber.keys
            .filter { it.decimal == null }
            .map { it.base }
            .toSet()

        val survivingIds = HashSet<String>(unnumberedIds)
        for ((parsed, chapter) in bestByNumber) {
            if (parsed.decimal == null || parsed.base !in wholeBases) {
                survivingIds.add(chapter.id)
            }
        }

        val deduplicated = chapters.filter { it.id in survivingIds }
        return flagIncompleteChapters(deduplicated)
    }

    fun flagIncompleteChapters(chapters: List<ChapterItem>): List<ChapterItem> {
        if (chapters.isEmpty()) return chapters
        val knownSizes = chapters.map { it.sizeBytes }.filter { it > 0L }.sorted()
        val medianSize = if (knownSizes.size >= 3) knownSizes[knownSizes.size / 2] else 0L
        val medianThreshold = (medianSize * 0.30).toLong()

        return chapters.map { chapter ->
            val parsed = parseChapterNumber(chapter.fileName.ifBlank { chapter.title })
            val reason = when {
                chapter.sizeBytes in 1L until TINY_CHAPTER_BYTES ->
                    "Very small file — may be incomplete"
                parsed?.decimal != null ->
                    "Split part — full chapter not found"
                medianSize > 0L && chapter.sizeBytes > 0L && chapter.sizeBytes < medianThreshold ->
                    "Smaller than usual — may be cut"
                else -> null
            }
            if (reason == chapter.incompleteReason) chapter else chapter.copy(incompleteReason = reason)
        }
    }

    private const val TINY_CHAPTER_BYTES = 150_000L

    private fun isMoreComplete(candidate: ChapterItem, current: ChapterItem): Boolean {
        if (candidate.sizeBytes != current.sizeBytes) {
            return candidate.sizeBytes > current.sizeBytes
        }
        return candidate.lastModified > current.lastModified
    }
}
