package com.koma.reader.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.koma.reader.engine.PageBitmapCache
import com.koma.reader.engine.SeekableCbzReader
import com.koma.reader.model.ChapterItem
import com.koma.reader.model.ReadingMode
import com.koma.reader.model.SeriesItem
import com.koma.reader.ui.theme.AccentLavender
import com.koma.reader.ui.theme.ActiveTabPill
import com.koma.reader.ui.theme.CoverCardBg
import com.koma.reader.ui.theme.ReaderCanvas
import com.koma.reader.ui.theme.TextPrimary
import com.koma.reader.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun ReaderScreen(
    series: SeriesItem,
    chapter: ChapterItem,
    defaultReadingMode: ReadingMode,
    onBack: () -> Unit,
    onOpenChapter: (String) -> Unit,
    onProgressChanged: (chapterId: String, pageIndex: Int, totalPages: Int) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var readingMode by remember(defaultReadingMode) { mutableStateOf(defaultReadingMode) }
    var hudVisible by remember { mutableStateOf(false) }
    var showModeDialog by remember { mutableStateOf(false) }

    var reader by remember(chapter.id) { mutableStateOf<SeekableCbzReader?>(null) }
    var pageCount by remember(chapter.id) { mutableIntStateOf(0) }
    var errorMessage by remember(chapter.id) { mutableStateOf<String?>(null) }
    var isLoading by remember(chapter.id) { mutableStateOf(true) }
    var currentPage by remember(chapter.id) { mutableIntStateOf(chapter.lastReadPage.coerceAtLeast(0)) }
    var scrubNonce by remember(chapter.id) { mutableIntStateOf(0) }
    var scrubRequest by remember(chapter.id) { mutableStateOf<Pair<Int, Int>?>(null) }
    var failedPageCount by remember(chapter.id) { mutableIntStateOf(0) }
    var warningDismissed by remember(chapter.id) { mutableStateOf(false) }

    val bitmapCache = remember(chapter.id) { PageBitmapCache(maxPages = 5) }

    // Previous / Next chapter in natural ascending order
    val chapterIdx = remember(series.chapters, chapter.id) {
        series.chapters.indexOfFirst { it.id == chapter.id }
    }
    val prevChapter = if (chapterIdx > 0) series.chapters[chapterIdx - 1] else null
    val nextChapter = if (chapterIdx >= 0 && chapterIdx < series.chapters.lastIndex) {
        series.chapters[chapterIdx + 1]
    } else null

    // Immersive mode: hide system bars when HUD is hidden, restore on exit
    DisposableEffect(hudVisible) {
        val window = context.findActivity()?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (hudVisible) {
                controller.show(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose { }
    }

    DisposableEffect(Unit) {
        onDispose {
            val window = context.findActivity()?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Open SeekableCbzReader on IO dispatcher and close + clear cache on chapter change / exit
    LaunchedEffect(chapter.id) {
        isLoading = true
        errorMessage = null
        val opened = withContext(Dispatchers.IO) {
            runCatching {
                val cbz = SeekableCbzReader.open(context, Uri.parse(chapter.uriString))
                if (!isActive) {
                    cbz.close()
                    null
                } else {
                    cbz
                }
            }
        }
        opened.onSuccess { cbz ->
            if (cbz == null) return@onSuccess
            if (!isActive) {
                cbz.close()
                return@onSuccess
            }
            reader = cbz
            pageCount = cbz.pageCount
            currentPage = chapter.lastReadPage.coerceIn(0, (cbz.pageCount - 1).coerceAtLeast(0))
            isLoading = false
        }.onFailure { err ->
            errorMessage = err.message ?: "Unable to open chapter archive."
            isLoading = false
        }
    }

    DisposableEffect(chapter.id) {
        onDispose {
            reader?.close()
            reader = null
            bitmapCache.clear()
        }
    }

    // Persist reading progress & auto-mark read near end
    LaunchedEffect(currentPage, pageCount, chapter.id) {
        if (pageCount > 0) {
            onProgressChanged(chapter.id, currentPage, pageCount)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ReaderCanvas)
    ) {
        when {
            isLoading -> {
                CircularProgressIndicator(
                    color = AccentLavender,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            errorMessage != null -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(errorMessage ?: "Failed to open chapter", color = TextPrimary, fontSize = 15.sp)
                    Spacer(modifier = Modifier.height(12.dp))
                    TextButton(onClick = onBack) {
                        Text("Go Back", color = AccentLavender)
                    }
                }
            }

            pageCount == 0 -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("No readable images found in this chapter.", color = TextSecondary, fontSize = 15.sp)
                    Spacer(modifier = Modifier.height(12.dp))
                    TextButton(onClick = onBack) {
                        Text("Go Back", color = AccentLavender)
                    }
                }
            }

            else -> {
                val activeReader = reader
                if (activeReader != null) {
                    when (readingMode) {
                        ReadingMode.VERTICAL -> {
                            VerticalReaderCanvas(
                                reader = activeReader,
                                bitmapCache = bitmapCache,
                                pageCount = pageCount,
                                initialPage = currentPage,
                                scrubRequest = scrubRequest,
                                onVisiblePageChanged = { currentPage = it },
                                onToggleHud = { hudVisible = !hudVisible },
                                onPageDecodeFailed = { failedPageCount += 1 }
                            )
                        }

                        ReadingMode.PAGED_RTL, ReadingMode.PAGED_LTR -> {
                            PagedReaderCanvas(
                                reader = activeReader,
                                bitmapCache = bitmapCache,
                                pageCount = pageCount,
                                reverseLayout = (readingMode == ReadingMode.PAGED_RTL),
                                initialPage = currentPage,
                                scrubRequest = scrubRequest,
                                onPageChanged = { currentPage = it },
                                onToggleHud = { hudVisible = !hudVisible },
                                onPageDecodeFailed = { failedPageCount += 1 }
                            )
                        }
                    }
                }
            }
        }

        // Dismissible incomplete / cut chapter reminder banner (does not block reading)
        val liveIncompleteReason = when {
            failedPageCount > 0 -> "Some pages failed to decode"
            pageCount in 1..2 -> "Only $pageCount page${if (pageCount == 1) "" else "s"} in file"
            else -> chapter.incompleteReason
        }
        if (!isLoading && errorMessage == null && liveIncompleteReason != null && !warningDismissed) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = if (hudVisible) 68.dp else 10.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xE63B2908))
                    .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "⚠ Heads up: this chapter may be unfinished or cut ($liveIncompleteReason)",
                    color = Color(0xFFFDE68A),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { warningDismissed = true },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss warning",
                        tint = Color(0xFFFBBF24),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Top HUD Overlay
        AnimatedVisibility(
            visible = hudVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xD914151E))
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextPrimary
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = chapter.title,
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = series.title,
                        color = TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(ActiveTabPill)
                        .clickable { showModeDialog = true }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = "Reading Mode",
                        tint = AccentLavender,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when (readingMode) {
                            ReadingMode.VERTICAL -> "Vertical"
                            ReadingMode.PAGED_RTL -> "RTL"
                            ReadingMode.PAGED_LTR -> "LTR"
                        },
                        color = AccentLavender,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Bottom HUD Overlay (Prev Chapter, Page Scrubber, Next Chapter)
        AnimatedVisibility(
            visible = hudVisible && pageCount > 0,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xD914151E))
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "${currentPage + 1} / $pageCount",
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { prevChapter?.let { onOpenChapter(it.id) } },
                        enabled = prevChapter != null
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = "Previous Chapter",
                            tint = if (prevChapter != null) AccentLavender else TextSecondary.copy(alpha = 0.4f)
                        )
                    }

                    Slider(
                        value = currentPage.toFloat(),
                        enabled = pageCount > 1,
                        onValueChange = { value ->
                            val target = value.roundToInt().coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                            currentPage = target
                            scrubNonce += 1
                            scrubRequest = target to scrubNonce
                        },
                        valueRange = 0f..(pageCount - 1).coerceAtLeast(1).toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = AccentLavender,
                            activeTrackColor = AccentLavender,
                            inactiveTrackColor = ActiveTabPill
                        ),
                        modifier = Modifier.weight(1f)
                    )

                    IconButton(
                        onClick = { nextChapter?.let { onOpenChapter(it.id) } },
                        enabled = nextChapter != null
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "Next Chapter",
                            tint = if (nextChapter != null) AccentLavender else TextSecondary.copy(alpha = 0.4f)
                        )
                    }
                }
            }
        }
    }

    if (showModeDialog) {
        AlertDialog(
            onDismissRequest = { showModeDialog = false },
            containerColor = CoverCardBg,
            titleContentColor = TextPrimary,
            title = { Text("Reading Mode", fontWeight = FontWeight.SemiBold, fontSize = 18.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ReadingMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    readingMode = mode
                                    showModeDialog = false
                                }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = mode == readingMode,
                                onClick = {
                                    readingMode = mode
                                    showModeDialog = false
                                },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = AccentLavender,
                                    unselectedColor = TextSecondary
                                )
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(mode.label, color = TextPrimary, fontSize = 15.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showModeDialog = false }) {
                    Text("Close", color = AccentLavender)
                }
            }
        )
    }
}

