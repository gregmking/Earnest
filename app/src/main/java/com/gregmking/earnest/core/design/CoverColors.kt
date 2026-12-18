package com.gregmking.earnest.core.design

import android.graphics.Bitmap
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.scale
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.dynamiccolor.MaterialDynamicColors
import com.materialkolor.hct.Hct
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.scheme.SchemeContent
import com.materialkolor.score.Score

/**
 * Cover colors: one seed color per artwork, picked the way Android
 * picks wallpaper colors (Celebi quantizer + Score), expanded into a full Material scheme that
 * stays close to the artwork (the "content" style Android's own media controls use).
 */
object CoverColors {
    /** The cover's seed color, or null for covers with no usable color (grey, black, white). */
    fun seed(bitmap: Bitmap): Int? {
        val small = bitmap.scale(SAMPLE_PX, SAMPLE_PX)
        val pixels = IntArray(SAMPLE_PX * SAMPLE_PX)
        small.getPixels(pixels, 0, SAMPLE_PX, 0, 0, SAMPLE_PX, SAMPLE_PX)
        if (small !== bitmap) small.recycle()
        val counts = QuantizerCelebi.quantize(pixels, 128)
        val best = Score.score(counts, 1, NO_COLOR, true).first()
        return best.takeIf { it != NO_COLOR }
    }

    fun scheme(seed: Int, dark: Boolean): ColorScheme {
        val s = SchemeContent(Hct.fromInt(seed), dark, 0.0, ColorSpec.SpecVersion.SPEC_2025)
        val c = MaterialDynamicColors()
        fun role(color: com.materialkolor.dynamiccolor.DynamicColor) = Color(color.getArgb(s))
        return ColorScheme(
            primary = role(c.primary), onPrimary = role(c.onPrimary),
            primaryContainer = role(c.primaryContainer), onPrimaryContainer = role(c.onPrimaryContainer),
            inversePrimary = role(c.inversePrimary),
            secondary = role(c.secondary), onSecondary = role(c.onSecondary),
            secondaryContainer = role(c.secondaryContainer), onSecondaryContainer = role(c.onSecondaryContainer),
            tertiary = role(c.tertiary), onTertiary = role(c.onTertiary),
            tertiaryContainer = role(c.tertiaryContainer), onTertiaryContainer = role(c.onTertiaryContainer),
            background = role(c.background), onBackground = role(c.onBackground),
            surface = role(c.surface), onSurface = role(c.onSurface),
            surfaceVariant = role(c.surfaceVariant), onSurfaceVariant = role(c.onSurfaceVariant),
            surfaceTint = role(c.surfaceTint),
            inverseSurface = role(c.inverseSurface), inverseOnSurface = role(c.inverseOnSurface),
            error = role(c.error), onError = role(c.onError),
            errorContainer = role(c.errorContainer), onErrorContainer = role(c.onErrorContainer),
            outline = role(c.outline), outlineVariant = role(c.outlineVariant), scrim = role(c.scrim),
            surfaceBright = role(c.surfaceBright), surfaceDim = role(c.surfaceDim),
            surfaceContainer = role(c.surfaceContainer), surfaceContainerHigh = role(c.surfaceContainerHigh),
            surfaceContainerHighest = role(c.surfaceContainerHighest), surfaceContainerLow = role(c.surfaceContainerLow),
            surfaceContainerLowest = role(c.surfaceContainerLowest),
            primaryFixed = role(c.primaryFixed), primaryFixedDim = role(c.primaryFixedDim),
            onPrimaryFixed = role(c.onPrimaryFixed), onPrimaryFixedVariant = role(c.onPrimaryFixedVariant),
            secondaryFixed = role(c.secondaryFixed), secondaryFixedDim = role(c.secondaryFixedDim),
            onSecondaryFixed = role(c.onSecondaryFixed), onSecondaryFixedVariant = role(c.onSecondaryFixedVariant),
            tertiaryFixed = role(c.tertiaryFixed), tertiaryFixedDim = role(c.tertiaryFixedDim),
            onTertiaryFixed = role(c.onTertiaryFixed), onTertiaryFixedVariant = role(c.onTertiaryFixedVariant),
        )
    }

    private const val SAMPLE_PX = 112
    private const val NO_COLOR = 0
}
