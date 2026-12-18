package com.gregmking.earnest.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberCurrentMediaItemState
import androidx.media3.ui.compose.state.rememberNextButtonState
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import androidx.media3.ui.compose.state.rememberSeekBackButtonState
import androidx.media3.ui.compose.state.rememberSeekForwardButtonState
import com.gregmking.earnest.R
import com.gregmking.earnest.core.design.CoverTheme
import com.gregmking.earnest.core.design.rememberCoverSeed
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.motion.Motion
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.Artwork
import com.gregmking.earnest.core.ui.SkipIcon
import com.gregmking.earnest.core.ui.clockTime
import com.gregmking.earnest.data.db.ChapterEntity
import com.gregmking.earnest.playback.episodeId
import com.gregmking.earnest.playback.showId
import java.text.DecimalFormat

/**
 * Now Playing, in the episode's artwork colors: the artwork, title and show, the current
 * chapter, a wavy seek bar, skip back, play and skip forward, then the volume and where the sound
 * is going. Below them, speed (with Trim silence), chapters, and the next episode from New.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun NowPlayingScreen(
    player: Player,
    vm: PlayerViewModel,
    onClose: () -> Unit,
    onOpenEpisode: (Long) -> Unit,
    onOpenShow: (Long) -> Unit,
    modifier: Modifier = Modifier,
    /** A finger is on the seek bar: the page must not move until it lifts. */
    onScrubbing: (Boolean) -> Unit = {},
) {
    val item = rememberCurrentMediaItemState(player)
    val metadata = item.mediaMetadata
    val episodeId = item.mediaItem?.episodeId
    val artUrl = metadata.artworkUri?.toString()
    val seed = rememberCoverSeed(artUrl)
    val chapters by remember(episodeId) { vm.chapters(episodeId) }.collectAsStateWithLifecycle(emptyList())
    val speed by vm.speed.collectAsStateWithLifecycle()
    val trimSilence by vm.trimSilence.collectAsStateWithLifecycle()
    val progress = rememberProgressStateWithTickInterval(player, tickIntervalMs = 500)
    val failed = rememberPlayerError(player)
    var sheet by rememberSaveable { mutableStateOf<Sheet?>(null) }
    val haptics = rememberHaptics()

    CoverTheme(seed) {
        val c = MaterialTheme.colorScheme
        Surface(color = c.surfaceContainer, contentColor = c.onSurface, modifier = modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
                // Landscape on a wide window: the cover on the left, everything else beside it.
                val wide = maxWidth > maxHeight && maxWidth >= WIDE_WINDOW
                // A phone on its side has little height: closer together, everything fits at once.
                val gap = if (wide && maxHeight < COMPACT_HEIGHT) 4.dp else 16.dp
                val topBar: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose, shapes = IconButtonDefaults.shapes()) {
                        Icon(painterResource(AppIcons.KeyboardArrowDown), contentDescription = stringResource(R.string.close_player))
                    }
                    Text(
                        stringResource(R.string.now_playing),
                        style = MaterialTheme.typography.labelLarge,
                        color = c.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { episodeId?.let(onOpenEpisode) },
                        enabled = episodeId != null,
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(painterResource(AppIcons.Info), contentDescription = stringResource(R.string.episode_details))
                    }
                }
                }
                val details: @Composable ColumnScope.() -> Unit = {
                Text(
                    metadata.title?.toString().orEmpty(),
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().semantics { heading() },
                )
                Text(
                    metadata.artist?.toString().orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    color = c.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp).clickable(enabled = metadata.showId != null) { metadata.showId?.let(onOpenShow) },
                )
                val chapter = chapters.lastOrNull { it.startMs <= progress.currentPositionMs }
                AnimatedVisibility(visible = chapter != null, enter = fadeIn(Motion.fade()), exit = fadeOut(Motion.fade())) {
                    Text(
                        chapter?.title.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp).clickable { sheet = Sheet.Chapters },
                    )
                }
                if (failed) Text(
                    stringResource(R.string.playback_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Spacer(Modifier.size(gap + 4.dp))
                val duration = progress.durationMs.takeIf { it > 0 } ?: metadata.durationMs ?: 0L
                WavySeekBar(
                    progress = { if (duration > 0) progress.currentPositionMs.toFloat() / duration else 0f },
                    playing = player.isPlaying,
                    onSeek = { f -> if (duration > 0) player.seekTo((f * duration).toLong()) },
                    valueText = clockTime(progress.currentPositionMs),
                    onTouch = onScrubbing,
                )
                Row(Modifier.fillMaxWidth()) {
                    Text(clockTime(progress.currentPositionMs), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                    if (duration > 0) Text(
                        "-" + clockTime((duration - progress.currentPositionMs).coerceAtLeast(0)),
                        style = MaterialTheme.typography.labelMedium,
                        color = c.onSurfaceVariant,
                    )
                }
                Controls(player, Modifier.padding(top = gap), playHeight = if (gap < 16.dp) 72.dp else 88.dp)
                Row(
                    Modifier.fillMaxWidth().padding(top = gap),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                ) {
                    VolumeSlider(Modifier.weight(1f))
                    OutputChip()
                }
                }
                val actions: @Composable () -> Unit = {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = gap),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(onClick = { haptics.press(); sheet = Sheet.Speed }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(painterResource(AppIcons.Speed), contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.speed_value, formatSpeed(speed)))
                    }
                    if (chapters.isNotEmpty()) FilledTonalIconButton(
                        onClick = { haptics.press(); sheet = Sheet.Chapters },
                        shapes = IconButtonDefaults.shapes(),
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(painterResource(AppIcons.Chapters), contentDescription = stringResource(R.string.chapters))
                    }
                    val next = rememberNextButtonState(player)
                    FilledTonalIconButton(
                        onClick = { haptics.press(); next.onClick() },
                        enabled = next.isEnabled,
                        shapes = IconButtonDefaults.shapes(),
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(painterResource(AppIcons.SkipNextFilled), contentDescription = stringResource(R.string.next_episode))
                    }
                }
                }
                if (wide) {
                    val artSize = min(maxWidth / 2 - 48.dp, maxHeight - 48.dp).coerceAtMost(420.dp)
                    Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { Artwork(artUrl, artSize) }
                        Spacer(Modifier.width(24.dp))
                        // Scrolls only when it has to, so a swipe down still closes the player.
                        val scroll = rememberScrollState()
                        Column(
                            Modifier.weight(1f).widthIn(max = 560.dp).fillMaxHeight().verticalScroll(scroll, enabled = scroll.maxValue > 0),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            topBar()
                            Spacer(Modifier.size(gap / 2))
                            details()
                            Spacer(Modifier.size(gap))
                            actions()
                        }
                    }
                } else {
                    // Too short for a cover (split screen): the controls alone, scrolling if they must.
                    val compact = maxHeight < COMPACT_HEIGHT
                    val scroll = rememberScrollState()
                    Column(
                        Modifier.widthIn(max = 560.dp).fillMaxSize().padding(horizontal = 24.dp)
                            .then(if (compact) Modifier.verticalScroll(scroll, enabled = scroll.maxValue > 0) else Modifier),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        topBar()
                        // The cover takes the room the controls leave, so nothing runs off the bottom.
                        if (!compact) BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                            Artwork(artUrl, min(maxWidth, maxHeight).coerceAtMost(420.dp))
                        }
                        details()
                        Spacer(Modifier.size(16.dp))
                        actions()
                    }
                }
            }
        }
        when (sheet) {
            Sheet.Speed -> SpeedSheet(
                speed = speed,
                trimSilence = trimSilence,
                onSpeed = vm::setSpeed,
                onTrimSilence = vm::setTrimSilence,
                onDismiss = { sheet = null },
            )
            Sheet.Chapters -> ChaptersSheet(
                chapters = chapters,
                positionMs = progress.currentPositionMs,
                onChapter = { player.seekTo(it.startMs); if (!player.playWhenReady) player.play() },
                onDismiss = { sheet = null },
            )
            null -> {}
        }
    }
}

