package com.gregmking.earnest.feature.home

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.FlowRow
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gregmking.earnest.R
import com.gregmking.earnest.core.design.listItem
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.Artwork
import com.gregmking.earnest.core.ui.Choice
import com.gregmking.earnest.core.ui.ConnectedChoice
import com.gregmking.earnest.core.ui.ConnectedToggle
import com.gregmking.earnest.core.ui.DateGroup
import com.gregmking.earnest.core.ui.FillArtwork
import com.gregmking.earnest.core.ui.GroupedMenu
import com.gregmking.earnest.core.ui.LocalSnackbarHostState
import com.gregmking.earnest.core.ui.MagneticStackState
import com.gregmking.earnest.core.ui.MagneticStacks
import com.gregmking.earnest.core.ui.MenuAction
import com.gregmking.earnest.core.ui.SegmentGap
import com.gregmking.earnest.core.ui.count
import com.gregmking.earnest.core.ui.dateGroup
import com.gregmking.earnest.core.ui.formatNumber
import com.gregmking.earnest.core.ui.label
import com.gregmking.earnest.core.ui.rememberMagneticStacks
import com.gregmking.earnest.core.ui.segmentShape
import com.gregmking.earnest.data.db.EpisodeWithShow
import com.gregmking.earnest.data.db.ShowSummary
import com.gregmking.earnest.feature.episodes.EpisodeRow
import com.gregmking.earnest.feature.episodes.sectionHeader
import com.gregmking.earnest.feature.player.LocalPlayerActions
import com.gregmking.earnest.feature.stats.ListeningRowViewModel
import com.gregmking.earnest.settings.ShowsSort

/** New: new episodes from the shows you follow, newest first, grouped by day. */
@Composable
fun NewTab(
    padding: PaddingValues,
    onSettings: () -> Unit,
    onFindShow: () -> Unit,
    onOpenEpisode: (Long) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    vm: NewViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    RefreshProblems(vm)
    val s = state
    val actions = LocalPlayerActions.current
    val stacks = rememberMagneticStacks()
    TabScaffold(
        title = stringResource(R.string.tab_new),
        subtitle = s?.takeIf { it.total > 0 }?.let { count(R.plurals.episode_count, it.total) + " · " + count(R.plurals.show_count, it.showCount) },
        contentPadding = padding,
        onSettings = onSettings,
        listState = listState,
        loading = s == null,
        action = HeaderAction(
            AppIcons.PlayArrowFilled,
            stringResource(R.string.play_all),
            enabled = s?.episodes?.any { !it.episode.played } == true,
            onClick = { actions.playNew(s?.filter == NewFilter.Started) },
        ),
        controls = s?.takeIf { it.total > 0 }?.let { current ->
            {
                ConnectedChoice(
                    listOf(R.string.filter_all, R.string.filter_unplayed, R.string.filter_started).map { Choice(stringResource(it)) },
                    selected = current.filter.ordinal,
                    onSelect = { vm.setFilter(NewFilter.entries[it]) },
                )
            }
        },
        refreshing = refreshing,
        onRefresh = vm::refresh,
        empty = when {
            s == null -> Blank
            s.total == 0 -> emptyState(R.string.new_empty_title, R.string.new_empty_message, onFindShow)
            s.episodes.isEmpty() -> FilterEmpty
            else -> null
        },
    ) {
        if (s != null) groupedEpisodes(s.episodes, stacks, onOpenEpisode)
    }
}

