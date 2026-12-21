package com.gregmking.earnest.feature.episode

import com.gregmking.earnest.core.ui.icon
import com.gregmking.earnest.core.ui.label
import com.gregmking.earnest.data.downloads.DownloadStatus
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.gregmking.earnest.R
import com.gregmking.earnest.core.design.listItem
import com.gregmking.earnest.core.design.page
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.Artwork
import com.gregmking.earnest.core.ui.ConnectedButton
import com.gregmking.earnest.core.ui.ConnectedButtons
import com.gregmking.earnest.core.ui.GroupedMenu
import com.gregmking.earnest.core.ui.LocalDownloads
import com.gregmking.earnest.core.ui.LocalNowPlaying
import com.gregmking.earnest.core.ui.MenuAction
import com.gregmking.earnest.core.ui.authorIfNotTitle
import com.gregmking.earnest.core.ui.publishDate
import com.gregmking.earnest.core.ui.runningTime
import com.gregmking.earnest.core.ui.segmentedColors
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.ai.TranscriptAnalyzer
import com.gregmking.earnest.data.db.ChapterEntity
import com.gregmking.earnest.data.db.EpisodeWithShow
import com.gregmking.earnest.data.db.TranscriptEntity
import com.gregmking.earnest.data.transcript.TranscriptRepository
import com.gregmking.earnest.feature.episodes.ChapterRow
import com.gregmking.earnest.feature.episodes.EpisodeProgress
import com.gregmking.earnest.feature.episodes.sectionHeader
import com.gregmking.earnest.feature.episodes.shareIntent
import com.gregmking.earnest.feature.home.EmptyState
import com.gregmking.earnest.feature.player.LocalPlayerActions
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel(assistedFactory = EpisodeViewModel.Factory::class)
class EpisodeViewModel @AssistedInject constructor(
    @Assisted private val episodeId: Long,
    private val repository: PodcastRepository,
    private val transcripts: TranscriptRepository,
    private val analyzer: TranscriptAnalyzer,
) : ViewModel() {
    val episode: StateFlow<EpisodeWithShow?> = repository.episodeWithShow(episodeId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    /** The episode was looked for and isn't there, rather than still loading. */
    val missing: StateFlow<Boolean> = repository.episodeWithShow(episodeId).map { it == null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val chapters: StateFlow<List<ChapterEntity>> = repository.chapters(episodeId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val transcript: StateFlow<TranscriptEntity?> = transcripts.transcriptRecord(episodeId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Who makes the show. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val author: StateFlow<String?> = repository.episodeWithShow(episodeId)
        .map { it?.episode?.showId }
        .distinctUntilChanged()
        .flatMapLatest { id -> if (id == null) flowOf(null) else repository.show(id).map { it?.author } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch {
            val e = repository.episode(episodeId).first() ?: return@launch
            launch { repository.loadChapters(e) }
            if (e.transcriptUrl != null) launch { transcripts.ensureShowTranscript(e) }
        }
    }

    /** Runs Tier 2 on-device ad & chapter analysis while the episode page is in the foreground. */
    fun analyzeTranscript() {
        viewModelScope.launch { analyzer.analyze(episodeId) }
    }

    @AssistedFactory
    interface Factory {
        fun create(episodeId: Long): EpisodeViewModel
    }
}

/**
 * An episode's page: its artwork and show, when it came out and how long it is, Play (or Resume,
 * or Pause) beside Mark played, its chapters, and its show notes with working links and times.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EpisodeScreen(
    episodeId: Long,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenShow: (Long) -> Unit,
    onOpenTranscript: (episodeId: Long, title: String) -> Unit,
    vm: EpisodeViewModel = hiltViewModel<EpisodeViewModel, EpisodeViewModel.Factory>(key = "episode-$episodeId") { it.create(episodeId) },
) {
    val item by vm.episode.collectAsStateWithLifecycle()
    val missing by vm.missing.collectAsStateWithLifecycle()
    val allChapters by vm.chapters.collectAsStateWithLifecycle()
    val chapters = remember(allChapters) { allChapters.filter { it.toc } }
    val hasChapterArt = remember(chapters) { chapters.any { !it.imageUrl.isNullOrBlank() } }
    val autoChapters = chapters.firstOrNull()?.source == ChapterEntity.CHAPTERS_MODEL
    val storedTranscript by vm.transcript.collectAsStateWithLifecycle()
    val transcriptReady = storedTranscript?.let { it.complete && it.timed } == true
    LaunchedEffect(episodeId, transcriptReady) {
        if (transcriptReady) vm.analyzeTranscript()
    }
    val author by vm.author.collectAsStateWithLifecycle()
    val nowPlaying = LocalNowPlaying.current
    val downloads = LocalDownloads.current
    val actions = LocalPlayerActions.current
    val haptics = rememberHaptics()
    val context = LocalContext.current
    val layoutDirection = LocalLayoutDirection.current
    val page = MaterialTheme.colorScheme.page
    val uriHandler = LocalUriHandler.current
    var menuOpen by remember { mutableStateOf(false) }
    var confirmRemoveDownload by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().padding(start = contentPadding.calculateStartPadding(layoutDirection), end = contentPadding.calculateEndPadding(layoutDirection)),
    ) {
        TopAppBar(
            title = {},
            navigationIcon = {
                IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) {
                    Icon(painterResource(AppIcons.ArrowBack), contentDescription = stringResource(R.string.back))
                }
            },
            actions = {
                val e = item
                if (e != null) {
                    val ep = e.episode
                    val task = downloads.taskOf(ep.id)
                    val downloadProgress = task?.progress
                    IconToggleButton(
                        checked = ep.isSaved,
                        onCheckedChange = { haptics.toggle(it); actions.setSaved(ep.id, it) },
                        shapes = IconButtonDefaults.toggleableShapes(),
                    ) {
                        Icon(
                            painterResource(if (ep.isSaved) AppIcons.BookmarkFilled else AppIcons.Bookmark),
                            contentDescription = stringResource(if (ep.isSaved) R.string.remove_saved else R.string.save_episode),
                            tint = if (ep.isSaved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    when {
                        task != null && task.status != DownloadStatus.Running -> {
                            val retry = task.status == DownloadStatus.Failed
                            IconButton(onClick = {
                                haptics.press()
                                if (retry) actions.download(ep.id) else actions.cancelDownload(ep.id)
                            }, shapes = IconButtonDefaults.shapes()) {
                                val action = stringResource(if (retry) R.string.retry_download else R.string.cancel_download)
                                Icon(painterResource(task.status.icon), "${stringResource(task.status.label)}. $action",
                                    tint = if (retry) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                            }
                        }
                        downloadProgress != null -> IconButton(
                            onClick = { actions.cancelDownload(ep.id) },
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (downloadProgress > 0f) {
                                    CircularProgressIndicator(
                                        progress = { downloadProgress },
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(22.dp),
                                    )
                                } else {
                                    CircularProgressIndicator(strokeWidth = 2.5.dp, modifier = Modifier.size(22.dp))
                                }
                                Icon(
                                    painterResource(AppIcons.Close),
                                    contentDescription = stringResource(R.string.cancel_download),
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                        }
                        // One tap away from deleting the file, so it asks first.
                        ep.isDownloaded -> IconButton(
                            onClick = { haptics.press(); confirmRemoveDownload = true },
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                painterResource(AppIcons.DownloadDone),
                                contentDescription = stringResource(R.string.remove_download),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        ep.canDownload -> IconButton(
                            onClick = { haptics.press(); actions.download(ep.id) },
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                painterResource(AppIcons.Download),
                                contentDescription = stringResource(R.string.download),
                            )
                        }
                    }
                    IconButton(onClick = { context.startActivity(shareIntent(e)) }, shapes = IconButtonDefaults.shapes()) {
                        Icon(painterResource(AppIcons.Share), contentDescription = stringResource(R.string.share))
                    }
                    if (confirmRemoveDownload) AlertDialog(
                        onDismissRequest = { confirmRemoveDownload = false },
                        title = { Text(stringResource(R.string.remove_download_title)) },
                        text = { Text(stringResource(R.string.remove_download_message)) },
                        confirmButton = {
                            TextButton(onClick = { confirmRemoveDownload = false; actions.removeDownload(ep.id) }) { Text(stringResource(R.string.remove)) }
                        },
                        dismissButton = { TextButton(onClick = { confirmRemoveDownload = false }) { Text(stringResource(R.string.cancel)) } },
                    )
                }
                if (e != null) Box {
                    IconButton(onClick = { menuOpen = true }, shapes = IconButtonDefaults.shapes()) {
                        Icon(painterResource(AppIcons.MoreVert), contentDescription = stringResource(R.string.more_options))
                    }
                    GroupedMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        groups = listOf(
                            listOfNotNull(
                                MenuAction(R.string.play_next, AppIcons.PlaylistPlay) { actions.playNext(episodeId) }.takeIf { !nowPlaying.isCurrent(episodeId) },
                                when {
                                    nowPlaying.isCurrent(episodeId) -> null
                                    nowPlaying.isUpNext(episodeId) -> MenuAction(R.string.remove_from_up_next, AppIcons.RemoveFromQueue) { actions.removeFromUpNext(episodeId) }
                                    else -> MenuAction(R.string.add_to_up_next, AppIcons.AddToQueue) { actions.addToUpNext(episodeId) }
                                },
                            ),
                            listOfNotNull(
                                MenuAction(R.string.share_time, AppIcons.Share) {
                                    val at = actions.positionOf(episodeId) ?: e.episode.positionMs
                                    context.startActivity(shareIntent(e, at))
                                }.takeIf { nowPlaying.isCurrent(episodeId) || e.episode.positionMs > 0L },
                                MenuAction(R.string.go_to_show, AppIcons.Podcasts) { onOpenShow(e.episode.showId) },
                                e.episode.link?.let { link -> MenuAction(R.string.open_website, AppIcons.OpenInNew) { runCatching { uriHandler.openUri(link) } } },
                            ),
                        ).filter { it.isNotEmpty() },
                    )
                }
            },
            windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
            colors = TopAppBarDefaults.topAppBarColors(containerColor = page, scrolledContainerColor = page),
        )
        val e = item
        if (e == null && missing) {
            EmptyState(stringResource(R.string.episode_missing_title), stringResource(R.string.episode_missing_message))
            return@Column
        }
        if (e == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
            return@Column
        }
        val episode = e.episode
        val current = nowPlaying.isCurrent(episode.id)
        val playing = current && nowPlaying.playing
        // Where you are: live while it's the episode loaded, otherwise where you stopped.
        val position by produceState(episode.positionMs, episode.positionMs, current, playing) {
            do {
                value = actions.positionOf(episode.id) ?: episode.positionMs
                delay(500)
            } while (playing)
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
                modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
            ) {
                item(key = "header") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Row(
                            Modifier.clip(RoundedCornerShape(16.dp)).clickable { onOpenShow(episode.showId) },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Artwork(e.imageUrl, 56.dp)
                            Column(Modifier.weight(1f, fill = false)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        e.showTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Icon(painterResource(AppIcons.ChevronRight), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                }
                                authorIfNotTitle(author, e.showTitle)?.let {
                                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        Text(
                            episode.title,
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.padding(top = 20.dp).semantics { heading() },
                        )
                        val started = !episode.played && position > 0
                        val details = listOfNotNull(
                            publishDate(episode.publishedAt).takeIf { it.isNotEmpty() },
                            when {
                                episode.season != null && episode.number != null -> stringResource(R.string.season_episode, episode.season, episode.number)
                                episode.number != null -> stringResource(R.string.episode_number, episode.number)
                                else -> null
                            },
                            episode.durationMs?.let { runningTime(it) },
                            when {
                                episode.played -> stringResource(R.string.played)
                                started && episode.durationMs != null -> stringResource(R.string.time_left, runningTime((episode.durationMs - position).coerceAtLeast(0)))
                                else -> null
                            },
                        )
                        Text(
                            details.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        EpisodeProgress(episode.copy(positionMs = position), Modifier.fillMaxWidth().padding(top = 12.dp), thickness = 6.dp)
                        ConnectedButtons(
                            primary = ConnectedButton(
                                icon = if (playing) AppIcons.PauseFilled else AppIcons.PlayArrowFilled,
                                label = stringResource(
                                    when {
                                        playing -> R.string.pause
                                        current || (episode.positionMs > 0 && !episode.played) -> R.string.resume
                                        else -> R.string.play
                                    },
                                ),
                                onClick = { if (current) actions.togglePause() else actions.play(episode.id, null) },
                            ),
                            secondary = ConnectedButton(
                                icon = if (episode.played) AppIcons.CheckCircleFilled else AppIcons.CheckCircle,
                                label = stringResource(if (episode.played) R.string.mark_unplayed else R.string.mark_played),
                                onClick = { actions.setPlayed(episode.id, !episode.played) },
                            ),
                            modifier = Modifier.padding(top = 20.dp),
                        )
                    }
                }
                item(key = "transcript") {
                    val transcriptNote = when {
                        storedTranscript?.source == TranscriptEntity.SOURCE_DEVICE -> R.string.transcript_from_device
                        storedTranscript != null || episode.transcriptUrl != null -> R.string.transcript_from_show
                        else -> null
                    }
                    SegmentedListItem(
                        onClick = { haptics.press(); onOpenTranscript(episode.id, episode.title) },
                        shapes = ListItemDefaults.segmentedShapes(0, 1),
                        colors = segmentedColors(),
                        leadingContent = { Icon(painterResource(AppIcons.Transcript), contentDescription = null) },
                        supportingContent = transcriptNote?.let { note -> { Text(stringResource(note)) } },
                        trailingContent = { Icon(painterResource(AppIcons.ChevronRight), contentDescription = null) },
                        modifier = Modifier.padding(top = 20.dp),
                    ) { Text(stringResource(R.string.transcript)) }
                }
                if (chapters.isNotEmpty()) {
                    if (autoChapters) {
                        item(key = "heading:chapters", contentType = "header") {
                            Column(Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp)) {
                                Text(
                                    stringResource(R.string.chapters),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.semantics { heading() },
                                )
                                Text(
                                    stringResource(R.string.chapters_auto_generated),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                    } else {
                        sectionHeader("chapters") { stringResource(R.string.chapters) }
                    }
                    val here = if (current) chapters.indexOfLast { it.startMs <= position } else -1
                    itemsIndexed(chapters, key = { _, c -> "chapter:" + c.startMs }) { i, chapter ->
                        ChapterRow(
                            chapter, i, chapters.size,
                            current = i == here,
                            playing = playing,
                            container = MaterialTheme.colorScheme.listItem,
                            onClick = { haptics.press(); actions.play(episode.id, chapter.startMs) },
                            showArtwork = hasChapterArt,
                            fallbackArtUrl = e.imageUrl,
                        )
                    }
                }
                episode.description?.let { html ->
                    sectionHeader("notes") { stringResource(R.string.show_notes) }
                    item(key = "notes") {
                        val linkColor = MaterialTheme.colorScheme.primary
                        val text = remember(html, episode.durationMs, linkColor, actions) {
                            AnnotatedString.fromHtml(html.trim()).withTimestamps(
                                episode.durationMs,
                                TextLinkStyles(SpanStyle(color = linkColor, fontWeight = FontWeight.SemiBold)),
                            ) { ms -> actions.play(episode.id, ms) }
                        }
                        Text(
                            text,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
            }
        }
    }
}
