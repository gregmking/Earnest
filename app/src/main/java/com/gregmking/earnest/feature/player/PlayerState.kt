package com.gregmking.earnest.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
import com.gregmking.earnest.core.ui.NowPlaying
import com.gregmking.earnest.playback.episodeId
import com.gregmking.earnest.playback.upNextIds

/** Which episode is loaded, whether it's playing and what's up next, for marking episodes in lists. */
@Composable
fun rememberNowPlaying(player: Player?): NowPlaying {
    fun read(p: Player?) = NowPlaying(
        episodeId = p?.currentMediaItem?.episodeId,
        // Not isPlaying: that blinks off while the stream buffers.
        playing = p != null && p.playWhenReady &&
            (p.playbackState == Player.STATE_READY || p.playbackState == Player.STATE_BUFFERING),
        upNext = p?.upNextIds().orEmpty(),
    )
    var now by remember(player) { mutableStateOf(read(player)) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) { now = read(player) }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    return now
}

/** The player's error, if the stream failed; cleared when playback recovers. */
@Composable
fun rememberPlayerError(player: Player): Boolean {
    var failed by remember(player) { mutableStateOf(player.playerError != null) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) { failed = player.playerError != null }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    return failed
}
