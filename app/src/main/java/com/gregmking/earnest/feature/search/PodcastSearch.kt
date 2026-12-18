package com.gregmking.earnest.feature.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.AppBarWithSearch
import androidx.compose.material3.ExpandedFullScreenSearchBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarState
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gregmking.earnest.R
import com.gregmking.earnest.core.design.isDark
import com.gregmking.earnest.core.design.listItem
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.motion.Motion
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.Artwork
import com.gregmking.earnest.core.ui.EarnestSnackbarHost
import com.gregmking.earnest.core.ui.LocalSnackbarHostState
import com.gregmking.earnest.core.ui.MagneticStackState
import com.gregmking.earnest.core.ui.SegmentGap
import com.gregmking.earnest.core.ui.authorIfNotTitle
import com.gregmking.earnest.core.ui.count
import com.gregmking.earnest.core.ui.highlight
import com.gregmking.earnest.core.ui.queryWords
import com.gregmking.earnest.core.ui.rememberMagneticStackState
import com.gregmking.earnest.core.ui.segmentShape
import com.gregmking.earnest.data.db.EpisodeWithShow
import com.gregmking.earnest.data.search.SearchResult
import com.gregmking.earnest.feature.episodes.EpisodeRow
import com.gregmking.earnest.feature.episodes.sectionHeader
import kotlinx.coroutines.launch

/**
 * The podcast search shared by the tabs: Material's app bar with search on each tab, which expands
 * into a full-screen search view. One [state] and query for the whole app, so the bar a tab shows
 * and the view it opens stay in step.
 */
@Stable
class PodcastSearch(val state: SearchBarState, val field: TextFieldState)

val LocalPodcastSearch = staticCompositionLocalOf<PodcastSearch> { error("No PodcastSearch provided") }

