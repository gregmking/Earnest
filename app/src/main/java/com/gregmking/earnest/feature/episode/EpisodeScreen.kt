package com.gregmking.earnest.feature.episode

import android.content.Intent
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.gregmking.earnest.R
import com.gregmking.earnest.core.design.page
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.Artwork
import com.gregmking.earnest.core.ui.ConnectedButton
import com.gregmking.earnest.core.ui.ConnectedButtons
import com.gregmking.earnest.core.ui.LocalNowPlaying
import com.gregmking.earnest.core.ui.SegmentGap
import com.gregmking.earnest.core.ui.clockTime
import com.gregmking.earnest.core.ui.publishDate
import com.gregmking.earnest.core.ui.runningTime
import com.gregmking.earnest.core.ui.segmentedColors
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.db.ChapterEntity
import com.gregmking.earnest.data.db.EpisodeWithShow
import com.gregmking.earnest.feature.episodes.EpisodeMeta
import com.gregmking.earnest.feature.episodes.sectionHeader
import com.gregmking.earnest.feature.player.LocalPlayerActions
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel(assistedFactory = EpisodeViewModel.Factory::class)
class EpisodeViewModel @AssistedInject constructor(
    @Assisted private val episodeId: Long,
    private val repository: PodcastRepository,
) : ViewModel() {
    val episode: StateFlow<EpisodeWithShow?> = repository.episodeWithShow(episodeId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val chapters: StateFlow<List<ChapterEntity>> = repository.chapters(episodeId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch {
            val e = repository.episode(episodeId).first() ?: return@launch
            e.chaptersUrl?.let { repository.loadChapters(episodeId, it) }
        }
    }

    fun setPlayed(played: Boolean) { viewModelScope.launch { repository.setPlayed(episodeId, played) } }

    @AssistedFactory
    interface Factory {
        fun create(episodeId: Long): EpisodeViewModel
    }
}

/**
 * An episode's page: its artwork and show, when it came out and how long it is, Play (or Resume,
 * or Pause) beside Mark played, its chapters, and its show notes with working links.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EpisodeScreen(
    episodeId: Long,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenShow: (Long) -> Unit,
    vm: EpisodeViewModel = hiltViewModel<EpisodeViewModel, EpisodeViewModel.Factory>(key = "episode-$episodeId") { it.create(episodeId) },
) {
    val item by vm.episode.collectAsStateWithLifecycle()
    val chapters by vm.chapters.collectAsStateWithLifecycle()
    val nowPlaying = LocalNowPlaying.current
    val actions = LocalPlayerActions.current
    val context = LocalContext.current
    val layoutDirection = LocalLayoutDirection.current
    val page = MaterialTheme.colorScheme.page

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
                if (e != null) IconButton(onClick = { context.startActivity(shareIntent(e)) }, shapes = IconButtonDefaults.shapes()) {
                    Icon(painterResource(AppIcons.Share), contentDescription = stringResource(R.string.share))
                }
            },
            windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
            colors = TopAppBarDefaults.topAppBarColors(containerColor = page, scrolledContainerColor = page),
        )
        val e = item
        if (e == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
            return@Column
        }
        val episode = e.episode
        val current = nowPlaying.isCurrent(episode.id)
        val playing = current && nowPlaying.playing
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
                modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
            ) {
                item(key = "header") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Artwork(e.imageUrl, 96.dp)
                            Column(Modifier.padding(start = 16.dp).weight(1f)) {
                                Text(
                                    e.showTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable { onOpenShow(episode.showId) },
                                )
                                val details = listOfNotNull(
                                    publishDate(episode.publishedAt).takeIf { it.isNotEmpty() },
                                    episode.durationMs?.let { runningTime(it) },
                                    when {
                                        episode.season != null && episode.number != null -> stringResource(R.string.season_episode, episode.season, episode.number)
                                        episode.number != null -> stringResource(R.string.episode_number, episode.number)
                                        else -> null
                                    },
                                )
                                Text(details.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Text(
                            episode.title,
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.padding(top = 20.dp).semantics { heading() },
                        )
                        if (!current) EpisodeMeta(episode, Modifier.padding(top = 8.dp))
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
                                onClick = { vm.setPlayed(!episode.played) },
                            ),
                            modifier = Modifier.padding(top = 20.dp),
                        )
                    }
                }
                if (chapters.isNotEmpty()) {
                    sectionHeader("chapters") { stringResource(R.string.chapters) }
                    itemsIndexed(chapters, key = { _, c -> "chapter:" + c.startMs }) { i, chapter ->
                        SegmentedListItem(
                            onClick = { actions.play(episode.id, chapter.startMs) },
                            shapes = ListItemDefaults.segmentedShapes(i, chapters.size),
                            colors = segmentedColors(),
                            leadingContent = { Text(clockTime(chapter.startMs), style = MaterialTheme.typography.labelLarge) },
                            modifier = Modifier.padding(bottom = SegmentGap),
                        ) {
                            Text(chapter.title, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
                episode.description?.let { html ->
                    sectionHeader("notes") { stringResource(R.string.show_notes) }
                    item(key = "notes") {
                        val text = remember(html) { AnnotatedString.fromHtml(html.trim()) }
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

private fun shareIntent(e: EpisodeWithShow): Intent = Intent.createChooser(
    Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, e.episode.title)
        putExtra(Intent.EXTRA_TEXT, "${e.episode.title} (${e.showTitle})\n${e.episode.link ?: e.episode.audioUrl}")
    },
    null,
)
