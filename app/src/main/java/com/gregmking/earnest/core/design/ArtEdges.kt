package com.gregmking.earnest.core.design

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.scale
import com.materialkolor.hct.Hct
import kotlin.math.roundToInt

/**
 * Perceptual color measures Now Playing takes from cover artwork so the blurred ambient backdrop
 * always maintains WCAG AA (4.5:1) contrast behind controls and text (mirroring Refrain).
 */
data class ArtEdges(
    val average: Color,
    val bottomHalf: Color,
    val cardTop: Color,
) {
    fun cardToning(dark: Boolean): Float {
        val floor = if (dark) DARK_TONING else LIGHT_TONING
        return maxOf(
            toning(ArtColor.saturate(average, CARD_SATURATION_FACTOR), floor, dark),
            toning(ArtColor.saturate(bottomHalf, CARD_SATURATION_FACTOR), floor, dark),
        )
    }

    private fun pageBackdrop(dark: Boolean) = if (dark) DARK_BACKDROP else LIGHT_BACKDROP

    private fun toning(field: Color, from: Float, dark: Boolean): Float {
        val text = if (dark) DARK_TEXT else LIGHT_TEXT
        return ArtColor.toning(field, pageBackdrop(dark), text, TEXT_CONTRAST, from).coerceAtMost(MAX_TONING)
    }

    companion object {
        const val CARD_SATURATION_FACTOR = 1.45f
        private const val SAMPLE_SIZE = 32

        fun of(bitmap: Bitmap): ArtEdges {
            val scaled = if (bitmap.width == SAMPLE_SIZE && bitmap.height == SAMPLE_SIZE) bitmap
            else bitmap.scale(SAMPLE_SIZE, SAMPLE_SIZE)
            val pixels = IntArray(SAMPLE_SIZE * SAMPLE_SIZE)
            scaled.getPixels(pixels, 0, SAMPLE_SIZE, 0, 0, SAMPLE_SIZE, SAMPLE_SIZE)
            if (scaled !== bitmap) scaled.recycle()
            return fromPixels(pixels, SAMPLE_SIZE)
        }

        internal fun fromPixels(pixels: IntArray, size: Int): ArtEdges {
            val cardTopRows = (size * CARD_TOP).roundToInt().coerceAtLeast(1)
            return ArtEdges(
                average = ArtColor.average(pixels, size, 0, size, 0, size),
                bottomHalf = ArtColor.average(pixels, size, 0, size, size / 2, size),
                cardTop = ArtColor.average(pixels, size, size / 4, size - size / 4, 0, cardTopRows),
            )
        }

        private fun grey(tone: Double) = Color(Hct.from(0.0, 0.0, tone).toInt())

        private const val CARD_TOP = 0.15f
        private val DARK_BACKDROP = grey(6.0)
        private val LIGHT_BACKDROP = grey(87.0)
        private val DARK_TEXT = grey(80.0)
        private val LIGHT_TEXT = grey(40.0)
        private const val TEXT_CONTRAST = 4.5f
        private const val DARK_TONING = 0.36f
        private const val LIGHT_TONING = 0.44f
        private const val MAX_TONING = 0.96f
    }
}