@Composable
private fun VerticalReaderCanvas(
    reader: SeekableCbzReader,
    bitmapCache: PageBitmapCache,
    pageCount: Int,
    initialPage: Int,
    scrubRequest: Pair<Int, Int>?,
    onVisiblePageChanged: (Int) -> Unit,
    onToggleHud: () -> Unit,
    onPageDecodeFailed: () -> Unit
) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialPage.coerceIn(0, pageCount - 1))

    val activePage by remember(pageCount) {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
            if (!listState.canScrollForward && lastVisible == pageCount - 1) {
                pageCount - 1
            } else {
                listState.firstVisibleItemIndex
            }
        }
    }

    // Track user scroll position
    LaunchedEffect(activePage) {
        onVisiblePageChanged(activePage)
    }

    // Respond ONLY to explicit scrubber jumps
    LaunchedEffect(scrubRequest) {
        val target = scrubRequest?.first ?: return@LaunchedEffect
        if (target in 0 until pageCount) {
            listState.scrollToItem(target)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(ReaderCanvas)
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onToggleHud() })
            },
        verticalArrangement = Arrangement.spacedBy(0.dp), // Seamless 0px gap stitching
        contentPadding = PaddingValues(0.dp)
    ) {
        items(count = pageCount, key = { it }) { pageIndex ->
            ReaderPageBitmap(
                reader = reader,
                bitmapCache = bitmapCache,
                pageIndex = pageIndex,
                contentScale = ContentScale.FillWidth,
                fillMaxSize = false,
                onDecodeFailed = onPageDecodeFailed
            )
        }
    }
}

