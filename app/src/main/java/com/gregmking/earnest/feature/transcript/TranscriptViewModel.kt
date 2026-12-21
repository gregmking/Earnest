package com.gregmking.earnest.feature.transcript

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.ads.AdBreak
import com.gregmking.earnest.data.ads.AdRepository
import com.gregmking.earnest.data.ai.TranscriptAnalyzer
import com.gregmking.earnest.data.transcript.FetchOutcome
import com.gregmking.earnest.data.transcript.StoredTranscript
import com.gregmking.earnest.data.transcript.TranscriptRepository
import com.gregmking.earnest.settings.SettingsRepository
import com.gregmking.earnest.transcription.SpeechModel
import com.gregmking.earnest.transcription.SpeechModels
import com.gregmking.earnest.transcription.TranscriptionStatus
import com.gregmking.earnest.transcription.Transcriptions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the transcript view shows. */
sealed interface TranscriptState {
    data object Loading : TranscriptState
    /** The show's transcript couldn't be fetched: no connection. */
    data object Offline : TranscriptState
    /** The show's transcript couldn't be read. It can be transcribed on the phone instead, as in [None]. */
    data class Failed(val modelDownloadBytes: Long?, val lastRun: TranscriptionStatus.Failed? = null) : TranscriptState
    /**
     * No transcript yet: it can be transcribed on the phone. [modelDownloadBytes] is the speech
     * model's download when it isn't here yet; [lastRun] says if the last try failed.
     */
    data class None(val modelDownloadBytes: Long?, val lastRun: TranscriptionStatus.Failed? = null) : TranscriptState
    /** Being transcribed, with no lines yet. */
    data class Transcribing(val status: TranscriptionStatus.Running) : TranscriptState
    /** The transcript, and how far along it is while it's still being transcribed. */
    data class Ready(val transcript: StoredTranscript, val running: TranscriptionStatus.Running? = null) : TranscriptState
}

/**
 * The transcript of one episode at a time. A show's own transcript is fetched automatically when an
 * episode plays or opens; without one, the episode can be transcribed on the phone when asked.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TranscriptViewModel @Inject constructor(
    private val transcripts: TranscriptRepository,
    private val podcasts: PodcastRepository,
    private val transcriptions: Transcriptions,
    private val models: SpeechModels,
    private val settings: SettingsRepository,
    private val adRepository: AdRepository,
    private val analyzer: TranscriptAnalyzer,
) : ViewModel() {
    private val episodeId = MutableStateFlow<Long?>(null)
    private val fetch = MutableStateFlow<FetchOutcome?>(null)
    private var fetching: Job? = null

    private val modelDownload = models.installed.map { installed ->
        if (SpeechModel.Standard in installed) null else SpeechModel.Standard.downloadBytes
    }

    val state: StateFlow<TranscriptState> = episodeId.flatMapLatest { id ->
        if (id == null) flowOf(TranscriptState.Loading)
        else combine(
            transcripts.transcript(id), podcasts.episode(id), fetch, transcriptions.status(id), modelDownload,
        ) { stored, episode, outcome, run, download ->
            val running = run as? TranscriptionStatus.Running
            when {
                stored != null && (stored.transcript.complete || running != null) -> TranscriptState.Ready(stored, running)
                running != null -> TranscriptState.Transcribing(running)
                episode == null -> TranscriptState.Loading
                episode.transcriptUrl != null && (outcome == null || outcome == FetchOutcome.Saved) -> TranscriptState.Loading
                episode.transcriptUrl != null && outcome == FetchOutcome.Offline -> TranscriptState.Offline
                episode.transcriptUrl != null && outcome == FetchOutcome.Failed -> TranscriptState.Failed(download, run as? TranscriptionStatus.Failed)
                else -> TranscriptState.None(download, run as? TranscriptionStatus.Failed)
            }
        }.onEach { shown ->
            // A finished timed transcript is analyzed for ads and auto-chapters once, while on screen.
            val t = (shown as? TranscriptState.Ready)?.transcript?.transcript
            if (t != null && t.complete && t.timed && (!t.adsChecked || !t.chaptersChecked)) {
                viewModelScope.launch { analyzer.analyze(id) }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TranscriptState.Loading)

    /** The episode's ad breaks, marked in its transcript; none when Skip ad is off. */
    val ads: StateFlow<List<AdBreak>> = combine(
        episodeId.flatMapLatest { id -> if (id == null) flowOf(emptyList()) else adRepository.adBreaks(id) },
        settings.skipAdButton,
    ) { found, enabled -> if (!enabled) emptyList() else found }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Shows [id]'s transcript, fetching the show's own the first time. */
    fun show(id: Long) {
        if (episodeId.value == id) return
        episodeId.value = id
        load(id)
    }

    fun episode(id: Long) = podcasts.episodeWithShow(id)

    fun retry() { episodeId.value?.let(::load) }

    /** Transcribing would download over a metered connection, though you've said downloads should wait for another. */
    val askMetered = MutableStateFlow(false)

    /** Transcribes the episode on the phone, in the background. Asks first ([askMetered]) unless [anyway]. */
    fun transcribe(anyway: Boolean = false) {
        val id = episodeId.value ?: return
        askMetered.value = false
        viewModelScope.launch {
            val ask = !anyway && settings.downloadOnWifiOnly.first() && transcriptions.onMeteredNetwork() &&
                (SpeechModel.Standard !in models.installed.value || podcasts.episodeNow(id)?.isDownloaded != true)
            if (ask) askMetered.value = true else transcriptions.start(id)
        }
    }

    fun dismissMetered() { askMetered.value = false }

    fun stop() { episodeId.value?.let(transcriptions::stop) }

    private fun load(id: Long) {
        fetching?.cancel()
        fetch.value = null
        fetching = viewModelScope.launch {
            val episode = podcasts.episode(id).first() ?: return@launch
            if (episode.transcriptUrl == null) return@launch
            fetch.value = transcripts.ensureShowTranscript(episode)
        }
    }
}
