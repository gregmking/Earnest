package com.gregmking.earnest.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gregmking.earnest.R
import com.gregmking.earnest.core.ui.LocalSnackbarHostState
import com.gregmking.earnest.core.ui.formatNumber
import com.gregmking.earnest.data.backup.BackupFile

@Stable
class BackupActions(val busy: Boolean, val export: () -> Unit, val restore: () -> Unit)

@Composable
fun rememberBackupActions(vm: BackupViewModel = hiltViewModel()): BackupActions {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    val resources = LocalResources.current
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BackupFile.MIME)) { uri -> uri?.let(vm::export) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::restore) }
    LaunchedEffect(vm) {
        vm.eventFlow.collect { event ->
            val message = when (event) {
                is BackupEvent.Exported -> {
                    val parts = buildList {
                        if (event.contents.shows.isNotEmpty()) add(resources.getQuantityString(R.plurals.show_count, event.contents.shows.size, formatNumber(event.contents.shows.size)))
                        if (event.contents.episodes.isNotEmpty()) add(resources.getQuantityString(R.plurals.episode_count, event.contents.episodes.size, formatNumber(event.contents.episodes.size)))
                    }
                    if (parts.isEmpty()) resources.getString(R.string.backed_up_settings)
                    else resources.getString(R.string.backed_up, parts.joinToString(" · "))
                }
                BackupEvent.ExportFailed -> resources.getString(R.string.back_up_failed)
                is BackupEvent.Restored -> {
                    val r = event.result
                    val parts = buildList {
                        if (r.shows > 0) add(resources.getQuantityString(R.plurals.show_count, r.shows, formatNumber(r.shows)))
                        if (r.episodes > 0) add(resources.getQuantityString(R.plurals.episode_count, r.episodes, formatNumber(r.episodes)))
                    }
                    when {
                        parts.isNotEmpty() -> buildString {
                            append(resources.getString(R.string.restored, parts.joinToString(" · ")))
                            if (r.failedShows > 0) append(". ").append(resources.getQuantityString(R.plurals.opml_some_failed, r.failedShows, formatNumber(r.failedShows)))
                        }
                        r.settings -> resources.getString(R.string.restored_settings_only)
                        else -> resources.getString(R.string.restore_nothing_new)
                    }
                }
                BackupEvent.RestoreFailed -> resources.getString(R.string.restore_failed)
            }
            snackbar.showSnackbar(message)
        }
    }
    return remember(busy) {
        BackupActions(
            busy = busy,
            export = { save.launch("earnest-backup.json") },
            restore = { open.launch(arrayOf(BackupFile.MIME, "application/octet-stream", "*/*")) },
        )
    }
}
