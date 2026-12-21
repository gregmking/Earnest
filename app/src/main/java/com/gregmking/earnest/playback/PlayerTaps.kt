package com.gregmking.earnest.playback

import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util

/** Play or pause, whichever the button shows. After a failed stream that's Play, and it loads again. */
@OptIn(UnstableApi::class)
fun Player.togglePlay() {
    Util.handlePlayPauseButtonAction(this)
}

/** Plays from a spot in the current episode (a chapter, a transcript line), loading it again if its stream had failed. */
fun Player.playFrom(positionMs: Long) {
    // By index: a plain seek is ignored until the stream has loaded.
    seekTo(currentMediaItemIndex, positionMs)
    if (playbackState == Player.STATE_IDLE) prepare()
    if (!playWhenReady) play()
}
