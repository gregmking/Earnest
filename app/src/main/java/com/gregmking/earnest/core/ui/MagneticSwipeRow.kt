package com.gregmking.earnest.core.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.motion.Motion
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/**
 * Pure physics helpers for Material 3 Expressive "Magnetic Detach" swipe-to-dismiss,
 * matching Pixel SystemUI's notification stack:
 * - Attached: damped resistance (`PULL_RESISTANCE`) + adjacent neighbours tug sideways (`NEIGHBOR_COUPLING`).
 * - Detached: once past `DETACH_THRESHOLD_DP`, the card snaps free to 1:1 tracking, neighbours recoil to 0,
 *   and exposed corners round to full card radii.
 * - Hysteresis: pulling back inside `REATTACH_THRESHOLD_DP` magnetically re-attaches without boundary flicker.
 */
internal object MagneticSwipePhysics {
    const val PULL_RESISTANCE = 0.50f
    const val NEIGHBOR_COUPLING = 0.16f
    val DETACH_THRESHOLD = 64.dp
    val REATTACH_THRESHOLD = 32.dp
    val FLING_VELOCITY = 800.dp

    fun nextDetached(currentlyDetached: Boolean, absRawPx: Float, detachPx: Float, reattachPx: Float): Boolean =
        if (currentlyDetached) absRawPx >= reattachPx else absRawPx >= detachPx

    fun targetTranslation(rawPx: Float, detached: Boolean): Float =
        if (detached) rawPx else rawPx * PULL_RESISTANCE

    /** Reconstructs `(rawPx, detached)` from an in-flight settle offset so a mid-spring re-grab never jumps. */
    fun resumeSwipe(offsetPx: Float, detachPx: Float): Pair<Float, Boolean> {
        val detached = abs(offsetPx) >= detachPx * PULL_RESISTANCE
        val raw = if (detached) offsetPx else offsetPx / PULL_RESISTANCE
        return raw to detached
    }

    fun neighborOffset(activeIndex: Int, activeTranslationPx: Float, detached: Boolean, rowIndex: Int): Float =
        if (!detached && activeIndex >= 0 && abs(rowIndex - activeIndex) == 1) {
            activeTranslationPx * NEIGHBOR_COUPLING
        } else {
            0f
        }
}

/**
 * Shared state for a vertical segmented stack supporting both Magnetic Detach swipe-to-remove
 * and vertical drag-reorder, so exposed neighbour corners and horizontal coupling stay unified
 * in one place without competing effects.
 */
@Stable
class MagneticStackState {
    var swipingIndex by mutableIntStateOf(-1)
        internal set
    var swipingTranslationPx by mutableFloatStateOf(0f)
        internal set
    var swipingDetached by mutableStateOf(false)
        internal set
    var reorderingIndex by mutableIntStateOf(-1)

    fun isDetached(index: Int): Boolean =
        index == reorderingIndex || (index == swipingIndex && swipingDetached)

    fun isTopExposed(index: Int): Boolean =
        index == 0 || isDetached(index) || isDetached(index - 1)

    fun isBottomExposed(index: Int, lastIndex: Int): Boolean =
        index >= lastIndex || isDetached(index) || isDetached(index + 1)

    fun neighborTranslationFor(index: Int): Float {
        if (swipingDetached) return 0f
        val active = swipingIndex
        // Short-circuit before reading swipingTranslationPx so non-adjacent rows do not
        // invalidate during a swipe.
        if (active < 0 || abs(index - active) != 1) return 0f
        return MagneticSwipePhysics.neighborOffset(active, swipingTranslationPx, detached = false, rowIndex = index)
    }

    internal fun clearSwipe(index: Int) {
        if (swipingIndex == index) {
            swipingIndex = -1
            swipingTranslationPx = 0f
            swipingDetached = false
        }
    }
}

@Composable
fun rememberMagneticStackState(): MagneticStackState = remember { MagneticStackState() }

/**
 * A [MagneticStackState] for each segmented group of a list split by headings (letters, discs),
 * so a swipe in one group never tugs a row of another that happens to share its index.
 */
@Stable
class MagneticStacks {
    private val stacks = HashMap<Any, MagneticStackState>()

    fun of(group: Any): MagneticStackState = stacks.getOrPut(group, ::MagneticStackState)
}

@Composable
fun rememberMagneticStacks(): MagneticStacks = remember { MagneticStacks() }

/**
 * Animated segmented shape for row [index] of [count] in [stack]. Rounds exposed inner edges
 * whenever this row or an immediate neighbour is detached by drag-reorder or magnetic swipe.
 */
