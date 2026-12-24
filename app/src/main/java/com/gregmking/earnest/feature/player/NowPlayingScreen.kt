package com.gregmking.earnest.feature.player

import com.gregmking.earnest.data.downloads.DownloadStatus
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.ProgressStateWithTickInterval
import androidx.media3.ui.compose.state.rememberCurrentMediaItemState
import androidx.media3.ui.compose.state.rememberNextButtonState
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import androidx.media3.ui.compose.state.rememberSeekBackButtonState
import androidx.media3.ui.compose.state.rememberSeekForwardButtonState
import com.gregmking.earnest.R
import com.gregmking.earnest.core.design.ArtColor
import com.gregmking.earnest.core.design.CoverTheme
import com.gregmking.earnest.core.design.isDark
import com.gregmking.earnest.core.design.rememberCoverLook
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.motion.Motion
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.core.ui.Artwork
import com.gregmking.earnest.core.ui.EarnestSnackbarHost
import com.gregmking.earnest.core.ui.FitText
import com.gregmking.earnest.core.ui.GroupedMenu
import com.gregmking.earnest.core.ui.LocalDownloads
import com.gregmking.earnest.core.ui.LocalSnackbarHostState
import com.gregmking.earnest.core.ui.MenuAction
import com.gregmking.earnest.core.ui.SkipIcon
import com.gregmking.earnest.core.ui.clockTime
import com.gregmking.earnest.data.ads.AdBreak
import com.gregmking.earnest.data.db.ChapterEntity
import com.gregmking.earnest.data.db.EpisodeWithShow
import com.gregmking.earnest.feature.episodes.shareIntent
import com.gregmking.earnest.feature.transcript.MeteredTranscribeDialog
import com.gregmking.earnest.feature.transcript.TranscriptState
import com.gregmking.earnest.feature.transcript.TranscriptView
import com.gregmking.earnest.feature.transcript.TranscriptViewModel
import com.gregmking.earnest.playback.episodeId
import com.gregmking.earnest.playback.hasVideo
import com.gregmking.earnest.playback.isVideo
import com.gregmking.earnest.playback.playFrom
import com.gregmking.earnest.playback.showId
import java.text.DecimalFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Now Playing, in the episode's artwork colors: the artwork, where it's playing from, the title
 * and show with Mark played, a wavy seek bar with the current chapter, one row of controls (speed,
 * skip back, play, skip forward, next), then the volume and where the sound is going.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun NowPlayingScreen(
    player: Player,
    vm: PlayerViewModel,
    transcriptVm: TranscriptViewModel,
    onClose: () -> Unit,
    onOpenEpisode: (Long) -> Unit,
    onOpenShow: (Long) -> Unit,
    modifier: Modifier = Modifier,
    /** The page is mostly on screen, so the system bars are drawn over it. */
    covers: Boolean = false,
    /** A finger is on the seek bar: the page must not move until it lifts. */
    onScrubbing: (Boolean) -> Unit = {},
    /** You said this stretch of the episode isn't an ad. */
    onNotAnAd: (Long, AdBreak) -> Unit = { id, ad -> vm.notAnAd(id, ad) },
) {
    val item = rememberCurrentMediaItemState(player)
    val metadata = item.mediaMetadata
    val episodeId = item.mediaItem?.episodeId
    val artUrl = metadata.artworkUri?.toString()
    val look = rememberCoverLook(artUrl)
    val episode by remember(episodeId) { vm.episode(episodeId) }.collectAsStateWithLifecycle(null)
    val allChapters by remember(episodeId) { vm.chapters(episodeId) }.collectAsStateWithLifecycle(emptyList())
    val chapters = remember(allChapters) { allChapters.filter { it.toc } }
    val skipAdButton by vm.skipAdButton.collectAsStateWithLifecycle()
    val adBreaks by remember(episodeId) { vm.adBreaks(episodeId) }.collectAsStateWithLifecycle(emptyList())
    val ads = if (!skipAdButton) emptyList() else adBreaks
    // MediaMetadata equality ignores extras. An audio/video swap can keep the same
    // episode ID, title and artwork, so observe the actual item on player events.
    var videoMode by remember(player) { mutableStateOf(player.currentMediaItem?.mediaMetadata?.isVideo == true) }
    var videoSize by remember(player) { mutableStateOf(player.videoSize) }
    var active by remember(player) { mutableStateOf(player.isPlaying) }
    var speed by remember(player) { mutableStateOf(player.playbackParameters.speed) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                videoMode = player.currentMediaItem?.mediaMetadata?.isVideo == true
            }
            override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) { videoSize = size }
            override fun onIsPlayingChanged(isPlaying: Boolean) { active = isPlaying }
            override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) {
                speed = playbackParameters.speed
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    val trimSilence by vm.trimSilence.collectAsStateWithLifecycle()
    val enhanceDialogue by vm.enhanceDialogue.collectAsStateWithLifecycle()
    val timer by vm.sleepTimer.collectAsStateWithLifecycle()
    val progress = rememberProgressStateWithTickInterval(player, tickIntervalMs = 500)
    val playPause = rememberPlayPauseButtonState(player)
    val failed = rememberPlayerError(player)
    var sheet by rememberSaveable { mutableStateOf<Sheet?>(null) }
    val actions = LocalPlayerActions.current
    val haptics = rememberHaptics()
    val hasVideo = metadata.hasVideo || episode?.episode?.hasVideo == true
    val isVideo = hasVideo && videoMode
    var fullscreenVideo by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(isVideo, episodeId) { if (!isVideo) fullscreenVideo = false }
    // The transcript takes the cover's place. Fetched only once it's opened.
    var showTranscript by rememberSaveable { mutableStateOf(false) }
    var transcriptSearchOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(showTranscript, episodeId) {
        if (!showTranscript) transcriptSearchOpen = false
        if (showTranscript && episodeId != null) transcriptVm.show(episodeId)
    }
    val transcript by transcriptVm.state.collectAsStateWithLifecycle()
    LaunchedEffect(transcript) {
        if (transcript !is TranscriptState.Ready) transcriptSearchOpen = false
    }
    // Preload chapter artwork into Coil's cache so transitions happen instantly without a blank frame.
    val preloadContext = LocalContext.current
    LaunchedEffect(allChapters) {
        val loader = SingletonImageLoader.get(preloadContext)
        allChapters.mapNotNull { it.imageUrl }.distinct().forEach { url ->
            loader.enqueue(ImageRequest.Builder(preloadContext).data(url).build())
        }
    }
    val activity = androidx.activity.compose.LocalActivity.current as? com.gregmking.earnest.MainActivity
    val watching = isVideo && !showTranscript && covers && sheet == null
    val ratio = if (videoSize.height > 0) videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height else 16f / 9
    LaunchedEffect(activity, watching, active, playPause.showPlay, ratio) {
        activity?.updatePip(watching && active, !playPause.showPlay, ratio)
    }
    DisposableEffect(activity) {
        onDispose { activity?.updatePip(false, false, 16f / 9) }
    }
    LaunchedEffect(activity?.floating, isVideo) {
        // There is no video to display when the queue rolls into an audio episode.
        if (activity?.floating == true && !isVideo) activity.moveTaskToBack(true)
    }
    if (activity?.floating == true && isVideo) {
        androidx.media3.ui.compose.PlayerSurface(player = player, modifier = Modifier.fillMaxSize())
        return
    }
    MeteredTranscribeDialog(transcriptVm)
    var warn by remember(episodeId) { mutableStateOf(false) }
    if (warn) androidx.compose.material3.AlertDialog(
        onDismissRequest = { warn = false },
        title = { Text(stringResource(R.string.metered_video)) },
        text = { Text(stringResource(R.string.metered_detail)) },
        confirmButton = { androidx.compose.material3.TextButton({ warn = false; vm.setVideoMode(true) }) {
            Text(stringResource(R.string.watch_video))
        } },
        dismissButton = { androidx.compose.material3.TextButton({ warn = false }) { Text(stringResource(R.string.cancel)) } },
    )
    // Keep the screen awake while watching video on Now Playing.
    KeepScreenOn(isVideo && !showTranscript && !playPause.showPlay && covers)
    // Lock PlayerSheet's vertical drag while fullscreen video is open.
    val currentOnScrubbing by rememberUpdatedState(onScrubbing)
    DisposableEffect(fullscreenVideo) {
        // Kept from when it was locked: by the time it's let go, fullscreenVideo is already false.
        val locked = fullscreenVideo
        if (locked) currentOnScrubbing(true)
        onDispose { if (locked) currentOnScrubbing(false) }
    }
    // Back leaves the transcript for the cover first, with a predictive back gesture preview.
    val transcriptBackProgress = remember { Animatable(0f) }
    val backScope = rememberCoroutineScope()
    val backSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    PredictiveBackHandler(enabled = showTranscript) { events ->
        try {
            events.collect { transcriptBackProgress.snapTo(Motion.PredictiveBack.transform(it.progress)) }
            showTranscript = false
            transcriptBackProgress.snapTo(0f)
        } catch (e: CancellationException) {
            backScope.launch { transcriptBackProgress.animateTo(0f, backSpec) }
            throw e
        }
    }
    // Close transcript search before dismissing the transcript itself.
    BackHandler(enabled = showTranscript && transcriptSearchOpen) { transcriptSearchOpen = false }

    val chapterArt by remember(allChapters) {
        derivedStateOf { allChapters.lastOrNull { it.startMs <= progress.currentPositionMs }?.imageUrl }
    }
    val activeArtUrl = chapterArt ?: artUrl
    val activeLook = rememberCoverLook(activeArtUrl) ?: look
    val backdropAlpha by animateFloatAsState(
        if (!isVideo && !showTranscript && activeLook?.image != null) 1f else 0f,
        Motion.albumChange(),
        label = "backdrop-alpha",
    )
    val shadowTint by animateColorAsState(
        activeLook?.edges?.let { ArtColor.mix(it.average, Color.Black, 0.55f) } ?: Color.Black,
        Motion.albumChange(),
        label = "cover-shadow-tint",
    )
    val coverElevation by animateDpAsState(if (playPause.showPlay) 8.dp else 18.dp, Motion.surface(), label = "cover-elevation")

    val appDark = MaterialTheme.colorScheme.isDark
    SystemBarIcons(lightIcons = if (covers) (fullscreenVideo || appDark) else appDark)

    CoverTheme(activeLook?.seed, dark = appDark, spec = Motion.albumChange()) {
        val c = MaterialTheme.colorScheme
        Surface(color = c.surfaceContainer, contentColor = c.onSurface, modifier = modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
            if (backdropAlpha > 0.01f) {
                CardBackdrop(
                    look = activeLook,
                    surface = { c.surfaceDim },
                    dark = appDark,
                    drift = covers && !playPause.showPlay && !isVideo && !showTranscript,
                    alpha = { backdropAlpha },
                )
            }
            // The keyboard must not remove the transcript and its focused search field in compact mode.
            val playerInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
            BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(playerInsets), contentAlignment = Alignment.TopCenter) {
                // Landscape on a wide window: the cover on the left, everything else beside it.
                val wide = maxWidth > maxHeight && maxWidth >= WIDE_WINDOW
                // Little height (a phone on its side, a small phone): closer together, so it all fits.
                val gap = if (maxHeight < if (wide) COMPACT_HEIGHT else SHORT_HEIGHT) 4.dp else 16.dp
                // Split screen leaves no room for the cover, so none for the transcript either.
                val hasCoverRoom = wide || maxHeight >= COMPACT_HEIGHT
                val topBar: @Composable () -> Unit = {
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onClose, shapes = IconButtonDefaults.shapes()) {
                            Icon(painterResource(AppIcons.KeyboardArrowDown), contentDescription = stringResource(R.string.close_player), modifier = Modifier.size(28.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        if (hasCoverRoom && showTranscript && transcript is TranscriptState.Ready) IconToggleButton(
                            checked = transcriptSearchOpen,
                            onCheckedChange = { haptics.toggle(it); transcriptSearchOpen = it },
                            shapes = IconButtonDefaults.toggleableShapes(),
                            colors = IconButtonDefaults.iconToggleButtonColors(checkedContainerColor = c.secondaryContainer, checkedContentColor = c.onSecondaryContainer),
                        ) {
                            Icon(painterResource(AppIcons.Search), contentDescription = stringResource(R.string.transcript_search))
                        }
                        if (hasCoverRoom) IconToggleButton(
                            checked = showTranscript,
                            onCheckedChange = { haptics.toggle(it); showTranscript = it },
                            shapes = IconButtonDefaults.toggleableShapes(),
                            colors = IconButtonDefaults.iconToggleButtonColors(checkedContainerColor = c.secondaryContainer, checkedContentColor = c.onSecondaryContainer),
                        ) {
                            Icon(painterResource(AppIcons.Transcript), contentDescription = stringResource(R.string.transcript))
                        }
                        IconButton(onClick = { sheet = Sheet.UpNext }, shapes = IconButtonDefaults.shapes()) {
                            Icon(painterResource(AppIcons.Queue), contentDescription = stringResource(R.string.up_next))
                        }
                        IconButton(onClick = { sheet = Sheet.Sleep }, shapes = IconButtonDefaults.shapes()) {
                            BadgedBox(badge = { if (timer.on) Badge(containerColor = c.primary) }) {
                                Icon(painterResource(AppIcons.Bedtime), contentDescription = stringResource(R.string.sleep_timer))
                            }
                        }
                        MoreMenu(episode, { player.currentPosition }, onOpenEpisode, onOpenShow)
                    }
                }
                // The cover rests a little smaller while paused, and springs back on play.
                val coverScale by animateFloatAsState(if (playPause.showPlay) 0.94f else 1f, Motion.surface(), label = "cover-scale")
                val transcriptView: @Composable () -> Unit = {
                    val back = transcriptBackProgress.value
                    TranscriptView(
                        state = transcript,
                        episode = episode,
                        positionMs = { progress.currentPositionMs },
                        onSeek = { player.playFrom(it) },
                        onRetry = transcriptVm::retry,
                        onTranscribe = { transcriptVm.transcribe() },
                        onStop = transcriptVm::stop,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            val s = 1f - 0.08f * back
                            scaleX = s
                            scaleY = s
                            alpha = 1f - 0.35f * back
                        },
                        ads = ads,
                        searchOpen = transcriptSearchOpen,
                        onCloseSearch = { transcriptSearchOpen = false },
                    )
                }
                // A chapter with its own picture shows it in the cover's place with an M3E expressive
                // fade-through and spatial scale; toc = false chapters participate too.
                val cover: @Composable (Dp) -> Unit = { size ->
                    val spatial = Motion.surface<Float>()
                    val effects = Motion.albumChange<Float>()
                    AnimatedContent(
                        targetState = activeArtUrl,
                        transitionSpec = {
                            (fadeIn(effects) + scaleIn(spatial, initialScale = 0.93f))
                                .togetherWith(fadeOut(effects) + scaleOut(effects, targetScale = 0.96f))
                        },
                        label = "cover",
                        modifier = Modifier.graphicsLayer { scaleX = coverScale; scaleY = coverScale },
                    ) { url ->
                        Box(Modifier.shadow(coverElevation, RoundedCornerShape(24.dp), clip = false, ambientColor = shadowTint, spotColor = shadowTint)) {
                            Artwork(url, size, fallbackUrl = artUrl)
                        }
                    }
                }
                val mediaStage: @Composable (Dp) -> Unit = { artSize ->
                    val mode = when {
                        showTranscript -> MediaStage.Transcript
                        isVideo -> MediaStage.Video
                        else -> MediaStage.Artwork
                    }
                    Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        if (hasVideo && !showTranscript) {
                            AudioVideoToggle(
                                isVideo = isVideo,
                                onSelectVideo = { video ->
                                    showTranscript = false
                                    val network = preloadContext.getSystemService(android.net.ConnectivityManager::class.java)
                                    if (video && network?.isActiveNetworkMetered == true) warn = true
                                    else vm.setVideoMode(video)
                                },
                                modifier = Modifier.padding(bottom = 12.dp),
                            )
                        }
                        val spatial = Motion.surface<Float>()
                        val fade = Motion.fade<Float>()
                        AnimatedContent(
                            targetState = mode,
                            transitionSpec = {
                                (fadeIn(fade) + scaleIn(spatial, initialScale = 0.95f))
                                    .togetherWith(fadeOut(fade) + scaleOut(fade, targetScale = 0.96f))
                            },
                            contentAlignment = Alignment.Center,
                            label = "media-stage",
                            modifier = Modifier.weight(1f, fill = mode == MediaStage.Transcript).fillMaxWidth(),
                        ) { stage ->
                            when (stage) {
                                MediaStage.Transcript -> transcriptView()
                                MediaStage.Video -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    InlineVideoFrame(
                                        player = player,
                                        onFullscreen = { fullscreenVideo = true },
                                        active = !fullscreenVideo,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                MediaStage.Artwork -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    cover(if (hasVideo) (artSize - 48.dp).coerceAtLeast(160.dp) else artSize)
                                }
                            }
                        }
                    }
                }
                val details: @Composable ColumnScope.() -> Unit = {
                    Box(Modifier.fillMaxWidth()) {
                        Heading(
                            TrackHeading(
                                episodeId = episodeId,
                                title = metadata.title?.toString().orEmpty(),
                                show = metadata.artist?.toString().orEmpty(),
                                showId = metadata.showId,
                                // Only what's really in New says so: an episode opened from a show's page isn't.
                                fromNew = episode?.episode?.isNew,
                            ),
                            onOpenShow,
                        )
                        val current = episode?.episode
                        IconToggleButton(
                            checked = current?.played == true,
                            onCheckedChange = { played -> current?.let { haptics.toggle(played); actions.setPlayed(it.id, played) } },
                            enabled = current != null,
                            shapes = IconButtonDefaults.toggleableShapes(),
                            colors = IconButtonDefaults.iconToggleButtonColors(checkedContentColor = c.primary),
                            // Its symbol, not its touch target, lines up with the edge.
                            modifier = Modifier.align(Alignment.BottomEnd).offset(x = 12.dp, y = 6.dp),
                        ) {
                            val played = current?.played == true
                            Icon(
                                painterResource(if (played) AppIcons.CheckCircleFilled else AppIcons.CheckCircle),
                                contentDescription = stringResource(R.string.mark_played),
                            )
                        }
                    }
                    if (failed) Text(
                        stringResource(R.string.playback_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.error,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(gap / 2))
                    SeekSection(
                        player, progress, metadata.durationMs, playing = !playPause.showPlay, chapters, onScrubbing,
                        onChapters = { sheet = Sheet.Chapters },
                        ads = ads,
                        onSkipAd = { haptics.press(); vm.skipAd(it) },
                        onNotAnAd = { ad -> episodeId?.let { onNotAnAd(it, ad) } },
                    )
                    Controls(player, speed, onSpeed = { sheet = Sheet.Speed }, Modifier.padding(top = gap / 2), playHeight = if (gap < 16.dp) 72.dp else 88.dp)
                    Row(
                        Modifier.fillMaxWidth().padding(top = gap, bottom = gap),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                    ) {
                        VolumeSlider(player = player, modifier = Modifier.weight(1f))
                        OutputChip(player)
                    }
                }
                if (wide) {
                    val artSize = min(maxWidth / 2 - 48.dp, maxHeight - 48.dp).coerceAtMost(420.dp)
                    Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                            mediaStage(artSize)
                        }
                        Spacer(Modifier.width(24.dp))
                        // Scrolls only when it has to, so a swipe down still closes the player.
                        val scroll = rememberScrollState()
                        Column(
                            Modifier.weight(1f).widthIn(max = 560.dp).fillMaxHeight().verticalScroll(scroll, enabled = scroll.maxValue > 0),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            topBar()
                            details()
                        }
                    }
                } else {
                    // Too short for a cover (split screen): the controls alone, scrolling if they must.
                    val compact = maxHeight < COMPACT_HEIGHT
                    val scroll = rememberScrollState()
                    Column(
                        Modifier.widthIn(max = 560.dp).fillMaxSize()
                            .then(if (compact) Modifier.verticalScroll(scroll, enabled = scroll.maxValue > 0) else Modifier),
                    ) {
                        Box(Modifier.padding(horizontal = 12.dp)) { topBar() }
                        Column(Modifier.weight(1f, fill = !compact).padding(horizontal = 24.dp)) {
                            // The cover takes the room the controls leave, so nothing runs off the bottom.
                            if (!compact) BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = gap), contentAlignment = Alignment.Center) {
                                mediaStage(min(maxWidth, maxHeight).coerceAtMost(420.dp))
                            }
                            details()
                        }
                    }
                }
                // Messages from here (Undo) show over this page; the app's own host is underneath it.
                EarnestSnackbarHost(LocalSnackbarHostState.current, Modifier.align(Alignment.BottomCenter).padding(12.dp))
            }
            if (fullscreenVideo && isVideo) {
                FullscreenVideoOverlay(
                    player = player,
                    title = metadata.title?.toString().orEmpty(),
                    show = metadata.artist?.toString().orEmpty(),
                    progress = progress,
                    metadataDurationMs = metadata.durationMs,
                    onSwitchToAudio = {
                        fullscreenVideo = false
                        vm.setVideoMode(false)
                    },
                    onExit = { fullscreenVideo = false },
                )
            }
            }
        }
        when (sheet) {
            Sheet.Speed -> SpeedSheet(
                speed = speed,
                trimSilence = trimSilence,
                enhanceDialogue = enhanceDialogue,
                onSpeed = vm::setSpeed,
                onTrimSilence = vm::setTrimSilence,
                onEnhanceDialogue = vm::setEnhanceDialogue,
                onDismiss = { sheet = null },
            )
            Sheet.Chapters -> ChaptersSheet(
                chapters = chapters,
                positionMs = progress.currentPositionMs,
                durationMs = progress.durationMs.takeIf { it > 0 } ?: metadata.durationMs ?: 0L,
                playing = player.playWhenReady,
                onChapter = { player.playFrom(it.startMs) },
                onDismiss = { sheet = null },
                fallbackArtUrl = artUrl,
            )
            Sheet.Sleep -> SleepTimerSheet(timer, hasChapters = chapters.isNotEmpty(), onSet = vm::setSleepTimer, onDismiss = { sheet = null })
            Sheet.UpNext -> UpNextSheet(player, onDismiss = { sheet = null })
            null -> {}
        }
    }
}

