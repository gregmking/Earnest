package com.gregmking.earnest.feature.show

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.db.EpisodeEntity
import com.gregmking.earnest.data.db.ShowEntity
import com.gregmking.earnest.data.downloads.DownloadRepository
import com.gregmking.earnest.settings.SettingsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

data class ShowState(
    val show: ShowEntity?,
    val episodes: List<EpisodeEntity>,
    val oldestFirst: Boolean,
    val hidePlayed: Boolean,
    val totalEpisodes: Int,
    /** The newest full episode, for the Latest button. */
    val latest: EpisodeEntity?,
    val cadence: Cadence?,
    /** Effective auto-download state for this show (per-show override or global default). */
    val autoDownloadEffective: Boolean = false,
)

@HiltViewModel(assistedFactory = ShowViewModel.Factory::class)
class ShowViewModel @AssistedInject constructor(
    @Assisted private val showId: Long,
    private val repository: PodcastRepository,
    private val settings: SettingsRepository,
    private val downloads: DownloadRepository,
) : ViewModel() {
    private val oldestFirst = MutableStateFlow(false)
    private val hidePlayed = MutableStateFlow(false)

    /** Refreshing the feed: true while it runs; [refreshFailed] if it couldn't be read. */
    val refreshing = MutableStateFlow(false)
    val refreshFailed = MutableStateFlow(false)

    val state: StateFlow<ShowState?> = combine(
        repository.show(showId), repository.episodeList(showId), oldestFirst, hidePlayed, settings.autoDownload,
    ) { show, episodes, oldest, hide, globalAuto ->
        val shown = episodes.filter { !hide || !it.played }
        ShowState(
            show, if (oldest) shown.asReversed() else shown, oldest, hide, episodes.size,
            latest = episodes.firstOrNull { it.type != "trailer" } ?: episodes.firstOrNull(),
            cadence = cadence(episodes.filter { it.type == null || it.type == "full" }.map { it.publishedAt }),
            autoDownloadEffective = show?.autoDownload ?: globalAuto,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        // A show not checked in the last hour is checked when you open it.
        viewModelScope.launch {
            val show = repository.show(showId).first() ?: return@launch
            if (System.currentTimeMillis() - show.refreshedAt > TimeUnit.HOURS.toMillis(1)) refresh()
        }
    }

    fun refresh() {
        if (refreshing.value) return
        viewModelScope.launch {
            refreshing.value = true
            refreshFailed.value = false
            try {
                // Episodes that arrive here would otherwise miss the background check's auto-download.
                downloads.enqueueAutoDownloads(repository.refreshWithNewIds(showId))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                refreshFailed.value = true
            } finally {
                refreshing.value = false
            }
        }
    }

    fun setFollowed(follow: Boolean) {
        viewModelScope.launch { if (follow) repository.follow(showId) else repository.unfollow(showId) }
    }

    fun setNotifyNew(notify: Boolean) {
        viewModelScope.launch { repository.setNotifyNew(showId, notify) }
    }

    fun setAutoDownload(enabled: Boolean) {
        viewModelScope.launch { repository.setShowAutoDownload(showId, enabled) }
    }

    fun setOldestFirst(value: Boolean) { oldestFirst.value = value }
    fun setHidePlayed(value: Boolean) { hidePlayed.value = value }

    @AssistedFactory
    interface Factory {
        fun create(showId: Long): ShowViewModel
    }
}
