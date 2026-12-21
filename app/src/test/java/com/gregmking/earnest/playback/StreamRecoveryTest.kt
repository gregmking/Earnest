package com.gregmking.earnest.playback

import android.app.Application
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class StreamRecoveryTest {
    private val done = mutableListOf<String>()
    private var item = 1
    private var position = 0L
    private var wantsToPlay = true
    private var network = CompletableDeferred(Unit)
    private var others = false
    private var awake = false

    /** A player whose stream has failed. */
    private val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
        when (method.name) {
            "getPlayWhenReady" -> wantsToPlay
            "getPlaybackState" -> Player.STATE_IDLE
            "getDeviceInfo" -> DeviceInfo.UNKNOWN
            "getCurrentMediaItem" -> media(item)
            "getCurrentPosition" -> position
            "hasNextMediaItem" -> item < 3
            "prepare", "seekToNextMediaItem" -> { done += method.name; null }
            else -> error("Not expected: ${method.name}")
        }
    } as Player

    private val phone = object : StreamRecovery.Phone {
        override suspend fun awaitNetwork() = network.await()
        override fun othersPlaying() = others
        override fun stayAwake(on: Boolean) { awake = on }
    }

    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val recovery = StreamRecovery(player, scope, phone, waits = listOf(0, 0))

    @After fun tearDown() = scope.cancel()

    private fun media(id: Int) = MediaItem.Builder().setMediaId("$id").build()
    private fun fail(code: Int, cause: Throwable? = null) = recovery.onPlayerError(PlaybackException("failed", cause, code))
    private fun dropped() = fail(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
    private fun status(code: Int) = PlaybackException(
        "failed", HttpDataSource.InvalidResponseCodeException(code, null, null, emptyMap(), DataSpec(Uri.EMPTY), ByteArray(0)),
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
    )

    @Test fun `waits for the network, then loads again`() {
        network = CompletableDeferred()
        dropped()
        assertEquals(emptyList<String>(), done)
        assertTrue(awake)
        network.complete(Unit)
        assertEquals(listOf("prepare"), done)
        assertFalse(awake)
    }

    @Test fun `gives up after enough tries in one spot, and playing on starts the count again`() {
        repeat(3) { dropped() }
        assertEquals(2, done.size)
        dropped() // you pressed Play
        assertEquals(3, done.size)
        repeat(4) { position += 60_000; dropped() }
        assertEquals(7, done.size)
    }

    @Test fun `pausing, or another app playing, ends the wait`() {
        network = CompletableDeferred()
        dropped()
        recovery.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        assertFalse(awake)
        network.complete(Unit)
        others = true
        dropped()
        wantsToPlay = false
        dropped()
        assertEquals(emptyList<String>(), done)
    }

    @Test fun `a file that's gone is passed over only when the queue got there by itself`() {
        recovery.onMediaItemTransition(media(1), Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
        recovery.onPlayerError(status(404))
        assertEquals(emptyList<String>(), done)

        item = 2
        recovery.onMediaItemTransition(media(2), Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        recovery.onPlayerError(status(404))
        assertEquals(listOf("seekToNextMediaItem", "prepare"), done)

        // The last one: nowhere to go on to.
        item = 3
        recovery.onMediaItemTransition(media(3), Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
        recovery.onPlayerError(status(404))
        assertEquals(2, done.size)
    }

    @Test fun `several gone in a row are all passed over`() {
        recovery.onMediaItemTransition(media(1), Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        recovery.onPlayerError(status(404))
        item = 2
        recovery.onMediaItemTransition(media(2), Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
        recovery.onPlayerError(status(410))
        assertEquals(listOf("seekToNextMediaItem", "prepare", "seekToNextMediaItem", "prepare"), done)
    }

    @Test fun `a host having trouble is worth another try, a missing file isn't`() {
        assertTrue(status(503).isConnectionTrouble())
        assertTrue(status(429).isConnectionTrouble())
        assertFalse(status(404).isConnectionTrouble())
        assertFalse(PlaybackException("failed", null, PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED).isConnectionTrouble())
    }
}