/** Light or dark status and navigation bar icons while this is shown; the app's own when it leaves. */
@Composable
private fun SystemBarIcons(lightIcons: Boolean) {
    val view = LocalView.current
    val appDark = MaterialTheme.colorScheme.isDark
    DisposableEffect(view, lightIcons, appDark) {
        val controller = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        fun set(light: Boolean) = controller?.run { isAppearanceLightStatusBars = !light; isAppearanceLightNavigationBars = !light }
        set(lightIcons)
        onDispose { set(appDark) }
    }
}

private enum class Sheet { Speed, Chapters, Sleep, UpNext }

private enum class MediaStage { Artwork, Video, Transcript }

/** From this width, a landscape window puts the cover beside the controls. */
private val WIDE_WINDOW = 600.dp

/** Below this height, a portrait window (split screen) has no room for the cover. */
private val COMPACT_HEIGHT = 540.dp

/** Below this height, a portrait window closes its gaps up to leave the cover some room. */
private val SHORT_HEIGHT = 680.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MoreMenu(episode: EpisodeWithShow?, position: () -> Long, onOpenEpisode: (Long) -> Unit, onOpenShow: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val actions = LocalPlayerActions.current
    val downloads = LocalDownloads.current
    val haptics = rememberHaptics()
    Box {
        IconButton(onClick = { open = true }, enabled = episode != null, shapes = IconButtonDefaults.shapes()) {
            Icon(painterResource(AppIcons.MoreVert), contentDescription = stringResource(R.string.more_options))
        }
        if (episode != null) {
            val ep = episode.episode
            val task = downloads.taskOf(ep.id)
            GroupedMenu(
                expanded = open,
                onDismissRequest = { open = false },
                groups = listOf(
                    listOfNotNull(
                        MenuAction(
                            if (ep.isSaved) R.string.remove_saved else R.string.save_episode,
                            if (ep.isSaved) AppIcons.BookmarkFilled else AppIcons.Bookmark,
                        ) { haptics.toggle(!ep.isSaved); actions.setSaved(ep.id, !ep.isSaved) },
                        when {
                            task?.status == DownloadStatus.Failed -> MenuAction(R.string.retry_download, AppIcons.Sync) { actions.download(ep.id) }
                            task != null -> MenuAction(R.string.cancel_download, AppIcons.Close) { actions.cancelDownload(ep.id) }
                            ep.isDownloaded -> MenuAction(R.string.remove_download, AppIcons.Delete) { actions.removeDownload(ep.id) }
                            !ep.canDownload -> null
                            else -> MenuAction(R.string.download, AppIcons.Download) { haptics.press(); actions.download(ep.id) }
                        },
                    ),
                    listOf(
                        MenuAction(R.string.episode_details, AppIcons.Info) { onOpenEpisode(ep.id) },
                        MenuAction(R.string.go_to_show, AppIcons.Podcasts) { onOpenShow(ep.showId) },
                        MenuAction(R.string.share_time, AppIcons.Share) { context.startActivity(shareIntent(episode, position())) },
                        MenuAction(R.string.share, AppIcons.Share) { context.startActivity(shareIntent(episode)) },
                    ),
                ),
            )
        }
    }
}

