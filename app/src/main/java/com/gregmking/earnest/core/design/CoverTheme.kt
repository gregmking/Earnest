package com.gregmking.earnest.core.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.lerp
import com.gregmking.earnest.core.motion.Motion

/**
 * Re-themes [content] from a show's artwork seed color (Now Playing, the mini player).
 * [dark] overrides light/dark. With no seed it uses the app's own scheme. Changes between shows
 * blend every color role over [spec] (the effects spring unless given), never a hard cut.
 */
@Composable
fun CoverTheme(
    seed: Int?,
    dark: Boolean? = null,
    spec: FiniteAnimationSpec<Float> = Motion.color(),
    content: @Composable () -> Unit,
) {
    val base = MaterialTheme.colorScheme
    val useDark = dark ?: base.isDark
    val target = if (seed != null) remember(seed, useDark) { CoverColors.scheme(seed, useDark) } else base
    // The first seed snaps in (a page opening already in its colors); later changes animate.
    var settled by remember { mutableStateOf(false) }
    if (seed != null) SideEffect { settled = true }
    MaterialExpressiveTheme(
        colorScheme = animateColorScheme(target, animate = settled, spec),
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        motionScheme = MaterialTheme.motionScheme,
        content = content,
    )
}

/**
 * [target], with a change of scheme blended in over the effects spring: one animation for the
 * whole scheme, every role moving together, rather than one per color role.
 */
@Composable
private fun animateColorScheme(target: ColorScheme, animate: Boolean, spec: FiniteAnimationSpec<Float>): ColorScheme {
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(target) {
        if (target === to) return@LaunchedEffect
        // The app's own scheme can come back as a new but equal object: swap it in, no blend.
        if (progress.value >= 1f && looksSame(target, to)) {
            from = target
            to = target
            return@LaunchedEffect
        }
        // A change mid-blend starts from the colors showing now, so nothing jumps.
        from = if (progress.value >= 1f) to else blend(from, to, progress.value)
        to = target
        if (!animate) {
            progress.snapTo(1f)
        } else {
            progress.snapTo(0f)
            progress.animateTo(1f, spec)
        }
    }
    val t = progress.value
    return if (t >= 1f) to else blend(from, to, t)
}

/** A cheap check that two schemes are the same colors: the roles a scheme's seed decides. */
private fun looksSame(a: ColorScheme, b: ColorScheme) =
    a.primary == b.primary && a.secondaryContainer == b.secondaryContainer && a.tertiary == b.tertiary &&
        a.surface == b.surface && a.onSurface == b.onSurface && a.surfaceContainer == b.surfaceContainer

/** Every role of [from] and [to] mixed at [t], 0 to 1 (in Oklab, as animated colors are). */
private fun blend(from: ColorScheme, to: ColorScheme, t: Float) = ColorScheme(
    primary = lerp(from.primary, to.primary, t),
    onPrimary = lerp(from.onPrimary, to.onPrimary, t),
    primaryContainer = lerp(from.primaryContainer, to.primaryContainer, t),
    onPrimaryContainer = lerp(from.onPrimaryContainer, to.onPrimaryContainer, t),
    inversePrimary = lerp(from.inversePrimary, to.inversePrimary, t),
    secondary = lerp(from.secondary, to.secondary, t),
    onSecondary = lerp(from.onSecondary, to.onSecondary, t),
    secondaryContainer = lerp(from.secondaryContainer, to.secondaryContainer, t),
    onSecondaryContainer = lerp(from.onSecondaryContainer, to.onSecondaryContainer, t),
    tertiary = lerp(from.tertiary, to.tertiary, t),
    onTertiary = lerp(from.onTertiary, to.onTertiary, t),
    tertiaryContainer = lerp(from.tertiaryContainer, to.tertiaryContainer, t),
    onTertiaryContainer = lerp(from.onTertiaryContainer, to.onTertiaryContainer, t),
    background = lerp(from.background, to.background, t),
    onBackground = lerp(from.onBackground, to.onBackground, t),
    surface = lerp(from.surface, to.surface, t),
    onSurface = lerp(from.onSurface, to.onSurface, t),
    surfaceVariant = lerp(from.surfaceVariant, to.surfaceVariant, t),
    onSurfaceVariant = lerp(from.onSurfaceVariant, to.onSurfaceVariant, t),
    surfaceTint = lerp(from.surfaceTint, to.surfaceTint, t),
    inverseSurface = lerp(from.inverseSurface, to.inverseSurface, t),
    inverseOnSurface = lerp(from.inverseOnSurface, to.inverseOnSurface, t),
    error = lerp(from.error, to.error, t),
    onError = lerp(from.onError, to.onError, t),
    errorContainer = lerp(from.errorContainer, to.errorContainer, t),
    onErrorContainer = lerp(from.onErrorContainer, to.onErrorContainer, t),
    outline = lerp(from.outline, to.outline, t),
    outlineVariant = lerp(from.outlineVariant, to.outlineVariant, t),
    scrim = lerp(from.scrim, to.scrim, t),
    surfaceBright = lerp(from.surfaceBright, to.surfaceBright, t),
    surfaceDim = lerp(from.surfaceDim, to.surfaceDim, t),
    surfaceContainer = lerp(from.surfaceContainer, to.surfaceContainer, t),
    surfaceContainerHigh = lerp(from.surfaceContainerHigh, to.surfaceContainerHigh, t),
    surfaceContainerHighest = lerp(from.surfaceContainerHighest, to.surfaceContainerHighest, t),
    surfaceContainerLow = lerp(from.surfaceContainerLow, to.surfaceContainerLow, t),
    surfaceContainerLowest = lerp(from.surfaceContainerLowest, to.surfaceContainerLowest, t),
    primaryFixed = lerp(from.primaryFixed, to.primaryFixed, t),
    primaryFixedDim = lerp(from.primaryFixedDim, to.primaryFixedDim, t),
    onPrimaryFixed = lerp(from.onPrimaryFixed, to.onPrimaryFixed, t),
    onPrimaryFixedVariant = lerp(from.onPrimaryFixedVariant, to.onPrimaryFixedVariant, t),
    secondaryFixed = lerp(from.secondaryFixed, to.secondaryFixed, t),
    secondaryFixedDim = lerp(from.secondaryFixedDim, to.secondaryFixedDim, t),
    onSecondaryFixed = lerp(from.onSecondaryFixed, to.onSecondaryFixed, t),
    onSecondaryFixedVariant = lerp(from.onSecondaryFixedVariant, to.onSecondaryFixedVariant, t),
    tertiaryFixed = lerp(from.tertiaryFixed, to.tertiaryFixed, t),
    tertiaryFixedDim = lerp(from.tertiaryFixedDim, to.tertiaryFixedDim, t),
    onTertiaryFixed = lerp(from.onTertiaryFixed, to.onTertiaryFixed, t),
    onTertiaryFixedVariant = lerp(from.onTertiaryFixedVariant, to.onTertiaryFixedVariant, t),
)
