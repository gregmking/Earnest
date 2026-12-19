package com.gregmking.earnest.feature.episodes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gregmking.earnest.R
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.Artwork
import com.gregmking.earnest.core.ui.NowPlayingBars
import com.gregmking.earnest.core.ui.SegmentGap
import com.gregmking.earnest.core.ui.clockTime
import com.gregmking.earnest.core.ui.formatNumber
import com.gregmking.earnest.core.ui.segmentedColors
import com.gregmking.earnest.data.db.ChapterEntity

/**
 * Chapter [index] of [count]: its artwork (when chapters carry pictures) or number (with moving
 * bars for the [current] one), name and start time, and a button for the chapter's link when it
 * has one.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChapterRow(
    chapter: ChapterEntity,
    index: Int,
    count: Int,
    current: Boolean,
    playing: Boolean,
    container: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showArtwork: Boolean = false,
    fallbackArtUrl: String? = null,
) {
    val c = MaterialTheme.colorScheme
    val content = if (current) c.onSecondaryContainer else c.onSurfaceVariant
    SegmentedListItem(
        onClick = onClick,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = segmentedColors(if (current) c.secondaryContainer else container),
        leadingContent = {
            if (showArtwork) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                    Artwork(chapter.imageUrl ?: fallbackArtUrl, 44.dp, fallbackUrl = fallbackArtUrl)
                    if (current) {
                        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                            NowPlayingBars(playing = playing, color = Color.White)
                        }
                    }
                }
            } else {
                Box(Modifier.widthIn(min = 24.dp), contentAlignment = Alignment.Center) {
                    if (current) NowPlayingBars(playing = playing, color = content)
                    else Text(formatNumber(index + 1), style = MaterialTheme.typography.labelLarge, color = content)
                }
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                chapter.url?.let { url ->
                    val links = LocalUriHandler.current
                    IconButton(onClick = { links.openUri(url) }, shapes = IconButtonDefaults.shapes()) {
                        Icon(painterResource(AppIcons.OpenInNew), contentDescription = stringResource(R.string.chapter_link), tint = content)
                    }
                }
                Text(clockTime(chapter.startMs), style = MaterialTheme.typography.labelLarge, color = content)
            }
        },
        modifier = modifier.padding(bottom = SegmentGap).semantics { selected = current },
    ) {
        Text(chapter.title, style = MaterialTheme.typography.titleMedium, color = if (current) c.onSecondaryContainer else c.onSurface)
    }
}
