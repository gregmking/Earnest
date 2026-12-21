package com.gregmking.earnest.feature.show

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import com.gregmking.earnest.core.ui.openSafely
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.animation.core.animateFloatAsState
import com.gregmking.earnest.core.motion.Motion
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gregmking.earnest.R
import com.gregmking.earnest.core.design.page
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.Artwork
import com.gregmking.earnest.core.ui.ConnectedButton
import com.gregmking.earnest.core.ui.ConnectedButtons
import com.gregmking.earnest.core.ui.ConnectedToggle
import com.gregmking.earnest.core.ui.GroupedMenu
import com.gregmking.earnest.core.ui.LocalNowPlaying
import com.gregmking.earnest.core.ui.LocalSnackbarHostState
import com.gregmking.earnest.core.ui.MenuAction
import com.gregmking.earnest.core.ui.authorIfNotTitle
import com.gregmking.earnest.core.ui.count
import com.gregmking.earnest.core.ui.rememberMagneticStackState
import com.gregmking.earnest.data.db.EpisodeWithShow
import com.gregmking.earnest.data.db.ShowEntity
import com.gregmking.earnest.feature.episodes.EpisodeRow
import com.gregmking.earnest.feature.home.EmptyState
import com.gregmking.earnest.feature.player.LocalPlayerActions
import kotlinx.coroutines.launch

