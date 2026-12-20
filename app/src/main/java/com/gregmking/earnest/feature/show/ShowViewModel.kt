package com.gregmking.earnest.feature.show

import androidx.lifecycle.ViewModel
import com.gregmking.earnest.data.network.LoginRequired
import com.gregmking.earnest.data.network.FeedLogin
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import com.gregmking.earnest.data.serialOrder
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
    val seasons: List<Int> = emptyList(),
    /** Effective auto-download state for this show (per-show override or global default). */
    val autoDownloadEffective: Boolean = false,
    val globalAutoDownload: Boolean = false,
)

@HiltViewModel(assistedFactory = ShowViewModel.Factory::class)
class ShowViewModel @AssistedInject constructor(
    @Assisted private val showId: Long,
    private val repository: PodcastRepository,
    private val settings: SettingsRepository,
    private val downloads: DownloadRepository,
) : ViewModel() {
    val search = MutableStateFlow("")
    val season = MutableStateFlow<Int?>(null)
    private val oldestFirst = MutableStateFlow<Boolean?>(null)
    private val hidePlayed = MutableStateFlow(false)

    /** Refreshing the feed: true while it runs; [refreshFailed] if it couldn't be read. */
    val refreshing = MutableStateFlow(false)
    val refreshFailed = MutableStateFlow(false)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val matches = search.flatMapLatest { input ->
        val term = input.trim()
        if (term.isBlank()) flowOf(term to emptySet())
        else repository.matchingNotes(showId, term).map { term to it.toSet() }
    }

    val state: StateFlow<ShowState?> = combine(
        repository.show(showId), repository.episodeList(showId), combine(oldestFirst, matches, season, ::Triple),
        hidePlayed, settings.autoDownload,
    ) { show, episodes, filters, hide, globalAuto ->
        val (order, match, seasonNumber) = filters
        val (query, notes) = match
        val archive = if (show?.serial == true) episodes.sortedWith(serialOrder).asReversed() else episodes
        val oldest = order ?: (show?.serial == true)
        val shown = archive.filter {
            (!hide || !it.played) && (seasonNumber == null || it.season == seasonNumber) &&
                (it.title.contains(query, true) || it.id in notes)
        }
        ShowState(
            show, if (oldest) shown.asReversed() else shown, oldest, hide, episodes.size,
            seasons = episodes.mapNotNull { it.season }.distinct().sorted(),
            latest = if (show?.serial == true) archive.lastOrNull { !it.played && it.type != "trailer" }
                ?: archive.lastOrNull { it.type != "trailer" } ?: archive.lastOrNull() else episodes.firstOrNull { it.type != "trailer" } ?: episodes.firstOrNull(),
            cadence = cadence(episodes.filter { it.type == null || it.type == "full" }.map { it.publishedAt }),
            autoDownloadEffective = show?.autoDownload ?: globalAuto,
            globalAutoDownload = globalAuto,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        // A show not checked in the last hour is checked when you open it.
        viewModelScope.launch {
            val show = repository.show(showId).first() ?: return@launch
            if (System.currentTimeMillis() - show.refreshedAt > TimeUnit.HOURS.toMillis(1)) refresh()
        }
    }

    fun setSpeed(speed: Float?) {
        viewModelScope.launch { repository.setSpeed(showId, speed) }
    }

    fun setSkip(intro: Boolean, seconds: Int) {
        viewModelScope.launch { repository.setSkip(showId, intro, seconds) }
    }

    val prompt = MutableStateFlow<LoginRequired?>(null)
    fun refresh() = refresh(null)

    fun refresh(login: FeedLogin?) {
        if (refreshing.value) return
        viewModelScope.launch {
            refreshing.value = true
            refreshFailed.value = false
            try {
                // Episodes that arrive here would otherwise miss the background check's auto-download.
                downloads.enqueueAutoDownloads(repository.refreshWithNewIds(showId, login))
            } catch (e: LoginRequired) {
                prompt.value = e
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

    fun setAutoDownload(enabled: Boolean?) {
        viewModelScope.launch { repository.setShowAutoDownload(showId, enabled) }
    }

    fun setOldestFirst(value: Boolean) { oldestFirst.value = value }
    fun setHidePlayed(value: Boolean) { hidePlayed.value = value }

    @AssistedFactory
    interface Factory {
        fun create(showId: Long): ShowViewModel
    }
}
