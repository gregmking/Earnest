package com.gregmking.earnest.core.design

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.luminance

/** True when the scheme is a dark one (dynamic schemes don't carry the flag themselves). */
val ColorScheme.isDark: Boolean get() = surface.luminance() < 0.5f

/** Page background behind grouped lists (light #F3F3FA, dark #111318). */
val ColorScheme.page get() = if (isDark) surface else surfaceContainerLow

/** Grouped-list item fill (light white, dark #1D2024). */
val ColorScheme.listItem get() = if (isDark) surfaceContainer else surfaceContainerLowest
