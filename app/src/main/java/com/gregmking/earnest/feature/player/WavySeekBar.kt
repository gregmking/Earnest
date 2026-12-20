package com.gregmking.earnest.feature.player

import androidx.compose.foundation.layout.padding
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlin.coroutines.coroutineContext
import androidx.compose.ui.MotionDurationScale
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.gregmking.earnest.R
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.motion.Motion
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Seek bar: a wavy played part that flattens when paused, a tall thin
 * handle, then a flat track. Drag or tap to seek; [onSeek] fires once, on release. [marks] (chapter
 * starts, 0 to 1) cut small gaps in the track, and scrubbing across one gives a firmer tick.
 * [highlights] (ad breaks) show on the track still to play in the tertiary color.
 * [progress] is read while drawing, so playback ticks redraw the bar without recomposing it.
 */
@Composable
fun WavySeekBar(
    progress: () -> Float,
    playing: Boolean,
    onSeek: (Float) -> Unit,
    valueText: String,
    modifier: Modifier = Modifier,
    onScrub: (Float?) -> Unit = {},
    onTouch: (Boolean) -> Unit = {},
    marks: List<Float> = emptyList(),
    highlights: List<ClosedFloatingPointRange<Float>> = emptyList(),
) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val haptics = rememberHaptics()
    // Scrubbing ticks every 5% of the track, so it feels the same on a short episode or a long one.
    var step by remember { mutableIntStateOf(-1) }
    val currentMarks by rememberUpdatedState(marks)
    fun scrubTo(f: Float) {
        val from = dragging
        dragging = f
        val now = (f * SCRUB_STEPS).toInt()
        val crossed = from != null && currentMarks.any { it > minOf(from, f) && it <= maxOf(from, f) }
        if (crossed) haptics.tick() else if (step >= 0 && now != step) haptics.scrubTick()
        step = now
    }
    // The handle widens while held.
    val handleWidth by animateDpAsState(if (dragging != null) 8.dp else 4.dp, Motion.component(), label = "handle")
    fun shown() = (dragging ?: progress()).coerceIn(0f, 1f)
    // Amplitude and phase are read only while drawing, so the moving wave redraws the bar
    // without recomposing it. The phase only runs while there's a wave to see: paused, the wave
    // flattens and then nothing ticks.
    val waving = playing && dragging == null
    val amplitude = animateFloatAsState(if (waving) 1f else 0f, Motion.color(), label = "amplitude")
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(waving) {
        // With Remove animations on, the wave stands still.
        if ((coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f) return@LaunchedEffect
        var last = -1L
        while (waving || amplitude.value > 0f) {
            withFrameNanos { now ->
                if (last >= 0) phase.floatValue = (phase.floatValue + (now - last) / WAVE_PERIOD_NS) % 1f
                last = now
            }
        }
    }
    val path = remember { Path() }
    val cuts = remember { Path() }
    val seek by rememberUpdatedState(onSeek)
    val scrub by rememberUpdatedState(onScrub)
    val touch by rememberUpdatedState(onTouch)
    val label = stringResource(R.string.seek)
    val active = MaterialTheme.colorScheme.primary
    // Material's track color for sliders and wavy progress indicators.
    val inactive = MaterialTheme.colorScheme.secondaryContainer
    val highlight = MaterialTheme.colorScheme.tertiary

    Canvas(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .semantics {
                contentDescription = label
                stateDescription = valueText
                progressBarRangeInfo = ProgressBarRangeInfo(shown(), 0f..1f)
                setProgress { seek(it.coerceIn(0f, 1f)); true }
            }
            .pointerInput(Unit) {
                // Reports a finger on the bar from the moment it lands until it lifts, without
                // taking the touch, so Now Playing can hold still for the whole scrub.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    touch(true)
                    try {
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                        } while (event.changes.any { it.pressed })
                    } finally {
                        touch(false)
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { haptics.press(); seek((it.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                // Any direction: once a drag starts here it's a scrub, so a slightly vertical
                // scrub never reaches Now Playing's pull-down. Only x moves the handle.
                detectDragGestures(
                    onDragStart = { step = -1; scrubTo((it.x / size.width).coerceIn(0f, 1f)); scrub(dragging) },
                    onDragEnd = { haptics.release(); dragging?.let(seek); dragging = null; scrub(null) },
                    onDragCancel = { dragging = null; scrub(null) },
                    onDrag = { change, _ ->
                        scrubTo((change.position.x / size.width).coerceIn(0f, 1f)); scrub(dragging)
                    },
                )
            }
            .padding(vertical = 8.dp),
    ) {
        val stroke = 4.dp.toPx()
        val gap = 6.dp.toPx()
        val handleW = handleWidth.toPx()
        val cy = size.height / 2
        val x = shown() * size.width
        // Chapter gaps, cut out of the track but never out of the handle.
        cuts.reset()
        if (marks.isNotEmpty()) cuts.apply {
            val half = MARK_GAP.toPx() / 2
            val clear = handleW / 2 + gap
            for (m in marks) {
                val mx = m * size.width
                if (mx <= stroke || mx >= size.width - stroke || abs(mx - x) < clear) continue
                addRect(Rect(mx - half, 0f, mx + half, size.height))
            }
        }
        clipPath(cuts, ClipOp.Difference) {
            // Played part: a sine wave travelling right while playing.
            val startX = stroke / 2
            val end = x - gap - handleW / 2
            if (end > startX) {
                val amp = 3.dp.toPx() * amplitude.value
                if (amp < 0.01f) {
                    drawLine(active, Offset(startX, cy), Offset(end, cy), stroke, StrokeCap.Round)
                } else {
                    val wavelength = 24.dp.toPx()
                    val phase = phase.floatValue
                    fun waveY(xPos: Float) = cy + amp * sin(2 * PI * (xPos / wavelength - phase)).toFloat()
                    path.reset()
                    var px = startX
                    path.moveTo(px, waveY(px))
                    while (px < end) {
                        px = (px + 2f).coerceAtMost(end)
                        path.lineTo(px, waveY(px))
                    }
                    drawPath(path, active, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            // Handle.
            val handleH = 28.dp.toPx()
            drawRoundRect(
                active,
                topLeft = Offset(x - handleW / 2, cy - handleH / 2),
                size = Size(handleW, handleH),
                cornerRadius = CornerRadius(handleW / 2),
            )
            // Remaining part.
            val start = x + handleW / 2 + gap
            if (start < size.width - stroke / 2) {
                val trackEnd = size.width - stroke / 2
                drawLine(inactive, Offset(start, cy), Offset(trackEnd, cy), stroke, StrokeCap.Round)
                for (h in highlights) {
                    val from = maxOf(start, h.start * size.width)
                    val to = minOf(trackEnd, h.endInclusive * size.width)
                    if (to > from) drawLine(highlight, Offset(from, cy), Offset(to, cy), stroke, StrokeCap.Butt)
                }
            }
        }
    }
}

private const val SCRUB_STEPS = 20

private val MARK_GAP = 3.dp

/** How long the wave takes to travel one wavelength. */
private const val WAVE_PERIOD_NS = 1.2e9f