/**
 * A show's page: artwork, name and who makes it, Follow, what it's about, then its episodes,
 * newest first. Pull down to check the feed again.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ShowScreen(
    showId: Long,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenEpisode: (Long) -> Unit,
    vm: ShowViewModel = hiltViewModel<ShowViewModel, ShowViewModel.Factory>(key = "show-$showId") { it.create(showId) },
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val prompt by vm.prompt.collectAsStateWithLifecycle()
    prompt?.let { request ->
        com.gregmking.earnest.feature.search.FeedLoginDialog(request, { vm.prompt.value = null }) {
            vm.prompt.value = null
            vm.refresh(it)
        }
    }
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val refreshFailed by vm.refreshFailed.collectAsStateWithLifecycle()
    val show = state?.show
    val listState = rememberLazyListState()
    // The title joins the bar once the header's own title has scrolled away.
    val stack = rememberMagneticStackState()
    var titleBottom by remember(showId) { mutableStateOf(Float.POSITIVE_INFINITY) }
    var barBottom by remember { mutableStateOf(0f) }
    val titleInBar by remember(showId) { derivedStateOf { listState.firstVisibleItemIndex > 0 || titleBottom <= barBottom } }
    val titleAlpha by animateFloatAsState(if (titleInBar) 1f else 0f, Motion.fade(), label = "show-title")
    val layoutDirection = LocalLayoutDirection.current
    val page = MaterialTheme.colorScheme.page
    val playerActions = LocalPlayerActions.current
    var mark by remember { mutableStateOf<Long?>(null) }
    var searching by rememberSaveable(showId) { mutableStateOf(false) }
    val search by vm.search.collectAsStateWithLifecycle()
    val season by vm.season.collectAsStateWithLifecycle()
    val searchField = rememberTextFieldState(initialText = search)
    val searchFocus = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    LaunchedEffect(searchField.text) { vm.search.value = searchField.text.toString() }
    LaunchedEffect(searching) { if (searching) searchFocus.requestFocus() }
    fun closeSearch() {
        searchField.clearText()
        vm.search.value = ""
        focus.clearFocus()
        searching = false
    }
    BackHandler(enabled = searching) { closeSearch() }
    mark?.let { before ->
        val all = before == Long.MAX_VALUE
        AlertDialog(
            onDismissRequest = { mark = null },
            title = { Text(stringResource(if (all) R.string.mark_show else R.string.mark_older)) },
            text = { Text(stringResource(if (all) R.string.confirm_show else R.string.confirm_older)) },
            confirmButton = { TextButton({ playerActions.markBefore(showId, before); mark = null }) { Text(stringResource(R.string.mark_played)) } },
            dismissButton = { TextButton({ mark = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    var menuOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val resources = LocalResources.current
    val uriHandler = LocalUriHandler.current
    val snackbar = LocalSnackbarHostState.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val s = show ?: return@rememberLauncherForActivityResult
        if (granted) {
            haptics.toggle(true)
            vm.setNotifyNew(true)
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(resources.getString(R.string.notifications_enabled, s.title), duration = SnackbarDuration.Short)
            }
        } else {
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(resources.getString(R.string.notifications_permission_denied), duration = SnackbarDuration.Short)
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(start = contentPadding.calculateStartPadding(layoutDirection), end = contentPadding.calculateEndPadding(layoutDirection)),
    ) {
        TopAppBar(
            modifier = Modifier.onGloballyPositioned { barBottom = it.positionInWindow().y + it.size.height },
            title = {
                if (searching) {
                    val onSurface = MaterialTheme.colorScheme.onSurface
                    BasicTextField(
                        state = searchField,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth().focusRequester(searchFocus),
                        decorator = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (searchField.text.isEmpty()) {
                                    Text(
                                        stringResource(R.string.show_search),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                inner()
                            }
                        },
                    )
                } else {
                    Text(
                        show?.title.orEmpty(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.alpha(titleAlpha).then(if (titleInBar) Modifier.semantics { heading() } else Modifier.clearAndSetSemantics {}),
                    )
                }
            },
            navigationIcon = {
                IconButton(onClick = { if (searching) closeSearch() else onBack() }, shapes = IconButtonDefaults.shapes()) {
                    Icon(painterResource(AppIcons.ArrowBack), contentDescription = stringResource(R.string.back))
                }
            },
            actions = {
                if (searching) {
                    if (searchField.text.isNotEmpty()) {
                        IconButton(onClick = { searchField.clearText() }, shapes = IconButtonDefaults.shapes()) {
                            Icon(painterResource(AppIcons.Close), contentDescription = stringResource(R.string.clear))
                        }
                    }
                } else if (show != null) {
                    IconButton(onClick = { searching = true }, shapes = IconButtonDefaults.shapes()) {
                        Icon(painterResource(AppIcons.Search), contentDescription = stringResource(R.string.show_search))
                    }
                    val notifyChange: (Boolean) -> Unit = { enable ->
                        if (!enable) {
                            haptics.toggle(false)
                            vm.setNotifyNew(false)
                            scope.launch {
                                snackbar.currentSnackbarData?.dismiss()
                                snackbar.showSnackbar(resources.getString(R.string.notifications_disabled, show.title), duration = SnackbarDuration.Short)
                            }
                        } else {
                            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                haptics.toggle(true)
                                vm.setNotifyNew(true)
                                scope.launch {
                                    snackbar.currentSnackbarData?.dismiss()
                                    snackbar.showSnackbar(resources.getString(R.string.notifications_enabled, show.title), duration = SnackbarDuration.Short)
                                }
                            } else {
                                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    }
                    if (show.followed) {
                        IconToggleButton(
                            checked = show.notifyNew,
                            onCheckedChange = notifyChange,
                            shapes = IconButtonDefaults.toggleableShapes(),
                        ) {
                            Icon(
                                painterResource(if (show.notifyNew) AppIcons.NotificationsActive else AppIcons.Notifications),
                                contentDescription = stringResource(if (show.notifyNew) R.string.notifications_on else R.string.notifications_off),
                                tint = if (show.notifyNew) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(onClick = { context.startActivity(shareIntent(show)) }, shapes = IconButtonDefaults.shapes()) {
                        Icon(painterResource(AppIcons.Share), contentDescription = stringResource(R.string.share))
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }, shapes = IconButtonDefaults.shapes()) {
                            Icon(painterResource(AppIcons.MoreVert), contentDescription = stringResource(R.string.more_options))
                        }
                        val autoOn = state?.autoDownloadEffective == true && !show.autoDownloadPaused
                        GroupedMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                            groups = listOf(
                                listOfNotNull(
                                    MenuAction(R.string.mark_show, AppIcons.CheckCircle) { mark = Long.MAX_VALUE },
                                    MenuAction(R.string.refresh, AppIcons.Sync) { vm.refresh() },
                                    MenuAction(
                                        if (autoOn) R.string.show_auto_download_off else R.string.show_auto_download_on,
                                        if (autoOn) AppIcons.DownloadDone else AppIcons.Download,
                                    ) { haptics.toggle(!autoOn); vm.setAutoDownload(!autoOn) }.takeIf { show.followed },
                                ),
                                listOfNotNull(show.link?.let { link -> MenuAction(R.string.open_website, AppIcons.OpenInNew) { uriHandler.openSafely(link) } }),
                                listOfNotNull(MenuAction(R.string.unfollow, AppIcons.Remove) { playerActions.unfollow(showId) }.takeIf { show.followed }),
                            ).filter { it.isNotEmpty() },
                        )
                    }
                }
            },
            windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
            colors = TopAppBarDefaults.topAppBarColors(containerColor = page, scrolledContainerColor = page),
        )
        val current = state
        if (current != null && current.show == null) {
            EmptyState(stringResource(R.string.show_missing_title), stringResource(R.string.show_missing_message))
            return@Column
        }
        if (current?.show == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
            return@Column
        }
        val hasEpisodeArt = remember(current.episodes, current.show.imageUrl) {
            current.episodes.any { !it.imageUrl.isNullOrBlank() && it.imageUrl != current.show.imageUrl }
        }
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
                    modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                ) {
                    item(key = "header", contentType = "header") {
                        Header(current.show, current, { if (it) vm.follow() else playerActions.unfollow(showId) }, titleInBar) { titleBottom = it }
                    }
                    if (refreshFailed) item(key = "failed") {
                        Text(
                            stringResource(R.string.show_load_failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    if (current.show.followed && current.show.autoDownloadPaused) item(key = "auto-download-paused") {
                        Text(
                            stringResource(R.string.show_auto_download_paused),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                    item(key = "episodes-header", contentType = "episodes-header") {
                        EpisodesHeader(current.oldestFirst, current.hidePlayed, vm::setOldestFirst, vm::setHidePlayed)
                    }
                    if (current.seasons.isNotEmpty() || season != null) {
                        item("season-chips") {
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                FilterChip(season == null, { if (season != null) { haptics.tick(); vm.season.value = null } }, { Text(stringResource(R.string.all_seasons)) })
                                current.seasons.forEach { n ->
                                    FilterChip(season == n, { if (season != n) { haptics.tick(); vm.season.value = n } }, { Text(stringResource(R.string.season_label, n)) })
                                }
                            }
                        }
                    }
                    if (current.episodes.isEmpty()) {
                        item("no-matches") {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                                Text(stringResource(R.string.no_matches), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (search.isNotEmpty() || season != null || current.hidePlayed) {
                                    TextButton({
                                        haptics.tick()
                                        closeSearch()
                                        vm.season.value = null
                                        if (current.hidePlayed) vm.setHidePlayed(false)
                                    }) { Text(stringResource(R.string.reset_filters)) }
                                }
                            }
                        }
                    }
                    itemsIndexed(current.episodes, key = { _, e -> e.id }, contentType = { _, _ -> "episode" }) { i, episode ->
                        EpisodeRow(
                            EpisodeWithShow(episode, current.show.title, current.show.imageUrl),
                            index = i,
                            count = current.episodes.size,
                            stack = stack,
                            onClick = { onOpenEpisode(episode.id) },
                            showsShow = false,
                            onMarkOlder = { mark = episode.publishedAt },
                            showsArtwork = hasEpisodeArt,
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
    }
}

/** The cover beside the show's name, who makes it and how often; then Latest and Follow, and what it's about. */
@Composable
private fun Header(show: ShowEntity, state: ShowState, onFollow: (Boolean) -> Unit, inBar: Boolean, onTitleBottom: (Float) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val nowPlaying = LocalNowPlaying.current
    val actions = LocalPlayerActions.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Artwork(show.imageUrl, 128.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    show.title,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.onGloballyPositioned { onTitleBottom(it.positionInWindow().y + it.size.height) }
                        .then(if (inBar) Modifier.clearAndSetSemantics {} else Modifier.semantics { heading() }),
                )
                authorIfNotTitle(show.author, show.title)?.let {
                    Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                val kind = listOfNotNull(show.categoryList.firstOrNull(), state.cadence?.let { stringResource(it.label) }).joinToString(" · ")
                val episodes = if (state.totalEpisodes > 0) count(R.plurals.episode_count, state.totalEpisodes) else ""
                for (line in listOf(kind, episodes)) if (line.isNotEmpty()) {
                    Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        val follow = ConnectedButton(
            icon = if (show.followed) AppIcons.Check else AppIcons.Add,
            label = stringResource(if (show.followed) R.string.following else R.string.follow),
            feedback = { if (show.followed) it.toggle(false) else it.follow() },
            onClick = { onFollow(!show.followed) },
        )
        val latest = state.latest?.let { episode ->
            val current = nowPlaying.isCurrent(episode.id)
            ConnectedButton(
                icon = if (current && nowPlaying.playing) AppIcons.PauseFilled else AppIcons.PlayArrowFilled,
                label = stringResource(if (show.serial) R.string.serial_play else R.string.latest),
                onClick = { if (current) actions.togglePause() else actions.play(episode.id, null) },
            )
        }
        ConnectedButtons(
            primary = latest ?: follow,
            secondary = follow.takeIf { latest != null },
            modifier = Modifier.padding(top = 20.dp),
        )
        show.description?.let { html ->
            val text = remember(html) { AnnotatedString.fromHtml(html.trim()) }
            // Only a description that's cut off has more to show.
            var long by rememberSaveable(html) { mutableStateOf(false) }
            Text(
                text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (it.hasVisualOverflow) long = true },
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp).animateContentSize(),
            )
            if (long) TextButton(onClick = { expanded = !expanded }, modifier = Modifier.align(Alignment.Start).offset(x = -ButtonDefaults.TextButtonContentPadding.calculateStartPadding(LocalLayoutDirection.current))) {
                Text(stringResource(if (expanded) R.string.less_about_show else R.string.more_about_show))
            }
        }
    }
}

/** "Episodes", with their order and whether to hide the ones you've played. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EpisodesHeader(oldestFirst: Boolean, hidePlayed: Boolean, onOldestFirst: (Boolean) -> Unit, onHidePlayed: (Boolean) -> Unit) {
    val haptics = rememberHaptics()
    // The buttons drop to a line of their own when large text leaves them no room.
    FlowRow(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.episodes),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(end = 8.dp).semantics { heading() },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
            ConnectedToggle(
                stringResource(if (oldestFirst) R.string.sort_oldest else R.string.sort_newest),
                checked = oldestFirst,
                onCheckedChange = { haptics.tick(); onOldestFirst(it) },
                index = 0, count = 2, icon = AppIcons.Sort,
            )
            ConnectedToggle(
                stringResource(R.string.hide_played),
                checked = hidePlayed,
                onCheckedChange = { haptics.toggle(it); onHidePlayed(it) },
                index = 1, count = 2, icon = AppIcons.VisibilityOff,
            )
        }
    }
}

private fun shareIntent(show: ShowEntity): Intent = Intent.createChooser(
    Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, show.title)
        putExtra(Intent.EXTRA_TEXT, "${show.title}\n${show.link ?: show.feedUrl}")
    },
    null,
)
