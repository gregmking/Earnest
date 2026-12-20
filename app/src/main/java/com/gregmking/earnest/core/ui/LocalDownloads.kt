package com.gregmking.earnest.core.ui

import com.gregmking.earnest.data.downloads.DownloadTask
import com.gregmking.earnest.data.downloads.DownloadStatus
import com.gregmking.earnest.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.structuralEqualityPolicy

/** One observable task per episode. Only the row whose status changes recomposes. */
@Stable
class DownloadState(private val tasks: () -> Map<Long, DownloadTask> = { emptyMap() }) {
    fun taskOf(id: Long) = tasks()[id]
}

@Composable
fun DownloadState.rememberTaskOf(episodeId: Long): DownloadTask? {
    val task = remember(this, episodeId) { derivedStateOf(structuralEqualityPolicy()) { taskOf(episodeId) } }
    return task.value
}

val DownloadStatus.label: Int
    get() = when (this) {
        DownloadStatus.WaitingForNetwork -> R.string.download_offline
        DownloadStatus.WaitingForUnmetered -> R.string.download_waiting
        DownloadStatus.Queued -> R.string.download_queued
        DownloadStatus.Running -> R.string.downloading
        DownloadStatus.Failed -> R.string.download_failed
    }

val DownloadStatus.icon: Int
    get() = when (this) {
        DownloadStatus.WaitingForNetwork, DownloadStatus.WaitingForUnmetered -> AppIcons.Wifi
        DownloadStatus.Queued -> AppIcons.History
        DownloadStatus.Running -> AppIcons.Download
        DownloadStatus.Failed -> AppIcons.Sync
    }

/**
 * Not static: progress changes about once a percent while a download runs, and only the rows and
 * buttons that read it should recompose, not everything under the app shell.
 */
val LocalDownloads = compositionLocalOf { DownloadState() }
