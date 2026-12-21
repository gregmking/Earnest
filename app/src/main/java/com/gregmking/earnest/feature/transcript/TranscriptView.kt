package com.gregmking.earnest.feature.transcript

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Surface
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.IconButton
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.material3.FilledTonalButton
import android.os.SystemClock
import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.combinedClickable
import com.gregmking.earnest.feature.episodes.shareIntent
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gregmking.earnest.R
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.motion.Motion
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.clockTime
import com.gregmking.earnest.core.ui.highlight
import com.gregmking.earnest.core.ui.queryWords
import com.gregmking.earnest.data.ads.AdBreak
import com.gregmking.earnest.data.db.TranscriptEntity
import com.gregmking.earnest.data.db.TranscriptLineEntity
import com.gregmking.earnest.transcription.TranscriptionStatus
import com.gregmking.earnest.transcription.TranscriptionWorker
import java.text.NumberFormat

/**
 * An episode's transcript, shown the way Refrain shows lyrics. Timed transcripts follow the
 * episode: the line being said is bright, the rest dimmed, and the list keeps it a third of the way
 * down. Scrolling by hand pauses that for a few seconds; tapping a line goes there. Untimed
 * transcripts are plain text. [clearTop] is how far down buttons sit over the view.
 *
 * [positionMs] is null when the episode isn't the one playing: nothing is lit then, and a tap
 * plays from that line. With no transcript, [onTranscribe] transcribes the episode on the phone.
 */
@Composable
fun TranscriptView(
    state: TranscriptState,
    positionMs: (() -> Long)?,
    onSeek: (Long) -> Unit,
    onRetry: () -> Unit,
    onTranscribe: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    clearTop: Dp = 0.dp,
    /** Ad breaks: their lines are marked, so you can see what Skip ad would skip. */
    ads: List<AdBreak> = emptyList(),
    episode: com.gregmking.earnest.data.db.EpisodeWithShow? = null,
    searchOpen: Boolean = false,
    onCloseSearch: () -> Unit = {},
) {
    when (state) {
        TranscriptState.Loading -> Centered(modifier) { Message(loading = true) }
        TranscriptState.Offline -> Centered(modifier) { Message(R.string.transcript_offline, R.string.transcript_offline_detail, onRetry) }
        is TranscriptState.Failed -> Centered(modifier) {
            Message(R.string.transcript_failed, R.string.transcript_failed_detail, onRetry) { TranscribeButton(state.modelDownloadBytes, state.lastRun, onTranscribe) }
        }
        is TranscriptState.None -> Centered(modifier) {
            Message(R.string.transcript_none, R.string.transcribe_detail) { TranscribeButton(state.modelDownloadBytes, state.lastRun, onTranscribe) }
        }
        is TranscriptState.Transcribing -> Centered(modifier) { Progress(state.status, onStop, Modifier.padding(horizontal = 32.dp)) }
        is TranscriptState.Ready -> Column(modifier) {
            val t = state.transcript
            // Still being transcribed: how far along, above the lines so far rather than over them.
            state.running?.let { Progress(it, onStop, Modifier.padding(top = clearTop + 4.dp, start = 24.dp, end = 24.dp)) }
            val context = LocalContext.current
            val focus = LocalFocusManager.current
            val searchField = rememberTextFieldState()
            val searchFocus = remember { FocusRequester() }
            LaunchedEffect(t.transcript.episodeId) { searchField.clearText() }
            LaunchedEffect(searchOpen) {
                if (searchOpen) searchFocus.requestFocus()
                else {
                    searchField.clearText()
                    focus.clearFocus()
                }
            }
            val query = if (searchOpen) searchField.text.toString() else ""
            var quote by remember(t.transcript.episodeId) { mutableStateOf<TranscriptLineEntity?>(null) }
            val share: (TranscriptLineEntity) -> Unit = { quote = it }
            quote?.let { line ->
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { quote = null },
                    title = { Text(stringResource(R.string.share_quote)) },
                    text = { Text(line.text, maxLines = 8, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                    confirmButton = {
                        TextButton(enabled = episode?.episode?.id == t.transcript.episodeId, onClick = {
                            episode?.let { context.startActivity(shareIntent(it, line.startMs, line.text)) }
                            quote = null
                        }) { Text(stringResource(R.string.share)) }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            val clip = android.content.ClipData.newPlainText(null, line.text)
                            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(clip)
                            quote = null
                        }) { Text(stringResource(R.string.copy_quote)) }
                    },
                )
            }
            AnimatedVisibility(
                visible = searchOpen,
                enter = expandVertically(Motion.surface()) + fadeIn(Motion.fade()),
                exit = shrinkVertically(Motion.surface()) + fadeOut(Motion.fade()),
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)
                        .padding(top = if (state.running == null) clearTop else 0.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(painterResource(AppIcons.Search), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        val onSurface = MaterialTheme.colorScheme.onSurface
                        BasicTextField(
                            state = searchField,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.weight(1f).focusRequester(searchFocus),
                            decorator = { inner ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (searchField.text.isEmpty()) {
                                        Text(
                                            stringResource(R.string.transcript_search),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    inner()
                                }
                            },
                        )
                        IconButton(onClick = {
                            if (searchField.text.isNotEmpty()) searchField.clearText() else onCloseSearch()
                        }) {
                            Icon(painterResource(AppIcons.Close), stringResource(R.string.clear))
                        }
                    }
                }
            }
            val lines = remember(query, t.lines) {
                if (query.isBlank()) t.lines else t.lines.filter { it.text.contains(query.trim(), true) }
            }
            val words = remember(query) { queryWords(query) }
            // Keep the reading position separate from the result list. A new query starts
            // at the first match without creating a saved-state bucket per keystroke.
            val reading = rememberSaveable(t.transcript.episodeId, saver = LazyListState.Saver) {
                val initial = if (t.transcript.timed && positionMs != null) {
                    val starts = LongArray(t.lines.size) { t.lines[it].startMs ?: 0L }
                    activeIndex(starts, positionMs() + LEAD_MS).coerceAtLeast(0)
                } else 0
                LazyListState(firstVisibleItemIndex = initial)
            }
            val results = rememberSaveable(t.transcript.episodeId, query, saver = LazyListState.Saver) { LazyListState() }
            val list = if (query.isBlank()) reading else results
            androidx.compose.runtime.key(t.transcript.episodeId, query.isBlank()) {
                if (lines.isEmpty()) Text(stringResource(R.string.no_matches), Modifier.padding(24.dp))
                else if (t.transcript.timed) TimedLines(list, lines, t.transcript, positionMs.takeIf { query.isBlank() },
                    onSeek, 0.dp, Modifier.weight(1f).fillMaxWidth(), ads, share, words)
                else PlainLines(list, lines, t.transcript, 0.dp, Modifier.weight(1f).fillMaxWidth(), share, words)
            }
        }
    }
}

