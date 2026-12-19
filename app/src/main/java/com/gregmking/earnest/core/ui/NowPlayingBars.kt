package com.gregmking.earnest.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import kotlin.random.Random

/** The episode loaded in the player, whether it's playing (rather than paused), and the episodes up next. */
@Immutable
data class NowPlaying(val episodeId: Long?, val playing: Boolean, val upNext: Set<Long> = emptySet()) {
    fun isCurrent(episodeId: Long) = this.episodeId == episodeId
    fun isUpNext(episodeId: Long) = episodeId in upNext
}

/** Provided by the app shell, so any episode row can mark the current episode. */
val LocalNowPlaying = compositionLocalOf { NowPlaying(null, false) }

/** Resting heights while paused: still, but still recognizably the "now playing" mark. */
private val Rest = floatArrayOf(0.45f, 0.8f, 0.6f)

/**
 * Three rounded bars that bounce while [playing] and settle when paused: the mark on the
 * current episode in a list. Each bar picks its next height at random, so it never looks looped.
 */
@Composable
fun NowPlayingBars(playing: Boolean, color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    val bars = remember { Rest.map { Animatable(it) } }
    LaunchedEffect(playing) {
        // With Remove animations on, every animation ends in one frame, and this loop would pick
        // a new height every frame: a fast flicker. Hold the bars still instead.
        val still = (coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f
        bars.forEachIndexed { i, bar ->
            launch {
                if (!playing || still) {
                    bar.animateTo(Rest[i], tween(250, easing = FastOutSlowInEasing))
                    return@launch
                }
                while (true) {
                    val target = 0.25f + Random.nextFloat() * 0.75f
                    bar.animateTo(target, tween(Random.nextInt(180, 340), easing = FastOutSlowInEasing))
                }
            }
        }
    }
    Canvas(modifier.size(size)) {
        val count = bars.size
        val gap = this.size.width * 0.14f
        val width = (this.size.width - gap * (count - 1)) / count
        bars.forEachIndexed { i, bar ->
            val h = this.size.height * bar.value
            drawRoundRect(
                color = color,
                topLeft = Offset(i * (width + gap), this.size.height - h),
                size = Size(width, h),
                cornerRadius = CornerRadius(width / 2),
            )
        }
    }
}
