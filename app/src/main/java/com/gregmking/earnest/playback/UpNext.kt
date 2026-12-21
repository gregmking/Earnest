package com.gregmking.earnest.playback

import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player

/** The episodes that play after the current one, in order. */
fun Player.upNext(): List<MediaItem> =
    if (mediaItemCount == 0) emptyList() else (currentMediaItemIndex + 1 until mediaItemCount).map(::getMediaItemAt)

/** Where an episode is among the ones still to come, as a player index; null if it isn't. */
private fun Player.upcomingIndexOf(episodeId: Long): Int? =
    (currentMediaItemIndex + 1 until mediaItemCount).firstOrNull { getMediaItemAt(it).episodeId == episodeId }

/** Puts an episode right after the current one, moving it there if it was already coming up. False if it's the one loaded. */
fun Player.playNext(episodeId: Long): Boolean {
    if (currentMediaItem?.episodeId == episodeId) return false
    val next = currentMediaItemIndex + 1
    val from = upcomingIndexOf(episodeId)
    if (from != null && getMediaItemAt(from).mediaMetadata.isPicked) {
        moveMediaItem(from, next)
    } else {
        // One that was only following on is added anew, so it counts as picked from now on.
        if (from != null) removeMediaItem(from)
        addMediaItem(next, bareItem(episodeId))
    }
    return true
}

/** Puts an episode at the end of Up next. False if it's the one loaded or already coming up. */
fun Player.addToUpNext(episodeId: Long): Boolean {
    if (currentMediaItem?.episodeId == episodeId || upcomingIndexOf(episodeId) != null) return false
    addMediaItem(mediaItemCount, bareItem(episodeId))
    return true
}

/** The ids of the episodes still to come. */
fun Player.upNextIds(): Set<Long> =
    if (mediaItemCount == 0) emptySet() else (currentMediaItemIndex + 1 until mediaItemCount).mapNotNullTo(HashSet()) { getMediaItemAt(it).episodeId }

/** Moves an episode to [to] places after the next one. */
fun Player.moveUpNext(episodeId: Long, to: Int) {
    val from = upcomingIndexOf(episodeId) ?: return
    val target = currentMediaItemIndex + 1 + to
    if (from != target && target in (currentMediaItemIndex + 1) until mediaItemCount) moveMediaItem(from, target)
}

/** Takes an episode out. Returns how far along it was, for [insertUpNext] (Undo); null if it wasn't there. */
fun Player.removeUpNext(episodeId: Long): Int? {
    val index = upcomingIndexOf(episodeId) ?: return null
    removeMediaItem(index)
    return index - currentMediaItemIndex - 1
}

/** Puts an episode back [at] places after the next one, or last if fewer are left. */
fun Player.insertUpNext(episodeId: Long, at: Int) {
    if (mediaItemCount == 0 || currentMediaItem?.episodeId == episodeId || upcomingIndexOf(episodeId) != null) return
    addMediaItem((currentMediaItemIndex + 1 + at).coerceAtMost(mediaItemCount), bareItem(episodeId))
}

/** An episode by id alone: the service fills in the address and details. */
private fun bareItem(episodeId: Long, picked: Boolean = true) = MediaItem.Builder()
    .setMediaId(episodeId.toString())
    .setMediaMetadata(MediaMetadata.Builder().setExtras(Bundle().apply { putBoolean(Args.PICKED, picked) }).build())
    .build()

/** Bulk marks should have the same effect as individual marks. Keep the loaded item and
 * remove contiguous runs in reverse so indices stay valid and long serials use few commands. */
internal fun Player.removePlayedFromQueue(ids: Set<Long>) {
    if (ids.isEmpty() || mediaItemCount == 0) return
    val first = currentMediaItemIndex + 1
    var end = mediaItemCount
    while (end > first) {
        var start = end
        while (start > first && getMediaItemAt(start - 1).episodeId in ids) start--
        if (start < end) removeMediaItems(start, end)
        end = start - 1
    }
}

/** Empties Up next. Returns what was in it, for [restoreUpNext] (Undo). */
fun Player.clearUpNext(): List<MediaItem> {
    val cleared = upNext()
    if (cleared.isNotEmpty()) removeMediaItems(currentMediaItemIndex + 1, mediaItemCount)
    return cleared
}

/** Puts back what [clearUpNext] took out, in the same order. */
fun Player.restoreUpNext(cleared: List<MediaItem>) {
    if (mediaItemCount == 0) return
    val here = upNextIds() + setOfNotNull(currentMediaItem?.episodeId)
    val back = cleared.mapNotNull { item -> item.episodeId?.takeIf { it !in here }?.let { bareItem(it, item.mediaMetadata.isPicked) } }
    if (back.isNotEmpty()) addMediaItems(mediaItemCount, back)
}

/** Skips to an episode that's coming up, and plays it. */
fun Player.playUpNext(episodeId: Long) {
    val index = upcomingIndexOf(episodeId) ?: return
    seekTo(index, 0)
    if (playbackState == Player.STATE_IDLE) prepare()
    play()
}
