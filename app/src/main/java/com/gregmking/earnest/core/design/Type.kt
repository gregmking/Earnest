package com.gregmking.earnest.core.design

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.gregmking.earnest.R

private fun flex(weight: Int) = Font(
    resId = R.font.google_sans_flex,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/**
 * Google Sans Flex, bundled (OFL 1.1). One variable file serves every weight. It's trimmed to the
 * axes used here: update it with tools/trim_font.py, not by copying in the upstream file.
 */
val GoogleSansFlex = FontFamily(flex(400), flex(500), flex(600), flex(700))

private val base = Typography()

private fun TextStyle.flex() = copy(fontFamily = GoogleSansFlex)

val AppTypography = Typography(
    displayLarge = base.displayLarge.flex(),
    displayMedium = base.displayMedium.flex(),
    displaySmall = base.displaySmall.flex(),
    // Screen titles ("New", "Shows"): heavier and tighter than the Material 3 default.
    headlineLarge = base.headlineLarge.flex().copy(
        fontSize = 36.sp, lineHeight = 44.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp,
    ),
    headlineMedium = base.headlineMedium.flex().copy(fontWeight = FontWeight.SemiBold),
    headlineSmall = base.headlineSmall.flex().copy(fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.flex().copy(fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.flex(),
    titleSmall = base.titleSmall.flex(),
    bodyLarge = base.bodyLarge.flex(),
    bodyMedium = base.bodyMedium.flex(),
    bodySmall = base.bodySmall.flex(),
    labelLarge = base.labelLarge.flex(),
    labelMedium = base.labelMedium.flex(),
    labelSmall = base.labelSmall.flex(),
)
