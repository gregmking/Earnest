package com.gregmking.earnest.playback

import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.gregmking.earnest.data.db.EpisodeWithShow

/** The app's own commands to [PlaybackService], beyond the standard player ones. */
object Commands {
    /** Play an episode ([Args.EPISODE_ID], optionally from [Args.START_MS]), then New after it. */
    const val PLAY_EPISODE = "com.gregmking.earnest.PLAY_EPISODE"

    /** Play New's unplayed episodes, newest first. */
    const val PLAY_NEW = "com.gregmking.earnest.PLAY_NEW"

    /** Put the last episode back, paused where you left it, if nothing is loaded. */
    const val RESTORE = "com.gregmking.earnest.RESTORE"

    /** Stop after a while, at the end of the episode, or not at all ([SleepArgs]). */
    const val SET_SLEEP_TIMER = "com.gregmking.earnest.SET_SLEEP_TIMER"
}

object Args {
    const val EPISODE_ID = "episode_id"
    const val START_MS = "start_ms"
    const val SHOW_ID = "show_id"

    fun playEpisode(episodeId: Long, startMs: Long?) = Bundle().apply {
        putLong(EPISODE_ID, episodeId)
        if (startMs != null) putLong(START_MS, startMs)
    }
}

/** An episode as the player and the system's media controls see it. */
fun EpisodeWithShow.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(episode.id.toString())
    .setUri(episode.audioUrl)
    .setMimeType(episode.audioType?.takeIf { it.startsWith("audio/") })
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(episode.title)
            .setArtist(showTitle)
            .setAlbumTitle(showTitle)
            .setArtworkUri(imageUrl?.toUri())
            .setDurationMs(episode.durationMs)
            .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setExtras(Bundle().apply { putLong(Args.SHOW_ID, episode.showId) })
            .build(),
    )
    .build()

val MediaItem.episodeId: Long? get() = mediaId.toLongOrNull()
val MediaMetadata.showId: Long? get() = extras?.getLong(Args.SHOW_ID)?.takeIf { it != 0L }