/** The title block as one value, so it crossfades whole when the episode changes. */
private data class TrackHeading(val episodeId: Long?, val title: String, val show: String, val showId: Long?, val fromNew: Boolean?)

/** Where it's playing from, the title on one line (a long one scrolls by), and the show. */
@Composable
private fun Heading(heading: TrackHeading, onOpenShow: (Long) -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val fade = Motion.fade<Float>()
    val slide = Motion.color<IntOffset>()
    AnimatedContent(
        targetState = heading,
        contentKey = { it.episodeId },
        transitionSpec = {
            (fadeIn(fade) + slideInVertically(slide) { it / 8 }).togetherWith(fadeOut(fade)).using(SizeTransform(clip = false))
        },
        label = "heading",
        modifier = modifier,
    ) { shown ->
        Column(Modifier.fillMaxWidth()) {
            Text(
                // Blank for the moment it takes to look up, so it doesn't change as the page opens.
                when (shown.fromNew) {
                    true -> stringResource(R.string.playing_from_new)
                    false -> stringResource(R.string.now_playing)
                    null -> ""
                },
                style = MaterialTheme.typography.labelLarge,
                color = c.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                shown.title,
                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { heading() }
                    .fadingEdges()
                    .basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = MARQUEE_DELAY_MS, repeatDelayMillis = MARQUEE_DELAY_MS)
                    .padding(horizontal = MARQUEE_FADE),
            )
            Text(
                shown.show,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 26.sp),
                color = c.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable(enabled = shown.showId != null) { shown.showId?.let(onOpenShow) }.padding(top = 4.dp, bottom = 4.dp, end = 44.dp),
            )
        }
    }
}

