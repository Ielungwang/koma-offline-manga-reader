package com.koma.reader.engine

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.koma.reader.model.ChapterItem
import com.koma.reader.model.SeriesItem

/**
 * Fast SAF library scanner using DocumentsContract queries.
 * - Each subfolder containing .cbz/.zip files becomes a Series.
 * - Fallback: if the selected root folder directly contains .cbz/.zip files
 *   (and no subfolders with archives), the root folder itself becomes a single Series.
 */
object LibraryScanner {

    private data class DocNode(
        val documentId: String,
        val displayName: String,
        val mimeType: String,
        val lastModified: Long,
        val sizeBytes: Long
    ) {
        val isDirectory: Boolean
            get() = mimeType == DocumentsContract.Document.MIME_TYPE_DIR
    }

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
        val rootChildren = queryChildren(context, rootTreeUri, rootDocId)

        val seriesList = mutableListOf<SeriesItem>()

        // 1. Scan subfolders -> each subfolder with .cbz/.zip becomes a Series
        val subfolders = rootChildren
            .filter { it.isDirectory && !it.displayName.startsWith(".") }
            .sortedWith { a, b -> NaturalSort.compareNatural(a.displayName, b.displayName) }

        for (folder in subfolders) {
            val series = buildSeriesFromFolder(
                context = context,
                rootTreeUri = rootTreeUri,
                folderDocId = folder.documentId,
                folderTitle = folder.displayName,
                readChapterIds = readChapterIds,
                lastReadPages = lastReadPages
            )
            if (series != null) {
                seriesList.add(series)
            }
        }

        // 2. Fallback: if no subfolders had archives, check if root folder itself holds archives
        if (seriesList.isEmpty()) {
            val directSeries = buildSeriesFromNodes(
                context = context,
                rootTreeUri = rootTreeUri,
                folderDocId = rootDocId,
                folderTitle = rootDisplayName.ifBlank { "Manga Library" },
                children = rootChildren,
                readChapterIds = readChapterIds,
                lastReadPages = lastReadPages
            )
            if (directSeries != null) {
                seriesList.add(directSeries)
            }
        }

        return seriesList
    }

    private fun buildSeriesFromFolder(
        context: Context,
        rootTreeUri: Uri,
        folderDocId: String,
        folderTitle: String,
        readChapterIds: Set<String>,
        lastReadPages: Map<String, Int>
    ): SeriesItem? {
        val children = queryChildren(context, rootTreeUri, folderDocId)
        return buildSeriesFromNodes(
            context = context,
            rootTreeUri = rootTreeUri,
            folderDocId = folderDocId,
            folderTitle = folderTitle,
            children = children,
            readChapterIds = readChapterIds,
            lastReadPages = lastReadPages
        )
    }

    private fun buildSeriesFromNodes(
        context: Context,
        rootTreeUri: Uri,
        folderDocId: String,
        folderTitle: String,
        children: List<DocNode>,
        readChapterIds: Set<String>,
        lastReadPages: Map<String, Int>
    ): SeriesItem? {
        val archives = children
            .filter { !it.isDirectory && ImageEntryFilter.isArchiveFileName(it.displayName) }
            .sortedWith { a, b -> NaturalSort.compareNatural(a.displayName, b.displayName) }

        if (archives.isEmpty()) return null

        val explicitCoverNode = children.firstOrNull {
            !it.isDirectory && ImageEntryFilter.isExplicitCoverFileName(it.displayName)
        }
        val explicitCoverUri = explicitCoverNode?.let {
            DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, it.documentId)
        }

        val folderUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, folderDocId)
        val seriesId = folderUri.toString()

        val chapters = archives.map { node ->
            val docUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, node.documentId)
            val chapterId = docUri.toString()
            ChapterItem(
                id = chapterId,
                seriesId = seriesId,
                title = ImageEntryFilter.stripArchiveExtension(node.displayName),
                fileName = node.displayName,
                uriString = chapterId,
                lastModified = node.lastModified,
                sizeBytes = node.sizeBytes,
                isRead = chapterId in readChapterIds,
                lastReadPage = lastReadPages[chapterId] ?: 0
            )
        }

        val firstChapterUri = Uri.parse(chapters.first().uriString)
        val cachedCoverPath = CoverCache.getOrCreateCoverPath(
            context = context,
            seriesId = seriesId,
            explicitCoverUri = explicitCoverUri,
            firstChapterUri = firstChapterUri
        )

        val latestMod = chapters.maxOfOrNull { it.lastModified } ?: 0L

        return SeriesItem(
            id = seriesId,
            title = folderTitle,
            folderUriString = folderUri.toString(),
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
    ): List<DocNode> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, parentDocId)
        val list = mutableListOf<DocNode>()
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
                    list.add(DocNode(docId, name, mime, mod, size))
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
