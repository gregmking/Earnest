package com.gregmking.earnest.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gregmking.earnest.data.NotAFeedException
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.db.EpisodeWithShow
import com.gregmking.earnest.data.search.PodcastIndex
import com.gregmking.earnest.data.search.SearchNotConfiguredException
import com.gregmking.earnest.data.search.SearchResult
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Narrows search to one kind of result. */
enum class SearchScope { Podcasts, YourEpisodes }

/** What the search view shows for the current query. */
sealed interface SearchState {
    /** Nothing typed yet. */
    data object Idle : SearchState
    data object Loading : SearchState
    data class Results(
        val query: String,
        val shows: List<SearchResult>,
        val episodes: List<EpisodeWithShow>,
        val scope: SearchScope?,
        /** The query looks like a feed address; offer to add it directly. */
        val feedUrl: String?,
    ) : SearchState
    data class Failed(val query: String, val reason: Reason, val feedUrl: String?, val episodes: List<EpisodeWithShow>) : SearchState
    enum class Reason { Offline, NotConfigured }
}

/** One-off results of tapping a show: open it, or say why it couldn't be. */
sealed interface SearchEvent {
    data class Open(val showId: Long) : SearchEvent
    data class Failed(val notAFeed: Boolean) : SearchEvent
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val index: PodcastIndex,
    private val repository: PodcastRepository,
) : ViewModel() {
    private val query = MutableStateFlow("")
    private val _scope = MutableStateFlow<SearchScope?>(null)

    /** The kind of result to show, or null for both. */
    val scope: StateFlow<SearchScope?> = _scope
    private val _state = MutableStateFlow<SearchState>(SearchState.Idle)

    /** The results, with your episodes among them kept current as you play or mark them. */
    val state: StateFlow<SearchState> = _state.flatMapLatest { s ->
        when {
            s is SearchState.Results && s.episodes.isNotEmpty() -> repository.live(s.episodes).map { s.copy(episodes = it) }
            s is SearchState.Failed && s.episodes.isNotEmpty() -> repository.live(s.episodes).map { s.copy(episodes = it) }
            else -> flowOf(s)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SearchState.Idle)

    /** Feeds you follow, so results can show a check. */
    val followed: StateFlow<Set<String>> = repository.followedFeedUrls().map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** The feed being opened or followed from a result, for its row's progress. */
    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    val busy: StateFlow<Set<String>> = _busy

    private val events = Channel<SearchEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    /** The last full results, so changing [scope] doesn't ask Podcast Index again. */
    private var found: SearchState.Results? = null

    init {
        viewModelScope.launch {
            // A pause in typing starts a search; choosing what to look through does so at once.
            val typed = query.map { it.trim() }.distinctUntilChanged().debounce { if (it.isEmpty()) 0L else 400L }
            combine(typed, _scope) { q, scope -> q to scope }.collectLatest { (q, scope) ->
                if (q.isEmpty()) { _state.value = SearchState.Idle; return@collectLatest }
                if (scope == SearchScope.YourEpisodes) {
                    // Only this phone is searched, so nothing is sent.
                    _state.value = SearchState.Results(q, emptyList(), repository.searchEpisodes(q), scope, feedUrl = null)
                    return@collectLatest
                }
                found?.takeIf { it.query == q }?.let {
                    _state.value = if (scope == null) it else it.copy(episodes = emptyList(), scope = scope)
                    return@collectLatest
                }
                _state.value = SearchState.Loading
                val feedUrl = q.takeIf(::looksLikeAddress)?.let(PodcastRepository::normalizeFeedUrl)
                val episodes = repository.searchEpisodes(q)
                _state.value = try {
                    val shows = if (feedUrl != null && !index.configured) emptyList() else index.search(q)
                    SearchState.Results(q, shows, episodes, scope = null, feedUrl).also { found = it }
                        .let { if (scope == null) it else it.copy(episodes = emptyList(), scope = scope) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: SearchNotConfiguredException) {
                    SearchState.Failed(q, SearchState.Reason.NotConfigured, feedUrl, episodes.takeIf { scope == null }.orEmpty())
                } catch (_: Exception) {
                    SearchState.Failed(q, SearchState.Reason.Offline, feedUrl, episodes.takeIf { scope == null }.orEmpty())
                }
            }
        }
    }

    fun setQuery(text: String) {
        query.value = text
        // The next search starts with everything again.
        if (text.isBlank()) _scope.value = null
    }

    fun setScope(scope: SearchScope?) { _scope.value = scope }

    /** Opens the show's page, reading its feed first if it's new to Earnest. */
    fun open(feedUrl: String) = withBusy(feedUrl) {
        events.send(SearchEvent.Open(repository.openShow(feedUrl)))
    }

    fun setFollowed(feedUrl: String, follow: Boolean) = withBusy(feedUrl) {
        if (follow) repository.follow(feedUrl) else repository.openShow(feedUrl).let { repository.unfollow(it) }
    }

    private fun withBusy(feedUrl: String, block: suspend () -> Unit) {
        if (feedUrl in _busy.value) return
        _busy.update { it + feedUrl }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                events.send(SearchEvent.Failed(notAFeed = e is NotAFeedException))
            } finally {
                _busy.update { it - feedUrl }
            }
        }
    }

    private fun looksLikeAddress(q: String) =
        q.contains("://") || q.startsWith("feed:", ignoreCase = true) || Regex("^[\\w-]+(\\.[\\w-]+)+(/\\S*)?$").matches(q)
}
