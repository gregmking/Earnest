package com.gregmking.earnest.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Material's replay and forward arrows around however many [seconds] the button skips. Material
 * Symbols only has some lengths, so the number is drawn here for all of them, to match.
 */
@Composable
fun SkipIcon(seconds: Int, forward: Boolean, contentDescription: String?, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Icon(
            painterResource(if (forward) AppIcons.SkipForward else AppIcons.SkipBack),
            contentDescription = contentDescription,
            modifier = Modifier.size(size),
        )
        // Part of the icon, so it scales with the icon and not with the text size setting.
        val fontSize = with(LocalDensity.current) { (size * 0.34f).toSp() }
        Text(
            formatNumber(seconds),
            style = TextStyle(fontSize = fontSize, lineHeight = fontSize, fontWeight = FontWeight.Bold),
            maxLines = 1,
            softWrap = false,
            // The arrow's circle sits a little below the middle of the icon.
            modifier = Modifier.offset(y = size * 0.04f).clearAndSetSemantics {},
        )
    }
}
