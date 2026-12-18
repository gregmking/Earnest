package com.gregmking.earnest.core.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.motion.Motion
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Fast scroller for long lists. A slim thumb appears while the list scrolls;
 * dragging it jumps through the list with a letter bubble and a tick each time the letter changes.
 */
@Composable
fun FastScroller(
    state: LazyGridState,
    label: (Int) -> String?,
    modifier: Modifier = Modifier,
    topInset: Dp = 0.dp,
    bottomInset: Dp = 0.dp,
) {
    val total by remember { derivedStateOf { state.layoutInfo.totalItemsCount } }
    if (total < 40) return
    val haptics = rememberHaptics()
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var visible by remember { mutableStateOf(false) }

    val scrolling = state.isScrollInProgress
    LaunchedEffect(scrolling, dragging) {
        if (scrolling || dragging) visible = true else { delay(1500); visible = false }
    }
    val listFraction by remember {
        derivedStateOf {
            val info = state.layoutInfo
            val span = (info.totalItemsCount - info.visibleItemsInfo.size).coerceAtLeast(1)
            (state.firstVisibleItemIndex.toFloat() / span).coerceIn(0f, 1f)
        }
    }
    val fraction = if (dragging) dragFraction else listFraction
    val target = (fraction * (total - 1)).roundToInt()
    val currentLabel = if (dragging) label(target) else null

    LaunchedEffect(target, dragging) { if (dragging) state.scrollToItem(target) }
    LaunchedEffect(currentLabel) { if (currentLabel != null) haptics.tick() }
    // The bubble keeps its last letter while it shrinks away (a plain holder, not state, so
    // composition never writes state it reads).
    val kept = remember { arrayOf("") }
    if (currentLabel != null) kept[0] = currentLabel
    val shownLabel = kept[0]

    BoxWithConstraints(
        modifier
            .fillMaxHeight()
            .width(96.dp)
            .padding(top = topInset, bottom = bottomInset),
    ) {
        val density = LocalDensity.current
        val thumbHeight = 56.dp
        val track = maxHeight - thumbHeight
        val thumbY = track * fraction
        val thumbWidth by animateDpAsState(if (dragging) 10.dp else 6.dp, Motion.component(), label = "thumb")

        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(Motion.fade()) + slideInHorizontally(Motion.component()) { it / 4 },
            exit = fadeOut(Motion.fade()) + slideOutHorizontally(Motion.component()) { it / 4 },
            modifier = Modifier.align(Alignment.TopEnd),
        ) {
            Box(
                Modifier
                    .width(32.dp)
                    .fillMaxHeight()
                    .pointerInput(total) {
                        val trackPx = with(density) { track.toPx() }
                        val half = with(density) { (thumbHeight / 2).toPx() }
                        fun toFraction(y: Float) = ((y - half) / trackPx).coerceIn(0f, 1f)
                        detectVerticalDragGestures(
                            onDragStart = { dragging = true; dragFraction = toFraction(it.y) },
                            onDragEnd = { dragging = false },
                            onDragCancel = { dragging = false },
                        ) { change, _ -> dragFraction = toFraction(change.position.y) }
                    },
            ) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-4).dp, y = thumbY)
                        .size(thumbWidth, thumbHeight)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50)),
                )
            }
        }

        AnimatedVisibility(
            visible = currentLabel != null,
            enter = fadeIn(Motion.fade()) + scaleIn(Motion.component(), initialScale = 0.6f),
            exit = fadeOut(Motion.fade()) + scaleOut(Motion.component(), targetScale = 0.6f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = (-24).dp, y = thumbY - 4.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(32.dp, 32.dp, 4.dp, 32.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shadowElevation = 3.dp,
                modifier = Modifier.size(64.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    val fade = Motion.fade<Float>()
                    val pop = Motion.component<Float>()
                    AnimatedContent(
                        targetState = shownLabel,
                        contentAlignment = Alignment.Center,
                        transitionSpec = {
                            (fadeIn(fade) + scaleIn(pop, initialScale = 0.78f))
                                .togetherWith(fadeOut(fade) + scaleOut(fade, targetScale = 0.78f))
                                .using(SizeTransform(clip = false))
                        },
                        label = "fast-scroll-letter",
                    ) { letter ->
                        Text(letter, style = MaterialTheme.typography.headlineMedium)
                    }
                }
            }
        }
    }
}
