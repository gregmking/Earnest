package com.gregmking.earnest.feature.transcript

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.transcript.FetchOutcome
import com.gregmking.earnest.data.transcript.StoredTranscript
import com.gregmking.earnest.data.transcript.TranscriptRepository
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the transcript view shows. */
sealed interface TranscriptState {
    data object Loading : TranscriptState
    /** The episode came without a transcript. */
    data object None : TranscriptState
    data object Offline : TranscriptState
    data object Failed : TranscriptState
    data class Ready(val transcript: StoredTranscript) : TranscriptState
}

/**
 * The transcript of one episode at a time. A show's own transcript is fetched only when the view
 * is opened, so its host learns nothing more than when you play the episode.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TranscriptViewModel @Inject constructor(
    private val transcripts: TranscriptRepository,
    private val podcasts: PodcastRepository,
) : ViewModel() {
    private val episodeId = MutableStateFlow<Long?>(null)
    private val fetch = MutableStateFlow<FetchOutcome?>(null)
    private var fetching: Job? = null

    val state: StateFlow<TranscriptState> = episodeId.flatMapLatest { id ->
        if (id == null) flowOf(TranscriptState.None)
        else combine(transcripts.transcript(id), podcasts.episode(id), fetch) { stored, episode, outcome ->
            when {
                stored != null -> TranscriptState.Ready(stored)
                episode == null -> TranscriptState.Loading
                episode.transcriptUrl == null -> TranscriptState.None
                outcome == FetchOutcome.Offline -> TranscriptState.Offline
                outcome == FetchOutcome.Failed -> TranscriptState.Failed
                else -> TranscriptState.Loading
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TranscriptState.Loading)

    /** Shows [id]'s transcript, fetching the show's own the first time. */
    fun show(id: Long) {
        if (episodeId.value == id) return
        episodeId.value = id
        load(id)
    }

    fun retry() { episodeId.value?.let(::load) }

    private fun load(id: Long) {
        fetching?.cancel()
        fetch.value = null
        fetching = viewModelScope.launch {
            if (transcripts.hasTranscript(id)) return@launch
            val episode = podcasts.episode(id).first() ?: return@launch
            if (episode.transcriptUrl == null) return@launch
            fetch.value = transcripts.fetchShowTranscript(episode).takeIf { it != FetchOutcome.Saved }
        }
    }
}
