package com.blueskk.narro.app.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blueskk.narro.app.R
import com.blueskk.narro.app.domain.model.DocumentSegment
import com.blueskk.narro.app.domain.model.ReadingPosition
import com.blueskk.narro.app.playback.model.PlaybackStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderScreen(
    state: ReaderUiState,
    playbackStatus: PlaybackStatus,
    playbackPosition: ReadingPosition,
    onBack: () -> Unit,
    onPlayPause: () -> Unit,
    canSelectPosition: Boolean,
    onSelectPosition: (ReadingPosition) -> Unit,
    onBookmark: () -> Unit,
    onPreviousSegment: () -> Unit,
    onNextSegment: () -> Unit,
) {
    val document = state.document
    val listState = rememberLazyListState()
    val displayItems = remember(state.segments) { state.segments.flatMap(::displaySentences) }
    var locateRequest by remember { mutableIntStateOf(0) }
    LaunchedEffect(
        state.centerSegmentIndex,
        state.segments,
        playbackPosition.sentenceIndex,
        locateRequest,
    ) {
        val item = displayItems.indexOfFirst {
            playbackPosition.sentenceIndex == it.sentenceIndex
        }.takeIf { it >= 0 } ?: displayItems.indexOfFirst {
            it.segmentIndex == state.centerSegmentIndex
        }
        val targetKey = displayItems.getOrNull(item)?.key
        val layoutInfo = listState.layoutInfo
        val visibleItems = layoutInfo.visibleItemsInfo.map {
            ReadingItemViewport(
                key = it.key,
                offset = it.offset,
                size = it.size,
            )
        }
        if (targetKey != null && shouldScrollToReadingItem(
                targetKey = targetKey,
                visibleItems = visibleItems,
                viewportStartOffset = layoutInfo.viewportStartOffset,
                viewportEndOffset = layoutInfo.viewportEndOffset,
            )
        ) {
            listState.scrollToItem(item)
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(document?.displayName ?: stringResource(R.string.reader_title), maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = onBookmark, enabled = document != null) {
                        Icon(Icons.Default.BookmarkAdd, stringResource(R.string.add_bookmark))
                    }
                },
            )
        },
        bottomBar = {
            ReaderControls(
                canGoPrevious = state.centerSegmentIndex > 0,
                canGoNext = state.centerSegmentIndex < ((document?.totalSegmentCount ?: 1) - 1),
                playing = playbackStatus == PlaybackStatus.PLAYING,
                progress = document?.let {
                    (playbackPosition.sentenceIndex.toFloat() / it.totalSentenceCount.coerceAtLeast(1)).coerceIn(0f, 1f)
                } ?: 0f,
                onPlayPause = onPlayPause,
                onPrevious = onPreviousSegment,
                onNext = onNextSegment,
            )
        },
    ) { padding ->
        if (state.loading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            Box(Modifier.fillMaxSize().padding(padding)) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .widthIn(max = 720.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.Top,
                ) {
                    items(displayItems, key = DisplaySentence::key) { item ->
                        Text(
                            text = if (item.sentenceIndex == playbackPosition.sentenceIndex) {
                                buildAnnotatedString {
                                    append(item.text)
                                    addStyle(
                                        SpanStyle(background = Color(0x66FFE082)),
                                        0,
                                        item.text.length,
                                    )
                                }
                            } else {
                                AnnotatedString(item.text)
                            },
                            modifier = if (canSelectPosition) {
                                Modifier.pointerInput(item.key) {
                                    detectTapGestures(
                                        onDoubleTap = {
                                            onSelectPosition(item.position)
                                        },
                                    )
                                }
                            } else {
                                Modifier
                            },
                            fontSize = 19.sp,
                            lineHeight = 30.sp,
                        )
                    }
                }
                SmallFloatingActionButton(
                    onClick = { locateRequest++ },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                ) {
                    Icon(
                        Icons.Default.MyLocation,
                        stringResource(R.string.current_reading_position),
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderControls(
    canGoPrevious: Boolean,
    canGoNext: Boolean,
    playing: Boolean,
    progress: Float,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    Surface(shadowElevation = 8.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onPrevious, enabled = canGoPrevious) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.back))
                }
                FilledIconButton(onClick = onPlayPause, modifier = Modifier.size(56.dp)) {
                    Icon(
                        if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        stringResource(if (playing) R.string.pause else R.string.play),
                    )
                }
                IconButton(onClick = onNext, enabled = canGoNext) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.reader_title))
                }
            }
        }
    }
}

internal data class DisplaySentence(
    val segmentIndex: Int,
    val sentenceIndex: Int,
    val characterOffset: Long,
    val text: String,
) {
    val key: String
        get() = "$segmentIndex:$sentenceIndex"

    val position: ReadingPosition
        get() = ReadingPosition(sentenceIndex, characterOffset)
}

internal data class ReadingItemViewport(
    val key: Any,
    val offset: Int,
    val size: Int,
)

internal fun shouldScrollToReadingItem(
    targetKey: String,
    visibleItems: Collection<ReadingItemViewport>,
    viewportStartOffset: Int,
    viewportEndOffset: Int,
): Boolean {
    val target = visibleItems.firstOrNull { it.key == targetKey } ?: return true
    val targetEndOffset = target.offset + target.size
    return target.offset < viewportStartOffset || targetEndOffset > viewportEndOffset
}

internal fun displaySentences(segment: DocumentSegment): List<DisplaySentence> =
    com.blueskk.narro.app.domain.text.indexedSentences(segment).map {
        DisplaySentence(segment.index, it.index, it.startCharacterOffset, it.text)
    }
