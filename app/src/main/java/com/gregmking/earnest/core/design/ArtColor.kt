package com.gregmking.earnest.core.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.max
import kotlin.math.min

/** Color arithmetic for Now Playing's ambient backdrop: plain functions, so they're testable. */
object ArtColor {
    fun average(
        pixels: IntArray,
        width: Int,
        fromX: Int = 0,
        untilX: Int = width,
        fromY: Int = 0,
        untilY: Int = if (width == 0) 0 else pixels.size / width,
    ): Color {
        var r = 0.0; var g = 0.0; var b = 0.0; var weight = 0.0
        for (y in fromY until untilY) for (x in fromX until untilX) {
            val p = pixels[y * width + x]
            val a = ((p ushr 24) and 0xff) / 255.0
            r += ((p shr 16) and 0xff) * a; g += ((p shr 8) and 0xff) * a; b += (p and 0xff) * a
            weight += a
        }
        if (weight == 0.0) return Color.Black
        return Color((r / weight / 255).toFloat(), (g / weight / 255).toFloat(), (b / weight / 255).toFloat())
    }

    fun mix(from: Color, over: Color, amount: Float): Color = Color(
        from.red + (over.red - from.red) * amount,
        from.green + (over.green - from.green) * amount,
        from.blue + (over.blue - from.blue) * amount,
    )

    fun saturate(color: Color, factor: Float): Color {
        val luma = 0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue
        fun channel(v: Float) = (luma + (v - luma) * factor).coerceIn(0f, 1f)
        return Color(channel(color.red), channel(color.green), channel(color.blue))
    }

    fun contrast(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
    }

    fun toning(field: Color, surface: Color, text: Color, target: Float, from: Float): Float {
        var amount = from.coerceIn(0f, 1f)
        while (amount < 1f && contrast(text, mix(field, surface, amount)) < target) amount += 0.02f
        return amount.coerceAtMost(1f)
    }
}
