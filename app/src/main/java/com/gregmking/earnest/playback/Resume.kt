package com.gregmking.earnest.playback

import com.gregmking.earnest.data.db.EpisodeWithShow

/** With less than this left, an episode counts as played: what's left is credits. */
private const val NEAR_END_MS = 60_000L

/** Anything shorter than this (a trailer) has to play to its end. */
private const val SHORT_MS = 5 * 60_000L

/** Stopping at [positionMs] is as good as finishing. False while the length isn't known. */
internal fun nearEnd(positionMs: Long, durationMs: Long): Boolean =
    durationMs >= SHORT_MS && durationMs - positionMs < NEAR_END_MS

/**
 * What to put back when the app starts: the saved queue from the episode that was [last] loaded,
 * without any played since. [found] is what's still in the library. A queue that no longer holds
 * the last episode is out of date, so that episode comes back alone.
 */
internal fun resumeQueue(saved: List<Long>, last: Long, found: List<EpisodeWithShow>): List<EpisodeWithShow> {
    val ids = saved.dropWhile { it != last }.ifEmpty { listOf(last) }
    val byId = found.associateBy { it.episode.id }
    return ids.mapNotNull(byId::get).filter { !it.episode.played }
}
