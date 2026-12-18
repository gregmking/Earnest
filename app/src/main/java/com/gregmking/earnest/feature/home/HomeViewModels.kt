package com.gregmking.earnest.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.db.EpisodeWithShow
import com.gregmking.earnest.data.db.ShowSummary
import com.gregmking.earnest.settings.SettingsRepository
import com.gregmking.earnest.settings.ShowsSort
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.Collator
import javax.inject.Inject

/** The result of a pull to refresh, shown once. */
enum class RefreshProblem { SomeFailed, Offline }

/** Pull to refresh for the tabs: checks every followed show. */
abstract class RefreshingViewModel(private val repository: PodcastRepository) : ViewModel() {
    val refreshing = MutableStateFlow(false)
    val problem = MutableStateFlow<RefreshProblem?>(null)

    fun refresh() {
        if (refreshing.value) return
        viewModelScope.launch {
            refreshing.value = true
            try {
                val summary = repository.refreshAll()
                problem.value = when {
                    summary.allFailed -> RefreshProblem.Offline
                    summary.failed > 0 -> RefreshProblem.SomeFailed
                    else -> null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                problem.value = RefreshProblem.Offline
            } finally {
                refreshing.value = false
            }
        }
    }

    fun problemShown() { problem.value = null }
}

/** New: episodes filtered All, Unplayed or Started. */
enum class NewFilter { All, Unplayed, Started }

data class NewState(val episodes: List<EpisodeWithShow>, val total: Int, val showCount: Int, val filter: NewFilter)

@HiltViewModel
class NewViewModel @Inject constructor(private val repository: PodcastRepository) : RefreshingViewModel(repository) {
    private val filter = MutableStateFlow(NewFilter.All)

    val state: StateFlow<NewState?> = combine(repository.newEpisodes(), filter) { all, f ->
        val shown = when (f) {
            NewFilter.All -> all
            NewFilter.Unplayed -> all.filter { !it.episode.played }
            NewFilter.Started -> all.filter { !it.episode.played && it.episode.positionMs > 0 }
        }
        NewState(shown, all.size, all.map { it.episode.showId }.distinct().size, f)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setFilter(f: NewFilter) { filter.value = f }

    fun setPlayed(episodeId: Long, played: Boolean) {
        viewModelScope.launch { repository.setPlayed(episodeId, played) }
    }
}

data class ShowsState(val shows: List<ShowSummary>, val sort: ShowsSort, val grid: Boolean)

@HiltViewModel
class ShowsViewModel @Inject constructor(
    repository: PodcastRepository,
    private val settings: SettingsRepository,
) : RefreshingViewModel(repository) {
    private val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }

    val state: StateFlow<ShowsState?> = combine(repository.followedShows(), settings.showsSort, settings.showsGrid) { shows, sort, grid ->
        val sorted = when (sort) {
            ShowsSort.Recent -> shows.sortedWith(compareByDescending<ShowSummary> { it.latestAt ?: 0L }.thenBy(collator) { it.show.title })
            ShowsSort.Title -> shows.sortedWith(compareBy(collator) { it.show.title.removePrefix("The ") })
            ShowsSort.Followed -> shows.sortedByDescending { it.show.followedAt ?: 0L }
        }
        ShowsState(sorted, sort, grid)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setSort(sort: ShowsSort) { viewModelScope.launch { settings.setShowsSort(sort) } }
    fun setGrid(grid: Boolean) { viewModelScope.launch { settings.setShowsGrid(grid) } }
}

data class HistoryState(val inProgress: List<EpisodeWithShow>, val played: List<EpisodeWithShow>)

@HiltViewModel
class HistoryViewModel @Inject constructor(private val repository: PodcastRepository) : ViewModel() {
    val state: StateFlow<HistoryState?> = repository.history().map { all ->
        val (inProgress, played) = all.partition { !it.episode.played && it.episode.positionMs > 0 }
        HistoryState(inProgress, played)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setPlayed(episodeId: Long, played: Boolean) {
        viewModelScope.launch { repository.setPlayed(episodeId, played) }
    }

    fun clear() { viewModelScope.launch { repository.clearHistory() } }
}
