package com.gregmking.earnest.feature.show

import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gregmking.earnest.R
import com.gregmking.earnest.core.design.page
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.Artwork
import com.gregmking.earnest.core.ui.GroupedMenu
import com.gregmking.earnest.core.ui.MenuAction
import com.gregmking.earnest.core.ui.count
import com.gregmking.earnest.core.ui.rememberMagneticStackState
import com.gregmking.earnest.data.db.EpisodeWithShow
import com.gregmking.earnest.data.db.ShowEntity
import com.gregmking.earnest.feature.episodes.EpisodeRow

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
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val refreshFailed by vm.refreshFailed.collectAsStateWithLifecycle()
    val show = state?.show
    val listState = rememberLazyListState()
    // The title joins the bar once the header's own title has scrolled away.
    val stack = rememberMagneticStackState()
    val titleInBar by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 600 } }
    val layoutDirection = LocalLayoutDirection.current
    val page = MaterialTheme.colorScheme.page
    var menuOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current

    Column(
        Modifier
            .fillMaxSize()
            .padding(start = contentPadding.calculateStartPadding(layoutDirection), end = contentPadding.calculateEndPadding(layoutDirection)),
    ) {
        TopAppBar(
            title = {
                Text(
                    show?.title.orEmpty(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.alpha(if (titleInBar) 1f else 0f),
                )
            },
            navigationIcon = {
                IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) {
                    Icon(painterResource(AppIcons.ArrowBack), contentDescription = stringResource(R.string.back))
                }
            },
            actions = {
                if (show != null) {
                    IconButton(onClick = { context.startActivity(shareIntent(show)) }, shapes = IconButtonDefaults.shapes()) {
                        Icon(painterResource(AppIcons.Share), contentDescription = stringResource(R.string.share))
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }, shapes = IconButtonDefaults.shapes()) {
                            Icon(painterResource(AppIcons.MoreVert), contentDescription = stringResource(R.string.more_options))
                        }
                        GroupedMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                            groups = listOf(
                                listOf(MenuAction(R.string.refresh, AppIcons.Sync) { vm.refresh() }),
                                listOfNotNull(show.link?.let { link -> MenuAction(R.string.open_website, AppIcons.OpenInNew) { runCatching { uriHandler.openUri(link) } } }),
                                listOfNotNull(MenuAction(R.string.unfollow, AppIcons.Remove) { vm.setFollowed(false) }.takeIf { show.followed }),
                            ),
                        )
                    }
                }
            },
            windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
            colors = TopAppBarDefaults.topAppBarColors(containerColor = page, scrolledContainerColor = page),
        )
        val current = state
        if (current?.show == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
            return@Column
        }
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
                    modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                ) {
                    item(key = "header", contentType = "header") {
                        Header(current.show, current.totalEpisodes, onFollow = vm::setFollowed)
                    }
                    if (refreshFailed) item(key = "failed") {
                        Text(
                            stringResource(R.string.show_load_failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    item(key = "episodes-header", contentType = "episodes-header") {
                        EpisodesHeader(current.oldestFirst, current.hidePlayed, vm::setOldestFirst, vm::setHidePlayed)
                    }
                    itemsIndexed(current.episodes, key = { _, e -> e.id }, contentType = { _, _ -> "episode" }) { i, episode ->
                        EpisodeRow(
                            EpisodeWithShow(episode, current.show.title, current.show.imageUrl),
                            index = i,
                            count = current.episodes.size,
                            stack = stack,
                            onClick = { onOpenEpisode(episode.id) },
                            showsShow = false,
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Header(show: ShowEntity, episodeCount: Int, onFollow: (Boolean) -> Unit) {
    val haptics = rememberHaptics()
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Artwork(show.imageUrl, 200.dp)
        Text(
            show.title,
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 20.dp).semantics { heading() },
        )
        show.author?.let {
            Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
        }
        val details = listOfNotNull(show.categoryList.firstOrNull(), count(R.plurals.episode_count, episodeCount).takeIf { episodeCount > 0 })
        if (details.isNotEmpty()) Text(
            details.joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        ToggleButton(
            checked = show.followed,
            onCheckedChange = { if (it) haptics.follow() else haptics.toggle(false); onFollow(it) },
            modifier = Modifier.padding(top = 20.dp).fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Icon(painterResource(if (show.followed) AppIcons.Check else AppIcons.Add), contentDescription = null, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(if (show.followed) R.string.following else R.string.follow), style = MaterialTheme.typography.titleMedium)
        }
        show.description?.let { html ->
            val text = remember(html) { AnnotatedString.fromHtml(html.trim()) }
            Text(
                text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp).animateContentSize(),
            )
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.align(Alignment.Start)) {
                Text(stringResource(if (expanded) R.string.less_about_show else R.string.more_about_show))
            }
        }
    }
}

@Composable
private fun EpisodesHeader(oldestFirst: Boolean, hidePlayed: Boolean, onOldestFirst: (Boolean) -> Unit, onHidePlayed: (Boolean) -> Unit) {
    val haptics = rememberHaptics()
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.episodes),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        FilterChip(
            selected = false,
            onClick = { haptics.tick(); onOldestFirst(!oldestFirst) },
            label = { Text(stringResource(if (oldestFirst) R.string.sort_oldest else R.string.sort_newest)) },
            leadingIcon = { Icon(painterResource(AppIcons.Sort), contentDescription = null, modifier = Modifier.size(18.dp)) },
        )
        FilterChip(
            selected = hidePlayed,
            onClick = { haptics.toggle(!hidePlayed); onHidePlayed(!hidePlayed) },
            label = { Text(stringResource(R.string.hide_played)) },
            leadingIcon = { Icon(painterResource(if (hidePlayed) AppIcons.Check else AppIcons.VisibilityOff), contentDescription = null, modifier = Modifier.size(18.dp)) },
        )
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
