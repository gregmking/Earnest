package com.gregmking.earnest.feature.player

import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf

/** Play and pause from anywhere: episode rows, episode pages, Play all. Provided by the app shell. */
@Stable
class PlayerActions(
    /** Plays an episode from where you left it, or from [startMs]. */
    val play: (episodeId: Long, startMs: Long?) -> Unit,
    /** Pauses or resumes whatever is loaded. */
    val togglePause: () -> Unit,
    val playNew: () -> Unit,
)

val LocalPlayerActions = staticCompositionLocalOf { PlayerActions({ _, _ -> }, {}, {}) }