/** Shows: Saved & Downloads shortcuts, then the shows you follow, as a grid of artwork or a list. */
@Composable
fun ShowsTab(
    padding: PaddingValues,
    onSettings: () -> Unit,
    onFindShow: () -> Unit,
    onOpenShow: (Long) -> Unit,
    onOpenSaved: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    vm: ShowsViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    RefreshProblems(vm)
    val s = state
    val hasLibraryItems = s != null && (s.savedCount > 0 || s.downloadedCount > 0 || s.downloadingCount + s.failedCount + s.queuedCount > 0)
    BoxWithConstraints {
        val stackCards = maxWidth < 380.dp || LocalDensity.current.fontScale > 1.2f
        // Artwork about 150 dp wide, at least two across.
        val columns = ((maxWidth - 24.dp) / 150.dp).toInt().coerceAtLeast(2)
        TabScaffold(
            title = stringResource(R.string.tab_shows),
            subtitle = s?.shows?.takeIf { it.isNotEmpty() }?.let { shows ->
                val newCount = shows.sumOf { it.newCount }
                count(R.plurals.show_count, shows.size) + if (newCount > 0) " · " + count(R.plurals.new_episode_count, newCount) else ""
            },
            contentPadding = padding,
            onSettings = onSettings,
            listState = listState,
            loading = s == null,
            action = HeaderAction(AppIcons.Add, stringResource(R.string.add_show), onClick = onFindShow),
            controls = s?.takeIf { it.shows.isNotEmpty() }?.let { current -> { ShowsControls(current.sort, current.grid, vm::setSort, vm::setGrid) } },
            refreshing = refreshing,
            onRefresh = vm::refresh,
            empty = when {
                s == null -> Blank
                s.shows.isEmpty() && !hasLibraryItems -> emptyState(R.string.shows_empty_title, R.string.shows_empty_message)
                else -> null
            },
        ) {
            if (s == null) return@TabScaffold
            item(key = "library-cards", contentType = "library-cards") {
                FlowRow(
                    Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    maxItemsInEachRow = if (stackCards) 1 else 2,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LibraryCard(
                        icon = AppIcons.BookmarkFilled,
                        title = stringResource(R.string.saved),
                        subtitle = if (s.savedCount > 0) count(R.plurals.episode_count, s.savedCount) else null,
                        onClick = onOpenSaved,
                        modifier = Modifier.weight(1f),
                    )
                    LibraryCard(
                        icon = AppIcons.DownloadDone,
                        title = stringResource(R.string.downloads),
                        subtitle = when {
                            s.failedCount > 0 -> stringResource(R.string.failed_count, formatNumber(s.failedCount))
                            s.downloadingCount > 0 -> stringResource(R.string.downloading_count, formatNumber(s.downloadingCount))
                            s.queuedCount > 0 -> stringResource(R.string.queued_count, formatNumber(s.queuedCount))
                            s.downloadedCount > 0 -> count(R.plurals.episode_count, s.downloadedCount)
                            else -> null
                        },
                        highlightSubtitle = s.downloadingCount + s.failedCount + s.queuedCount > 0,
                        onClick = onOpenDownloads,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (s.grid) {
                val rows = s.shows.chunked(columns)
                itemsIndexed(rows, key = { _, row -> "row:" + row.first().show.id }, contentType = { _, _ -> "grid-row" }) { _, row ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { show -> ShowTile(show, Modifier.weight(1f)) { onOpenShow(show.show.id) } }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            } else {
                itemsIndexed(s.shows, key = { _, show -> show.show.id }, contentType = { _, _ -> "show-row" }) { i, show ->
                    ShowRow(show, i, s.shows.size, Modifier.animateItem()) { onOpenShow(show.show.id) }
                }
            }
        }
    }
}

/** Compact library entry card (Saved, Downloads) at the top of Shows. */
@Composable
private fun LibraryCard(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlightSubtitle: Boolean = false,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.listItem,
        modifier = modifier,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (highlightSubtitle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** History: Your listening stats & yearly recap entry, then episodes in progress and played. */
@Composable
fun HistoryTab(
    padding: PaddingValues,
    onSettings: () -> Unit,
    onOpenEpisode: (Long) -> Unit,
    onOpenStats: () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    vm: HistoryViewModel = hiltViewModel(),
    statsVm: ListeningRowViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val statsLine by statsVm.line.collectAsStateWithLifecycle()
    val s = state
    val stacks = rememberMagneticStacks()
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val hasStats = statsLine != null && statsLine !is ListeningRowViewModel.Line.Nothing
    val emptyHistory = s != null && s.inProgress.isEmpty() && s.played.isEmpty()
    val empty = emptyHistory && !hasStats
    TabScaffold(
        title = stringResource(R.string.tab_history),
        subtitle = null,
        contentPadding = padding,
        onSettings = onSettings,
        listState = listState,
        loading = s == null,
        action = if (s == null || emptyHistory) null else HeaderAction(AppIcons.DeleteSweep, stringResource(R.string.clear_history), tonal = true) { confirmClear = true },
        empty = when {
            s == null -> Blank
            empty -> emptyState(R.string.history_empty_title, R.string.history_empty_message)
            else -> null
        },
    ) {
        if (s == null) return@TabScaffold
        item(key = "your-listening", contentType = "listening-card") {
            val subtitle = when (val line = statsLine) {
                is ListeningRowViewModel.Line.RecapReady -> stringResource(R.string.recap_ready, line.year)
                is ListeningRowViewModel.Line.Minutes -> pluralStringResource(R.plurals.minutes_this_week, line.minutes.toInt(), formatNumber(line.minutes.toInt()))
                else -> stringResource(R.string.stats_summary_empty)
            }
            val recap = statsLine is ListeningRowViewModel.Line.RecapReady
            Surface(
                onClick = onOpenStats,
                shape = RoundedCornerShape(24.dp),
                color = if (recap) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.listItem,
                contentColor = if (recap) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(
                        painterResource(if (recap) AppIcons.Recap else AppIcons.Insights),
                        contentDescription = null,
                        tint = if (recap) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.listening), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (recap) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        painterResource(AppIcons.ChevronRight),
                        contentDescription = null,
                        tint = if (recap) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (s.inProgress.isNotEmpty()) {
            sectionHeader("in-progress") { stringResource(R.string.continue_listening) }
            episodes(s.inProgress, stacks.of("in-progress"), onOpenEpisode)
        }
        if (s.played.isNotEmpty()) {
            sectionHeader("played") { stringResource(R.string.played) }
            episodes(s.played, stacks.of("played"), onOpenEpisode)
        }
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(stringResource(R.string.clear_history_title)) },
        text = { Text(stringResource(R.string.clear_history_message)) },
        confirmButton = { TextButton(onClick = { confirmClear = false; vm.clear() }) { Text(stringResource(R.string.clear_history)) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Episodes under Today, Yesterday, Earlier this week and Earlier. */
private fun LazyListScope.groupedEpisodes(all: List<EpisodeWithShow>, stacks: MagneticStacks, onOpenEpisode: (Long) -> Unit) {
    val now = System.currentTimeMillis()
    all.groupBy { dateGroup(it.episode.publishedAt, now) }.toSortedMap().forEach { (group, items) ->
        sectionHeader("group:" + group.name) { group.label() }
        // "Today" and "Yesterday" already say the date.
        episodes(items, stacks.of(group), onOpenEpisode, showsDate = group != DateGroup.Today && group != DateGroup.Yesterday)
    }
}

private fun LazyListScope.episodes(items: List<EpisodeWithShow>, stack: MagneticStackState, onOpenEpisode: (Long) -> Unit, showsDate: Boolean = true) {
    itemsIndexed(items, key = { _, e -> e.episode.id }, contentType = { _, _ -> "episode" }) { i, e ->
        EpisodeRow(e, i, items.size, stack, onClick = { onOpenEpisode(e.episode.id) }, showsDate = showsDate, modifier = Modifier.animateItem())
    }
}

/** Nothing yet: blank while the list loads. */
private val Blank: @Composable () -> Unit = {}

/** A tab's empty state, with a way to fill it when there is one. */
private fun emptyState(@StringRes title: Int, @StringRes message: Int, onAction: (() -> Unit)? = null): @Composable () -> Unit = {
    EmptyState(
        title = stringResource(title),
        message = stringResource(message),
        action = onAction?.let { HeaderAction(AppIcons.Search, stringResource(R.string.find_a_show), onClick = it) },
    )
}

/** A filter that leaves nothing to show. */
private val FilterEmpty: @Composable () -> Unit = {
    Text(
        stringResource(R.string.nothing_matches),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 48.dp),
        textAlign = TextAlign.Center,
    )
}

/** Sort, then grid or list, beside the count of shows. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ShowsControls(sort: ShowsSort, grid: Boolean, onSort: (ShowsSort) -> Unit, onGrid: (Boolean) -> Unit) {
    val haptics = rememberHaptics()
    var menuOpen by remember { mutableStateOf(false) }
    val sortLabel = stringResource(
        when (sort) {
            ShowsSort.Recent -> R.string.sort_recent
            ShowsSort.Title -> R.string.sort_title
            ShowsSort.Followed -> R.string.sort_followed
        },
    )
    Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        Box {
            ConnectedToggle(
                stringResource(R.string.sorted_by, sortLabel),
                checked = menuOpen,
                onCheckedChange = { menuOpen = true },
                index = 0,
                count = 3,
                icon = AppIcons.Sort,
                iconOnly = true,
                modifier = Modifier.semantics { role = Role.DropdownList },
            )
            GroupedMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                groups = listOf(
                    listOf(
                        ShowsSort.Recent to R.string.sort_recent,
                        ShowsSort.Title to R.string.sort_title,
                        ShowsSort.Followed to R.string.sort_followed,
                    ).map { (option, label) ->
                        MenuAction(label, AppIcons.Check.takeIf { option == sort }) { haptics.tick(); onSort(option) }
                    },
                ),
            )
        }
        ConnectedToggle(
            stringResource(R.string.view_grid), checked = grid, onCheckedChange = { if (!grid) { haptics.tick(); onGrid(true) } },
            index = 1, count = 3, icon = AppIcons.GridView, iconOnly = true, modifier = Modifier.semantics { role = Role.RadioButton },
        )
        ConnectedToggle(
            stringResource(R.string.view_list), checked = !grid, onCheckedChange = { if (grid) { haptics.tick(); onGrid(false) } },
            index = 2, count = 3, icon = AppIcons.ViewList, iconOnly = true, modifier = Modifier.semantics { role = Role.RadioButton },
        )
    }
}

/** A followed show in the grid: artwork with a count of new episodes, and its name. */
@Composable
private fun ShowTile(summary: ShowSummary, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box {
            FillArtwork(summary.show.imageUrl, RoundedCornerShape(20.dp), Modifier.fillMaxWidth().aspectRatio(1f))
            if (summary.newCount > 0) Badge(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            ) {
                Text(formatNumber(summary.newCount), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 2.dp))
            }
        }
        Column(Modifier.padding(horizontal = 4.dp)) {
            Text(summary.show.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(showStatus(summary), style = MaterialTheme.typography.bodyMedium, color = statusColor(summary), maxLines = 1)
        }
    }
}

/** A followed show in the list: artwork, name, and what's waiting in it. */
@Composable
private fun ShowRow(summary: ShowSummary, index: Int, count: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(shape = segmentShape(index, count), color = MaterialTheme.colorScheme.listItem, modifier = modifier.fillMaxWidth().padding(bottom = SegmentGap)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Artwork(summary.show.imageUrl, 56.dp)
            Column(Modifier.weight(1f)) {
                Text(summary.show.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(showStatus(summary), style = MaterialTheme.typography.bodyMedium, color = statusColor(summary), maxLines = 1)
            }
        }
    }
}

/** "3 new", "1 in progress" or "Up to date". */
@Composable
private fun showStatus(summary: ShowSummary): String = when {
    summary.newCount > 0 -> count(R.plurals.new_count, summary.newCount)
    summary.inProgressCount > 0 -> count(R.plurals.in_progress_count, summary.inProgressCount)
    else -> stringResource(R.string.up_to_date)
}

/** New episodes stand out in the accent color. */
@Composable
private fun statusColor(summary: ShowSummary) =
    if (summary.newCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant

/** Shows a pull to refresh's problem once, in the app's snackbar. */
@Composable
internal fun RefreshProblems(vm: RefreshingViewModel) {
    val problem by vm.problem.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    val message = when (problem) {
        RefreshProblem.SomeFailed -> stringResource(R.string.refresh_failed)
        RefreshProblem.Offline -> stringResource(R.string.refresh_offline)
        null -> null
    }
    LaunchedEffect(problem) {
        val shown = problem ?: return@LaunchedEffect
        // Cleared only afterwards: clearing it restarts this effect, which takes the message down.
        snackbar.showSnackbar(message.orEmpty())
        vm.problemShown(shown)
    }
}
