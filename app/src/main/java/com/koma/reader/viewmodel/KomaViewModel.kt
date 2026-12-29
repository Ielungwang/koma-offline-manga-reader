package com.koma.reader.viewmodel

import android.app.Application
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.koma.reader.engine.CoverCache
import com.koma.reader.engine.KomaPreferences
import com.koma.reader.engine.LibraryScanner
import com.koma.reader.engine.NaturalSort
import com.koma.reader.engine.OnlineCoverFetcher
import com.koma.reader.model.LibraryFilter
import com.koma.reader.model.LibrarySort
import com.koma.reader.model.ReadingMode
import com.koma.reader.model.SeriesItem
import com.koma.reader.model.UpdateEntry
import com.koma.reader.model.UpdateSection
import com.koma.reader.model.groupUpdatesByRecency
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LibraryUiState(
    val rootFolderUri: String? = null,
    val rootFolderName: String = "",
    val isScanning: Boolean = false,
    val isFetchingCovers: Boolean = false,
    val autoFetchCovers: Boolean = true,
    val allSeries: List<SeriesItem> = emptyList(),
    val searchQuery: String = "",
    val filter: LibraryFilter = LibraryFilter.ALL,
    val sort: LibrarySort = LibrarySort.RECENT,
    val defaultReadingMode: ReadingMode = ReadingMode.VERTICAL,
    val updateSections: List<UpdateSection> = emptyList()
) {
    val displayedSeries: List<SeriesItem>
        get() {
            val filtered = allSeries.filter { series ->
                val matchesSearch = searchQuery.isBlank() ||
                    series.title.contains(searchQuery.trim(), ignoreCase = true)
                val matchesFilter = when (filter) {
                    LibraryFilter.ALL -> true
                    LibraryFilter.UNREAD_ONLY -> series.unreadCount > 0
                }
                matchesSearch && matchesFilter
            }
            return when (sort) {
                LibrarySort.RECENT -> filtered.sortedByDescending { it.lastModified }
                LibrarySort.TITLE_ASC -> filtered.sortedWith { a, b ->
                    NaturalSort.compareNatural(a.title, b.title)
                }
                LibrarySort.UNREAD_COUNT -> filtered.sortedWith(
                    compareByDescending<SeriesItem> { it.unreadCount }
                        .thenComparator { a, b -> NaturalSort.compareNatural(a.title, b.title) }
                )
            }
        }
}

class KomaViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = KomaPreferences(application)
    private var scanJob: Job? = null
    private var coverFetchJob: Job? = null

    private val _uiState = MutableStateFlow(
        LibraryUiState(
            rootFolderUri = prefs.rootFolderUri,
            rootFolderName = prefs.rootFolderName,
            defaultReadingMode = prefs.defaultReadingMode,
            autoFetchCovers = prefs.autoFetchCovers
        )
    )
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    init {
        if (!prefs.rootFolderUri.isNullOrBlank()) {
            refreshLibrary()
        }
    }

    fun onRootFolderSelected(uri: Uri) {
        val context = getApplication<Application>()
        val docName = DocumentFile.fromTreeUri(context, uri)?.name
            ?: uri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
            ?: "Manga Library"

        prefs.rootFolderUri = uri.toString()
        prefs.rootFolderName = docName

        _uiState.update {
            it.copy(
                rootFolderUri = uri.toString(),
                rootFolderName = docName
            )
        }
        refreshLibrary()
    }

    fun refreshLibrary() {
        val rootUriStr = prefs.rootFolderUri ?: return
        val rootName = prefs.rootFolderName
        val context = getApplication<Application>()

        scanJob?.cancel()
        coverFetchJob?.cancel()
        scanJob = viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, isFetchingCovers = false) }
            val scanned = withContext(Dispatchers.IO) {
                val readIds = prefs.getReadChapterIds()
                val lastPages = prefs.getLastReadPageMap()
                LibraryScanner.scanLibrary(
                    context = context,
                    rootTreeUri = Uri.parse(rootUriStr),
                    rootDisplayName = rootName,
                    readChapterIds = readIds,
                    lastReadPages = lastPages
                )
            }
            val previousById = _uiState.value.allSeries.associateBy { it.id }
            val merged = scanned.map { series ->
                val prev = previousById[series.id]
                if (prev == null) {
                    series
                } else {
                    val rev = if (prev.cachedCoverPath != series.cachedCoverPath) {
                        prev.coverRevision + 1
                    } else {
                        prev.coverRevision
                    }
                    series.copy(coverRevision = rev)
                }
            }
            val updates = buildUpdates(merged)
            _uiState.update {
                it.copy(
                    isScanning = false,
                    allSeries = merged,
                    updateSections = updates
                )
            }

            if (prefs.autoFetchCovers && merged.isNotEmpty()) {
                launchMissingCoversFetch(merged)
            }
        }
    }

    fun setAutoFetchCovers(enabled: Boolean) {
        prefs.autoFetchCovers = enabled
        _uiState.update { it.copy(autoFetchCovers = enabled) }
        if (enabled) {
            val current = _uiState.value.allSeries
            if (current.isNotEmpty()) {
                launchMissingCoversFetch(current)
            }
        } else {
            coverFetchJob?.cancel()
            _uiState.update { it.copy(isFetchingCovers = false) }
        }
    }

    fun refreshOnlineCovers() {
        val context = getApplication<Application>()
        coverFetchJob?.cancel()
        coverFetchJob = viewModelScope.launch {
            withContext(Dispatchers.IO) {
                CoverCache.clearOnlineCovers(context)
                prefs.clearCoverNegativeCache()
            }
            val current = _uiState.value.allSeries
            if (current.isNotEmpty() && isActive) {
                fetchMissingCovers(current)
            }
        }
    }

    fun refetchSeriesCover(seriesId: String) {
        val context = getApplication<Application>()
        val target = _uiState.value.allSeries.firstOrNull { it.id == seriesId } ?: return
        if (!target.explicitCoverUriString.isNullOrBlank()) return

        viewModelScope.launch {
            _uiState.update { it.copy(isFetchingCovers = true) }
            val newPath = withContext(Dispatchers.IO) {
                prefs.clearCoverNegativeCacheFor(seriesId)
                val bytes = OnlineCoverFetcher.fetchCoverBytesForTitle(target.title)
                if (bytes != null) {
                    CoverCache.saveOnlineCover(context, seriesId, bytes)?.absolutePath
                } else {
                    prefs.markCoverFetchFailed(seriesId)
                    null
                }
            }
            if (newPath != null) {
                updateSeriesCoverPath(seriesId, newPath)
            }
            _uiState.update { it.copy(isFetchingCovers = false) }
        }
    }

    private fun launchMissingCoversFetch(seriesList: List<SeriesItem>) {
        coverFetchJob?.cancel()
        coverFetchJob = viewModelScope.launch {
            fetchMissingCovers(seriesList)
        }
    }

    private suspend fun fetchMissingCovers(seriesList: List<SeriesItem>) {
        val context = getApplication<Application>()
        val candidates = withContext(Dispatchers.IO) {
            seriesList.filter { series ->
                series.explicitCoverUriString.isNullOrBlank() &&
                    !CoverCache.hasOnlineCover(context, series.id) &&
                    !prefs.isInCoverNegativeCooldown(series.id)
            }
        }
        if (candidates.isEmpty()) return

        _uiState.update { it.copy(isFetchingCovers = true) }
        try {
            for ((index, series) in candidates.withIndex()) {
                if (!kotlinx.coroutines.currentCoroutineContext().isActive) break
                if (index > 0) {
                    delay(COVER_FETCH_PACE_MS)
                }
                val savedPath = withContext(Dispatchers.IO) {
                    val bytes = OnlineCoverFetcher.fetchCoverBytesForTitle(series.title)
                    if (bytes != null) {
                        CoverCache.saveOnlineCover(context, series.id, bytes)?.absolutePath
                    } else {
                        prefs.markCoverFetchFailed(series.id)
                        null
                    }
                }
                if (savedPath != null && kotlinx.coroutines.currentCoroutineContext().isActive) {
                    updateSeriesCoverPath(series.id, savedPath)
                }
            }
        } finally {
            _uiState.update { it.copy(isFetchingCovers = false) }
        }
    }

    private fun updateSeriesCoverPath(seriesId: String, newCoverPath: String) {
        _uiState.update { state ->
            val updatedSeries = state.allSeries.map { series ->
                if (series.id == seriesId) {
                    series.copy(
                        cachedCoverPath = newCoverPath,
                        coverRevision = series.coverRevision + 1
                    )
                } else {
                    series
                }
            }
            state.copy(
                allSeries = updatedSeries,
                updateSections = buildUpdates(updatedSeries)
            )
        }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun setFilter(filter: LibraryFilter) {
        _uiState.update { it.copy(filter = filter) }
    }

    fun setSort(sort: LibrarySort) {
        _uiState.update { it.copy(sort = sort) }
    }

    fun setDefaultReadingMode(mode: ReadingMode) {
        prefs.defaultReadingMode = mode
        _uiState.update { it.copy(defaultReadingMode = mode) }
    }

    fun getSeriesById(seriesId: String): SeriesItem? {
        return _uiState.value.allSeries.firstOrNull { it.id == seriesId }
    }

    fun toggleChapterRead(chapterId: String, markRead: Boolean) {
        val updatedReadSet = prefs.getReadChapterIds().toMutableSet()
        if (markRead) {
            updatedReadSet.add(chapterId)
        } else {
            updatedReadSet.remove(chapterId)
        }
        prefs.setReadChapterIds(updatedReadSet)
        applyReadStateToMemory(updatedReadSet)
    }

    fun markAllChaptersInSeries(seriesId: String, markRead: Boolean) {
        val series = _uiState.value.allSeries.firstOrNull { it.id == seriesId } ?: return
        val updatedReadSet = prefs.getReadChapterIds().toMutableSet()
        for (ch in series.chapters) {
            if (markRead) updatedReadSet.add(ch.id) else updatedReadSet.remove(ch.id)
        }
        prefs.setReadChapterIds(updatedReadSet)
        applyReadStateToMemory(updatedReadSet)
    }

    fun updateChapterProgress(chapterId: String, pageIndex: Int, totalPages: Int) {
        prefs.saveLastReadPage(chapterId, pageIndex)
        val shouldAutoMarkRead = totalPages > 0 && pageIndex >= totalPages - 1
        val readSet = prefs.getReadChapterIds().toMutableSet()
        if (shouldAutoMarkRead && chapterId !in readSet) {
            readSet.add(chapterId)
            prefs.setReadChapterIds(readSet)
        }

        _uiState.update { state ->
            val updatedSeries = state.allSeries.map { series ->
                if (series.chapters.none { it.id == chapterId }) {
                    series
                } else {
                    series.copy(
                        chapters = series.chapters.map { ch ->
                            if (ch.id == chapterId) {
                                ch.copy(
                                    lastReadPage = pageIndex,
                                    totalPages = if (totalPages > 0) totalPages else ch.totalPages,
                                    isRead = ch.isRead || shouldAutoMarkRead
                                )
                            } else {
                                ch
                            }
                        }
                    )
                }
            }
            state.copy(
                allSeries = updatedSeries,
                updateSections = buildUpdates(updatedSeries)
            )
        }
    }

    private fun applyReadStateToMemory(readIds: Set<String>) {
        _uiState.update { state ->
            val updatedSeries = state.allSeries.map { series ->
                series.copy(
                    chapters = series.chapters.map { ch ->
                        ch.copy(isRead = ch.id in readIds)
                    }
                )
            }
            state.copy(
                allSeries = updatedSeries,
                updateSections = buildUpdates(updatedSeries)
            )
        }
    }

    private fun buildUpdates(seriesList: List<SeriesItem>): List<UpdateSection> {
        val entries = mutableListOf<UpdateEntry>()
        for (series in seriesList) {
            for (chapter in series.chapters) {
                entries.add(
                    UpdateEntry(
                        seriesId = series.id,
                        seriesTitle = series.title,
                        seriesCoverPath = series.cachedCoverPath,
                        seriesCoverRevision = series.coverRevision,
                        chapter = chapter
                    )
                )
            }
        }
        return groupUpdatesByRecency(entries)
    }

    companion object {
        private const val COVER_FETCH_PACE_MS = 300L
    }
}
