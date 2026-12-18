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
import com.gregmking.earnest.playback.addToUpNext
import com.gregmking.earnest.playback.insertUpNext
import com.gregmking.earnest.playback.playNext
import com.gregmking.earnest.playback.removeUpNext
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

    val matchCoverBrightness: StateFlow<Boolean> = settings.matchCoverBrightness.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val askBeforeLinks: StateFlow<Boolean> = settings.askBeforeLinks.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val sleepTimer: StateFlow<SleepTimer> = connection.sleepTimer
    fun setSleepTimer(minutes: Int) = connection.setSleepTimer(minutes)

    fun connect() = connection.connect()

    /** Plays [episodeId] from where you left it, or from [startMs]. */
    fun play(episodeId: Long, startMs: Long? = null) = connection.playEpisode(episodeId, startMs)

    fun playNew() = connection.playNew()

    /** Plays [episodeId] after the current episode, or now if nothing is loaded. True if it was queued. */
    fun playNext(episodeId: Long): Boolean {
        val player = player.value?.takeIf { it.mediaItemCount > 0 }
        if (player == null) { play(episodeId); return false }
        return player.playNext(episodeId)
    }

    /** Puts [episodeId] at the end of Up next, or plays it if nothing is loaded. True if it was queued. */
    fun addToUpNext(episodeId: Long): Boolean {
        val player = player.value?.takeIf { it.mediaItemCount > 0 }
        if (player == null) { play(episodeId); return false }
        return player.addToUpNext(episodeId)
    }

    /** Takes [episodeId] out of Up next; [onRemoved] gets where it was, for [insertUpNext]. */
    fun removeFromUpNext(episodeId: Long, onRemoved: (Int) -> Unit) {
        player.value?.removeUpNext(episodeId)?.let(onRemoved)
    }

    /** Puts [episodeId] back [at] places into Up next (Undo). */
    fun insertUpNext(episodeId: Long, at: Int) {
        player.value?.insertUpNext(episodeId, at)
    }

    fun setSpeed(speed: Float) {
        // Through the player, so the change is heard at once; the service keeps it.
        player.value?.setPlaybackSpeed(speed) ?: viewModelScope.launch { settings.setSpeed(speed) }
    }

    fun setTrimSilence(on: Boolean) { viewModelScope.launch { settings.setTrimSilence(on) } }

    /** Marks an episode played or unplayed; [onDone] gets it as it was, for [undoPlayed]. */
    fun setPlayed(episodeId: Long, played: Boolean, onDone: (EpisodeEntity) -> Unit) {
        // Played already, so it needn't come up again.
        if (played) leftUpNext = player.value?.removeUpNext(episodeId)?.let { episodeId to it }
        viewModelScope.launch { repository.setPlayed(episodeId, played)?.let(onDone) }
    }

    /** The episode last taken out of Up next for being played, and where it was. */
    private var leftUpNext: Pair<Long, Int>? = null

    fun undoPlayed(before: EpisodeEntity) {
        leftUpNext?.let { (id, at) -> if (id == before.id) player.value?.insertUpNext(id, at) }
        viewModelScope.launch { repository.restoreState(before) }
    }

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
