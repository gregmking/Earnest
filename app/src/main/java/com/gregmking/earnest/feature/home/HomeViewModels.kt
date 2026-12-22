package com.gregmking.earnest.feature.home

import com.gregmking.earnest.data.downloads.DownloadStatus
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.RefreshSummary
import com.gregmking.earnest.data.db.EpisodeWithShow
import com.gregmking.earnest.data.db.ShowSummary
import com.gregmking.earnest.data.downloads.DownloadRepository
import com.gregmking.earnest.settings.SettingsRepository
import com.gregmking.earnest.settings.ShowsSort
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.Collator
import javax.inject.Inject

/** The result of a pull to refresh, shown once. */
enum class RefreshProblem { SomeFailed, Offline }

/** Pull to refresh for the tabs: checks every followed show. */
abstract class RefreshingViewModel(
    private val repository: PodcastRepository,
    private val settings: SettingsRepository,
    private val downloads: DownloadRepository,
) : ViewModel() {
    val refreshing = MutableStateFlow(false)
    val problem = MutableStateFlow<RefreshProblem?>(null)

    fun refresh() {
        if (refreshing.value) return
        viewModelScope.launch {
            refreshing.value = true
            try {
                val summary = downloads.autoDownloadAfter(RefreshSummary::newEpisodeIds) {
                    repository.refreshAll().also { if (!it.allFailed) settings.setLastChecked(System.currentTimeMillis()) }
                }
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

    /** [shown] has had its time on screen. A newer problem stays, to be shown next. */
    fun problemShown(shown: RefreshProblem) { problem.compareAndSet(shown, null) }
}

/** New: episodes filtered All, Unplayed or Started. */
enum class NewFilter { All, Unplayed, Started }

data class NewState(val episodes: List<EpisodeWithShow>, val total: Int, val showCount: Int, val filter: NewFilter)

@HiltViewModel
class NewViewModel @Inject constructor(
    repository: PodcastRepository,
    settings: SettingsRepository,
    downloads: DownloadRepository,
) : RefreshingViewModel(repository, settings, downloads) {
    private val filter = MutableStateFlow(NewFilter.Unplayed)

    val state: StateFlow<NewState?> = combine(repository.newEpisodes(), filter) { all, f ->
        val shown = when (f) {
            NewFilter.All -> all
            NewFilter.Unplayed -> all.filter { !it.episode.played }
            NewFilter.Started -> all.filter { !it.episode.played && it.episode.positionMs > 0 }
        }
        NewState(shown, all.size, all.map { it.episode.showId }.distinct().size, f)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setFilter(f: NewFilter) { filter.value = f }
}

data class ShowsState(
    val shows: List<ShowSummary>,
    val sort: ShowsSort,
    val grid: Boolean,
    val savedCount: Int = 0,
    val downloadedCount: Int = 0,
    val downloadingCount: Int = 0,
    val failedCount: Int = 0,
    val queuedCount: Int = 0,
)

@HiltViewModel
class ShowsViewModel @Inject constructor(
    repository: PodcastRepository,
    private val settings: SettingsRepository,
    downloads: DownloadRepository,
) : RefreshingViewModel(repository, settings, downloads) {
    private val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }

    private val libraryCounts = combine(
        repository.savedCount(),
        repository.downloadedCount(),
        downloads.tasks.map { tasks -> tasks.values.groupingBy { it.status }.eachCount() },
    ) { saved, downloaded, active -> Triple(saved, downloaded, active) }
        .distinctUntilChanged() // Room re-reports these on every episode change, such as a saved position.

    val state: StateFlow<ShowsState?> = combine(
        repository.followedShows(), settings.showsSort, settings.showsGrid, libraryCounts,
    ) { shows, sort, grid, (savedCount, downloadedCount, counts) ->
        val sorted = when (sort) {
            ShowsSort.Recent -> shows.sortedWith(compareByDescending<ShowSummary> { it.latestAt ?: 0L }.thenBy(collator) { it.show.title })
            ShowsSort.Title -> shows.sortedWith(compareBy(collator) { it.show.title.removePrefix("The ") })
            ShowsSort.Followed -> shows.sortedByDescending { it.show.followedAt ?: 0L }
        }
        val running = counts[DownloadStatus.Running] ?: 0
        val failed = counts[DownloadStatus.Failed] ?: 0
        ShowsState(sorted, sort, grid, savedCount, downloadedCount, running, failed, counts.values.sum() - running - failed)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setSort(sort: ShowsSort) { viewModelScope.launch { settings.setShowsSort(sort) } }
    fun setGrid(grid: Boolean) { viewModelScope.launch { settings.setShowsGrid(grid) } }
}

data class HistoryState(val inProgress: List<EpisodeWithShow>, val played: List<EpisodeWithShow>)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val repository: PodcastRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    val state: StateFlow<HistoryState?> = settings.historyClearedAt.flatMapLatest { repository.history(it) }.map { all ->
        val (played, inProgress) = all.partition { it.episode.played }
        HistoryState(inProgress, played)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun clear() { viewModelScope.launch { settings.setHistoryClearedAt(System.currentTimeMillis()) } }
}
