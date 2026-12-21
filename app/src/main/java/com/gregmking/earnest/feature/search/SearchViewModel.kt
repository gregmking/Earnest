package com.gregmking.earnest.feature.search

import kotlinx.coroutines.isActive
import androidx.lifecycle.ViewModel
import com.gregmking.earnest.data.network.LoginRequired
import com.gregmking.earnest.data.network.FeedLogin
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
import kotlinx.coroutines.flow.debounce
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
    /** The show to unfollow, found by its address. */
    data class Unfollow(val showId: Long) : SearchEvent
    data class Failed(val notAFeed: Boolean) : SearchEvent
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val index: PodcastIndex,
    private val repository: PodcastRepository,
) : ViewModel() {
    val trending = MutableStateFlow<List<SearchResult>>(emptyList())
    val categories = MutableStateFlow<List<String>>(emptyList())
    val category = MutableStateFlow<String?>(null)
    val discovering = MutableStateFlow(false)
    val configured get() = index.configured
    private var browse: kotlinx.coroutines.Job? = null

    val trendError = MutableStateFlow(false)
    val categoryError = MutableStateFlow(false)
    private var categoryJob: kotlinx.coroutines.Job? = null

    fun loadCategories() {
        if (!configured || categoryJob?.isActive == true) return
        categoryError.value = false
        categoryJob = viewModelScope.launch {
            try {
                categories.value = index.categories()
                categoryError.value = categories.value.isEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                categoryError.value = true
            }
        }
    }

    private var discoveryStarted = false

    fun ensureDiscovery() {
        if (!discoveryStarted) discover()
    }

    fun discover(selected: String? = category.value) {
        if (!configured) return
        if (categories.value.isEmpty() && !categoryError.value) loadCategories()
        discoveryStarted = true
        browse?.cancel()
        category.value = selected
        discovering.value = true
        trendError.value = false
        browse = viewModelScope.launch {
            try {
                trending.value = index.trending(selected)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                trendError.value = true
            } finally {
                if (kotlinx.coroutines.currentCoroutineContext().isActive) discovering.value = false
            }
        }
    }

    private data class Request(val text: String, val scope: SearchScope?)
    private val request = MutableStateFlow(Request("", null))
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
    val followed: StateFlow<Set<String>> = repository.followedFeedUrls()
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
            // Debounce the pair. Resetting the filter must never submit the previous local-only
            // query to the directory, even when clearing and closing search in the same frame.
            request.debounce { if (it.text.isEmpty()) 0L else 400L }.collectLatest { (q, scope) ->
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
                val address = looksLikeAddress(q)
                val feedUrl = if (address) PodcastRepository.normalizeFeedUrl(q) else null
                val episodes = repository.searchEpisodes(q)
                _state.value = try {
                    val shows = if (address) emptyList() else index.search(q)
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
        val term = text.trim()
        if (term.isEmpty()) _scope.value = null
        // A pasted feed should work even after searching just the local library.
        if (looksLikeAddress(term)) _scope.value = null
        request.value = Request(term, _scope.value)
    }

    fun setScope(scope: SearchScope?) {
        _scope.value = scope
        request.update { it.copy(scope = scope) }
    }

    /** Opens the show's page, reading its feed first if it's new to Earnest. */
    class Prompt(val request: LoginRequired, val url: String, val follow: Boolean)
    val prompt = MutableStateFlow<Prompt?>(null)

    fun open(feedUrl: String, login: FeedLogin? = null, follow: Boolean = false) = withBusy(feedUrl, follow) {
        val id = repository.openShow(feedUrl, login)
        if (follow) repository.follow(id) else events.send(SearchEvent.Open(id))
    }

    fun setFollowed(feedUrl: String, follow: Boolean) = withBusy(feedUrl, follow) {
        if (follow) repository.follow(feedUrl) else events.send(SearchEvent.Unfollow(repository.openShow(feedUrl)))
    }

    private fun withBusy(feedUrl: String, follow: Boolean, block: suspend () -> Unit) {
        if (feedUrl in _busy.value) return
        _busy.update { it + feedUrl }
        viewModelScope.launch {
            try {
                block()
            } catch (e: LoginRequired) {
                prompt.value = Prompt(e, feedUrl, follow)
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
        "://" in q || addressPrefix.containsMatchIn(q)

    private companion object {
        // Accept a bare host with a port, query or fragment as well as the conventional /feed.
        val addressPrefix = Regex("""(?i)^(?:(?:feed|itpc|podcast|pcast):|[^\s/:@]+(?:\.[^\s/.:?#@]+)+(?::\d+)?(?:[/?#]|$))""")
    }
}
