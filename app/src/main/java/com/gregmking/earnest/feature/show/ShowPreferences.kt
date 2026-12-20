package com.gregmking.earnest.feature.show

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gregmking.earnest.R
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.ui.CheckSwitch
import com.gregmking.earnest.core.ui.segmentShape
import com.gregmking.earnest.data.db.ShowEntity
import androidx.compose.ui.platform.LocalConfiguration
import java.text.NumberFormat

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ShowPreferences(
    show: ShowEntity, globalAuto: Boolean, notify: (Boolean) -> Unit, auto: (Boolean?) -> Unit,
    speed: (Float?) -> Unit, skip: (Boolean, Int) -> Unit, onDismiss: () -> Unit,
) {
    val haptics = rememberHaptics()
    val default = stringResource(R.string.use_default)
    val speeds = listOf(null, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)
    val lengths = listOf(0, 10, 15, 30, 45, 60, 90, 120)
    val formatter = NumberFormat.getNumberInstance(LocalConfiguration.current.locales[0])
    val options = listOf(null, true, false)
    val on = stringResource(R.string.show_on)
    val off = stringResource(R.string.show_off)
    val choices = listOf(
        listOf(stringResource(R.string.default_value, if (globalAuto) on else off), on, off),
        speeds.map { if (it == null) default else stringResource(R.string.speed_value, formatter.format(it)) },
        lengths.map { if (it == 0) off else stringResource(R.string.seconds_value, it) },
    )
    val labels = listOf(R.string.auto_download, R.string.playback_speed, R.string.skip_intro, R.string.skip_outro)
    val values = listOf(options.indexOf(show.autoDownload), speeds.indexOf(show.speedOverride),
        lengths.indexOf(show.introSeconds), lengths.indexOf(show.outroSeconds))
    var picker by rememberSaveable(show.id) { mutableIntStateOf(-1) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text(stringResource(R.string.show_prefs), Modifier.padding(12.dp).semantics { heading() },
                style = MaterialTheme.typography.titleLarge)
            if (show.followed) {
                Surface(shape = segmentShape(0, 5), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Row(Modifier.fillMaxWidth().toggleable(show.notifyNew, role = Role.Switch, onValueChange = notify)
                        .padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.notifications_off), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        CheckSwitch(show.notifyNew, null)
                    }
                }
            }
            val start = if (show.followed) 0 else 1
            for (i in start..3) {
                Spacer(Modifier.height(2.dp))
                Surface(onClick = { picker = i }, shape = segmentShape(if (show.followed) i + 1 else i - 1, if (show.followed) 5 else 3),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(stringResource(labels[i]), style = MaterialTheme.typography.titleMedium)
                        val value = choices[minOf(i, 2)].getOrNull(values[i]) ?: default
                        Text(value, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                        if (i == 0 && show.autoDownloadPaused) Text(stringResource(R.string.show_auto_download_paused))
                    }
                }
            }
        }
        if (picker >= 0) {
            val i = picker
            AlertDialog(onDismissRequest = { picker = -1 }, title = { Text(stringResource(labels[i])) },
                confirmButton = { TextButton({ picker = -1 }) { Text(stringResource(R.string.cancel)) } },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                        choices[minOf(i, 2)].forEachIndexed { index, label ->
                            val selected = index == values[i]
                            Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = {
                                if (!selected || (i == 0 && show.autoDownloadPaused)) {
                                    when (i) {
                                        0 -> { haptics.toggle(options[index] ?: globalAuto); auto(options[index]) }
                                        1 -> { haptics.tick(); speed(speeds[index]) }
                                        else -> { haptics.tick(); skip(i == 2, lengths[index]) }
                                    }
                                }
                                picker = -1
                            }).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected, onClick = null)
                                Text(label, Modifier.padding(start = 16.dp))
                            }
                        }
                    }
                })
        }
    }
}
