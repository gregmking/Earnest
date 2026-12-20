package com.gregmking.earnest.feature.player

import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import androidx.media3.ui.compose.state.ProgressStateWithTickInterval
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import androidx.media3.ui.compose.state.rememberSeekBackButtonState
import androidx.media3.ui.compose.state.rememberSeekForwardButtonState
import com.gregmking.earnest.R
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.motion.Motion
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.SkipIcon
import com.gregmking.earnest.core.ui.clockTime
import kotlinx.coroutines.delay

/**
 * Connected Audio / Video toggle for episodes that publish a video stream in their RSS feed.
 * Uses Material 3 Expressive connected toggle shapes matching the rest of Earnest.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AudioVideoToggle(
    isVideo: Boolean,
    onSelectVideo: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val c = MaterialTheme.colorScheme
    val colors = ToggleButtonDefaults.colors(
        containerColor = c.surfaceContainerHighest,
        contentColor = c.onSurfaceVariant,
        checkedContainerColor = c.secondaryContainer,
        checkedContentColor = c.onSecondaryContainer,
    )
    Row(
        modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToggleButton(
            checked = !isVideo,
            onCheckedChange = { if (isVideo) { haptics.tick(); onSelectVideo(false) } },
            shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
            colors = colors,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            modifier = Modifier.heightIn(min = 36.dp).semantics { role = Role.RadioButton },
        ) {
            Icon(painterResource(AppIcons.Headphones), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.mode_audio), style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
        ToggleButton(
            checked = isVideo,
            onCheckedChange = { if (!isVideo) { haptics.tick(); onSelectVideo(true) } },
            shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
            colors = colors,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            modifier = Modifier.heightIn(min = 36.dp).semantics { role = Role.RadioButton },
        ) {
            Icon(painterResource(AppIcons.Videocam), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.mode_video), style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/**
 * Inline rounded-corner video frame inside Now Playing's cover area. Uses a TextureView surface so
 * Compose rounded clipping, transitions and PlayerSheet swipe-down stay crisp. Pass [active] = false
 * while [FullscreenVideoOverlay] is open so only one PlayerSurface attaches to [player] at a time.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun InlineVideoFrame(
    player: Player,
    onFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = true,
) {
    val videoState = rememberVideoState(player)
    var showOverlay by remember { mutableStateOf(true) }
    val haptics = rememberHaptics()
    LaunchedEffect(videoState.playing) { if (!videoState.playing) showOverlay = true }
    val controls = rememberControlTimeout(OVERLAY_TIMEOUT_MS, showOverlay && videoState.playing) {
        showOverlay = false
    }
    FitAspectBox(videoState.aspectRatio, modifier) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(24.dp))
                .background(Color.Black)
                .then(controls)
                .clickable(
                    onClickLabel = stringResource(if (showOverlay) R.string.hide_video_controls else R.string.show_video_controls),
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { showOverlay = !showOverlay },
            contentAlignment = Alignment.Center,
        ) {
            if (active) {
                PlayerSurface(
                    player = player,
                    surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            AnimatedVisibility(
                visible = active && videoState.loading,
                enter = fadeIn(Motion.fade()),
                exit = fadeOut(Motion.fade()),
            ) {
                LoadingIndicator(color = Color.White)
            }
            AnimatedVisibility(
                visible = showOverlay,
                enter = fadeIn(Motion.fade()),
                exit = fadeOut(Motion.fade()),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(Modifier.fillMaxSize()) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))),
                    )
                    FilledTonalIconButton(
                        onClick = { haptics.press(); onFullscreen() },
                        shapes = IconButtonDefaults.shapes(),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = Color.Black.copy(alpha = 0.52f),
                            contentColor = Color.White,
                        ),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).size(44.dp),
                    ) {
                        Icon(painterResource(AppIcons.Fullscreen), contentDescription = stringResource(R.string.fullscreen), modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
    }
}

/**
 * Edge-to-edge fullscreen video view over Now Playing, with auto-hiding M3E transport controls,
 * seek bar, audio switcher and immersive system bars.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun FullscreenVideoOverlay(
    player: Player,
    title: String,
    show: String,
    progress: ProgressStateWithTickInterval,
    metadataDurationMs: Long?,
    onSwitchToAudio: () -> Unit,
    onExit: () -> Unit,
) {
    BackHandler(onBack = onExit)
    ImmersiveSystemBars()
    val videoState = rememberVideoState(player)
    val playPause = rememberPlayPauseButtonState(player)
    val back = rememberSeekBackButtonState(player)
    val forward = rememberSeekForwardButtonState(player)
    val haptics = rememberHaptics()
    var showControls by remember { mutableStateOf(true) }
    var scrubbing by remember { mutableStateOf(false) }

    LaunchedEffect(playPause.showPlay) { if (playPause.showPlay) showControls = true }
    val controls = rememberControlTimeout(FULLSCREEN_OVERLAY_TIMEOUT_MS, showControls && videoState.playing && !scrubbing) {
        showControls = false
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .then(controls)
            .clickable(
                onClickLabel = stringResource(if (showControls) R.string.hide_video_controls else R.string.show_video_controls),
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { showControls = !showControls },
        contentAlignment = Alignment.Center,
    ) {
        FitAspectBox(videoState.aspectRatio, Modifier.fillMaxSize()) {
            PlayerSurface(
                player = player,
                surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
                modifier = Modifier.fillMaxSize(),
            )
        }
        AnimatedVisibility(
            visible = videoState.loading,
            enter = fadeIn(Motion.fade()),
            exit = fadeOut(Motion.fade()),
        ) {
            LoadingIndicator(color = Color.White)
        }
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(Motion.fade()),
            exit = fadeOut(Motion.fade()),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                // Top bar: episode info, Audio pill, Exit fullscreen.
                Row(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (show.isNotEmpty()) Text(show, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Surface(
                        onClick = { haptics.tick(); onSwitchToAudio() },
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.18f),
                        contentColor = Color.White,
                    ) {
                        Row(
                            Modifier.heightIn(min = 36.dp).padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(painterResource(AppIcons.Headphones), contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.mode_audio), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    IconButton(
                        onClick = { haptics.press(); onExit() },
                        shapes = IconButtonDefaults.shapes(),
                        colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White),
                    ) {
                        Icon(painterResource(AppIcons.FullscreenExit), contentDescription = stringResource(R.string.exit_fullscreen))
                    }
                }

                // Center transport controls: skip back, morphing play/pause, skip forward.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalIconButton(
                            onClick = { haptics.tick(); back.onClick() },
                            enabled = back.isEnabled,
                            shapes = IconButtonDefaults.shapes(),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = Color.White.copy(alpha = 0.2f),
                                contentColor = Color.White,
                            ),
                            modifier = Modifier.size(60.dp),
                        ) {
                            val seconds = (back.seekBackAmountMs / 1_000).toInt()
                            SkipIcon(seconds, forward = false, contentDescription = pluralStringResource(R.plurals.skip_back, seconds, seconds), size = 30.dp)
                        }
                        val source = remember { MutableInteractionSource() }
                        val down by source.collectIsPressedAsState()
                        val corner by animateDpAsState(
                            when { down -> 18.dp; playPause.showPlay -> 38.dp; else -> 24.dp }, Motion.component(), label = "fs-play-corner",
                        )
                        FilledIconButton(
                            onClick = { haptics.press(); playPause.onClick() },
                            enabled = playPause.isEnabled,
                            shape = RoundedCornerShape(corner),
                            interactionSource = source,
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White, contentColor = Color.Black),
                            modifier = Modifier.size(88.dp, 76.dp),
                        ) {
                            PlayPauseIcon(!playPause.showPlay, Modifier.size(38.dp))
                        }
                        FilledTonalIconButton(
                            onClick = { haptics.tick(); forward.onClick() },
                            enabled = forward.isEnabled,
                            shapes = IconButtonDefaults.shapes(),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = Color.White.copy(alpha = 0.2f),
                                contentColor = Color.White,
                            ),
                            modifier = Modifier.size(60.dp),
                        ) {
                            val seconds = (forward.seekForwardAmountMs / 1_000).toInt()
                            SkipIcon(seconds, forward = true, contentDescription = pluralStringResource(R.plurals.skip_forward, seconds, seconds), size = 30.dp)
                        }
                    }
                }

                // Bottom seek bar + times.
                val duration = progress.durationMs.takeIf { it > 0 } ?: metadataDurationMs ?: 0L
                var scrub by remember { mutableStateOf<Float?>(null) }
                val position = scrub?.let { (it * duration).toLong() } ?: progress.currentPositionMs
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                    WavySeekBar(
                        progress = { if (duration > 0) progress.currentPositionMs.toFloat() / duration else 0f },
                        playing = !playPause.showPlay,
                        onSeek = { f -> if (duration > 0) player.seekTo((f * duration).toLong()) },
                        valueText = stringResource(R.string.position_of_duration, clockTime(position), clockTime(duration)),
                        onScrub = { scrub = it },
                        onTouch = { scrubbing = it },
                    )
                    val timeStyle = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")
                    Row(Modifier.fillMaxWidth()) {
                        Text(clockTime(position), style = timeStyle, color = Color.White)
                        Spacer(Modifier.weight(1f))
                        if (duration > 0) Text("\u2212" + clockTime((duration - position).coerceAtLeast(0)), style = timeStyle, color = Color.White.copy(alpha = 0.8f))
                    }
                }
            }
        }
    }
}

/** Keeps the screen awake while actively watching video. */
@Composable
fun KeepScreenOn(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, enabled) {
        val window = (view.context as? Activity)?.window
        if (enabled) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            if (enabled) window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

/** Fits [content] inside the available bounds at [aspectRatio] without clipping in portrait or landscape. */
@Composable
private fun FitAspectBox(
    aspectRatio: Float,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val containerRatio = if (maxHeight > 0.dp) maxWidth / maxHeight else aspectRatio
        val fit = if (containerRatio > aspectRatio) {
            Modifier.fillMaxHeight().aspectRatio(aspectRatio, matchHeightConstraintsFirst = true)
        } else {
            Modifier.fillMaxWidth().aspectRatio(aspectRatio)
        }
        Box(fit, contentAlignment = Alignment.Center, content = content)
    }
}

