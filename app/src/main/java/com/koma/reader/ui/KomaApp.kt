package com.koma.reader.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.koma.reader.model.ReadingMode
import com.koma.reader.ui.screens.LibraryScreen
import com.koma.reader.ui.screens.ReaderScreen
import com.koma.reader.ui.screens.SeriesDetailScreen
import com.koma.reader.ui.screens.UpdatesScreen
import com.koma.reader.ui.theme.AccentLavender
import com.koma.reader.ui.theme.ActiveTabPill
import com.koma.reader.ui.theme.AppBackground
import com.koma.reader.ui.theme.BottomNavBar
import com.koma.reader.ui.theme.CoverCardBg
import com.koma.reader.ui.theme.TextPrimary
import com.koma.reader.ui.theme.TextSecondary
import com.koma.reader.viewmodel.KomaViewModel

/**
 * Strictly 2 bottom navigation tabs: Library and Updates.
 */
enum class KomaTab(val label: String) {
    LIBRARY("Library"),
    UPDATES("Updates")
}

private sealed interface KomaRoute {
    data object Home : KomaRoute
    data class SeriesDetail(val seriesId: String) : KomaRoute
    data class Reader(
        val seriesId: String,
        val chapterId: String,
        val returnToSeries: Boolean
    ) : KomaRoute
}

@Composable
fun KomaApp(
    viewModel: KomaViewModel,
    onPickRootFolder: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    var activeTab by remember { mutableStateOf(KomaTab.LIBRARY) }
    var currentRoute by remember { mutableStateOf<KomaRoute>(KomaRoute.Home) }
    var showDefaultModeDialog by remember { mutableStateOf(false) }

    // System back button handling
    BackHandler(enabled = currentRoute != KomaRoute.Home) {
        currentRoute = when (val route = currentRoute) {
            is KomaRoute.Reader -> {
                if (route.returnToSeries) KomaRoute.SeriesDetail(route.seriesId) else KomaRoute.Home
            }
            is KomaRoute.SeriesDetail -> KomaRoute.Home
            KomaRoute.Home -> KomaRoute.Home
        }
    }

    when (val route = currentRoute) {
        is KomaRoute.Reader -> {
            val series = uiState.allSeries.firstOrNull { it.id == route.seriesId }
            val chapter = series?.chapters?.firstOrNull { it.id == route.chapterId }
            if (series != null && chapter != null) {
                ReaderScreen(
                    series = series,
                    chapter = chapter,
                    defaultReadingMode = uiState.defaultReadingMode,
                    onBack = {
                        currentRoute = if (route.returnToSeries) {
                            KomaRoute.SeriesDetail(series.id)
                        } else {
                            KomaRoute.Home
                        }
                    },
                    onOpenChapter = { nextChapterId ->
                        currentRoute = route.copy(chapterId = nextChapterId)
                    },
                    onProgressChanged = { chId, pageIdx, totalPages ->
                        viewModel.updateChapterProgress(chId, pageIdx, totalPages)
                    }
                )
            } else {
                currentRoute = KomaRoute.Home
            }
        }

        is KomaRoute.SeriesDetail -> {
            val series = uiState.allSeries.firstOrNull { it.id == route.seriesId }
            if (series != null) {
                SeriesDetailScreen(
                    series = series,
                    onBack = { currentRoute = KomaRoute.Home },
                    onOpenChapter = { chapterId ->
                        currentRoute = KomaRoute.Reader(
                            seriesId = series.id,
                            chapterId = chapterId,
                            returnToSeries = true
                        )
                    },
                    onToggleChapterRead = { chapterId, markRead ->
                        viewModel.toggleChapterRead(chapterId, markRead)
                    },
                    onMarkAllRead = { markRead ->
                        viewModel.markAllChaptersInSeries(series.id, markRead)
                    },
                    onRefreshCover = {
                        viewModel.refetchSeriesCover(series.id)
                    }
                )
            } else {
                currentRoute = KomaRoute.Home
            }
        }

        KomaRoute.Home -> {
            Scaffold(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AppBackground),
                containerColor = AppBackground,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    KomaBottomNavBar(
                        activeTab = activeTab,
                        onSelectTab = { activeTab = it }
                    )
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    when (activeTab) {
                        KomaTab.LIBRARY -> {
                            LibraryScreen(
                                uiState = uiState,
                                onSearchQueryChange = viewModel::setSearchQuery,
                                onFilterChange = viewModel::setFilter,
                                onSortChange = viewModel::setSort,
                                onChooseFolder = onPickRootFolder,
                                onOpenDefaultReadingMode = { showDefaultModeDialog = true },
                                onToggleAutoFetchCovers = {
                                    viewModel.setAutoFetchCovers(!uiState.autoFetchCovers)
                                },
                                onRefreshCovers = viewModel::refreshOnlineCovers,
                                onRefresh = viewModel::refreshLibrary,
                                onOpenSeries = { seriesId ->
                                    currentRoute = KomaRoute.SeriesDetail(seriesId)
                                }
                            )
                        }

                        KomaTab.UPDATES -> {
                            UpdatesScreen(
                                uiState = uiState,
                                onChooseFolder = onPickRootFolder,
                                onOpenDefaultReadingMode = { showDefaultModeDialog = true },
                                onToggleAutoFetchCovers = {
                                    viewModel.setAutoFetchCovers(!uiState.autoFetchCovers)
                                },
                                onRefreshCovers = viewModel::refreshOnlineCovers,
                                onRefresh = viewModel::refreshLibrary,
                                onOpenSeries = { seriesId ->
                                    currentRoute = KomaRoute.SeriesDetail(seriesId)
                                },
                                onPlayChapter = { seriesId, chapterId ->
                                    currentRoute = KomaRoute.Reader(
                                        seriesId = seriesId,
                                        chapterId = chapterId,
                                        returnToSeries = false
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showDefaultModeDialog) {
        DefaultReadingModeDialog(
            currentMode = uiState.defaultReadingMode,
            onSelectMode = { mode ->
                viewModel.setDefaultReadingMode(mode)
                showDefaultModeDialog = false
            },
            onDismiss = { showDefaultModeDialog = false }
        )
    }
}

@Composable
private fun KomaBottomNavBar(
    activeTab: KomaTab,
    onSelectTab: (KomaTab) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(BottomNavBar)
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            KomaTab.entries.forEach { tab ->
                val isSelected = tab == activeTab
                val interactionSource = remember { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = { onSelectTab(tab) }
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(64.dp)
                            .height(32.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (isSelected) ActiveTabPill else BottomNavBar),
                        contentAlignment = Alignment.Center
                    ) {
                        val icon = when (tab) {
                            KomaTab.LIBRARY -> if (isSelected) Icons.Filled.CollectionsBookmark else Icons.Outlined.CollectionsBookmark
                            KomaTab.UPDATES -> if (isSelected) Icons.Filled.NewReleases else Icons.Outlined.NewReleases
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = tab.label,
                            tint = if (isSelected) AccentLavender else TextSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = tab.label,
                        color = if (isSelected) AccentLavender else TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
fun DefaultReadingModeDialog(
    currentMode: ReadingMode,
    onSelectMode: (ReadingMode) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CoverCardBg,
        titleContentColor = TextPrimary,
        textContentColor = TextPrimary,
        title = {
            Text(
                text = "Default Reading Mode",
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ReadingMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSelectMode(mode) }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = mode == currentMode,
                            onClick = { onSelectMode(mode) },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = AccentLavender,
                                unselectedColor = TextSecondary
                            )
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = mode.label,
                            color = TextPrimary,
                            fontSize = 15.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = AccentLavender)
            }
        }
    )
}