private enum class Sheet { Speed, Chapters }

/** From this width, a landscape window puts the cover beside the controls. */
private val WIDE_WINDOW = 600.dp

/** Below this height, a portrait window (split screen) has no room for the cover. */
private val COMPACT_HEIGHT = 540.dp

/** Skip back, a big play/pause that morphs between a pill and a rounded square, skip forward. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun Controls(player: Player, modifier: Modifier = Modifier, playHeight: Dp = 88.dp) {
    val haptics = rememberHaptics()
    val playPause = rememberPlayPauseButtonState(player)
    val back = rememberSeekBackButtonState(player)
    val forward = rememberSeekForwardButtonState(player)
    val c = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(
            onClick = { haptics.tick(); back.onClick() },
            enabled = back.isEnabled,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.size(64.dp),
        ) {
            val seconds = (back.seekBackAmountMs / 1_000).toInt()
            SkipIcon(seconds, forward = false, contentDescription = pluralStringResource(R.plurals.skip_back, seconds, seconds), size = 32.dp)
        }
        val source = remember { MutableInteractionSource() }
        val down by source.collectIsPressedAsState()
        val corner by animateDpAsState(
            when { down -> 20.dp; playPause.showPlay -> 48.dp; else -> 28.dp }, Motion.component(), label = "play-corner",
        )
        FilledIconButton(
            onClick = { haptics.press(); playPause.onClick() },
            enabled = playPause.isEnabled,
            shape = RoundedCornerShape(corner),
            interactionSource = source,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = c.primary, contentColor = c.onPrimary),
            modifier = Modifier.size(width = 112.dp, height = playHeight),
        ) {
            PlayPauseIcon(!playPause.showPlay, Modifier.size(40.dp))
        }
        FilledTonalIconButton(
            onClick = { haptics.tick(); forward.onClick() },
            enabled = forward.isEnabled,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.size(64.dp),
        ) {
            val seconds = (forward.seekForwardAmountMs / 1_000).toInt()
            SkipIcon(seconds, forward = true, contentDescription = pluralStringResource(R.plurals.skip_forward, seconds, seconds), size = 32.dp)
        }
    }
}

private val speedFormat = DecimalFormat("0.0#")

/** "1.0", "1.25", "2.0". */
fun formatSpeed(speed: Float): String = speedFormat.format(speed)
