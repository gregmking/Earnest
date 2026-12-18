package com.gregmking.earnest.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gregmking.earnest.R
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.SegmentGap
import com.gregmking.earnest.core.ui.clockTime
import com.gregmking.earnest.core.ui.segmentedColors
import com.gregmking.earnest.data.db.ChapterEntity
import kotlin.math.roundToInt

private val Presets = listOf(0.8f, 1f, 1.2f, 1.5f, 2f)

/** Playback speed: common speeds in a connected group, a slider for anything between, and Trim silence. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SpeedSheet(speed: Float, trimSilence: Boolean, onSpeed: (Float) -> Unit, onTrimSilence: (Boolean) -> Unit, onDismiss: () -> Unit) {
    val haptics = rememberHaptics()
    var shown by remember { mutableFloatStateOf(speed) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            Text(
                stringResource(R.string.speed_value, formatSpeed(shown)),
                style = MaterialTheme.typography.displaySmall,
                modifier = Modifier.align(Alignment.CenterHorizontally).semantics { heading() },
            )
            Slider(
                value = shown,
                onValueChange = {
                    // Steps of 0.05, ticking as it passes each tenth.
                    val stepped = (it * 20).roundToInt() / 20f
                    if ((stepped * 10).roundToInt() != (shown * 10).roundToInt()) haptics.scrubTick()
                    shown = stepped
                },
                onValueChangeFinished = { onSpeed(shown) },
                valueRange = 0.5f..3f,
                modifier = Modifier.padding(top = 16.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                Presets.forEachIndexed { i, preset ->
                    ToggleButton(
                        checked = kotlin.math.abs(shown - preset) < 0.01f,
                        onCheckedChange = { haptics.tick(); shown = preset; onSpeed(preset) },
                        shapes = when (i) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            Presets.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(formatSpeed(preset), maxLines = 1)
                    }
                }
            }
            SegmentedListItem(
                onClick = { haptics.toggle(!trimSilence); onTrimSilence(!trimSilence) },
                shapes = ListItemDefaults.segmentedShapes(0, 1),
                colors = segmentedColors(MaterialTheme.colorScheme.surfaceContainerHigh),
                leadingContent = { Icon(painterResource(AppIcons.TrimSilence), contentDescription = null) },
                supportingContent = { Text(stringResource(R.string.trim_silence_summary)) },
                trailingContent = { Switch(checked = trimSilence, onCheckedChange = null) },
                modifier = Modifier.padding(top = 24.dp),
            ) {
                Text(stringResource(R.string.trim_silence), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** The episode's chapters; the one playing is marked, and tapping one plays from there. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChaptersSheet(chapters: List<ChapterEntity>, positionMs: Long, onChapter: (ChapterEntity) -> Unit, onDismiss: () -> Unit) {
    val haptics = rememberHaptics()
    val current = chapters.indexOfLast { it.startMs <= positionMs }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (current - 1).coerceAtLeast(0))
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Text(
            stringResource(R.string.chapters),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 24.dp, bottom = 12.dp).semantics { heading() },
        )
        LazyColumn(state = listState, modifier = Modifier.padding(horizontal = 12.dp)) {
            itemsIndexed(chapters, key = { _, c -> c.startMs }) { i, chapter ->
                val playing = i == current
                SegmentedListItem(
                    onClick = { haptics.press(); onChapter(chapter) },
                    shapes = ListItemDefaults.segmentedShapes(i, chapters.size),
                    colors = segmentedColors(if (playing) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh),
                    leadingContent = { Text(clockTime(chapter.startMs), style = MaterialTheme.typography.labelLarge) },
                    modifier = Modifier.padding(bottom = SegmentGap),
                ) {
                    Text(chapter.title, style = MaterialTheme.typography.titleMedium, color = if (playing) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}