@Composable
fun rememberStackRowShape(stack: MagneticStackState, index: Int, count: Int): Shape {
    val top by animateDpAsState(
        if (stack.isTopExposed(index)) SegmentOuterCorner else SegmentInnerCorner,
        Motion.component(),
        label = "stack-top-$index",
    )
    val bottom by animateDpAsState(
        if (stack.isBottomExposed(index, count - 1)) SegmentOuterCorner else SegmentInnerCorner,
        Motion.component(),
        label = "stack-bottom-$index",
    )
    val topRadius = top.coerceAtLeast(0.dp)
    val bottomRadius = bottom.coerceAtLeast(0.dp)
    return RoundedCornerShape(topRadius, topRadius, bottomRadius, bottomRadius)
}

/**
 * What swiping a row toward one side does: [removes] it (the row flies off, as in the queue), or
 * acts on it and springs back into place (marking an episode played).
 */
@Immutable
class SwipeAction(
    @DrawableRes val icon: Int,
    val containerColor: Color,
    val contentColor: Color,
    val removes: Boolean,
    val onSwipe: () -> Unit,
)

object SwipeActions {
    /** Takes the row out of its list: error colors, as Material keeps them for removals. */
    @Composable
    fun remove(@DrawableRes icon: Int, onRemove: () -> Unit) = SwipeAction(
        icon,
        MaterialTheme.colorScheme.errorContainer,
        MaterialTheme.colorScheme.onErrorContainer,
        removes = true,
        onSwipe = onRemove,
    )
}

/**
 * Magnetic Detach swipe wrapper for a segmented list row. Replaces standard `SwipeToDismissBox`
 * with Pixel-style magnetic pull resistance, adjacent-row coupling & recoil, break-free haptic
 * snap, and hysteresis re-attach. Swiping toward the end side (right, left-to-right) does
 * [startAction], the one revealed at the start edge; toward the start side does [endAction]. A
 * side without an action doesn't move.
 */