/** The top of every tab: the search bar, and Settings beside it. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PodcastSearchBar(onSettings: () -> Unit) {
    val search = LocalPodcastSearch.current
    AppBarWithSearch(
        state = search.state,
        inputField = { SearchField(search) },
        actions = {
            IconButton(onClick = onSettings, shapes = IconButtonDefaults.shapes()) {
                Icon(painterResource(AppIcons.Settings), contentDescription = stringResource(R.string.settings))
            }
        },
        colors = SearchBarDefaults.appBarWithSearchColors(appBarContainerColor = Color.Transparent),
        // The tab already keeps clear of the status bar.
        windowInsets = WindowInsets(0),
    )
}

/**
 * The full-screen search view the bar expands into: shows from Podcast Index, with a Follow
 * button on each, then matching episodes from the shows you follow. A pasted feed address can be
 * added directly. Tapping a show opens its page through [onOpenShow]. Chips narrow the results to
 * podcasts or to your own episodes, which are searched without sending anything.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PodcastSearchView(onOpenShow: (Long) -> Unit, onOpenEpisode: (Long) -> Unit, vm: SearchViewModel = hiltViewModel()) {
    val search = LocalPodcastSearch.current
    val state by vm.state.collectAsStateWithLifecycle()
    val followed by vm.followed.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val stack = rememberMagneticStackState()
    val filter by vm.scope.collectAsStateWithLifecycle()
    // Kept here, not in the view, so coming back from a result finds the list where you left it.
    val listState = rememberLazyListState()
    val haptics = rememberHaptics()
    var problem by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(search.field) {
        var query = search.field.text.toString()
        vm.setQuery(query)
        snapshotFlow { search.field.text.toString() }.collect {
            if (it == query) return@collect
            query = it
            problem = null
            listState.requestScrollToItem(0)
            vm.setQuery(it)
        }
    }
    LaunchedEffect(vm) {
        vm.eventFlow.collect { event ->
            when (event) {
                is SearchEvent.Open -> {
                    keyboard?.hide()
                    onOpenShow(event.showId)
                    search.state.animateToCollapsed()
                }
                is SearchEvent.Failed -> problem = if (event.notAFeed) R.string.not_a_feed else R.string.show_load_failed
            }
        }
    }

    ExpandedFullScreenSearchBar(
        state = search.state,
        inputField = { SearchField(search) },
        // Results scroll behind the system navigation, as on the other pages.
        windowInsets = { SearchBarDefaults.fullScreenWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) },
    ) {
        SystemBarIcons()
        Box(Modifier.fillMaxSize().imePadding()) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(
                    start = 12.dp, end = 12.dp, top = 8.dp,
                    bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                ),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (state != SearchState.Idle) item(key = "scope") {
                    Row(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((option, label) in listOf(SearchScope.Podcasts to R.string.search_podcasts, SearchScope.YourEpisodes to R.string.search_scope_episodes)) {
                            FilterChip(
                                selected = filter == option,
                                onClick = { haptics.tick(); listState.requestScrollToItem(0); vm.setScope(option.takeIf { filter != it }) },
                                label = { Text(stringResource(label)) },
                                leadingIcon = if (filter == option) { { Icon(painterResource(AppIcons.Check), contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) } } else null,
                            )
                        }
                    }
                }
                problem?.let { message -> item(key = "problem") { Notice(stringResource(message), Modifier.animateItem()) } }
                when (val s = state) {
                    SearchState.Idle -> item(key = "intro") {
                        Text(
                            stringResource(R.string.search_intro),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 24.dp),
                        )
                    }
                    SearchState.Loading -> item(key = "loading") {
                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                    }
                    is SearchState.Results -> {
                        val words = queryWords(s.query)
                        s.feedUrl?.let { url -> addByUrl(url, url in busy) { vm.open(url) } }
                        if (s.shows.isNotEmpty()) {
                            sectionHeader("shows-header") { stringResource(R.string.search_podcasts) }
                            itemsIndexed(s.shows, key = { _, r -> "show:" + r.feedUrl }) { i, result ->
                                ResultRow(
                                    result = result, index = i, count = s.shows.size, words = words,
                                    followed = result.feedUrl in followed, busy = result.feedUrl in busy,
                                    onClick = { vm.open(result.feedUrl) },
                                    onFollow = { vm.setFollowed(result.feedUrl, it) },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        } else if (s.feedUrl == null && s.scope != SearchScope.YourEpisodes) item(key = "none") {
                            Notice(stringResource(R.string.search_no_results, s.query))
                        } else if (s.scope == SearchScope.YourEpisodes && s.episodes.isEmpty()) item(key = "none") {
                            Notice(stringResource(R.string.search_no_episodes, s.query))
                        }
                        yourEpisodes(s.episodes, words, stack, onOpenEpisode = { id -> scope.launch { keyboard?.hide(); onOpenEpisode(id); search.state.animateToCollapsed() } })
                    }
                    is SearchState.Failed -> {
                        s.feedUrl?.let { url -> addByUrl(url, url in busy) { vm.open(url) } }
                        if (s.feedUrl == null) item(key = "failed") {
                            Notice(stringResource(if (s.reason == SearchState.Reason.NotConfigured) R.string.search_not_configured else R.string.search_failed))
                        }
                        yourEpisodes(s.episodes, queryWords(s.query), stack, onOpenEpisode = { id -> scope.launch { keyboard?.hide(); onOpenEpisode(id); search.state.animateToCollapsed() } })
                    }
                }
                item(key = "privacy") { PrivacyNote(Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp)) }
            }
            // Messages from here (Undo) show over the results; the app's own host is underneath them.
            EarnestSnackbarHost(LocalSnackbarHostState.current, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp))
        }
    }
}

/** Search opens in a window of its own, which doesn't follow the app's theme for its status bar icons. */
@Composable
private fun SystemBarIcons() {
    val view = LocalView.current
    val dark = MaterialTheme.colorScheme.isDark
    DisposableEffect(view, dark) {
        (view.parent as? DialogWindowProvider)?.window?.let { WindowCompat.getInsetsController(it, view) }?.run {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        onDispose {}
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun LazyListScope.addByUrl(url: String, busy: Boolean, onClick: () -> Unit) = item(key = "url") {
    Surface(shape = segmentShape(0, 1), color = MaterialTheme.colorScheme.listItem, modifier = Modifier.fillMaxWidth().padding(bottom = SegmentGap)) {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = !busy, onClick = onClick).heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(painterResource(AppIcons.Add), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.search_add_by_url), style = MaterialTheme.typography.titleMedium)
                Text(url, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (busy) LoadingIndicator(Modifier.size(32.dp))
        }
    }
}

private fun LazyListScope.yourEpisodes(episodes: List<EpisodeWithShow>, words: List<String>, stack: MagneticStackState, onOpenEpisode: (Long) -> Unit) {
    if (episodes.isEmpty()) return
    sectionHeader("episodes-header") { stringResource(R.string.search_your_episodes) }
    itemsIndexed(episodes, key = { _, e -> "episode:" + e.episode.id }) { i, e ->
        EpisodeRow(e, i, episodes.size, stack, onClick = { onOpenEpisode(e.episode.id) }, highlight = words, modifier = Modifier.animateItem())
    }
}

/** A show from search: artwork, name, who makes it, and a Follow toggle. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ResultRow(
    result: SearchResult,
    index: Int,
    count: Int,
    words: List<String>,
    followed: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
    onFollow: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val details = listOfNotNull(
        authorIfNotTitle(result.author, result.title),
        result.category,
        result.episodeCount?.let { count(R.plurals.episode_count, it) },
    ).joinToString(" · ")
    Surface(shape = segmentShape(index, count), color = MaterialTheme.colorScheme.listItem, modifier = modifier.fillMaxWidth().padding(bottom = SegmentGap)) {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = !busy, onClick = onClick).heightIn(min = 80.dp).padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Artwork(result.imageUrl, 56.dp)
            Column(Modifier.weight(1f)) {
                Text(highlight(result.title, words, MaterialTheme.colorScheme.primary), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (details.isNotEmpty()) Text(
                    details,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                if (busy) {
                    LoadingIndicator(Modifier.size(32.dp))
                } else {
                    FilledTonalIconToggleButton(
                        checked = followed,
                        onCheckedChange = { if (it) haptics.follow() else haptics.toggle(false); onFollow(it) },
                        shapes = IconButtonDefaults.toggleableShapes(),
                    ) {
                        Icon(
                            painterResource(if (followed) AppIcons.Check else AppIcons.Add),
                            contentDescription = stringResource(if (followed) R.string.following else R.string.follow),
                        )
                    }
                }
            }
        }
    }
}

/** A short message in the results: nothing found, or something went wrong. */
@Composable
private fun Notice(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp),
    )
}

