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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.koma.reader.model.ChapterItem
import com.koma.reader.model.SeriesItem
import com.koma.reader.ui.components.LocalCoverImage
import com.koma.reader.ui.theme.AccentLavender
import com.koma.reader.ui.theme.ActiveTabPill
import com.koma.reader.ui.theme.AppBackground
import com.koma.reader.ui.theme.DividerSubtle
import com.koma.reader.ui.theme.TextMuted
import com.koma.reader.ui.theme.TextPrimary
import com.koma.reader.ui.theme.TextSecondary

@Composable
fun SeriesDetailScreen(
    series: SeriesItem,
    onBack: () -> Unit,
    onOpenChapter: (String) -> Unit,
    onToggleChapterRead: (chapterId: String, markRead: Boolean) -> Unit,
    onMarkAllRead: (markRead: Boolean) -> Unit,
    onRefreshCover: () -> Unit
) {
    // Chapters sorted descending (newest / highest chapter at top)
    val chaptersDescending = remember(series.chapters) {
        series.chapters.asReversed()
    }
    val resumeTarget = series.resumeChapter
    val allRead = series.totalChapters > 0 && series.unreadCount == 0
    val hasAnyProgress = series.chapters.any { it.isRead || it.lastReadPage > 0 }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground)
            .navigationBarsPadding(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        // Header with blurred cover backdrop
        item(key = "series_header") {
            Box(
                modifier = Modifier.fillMaxWidth()
            ) {
                LocalCoverImage(
                    coverPath = series.cachedCoverPath,
                    contentDescription = null,
                    coverRevision = series.coverRevision,
                    modifier = Modifier
                        .matchParentSize()
                        .blur(18.dp)
                )

                // Dark scrim + bottom fade into AppBackground
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0xA614151E),
                                    Color(0xCC14151E),
                                    AppBackground
                                )
                            )
                        )
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(bottom = 16.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = TextPrimary
                            )
                        }
                        if (series.explicitCoverUriString.isNullOrBlank()) {
                            IconButton(onClick = onRefreshCover) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Refresh Cover",
                                    tint = TextPrimary
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LocalCoverImage(
                            coverPath = series.cachedCoverPath,
                            contentDescription = series.title,
                            coverRevision = series.coverRevision,
                            modifier = Modifier
                                .width(106.dp)
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(8.dp))
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = series.title,
                                color = TextPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                lineHeight = 25.sp
                            )
                            if (!series.sourceLabel.isNullOrBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(ActiveTabPill)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = series.sourceLabel,
                                        color = AccentLavender,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Text(
                                text = "${series.unreadCount} unread · ${series.totalChapters} chapters",
                                color = TextSecondary,
                                fontSize = 13.sp
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            if (resumeTarget != null) {
                                Button(
                                    onClick = { onOpenChapter(resumeTarget.id) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AccentLavender,
                                        contentColor = AppBackground
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (hasAnyProgress) "Resume" else "Start Reading",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Chapters section header + Bulk Mark Read toggle
        item(key = "chapters_section_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${series.totalChapters} Chapters",
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(onClick = { onMarkAllRead(!allRead) }) {
                    Icon(
                        imageVector = Icons.Default.DoneAll,
                        contentDescription = null,
                        tint = AccentLavender,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (allRead) "Mark All Unread" else "Mark All Read",
                        color = AccentLavender,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            HorizontalDivider(color = DividerSubtle)
        }

        // Descending chapter rows
        items(chaptersDescending, key = { it.id }) { chapter ->
            ChapterRow(
                chapter = chapter,
                onClick = { onOpenChapter(chapter.id) },
                onToggleRead = { onToggleChapterRead(chapter.id, !chapter.isRead) }
            )
            HorizontalDivider(
                color = DividerSubtle.copy(alpha = 0.5f),
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}

@Composable
private fun ChapterRow(
    chapter: ChapterItem,
    onClick: () -> Unit,
    onToggleRead: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = chapter.title,
                color = if (chapter.isRead) TextMuted else TextPrimary,
                fontSize = 15.sp,
                fontWeight = if (chapter.isRead) FontWeight.Normal else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (!chapter.incompleteReason.isNullOrBlank()) {
                Text(
                    text = "⚠ May be incomplete · ${chapter.incompleteReason}",
                    color = Color(0xFFFBBF24),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val progressText = when {
                chapter.isRead -> "Read"
                chapter.lastReadPage > 0 && chapter.totalPages > 0 ->
                    "Page ${chapter.lastReadPage + 1} / ${chapter.totalPages}"
                chapter.lastReadPage > 0 ->
                    "Page ${chapter.lastReadPage + 1}"
                else -> "Unread"
            }

            Text(
                text = progressText,
                color = if (chapter.isRead) TextMuted else AccentLavender.copy(alpha = 0.85f),
                fontSize = 12.sp
            )
        }

        IconButton(onClick = onToggleRead) {
            Icon(
                imageVector = if (chapter.isRead) {
                    Icons.Filled.CheckCircle
                } else {
                    Icons.Outlined.RadioButtonUnchecked
                },
                contentDescription = if (chapter.isRead) "Mark unread" else "Mark read",
                tint = if (chapter.isRead) AccentLavender else TextSecondary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}