/**
 * Fades a scrolling title out where it enters and leaves. The fades are [MARQUEE_FADE] wide and lie
 * in the page's margins, so a title at rest isn't dimmed; it needs that much padding of its own.
 */
private fun Modifier.fadingEdges(): Modifier = this
    .layout { measurable, constraints ->
        val fade = MARQUEE_FADE.roundToPx()
        val width = constraints.maxWidth
        val placeable = measurable.measure(constraints.copy(minWidth = width + 2 * fade, maxWidth = width + 2 * fade))
        layout(width, placeable.height) { placeable.place(-fade, 0) }
    }
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = MARQUEE_FADE.toPx() / size.width
        drawRect(
            Brush.horizontalGradient(0f to Color.Transparent, fade to Color.Black, 1f - fade to Color.Black, 1f to Color.Transparent),
            blendMode = BlendMode.DstIn,
        )
    }

private const val MARQUEE_DELAY_MS = 2000
private val MARQUEE_FADE = 18.dp

/**
 * The seek bar, its times and the chapter. While you scrub, the times and the chapter show where
 * letting go would land.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun ColumnScope.SeekSection(
    player: Player,
    progress: ProgressStateWithTickInterval,
    metadataDurationMs: Long?,
    playing: Boolean,
    chapters: List<ChapterEntity>,
    onScrubbing: (Boolean) -> Unit,
    onChapters: () -> Unit,
    ads: List<AdBreak> = emptyList(),
    onSkipAd: (AdBreak) -> Unit = {},
    onNotAnAd: (AdBreak) -> Unit = {},
) {
    val c = MaterialTheme.colorScheme
    val duration = progress.durationMs.takeIf { it > 0 } ?: metadataDurationMs ?: 0L
    var scrub by remember { mutableStateOf<Float?>(null) }
    val position = scrub?.let { (it * duration).toLong() } ?: progress.currentPositionMs
    WavySeekBar(
        progress = { if (duration > 0) progress.currentPositionMs.toFloat() / duration else 0f },
        playing = playing,
        onSeek = { f -> if (duration > 0) player.seekTo((f * duration).toLong()) },
        valueText = stringResource(R.string.position_of_duration, clockTime(position), clockTime(duration)),
        onScrub = { scrub = it },
        onTouch = onScrubbing,
        marks = remember(chapters, duration) {
            if (duration <= 0) emptyList() else chapters.drop(1).map { it.startMs.toFloat() / duration }.filter { it in 0f..1f }
        },
        highlights = remember(ads, duration) {
            if (duration <= 0) emptyList() else ads.map { (it.startMs.toFloat() / duration).coerceIn(0f, 1f)..(it.endMs.toFloat() / duration).coerceIn(0f, 1f) }
        },
    )
    val timeStyle = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")
    val elapsedColor by animateColorAsState(if (scrub != null) c.primary else c.onSurfaceVariant, Motion.fade(), label = "elapsed")
    Row(Modifier.fillMaxWidth()) {
        Text(clockTime(position), style = timeStyle, color = elapsedColor)
        Spacer(Modifier.weight(1f))
        if (duration > 0) Text("\u2212" + clockTime((duration - position).coerceAtLeast(0)), style = timeStyle, color = c.onSurfaceVariant)
    }
    // In an ad: Skip ad takes the chapters' place until it's over.
    val ad = ads.firstOrNull { position in it }
    if (ad != null) {
        Row(
            Modifier.align(Alignment.CenterHorizontally).height(40.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(onClick = { onSkipAd(ad) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxHeight()) {
                Icon(painterResource(AppIcons.AdOff), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.skip_ad), style = MaterialTheme.typography.labelLarge)
            }
            TextButton(onClick = { onNotAnAd(ad) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxHeight()) {
                Text(stringResource(R.string.not_an_ad), style = MaterialTheme.typography.labelLarge)
            }
        }
    } else if (chapters.isNotEmpty()) {
        val here = chapters.indexOfLast { it.startMs <= position }
        ChapterButtons(
            title = chapters.getOrNull(here)?.title ?: stringResource(R.string.chapters),
            // Back goes to the start of this chapter, or the one before when you're just past its start.
            onPrevious = {
                val at = player.currentPosition
                val now = chapters.indexOfLast { it.startMs <= at }
                val target = if (now > 0 && at - chapters[now].startMs < CHAPTER_RESTART_MS) chapters[now - 1] else chapters.getOrNull(now) ?: chapters.first()
                player.seekTo(target.startMs)
            },
            onNext = chapters.getOrNull(here + 1)?.let { next -> { player.seekTo(next.startMs) } },
            onChapters = onChapters,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

/** Back a chapter, the chapter's name (which opens the list), forward a chapter: one connected group. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ChapterButtons(title: String, onPrevious: () -> Unit, onNext: (() -> Unit)?, onChapters: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberHaptics()
    val pressed = RoundedCornerShape(12.dp)
    val colors = ButtonDefaults.filledTonalButtonColors()
    Row(modifier.widthIn(max = 360.dp).height(40.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        FilledTonalButton(
            onClick = { haptics.press(); onPrevious() },
            shapes = ButtonShapes(RoundedCornerShape(20.dp, 6.dp, 6.dp, 20.dp), pressed),
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.width(48.dp).fillMaxHeight(),
        ) {
            Icon(painterResource(AppIcons.ChevronLeft), contentDescription = stringResource(R.string.previous_chapter), modifier = Modifier.size(20.dp))
        }
        FilledTonalButton(
            onClick = onChapters,
            shapes = ButtonShapes(RoundedCornerShape(6.dp), pressed),
            colors = colors,
            contentPadding = PaddingValues(horizontal = 12.dp),
            modifier = Modifier.weight(1f, fill = false).fillMaxHeight(),
        ) {
            Icon(painterResource(AppIcons.Segment), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        FilledTonalButton(
            onClick = { haptics.press(); onNext?.invoke() },
            enabled = onNext != null,
            shapes = ButtonShapes(RoundedCornerShape(6.dp, 20.dp, 20.dp, 6.dp), pressed),
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.width(48.dp).fillMaxHeight(),
        ) {
            Icon(painterResource(AppIcons.ChevronRight), contentDescription = stringResource(R.string.next_chapter), modifier = Modifier.size(20.dp))
        }
    }
}

/** Within this long of a chapter's start, back a chapter goes to the one before. */
private const val CHAPTER_RESTART_MS = 3_000L

