package com.gregmking.earnest.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberCurrentMediaItemState
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import androidx.media3.ui.compose.state.rememberProgressStateWithTickCount
import com.gregmking.earnest.R
import com.gregmking.earnest.core.design.CoverTheme
import com.gregmking.earnest.core.design.SECONDARY_TEXT_RATIO
import com.gregmking.earnest.core.design.TEXT_RATIO
import com.gregmking.earnest.core.design.readableOn
import com.gregmking.earnest.core.design.rememberCoverSeed
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.motion.Motion
import com.gregmking.earnest.core.motion.ThresholdLatch
import com.gregmking.earnest.core.motion.rubberBand
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.Artwork
import com.gregmking.earnest.core.ui.runningTime
import com.gregmking.earnest.data.ads.AdBreak
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * The mini player above the navigation bar, in the episode's artwork colors. Tap or swipe up to
 * open Now Playing. Hidden while nothing is loaded; it rises in when an episode starts and sinks
 * away when playback ends. During an ad break in [ads], a Skip ad button sits beside Play.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun MiniPlayer(
    player: Player,
    expanded: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    ads: List<AdBreak> = emptyList(),
    onSkipAd: (AdBreak) -> Unit = {},
) {
    val item = rememberCurrentMediaItemState(player)
    // Keep showing the last episode while the card leaves, so it doesn't blank on the way out.
    val lastShown = remember { LastShown(item.mediaMetadata) }
    val metadata = if (item.mediaItem != null) item.mediaMetadata else lastShown.metadata
    SideEffect { if (item.mediaItem != null) lastShown.metadata = item.mediaMetadata }
    val artUrl = metadata.artworkUri?.toString()
    val seed = rememberCoverSeed(artUrl)
    val playPause = rememberPlayPauseButtonState(player)
    val haptics = rememberHaptics()
    // Swipe up opens Now Playing: the card lifts a little with resistance and ticks at the
    // point where letting go will open it.
    val scope = rememberCoroutineScope()
    val lift = remember { Animatable(0f) }
    var rawLift by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val openAt = with(density) { 28.dp.toPx() }
    val openLatch = remember(haptics) { ThresholdLatch { haptics.threshold() } }
    val liftSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val liftState = rememberDraggableState { delta ->
        rawLift = (rawLift + delta).coerceAtMost(0f)
        scope.launch(start = CoroutineStart.UNDISPATCHED) { lift.snapTo(rubberBand(rawLift, openAt * 1.6f)) }
        openLatch.update(-rawLift > openAt)
    }
    AnimatedVisibility(
        visible = item.mediaItem != null,
        enter = expandVertically(Motion.surface(), expandFrom = Alignment.Top) + slideInVertically(Motion.surface()) { it } + fadeIn(Motion.fade()),
        exit = shrinkVertically(Motion.surface(), shrinkTowards = Alignment.Top) + slideOutVertically(Motion.surface()) { it } + fadeOut(Motion.fade()),
    ) {
        Box(
            modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp).heightIn(min = 68.dp)
                .draggable(
                    liftState,
                    Orientation.Vertical,
                    enabled = !expanded,
                    onDragStarted = { rawLift = 0f; openLatch.reset() },
                    onDragStopped = { v ->
                        val open = -rawLift > openAt || v < -with(density) { 900.dp.toPx() }
                        rawLift = 0f
                        if (open) onOpen()
                        lift.animateTo(0f, liftSpec, initialVelocity = v)
                    },
                )
                .graphicsLayer { translationY = lift.value },
        ) {
            AnimatedVisibility(visible = !expanded, enter = fadeIn(), exit = fadeOut()) {
                // Ticks only while visible; Now Playing has its own seek bar.
                val progress = rememberProgressStateWithTickCount(player, totalTickCount = 300)
                CoverTheme(seed) {
                    val c = MaterialTheme.colorScheme
                    // Artwork containers can be mid-tones, where the scheme's on-color reads weakly:
                    // keep its tint but at Material's text contrast.
                    val titleColor = remember(c) { readableOn(c.primaryContainer, c.onPrimaryContainer, TEXT_RATIO) }
                    val showColor = remember(c) { readableOn(c.primaryContainer, c.onPrimaryContainer, SECONDARY_TEXT_RATIO) }
                    val progressColor = remember(c) { readableOn(c.primaryContainer, c.primary, SECONDARY_TEXT_RATIO) }
                    Surface(
                        onClick = onOpen,
                        shape = RoundedCornerShape(22.dp),
                        color = c.primaryContainer,
                        contentColor = titleColor,
                        shadowElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box {
                            Row(
                                Modifier.heightIn(min = 68.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Artwork(artUrl, 48.dp)
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        metadata.title?.toString().orEmpty(),
                                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    // Counted in minutes, so it recomposes once a minute rather than on each tick.
                                    val minutesLeft by remember(progress, metadata) {
                                        derivedStateOf {
                                            val duration = player.duration.takeIf { it > 0 } ?: metadata.durationMs ?: 0L
                                            (duration * (1f - progress.currentPositionProgress.coerceIn(0f, 1f)) / 60_000f).roundToInt()
                                        }
                                    }
                                    val show = metadata.artist?.toString().orEmpty()
                                    Text(
                                        if (minutesLeft > 0) stringResource(R.string.show_and_date, show, stringResource(R.string.time_left, runningTime(minutesLeft * 60_000L))) else show,
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                        color = showColor,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                val ad by remember(progress, metadata, ads) {
                                    derivedStateOf {
                                        val duration = player.duration.takeIf { it > 0 } ?: metadata.durationMs ?: 0L
                                        val at = (duration * progress.currentPositionProgress.coerceIn(0f, 1f)).toLong()
                                        ads.firstOrNull { at in it }
                                    }
                                }
                                AnimatedVisibility(visible = ad != null, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
                                    FilledTonalIconButton(
                                        onClick = { ad?.let { haptics.press(); onSkipAd(it) } },
                                        shapes = IconButtonDefaults.shapes(),
                                        colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = c.surfaceContainerHighest, contentColor = c.onSurface),
                                    ) {
                                        Icon(painterResource(AppIcons.AdOff), contentDescription = stringResource(R.string.skip_ad))
                                    }
                                }
                                // Rounded square while playing, pill while paused, tighter while pressed.
                                val playSource = remember { MutableInteractionSource() }
                                val down by playSource.collectIsPressedAsState()
                                val corner by animateDpAsState(
                                    when { down -> 10.dp; playPause.showPlay -> 24.dp; else -> 16.dp }, Motion.component(), label = "mini-play",
                                )
                                FilledIconButton(
                                    onClick = { haptics.press(); playPause.onClick() },
                                    enabled = playPause.isEnabled,
                                    shape = RoundedCornerShape(corner),
                                    interactionSource = playSource,
                                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = c.primary, contentColor = c.onPrimary),
                                    modifier = Modifier.size(52.dp, 48.dp),
                                ) {
                                    PlayPauseIcon(!playPause.showPlay)
                                }
                            }
                            // Thin progress line along the bottom edge, redrawn alone on each tick.
                            Box(
                                Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).fillMaxWidth().height(3.dp)
                                    .clip(RoundedCornerShape(2.dp)).background(progressColor.copy(alpha = 0.26f))
                                    .drawBehind {
                                        val fraction = progress.currentPositionProgress.coerceIn(0f, 1f)
                                        drawRoundRect(progressColor, size = size.copy(width = size.width * fraction), cornerRadius = CornerRadius(2.dp.toPx()))
                                    },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The episode the card last showed; written after composition, read while the card leaves. */
private class LastShown(var metadata: MediaMetadata)
