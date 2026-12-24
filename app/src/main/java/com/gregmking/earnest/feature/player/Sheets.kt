package com.gregmking.earnest.feature.player

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.gregmking.earnest.R
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.CheckSwitch
import com.gregmking.earnest.core.ui.SegmentGap
import com.gregmking.earnest.core.ui.clockTime
import com.gregmking.earnest.core.ui.segmentedColors
import com.gregmking.earnest.data.db.ChapterEntity
import com.gregmking.earnest.feature.episodes.ChapterRow
import kotlin.math.roundToInt

private const val MIN_SPEED = 0.5f
private const val MAX_SPEED = 3f
private val Presets = listOf(0.8f, 1f, 1.2f, 1.5f, 1.8f, 2f)

/**
 * Playback speed and audio enhancements: common speeds in a connected group, a slider with Slower
 * and Faster for anything between, Trim silence, and Enhance dialogue.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeedSheet(
    speed: Float,
    trimSilence: Boolean,
    onSpeed: (Float) -> Unit,
    onTrimSilence: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    enhanceDialogue: Boolean = false,
    onEnhanceDialogue: (Boolean) -> Unit = {},
) {
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.belowStatusBar(), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        SpeedControls(speed, trimSilence, onSpeed, onTrimSilence, enhanceDialogue, onEnhanceDialogue)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SpeedControls(
    speed: Float,
    trimSilence: Boolean,
    onSpeed: (Float) -> Unit,
    onTrimSilence: (Boolean) -> Unit,
    enhanceDialogue: Boolean = false,
    onEnhanceDialogue: (Boolean) -> Unit = {},
) {
    val haptics = rememberHaptics()
    var shown by remember { mutableFloatStateOf(speed) }
    fun set(value: Float) {
        shown = ((value * 20).roundToInt() / 20f).coerceIn(MIN_SPEED, MAX_SPEED)
        onSpeed(shown)
    }
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.playback_speed), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
            TextButton(onClick = { haptics.press(); set(1f) }, enabled = shown != 1f) { Text(stringResource(R.string.reset)) }
        }
        Text(
            stringResource(R.string.speed_value, formatSpeed(shown)),
            style = MaterialTheme.typography.displayLarge,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StepButton(AppIcons.Remove, R.string.slower, enabled = shown > MIN_SPEED) { haptics.tick(); set(shown - 0.1f) }
            val label = stringResource(R.string.playback_speed)
            Slider(
                value = shown,
                onValueChange = {
                    // Steps of 0.05, ticking as it passes each tenth.
                    val stepped = (it * 20).roundToInt() / 20f
                    if ((stepped * 10).roundToInt() != (shown * 10).roundToInt()) haptics.scrubTick()
                    shown = stepped
                },
                onValueChangeFinished = { onSpeed(shown) },
                valueRange = MIN_SPEED..MAX_SPEED,
                modifier = Modifier.weight(1f).semantics { contentDescription = label },
            )
            StepButton(AppIcons.Add, R.string.faster, enabled = shown < MAX_SPEED) { haptics.tick(); set(shown + 0.1f) }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            Presets.forEachIndexed { i, preset ->
                ToggleButton(
                    checked = kotlin.math.abs(shown - preset) < 0.01f,
                    onCheckedChange = { haptics.tick(); set(preset) },
                    shapes = when (i) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        Presets.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                    colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(formatSpeed(preset), maxLines = 1)
                }
            }
        }
        SegmentedListItem(
            onClick = { haptics.toggle(!trimSilence); onTrimSilence(!trimSilence) },
            shapes = ListItemDefaults.segmentedShapes(0, 2),
            colors = segmentedColors(MaterialTheme.colorScheme.surfaceContainerHigh),
            leadingContent = { Icon(painterResource(AppIcons.TrimSilence), contentDescription = null) },
            supportingContent = { Text(stringResource(R.string.trim_silence_summary)) },
            trailingContent = { CheckSwitch(checked = trimSilence, onCheckedChange = null) },
            modifier = Modifier.padding(top = 24.dp, bottom = SegmentGap).semantics {
                role = Role.Switch
                toggleableState = ToggleableState(trimSilence)
            },
        ) {
            Text(stringResource(R.string.trim_silence), style = MaterialTheme.typography.titleMedium)
        }
        SegmentedListItem(
            onClick = { haptics.toggle(!enhanceDialogue); onEnhanceDialogue(!enhanceDialogue) },
            shapes = ListItemDefaults.segmentedShapes(1, 2),
            colors = segmentedColors(MaterialTheme.colorScheme.surfaceContainerHigh),
            leadingContent = { Icon(painterResource(AppIcons.EnhanceDialogue), contentDescription = null) },
            supportingContent = { Text(stringResource(R.string.enhance_dialogue_summary)) },
            trailingContent = { CheckSwitch(checked = enhanceDialogue, onCheckedChange = null) },
            modifier = Modifier.semantics {
                role = Role.Switch
                toggleableState = ToggleableState(enhanceDialogue)
            },
        ) {
            Text(stringResource(R.string.enhance_dialogue), style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Slower or Faster, beside the slider. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StepButton(@DrawableRes icon: Int, @StringRes label: Int, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, shapes = IconButtonDefaults.shapes(), enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(painterResource(icon), contentDescription = stringResource(label))
    }
}

/**
 * Keeps a sheet below the status bar. Left to itself, a sheet makes room for the status bar inside, more
 * the further up it is, so it grows as it opens. When that takes it to the full height of the screen, its
 * opening animation never ends, and until it does the sheet takes every touch: the list doesn't scroll to
 * its end and taps do nothing.
 */
