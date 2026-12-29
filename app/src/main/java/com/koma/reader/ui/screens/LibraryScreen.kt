package com.koma.reader.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.koma.reader.model.LibraryFilter
import com.koma.reader.model.LibrarySort
import com.koma.reader.model.SeriesItem
import com.koma.reader.ui.components.LocalCoverImage
import com.koma.reader.ui.theme.AccentLavender
import com.koma.reader.ui.theme.ActiveTabPill
import com.koma.reader.ui.theme.AppBackground
import com.koma.reader.ui.theme.CoverCardBg
import com.koma.reader.ui.theme.DividerSubtle
import com.koma.reader.ui.theme.TextPrimary
import com.koma.reader.ui.theme.TextSecondary
import com.koma.reader.viewmodel.LibraryUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    uiState: LibraryUiState,
    onSearchQueryChange: (String) -> Unit,
    onFilterChange: (LibraryFilter) -> Unit,
    onSortChange: (LibrarySort) -> Unit,
    onChooseFolder: () -> Unit,
    onOpenDefaultReadingMode: () -> Unit,
    onToggleAutoFetchCovers: () -> Unit,
    onRefreshCovers: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSeries: (String) -> Unit
) {
    var searchActive by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground)
            .statusBarsPadding()
    ) {
        // Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (searchActive) {
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text("Search library...", color = TextSecondary, fontSize = 15.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = AccentLavender,
                        unfocusedBorderColor = DividerSubtle,
                        cursorColor = AccentLavender
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 4.dp)
                )
                IconButton(
                    onClick = {
                        onSearchQueryChange("")
                        searchActive = false
                    }
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close search", tint = TextPrimary)
                }
            } else {
                Text(
                    text = "Library",
                    color = TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { searchActive = true }) {
                    Icon(Icons.Default.Search, contentDescription = "Search", tint = TextPrimary)
                }
                IconButton(onClick = { showFilterSheet = true }) {
                    Icon(
                        imageVector = Icons.Default.FilterList,
                        contentDescription = "Filter and Sort",
                        tint = if (uiState.filter != LibraryFilter.ALL) AccentLavender else TextPrimary
                    )
                }
                Box {
                    IconButton(onClick = { showOverflowMenu = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Options", tint = TextPrimary)
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false },
                        containerColor = CoverCardBg
                    ) {
                        DropdownMenuItem(
                            text = { Text("Choose Source Folder", color = TextPrimary) },
                            onClick = {
                                showOverflowMenu = false
                                onChooseFolder()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Default Reading Mode", color = TextPrimary) },
                            onClick = {
                                showOverflowMenu = false
                                onOpenDefaultReadingMode()
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (uiState.autoFetchCovers) {
                                        "Auto-Fetch Covers: ON"
                                    } else {
                                        "Auto-Fetch Covers: OFF"
                                    },
                                    color = if (uiState.autoFetchCovers) AccentLavender else TextPrimary
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                onToggleAutoFetchCovers()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Refresh Covers", color = TextPrimary) },
                            onClick = {
                                showOverflowMenu = false
                                onRefreshCovers()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Refresh Library", color = TextPrimary) },
                            onClick = {
                                showOverflowMenu = false
                                onRefresh()
                            }
                        )
                    }
                }
            }
        }

        // Content
        when {
            uiState.isScanning && uiState.allSeries.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = AccentLavender)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Scanning local library...", color = TextSecondary, fontSize = 14.sp)
                    }
                }
            }

            uiState.rootFolderUri.isNullOrBlank() -> {
                EmptyLibraryCard(
                    title = "No Source Folder Selected",
                    subtitle = "Choose a local folder containing your manga or manhwa series subfolders (.cbz / .zip).",
                    buttonLabel = "Choose Source Folder",
                    onAction = onChooseFolder
                )
            }

            uiState.allSeries.isEmpty() -> {
                EmptyLibraryCard(
                    title = "No CBZ or ZIP Series Found",
                    subtitle = "Selected folder \"${uiState.rootFolderName}\" has no .cbz or .zip chapters yet.",
                    buttonLabel = "Choose Source Folder",
                    onAction = onChooseFolder
                )
            }

            else -> {
                PullToRefreshBox(
                    isRefreshing = uiState.isScanning,
                    onRefresh = onRefresh,
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (uiState.displayedSeries.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "No matching series",
                                color = TextSecondary,
                                fontSize = 15.sp
                            )
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(uiState.displayedSeries, key = { it.id }) { series ->
                                SeriesCoverCard(
                                    series = series,
                                    onClick = { onOpenSeries(series.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFilterSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showFilterSheet = false },
            sheetState = sheetState,
            containerColor = CoverCardBg,
            contentColor = TextPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                Text(
                    text = "Filter",
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LibraryFilter.entries.forEach { filterOption ->
                        val selected = uiState.filter == filterOption
                        FilterChip(
                            selected = selected,
                            onClick = { onFilterChange(filterOption) },
                            label = { Text(filterOption.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ActiveTabPill,
                                selectedLabelColor = AccentLavender,
                                labelColor = TextSecondary
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                Text(
                    text = "Sort",
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LibrarySort.entries.forEach { sortOption ->
                        val selected = uiState.sort == sortOption
                        FilterChip(
                            selected = selected,
                            onClick = { onSortChange(sortOption) },
                            label = { Text(sortOption.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ActiveTabPill,
                                selectedLabelColor = AccentLavender,
                                labelColor = TextSecondary
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SeriesCoverCard(
    series: SeriesItem,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(8.dp))
            .background(CoverCardBg)
            .clickable(onClick = onClick)
    ) {
        LocalCoverImage(
            coverPath = series.cachedCoverPath,
            contentDescription = series.title,
            coverRevision = series.coverRevision,
            modifier = Modifier.fillMaxSize()
        )

        // Bottom dark gradient fade for crisp title legibility
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0xCC0D0E14),
                            Color(0xF20D0E14)
                        )
                    )
                )
        )

        // Top-left unread counter badge (#C4B5FD with dark #14151E bold text)
        if (series.unreadCount > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(AccentLavender)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = series.unreadCount.toString(),
                    color = AppBackground,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Bottom title (max 2 lines, white, ellipsis)
        Text(
            text = series.title,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 18.sp,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp)
        )
    }
}

@Composable
private fun EmptyLibraryCard(
    title: String,
    subtitle: String,
    buttonLabel: String,
    onAction: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = CoverCardBg,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = null,
                    tint = AccentLavender,
                    modifier = Modifier.size(48.dp)
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = title,
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = subtitle,
                    color = TextSecondary,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp
                )
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = onAction,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentLavender,
                        contentColor = AppBackground
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = buttonLabel,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }
            }
        }
    }
}
