package com.gregmking.earnest.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.db.ChapterEntity
import com.gregmking.earnest.data.db.EpisodeEntity
import com.gregmking.earnest.data.db.EpisodeWithShow
import com.gregmking.earnest.playback.PlayerConnection
import com.gregmking.earnest.playback.SleepTimer
import com.gregmking.earnest.settings.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The player for the whole app: the mini player, Now Playing, and Play buttons everywhere. */
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val connection: PlayerConnection,
    private val repository: PodcastRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    val player: StateFlow<Player?> = connection.player

    val speed: StateFlow<Float> = settings.speed.stateIn(viewModelScope, SharingStarted.Eagerly, 1f)
    val trimSilence: StateFlow<Boolean> = settings.trimSilence.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val sleepTimer: StateFlow<SleepTimer> = connection.sleepTimer
    fun setSleepTimer(minutes: Int) = connection.setSleepTimer(minutes)

    fun connect() = connection.connect()

    /** Plays [episodeId] from where you left it, or from [startMs]. */
    fun play(episodeId: Long, startMs: Long? = null) = connection.playEpisode(episodeId, startMs)

    fun playNew() = connection.playNew()

    fun setSpeed(speed: Float) {
        // Through the player, so the change is heard at once; the service keeps it.
        player.value?.setPlaybackSpeed(speed) ?: viewModelScope.launch { settings.setSpeed(speed) }
    }

    fun setTrimSilence(on: Boolean) { viewModelScope.launch { settings.setTrimSilence(on) } }

    /** Marks an episode played or unplayed; [onDone] gets it as it was, for [undoPlayed]. */
    fun setPlayed(episodeId: Long, played: Boolean, onDone: (EpisodeEntity) -> Unit) {
        viewModelScope.launch { repository.setPlayed(episodeId, played)?.let(onDone) }
    }

    fun undoPlayed(before: EpisodeEntity) { viewModelScope.launch { repository.restoreState(before) } }

    fun episode(episodeId: Long?): Flow<EpisodeWithShow?> =
        if (episodeId == null) flowOf(null) else repository.episodeWithShow(episodeId)

    /** An episode's chapters, read from its chapters file the first time. */
    fun chapters(episodeId: Long?): Flow<List<ChapterEntity>> {
        if (episodeId == null) return emptyFlow()
        viewModelScope.launch {
            val episode = repository.episode(episodeId).first() ?: return@launch
            episode.chaptersUrl?.let { repository.loadChapters(episodeId, it) }
        }
        return repository.chapters(episodeId)
    }
}