/**
 * Speed, skip back, a big play/pause that morphs between a pill and a rounded square, skip
 * forward, next. They stay left to right in every language: they follow the direction of playback.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun Controls(player: Player, speed: Float, onSpeed: () -> Unit, modifier: Modifier = Modifier, playHeight: Dp = 88.dp) {
    val haptics = rememberHaptics()
    val playPause = rememberPlayPauseButtonState(player)
    val back = rememberSeekBackButtonState(player)
    val forward = rememberSeekForwardButtonState(player)
    val next = rememberNextButtonState(player)
    val c = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            // Narrower buttons on a small phone, but none under the 48 dp touch target.
            val middle = (maxWidth - SIDE_BUTTON * 2 - 16.dp).coerceAtMost(PLAY_WIDTH + SKIP_WIDTH * 2 + CONTROL_GAP * 2)
            val skipWidth = ((middle - CONTROL_GAP * 2) * 0.273f).coerceIn(48.dp, SKIP_WIDTH)
            val playMax = (middle - CONTROL_GAP * 2 - skipWidth * 2).coerceAtLeast(48.dp)
            val skipHeight = playHeight - 12.dp
            Row(Modifier.widthIn(max = 420.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                val speedLabel = stringResource(R.string.speed_button, formatSpeed(speed))
                FilledTonalIconButton(
                    onClick = { haptics.press(); onSpeed() },
                    shapes = IconButtonDefaults.shapes(shape = RoundedCornerShape(16.dp)),
                    modifier = Modifier.size(SIDE_BUTTON).semantics { contentDescription = speedLabel },
                ) {
                    FitText(
                        stringResource(R.string.speed_value, formatSpeed(speed)), Modifier.padding(horizontal = 4.dp).clearAndSetSemantics {},
                        MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), minSize = 9.sp,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(CONTROL_GAP), verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalIconButton(
                        onClick = { haptics.tick(); back.onClick() },
                        enabled = back.isEnabled,
                        shapes = IconButtonDefaults.shapes(shape = RoundedCornerShape(26.dp)),
                        modifier = Modifier.size(skipWidth, skipHeight),
                    ) {
                        val seconds = (back.seekBackAmountMs / 1_000).toInt()
                        SkipIcon(seconds, forward = false, contentDescription = pluralStringResource(R.plurals.skip_back, seconds, seconds), size = 32.dp)
                    }
                    val source = remember { MutableInteractionSource() }
                    val down by source.collectIsPressedAsState()
                    val corner by animateDpAsState(
                        when { down -> 20.dp; playPause.showPlay -> playHeight / 2; else -> 28.dp }, Motion.component(), label = "play-corner",
                    )
                    FilledIconButton(
                        onClick = { haptics.press(); playPause.onClick() },
                        enabled = playPause.isEnabled,
                        shape = RoundedCornerShape(corner),
                        interactionSource = source,
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = c.primary, contentColor = c.onPrimary),
                        modifier = Modifier.size(playMax, playHeight),
                    ) {
                        PlayPauseIcon(!playPause.showPlay, Modifier.size(40.dp))
                    }
                    FilledTonalIconButton(
                        onClick = { haptics.tick(); forward.onClick() },
                        enabled = forward.isEnabled,
                        shapes = IconButtonDefaults.shapes(shape = RoundedCornerShape(26.dp)),
                        modifier = Modifier.size(skipWidth, skipHeight),
                    ) {
                        val seconds = (forward.seekForwardAmountMs / 1_000).toInt()
                        SkipIcon(seconds, forward = true, contentDescription = pluralStringResource(R.plurals.skip_forward, seconds, seconds), size = 32.dp)
                    }
                }
                IconButton(
                    onClick = { haptics.press(); next.onClick() },
                    enabled = next.isEnabled,
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.size(SIDE_BUTTON),
                ) {
                    Icon(painterResource(AppIcons.SkipNextFilled), contentDescription = stringResource(R.string.next_episode))
                }
            }
        }
    }
}

private val SIDE_BUTTON = 48.dp
private val SKIP_WIDTH = 65.dp
private val PLAY_WIDTH = 108.dp
private val CONTROL_GAP = 7.dp

private val speedFormat = DecimalFormat("0.0#")

/** "1.0", "1.25", "2.0". */
fun formatSpeed(speed: Float): String = speedFormat.format(speed)
