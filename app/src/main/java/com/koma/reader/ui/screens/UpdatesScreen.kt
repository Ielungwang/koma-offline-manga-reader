package com.koma.reader.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.koma.reader.model.UpdateEntry
import com.koma.reader.ui.components.LocalCoverImage
import com.koma.reader.ui.theme.AccentLavender
import com.koma.reader.ui.theme.ActiveTabPill
import com.koma.reader.ui.theme.AppBackground
import com.koma.reader.ui.theme.CoverCardBg
import com.koma.reader.ui.theme.TextMuted
import com.koma.reader.ui.theme.TextPrimary
import com.koma.reader.ui.theme.TextSecondary
import com.koma.reader.viewmodel.LibraryUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdatesScreen(
    uiState: LibraryUiState,
    onChooseFolder: () -> Unit,
    onOpenDefaultReadingMode: () -> Unit,
    onToggleAutoFetchCovers: () -> Unit,
    onRefreshCovers: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSeries: (String) -> Unit,
    onPlayChapter: (seriesId: String, chapterId: String) -> Unit
) {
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
            Text(
                text = "Updates",
                color = TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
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

        PullToRefreshBox(
            isRefreshing = uiState.isScanning,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize()
        ) {
            if (uiState.updateSections.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (uiState.rootFolderUri.isNullOrBlank()) {
                            "Select a local folder in Library to see offline updates."
                        } else {
                            "No recent chapters found."
                        },
                        color = TextSecondary,
                        fontSize = 15.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    uiState.updateSections.forEach { section ->
                        item(key = "header_${section.title}") {
                            Text(
                                text = section.title,
                                color = AccentLavender,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }
                        items(section.entries, key = { it.chapter.id }) { entry ->
                            UpdateEntryRow(
                                entry = entry,
                                onClickSeries = { onOpenSeries(entry.seriesId) },
                                onPlay = { onPlayChapter(entry.seriesId, entry.chapter.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateEntryRow(
    entry: UpdateEntry,
    onClickSeries: () -> Unit,
    onPlay: () -> Unit
) {
    val chapter = entry.chapter
    val dateLabel = remember(chapter.lastModified) {
        if (chapter.lastModified > 0L) {
            SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(chapter.lastModified))
        } else {
            "Local file"
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClickSeries)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LocalCoverImage(
            coverPath = entry.seriesCoverPath,
            contentDescription = entry.seriesTitle,
            coverRevision = entry.seriesCoverRevision,
            modifier = Modifier
                .width(46.dp)
                .height(66.dp)
                .clip(RoundedCornerShape(6.dp))
                .alpha(if (chapter.isRead) 0.55f else 1f)
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!chapter.isRead) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(AccentLavender)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(
                    text = entry.seriesTitle,
                    color = if (chapter.isRead) TextSecondary else TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = chapter.title,
                color = if (chapter.isRead) TextMuted else TextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (chapter.isRead) "$dateLabel · Read" else dateLabel,
                color = TextMuted,
                fontSize = 12.sp
            )
        }

        IconButton(
            onClick = onPlay,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(ActiveTabPill)
        ) {
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = "Read ${chapter.title}",
                tint = AccentLavender,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}
