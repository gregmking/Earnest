package com.gregmking.earnest.playback

import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import com.gregmking.earnest.data.db.EpisodeWithShow
import java.util.Locale

/** The app's own commands to [PlaybackService], beyond the standard player ones. */
object Commands {
    /** Play an episode ([Args.EPISODE_ID], optionally from [Args.START_MS]), then New after it. */
    const val PLAY_EPISODE = "com.gregmking.earnest.PLAY_EPISODE"

    /** Play New's unplayed episodes, newest first; with [Args.STARTED_ONLY], just those in progress. */
    const val PLAY_NEW = "com.gregmking.earnest.PLAY_NEW"

    /** Put the last episode back, paused where you left it, if nothing is loaded. */
    const val RESTORE = "com.gregmking.earnest.RESTORE"

    /** Stop after a while, at the end of the episode, or not at all ([SleepArgs]). */
    const val SET_SLEEP_TIMER = "com.gregmking.earnest.SET_SLEEP_TIMER"

    /** Switch the current episode between audio and video ([Args.VIDEO_MODE]). */
    const val SET_VIDEO_MODE = "com.gregmking.earnest.SET_VIDEO_MODE"
}

object Args {
    const val EPISODE_ID = "episode_id"
    const val START_MS = "start_ms"
    const val SHOW_ID = "show_id"
    const val VIDEO_MODE = "video_mode"
    const val HAS_VIDEO = "has_video"
    const val IS_VIDEO = "is_video"
    const val REMOTE_URL = "remote_url"
    const val STARTED_ONLY = "started_only"

    /** Put in Up next by hand, rather than following on from New or a show. */
    const val PICKED = "picked"

    fun playEpisode(episodeId: Long, startMs: Long?) = Bundle().apply {
        putLong(EPISODE_ID, episodeId)
        if (startMs != null) putLong(START_MS, startMs)
    }

    fun playNew(startedOnly: Boolean) = Bundle().apply {
        putBoolean(STARTED_ONLY, startedOnly)
    }

    fun videoMode(video: Boolean) = Bundle().apply {
        putBoolean(VIDEO_MODE, video)
    }
}

private fun mediaMimeType(rawMime: String?, url: String, video: Boolean): String? {
    val clean = rawMime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
    val path = url.substringBefore('?').substringBefore('#')
    if (clean == "application/x-mpegurl" || clean == "application/vnd.apple.mpegurl" || path.endsWith(".m3u8", ignoreCase = true)) {
        return MimeTypes.APPLICATION_M3U8
    }
    if (video) return clean?.takeIf { it.startsWith("video/") }
    return clean?.takeIf { it.startsWith("audio/") }
}

/** An episode as the player and the system's media controls see it. [picked]: see [Args.PICKED]. */
fun EpisodeWithShow.toMediaItem(video: Boolean = false, picked: Boolean = false): MediaItem {
    val videoUrl = episode.videoUrl?.takeIf { it.isNotBlank() }
    val playVideo = video && videoUrl != null
    val uri = if (playVideo) videoUrl else episode.playbackUrl
    val rawMime = if (playVideo) episode.videoType else episode.audioType
    return MediaItem.Builder()
        .setMediaId(episode.id.toString())
        .setUri(uri)
        .setMimeType(mediaMimeType(rawMime, uri, playVideo))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(episode.title)
                .setArtist(showTitle)
                .setAlbumTitle(showTitle)
                .setArtworkUri(imageUrl?.toUri())
                .setDurationMs(episode.durationMs)
                .setMediaType(if (playVideo) MediaMetadata.MEDIA_TYPE_VIDEO else MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setExtras(
                    Bundle().apply {
                        putLong(Args.SHOW_ID, episode.showId)
                        putBoolean(Args.HAS_VIDEO, videoUrl != null)
                        putBoolean(Args.IS_VIDEO, playVideo)
                        putBoolean(Args.PICKED, picked)
                        putString(Args.REMOTE_URL, if (playVideo) videoUrl else episode.audioUrl)
                    },
                )
                .build(),
        )
        .build()
}

val MediaItem.episodeId: Long? get() = mediaId.toLongOrNull()
val MediaMetadata.showId: Long? get() = extras?.getLong(Args.SHOW_ID)?.takeIf { it != 0L }
val MediaMetadata.hasVideo: Boolean get() = extras?.getBoolean(Args.HAS_VIDEO) == true
val MediaMetadata.isVideo: Boolean get() = extras?.getBoolean(Args.IS_VIDEO) == true
val MediaMetadata.isPicked: Boolean get() = extras?.getBoolean(Args.PICKED) == true
