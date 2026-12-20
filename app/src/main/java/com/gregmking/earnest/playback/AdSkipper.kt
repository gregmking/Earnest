package com.gregmking.earnest.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.gregmking.earnest.data.ads.AdBreak
import com.gregmking.earnest.data.ads.AdRepository
import com.gregmking.earnest.settings.AdsMode
import com.gregmking.earnest.settings.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** An ad that was skipped on its own, for the app's "Skipped a 1:12 ad" with Undo. */
data class SkippedAd(val episodeId: Long, val ad: AdBreak, val skippedMs: Long = 0)

/** Ads skipped on their own, told to the app; and ads you undid a skip of, which then play. */
@Singleton
class AdSkips @Inject constructor() {
    private val _skipped = MutableSharedFlow<SkippedAd>(extraBufferCapacity = 4)
    val skipped: SharedFlow<SkippedAd> = _skipped
    private val allowed = mutableSetOf<Pair<Long, Long>>()

    fun told(skip: SkippedAd) = _skipped.tryEmit(skip)

    /** Lets this ad play: you undid its skip. */
    @Synchronized fun allow(episodeId: Long, ad: AdBreak) { allowed += episodeId to ad.startMs }

    @Synchronized fun isAllowed(episodeId: Long, ad: AdBreak) = (episodeId to ad.startMs) in allowed
}

/**
 * Watches the playing episode for ad breaks. With Ads set to Skip automatically, playing into an ad
 * jumps to just before its end; seeking into one on purpose plays it. With Ads on at all, skip
 * forward inside an ad goes to its end ([adAt]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AdSkipper(
    private val player: Player,
    private val scope: CoroutineScope,
    private val ads: AdRepository,
    private val settings: SettingsRepository,
    private val skips: AdSkips,
) {
    private val episode = MutableStateFlow<Long?>(null)
    private var breaks = emptyList<AdBreak>()
    private var mode = AdsMode.Button
    /** Where the last check found playback; null at the start of an episode. */
    private var checkedAt: Long? = null
    private var watching: Job? = null

    fun start() {
        scope.launch { settings.ads.collect { mode = it } }
        scope.launch { episode.flatMapLatest { id -> if (id == null) flowOf(emptyList()) else ads.adBreaks(id) }.collect { breaks = it } }
        player.addListener(listener)
        episode.value = player.currentMediaItem?.episodeId
        watch(player.isPlaying)
    }

    /** The ad playing at [positionMs], when Ads is on. */
    fun adAt(positionMs: Long): AdBreak? = if (mode == AdsMode.Off) null else breaks.firstOrNull { positionMs in it }

    private fun check() {
        val id = episode.value ?: return
        val now = player.currentPosition
        val from = checkedAt
        checkedAt = now
        if (mode != AdsMode.Auto) return
        // Only an ad played into, not one you seeked into.
        val ad = breaks.firstOrNull { now in it && (from == null || from < it.startMs) } ?: return
        if (skips.isAllowed(id, ad)) return
        val target = maxOf(now, ad.endMs - LAND_BEFORE_END_MS)
        if (target <= now) return
        scope.launch { settings.recordAd(target - now) }
        player.seekTo(target)
        checkedAt = target
        skips.told(SkippedAd(id, ad, target - now))
    }

    private fun watch(playing: Boolean) {
        watching?.cancel()
        watching = if (!playing) null else scope.launch {
            while (true) {
                check()
                delay(CHECK_MS)
            }
        }
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            episode.value = mediaItem?.episodeId
            checkedAt = null
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
                checkedAt = newPosition.positionMs
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) = watch(isPlaying)
    }

    private companion object {
        const val CHECK_MS = 500L
        /** Lands a moment before the ad ends, so a slightly early end never cuts the show. */
        const val LAND_BEFORE_END_MS = 1_000L
    }
}
