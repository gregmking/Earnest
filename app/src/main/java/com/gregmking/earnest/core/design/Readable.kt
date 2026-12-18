package com.gregmking.earnest.core.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.contrast.Contrast
import com.materialkolor.hct.Hct

/**
 * [tint] moved to whatever lightness gives at least [ratio] contrast on [container], keeping its
 * hue and chroma, so text stays in the artwork's colors but always reads. Ratios follow Material's
 * own targets: 7:1 for primary text (like onSurface), 4.5:1 for secondary (like onSurfaceVariant).
 */
fun readableOn(container: Color, tint: Color, ratio: Double): Color {
    val background = Hct.fromInt(container.toArgb()).tone
    val color = Hct.fromInt(tint.toArgb())
    val tone = if (color.tone > background) {
        Contrast.lighter(background, ratio) ?: Contrast.darker(background, ratio)
    } else {
        Contrast.darker(background, ratio) ?: Contrast.lighter(background, ratio)
    } ?: if (background < 50) 100.0 else 0.0
    return Color(Hct.from(color.hue, color.chroma, tone).toInt())
}

const val TEXT_RATIO = 7.0
const val SECONDARY_TEXT_RATIO = 4.5
