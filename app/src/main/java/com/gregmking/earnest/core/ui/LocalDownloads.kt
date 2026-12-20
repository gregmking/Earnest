package com.gregmking.earnest.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.structuralEqualityPolicy

/**
 * Live offline download progress keyed by episode ID (0f = queued, 0..1f = downloading).
 *
 * Reads the progress through [active] when asked, rather than holding a copy, so a new percent
 * recomposes only what reads it, not the app shell that provides it.
 */
@Stable
class DownloadState(private val active: () -> Map<Long, Float>) {
    constructor(active: Map<Long, Float> = emptyMap()) : this({ active })

    fun isDownloading(episodeId: Long): Boolean = episodeId in active()
    fun progressOf(episodeId: Long): Float? = active()[episodeId]
}

/**
 * [episodeId]'s progress, recomposing the caller only when that episode's own progress changes,
 * not when another download moves along. For rows in long lists.
 */
@Composable
fun DownloadState.rememberProgressOf(episodeId: Long): Float? {
    val progress = remember(this, episodeId) { derivedStateOf(structuralEqualityPolicy()) { progressOf(episodeId) } }
    return progress.value
}

/**
 * Not static: progress changes about once a percent while a download runs, and only the rows and
 * buttons that read it should recompose, not everything under the app shell.
 */
val LocalDownloads = compositionLocalOf { DownloadState() }
