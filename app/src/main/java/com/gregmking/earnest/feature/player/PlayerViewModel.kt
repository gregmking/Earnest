package com.gregmking.earnest.feature.player

import com.gregmking.earnest.data.downloads.DownloadTask
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import com.gregmking.earnest.data.ListeningStats
import com.gregmking.earnest.data.listeningTime
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.ads.AdBreak
import com.gregmking.earnest.data.ads.AdRepository
import com.gregmking.earnest.data.ai.TranscriptAnalyzer
import com.gregmking.earnest.data.db.ChapterEntity
import com.gregmking.earnest.data.db.EpisodeEntity
import com.gregmking.earnest.data.db.EpisodeWithShow
import com.gregmking.earnest.data.db.ShowEntity
import com.gregmking.earnest.data.downloads.DownloadRepository
import com.gregmking.earnest.data.transcript.TranscriptRepository
import com.gregmking.earnest.playback.PlayerConnection
import com.gregmking.earnest.playback.SleepTimer
import com.gregmking.earnest.playback.addToUpNext
import com.gregmking.earnest.playback.episodeId
import com.gregmking.earnest.playback.insertUpNext
import com.gregmking.earnest.playback.playNext
import com.gregmking.earnest.playback.removeUpNext
import com.gregmking.earnest.playback.removePlayedFromQueue
import com.gregmking.earnest.settings.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The player for the whole app: the mini player, Now Playing, and Play buttons everywhere. */
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val connection: PlayerConnection,
    private val repository: PodcastRepository,
    private val transcripts: TranscriptRepository,
    private val analyzer: TranscriptAnalyzer,
    private val settings: SettingsRepository,
    private val ads: AdRepository,
    private val downloads: DownloadRepository,
    private val stats: ListeningStats,
) : ViewModel() {
    val player: StateFlow<Player?> = connection.player

    val speed: StateFlow<Float> = settings.speed.stateIn(viewModelScope, SharingStarted.Eagerly, 1f)
    val trimSilence: StateFlow<Boolean> = settings.trimSilence.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val enhanceDialogue: StateFlow<Boolean> = settings.enhanceDialogue.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val activeDownloads: StateFlow<Map<Long, DownloadTask>> get() = downloads.tasks

    val skipAdButton: StateFlow<Boolean> = settings.skipAdButton.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** An episode's ad breaks. */
    fun adBreaks(episodeId: Long?): Flow<List<AdBreak>> =
        if (episodeId == null) flowOf(emptyList()) else ads.adBreaks(episodeId)

    /** True once [episodeId] has a complete, timed transcript ready for on-device analysis. */
    fun transcriptReady(episodeId: Long?): Flow<Boolean> =
        if (episodeId == null) flowOf(false)
        else transcripts.transcriptRecord(episodeId).map { it != null && it.complete && it.timed }.distinctUntilChanged()

    /** Runs Tier 2 on-device ad & chapter analysis for [episodeId] while the app is in the foreground. */
    fun analyzeTranscript(episodeId: Long) {
        viewModelScope.launch { analyzer.analyze(episodeId) }
    }

    /** Skips the ad playing now to its end. */
    fun skipAd(ad: AdBreak) {
        val current = player.value ?: return
        val skipped = listeningTime(ad.endMs - current.currentPosition, current.playbackParameters.speed)
        val epId = current.currentMediaItem?.episodeId
        current.seekTo(ad.endMs)
        viewModelScope.launch { stats.recordAdSkip(epId, skipped) }
    }

    fun notAnAd(episodeId: Long, ad: AdBreak) { viewModelScope.launch { ads.notAnAd(episodeId, ad) } }

    fun undoNotAnAd(episodeId: Long, ad: AdBreak) { viewModelScope.launch { ads.undoNotAnAd(episodeId, ad) } }

    val sleepTimer: StateFlow<SleepTimer> = connection.sleepTimer
    fun setSleepTimer(minutes: Int) = connection.setSleepTimer(minutes)

    fun setVideoMode(video: Boolean) = connection.setVideoMode(video)

    fun connect() = connection.connect()

    /** Plays [episodeId] from where you left it, or from [startMs]. */
    fun play(episodeId: Long, startMs: Long? = null) = connection.playEpisode(episodeId, startMs)

    fun playNew(startedOnly: Boolean) = connection.playNew(startedOnly)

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

    fun setEnhanceDialogue(on: Boolean) { viewModelScope.launch { settings.setEnhanceDialogue(on) } }

    fun setSaved(episodeId: Long, saved: Boolean, onDone: (EpisodeEntity) -> Unit = {}) {
        viewModelScope.launch { repository.setSaved(episodeId, saved)?.let(onDone) }
    }

    /** Unfollows a show; [onDone] gets it as it was, for [undoUnfollow]. */
    fun unfollow(showId: Long, onDone: (ShowEntity) -> Unit) {
        viewModelScope.launch { repository.unfollow(showId)?.takeIf { it.followed }?.let(onDone) }
    }

    fun undoUnfollow(before: ShowEntity) {
        viewModelScope.launch { repository.restoreFollow(before) }
    }

    fun undoSaved(before: EpisodeEntity) {
        viewModelScope.launch { repository.restoreSaved(before.id, before.savedAt) }
    }

    /** Downloads [episodeId]; [onQueued] hears whether it has to wait for an unmetered connection. */
    fun download(episodeId: Long, onQueued: (waiting: Boolean) -> Unit) {
        viewModelScope.launch {
            val wifiOnly = settings.downloadOnWifiOnly.first()
            downloads.enqueue(episodeId, wifiOnly = wifiOnly)
            onQueued(wifiOnly && downloads.onMeteredNetwork())
        }
    }

    /** Downloads [episodeId] over whatever connection there is, this once. */
    fun downloadAnyway(episodeId: Long) {
        downloads.enqueue(episodeId, wifiOnly = false)
    }
    fun cancelDownload(episodeId: Long) = downloads.cancel(episodeId)
    fun removeDownload(episodeId: Long) { viewModelScope.launch { downloads.remove(episodeId) } }

    fun markBefore(showId: Long, before: Long) {
        viewModelScope.launch {
            val changed = repository.markBefore(showId, before)
            player.value?.removePlayedFromQueue(changed)
        }
    }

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
            repository.loadChapters(episode)
        }
        return repository.chapters(episodeId)
    }
}
