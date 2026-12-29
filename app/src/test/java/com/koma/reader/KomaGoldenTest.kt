package com.koma.reader

import com.koma.reader.engine.ImageEntryFilter
import com.koma.reader.engine.NaturalSort
import com.koma.reader.engine.SeekableCbzReader
import com.koma.reader.model.ChapterItem
import com.koma.reader.model.UpdateEntry
import com.koma.reader.model.computeUnreadCount
import com.koma.reader.model.findResumeChapter
import com.koma.reader.model.groupUpdatesByRecency
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 10 diverse synthetic golden test cases verifying Koma's CBZ/ZIP engine,
 * natural numeric sorting, metadata filtering, unread tracking, and Updates grouping.
 */
class KomaGoldenTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createCbz(
        fileName: String,
        entries: List<Triple<String, ByteArray, Int>> // name, payload, ZipEntry.STORED or DEFLATED
    ): File {
        val file = tempFolder.newFile(fileName)
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            for ((name, bytes, method) in entries) {
                val entry = ZipEntry(name).apply {
                    this.method = method
                    if (method == ZipEntry.STORED) {
                        size = bytes.size.toLong()
                        compressedSize = bytes.size.toLong()
                        crc = CRC32().apply { update(bytes) }.value
                    }
                }
                zos.putNextEntry(entry)
                if (!name.endsWith("/")) {
                    zos.write(bytes)
                }
                zos.closeEntry()
            }
        }
        return file
    }

    @Test
    fun golden01_mixedImageFormatsInSingleCbz() {
        val cbz = createCbz(
            "mixed_formats.cbz",
            listOf(
                Triple("001.jpg", "jpg-1".toByteArray(), ZipEntry.DEFLATED),
                Triple("002.jpeg", "jpeg-2".toByteArray(), ZipEntry.DEFLATED),
                Triple("003.webp", "webp-3".toByteArray(), ZipEntry.DEFLATED),
                Triple("004.png", "png-4".toByteArray(), ZipEntry.DEFLATED),
                Triple("005.gif", "gif-5".toByteArray(), ZipEntry.DEFLATED),
                Triple("006.avif", "avif-6".toByteArray(), ZipEntry.DEFLATED)
            )
        )

        SeekableCbzReader.open(cbz).use { reader ->
            assertEquals(6, reader.pageCount)
            assertEquals(
                listOf("001.jpg", "002.jpeg", "003.webp", "004.png", "005.gif", "006.avif"),
                reader.pageNames
            )
        }
    }

    @Test
    fun golden02_unsortedZipEntriesSortedNaturally() {
        val cbz = createCbz(
            "unsorted.cbz",
            listOf(
                Triple("002.webp", "p3".toByteArray(), ZipEntry.DEFLATED),
                Triple("003__002.jpg", "p5".toByteArray(), ZipEntry.DEFLATED),
                Triple("001__002.jpg", "p2".toByteArray(), ZipEntry.DEFLATED),
                Triple("003__001.jpg", "p4".toByteArray(), ZipEntry.DEFLATED),
                Triple("001__001.jpg", "p1".toByteArray(), ZipEntry.DEFLATED)
            )
        )

        SeekableCbzReader.open(cbz).use { reader ->
            assertEquals(
                listOf("001__001.jpg", "001__002.jpg", "002.webp", "003__001.jpg", "003__002.jpg"),
                reader.pageNames
            )
        }
    }

    @Test
    fun golden03_macOsxAndMetadataFilteredOut() {
        val cbz = createCbz(
            "with_metadata.cbz",
            listOf(
                Triple("__MACOSX/", ByteArray(0), ZipEntry.STORED),
                Triple("__MACOSX/._001.jpg", "junk".toByteArray(), ZipEntry.DEFLATED),
                Triple(".DS_Store", "junk".toByteArray(), ZipEntry.DEFLATED),
                Triple("._001.jpg", "junk".toByteArray(), ZipEntry.DEFLATED),
                Triple("ComicInfo.xml", "<ComicInfo/>".toByteArray(), ZipEntry.DEFLATED),
                Triple("thumbs.db", "junk".toByteArray(), ZipEntry.DEFLATED),
                Triple("notes.txt", "readme".toByteArray(), ZipEntry.DEFLATED),
                Triple("meta.json", "{}".toByteArray(), ZipEntry.DEFLATED),
                Triple("001.jpg", "valid-1".toByteArray(), ZipEntry.DEFLATED),
                Triple("002.png", "valid-2".toByteArray(), ZipEntry.DEFLATED)
            )
        )

        SeekableCbzReader.open(cbz).use { reader ->
            assertEquals(2, reader.pageCount)
            assertEquals(listOf("001.jpg", "002.png"), reader.pageNames)
        }
    }

    @Test
    fun golden04_nestedSubfolderPathsInsideZip() {
        val cbz = createCbz(
            "nested.cbz",
            listOf(
                Triple("Ch22/", ByteArray(0), ZipEntry.STORED),
                Triple("Ch22/002.webp", "b".toByteArray(), ZipEntry.DEFLATED),
                Triple("Ch22/001__001.jpg", "a".toByteArray(), ZipEntry.DEFLATED),
                Triple("Ch22/__MACOSX/._001.jpg", "junk".toByteArray(), ZipEntry.DEFLATED)
            )
        )

        SeekableCbzReader.open(cbz).use { reader ->
            assertEquals(2, reader.pageCount)
            assertEquals(listOf("Ch22/001__001.jpg", "Ch22/002.webp"), reader.pageNames)
        }
    }

    @Test
    fun golden05_splitLongStripPagesNumericOrdering() {
        val cbz = createCbz(
            "long_strip.cbz",
            listOf(
                Triple("001__010.jpg", "ten".toByteArray(), ZipEntry.DEFLATED),
                Triple("002.webp", "two".toByteArray(), ZipEntry.DEFLATED),
                Triple("001__002.jpg", "two-sub".toByteArray(), ZipEntry.DEFLATED),
                Triple("001__001.jpg", "one-sub".toByteArray(), ZipEntry.DEFLATED)
            )
        )

        SeekableCbzReader.open(cbz).use { reader ->
            assertEquals(
                listOf("001__001.jpg", "001__002.jpg", "001__010.jpg", "002.webp"),
                reader.pageNames
            )
        }
    }

    @Test
    fun golden06_storedAndDeflatedEntriesDecodedByteForByte() {
        val storedPayload = ByteArray(4096) { i -> ((i * 31) and 0xFF).toByte() }
        val deflatedPayload = ("Koma-Offline-Manhwa-Page-Payload-".repeat(200)).toByteArray()

        val cbz = createCbz(
            "compression_mix.zip",
            listOf(
                Triple("001.jpg", storedPayload, ZipEntry.STORED),
                Triple("002.png", deflatedPayload, ZipEntry.DEFLATED)
            )
        )

        SeekableCbzReader.open(cbz).use { reader ->
            assertEquals(2, reader.pageCount)
            assertArrayEquals(storedPayload, reader.readPageBytes(0))
            assertArrayEquals(deflatedPayload, reader.readPageBytes(1))
        }
    }

    @Test
    fun golden07_naturalNumericChapterSorting() {
        val unsorted = listOf(
            "Chapter 23.cbz",
            "Chapter 10.5.cbz",
            "Chapter 2.cbz",
            "Chapter 22.cbz",
            "Chapter 1.cbz",
            "Chapter 10.cbz"
        )
        val sorted = unsorted.sortedWith(NaturalSort)
        assertEquals(
            listOf(
                "Chapter 1.cbz",
                "Chapter 2.cbz",
                "Chapter 10.cbz",
                "Chapter 10.5.cbz",
                "Chapter 22.cbz",
                "Chapter 23.cbz"
            ),
            sorted
        )
    }

    @Test
    fun golden08_unreadCounterAndLowestUnreadResumeTarget() {
        val chapters = listOf(
            ChapterItem("c1", "s1", "Chapter 1", "Ch 1.cbz", "uri://1", 100L, 10L, isRead = true),
            ChapterItem("c2", "s1", "Chapter 2", "Ch 2.cbz", "uri://2", 200L, 10L, isRead = false),
            ChapterItem("c3", "s1", "Chapter 3", "Ch 3.cbz", "uri://3", 300L, 10L, isRead = true),
            ChapterItem("c4", "s1", "Chapter 4", "Ch 4.cbz", "uri://4", 400L, 10L, isRead = false)
        )

        assertEquals(2, computeUnreadCount(chapters))
        assertEquals("c2", findResumeChapter(chapters)?.id)

        val allRead = chapters.map { it.copy(isRead = true) }
        assertEquals(0, computeUnreadCount(allRead))
        assertEquals("c1", findResumeChapter(allRead)?.id)
    }

    @Test
    fun golden09_updatesFeedTodayVsEarlierGrouping() {
        val zone = ZoneId.of("UTC")
        val now = ZonedDateTime.of(2026, 6, 15, 14, 0, 0, 0, zone).toInstant().toEpochMilli()
        val twoHoursAgo = now - 2L * 3600_000L
        val threeDaysAgo = now - 72L * 3600_000L

        val e1 = UpdateEntry(
            seriesId = "s1",
            seriesTitle = "Solo Leveling",
            seriesCoverPath = null,
            chapter = ChapterItem("c1", "s1", "Ch 10", "Ch 10.cbz", "uri://10", threeDaysAgo, 100L)
        )
        val e2 = UpdateEntry(
            seriesId = "s1",
            seriesTitle = "Solo Leveling",
            seriesCoverPath = null,
            chapter = ChapterItem("c2", "s1", "Ch 11", "Ch 11.cbz", "uri://11", twoHoursAgo, 100L)
        )

        val sections = groupUpdatesByRecency(listOf(e1, e2), nowMillis = now, zoneId = zone)
        assertEquals(2, sections.size)
        assertEquals("Today", sections[0].title)
        assertEquals(listOf("c2"), sections[0].entries.map { it.chapter.id })
        assertEquals("Earlier", sections[1].title)
        assertEquals(listOf("c1"), sections[1].entries.map { it.chapter.id })
    }

    @Test
    fun golden10_caseInsensitiveExtensionsAndSpecialCharacters() {
        val cbz = createCbz(
            "special_chars.cbz",
            listOf(
                Triple("Page [02] - Final (HD).WEBP", "p2".toByteArray(), ZipEntry.DEFLATED),
                Triple("Page [01] - Intro (HD).JPG", "p1".toByteArray(), ZipEntry.DEFLATED),
                Triple("Page [10] - Bonus!.PNG", "p10".toByteArray(), ZipEntry.DEFLATED),
                Triple("README.MD", "skip".toByteArray(), ZipEntry.DEFLATED)
            )
        )

        assertTrue(ImageEntryFilter.isArchiveFileName("Vol. 01 [Scan].CBZ"))
        assertTrue(ImageEntryFilter.isArchiveFileName("Chapter_02.ZIP"))
        assertFalse(ImageEntryFilter.isArchiveFileName(".hidden.cbz"))

        SeekableCbzReader.open(cbz).use { reader ->
            assertEquals(3, reader.pageCount)
            assertEquals(
                listOf(
                    "Page [01] - Intro (HD).JPG",
                    "Page [02] - Final (HD).WEBP",
                    "Page [10] - Bonus!.PNG"
                ),
                reader.pageNames
            )
        }
    }
}
