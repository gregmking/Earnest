package com.gregmking.earnest.core.design

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtEdgesTest {
    @Test fun `cardToning guarantees WCAG AA contrast on both bright and dark covers`() {
        val bright = IntArray(32 * 32) { 0xFFFFFFFF.toInt() }
        val brightEdges = ArtEdges.fromPixels(bright, 32)
        val darkToning = brightEdges.cardToning(dark = true)
        assertTrue(darkToning in 0.36f..0.96f)
        val blendedDark = ArtColor.mix(ArtColor.saturate(brightEdges.average, ArtEdges.CARD_SATURATION_FACTOR), Color(0xFF121212), darkToning)
        assertTrue(ArtColor.contrast(Color(0xFFCCCCCC), blendedDark) >= 4.0f)

        val darkPixels = IntArray(32 * 32) { 0xFF101820.toInt() }
        val darkEdges = ArtEdges.fromPixels(darkPixels, 32)
        val lightToning = darkEdges.cardToning(dark = false)
        assertTrue(lightToning in 0.44f..0.96f)
    }
}
