package com.gregmking.earnest.core.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf

/** Live offline download progress keyed by episode ID (0f = queued, 0..1f = downloading). */
@Immutable
data class DownloadState(val active: Map<Long, Float> = emptyMap()) {
    fun isDownloading(episodeId: Long): Boolean = episodeId in active
    fun progressOf(episodeId: Long): Float? = active[episodeId]
}

/**
 * Not static: progress changes about once a percent while a download runs, and only the rows and
 * buttons that read it should recompose, not everything under the app shell.
 */
val LocalDownloads = compositionLocalOf { DownloadState() }
