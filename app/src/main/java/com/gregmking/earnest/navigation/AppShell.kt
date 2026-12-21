package com.gregmking.earnest.navigation

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailDefaults
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.window.core.layout.WindowSizeClass
import com.gregmking.earnest.R
import com.gregmking.earnest.core.design.page
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.motion.Motion
import com.gregmking.earnest.core.motion.rememberExitFadeNavEntryDecorator
import com.gregmking.earnest.core.ui.DownloadState
import com.gregmking.earnest.core.ui.EarnestSnackbarHost
import com.gregmking.earnest.core.ui.FitText
import com.gregmking.earnest.core.ui.LocalDownloads
import com.gregmking.earnest.core.ui.LocalNowPlaying
import com.gregmking.earnest.core.ui.LocalSnackbarHostState
import com.gregmking.earnest.data.backup.Transfer
import com.gregmking.earnest.data.backup.TransferResult
import com.gregmking.earnest.feature.episode.EpisodeScreen
import com.gregmking.earnest.feature.home.DownloadsScreen
import com.gregmking.earnest.feature.home.HistoryTab
import com.gregmking.earnest.feature.home.NewTab
import com.gregmking.earnest.feature.home.SavedScreen
import com.gregmking.earnest.feature.home.ShowsTab
import com.gregmking.earnest.feature.player.LocalPlayerActions
import com.gregmking.earnest.feature.player.MiniPlayer
import com.gregmking.earnest.feature.player.NowPlayingScreen
import com.gregmking.earnest.feature.player.PlayerActions
import com.gregmking.earnest.feature.player.PlayerViewModel
import com.gregmking.earnest.feature.player.rememberNowPlaying
import com.gregmking.earnest.feature.search.LocalPodcastSearch
import com.gregmking.earnest.feature.search.PodcastSearch
import com.gregmking.earnest.feature.search.PodcastSearchView
import com.gregmking.earnest.feature.settings.LicensesScreen
import com.gregmking.earnest.feature.settings.SettingsScreen
import com.gregmking.earnest.feature.settings.TransfersViewModel
import com.gregmking.earnest.feature.settings.message
import com.gregmking.earnest.feature.settings.rememberTransferActions
import com.gregmking.earnest.feature.show.ShowScreen
import com.gregmking.earnest.feature.stats.RecapScreen
import com.gregmking.earnest.feature.stats.StatsScreen
import com.gregmking.earnest.feature.transcript.TranscriptScreen
import com.gregmking.earnest.feature.transcript.TranscriptViewModel
import com.gregmking.earnest.feature.welcome.WelcomeScreen
import com.gregmking.earnest.feature.welcome.WelcomeViewModel
import com.gregmking.earnest.playback.episodeId
import com.gregmking.earnest.playback.togglePlay
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * The app frame: tabs in a bottom bar (or a rail on wide windows), the shared search, page
 * transitions with predictive back, edge-to-edge content, the mini player above the bar, and
 * Now Playing over everything.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppShell(
    /** Opens Now Playing each time it goes up. */
    openNowPlaying: Int = 0,
    /** Opens search each time it goes up. */
    openSearch: Int = 0,
    sharedFeed: String? = null,
    document: android.net.Uri? = null,
    consumed: () -> Unit = {},
    /** Opens an episode page from a new-episode notification. */
    openEpisode: Pair<Int, Long>? = null,
    welcome: WelcomeViewModel = hiltViewModel(),
    playerVm: PlayerViewModel = hiltViewModel(),
    transfers: TransfersViewModel = hiltViewModel(),
) {
    LaunchedEffect(playerVm) { playerVm.connect() }
    val player by playerVm.player.collectAsStateWithLifecycle()
    val nowPlaying = rememberNowPlaying(player)
    // Read only by the rows and buttons that show it, so a new percent doesn't recompose the shell.
    val activeDownloads = playerVm.activeDownloads.collectAsStateWithLifecycle()
    val downloadState = remember(activeDownloads) { DownloadState { activeDownloads.value } }
    val skipAdButton by playerVm.skipAdButton.collectAsStateWithLifecycle()
    val miniAds by remember(nowPlaying.episodeId) { playerVm.adBreaks(nowPlaying.episodeId) }.collectAsStateWithLifecycle(emptyList())
    val transcriptReady by remember(nowPlaying.episodeId) { playerVm.transcriptReady(nowPlaying.episodeId) }.collectAsStateWithLifecycle(false)
    // Whenever the playing episode has a complete timed transcript (fetched automatically from its
    // feed or transcribed on-device) and Earnest is on screen, run on-device ad & chapter analysis.
    LaunchedEffect(nowPlaying.episodeId, transcriptReady, skipAdButton) {
        val id = nowPlaying.episodeId
        if (id != null && transcriptReady) playerVm.analyzeTranscript(id)
    }
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    val backStack = rememberNavBackStack(NewRoute)
    val current = backStack.lastOrNull()
    // The newest tab root in the stack is the selected tab.
    val currentTab = backStack.asReversed().firstNotNullOfOrNull { key -> Tab.entries.firstOrNull { it.route == key } }
        ?: Tab.New
    // The bar stays on tabs and their pages; full-screen pages (Settings, Recap) hide it.
    val showNav = current !is SettingsRoute && current !is LicensesRoute && current !is RecapRoute
    val searchState = rememberSearchBarState()
    val searchField = rememberTextFieldState()
    val search = remember(searchState, searchField) { PodcastSearch(searchState, searchField) }
    // How many pages were open when a search result was: back down to that many, the results return.
    var resultsUnder by rememberSaveable { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val snackbar = remember { SnackbarHostState() }
    // Now Playing covers the app's snackbars, so it has its own.
    val playerSnackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    val playerActions = remember(playerVm, resources, backStack, searchState) {
        PlayerActions(
            play = { id, start -> playerVm.play(id, start) },
            togglePause = { playerVm.player.value?.togglePlay() },
            playNew = playerVm::playNew,
            playNext = { id ->
                if (playerVm.playNext(id)) scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    snackbar.showSnackbar(resources.getString(R.string.playing_next), duration = SnackbarDuration.Short)
                }
            },
            addToUpNext = { id ->
                if (playerVm.addToUpNext(id)) scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar(
                        resources.getString(R.string.playing_next),
                        actionLabel = resources.getString(R.string.undo),
                        duration = SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) playerVm.removeFromUpNext(id) {}
                }
            },
            removeFromUpNext = { id ->
                playerVm.removeFromUpNext(id) { at ->
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        val result = snackbar.showSnackbar(
                            resources.getString(R.string.removed_from_up_next),
                            actionLabel = resources.getString(R.string.undo),
                            duration = SnackbarDuration.Short,
                        )
                        if (result == SnackbarResult.ActionPerformed) playerVm.insertUpNext(id, at)
                    }
                }
            },
            markBefore = playerVm::markBefore,
            unfollow = { id ->
                playerVm.unfollow(id) { before ->
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        val result = snackbar.showSnackbar(
                            resources.getString(R.string.unfollowed, before.title),
                            actionLabel = resources.getString(R.string.undo),
                            duration = SnackbarDuration.Short,
                        )
                        if (result == SnackbarResult.ActionPerformed) playerVm.undoUnfollow(before)
                    }
                }
            },
            setPlayed = { id, played ->
                playerVm.setPlayed(id, played) { before ->
                    // The row may have just left the list, so there has to be a way back.
                    if (played && !before.played) scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        val result = snackbar.showSnackbar(
                            resources.getString(R.string.marked_played),
                            actionLabel = resources.getString(R.string.undo),
                            duration = SnackbarDuration.Short,
                        )
                        if (result == SnackbarResult.ActionPerformed) playerVm.undoPlayed(before)
                    }
                }
            },
            positionOf = { id -> playerVm.player.value?.takeIf { it.currentMediaItem?.episodeId == id }?.currentPosition },
            openShow = { id ->
                val searching = searchState.currentValue == SearchBarValue.Expanded
                if (backStack.lastOrNull() != ShowRoute(id)) {
                    if (searching) resultsUnder = backStack.size
                    backStack.add(ShowRoute(id))
                }
                // The page opens under search.
                if (searching) scope.launch { searchState.animateToCollapsed() }
            },
            setSaved = { id, saved ->
                playerVm.setSaved(id, saved) { before ->
                    scope.launch {
                        val host = if (playerOpen) playerSnackbar else snackbar
                        host.currentSnackbarData?.dismiss()
                        if (!saved && before.isSaved) {
                            val result = host.showSnackbar(
                                resources.getString(R.string.removed_from_saved),
                                actionLabel = resources.getString(R.string.undo),
                                duration = SnackbarDuration.Short,
                            )
                            if (result == SnackbarResult.ActionPerformed) playerVm.undoSaved(before)
                        } else if (saved && !before.isSaved) {
                            host.showSnackbar(resources.getString(R.string.saved_episode), duration = SnackbarDuration.Short)
                        }
                    }
                }
            },
            download = { id ->
                playerVm.download(id) { waiting ->
                    scope.launch {
                        val host = if (playerOpen) playerSnackbar else snackbar
                        host.currentSnackbarData?.dismiss()
                        if (!waiting) {
                            host.showSnackbar(resources.getString(R.string.download_started), duration = SnackbarDuration.Short)
                        } else {
                            val result = host.showSnackbar(
                                resources.getString(R.string.download_waiting),
                                actionLabel = resources.getString(R.string.download_now),
                                duration = SnackbarDuration.Long,
                            )
                            if (result == SnackbarResult.ActionPerformed) playerVm.downloadAnyway(id)
                        }
                    }
                }
            },
            cancelDownload = { id -> playerVm.cancelDownload(id) },
            removeDownload = { id ->
                playerVm.removeDownload(id)
                scope.launch {
                    val host = if (playerOpen) playerSnackbar else snackbar
                    host.currentSnackbarData?.dismiss()
                    host.showSnackbar(resources.getString(R.string.download_removed), duration = SnackbarDuration.Short)
                }
            },
        )
    }
    LaunchedEffect(openNowPlaying) {
        if (openNowPlaying == 0) return@LaunchedEffect
        playerOpen = true
        // Search is a window of its own, over the player.
        if (searchState.currentValue == SearchBarValue.Expanded) searchState.animateToCollapsed()
        // Nothing came to play (Play new, with nothing new): don't open over a later episode.
        delay(5_000)
        if (playerVm.player.value?.currentMediaItem == null) playerOpen = false
    }
    // Now Playing is mostly on screen: the app underneath is hidden from TalkBack, which would
    // otherwise wander into it.
    var playerCovers by remember { mutableStateOf(false) }
    // Wide windows (landscape, unfolded, tablets) get a navigation rail at the side instead of
    // the bar along the bottom.
    val wide = currentWindowAdaptiveInfoV2().windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)

    // Page transitions: forward pages fade and grow in, back pages shrink away; during a
    // predictive back swipe the page follows the gesture.
    // Effects springs only: a page scaling with overshoot reads as a bounce, not a fade-through.
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val fastEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    // Each tab's place in its list, kept while the tab itself is off the stack.
    val lists = Tab.entries.map { key(it) { rememberLazyListState() } }
    // Like Google's own apps: New is the start destination, so back from another tab returns to
    // New before leaving the app.
    fun selectTab(tab: Tab) {
        if (backStack.lastOrNull() == tab.route) {
            // Already there: back to the top.
            scope.launch { lists[tab.ordinal].animateScrollToItem(0) }
            return
        }
        haptics.tick()
        resultsUnder = 0
        searchField.clearText()
        backStack.clear()
        backStack.add(NewRoute)
        if (tab != Tab.New) backStack.add(tab.route)
    }
    fun push(route: NavKey) = backStack.add(route)
    fun pushResult(route: NavKey) { resultsUnder = backStack.size; push(route) }
    // Never the last page: a second tap on a back arrow, landing before the first has finished,
    // would otherwise empty the stack, which navigation can't show.
    fun pop() { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) }
    fun findShow() { resultsUnder = 0; scope.launch { searchState.animateToExpanded() } }

    LaunchedEffect(openSearch) {
        if (openSearch == 0) return@LaunchedEffect
        playerOpen = false
        // Search opens from a tab's search bar.
        while (backStack.size > 1 && Tab.entries.none { it.route == backStack.last() }) backStack.removeAt(backStack.lastIndex)
        welcome.done()
        if (sharedFeed != null) searchField.setTextAndPlaceCursorAtEnd(sharedFeed)
        findShow()
        consumed()
    }
    LaunchedEffect(openEpisode) {
        val id = openEpisode?.second ?: return@LaunchedEffect
        playerOpen = false
        val searching = searchState.currentValue == SearchBarValue.Expanded
        if (backStack.lastOrNull() != EpisodeRoute(id)) {
            // Back returns to the search, as from one of its results.
            if (searching) resultsUnder = backStack.size
            push(EpisodeRoute(id))
        }
        // The page opens under search.
        if (searching) searchState.animateToCollapsed()
    }

    // Leaving search starts the next one afresh, unless it was to look at a result.
    LaunchedEffect(searchState) {
        snapshotFlow { searchState.currentValue }.drop(1).collect { if (it == SearchBarValue.Collapsed && resultsUnder == 0) searchField.clearText() }
    }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(searchState) {
        snapshotFlow { resultsUnder > 0 && backStack.size <= resultsUnder }.filter { it }.collect {
            resultsUnder = 0
            searchState.animateToExpanded()
            // Back to the results, not to typing.
            keyboard?.hide()
        }
    }

    CompositionLocalProvider(
        LocalPodcastSearch provides search,
        LocalSnackbarHostState provides snackbar,
        LocalNowPlaying provides nowPlaying,
        LocalDownloads provides downloadState,
        LocalPlayerActions provides playerActions,
    ) {
    // Surface provides the page color and the matching content color for everything below.
    Surface(color = MaterialTheme.colorScheme.page, modifier = Modifier.fillMaxSize().semantics { if (playerCovers) hideFromAccessibility() }) {
    Row(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = wide && showNav,
            enter = expandHorizontally(Motion.surface()),
            exit = shrinkHorizontally(Motion.surface()),
        ) {
            WideNavigationRail(
                colors = WideNavigationRailDefaults.colors(containerColor = MaterialTheme.colorScheme.page),
                arrangement = Arrangement.Center,
            ) {
                Tab.entries.forEach { tab ->
                    val selected = tab == currentTab
                    WideNavigationRailItem(
                        selected = selected,
                        onClick = { selectTab(tab) },
                        icon = { Icon(painterResource(if (selected) tab.selectedIcon else tab.icon), contentDescription = null) },
                        label = { FitText(stringResource(tab.label)) },
                        railExpanded = false,
                    )
                }
            }
        }
        // System bars + display cutouts without IME, so a keyboard doesn't push the bar up.
        val barInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        Scaffold(
            containerColor = MaterialTheme.colorScheme.page,
            // Include display cutouts in horizontal padding so pages clear the camera in landscape.
            contentWindowInsets = barInsets,
            // The rail already keeps clear of the side the system bars or cutout are on.
            modifier = if (wide && showNav) Modifier.consumeWindowInsets(barInsets.only(WindowInsetsSides.Start)) else Modifier,
            snackbarHost = { EarnestSnackbarHost(snackbar) },
            bottomBar = {
                Column {
                    if (current !is RecapRoute) player?.let { p ->
                        // Without the bar below it, the card keeps clear of the system navigation itself.
                        MiniPlayer(
                            p, expanded = playerOpen, onOpen = { playerOpen = true },
                            modifier = if (showNav && !wide) Modifier else Modifier.navigationBarsPadding(),
                            ads = if (!skipAdButton) emptyList() else miniAds,
                            onSkipAd = playerVm::skipAd,
                        )
                    }
                    AnimatedVisibility(
                        visible = showNav && !wide,
                        enter = expandVertically(Motion.surface()),
                        exit = shrinkVertically(Motion.surface()),
                    ) {
                        ShortNavigationBar {
                            Tab.entries.forEach { tab ->
                                val selected = tab == currentTab
                                ShortNavigationBarItem(
                                    selected = selected,
                                    onClick = { selectTab(tab) },
                                    icon = { Icon(painterResource(if (selected) tab.selectedIcon else tab.icon), contentDescription = null) },
                                    label = { FitText(stringResource(tab.label)) },
                                )
                            }
                        }
                    }
                }
            },
        ) { padding ->
            NavDisplay(
                backStack = backStack,
                onBack = { pop() },
                transitionSpec = {
                    (fadeIn(effects) + scaleIn(effects, initialScale = 0.96f)) togetherWith ExitTransition.None
                },
                popTransitionSpec = {
                    fadeIn(effects) togetherWith scaleOut(effects, targetScale = 0.96f)
                },
                // Android's predictive back design guidance for full-screen pages; see Motion.PredictiveBack.
                predictivePopTransitionSpec = { _ ->
                    val back = Motion.PredictiveBack
                    (fadeIn(back.fadeIn()) + scaleIn(back.scale(), initialScale = back.ENTER_SCALE)) togetherWith
                        scaleOut(back.scale(), targetScale = back.EXIT_SCALE)
                },
                // The leaving page's fade lives here, so it can let touches through once faded.
                entryDecorators = listOf(
                    rememberExitFadeNavEntryDecorator(fastEffects, Motion.PredictiveBack.fadeOut()),
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
                entryProvider = entryProvider {
                    entry<NewRoute> { NewTab(padding, onSettings = { push(SettingsRoute) }, onFindShow = ::findShow, onOpenEpisode = { push(EpisodeRoute(it)) }, listState = lists[Tab.New.ordinal]) }
                    entry<ShowsRoute> {
                        ShowsTab(
                            padding,
                            onSettings = { push(SettingsRoute) },
                            onFindShow = ::findShow,
                            onOpenShow = { push(ShowRoute(it)) },
                            onOpenSaved = { push(SavedRoute) },
                            onOpenDownloads = { push(DownloadsRoute) },
                            listState = lists[Tab.Shows.ordinal],
                        )
                    }
                    entry<SavedRoute> { SavedScreen(padding, onBack = ::pop, onOpenEpisode = { push(EpisodeRoute(it)) }) }
                    entry<DownloadsRoute> { DownloadsScreen(padding, onBack = ::pop, onOpenEpisode = { push(EpisodeRoute(it)) }) }
                    entry<HistoryRoute> {
                        HistoryTab(
                            padding,
                            onSettings = { push(SettingsRoute) },
                            onOpenEpisode = { push(EpisodeRoute(it)) },
                            onOpenStats = { push(StatsRoute) },
                            listState = lists[Tab.History.ordinal],
                        )
                    }
                    entry<StatsRoute> {
                        StatsScreen(
                            padding,
                            onBack = ::pop,
                            onOpenShow = { push(ShowRoute(it)) },
                            onRecap = { push(RecapRoute(it)) },
                        )
                    }
                    entry<RecapRoute> {
                        RecapScreen(
                            year = it.year,
                            onClose = ::pop,
                            onOpenShow = { id -> pop(); push(ShowRoute(id)) },
                        )
                    }
                    entry<ShowRoute> { route ->
                        BoxWithConstraints(Modifier.fillMaxSize()) {
                            val split = showAlongsideLibrary(maxWidth, maxHeight,
                                currentWindowAdaptiveInfoV2().windowPosture.hingeList.any { it.isSeparating })
                            Row(Modifier.fillMaxSize()) {
                                if (split) {
                                    Box(Modifier.width(360.dp)) {
                                        ShowsTab(
                                            padding,
                                            onSettings = { push(SettingsRoute) },
                                            onFindShow = ::findShow,
                                            onOpenShow = { id ->
                                                if (backStack.lastOrNull() == route && route.showId != id) {
                                                    backStack[backStack.lastIndex] = ShowRoute(id)
                                                }
                                            },
                                            onOpenSaved = { push(SavedRoute) },
                                            onOpenDownloads = { push(DownloadsRoute) },
                                        )
                                    }
                                    VerticalDivider()
                                }
                                Box(Modifier.weight(1f)) {
                                    ShowScreen(route.showId, padding, onBack = ::pop, onOpenEpisode = { id -> push(EpisodeRoute(id)) })
                                }
                            }
                        }
                    }
                    entry<EpisodeRoute> { EpisodeScreen(it.episodeId, padding, onBack = ::pop, onOpenShow = { id -> push(ShowRoute(id)) }, onOpenTranscript = { id, title -> push(TranscriptRoute(id, title)) }) }
                    entry<TranscriptRoute> { TranscriptScreen(it.episodeId, it.title, padding, onBack = ::pop) }
                    entry<SettingsRoute> { SettingsScreen(padding, onBack = ::pop, onLicenses = { push(LicensesRoute) }) }
                    entry<LicensesRoute> { LicensesScreen(padding, onBack = ::pop) }
                },
            )
        }
    }
    }
    PodcastSearchView(onOpenShow = { pushResult(ShowRoute(it)) }, onOpenEpisode = { pushResult(EpisodeRoute(it)) })

    // Now Playing rises over everything; a swipe down, Back or the arrow lowers it again.
    val transcriptVm: TranscriptViewModel = hiltViewModel()
    player?.let { p ->
        PlayerSheet(open = playerOpen, onClose = { playerOpen = false }, onCovers = { playerCovers = it }) { modifier, onScrubbing ->
            NowPlayingScreen(
                player = p,
                vm = playerVm,
                transcriptVm = transcriptVm,
                onClose = { playerOpen = false },
                onOpenEpisode = { id -> playerOpen = false; if (backStack.lastOrNull() != EpisodeRoute(id)) push(EpisodeRoute(id)) },
                onOpenShow = { id -> playerOpen = false; if (backStack.lastOrNull() != ShowRoute(id)) push(ShowRoute(id)) },
                onScrubbing = onScrubbing,
                covers = playerCovers,
                onNotAnAd = { id, ad ->
                    playerVm.notAnAd(id, ad)
                    scope.launch {
                        playerSnackbar.currentSnackbarData?.dismiss()
                        val result = playerSnackbar.showSnackbar(
                            resources.getString(R.string.marked_not_ad),
                            actionLabel = resources.getString(R.string.undo),
                            duration = SnackbarDuration.Short,
                        )
                        if (result == SnackbarResult.ActionPerformed) playerVm.undoNotAnAd(id, ad)
                    }
                },
                modifier = modifier,
            )
        }
        if (playerOpen) Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.BottomCenter) {
            EarnestSnackbarHost(playerSnackbar)
        }
    }
    // Nothing left to show: close it.
    // Nothing known yet (still connecting) isn't nothing playing.
    LaunchedEffect(player, nowPlaying.episodeId) { if (player != null && nowPlaying.episodeId == null) playerOpen = false }

    // First launch: the welcome covers the app until you pick a way in. Importing stays on it
    // until the shows are followed, then lands on New with their episodes.
    val welcomed by welcome.welcomed.collectAsStateWithLifecycle()
    // The welcome covers the app's snackbars, so it has its own.
    val welcomeSnackbar = remember { SnackbarHostState() }
    val files = rememberTransferActions(transfers, welcomeSnackbar)
    // A backup, restore or import can finish long after you've left the screen that started it.
    LaunchedEffect(transfers, resources) {
        transfers.results.collect { result ->
            // An import that followed nothing leaves you on the welcome, to try another way in.
            val stays = welcomed == false && !(result is TransferResult.Imported && result.followed > 0)
            if (result is TransferResult.Imported && !stays) welcome.done()
            val host = if (stays) welcomeSnackbar else if (playerOpen) playerSnackbar else snackbar
            // Not waited for, so a message that's still up doesn't hold back the next result.
            scope.launch { host.showSnackbar(resources.message(result)) }
        }
    }
    if (document != null) androidx.compose.material3.AlertDialog(
        onDismissRequest = consumed,
        title = { androidx.compose.material3.Text(stringResource(R.string.import_opml)) },
        text = { androidx.compose.material3.Text(stringResource(R.string.confirm_import)) },
        confirmButton = { androidx.compose.material3.TextButton({ transfers.importOpml(document); consumed() }) {
            androidx.compose.material3.Text(stringResource(R.string.import_opml))
        } },
        dismissButton = { androidx.compose.material3.TextButton(consumed) { androidx.compose.material3.Text(stringResource(R.string.cancel)) } },
    )
    AnimatedVisibility(visible = welcomed == false, enter = fadeIn(), exit = fadeOut(Motion.fade())) {
        BackHandler { welcome.done() }
        WelcomeScreen(
            importing = files.running == Transfer.ImportOpml,
            onFindShow = { welcome.done(); findShow() },
            onImport = files.importOpml,
            snackbar = welcomeSnackbar,
        )
    }
    }
}

/** Available width excludes the navigation rail. Keep the detail pane usable when resized. */
internal fun showAlongsideLibrary(width: androidx.compose.ui.unit.Dp, height: androidx.compose.ui.unit.Dp, separating: Boolean) =
    width >= 736.dp && height >= 480.dp && !separating
