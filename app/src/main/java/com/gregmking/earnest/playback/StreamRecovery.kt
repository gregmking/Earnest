package com.gregmking.earnest.playback

import android.content.Context
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Gets playback going again after a stream fails.
 *
 * A dropped connection or a host having trouble is tried again after growing waits, for about ten
 * minutes, unless you pause or something else starts playing. An episode that can't play at all
 * (its file is gone) is passed over when the queue got there by itself; one you chose stays put,
 * so you can see that it didn't play.
 */
@OptIn(UnstableApi::class)
internal class StreamRecovery(
    private val player: Player,
    private val scope: CoroutineScope,
    private val phone: Phone,
    private val waits: List<Long> = WAITS,
) : Player.Listener {

    /** What recovery needs from the phone. */
    interface Phone {
        /** Returns once there's a network, at once if there already is. */
        suspend fun awaitNetwork()

        /** Another app is playing, and shouldn't be cut off. */
        fun othersPlaying(): Boolean

        /** Keeps the phone from sleeping through the wait: a stopped player no longer does. */
        fun stayAwake(on: Boolean)
    }

    private var retrying: Job? = null
    private var attempt = 0
    private var failedId: String? = null
    private var failedAt = 0L

    /** The queue got to this episode without anyone choosing it. */
    private var cameByItself = false
    private var passingOver = false

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        retrying?.cancel()
        cameByItself = passingOver || reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
        passingOver = false
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (!playWhenReady) retrying?.cancel()
    }

    override fun onPlayerError(error: PlaybackException) {
        retrying?.cancel()
        if (!player.playWhenReady || player.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE) return
        if (error.isConnectionTrouble()) tryAgain() else passOver()
    }

    private fun tryAgain() {
        val id = player.currentMediaItem?.mediaId
        val at = player.currentPosition
        // Failing again in the same spot waits longer; having played on since starts over.
        attempt = if (id == failedId && abs(at - failedAt) < SAME_SPOT_MS) attempt + 1 else 0
        failedId = id
        failedAt = at
        val wait = waits.getOrNull(attempt)
        if (wait == null) {
            failedId = null // Given up; Play starts afresh.
            return
        }
        retrying = scope.launch {
            phone.stayAwake(true)
            try {
                withTimeoutOrNull(GIVE_UP_MS) { phone.awaitNetwork() } ?: return@launch
                delay(wait)
            } finally {
                phone.stayAwake(false)
            }
            if (player.playbackState == Player.STATE_IDLE && player.playWhenReady && !phone.othersPlaying()) player.prepare()
        }
    }

    private fun passOver() {
        if (!cameByItself || !player.hasNextMediaItem()) return
        // Not from inside the player's own callback.
        scope.launch {
            if (player.playbackState != Player.STATE_IDLE || !player.playWhenReady || !player.hasNextMediaItem()) return@launch
            passingOver = true
            player.seekToNextMediaItem()
            player.prepare()
        }
    }

    companion object {
        /** About ten minutes in all, which is also how long the service may stay up without playing. */
        private val WAITS = listOf(1_000L, 5_000L, 15_000L, 30_000L) + List(9) { 60_000L }
        const val GIVE_UP_MS = 10 * 60_000L
        private const val SAME_SPOT_MS = 5_000L
    }
}

/** The connection or the host is having trouble, so the same address may work in a moment. */
@OptIn(UnstableApi::class)
internal fun PlaybackException.isConnectionTrouble(): Boolean = when (errorCode) {
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
    -> true
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> {
        val status = generateSequence(cause) { it.cause }.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
        status != null && (status >= 500 || status == 429 || status == 408)
    }
    else -> false
}

internal class AndroidPhone(context: Context) : StreamRecovery.Phone {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val awake = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Earnest:StreamRecovery")
        .apply { setReferenceCounted(false) }

    override suspend fun awaitNetwork() {
        if (connectivity.activeNetwork != null) return
        val available = CompletableDeferred<Unit>()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { available.complete(Unit) }
        }
        connectivity.registerDefaultNetworkCallback(callback)
        try { available.await() } finally { connectivity.unregisterNetworkCallback(callback) }
    }

    override fun othersPlaying() = audio.isMusicActive

    override fun stayAwake(on: Boolean) {
        if (on) awake.acquire(StreamRecovery.GIVE_UP_MS + 60_000L) else awake.release()
    }
}
