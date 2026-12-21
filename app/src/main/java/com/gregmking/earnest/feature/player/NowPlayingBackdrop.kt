package com.gregmking.earnest.feature.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.gregmking.earnest.core.design.ArtEdges
import com.gregmking.earnest.core.design.CoverLook
import kotlin.math.floor
import kotlin.math.roundToInt

private val CARD_BLUR = 90.dp
private const val DRIFT_MS = 22_000

private val CARD_SATURATION = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(ArtEdges.CARD_SATURATION_FACTOR) })

private fun GraphicsLayerScope.blurBy(radius: Dp) {
    val r = radius.toPx()
    renderEffect = BlurEffect(r, r, TileMode.Clamp)
}

/**
 * Full-screen ambient backdrop for [look] (mirroring Refrain): the cover blurred into a saturated
 * chromatic field, toned toward [surface] as far as controls' text needs (WCAG AA), and drifting
 * slowly while [drift] is true (unless system animations are off).
 */
@Composable
internal fun CardBackdrop(look: CoverLook?, surface: () -> Color, dark: Boolean, drift: Boolean, alpha: () -> Float) {
    val image = look?.image ?: return
    val edges = look.edges ?: return
    val phase = remember { Animatable(0f) }
    LaunchedEffect(drift) {
        val motionScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (!drift || motionScale == 0f) return@LaunchedEffect
        while (true) {
            if (phase.value >= 2f) phase.snapTo(phase.value - 2f)
            val end = floor(phase.value) + 1f
            phase.animateTo(end, tween(((end - phase.value) * DRIFT_MS).roundToInt().coerceAtLeast(1), easing = LinearEasing))
        }
    }
    Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha() }) {
        Box(Modifier.fillMaxSize().clipToBounds()) {
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    val p = phase.value
                    val sweep = if (p <= 1f) p else 2f - p
                    val k = sweep * sweep * (3 - 2 * sweep)
                    val scale = 1.08f + 0.14f * k
                    scaleX = scale
                    scaleY = scale
                    rotationZ = 3f * k
                    translationX = -10.dp.toPx() * k
                    translationY = 14.dp.toPx() * k
                    transformOrigin = TransformOrigin(0.5f, 0.4f)
                },
            ) {
                StaticCardBlur(image)
            }
        }
        val toning = edges.cardToning(dark)
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                val s = surface()
                drawRect(s.copy(alpha = toning))
                val mid = size.height / 2
                val rampEnd = mid + (size.height - mid) * 0.45f
                drawRect(
                    Brush.verticalGradient(0f to s.copy(alpha = 0f), 1f to s.copy(alpha = 0.34f), startY = mid, endY = rampEnd),
                    topLeft = Offset(0f, mid), size = Size(size.width, (rampEnd - mid).coerceAtLeast(0f)),
                )
                val rest = (size.height - rampEnd).coerceAtLeast(0f)
                if (rest > 0f) drawRect(s.copy(alpha = 0.34f), topLeft = Offset(0f, rampEnd), size = Size(size.width, rest))
            },
        )
    }
}

@Composable
private fun StaticCardBlur(image: ImageBitmap) {
    Spacer(
        Modifier.fillMaxSize().graphicsLayer { blurBy(CARD_BLUR) }.drawBehind {
            val s = minOf(image.width, image.height)
            val side = size.height.roundToInt()
            drawImage(
                image, IntOffset((image.width - s) / 2, (image.height - s) / 2), IntSize(s, s),
                IntOffset(((size.width - side) / 2).roundToInt(), 0), IntSize(side, side),
                colorFilter = CARD_SATURATION,
            )
        },
    )
}
