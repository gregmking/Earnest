package com.gregmking.earnest.playback

import android.app.Application
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class CastMediaItemConverterTest {
    @Test fun `rewrites local file URIs to remote HTTPS stream URL and ensures MIME type`() {
        val localItem = MediaItem.Builder()
            .setMediaId("42")
            .setUri("file:///data/user/0/com.gregmking.earnest/no_backup/audio/ep.mp3")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("Episode 42")
                    .setExtras(Bundle().apply { putString(Args.REMOTE_URL, "https://cdn.example.com/ep42.m4a?sig=1") })
                    .build(),
            )
            .build()

        val prepared = CastMediaItemConverter.prepareForCast(localItem)
        assertEquals("https://cdn.example.com/ep42.m4a?sig=1", prepared.localConfiguration!!.uri.toString())
        assertEquals(MimeTypes.AUDIO_MP4, prepared.localConfiguration!!.mimeType)
    }

    @Test fun `infers HLS and video MIME types when missing`() {
        assertEquals(MimeTypes.APPLICATION_M3U8, CastMediaItemConverter.inferCastMimeType("https://cdn.example.com/stream.m3u8?token=abc", video = true))
        assertEquals(MimeTypes.VIDEO_MP4, CastMediaItemConverter.inferCastMimeType("https://cdn.example.com/video", video = true))
        assertEquals(MimeTypes.AUDIO_MPEG, CastMediaItemConverter.inferCastMimeType("https://cdn.example.com/audio", video = false))
    }
}
