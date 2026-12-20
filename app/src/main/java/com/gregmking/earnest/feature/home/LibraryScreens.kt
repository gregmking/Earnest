package com.gregmking.earnest.feature.home

import com.gregmking.earnest.core.ui.label
import com.gregmking.earnest.data.downloads.DownloadStatus
import com.gregmking.earnest.data.downloads.DownloadTask
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.gregmking.earnest.R
import com.gregmking.earnest.core.design.listItem
import com.gregmking.earnest.core.design.page
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.Artwork
import com.gregmking.earnest.core.ui.SegmentGap
import com.gregmking.earnest.core.ui.count
import com.gregmking.earnest.core.ui.rememberMagneticStackState
import com.gregmking.earnest.core.ui.segmentShape
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.db.EpisodeWithShow
import com.gregmking.earnest.data.downloads.DownloadRepository
import com.gregmking.earnest.feature.episodes.EpisodeRow
import com.gregmking.earnest.feature.episodes.sectionHeader
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SavedViewModel @Inject constructor(repository: PodcastRepository) : ViewModel() {
    val episodes: StateFlow<List<EpisodeWithShow>?> = repository.savedEpisodes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/** Episodes the user bookmarked to keep or listen to later. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SavedScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenEpisode: (Long) -> Unit,
    vm: SavedViewModel = hiltViewModel(),
) {
    val episodes by vm.episodes.collectAsStateWithLifecycle()
    val stack = rememberMagneticStackState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val layoutDirection = LocalLayoutDirection.current
    val page = MaterialTheme.colorScheme.page

    Box(
        Modifier
            .fillMaxSize()
            .padding(start = contentPadding.calculateStartPadding(layoutDirection), end = contentPadding.calculateEndPadding(layoutDirection)),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection)) {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.saved), modifier = Modifier.semantics { heading() }) },
                subtitle = episodes?.takeIf { it.isNotEmpty() }?.let { list ->
                    { Text(count(R.plurals.episode_count, list.size)) }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) {
                        Icon(painterResource(AppIcons.ArrowBack), contentDescription = stringResource(R.string.back))
                    }
                },
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = page, scrolledContainerColor = page),
                scrollBehavior = scrollBehavior,
            )
            val list = episodes
            when {
                list == null -> {}
                list.isEmpty() -> EmptyState(
                    title = stringResource(R.string.saved_empty_title),
                    message = stringResource(R.string.saved_empty_message),
                    action = null,
                )
                else -> LazyColumn(
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(list, key = { _, e -> e.episode.id }, contentType = { _, _ -> "episode" }) { i, e ->
                        EpisodeRow(e, i, list.size, stack, onClick = { onOpenEpisode(e.episode.id) }, modifier = Modifier.animateItem())
                    }
                }
            }
        }
    }
}

data class ActiveDownloadItem(val item: EpisodeWithShow, val task: DownloadTask)

data class DownloadsState(
    val active: List<ActiveDownloadItem>,
    val downloaded: List<EpisodeWithShow>,
    val totalBytes: Long,
)

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    private val repository: PodcastRepository,
    private val downloads: DownloadRepository,
) : ViewModel() {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val activeEpisodes = downloads.tasks
        .map { it.keys }
        .distinctUntilChanged()
        .flatMapLatest { ids ->
            if (ids.isEmpty()) flowOf(emptyList())
            else flowOf(repository.episodesNow(ids.toList()))
        }

    private val activeItems = combine(activeEpisodes, downloads.tasks) { list, progress ->
        list.mapNotNull { ep -> progress[ep.episode.id]?.let { p -> ActiveDownloadItem(ep, p) } }
    }

    val state: StateFlow<DownloadsState?> = combine(
        activeItems,
        repository.downloadedEpisodes(),
        repository.downloadedBytes(),
    ) { active, downloaded, bytes ->
        // The worker writes Room before WorkManager reports completion. Avoid
        // showing the same episode in both sections while those signals catch up.
        val complete = downloaded.mapTo(hashSetOf()) { it.episode.id }
        DownloadsState(active = active.filterNot { it.item.episode.id in complete }, downloaded = downloaded, totalBytes = bytes)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun retry(episodeId: Long) { viewModelScope.launch { downloads.retry(episodeId) } }
    fun cancel(episodeId: Long) = downloads.cancel(episodeId)
    fun clearAll() { viewModelScope.launch { downloads.clearAll() } }
}

/** Episodes downloaded for offline playback, plus any downloads currently in progress. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DownloadsScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenEpisode: (Long) -> Unit,
    vm: DownloadsViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val stack = rememberMagneticStackState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val layoutDirection = LocalLayoutDirection.current
    val context = LocalContext.current
    val page = MaterialTheme.colorScheme.page
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    val s = state
    val empty = s != null && s.active.isEmpty() && s.downloaded.isEmpty()

    Box(
        Modifier
            .fillMaxSize()
            .padding(start = contentPadding.calculateStartPadding(layoutDirection), end = contentPadding.calculateEndPadding(layoutDirection)),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection)) {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.downloads), modifier = Modifier.semantics { heading() }) },
                subtitle = s?.takeIf { it.downloaded.isNotEmpty() }?.let { current ->
                    {
                        val episodesLabel = count(R.plurals.episode_count, current.downloaded.size)
                        val text = if (current.totalBytes > 0) {
                            "$episodesLabel · ${Formatter.formatShortFileSize(context, current.totalBytes)}"
                        } else {
                            episodesLabel
                        }
                        Text(text)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) {
                        Icon(painterResource(AppIcons.ArrowBack), contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    if (s != null && !empty) {
                        IconButton(onClick = { confirmClear = true }, shapes = IconButtonDefaults.shapes()) {
                            Icon(painterResource(AppIcons.DeleteSweep), contentDescription = stringResource(R.string.clear_downloads))
                        }
                    }
                },
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = page, scrolledContainerColor = page),
                scrollBehavior = scrollBehavior,
            )
            when {
                s == null -> {}
                empty -> EmptyState(
                    title = stringResource(R.string.downloads_empty_title),
                    message = stringResource(R.string.downloads_empty_message),
                    action = null,
                )
                else -> LazyColumn(
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (s.active.isNotEmpty()) {
                        sectionHeader("downloading") { stringResource(R.string.download_tasks) }
                        itemsIndexed(s.active, key = { _, a -> "active:" + a.item.episode.id }, contentType = { _, _ -> "downloading" }) { i, active ->
                            DownloadingRow(
                                active = active,
                                index = i,
                                count = s.active.size,
                                onRetry = { vm.retry(active.item.episode.id) },
                                onCancel = { vm.cancel(active.item.episode.id) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                    if (s.downloaded.isNotEmpty()) {
                        if (s.active.isNotEmpty()) sectionHeader("downloaded") { stringResource(R.string.downloaded) }
                        itemsIndexed(s.downloaded, key = { _, e -> e.episode.id }, contentType = { _, _ -> "episode" }) { i, e ->
                            EpisodeRow(e, i, s.downloaded.size, stack, onClick = { onOpenEpisode(e.episode.id) }, modifier = Modifier.animateItem())
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(stringResource(R.string.clear_downloads_title)) },
        text = { Text(stringResource(R.string.clear_downloads_message)) },
        confirmButton = { TextButton(onClick = { confirmClear = false; vm.clearAll() }) { Text(stringResource(R.string.clear_downloads)) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DownloadingRow(
    active: ActiveDownloadItem,
    index: Int,
    count: Int,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = segmentShape(index, count),
        color = MaterialTheme.colorScheme.listItem,
        modifier = modifier.fillMaxWidth().padding(bottom = SegmentGap),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Artwork(active.item.imageUrl, 52.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    active.item.showTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    active.item.episode.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val task = active.task
                Text(stringResource(task.status.label), style = MaterialTheme.typography.bodyMedium,
                    color = if (task.status == DownloadStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                if (task.status == DownloadStatus.Failed) {
                    TextButton(onRetry) { Text(stringResource(R.string.try_again)) }
                } else if (task.status == DownloadStatus.Running && task.progress > 0f) {
                    LinearProgressIndicator(
                        progress = { task.progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                } else if (task.status == DownloadStatus.Running) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                }
            }
            IconButton(onClick = onCancel, shapes = IconButtonDefaults.shapes()) {
                Icon(painterResource(AppIcons.Close), contentDescription = stringResource(if (active.task.status == DownloadStatus.Failed) R.string.dismiss_failure else R.string.cancel_download))
            }
        }
    }
}
