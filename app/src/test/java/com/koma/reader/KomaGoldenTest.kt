package com.koma.reader

import com.koma.reader.engine.ChapterDeduplicator
import com.koma.reader.engine.ImageEntryFilter
import com.koma.reader.engine.LibraryScanner
import com.koma.reader.engine.LibraryScanner.ScanNode
import com.koma.reader.engine.NaturalSort
import com.koma.reader.engine.OnlineCoverFetcher
import com.koma.reader.engine.PageBitmapCache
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

    @Test
    fun golden11_multiSourceMihonNestedLayoutDiscoversAllSeriesWithSourceLabel() {
        val tree = mapOf(
            "downloads" to listOf(
                ScanNode("downloads/Asura Scans", "Asura Scans", isDirectory = true),
                ScanNode("downloads/MangaDex", "MangaDex", isDirectory = true),
                ScanNode("downloads/Comix (EN)", "Comix (EN)", isDirectory = true)
            ),
            "downloads/Asura Scans" to listOf(
                ScanNode("downloads/Asura Scans/Series A", "Series A", isDirectory = true)
            ),
            "downloads/Asura Scans/Series A" to listOf(
                ScanNode("downloads/Asura Scans/Series A/cover.jpg", "cover.jpg", isDirectory = false),
                ScanNode("downloads/Asura Scans/Series A/Chapter 22.cbz", "Chapter 22.cbz", isDirectory = false),
                ScanNode("downloads/Asura Scans/Series A/Chapter 2.cbz", "Chapter 2.cbz", isDirectory = false)
            ),
            "downloads/MangaDex" to listOf(
                ScanNode("downloads/MangaDex/Series B", "Series B", isDirectory = true)
            ),
            "downloads/MangaDex/Series B" to listOf(
                ScanNode("downloads/MangaDex/Series B/Ch 01.zip", "Ch 01.zip", isDirectory = false)
            ),
            "downloads/Comix (EN)" to listOf(
                ScanNode("downloads/Comix (EN)/Series C", "Series C", isDirectory = true)
            ),
            "downloads/Comix (EN)/Series C" to listOf(
                ScanNode("downloads/Comix (EN)/Series C/Vol 1.cbz", "Vol 1.cbz", isDirectory = false)
            )
        )

        val discovered = LibraryScanner.discoverSeriesFolders("downloads", "downloads") { id ->
            tree[id].orEmpty()
        }

        assertEquals(3, discovered.size)
        assertEquals(listOf("Series A", "Series C", "Series B"), discovered.map { it.title })
        assertEquals(listOf("Asura Scans", "Comix (EN)", "MangaDex"), discovered.map { it.sourceLabel })
        assertEquals("cover.jpg", discovered[0].explicitCoverNode?.displayName)
        assertEquals(listOf("Chapter 2.cbz", "Chapter 22.cbz"), discovered[0].archives.map { it.displayName })
    }

    @Test
    fun golden12_mixedDepthLayoutAndIgnoresHiddenAndTmpFolders() {
        val tree = mapOf(
            "root" to listOf(
                ScanNode("root/Flat Series", "Flat Series", isDirectory = true),
                ScanNode("root/Aqua Manga", "Aqua Manga", isDirectory = true),
                ScanNode("root/.hidden_source", ".hidden_source", isDirectory = true),
                ScanNode("root/Downloading_tmp", "Downloading_tmp", isDirectory = true)
            ),
            "root/Flat Series" to listOf(
                ScanNode("root/Flat Series/Ch 1.cbz", "Ch 1.cbz", isDirectory = false)
            ),
            "root/Aqua Manga" to listOf(
                ScanNode("root/Aqua Manga/Nested Series", "Nested Series", isDirectory = true),
                ScanNode("root/Aqua Manga/Partial_TMP", "Partial_TMP", isDirectory = true)
            ),
            "root/Aqua Manga/Nested Series" to listOf(
                ScanNode("root/Aqua Manga/Nested Series/Ch 5.cbz", "Ch 5.cbz", isDirectory = false)
            ),
            "root/Aqua Manga/Partial_TMP" to listOf(
                ScanNode("root/Aqua Manga/Partial_TMP/Ch 6.cbz", "Ch 6.cbz", isDirectory = false)
            ),
            "root/.hidden_source" to listOf(
                ScanNode("root/.hidden_source/Ghost.cbz", "Ghost.cbz", isDirectory = false)
            ),
            "root/Downloading_tmp" to listOf(
                ScanNode("root/Downloading_tmp/Temp.cbz", "Temp.cbz", isDirectory = false)
            )
        )

        val discovered = LibraryScanner.discoverSeriesFolders("root", "root") { id ->
            tree[id].orEmpty()
        }

        assertEquals(2, discovered.size)
        val byTitle = discovered.associateBy { it.title }
        assertTrue("Flat Series" in byTitle)
        assertTrue("Nested Series" in byTitle)
        assertEquals(null, byTitle["Flat Series"]?.sourceLabel)
        assertEquals("Aqua Manga", byTitle["Nested Series"]?.sourceLabel)
    }

    @Test
    fun golden13_sameSeriesTitleAcrossTwoSourcesRemainsDistinct() {
        val tree = mapOf(
            "downloads" to listOf(
                ScanNode("downloads/Asura Scans", "Asura Scans", isDirectory = true),
                ScanNode("downloads/MangaFire", "MangaFire", isDirectory = true)
            ),
            "downloads/Asura Scans" to listOf(
                ScanNode("downloads/Asura Scans/Solo Leveling", "Solo Leveling", isDirectory = true)
            ),
            "downloads/Asura Scans/Solo Leveling" to listOf(
                ScanNode("downloads/Asura Scans/Solo Leveling/Ch 1.cbz", "Ch 1.cbz", isDirectory = false)
            ),
            "downloads/MangaFire" to listOf(
                ScanNode("downloads/MangaFire/Solo Leveling", "Solo Leveling", isDirectory = true)
            ),
            "downloads/MangaFire/Solo Leveling" to listOf(
                ScanNode("downloads/MangaFire/Solo Leveling/Ch 2.cbz", "Ch 2.cbz", isDirectory = false)
            )
        )

        val discovered = LibraryScanner.discoverSeriesFolders("downloads", "downloads") { id ->
            tree[id].orEmpty()
        }

        assertEquals(2, discovered.size)
        assertEquals(2, discovered.map { it.folderDocId }.toSet().size)
        assertEquals(listOf("Asura Scans", "MangaFire"), discovered.map { it.sourceLabel })
        assertEquals(listOf("Solo Leveling", "Solo Leveling"), discovered.map { it.title })
    }

    @Test
    fun golden14_cleanTitleForSearchStripsTagsAndNormalizesWhitespace() {
        assertEquals(
            "Solo Leveling",
            OnlineCoverFetcher.cleanTitleForSearch("Solo_Leveling (EN) [Official]  [Colored]")
        )
        assertEquals(
            "Omniscient Reader's Viewpoint",
            OnlineCoverFetcher.cleanTitleForSearch("  Omniscient__Reader's_Viewpoint (Manhwa) ")
        )
    }

    @Test
    fun golden15_parseAniListCoverUrlExtraLargeAndLargeFallback() {
        val withExtraLarge = """
            {"data":{"Media":{"coverImage":{"extraLarge":"https://s4.anilist.co/file/anilistcdn/media/manga/cover/large/bx105398.jpg","large":"https://s4.anilist.co/file/anilistcdn/media/manga/cover/medium/bx105398.jpg"}}}}
        """.trimIndent()
        assertEquals(
            "https://s4.anilist.co/file/anilistcdn/media/manga/cover/large/bx105398.jpg",
            OnlineCoverFetcher.parseAniListCoverUrl(withExtraLarge)
        )

        val fallbackLarge = """
            {"data":{"Media":{"coverImage":{"extraLarge":null,"large":"https://s4.anilist.co/file/anilistcdn/media/manga/cover/medium/bx105398.jpg"}}}}
        """.trimIndent()
        assertEquals(
            "https://s4.anilist.co/file/anilistcdn/media/manga/cover/medium/bx105398.jpg",
            OnlineCoverFetcher.parseAniListCoverUrl(fallbackLarge)
        )
    }

    @Test
    fun golden16_parseMangaDexCoverUrlBuildsUploadsUrl() {
        val response = """
            {
              "data": [
                {
                  "id": "32d76d19-8a05-4db0-9fc2-e0b0648fe9d0",
                  "relationships": [
                    {"id": "a1", "type": "author"},
                    {"id": "c1", "type": "cover_art", "attributes": {"fileName": "cover-vol1.jpg"}}
                  ]
                }
              ]
            }
        """.trimIndent()
        assertEquals(
            "https://uploads.mangadex.org/covers/32d76d19-8a05-4db0-9fc2-e0b0648fe9d0/cover-vol1.jpg.512.jpg",
            OnlineCoverFetcher.parseMangaDexCoverUrl(response)
        )
    }

    @Test
    fun golden17_parseJikanCoverUrlLargeAndNormalFallback() {
        val withLarge = """
            {"data":[{"images":{"jpg":{"large_image_url":"https://cdn.myanimelist.net/images/manga/3/222295l.jpg","image_url":"https://cdn.myanimelist.net/images/manga/3/222295.jpg"}}}]}
        """.trimIndent()
        assertEquals(
            "https://cdn.myanimelist.net/images/manga/3/222295l.jpg",
            OnlineCoverFetcher.parseJikanCoverUrl(withLarge)
        )

        val fallbackNormal = """
            {"data":[{"images":{"jpg":{"large_image_url":null,"image_url":"https://cdn.myanimelist.net/images/manga/3/222295.jpg"}}}]}
        """.trimIndent()
        assertEquals(
            "https://cdn.myanimelist.net/images/manga/3/222295.jpg",
            OnlineCoverFetcher.parseJikanCoverUrl(fallbackNormal)
        )
    }

    @Test
    fun golden18_deduplicatorHidesDecimalSplitsWhenWholeChapterExists() {
        val chapters = listOf(
            ChapterItem("c74", "s1", "Chapter 74", "Chapter 74.cbz", "uri://74", 100L, 5_000L),
            ChapterItem("c75", "s1", "Chapter 75", "Chapter 75.cbz", "uri://75", 200L, 9_000L),
            ChapterItem("c75_1", "s1", "Chapter 75.1", "Ch. 75.1.cbz", "uri://75.1", 210L, 4_000L),
            ChapterItem("c75_2", "s1", "Chapter 75.2 - Part 2", "Chapter 75.2 - Part 2.cbz", "uri://75.2", 220L, 4_500L),
            ChapterItem("c76", "s1", "Chapter 76", "Chapter 76.cbz", "uri://76", 300L, 8_000L)
        )

        val result = ChapterDeduplicator.deduplicate(chapters)
        assertEquals(listOf("c74", "c75", "c76"), result.map { it.id })
    }

    @Test
    fun golden19_deduplicatorKeepsDecimalSplitsWhenNoWholeChapterExists() {
        val chapters = listOf(
            ChapterItem("c74", "s1", "Chapter 74", "Chapter 74.cbz", "uri://74", 100L, 5_000L),
            ChapterItem("c75_1", "s1", "Chapter 75.1", "Ch. 75.1.cbz", "uri://75.1", 210L, 4_000L),
            ChapterItem("c75_2", "s1", "Chapter 75.2", "Ch. 75.2.cbz", "uri://75.2", 220L, 4_500L)
        )

        val result = ChapterDeduplicator.deduplicate(chapters)
        assertEquals(listOf("c74", "c75_1", "c75_2"), result.map { it.id })
    }

    @Test
    fun golden20_deduplicatorPicksMostCompleteLargestFileForDuplicateChapter() {
        val chapters = listOf(
            ChapterItem("c75_small", "s1", "Chapter 75", "Chapter 75 [v1].cbz", "uri://75a", 500L, 3_000_000L),
            ChapterItem("c75_large", "s1", "Ch. 75 (Alt)", "Ch. 75 (2025).cbz", "uri://75b", 400L, 8_500_000L),
            ChapterItem("c75_tiny", "s1", "#75", "#75.cbz", "uri://75c", 600L, 1_200_000L)
        )

        val result = ChapterDeduplicator.deduplicate(chapters)
        assertEquals(listOf("c75_large"), result.map { it.id })
    }

    @Test
    fun golden21_deduplicatorPreservesUnnumberedSpecials() {
        val chapters = listOf(
            ChapterItem("c0", "s1", "Prologue", "Prologue.cbz", "uri://prologue", 100L, 2_000L),
            ChapterItem("c1", "s1", "Chapter 1", "Chapter 1.cbz", "uri://1", 200L, 6_000L),
            ChapterItem("c_sp", "s1", "Special", "Special.cbz", "uri://special", 300L, 4_000L)
        )

        val result = ChapterDeduplicator.deduplicate(chapters)
        assertEquals(listOf("c0", "c1", "c_sp"), result.map { it.id })
    }

    @Test
    fun golden22_formatChapterDisplayTitleStripsHashesAndOfficialPrefixes() {
        assertEquals("Chapter 34", ImageEntryFilter.formatChapterDisplayTitle("Chapter 34_750813.cbz"))
        assertEquals("Chapter 61", ImageEntryFilter.formatChapterDisplayTitle("Chapter 61_7ae909.zip"))
        assertEquals("Ch. 108", ImageEntryFilter.formatChapterDisplayTitle("unofficial_Ch. 108_5d75a1.cbz"))
        assertEquals("Ch. 127", ImageEntryFilter.formatChapterDisplayTitle("official_Ch. 127_b7ce4d.cbz"))
        assertEquals("Chapter 12", ImageEntryFilter.formatChapterDisplayTitle("OFFICIAL_Chapter 12.cbz"))
        assertEquals("Chapter 5 - The Beginning", ImageEntryFilter.formatChapterDisplayTitle("Chapter 5 - The Beginning.cbz"))
    }

    @Test
    fun golden23_explicitCoverFileNamesRecognizeCoverAndFolderVariants() {
        assertTrue(ImageEntryFilter.isExplicitCoverFileName("cover.jpg"))
        assertTrue(ImageEntryFilter.isExplicitCoverFileName("COVER.PNG"))
        assertTrue(ImageEntryFilter.isExplicitCoverFileName("cover.webp"))
        assertTrue(ImageEntryFilter.isExplicitCoverFileName("folder.jpg"))
        assertTrue(ImageEntryFilter.isExplicitCoverFileName("Folder.JPEG"))
        assertTrue(ImageEntryFilter.isExplicitCoverFileName("folder.png"))
        assertTrue(ImageEntryFilter.isExplicitCoverFileName("folder.webp"))
        assertFalse(ImageEntryFilter.isExplicitCoverFileName("page001.jpg"))
    }

    @Test
    fun golden24_computeTilePlanPreservesNativeWidthForTallManhwaStrips() {
        // Tall 800x10000 manhwa strip -> 5 tiles at native width (sampleSize = 1)
        val tallPlan = PageBitmapCache.computeTilePlan(width = 800, height = 10_000)
        assertEquals(1, tallPlan.widthSampleSize)
        assertEquals(5, tallPlan.slices.size)
        assertEquals(0..2048, tallPlan.slices[0])
        assertEquals(8192..10_000, tallPlan.slices[4])

        // Standard 800x1200 manga page -> 1 tile at sampleSize = 1
        val normalPlan = PageBitmapCache.computeTilePlan(width = 800, height = 1200)
        assertEquals(1, normalPlan.widthSampleSize)
        assertEquals(1, normalPlan.slices.size)
        assertEquals(0..1200, normalPlan.slices[0])

        // Ultra-wide 6000x2000 spread -> sampleSize = 2 to fit 4096px GPU texture width
        val widePlan = PageBitmapCache.computeTilePlan(width = 6000, height = 2000)
        assertEquals(2, widePlan.widthSampleSize)
        assertEquals(1, widePlan.slices.size)
    }
}