@Composable
private fun ImmersiveSystemBars() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

private data class VideoSurfaceState(
    val aspectRatio: Float,
    val loading: Boolean,
    val playing: Boolean,
)

@Composable
private fun rememberVideoState(player: Player): VideoSurfaceState {
    fun ratio(size: VideoSize): Float =
        if (size.width > 0 && size.height > 0) ((size.width * size.pixelWidthHeightRatio) / size.height).coerceIn(0.56f, 2.39f)
        else 16f / 9f

    var aspect by remember(player) { mutableFloatStateOf(ratio(player.videoSize)) }
    var playbackState by remember(player) { mutableIntStateOf(player.playbackState) }
    var hasError by remember(player) { mutableStateOf(player.playerError != null) }
    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    var firstFrame by remember(player) { mutableStateOf(player.videoSize.width > 0 && player.playbackState == Player.STATE_READY) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) aspect = ratio(videoSize)
            }

            override fun onRenderedFirstFrame() {
                firstFrame = true
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                firstFrame = false
                hasError = false
            }

            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
                if (state == Player.STATE_BUFFERING || state == Player.STATE_READY) hasError = false
                if (state == Player.STATE_IDLE) firstFrame = false
            }

            override fun onPlayerError(error: PlaybackException) {
                hasError = true
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    val loading = !hasError && (playbackState == Player.STATE_BUFFERING || (playbackState == Player.STATE_READY && !firstFrame))
    return VideoSurfaceState(aspect, loading, playing)
}

/** Respect time-to-take-action preferences and restart the timer after each interaction. */
@Composable
internal fun rememberControlTimeout(defaultMs: Long, enabled: Boolean, hide: () -> Unit): Modifier {
    val timeout = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(
        defaultMs, containsIcons = true, containsText = true, containsControls = true,
    ) ?: defaultMs
    var focused by remember { mutableStateOf(false) }
    var touching by remember { mutableStateOf(false) }
    var interaction by remember { mutableIntStateOf(0) }
    val onHide by androidx.compose.runtime.rememberUpdatedState(hide)
    LaunchedEffect(enabled, timeout, focused, touching, interaction) {
        if (enabled && !focused && !touching) {
            delay(timeout)
            onHide()
        }
    }
    return Modifier.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            touching = true
            try {
                // Children may consume a press or drag. Keep the overlay alive until
                // every pointer lifts, even when a control handles the gesture.
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                } while (event.changes.any { it.pressed })
            } finally {
                touching = false
                interaction++
            }
        }
    }.onFocusChanged { focused = it.hasFocus }.focusGroup()
}

private const val OVERLAY_TIMEOUT_MS = 3_000L
private const val FULLSCREEN_OVERLAY_TIMEOUT_MS = 3_500L