@Composable
private fun PagedReaderCanvas(
    reader: SeekableCbzReader,
    bitmapCache: PageBitmapCache,
    pageCount: Int,
    reverseLayout: Boolean,
    initialPage: Int,
    scrubRequest: Pair<Int, Int>?,
    onPageChanged: (Int) -> Unit,
    onToggleHud: () -> Unit,
    onPageDecodeFailed: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(
        initialPage = initialPage.coerceIn(0, pageCount - 1),
        pageCount = { pageCount }
    )

    LaunchedEffect(pagerState.currentPage) {
        onPageChanged(pagerState.currentPage)
    }

    LaunchedEffect(scrubRequest) {
        val target = scrubRequest?.first ?: return@LaunchedEffect
        if (target in 0 until pageCount) {
            pagerState.scrollToPage(target)
        }
    }

    HorizontalPager(
        state = pagerState,
        reverseLayout = reverseLayout,
        beyondViewportPageCount = 1,
        modifier = Modifier
            .fillMaxSize()
            .background(ReaderCanvas)
            .pointerInput(reverseLayout, pageCount) {
                detectTapGestures { offset ->
                    val width = size.width.toFloat().coerceAtLeast(1f)
                    val xRatio = offset.x / width
                    when {
                        xRatio < 0.30f -> {
                            val delta = if (reverseLayout) +1 else -1
                            val next = (pagerState.currentPage + delta).coerceIn(0, pageCount - 1)
                            scope.launch { pagerState.animateScrollToPage(next) }
                        }
                        xRatio > 0.70f -> {
                            val delta = if (reverseLayout) -1 else +1
                            val next = (pagerState.currentPage + delta).coerceIn(0, pageCount - 1)
                            scope.launch { pagerState.animateScrollToPage(next) }
                        }
                        else -> onToggleHud()
                    }
                }
            }
    ) { pageIndex ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ReaderCanvas),
            contentAlignment = Alignment.Center
        ) {
            ReaderPageBitmap(
                reader = reader,
                bitmapCache = bitmapCache,
                pageIndex = pageIndex,
                contentScale = ContentScale.Fit,
                fillMaxSize = true,
                onDecodeFailed = onPageDecodeFailed
            )
        }
    }
}

@Composable
private fun ReaderPageBitmap(
    reader: SeekableCbzReader,
    bitmapCache: PageBitmapCache,
    pageIndex: Int,
    contentScale: ContentScale,
    fillMaxSize: Boolean,
    onDecodeFailed: () -> Unit
) {
    val bitmap by produceState<Bitmap?>(initialValue = bitmapCache.get(pageIndex), key1 = reader, key2 = pageIndex) {
        val cached = bitmapCache.get(pageIndex)
        if (cached != null && !cached.isRecycled) {
            value = cached
        } else {
            val decoded = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = reader.readPageBytes(pageIndex)
                    bitmapCache.decodeAndPut(pageIndex, bytes)
                }.getOrNull()
            }
            if (decoded == null) {
                onDecodeFailed()
            }
            value = decoded
        }
    }

    val currentBitmap = bitmap
    if (currentBitmap != null && !currentBitmap.isRecycled) {
        val ratio = (currentBitmap.width.toFloat() / currentBitmap.height.coerceAtLeast(1)).coerceAtLeast(0.05f)
        val modifier = if (fillMaxSize) {
            Modifier.fillMaxSize()
        } else {
            Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
        }
        Image(
            bitmap = currentBitmap.asImageBitmap(),
            contentDescription = "Page ${pageIndex + 1}",
            contentScale = contentScale,
            modifier = modifier
        )
    } else {
        Box(
            modifier = if (fillMaxSize) {
                Modifier.fillMaxSize().background(ReaderCanvas)
            } else {
                Modifier.fillMaxWidth().height(420.dp).background(ReaderCanvas)
            },
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                color = AccentLavender.copy(alpha = 0.6f),
                strokeWidth = 2.dp,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
