package com.gregmking.earnest.feature.player

import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf

/** What you can do to an episode from anywhere: rows, episode pages, Play all. Provided by the app shell. */
@Stable
class PlayerActions(
    /** Plays an episode from where you left it, or from [startMs]. */
    val play: (episodeId: Long, startMs: Long?) -> Unit,
    /** Pauses or resumes whatever is loaded. */
    val togglePause: () -> Unit,
    /** Plays New's unplayed episodes, or just the ones you've started. */
    val playNew: (startedOnly: Boolean) -> Unit,
    /** Puts an episode right after the current one. */
    val playNext: (episodeId: Long) -> Unit,
    /** Puts an episode at the end of Up next. */
    val addToUpNext: (episodeId: Long) -> Unit,
    /** Takes an episode out of Up next, with a moment to undo it. */
    val removeFromUpNext: (episodeId: Long) -> Unit,
    /** Marks an episode played or unplayed, with a moment to undo marking it played. */
    val setPlayed: (episodeId: Long, played: Boolean) -> Unit,
    /** Opens a show's page, over whatever is showing. */
    val openShow: (showId: Long) -> Unit,
    /** Where the player is in an episode, if that's the one loaded. */
    val positionOf: (episodeId: Long) -> Long? = { null },
    /** Saves or unsaves an episode for later. */
    val setSaved: (episodeId: Long, saved: Boolean) -> Unit = { _, _ -> },
    /** Downloads an episode for offline playback. */
    val download: (episodeId: Long) -> Unit = {},
    /** Cancels an active or queued download. */
    val cancelDownload: (episodeId: Long) -> Unit = {},
    /** Deletes an episode's downloaded audio copy. */
    val removeDownload: (episodeId: Long) -> Unit = {},
    /** Unfollows a show, with a moment to undo it. */
    val unfollow: (showId: Long) -> Unit = {},
    val markBefore: (showId: Long, before: Long) -> Unit = { _, _ -> },
)

val LocalPlayerActions = staticCompositionLocalOf { PlayerActions({ _, _ -> }, {}, {}, {}, {}, {}, { _, _ -> }, {}) }