@Composable
fun MagneticSwipeRow(
    stack: MagneticStackState,
    index: Int,
    shape: Shape,
    startAction: SwipeAction?,
    endAction: SwipeAction?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val springSpec = Motion.component<Float>()
    val dismissSpec = Motion.fade<Float>()

    val detachPx = with(density) { MagneticSwipePhysics.DETACH_THRESHOLD.toPx() }
    val reattachPx = with(density) { MagneticSwipePhysics.REATTACH_THRESHOLD.toPx() }
    val flingPx = with(density) { MagneticSwipePhysics.FLING_VELOCITY.toPx() }
    val currentIndex by rememberUpdatedState(index)
    val currentStart by rememberUpdatedState(startAction)
    val currentEnd by rememberUpdatedState(endAction)
    val currentEnabled by rememberUpdatedState(enabled)
    // translationX is physical: in a right-to-left layout the start edge is on the right.
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    /** The action for a swipe moving the row by a translation of sign [dir]. */
    fun actionFor(dir: Float): SwipeAction? = when {
        dir == 0f -> null
        (dir > 0f) != rtl -> currentStart
        else -> currentEnd
    }

    var widthPx by remember { mutableFloatStateOf(1f) }
    var rawPx by remember { mutableFloatStateOf(0f) }
    var active by remember { mutableStateOf(false) }
    var detached by remember { mutableStateOf(false) }
    var dismissing by remember { mutableStateOf(false) }

    // Smoothly absorbs the jump between 0.5x attached pull and 1:1 detached tracking, and settles on release.
    val snapSpring = remember { Animatable(0f) }
    val settleOffset = remember { Animatable(0f) }

    // Neighbour coupling: when an adjacent row is being pulled while attached, tug along slightly,
    // then spring back with subtle overshoot the instant the neighbour detaches or releases.
    val neighborTarget by remember(stack, index) { derivedStateOf { stack.neighborTranslationFor(index) } }
    val neighborOffset = animateFloatAsState(
        targetValue = neighborTarget,
        animationSpec = springSpec,
        label = "neighbor-pull",
    )

    DisposableEffect(stack, index) {
        onDispose { stack.clearSwipe(index) }
    }

    fun currentLiveTranslation(): Float = if (active) {
        MagneticSwipePhysics.targetTranslation(rawPx, detached) + snapSpring.value
    } else {
        settleOffset.value
    }

    val dragState = rememberDraggableState { delta ->
        if (dismissing) return@rememberDraggableState
        val oldTarget = MagneticSwipePhysics.targetTranslation(rawPx, detached)
        rawPx += delta
        // Toward a side with nothing to do, the row stays put.
        if (actionFor(sign(rawPx)) == null) rawPx = 0f
        val nowDetached = MagneticSwipePhysics.nextDetached(detached, abs(rawPx), detachPx, reattachPx)
        val newTarget = MagneticSwipePhysics.targetTranslation(rawPx, nowDetached)
        if (nowDetached != detached) {
            detached = nowDetached
            if (nowDetached) haptics.detach() else haptics.reattach()
            // Absorb the sudden 0.5x <-> 1.0x shift via an expressive spring so it snaps smoothly.
            val jump = (oldTarget + snapSpring.value) - newTarget
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                snapSpring.snapTo(jump)
                snapSpring.animateTo(0f, springSpec)
            }
        }
        stack.swipingIndex = currentIndex
        stack.swipingTranslationPx = newTarget
        stack.swipingDetached = nowDetached
    }

    val iconScale = animateFloatAsState(
        targetValue = if (detached || dismissing) 1.15f else 0.78f,
        animationSpec = springSpec,
        label = "magnetic-icon",
    )
    val showBackground by remember { derivedStateOf { abs(currentLiveTranslation()) > 1f } }
    val swipingLeft by remember { derivedStateOf { currentLiveTranslation() < 0f } }
    val shown = actionFor(if (swipingLeft) -1f else 1f)

    Box(
        modifier
            .fillMaxWidth()
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .draggable(
                state = dragState,
                orientation = Orientation.Horizontal,
                enabled = enabled && (startAction != null || endAction != null) && !dismissing && stack.reorderingIndex < 0,
                onDragStarted = {
                    val startOffset = settleOffset.value
                    val (initialRaw, initiallyDetached) = MagneticSwipePhysics.resumeSwipe(startOffset, detachPx)
                    rawPx = initialRaw
                    detached = initiallyDetached
                    active = true
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        settleOffset.stop()
                        snapSpring.snapTo(0f)
                    }
                    stack.swipingIndex = currentIndex
                    stack.swipingTranslationPx = startOffset
                    stack.swipingDetached = initiallyDetached
                },
                onDragStopped = { velocity ->
                    val currentShown = MagneticSwipePhysics.targetTranslation(rawPx, detached) + snapSpring.value
                    val dir = sign(if (rawPx != 0f) rawPx else velocity)
                    val flungOut = dir != 0f && abs(velocity) > flingPx && sign(velocity) == dir
                    val flungBack = dir != 0f && abs(velocity) > flingPx && sign(velocity) != dir
                    val action = actionFor(dir)
                    val canAct = action != null && currentEnabled && stack.reorderingIndex < 0
                    val commit = canAct && ((detached && !flungBack) || flungOut)
                    active = false
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        snapSpring.stop()
                        snapSpring.snapTo(0f)
                        settleOffset.snapTo(currentShown)
                        if (commit && !detached) haptics.detach()
                        if (commit && action?.removes == false) {
                            // Act, then spring home with the fling's speed, like a released switch.
                            action.onSwipe()
                            detached = false
                            rawPx = 0f
                            stack.clearSwipe(currentIndex)
                            settleOffset.animateTo(0f, springSpec, initialVelocity = velocity)
                        } else if (commit && action != null) {
                            dismissing = true
                            if (!detached) {
                                detached = true
                                stack.swipingDetached = true
                            }
                            settleOffset.animateTo(dir * widthPx, dismissSpec, initialVelocity = velocity)
                            stack.clearSwipe(currentIndex)
                            action.onSwipe()
                            // If this row was legitimately removed, disposal cancels this coroutine on
                            // the next frame; if dismissal was rejected or the key was reused for a
                            // shifted item, recover cleanly instead of staying stranded off-screen.
                            withFrameNanos {}
                            withFrameNanos {}
                            dismissing = false
                            detached = false
                            rawPx = 0f
                            settleOffset.snapTo(0f)
                        } else {
                            detached = false
                            rawPx = 0f
                            stack.clearSwipe(currentIndex)
                            settleOffset.animateTo(0f, springSpec, initialVelocity = velocity)
                        }
                    }
                },
            ),
    ) {
        if (showBackground && shown != null) {
            Box(
                Modifier
                    .matchParentSize()
                    .padding(bottom = SegmentGap)
                    .graphicsLayer { alpha = (abs(currentLiveTranslation()) / (detachPx * 0.45f)).coerceIn(0f, 1f) }
                    .clip(shape)
                    .background(shown.containerColor)
                    .padding(horizontal = 24.dp),
                // translationX moves in physical screen coordinates, so match the physical exposed side in both LTR and RTL.
                contentAlignment = if (swipingLeft) AbsoluteAlignment.CenterRight else AbsoluteAlignment.CenterLeft,
            ) {
                Icon(
                    painterResource(shown.icon),
                    contentDescription = null,
                    tint = shown.contentColor,
                    modifier = Modifier.graphicsLayer {
                        val s = iconScale.value
                        scaleX = s
                        scaleY = s
                    },
                )
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = currentLiveTranslation() + neighborOffset.value },
        ) {
            content()
        }
    }
}
