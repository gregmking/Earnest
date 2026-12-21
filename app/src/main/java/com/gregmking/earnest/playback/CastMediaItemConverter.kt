package com.gregmking.earnest.playback

import androidx.annotation.OptIn
import androidx.media3.cast.DefaultMediaItemConverter
import androidx.media3.cast.MediaItemConverter
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import com.google.android.gms.cast.MediaQueueItem

/**
 * Converts Earnest [MediaItem]s for Google Cast receivers:
 * 1. Ensures Cast always receives a public HTTP(S) stream URL (even if local playback is using a
 *    downloaded `file://` copy), using [Args.REMOTE_URL].
 * 2. Guarantees a non-null MIME type, which [DefaultMediaItemConverter] requires.
 */
@OptIn(UnstableApi::class)
class CastMediaItemConverter(
    private val delegate: MediaItemConverter = DefaultMediaItemConverter(),
) : MediaItemConverter {
    override fun toMediaQueueItem(mediaItem: MediaItem): MediaQueueItem =
        delegate.toMediaQueueItem(prepareForCast(mediaItem))

    override fun toMediaItem(mediaQueueItem: MediaQueueItem): MediaItem =
        delegate.toMediaItem(mediaQueueItem)

    internal companion object {
        fun prepareForCast(item: MediaItem): MediaItem {
            val local = item.localConfiguration ?: return item
            val scheme = local.uri.scheme?.lowercase()
            val remoteUrl = item.mediaMetadata.extras?.getString(Args.REMOTE_URL)?.takeIf { it.isNotBlank() }
            val uriString = if ((scheme == "http" || scheme == "https") && local.uri.toString().isNotBlank()) {
                local.uri.toString()
            } else {
                remoteUrl ?: local.uri.toString()
            }
            val mime = local.mimeType?.takeIf { it.isNotBlank() }
                ?: inferCastMimeType(uriString, item.mediaMetadata.isVideo)
            return item.buildUpon()
                .setUri(uriString)
                .setMimeType(mime)
                .build()
        }

        internal fun inferCastMimeType(url: String, video: Boolean): String {
            val path = url.substringBefore('?').substringBefore('#').lowercase()
            return when {
                path.endsWith(".m3u8") -> MimeTypes.APPLICATION_M3U8
                path.endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
                path.endsWith(".mp4") -> if (video) MimeTypes.VIDEO_MP4 else MimeTypes.AUDIO_MP4
                path.endsWith(".m4v") -> MimeTypes.VIDEO_MP4
                path.endsWith(".webm") -> if (video) MimeTypes.VIDEO_WEBM else MimeTypes.AUDIO_WEBM
                path.endsWith(".m4a") || path.endsWith(".aac") -> MimeTypes.AUDIO_MP4
                path.endsWith(".ogg") || path.endsWith(".oga") || path.endsWith(".opus") -> MimeTypes.AUDIO_OGG
                path.endsWith(".wav") -> MimeTypes.AUDIO_WAV
                video -> MimeTypes.VIDEO_MP4
                else -> MimeTypes.AUDIO_MPEG
            }
        }
    }
}
