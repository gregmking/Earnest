package com.gregmking.earnest.feature.player

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalContext
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import com.gregmking.earnest.core.motion.Motion
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.annotation.DrawableRes
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gregmking.earnest.R
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.SegmentGap
import com.gregmking.earnest.core.ui.segmentedColors
import com.gregmking.earnest.playback.SleepArgs
import com.gregmking.earnest.playback.SleepTimer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** "Stops in 23:41" or "Stops after this episode"; null while off. Ticks each second. */
@Composable
internal fun sleepStatus(timer: SleepTimer): String? {
    if (!timer.on) return null
    if (timer.endOfChapter) return stringResource(R.string.chapter_end)
    if (timer.endOfEpisode) return stringResource(R.string.sleep_after_this_episode)
    val now by produceState(System.currentTimeMillis(), timer.endsAt) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val seconds = ((timer.endsAt - now).coerceAtLeast(0) + 999) / 1000
    return stringResource(R.string.sleep_stops_in, "%d:%02d".format(seconds / 60, seconds % 60))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SleepTimerSheet(timer: SleepTimer, hasChapters: Boolean = false, onSet: (Int) -> Unit, onDismiss: () -> Unit) {
    val state = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    fun pick(minutes: Int) {
        haptics.tick()
        onSet(minutes)
        scope.launch { state.hide() }.invokeOnCompletion { onDismiss() }
    }
    val options = listOfNotNull(
        if (hasChapters || timer.endOfChapter) SleepArgs.END_OF_CHAPTER to stringResource(R.string.chapter_end) else null,
        15 to pluralStringResource(R.plurals.minutes, 15, 15),
        30 to pluralStringResource(R.plurals.minutes, 30, 30),
        45 to pluralStringResource(R.plurals.minutes, 45, 45),
        60 to stringResource(R.string.one_hour),
        SleepArgs.END_OF_EPISODE to stringResource(R.string.end_of_episode),
    )
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.belowStatusBar(), sheetState = state) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        ) {
            Text(
                stringResource(R.string.sleep_timer),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            // Announce the actual deadline once per extension. The visual countdown
            // ticks every second and must not interrupt a screen reader at that rate.
            val status = sleepStatus(timer) ?: stringResource(R.string.sleep_timer_summary)
            val announcement = if (timer.endsAt > 0L) {
                stringResource(R.string.sleep_stops_at, DateFormat.getTimeFormat(LocalContext.current).format(timer.endsAt))
            } else status
            val fade = Motion.fade<Float>()
            AnimatedContent(
                targetState = timer.endsAt to status,
                contentKey = { it.first },
                transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
                label = "timer-extension",
                modifier = Modifier.clearAndSetSemantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = announcement
                }.padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 16.dp),
            ) { (_, text) ->
                Text(text, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    color = if (timer.on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (timer.endsAt > 0L) {
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    for (extra in listOf(SleepArgs.EXTEND_FIVE, SleepArgs.EXTEND_FIFTEEN)) {
                        androidx.compose.material3.AssistChip({ haptics.tick(); onSet(extra) }, { Text(stringResource(R.string.extend_timer, -extra)) })
                    }
                }
            }
            options.forEachIndexed { i, (minutes, label) ->
                val isSelected = minutes == SleepArgs.END_OF_CHAPTER && timer.endOfChapter || minutes == SleepArgs.END_OF_EPISODE && timer.endOfEpisode
                SheetRow(
                    label = label,
                    index = i,
                    count = options.size,
                    selected = isSelected,
                ) { pick(minutes) }
            }
            if (timer.on) {
                Spacer(Modifier.height(10.dp))
                SheetRow(
                    label = stringResource(R.string.turn_off_timer),
                    index = 0,
                    count = 1,
                    icon = AppIcons.TimerOff,
                ) { pick(SleepArgs.OFF) }
            }
        }
    }
}

/** A sheet row: an action, which [selected] marks as the one in effect. */
@Composable
private fun SheetRow(
    label: String,
    index: Int,
    count: Int,
    @DrawableRes icon: Int? = null,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val shapes = ListItemDefaults.segmentedShapes(index, count)
    SegmentedListItem(
        onClick = onClick,
        // Each row starts something, so it stays a button; the one in effect looks selected.
        shapes = if (selected) shapes.copy(shape = shapes.selectedShape) else shapes,
        colors = if (selected) {
            segmentedColors(c.primaryContainer).copy(contentColor = c.onPrimaryContainer, trailingContentColor = c.onPrimaryContainer)
        } else {
            segmentedColors(c.surfaceContainerHigh)
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = if (index < count - 1) SegmentGap else 0.dp)
            .semantics {
                role = Role.Button
                if (selected) this.selected = true
            },
        leadingContent = icon?.let { { Icon(painterResource(it), contentDescription = null, tint = c.onSurfaceVariant) } },
        trailingContent = if (selected) { { Icon(painterResource(AppIcons.Check), contentDescription = null) } } else null,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
