package com.gregmking.earnest.navigation

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.motion.Motion
import com.gregmking.earnest.core.motion.ThresholdLatch
import com.gregmking.earnest.core.motion.rubberBand
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * Now Playing as a sheet over the whole app, moved by one offset: opening, closing and dragging
 * all drive the same value, as in Refrain. It follows the finger 1:1, and on release the finger's
 * speed carries straight into the animation. Letting go closes it after a downward flick or past
 * the collapse point (a tick marks it); otherwise it settles back.
 *
 * [onCovers] says when it's mostly on screen, so the app underneath can be hidden from TalkBack.
 * [content] gets the modifier that moves it, and a callback to lock the sheet in place while a
 * finger is on the seek bar.
 */
@Composable
fun PlayerSheet(
    open: Boolean,
    onClose: () -> Unit,
    onCovers: (Boolean) -> Unit = {},
    content: @Composable (modifier: Modifier, onScrubbing: (Boolean) -> Unit) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val density = LocalDensity.current
    val screenHeight = LocalWindowInfo.current.containerSize.height.toFloat().coerceAtLeast(1f)
    val offset = remember { Animatable(if (open) 0f else screenHeight) }
    val backProgress = remember { Animatable(0f) }
    val latch = remember(haptics) { ThresholdLatch { haptics.threshold() } }
    // Critically damped: no bounce at the top edge, and released velocity carries through. It
    // ends within half a pixel instead of creeping at the bottom.
    val settle = remember { spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium, visibilityThreshold = 0.5f) }
    var releaseVelocity by remember { mutableFloatStateOf(0f) }
    var shown by remember { mutableStateOf(open) }
    var scrubbing by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (open) {
            // Reopened before it finished closing, it carries on from where it is.
            if (!shown) offset.snapTo(screenHeight)
            shown = true
            backProgress.snapTo(0f)
            latch.reset()
            offset.animateTo(0f, settle)
        } else if (shown) {
            val velocity = releaseVelocity.coerceAtLeast(0f)
            releaseVelocity = 0f
            offset.animateTo(screenHeight, settle, initialVelocity = velocity)
            shown = false
            scrubbing = false
            backProgress.snapTo(0f)
        }
    }
    // Derived, so dragging the sheet doesn't recompose anything every frame.
    val isOpen by rememberUpdatedState(open)
    val covers by remember(screenHeight) { derivedStateOf { isOpen && offset.value < screenHeight / 2 } }
    val currentOnCovers by rememberUpdatedState(onCovers)
    LaunchedEffect(covers) { currentOnCovers(covers) }

    var rawDrag by remember { mutableFloatStateOf(0f) }
    val dragState = rememberDraggableState { delta ->
        rawDrag += delta
        // Down follows the finger 1:1; up resists, since there's nowhere to go.
        val target = if (rawDrag >= 0f) rawDrag else rubberBand(rawDrag, screenHeight * 0.04f)
        // Snap now, not on a later frame: a queued snap landing after the finger lifts would
        // cancel the settle animation and leave the sheet stuck where it was let go.
        scope.launch(start = CoroutineStart.UNDISPATCHED) { offset.snapTo(target) }
        latch.update(rawDrag > screenHeight * COLLAPSE_AT)
    }
    if (!shown) return

    // Registered when the sheet opens, so it outranks the page navigation's own back handler;
    // otherwise the swipe would pop the page hidden underneath instead.
    PredictiveBackHandler(enabled = open) { events ->
        try {
            events.collect {
                // Eased, as Android's predictive back guidance asks, for the look; the
                // threshold haptic goes by how far the finger actually is.
                backProgress.snapTo(Motion.PredictiveBack.transform(it.progress))
                latch.update(it.progress > COLLAPSE_AT)
            }
            onClose()
        } catch (e: CancellationException) {
            latch.reset()
            scope.launch { backProgress.animateTo(0f, settle) }
            throw e
        }
    }
    val flingSpeed = with(density) { FLING_VELOCITY.toPx() }
    content(
        Modifier
            // Before the offset, so drag deltas are measured against the screen, not the
            // moving sheet. Off while closing, so it never catches touches meant for the page.
            .draggable(
                dragState,
                Orientation.Vertical,
                enabled = open && !scrubbing,
                onDragStarted = { offset.stop(); rawDrag = offset.value },
                onDragStopped = { velocity ->
                    val close = velocity > flingSpeed || (rawDrag > screenHeight * COLLAPSE_AT && velocity > -flingSpeed)
                    if (close) {
                        releaseVelocity = velocity
                        onClose()
                    } else {
                        latch.reset()
                        offset.animateTo(0f, settle, initialVelocity = velocity)
                    }
                },
            )
            // Moved by placement, so touches always land on what's visible: as the sheet slides
            // away, the page above it takes touches.
            .offset { IntOffset(0, offset.value.roundToInt()) }
            .graphicsLayer {
                // Predictive back: the system's sheet treatment, shrinking a little with the swipe.
                val back = backProgress.value
                val scale = 1f - 0.1f * back
                scaleX = scale
                scaleY = scale
                translationY = 48.dp.toPx() * back
                // Corners round as soon as it moves, so it reads as a card.
                val p = maxOf(back, offset.value / screenHeight).coerceIn(0f, 1f)
                shape = RoundedCornerShape(32.dp * (p * 4f).coerceAtMost(1f))
                clip = p > 0f
            },
    ) { scrubbing = it }
}

/** A release faster than this closes (down) or keeps open (up) the sheet: Material's sheet value. */
private val FLING_VELOCITY = 125.dp

/** How far (fraction of the screen) the sheet must be pulled down before release closes it. */
private const val COLLAPSE_AT = 0.22f
