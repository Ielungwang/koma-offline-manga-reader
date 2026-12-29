package com.koma.reader.engine

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.koma.reader.model.ChapterItem
import com.koma.reader.model.SeriesItem

/**
 * Fast SAF library scanner using DocumentsContract queries.
 * Recursively traverses subfolders up to [MAX_SCAN_DEPTH] (4) levels deep, supporting:
 * - Multi-source nested layouts (e.g., Mihon/downloads/<Source>/<Series>/Chapter.cbz)
 * - Flat layouts (e.g., Manga/<Series>/Chapter.cbz)
 * - Single-folder layouts (Chapter.cbz directly inside selected root)
 * - Mixed layouts (series at multiple depths)
 */
object LibraryScanner {

    const val MAX_SCAN_DEPTH = 4

    data class ScanNode(
        val documentId: String,
        val displayName: String,
        val isDirectory: Boolean,
        val lastModified: Long = 0L,
        val sizeBytes: Long = 0L
    )

    data class DiscoveredSeriesFolder(
        val folderDocId: String,
        val title: String,
        val sourceLabel: String?,
        val explicitCoverNode: ScanNode?,
        val archives: List<ScanNode>
    )

    private val PROJECTION = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        DocumentsContract.Document.COLUMN_SIZE
    )

    fun scanLibrary(
        context: Context,
        rootTreeUri: Uri,
        rootDisplayName: String,
        readChapterIds: Set<String>,
        lastReadPages: Map<String, Int>
    ): List<SeriesItem> {
        val rootDocId = DocumentsContract.getTreeDocumentId(rootTreeUri)
        val discovered = discoverSeriesFolders(
            rootDocId = rootDocId,
            rootDisplayName = rootDisplayName,
            maxDepth = MAX_SCAN_DEPTH
        ) { parentDocId ->
            queryChildren(context, rootTreeUri, parentDocId)
        }

        return discovered.map { folder ->
            buildSeriesItem(
                context = context,
                rootTreeUri = rootTreeUri,
                folder = folder,
                readChapterIds = readChapterIds,
                lastReadPages = lastReadPages
            )
        }
    }

    /**
     * Pure recursive folder discovery helper (testable on JVM without Android mocks).
     * Any folder directly containing .cbz/.zip archives becomes a Series.
     * Skips hidden folders (starting with ".") and Mihon temporary folders (ending with "_tmp").
     */
    internal fun discoverSeriesFolders(
        rootDocId: String,
        rootDisplayName: String,
        maxDepth: Int = MAX_SCAN_DEPTH,
        listChildren: (parentDocId: String) -> List<ScanNode>
    ): List<DiscoveredSeriesFolder> {
        val results = mutableListOf<DiscoveredSeriesFolder>()
        val visited = HashSet<String>()

        fun traverse(
            folderDocId: String,
            folderName: String,
            parentFolderName: String?,
            depth: Int
        ) {
            if (!visited.add(folderDocId)) return

            val children = listChildren(folderDocId)
            val archives = children
                .filter { !it.isDirectory && ImageEntryFilter.isArchiveFileName(it.displayName) }
                .sortedWith { a, b -> NaturalSort.compareNatural(a.displayName, b.displayName) }

            if (archives.isNotEmpty()) {
                val explicitCover = children.firstOrNull {
                    !it.isDirectory && ImageEntryFilter.isExplicitCoverFileName(it.displayName)
                }
                val title = if (depth == 0) {
                    folderName.ifBlank { "Manga Library" }
                } else {
                    folderName
                }
                results.add(
                    DiscoveredSeriesFolder(
                        folderDocId = folderDocId,
                        title = title,
                        sourceLabel = if (depth >= 2) parentFolderName else null,
                        explicitCoverNode = explicitCover,
                        archives = archives
                    )
                )
            }

            if (depth >= maxDepth) return

            val subfolders = children
                .filter { it.isDirectory && isScannableFolderName(it.displayName) }
                .sortedWith { a, b -> NaturalSort.compareNatural(a.displayName, b.displayName) }

            for (sub in subfolders) {
                traverse(
                    folderDocId = sub.documentId,
                    folderName = sub.displayName,
                    parentFolderName = if (depth >= 1) folderName else null,
                    depth = depth + 1
                )
            }
        }

        traverse(
            folderDocId = rootDocId,
            folderName = rootDisplayName,
            parentFolderName = null,
            depth = 0
        )

        return results
    }

    internal fun isScannableFolderName(name: String): Boolean {
        if (name.isBlank()) return false
        if (name.startsWith(".")) return false
        if (name.endsWith("_tmp", ignoreCase = true)) return false
        return true
    }

    private fun buildSeriesItem(
        context: Context,
        rootTreeUri: Uri,
        folder: DiscoveredSeriesFolder,
        readChapterIds: Set<String>,
        lastReadPages: Map<String, Int>
    ): SeriesItem {
        val explicitCoverUri = folder.explicitCoverNode?.let {
            DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, it.documentId)
        }

        val folderUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, folder.folderDocId)
        val seriesId = folderUri.toString()

        val rawChapters = folder.archives.map { node ->
            val docUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, node.documentId)
            val chapterId = docUri.toString()
            ChapterItem(
                id = chapterId,
                seriesId = seriesId,
                title = ImageEntryFilter.formatChapterDisplayTitle(node.displayName),
                fileName = node.displayName,
                uriString = chapterId,
                lastModified = node.lastModified,
                sizeBytes = node.sizeBytes,
                isRead = chapterId in readChapterIds,
                lastReadPage = lastReadPages[chapterId] ?: 0
            )
        }

        val chapters = ChapterDeduplicator.deduplicate(rawChapters)

        val firstChapterUri = Uri.parse(chapters.first().uriString)
        val cachedCoverPath = CoverCache.getOrCreateCoverPath(
            context = context,
            seriesId = seriesId,
            explicitCoverUri = explicitCoverUri,
            firstChapterUri = firstChapterUri,
            explicitCoverLastModified = folder.explicitCoverNode?.lastModified ?: 0L
        )

        val latestMod = chapters.maxOfOrNull { it.lastModified } ?: 0L

        return SeriesItem(
            id = seriesId,
            title = folder.title,
            folderUriString = folderUri.toString(),
            sourceLabel = folder.sourceLabel,
            explicitCoverUriString = explicitCoverUri?.toString(),
            cachedCoverPath = cachedCoverPath,
            chapters = chapters,
            lastModified = latestMod
        )
    }

    private fun queryChildren(
        context: Context,
        rootTreeUri: Uri,
        parentDocId: String
    ): List<ScanNode> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, parentDocId)
        val list = mutableListOf<ScanNode>()
        try {
            context.contentResolver.query(childrenUri, PROJECTION, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

                while (cursor.moveToNext()) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: continue else continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "" else ""
                    val mod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    list.add(
                        ScanNode(
                            documentId = docId,
                            displayName = name,
                            isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                            lastModified = mod,
                            sizeBytes = size
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            // Persisted permission was revoked by user
        } catch (_: Throwable) {
            // Unreadable document tree
        }
        return list
    }
}