/** What search sends, under every set of results. */
@Composable
fun PrivacyNote(modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(
            painterResource(AppIcons.Lock),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Text(
            stringResource(R.string.search_privacy),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The query field, in both the bar and the view: back arrow and clear button while expanded. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SearchField(search: PodcastSearch) {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val expanded = search.state.currentValue == SearchBarValue.Expanded
    SearchBarDefaults.InputField(
        textFieldState = search.field,
        searchBarState = search.state,
        onSearch = { keyboard?.hide() },
        placeholder = { Text(stringResource(R.string.search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = {
            if (expanded) {
                IconButton(onClick = { scope.launch { search.state.animateToCollapsed() } }, shapes = IconButtonDefaults.shapes()) {
                    Icon(painterResource(AppIcons.ArrowBack), contentDescription = stringResource(R.string.back))
                }
            } else {
                Icon(painterResource(AppIcons.Search), contentDescription = null)
            }
        },
        trailingIcon = {
            AnimatedVisibility(
                visible = expanded && search.field.text.isNotEmpty(),
                enter = scaleIn(Motion.component(), initialScale = 0.7f) + fadeIn(Motion.fade()),
                exit = scaleOut(Motion.component(), targetScale = 0.7f) + fadeOut(Motion.fade()),
            ) {
                IconButton(onClick = { search.field.clearText() }, shapes = IconButtonDefaults.shapes()) {
                    Icon(painterResource(AppIcons.Close), contentDescription = stringResource(R.string.clear))
                }
            }
        },
    )
}
