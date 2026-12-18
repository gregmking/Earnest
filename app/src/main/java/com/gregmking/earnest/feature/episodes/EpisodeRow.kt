package com.gregmking.earnest.feature.episodes

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gregmking.earnest.R
import com.gregmking.earnest.core.design.listItem
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.motion.Motion
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.Artwork
import com.gregmking.earnest.core.ui.SegmentGap
import com.gregmking.earnest.core.ui.publishDate
import com.gregmking.earnest.core.ui.runningTime
import com.gregmking.earnest.core.ui.segmentShape
import com.gregmking.earnest.data.db.EpisodeEntity

/**
 * One episode in a segmented list: artwork (in lists that mix shows), a line naming the show
 * and date, the title, and how long it is or how much is left. The check button marks it
 * played. Tapping the row opens [onClick].
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EpisodeRow(
    episode: EpisodeEntity,
    index: Int,
    count: Int,
    onClick: () -> Unit,
    onPlayedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** The show's name, in lists that mix shows; the date alone otherwise. */
    showTitle: String? = null,
    artUrl: String? = null,
) {
    val haptics = rememberHaptics()
    val c = MaterialTheme.colorScheme
    val titleColor by animateColorAsState(if (episode.played) c.onSurfaceVariant else c.onSurface, Motion.fade(), label = "episode-title")
    val date = publishDate(episode.publishedAt)
    val overline = when {
        showTitle != null && date.isNotEmpty() -> stringResource(R.string.show_and_date, showTitle, date)
        showTitle != null -> showTitle
        else -> date
    }
    Surface(
        shape = segmentShape(index, count),
        color = c.listItem,
        modifier = modifier.fillMaxWidth().padding(bottom = SegmentGap),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .heightIn(min = 72.dp)
                .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (showTitle != null) Artwork(artUrl, 56.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (overline.isNotEmpty()) Text(
                    overline,
                    style = MaterialTheme.typography.labelMedium,
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    episode.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = titleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                EpisodeMeta(episode, Modifier.padding(top = 4.dp))
            }
            IconToggleButton(
                checked = episode.played,
                onCheckedChange = { haptics.toggle(it); onPlayedChange(it) },
                shapes = IconButtonDefaults.toggleableShapes(),
            ) {
                Icon(
                    painterResource(if (episode.played) AppIcons.CheckCircleFilled else AppIcons.CheckCircle),
                    contentDescription = stringResource(if (episode.played) R.string.mark_unplayed else R.string.mark_played),
                    tint = if (episode.played) c.primary else c.onSurfaceVariant,
                )
            }
        }
    }
}

/** "47 min", "12 min left" with a progress bar, or "Played · 58 min"; trailers and bonuses say so. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EpisodeMeta(episode: EpisodeEntity, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val length = episode.durationMs?.let { runningTime(it) }
    val started = !episode.played && episode.positionMs > 0
    val label = when {
        episode.played -> length?.let { stringResource(R.string.played_length, it) } ?: stringResource(R.string.played)
        started && episode.durationMs != null -> stringResource(R.string.time_left, runningTime((episode.durationMs - episode.positionMs).coerceAtLeast(0)))
        else -> length
    }
    val kind = when (episode.type) {
        "trailer" -> stringResource(R.string.trailer)
        "bonus" -> stringResource(R.string.bonus)
        else -> null
    }
    val text = listOfNotNull(kind, label).joinToString(" · ")
    if (text.isEmpty() && !started) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (episode.played) Icon(painterResource(AppIcons.Check), contentDescription = null, tint = c.onSurfaceVariant, modifier = Modifier.size(16.dp))
        if (started && episode.durationMs != null) {
            LinearWavyProgressIndicator(
                progress = { (episode.positionMs.toFloat() / episode.durationMs).coerceIn(0f, 1f) },
                modifier = Modifier.size(width = 48.dp, height = 10.dp),
            )
        }
        if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, maxLines = 1)
    }
}

/** A heading above a group of rows ("Today", "Episodes"). */
fun LazyListScope.sectionHeader(key: Any, text: @Composable () -> String) = item(key = key, contentType = "header") {
    Text(
        text(),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp).semantics { heading() },
    )
}
