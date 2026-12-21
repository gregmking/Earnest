package com.gregmking.earnest.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.gregmking.earnest.data.ads.AdBreak
import com.gregmking.earnest.data.ads.AdRepository
import com.gregmking.earnest.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * Watches the playing episode's ad breaks so that when the Skip ad button is enabled,
 * Skip forward inside an ad break jumps straight to its end ([adAt]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AdSkipper(
    private val player: Player,
    private val scope: CoroutineScope,
    private val ads: AdRepository,
    private val settings: SettingsRepository,
) {
    private val episode = MutableStateFlow<Long?>(null)
    private var breaks = emptyList<AdBreak>()
    private var enabled = true

    fun start() {
        scope.launch { settings.skipAdButton.collect { enabled = it } }
        scope.launch { episode.flatMapLatest { id -> if (id == null) flowOf(emptyList()) else ads.adBreaks(id) }.collect { breaks = it } }
        player.addListener(listener)
        episode.value = player.currentMediaItem?.episodeId
    }

    /** The ad playing at [positionMs], when Skip ad is enabled. */
    fun adAt(positionMs: Long): AdBreak? = if (!enabled) null else breaks.firstOrNull { positionMs in it }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            episode.value = mediaItem?.episodeId
        }
    }
}
