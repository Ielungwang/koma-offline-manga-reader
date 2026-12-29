package com.koma.reader.engine

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * Memory-safe, on-demand ZIP/CBZ reader that parses only the ZIP Central Directory
 * and extracts individual pages on demand using positional FileChannel reads.
 *
 * Never decompresses whole archives into RAM.
 */
class SeekableCbzReader private constructor(
    private val channel: FileChannel,
    private val fileInputStream: FileInputStream?,
    private val parcelFileDescriptor: ParcelFileDescriptor?,
    private val tempFallbackFile: File?
) : Closeable {

    data class PageEntry(
        val name: String,
        val compressionMethod: Int,
        val compressedSize: Long,
        val uncompressedSize: Long,
        val localHeaderOffset: Long
    )

    private val entries: List<PageEntry> = parseCentralDirectory()

    @Volatile
    private var closed = false

    val pageCount: Int
        get() = entries.size

    val pageNames: List<String>
        get() = entries.map { it.name }

    fun getPageEntry(index: Int): PageEntry = entries[index]

    fun readPageBytes(index: Int): ByteArray {
        check(!closed) { "SeekableCbzReader is already closed" }
        require(index in entries.indices) { "Page index $index out of bounds (0..${entries.lastIndex})" }

        val entry = entries[index]

        // Read 30-byte Local File Header
        val lfh = readFully(entry.localHeaderOffset, 30)
        val lfhBuf = ByteBuffer.wrap(lfh).order(ByteOrder.LITTLE_ENDIAN)
        val sig = lfhBuf.int
        if (sig != LOCAL_FILE_HEADER_SIG) {
            throw IOException("Invalid ZIP local file header at offset ${entry.localHeaderOffset} for ${entry.name}")
        }
        val fileNameLen = lfhBuf.getShort(26).toInt() and 0xFFFF
        val extraLen = lfhBuf.getShort(28).toInt() and 0xFFFF
        val dataOffset = entry.localHeaderOffset + 30L + fileNameLen + extraLen

        if (entry.compressedSize < 0 || entry.compressedSize > MAX_SINGLE_PAGE_BYTES) {
            throw IOException("Page ${entry.name} compressed size out of safe bounds: ${entry.compressedSize}")
        }

        val compressedBytes = readFully(dataOffset, entry.compressedSize.toInt())

        return when (entry.compressionMethod) {
            METHOD_STORED -> compressedBytes
            METHOD_DEFLATED -> inflateRaw(compressedBytes, entry.uncompressedSize)
            else -> throw IOException("Unsupported ZIP compression method ${entry.compressionMethod} for ${entry.name}")
        }
    }

    private fun inflateRaw(compressed: ByteArray, expectedUncompressedSize: Long): ByteArray {
        val inflater = Inflater(true) // nowrap = true for raw DEFLATE
        try {
            inflater.setInput(compressed)
            val initialCap = if (expectedUncompressedSize in 1..MAX_SINGLE_PAGE_BYTES) {
                expectedUncompressedSize.toInt()
            } else {
                (compressed.size * 2).coerceAtLeast(4096)
            }
            val output = ByteArrayOutputStream(initialCap)
            val buffer = ByteArray(16 * 1024)
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                if (count > 0) {
                    if (output.size().toLong() + count > MAX_SINGLE_PAGE_BYTES) {
                        throw IOException("Inflated page exceeds safe size limit")
                    }
                    output.write(buffer, 0, count)
                } else if (inflater.needsInput() || inflater.needsDictionary()) {
                    break
                }
            }
            return output.toByteArray()
        } catch (e: DataFormatException) {
            throw IOException("Failed to inflate ZIP entry", e)
        } finally {
            inflater.end()
        }
    }

    private fun parseCentralDirectory(): List<PageEntry> {
        val fileSize = channel.size()
        if (fileSize < 22L) {
            throw IOException("File too small to be a valid ZIP/CBZ archive ($fileSize bytes)")
        }

        // Scan backwards for End of Central Directory (EOCD)
        val maxSearch = minOf(fileSize, 65557L).toInt()
        val tailOffset = fileSize - maxSearch
        val tail = readFully(tailOffset, maxSearch)

        var eocdPosInTail = -1
        for (i in (maxSearch - 22) downTo 0) {
            if (tail[i] == 0x50.toByte() &&
                tail[i + 1] == 0x4B.toByte() &&
                tail[i + 2] == 0x05.toByte() &&
                tail[i + 3] == 0x06.toByte()
            ) {
                val commentLen = ((tail[i + 20].toInt() and 0xFF) or ((tail[i + 21].toInt() and 0xFF) shl 8))
                if (i + 22 + commentLen == maxSearch) {
                    eocdPosInTail = i
                    break
                }
            }
        }
        if (eocdPosInTail == -1) {
            throw IOException("ZIP End of Central Directory signature not found")
        }

        val eocdOffset = tailOffset + eocdPosInTail
        val eocdBuf = ByteBuffer.wrap(tail, eocdPosInTail, 22).slice().order(ByteOrder.LITTLE_ENDIAN)
        var totalEntries = (eocdBuf.getShort(10).toInt() and 0xFFFF).toLong()
        var cdSize = eocdBuf.getInt(12).toLong() and 0xFFFFFFFFL
        var cdOffset = eocdBuf.getInt(16).toLong() and 0xFFFFFFFFL

        // Check ZIP64 EOCD Locator if needed
        if (totalEntries == 0xFFFFL || cdSize == 0xFFFFFFFFL || cdOffset == 0xFFFFFFFFL) {
            val zip64LocatorOffset = eocdOffset - 20L
            if (zip64LocatorOffset >= 0) {
                val loc = ByteBuffer.wrap(readFully(zip64LocatorOffset, 20)).order(ByteOrder.LITTLE_ENDIAN)
                if (loc.getInt(0) == ZIP64_EOCD_LOCATOR_SIG) {
                    val zip64EocdOffset = loc.getLong(8)
                    val z64 = ByteBuffer.wrap(readFully(zip64EocdOffset, 56)).order(ByteOrder.LITTLE_ENDIAN)
                    if (z64.getInt(0) == ZIP64_EOCD_SIG) {
                        totalEntries = z64.getLong(32)
                        cdSize = z64.getLong(40)
                        cdOffset = z64.getLong(48)
                    }
                }
            }
        }

        if (cdOffset < 0 || cdSize < 0 || cdOffset + cdSize > fileSize) {
            throw IOException("Invalid ZIP Central Directory bounds (offset=$cdOffset, size=$cdSize, fileSize=$fileSize)")
        }

        val cdBytes = readFully(cdOffset, cdSize.toInt())
        val cdBuf = ByteBuffer.wrap(cdBytes).order(ByteOrder.LITTLE_ENDIAN)
        val result = ArrayList<PageEntry>(totalEntries.coerceAtMost(4096L).toInt())

        var pos = 0
        while (pos + 46 <= cdBytes.size) {
            val sig = cdBuf.getInt(pos)
            if (sig != CENTRAL_DIR_HEADER_SIG) break

            val gpFlag = cdBuf.getShort(pos + 8).toInt() and 0xFFFF
            val method = cdBuf.getShort(pos + 10).toInt() and 0xFFFF
            var compressedSize = cdBuf.getInt(pos + 20).toLong() and 0xFFFFFFFFL
            var uncompressedSize = cdBuf.getInt(pos + 24).toLong() and 0xFFFFFFFFL
            val fileNameLen = cdBuf.getShort(pos + 28).toInt() and 0xFFFF
            val extraLen = cdBuf.getShort(pos + 30).toInt() and 0xFFFF
            val commentLen = cdBuf.getShort(pos + 32).toInt() and 0xFFFF
            var localHeaderOffset = cdBuf.getInt(pos + 42).toLong() and 0xFFFFFFFFL

            val nameStart = pos + 46
            val extraStart = nameStart + fileNameLen
            val nextPos = extraStart + extraLen + commentLen
            if (nextPos > cdBytes.size) break

            val charset = if ((gpFlag and 0x0800) != 0) StandardCharsets.UTF_8 else StandardCharsets.UTF_8
            val name = String(cdBytes, nameStart, fileNameLen, charset)

            // Parse ZIP64 extra field (0x0001) if any 32-bit field is sentinel
            if (compressedSize == 0xFFFFFFFFL || uncompressedSize == 0xFFFFFFFFL || localHeaderOffset == 0xFFFFFFFFL) {
                var ePos = extraStart
                val eEnd = extraStart + extraLen
                while (ePos + 4 <= eEnd) {
                    val headerId = cdBuf.getShort(ePos).toInt() and 0xFFFF
                    val dataSize = cdBuf.getShort(ePos + 2).toInt() and 0xFFFF
                    var dPos = ePos + 4
                    if (headerId == 0x0001 && dPos + dataSize <= eEnd) {
                        if (uncompressedSize == 0xFFFFFFFFL && dPos + 8 <= ePos + 4 + dataSize) {
                            uncompressedSize = cdBuf.getLong(dPos)
                            dPos += 8
                        }
                        if (compressedSize == 0xFFFFFFFFL && dPos + 8 <= ePos + 4 + dataSize) {
                            compressedSize = cdBuf.getLong(dPos)
                            dPos += 8
                        }
                        if (localHeaderOffset == 0xFFFFFFFFL && dPos + 8 <= ePos + 4 + dataSize) {
                            localHeaderOffset = cdBuf.getLong(dPos)
                        }
                        break
                    }
                    ePos += 4 + dataSize
                }
            }

            if (ImageEntryFilter.isValidImageEntry(name)) {
                result.add(
                    PageEntry(
                        name = name,
                        compressionMethod = method,
                        compressedSize = compressedSize,
                        uncompressedSize = uncompressedSize,
                        localHeaderOffset = localHeaderOffset
                    )
                )
            }

            pos = nextPos
        }

        result.sortWith { a, b -> NaturalSort.compareNatural(a.name, b.name) }
        return result
    }

    private fun readFully(position: Long, length: Int): ByteArray {
        val bytes = ByteArray(length)
        val buffer = ByteBuffer.wrap(bytes)
        var offset = position
        while (buffer.hasRemaining()) {
            val read = channel.read(buffer, offset)
            if (read <= 0) {
                throw IOException("Unexpected EOF reading $length bytes at offset $position")
            }
            offset += read
        }
        return bytes
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { channel.close() }
        runCatching { fileInputStream?.close() }
        runCatching { parcelFileDescriptor?.close() }
        runCatching { tempFallbackFile?.delete() }
    }

    companion object {
        private const val LOCAL_FILE_HEADER_SIG = 0x04034B50
        private const val CENTRAL_DIR_HEADER_SIG = 0x02014B50
        private const val ZIP64_EOCD_SIG = 0x06064B50
        private const val ZIP64_EOCD_LOCATOR_SIG = 0x07064B50
        private const val METHOD_STORED = 0
        private const val METHOD_DEFLATED = 8
        private const val MAX_SINGLE_PAGE_BYTES = 128L * 1024L * 1024L // 128 MB safety cap

        fun open(file: File): SeekableCbzReader {
            val fis = FileInputStream(file)
            return try {
                SeekableCbzReader(
                    channel = fis.channel,
                    fileInputStream = fis,
                    parcelFileDescriptor = null,
                    tempFallbackFile = null
                )
            } catch (t: Throwable) {
                runCatching { fis.close() }
                throw t
            }
        }

        fun open(context: Context, uri: Uri): SeekableCbzReader {
            val resolver = context.contentResolver
            val pfd = resolver.openFileDescriptor(uri, "r")
            if (pfd != null) {
                val fis = FileInputStream(pfd.fileDescriptor)
                val ch = fis.channel
                val seekable = runCatching {
                    val size = ch.size()
                    size >= 22L && ch.read(ByteBuffer.allocate(1), size - 1) == 1
                }.getOrDefault(false)

                if (seekable) {
                    return try {
                        SeekableCbzReader(
                            channel = ch,
                            fileInputStream = fis,
                            parcelFileDescriptor = pfd,
                            tempFallbackFile = null
                        )
                    } catch (t: Throwable) {
                        runCatching { fis.close() }
                        runCatching { pfd.close() }
                        throw t
                    }
                } else {
                    runCatching { fis.close() }
                    runCatching { pfd.close() }
                }
            }

            // Clean fallback for non-seekable SAF providers: single active-chapter temp file
            val tempFile = File(context.cacheDir, "active_chapter_${System.nanoTime()}.cbz")
            try {
                resolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        input.copyTo(output, bufferSize = 32 * 1024)
                    }
                } ?: throw IOException("Unable to open input stream for $uri")

                val fis = FileInputStream(tempFile)
                return try {
                    SeekableCbzReader(
                        channel = fis.channel,
                        fileInputStream = fis,
                        parcelFileDescriptor = null,
                        tempFallbackFile = tempFile
                    )
                } catch (t: Throwable) {
                    runCatching { fis.close() }
                    runCatching { tempFile.delete() }
                    throw t
                }
            } catch (t: Throwable) {
                runCatching { tempFile.delete() }
                throw t
            }
        }
    }
}