@Composable
private fun Centered(modifier: Modifier, content: @Composable () -> Unit) =
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }

/** Asks before transcribing downloads anything over mobile data. */
@Composable
fun MeteredTranscribeDialog(vm: TranscriptViewModel) {
    val ask by vm.askMetered.collectAsStateWithLifecycle()
    if (ask) androidx.compose.material3.AlertDialog(
        onDismissRequest = vm::dismissMetered,
        title = { Text(stringResource(R.string.metered_transcribe)) },
        text = { Text(stringResource(R.string.metered_transcribe_detail)) },
        confirmButton = { TextButton(onClick = { vm.transcribe(anyway = true) }) { Text(stringResource(R.string.transcribe)) } },
        dismissButton = { TextButton(onClick = vm::dismissMetered) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Transcribe, with what it will download the first time and why the last try failed. */
@Composable
private fun TranscribeButton(modelDownloadBytes: Long?, lastRun: TranscriptionStatus.Failed?, onTranscribe: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { haptics.press(); onTranscribe() }, shapes = ButtonDefaults.shapes(), modifier = Modifier.padding(top = 8.dp)) {
            Icon(painterResource(AppIcons.Transcribe), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.transcribe))
        }
        val note = when {
            lastRun != null -> stringResource(if (lastRun.network) R.string.transcribe_failed_network else R.string.transcribe_failed)
            modelDownloadBytes != null -> stringResource(R.string.transcribe_first_time, Formatter.formatShortFileSize(context, modelDownloadBytes))
            else -> null
        }
        if (note != null) Text(
            note,
            style = MaterialTheme.typography.bodySmall,
            color = if (lastRun != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** How transcribing is going: what it's doing, a wavy bar, and Stop. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Progress(status: TranscriptionStatus.Running, onStop: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Unpacking has no measure of how far along it is.
        val measured = status.stage != TranscriptionWorker.Stage.Unpack
        val label = stringResource(status.stage.label)
        Text(
            if (measured) stringResource(R.string.transcribing_progress, label, NumberFormat.getPercentInstance().format(status.fraction)) else label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val shown by animateFloatAsState(status.fraction, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "transcribe-progress")
        if (measured) LinearWavyProgressIndicator(progress = { shown }, modifier = Modifier.fillMaxWidth())
        else LinearWavyProgressIndicator(Modifier.fillMaxWidth())
        TextButton(onClick = onStop) { Text(stringResource(R.string.stop)) }
    }
}

@Composable
private fun TimedLines(
    list: LazyListState,
    lines: List<TranscriptLineEntity>,
    transcript: TranscriptEntity,
    positionMs: (() -> Long)?,
    onSeek: (Long) -> Unit,
    clearTop: Dp,
    modifier: Modifier,
    ads: List<AdBreak>,
    share: (TranscriptLineEntity) -> Unit,
    words: List<String>,
) {
    val starts = remember(lines) { LongArray(lines.size) { lines[it].startMs ?: 0L } }
    fun activeAt(ms: Long?) = if (ms == null) -1 else activeIndex(starts, ms + LEAD_MS)
    val haptics = rememberHaptics()
    val active by remember(starts, positionMs) { derivedStateOf { activeAt(positionMs?.invoke()) } }
    val dragged by list.interactionSource.collectIsDraggedAsState()
    val scope = rememberCoroutineScope()
    var touchedAt by rememberSaveable { mutableLongStateOf(0L) }
    val away by remember(list, active) {
        derivedStateOf { active >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == active } }
    }
    var placed by remember(transcript.episodeId) { mutableStateOf(false) }
    LaunchedEffect(dragged) {
        if (dragged) touchedAt = Long.MAX_VALUE
        else if (touchedAt == Long.MAX_VALUE) touchedAt = SystemClock.uptimeMillis()
    }
    LaunchedEffect(active) {
        when {
            active < 0 -> {}
            !placed -> placed = true
            SystemClock.uptimeMillis() - touchedAt > HAND_SCROLL_PAUSE_MS -> {
                touchedAt = 0L
                list.animateScrollToItem(active)
            }
        }
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    BoxWithConstraints(modifier) {
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(
                start = 24.dp, end = 24.dp, top = maxOf(maxHeight * 0.3f, clearTop + maxHeight * FADE), bottom = maxHeight * 0.6f,
            ),
            modifier = Modifier.fillMaxSize().fadingEdges(clearTop),
        ) {
            itemsIndexed(lines, key = { _, l -> l.position }) { i, line ->
                // With nothing playing, every line reads at full strength.
                val lit = active < 0 || i == active
                val scale = animateFloatAsState(if (lit) 1f else INACTIVE_SCALE, Motion.component(), label = "transcript-scale")
                Column(
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            scaleX = scale.value
                            scaleY = scale.value
                            transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 0.5f)
                        }
                        .clip(RoundedCornerShape(12.dp))
                        .combinedClickable(onLongClickLabel = stringResource(R.string.share_quote), onLongClick = { share(line) }) { haptics.press(); line.startMs?.let(onSeek) }
                        .padding(vertical = 8.dp),
                ) {
                    val ad = adAt(ads, line)
                    if (ad != null && ad != lines.getOrNull(i - 1)?.let { adAt(ads, it) }) AdLabel(ad)
                    if (line.speaker != null && line.speaker != lines.getOrNull(i - 1)?.speaker) Speaker(line.speaker)
                    val color = if (!lit || ad != null) MaterialTheme.colorScheme.onSurfaceVariant else LocalContentColor.current
                    if (words.isNotEmpty()) line.startMs?.let { Text(clockTime(it), style = MaterialTheme.typography.labelMedium) }
                    Text(highlight(line.text, words, MaterialTheme.colorScheme.primary), style = lineStyle(), color = color)
                }
            }
            item { Source(transcript, Modifier.padding(top = 24.dp)) }
        }
        if (active >= 0 && (away || touchedAt != 0L) && !dragged) {
            FilledTonalButton(
                onClick = {
                    haptics.tick()
                    touchedAt = 0L
                    scope.launch { list.animateScrollToItem(active) }
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) { Text(stringResource(R.string.back_to_live)) }
        }
    }
}

@Composable
private fun PlainLines(list: LazyListState, lines: List<TranscriptLineEntity>, transcript: TranscriptEntity, clearTop: Dp, modifier: Modifier, share: (TranscriptLineEntity) -> Unit, words: List<String>) {
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = clearTop + 48.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxSize().fadingEdges(clearTop),
    ) {
        item {
            Text(
                stringResource(R.string.transcript_not_timed),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        itemsIndexed(lines, key = { _, l -> l.position }) { i, line ->
            Column(Modifier.combinedClickable(onLongClick = { share(line) }, onClickLabel = stringResource(R.string.share_quote)) { share(line) }) {
                if (line.speaker != null && line.speaker != lines.getOrNull(i - 1)?.speaker) Speaker(line.speaker)
                Text(highlight(line.text, words, MaterialTheme.colorScheme.primary), style = lineStyle().copy(fontWeight = FontWeight.Medium))
            }
        }
        item { Source(transcript, Modifier.padding(top = 12.dp)) }
    }
}

private fun adAt(ads: List<AdBreak>, line: TranscriptLineEntity) = line.startMs?.let { at -> ads.firstOrNull { at in it } }

/** Marks where an ad break starts, and how long it runs. */
@Composable
private fun AdLabel(ad: AdBreak) = Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
    modifier = Modifier.padding(bottom = 4.dp),
) {
    val color = MaterialTheme.colorScheme.tertiary
    Icon(painterResource(AppIcons.AdOff), contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
    Text(stringResource(R.string.ad_label, clockTime(ad.lengthMs)), style = MaterialTheme.typography.labelLarge, color = color)
}

@Composable
private fun Speaker(name: String) = Text(
    name,
    style = MaterialTheme.typography.labelLarge,
    color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(bottom = 2.dp),
)

/** Where the transcript came from, under its last line. */
@Composable
private fun Source(transcript: TranscriptEntity, modifier: Modifier) = Text(
    stringResource(if (transcript.source == TranscriptEntity.SOURCE_DEVICE) R.string.transcript_from_device else R.string.transcript_from_show),
    style = MaterialTheme.typography.labelMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = modifier,
)

/** A message in place of a transcript, with Try again when there's something to retry. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Message(
    @StringRes title: Int = 0,
    @StringRes detail: Int = 0,
    onRetry: (() -> Unit)? = null,
    loading: Boolean = false,
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit = {},
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (loading) {
            LoadingIndicator()
            return@Column
        }
        Icon(
            painterResource(AppIcons.Transcript),
            contentDescription = null,
            tint = LocalContentColor.current.copy(alpha = 0.6f),
            modifier = Modifier.size(32.dp).padding(bottom = 4.dp),
        )
        Text(stringResource(title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        if (detail != 0) Text(stringResource(detail), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (onRetry != null) TextButton(onClick = onRetry) { Text(stringResource(R.string.try_again)) }
        action()
    }
}

/** The line being said at [positionMs]: the last one that has started, or -1 before the first. */
internal fun activeIndex(starts: LongArray, positionMs: Long): Int {
    var low = 0
    var high = starts.size - 1
    var found = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (starts[mid] <= positionMs) { found = mid; low = mid + 1 } else high = mid - 1
    }
    return found
}

/** Lines fade out at the top and bottom instead of being cut off; nothing shows in the top [clearTop]. */
private fun Modifier.fadingEdges(clearTop: Dp) = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        if (size.height <= 0f) return@drawWithContent
        val clear = (clearTop.toPx() / size.height).coerceIn(0f, 1f - 2 * FADE)
        drawRect(
            Brush.verticalGradient(
                0f to Color.Transparent, clear to Color.Transparent, clear + FADE to Color.Black,
                1f - FADE to Color.Black, 1f to Color.Transparent,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

/** How much of the area's height each fading edge takes. */
private const val FADE = 0.1f

@Composable
private fun lineStyle() = MaterialTheme.typography.titleLarge.copy(
    fontSize = 22.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.1).sp,
)

/** Lines light up a moment early, so they land with the words rather than after them. */
private const val LEAD_MS = 150L
private const val HAND_SCROLL_PAUSE_MS = 3_000L
private const val INACTIVE_SCALE = 0.97f