internal fun Modifier.belowStatusBar(): Modifier = statusBarsPadding()

/** The episode's chapters; the one playing is marked, and tapping one plays from there. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChaptersSheet(
    chapters: List<ChapterEntity>,
    positionMs: Long,
    durationMs: Long,
    playing: Boolean,
    onChapter: (ChapterEntity) -> Unit,
    onDismiss: () -> Unit,
    fallbackArtUrl: String? = null,
) {
    val haptics = rememberHaptics()
    val current = chapters.indexOfLast { it.startMs <= positionMs }
    val hasArtwork = remember(chapters) { chapters.any { !it.imageUrl.isNullOrBlank() } }
    val autoGenerated = chapters.firstOrNull()?.source == ChapterEntity.CHAPTERS_MODEL
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (current - 1).coerceAtLeast(0))
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.belowStatusBar(), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.chapters),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                // Where the episode is now, so chapter start times can be compared without closing the sheet.
                PlaybackTime(positionMs, durationMs)
            }
            if (autoGenerated) {
                Text(
                    stringResource(R.string.chapters_auto_generated),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        LazyColumn(state = listState, modifier = Modifier.padding(horizontal = 12.dp)) {
            itemsIndexed(chapters, key = { _, c -> c.startMs }) { i, chapter ->
                ChapterRow(
                    chapter, i, chapters.size,
                    current = i == current,
                    playing = playing,
                    container = MaterialTheme.colorScheme.surfaceContainerHigh,
                    onClick = { haptics.press(); onChapter(chapter) },
                    showArtwork = hasArtwork,
                    fallbackArtUrl = fallbackArtUrl,
                    progress = if (i == current) chapterProgress(chapter.startMs, chapters.getOrNull(i + 1)?.startMs ?: durationMs, positionMs) else null,
                )
            }
        }
    }
}

/** How far [positionMs] is from [startMs] to [endMs], or null when the chapter's end isn't known. */
private fun chapterProgress(startMs: Long, endMs: Long, positionMs: Long): (() -> Float)? {
    if (endMs <= startMs) return null
    val fraction = ((positionMs - startMs).toFloat() / (endMs - startMs)).coerceIn(0f, 1f)
    return { fraction }
}

/** The running time, with the episode's length after it when known: "12:08 / 52:16". */
@Composable
private fun PlaybackTime(positionMs: Long, durationMs: Long) {
    val c = MaterialTheme.colorScheme
    val position = clockTime(positionMs)
    val duration = durationMs.takeIf { it > 0 }?.let(::clockTime)
    val description = duration?.let { stringResource(R.string.position_of_duration, position, it) } ?: position
    Text(
        buildAnnotatedString {
            append(position)
            if (duration != null) withStyle(SpanStyle(color = c.onSurfaceVariant)) { append(" / $duration") }
        },
        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
        color = c.onSurface,
        modifier = Modifier.padding(start = 16.dp).semantics { contentDescription = description },
    )
}
