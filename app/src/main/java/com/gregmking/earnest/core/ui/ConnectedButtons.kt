package com.gregmking.earnest.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalDensity
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gregmking.earnest.core.haptics.Haptics
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.motion.Motion

/** One half of a [ConnectedButtons] pair. */
class ConnectedButton(
    @param:DrawableRes val icon: Int,
    val label: String,
    val feedback: (Haptics) -> Unit = { it.press() },
    val onClick: () -> Unit,
)

/**
 * A connected button pair: the main action filled, the other tonal ("Latest" and "Following" on a
 * show, "Play" and "Mark played" on an episode). Outer corners are fully round, the inner ones
 * small; pressing a button tightens its corners and widens it slightly while its neighbour yields,
 * matching M3E ButtonGroup. Without a [secondary], the main action has the row to itself.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ConnectedButtons(primary: ConnectedButton, secondary: ConnectedButton?, modifier: Modifier = Modifier) {
    if (LocalDensity.current.fontScale >= 1.3f) {
        val feedback = rememberHaptics()
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button({ primary.feedback(feedback); primary.onClick() }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(primary.label)
            }
            if (secondary != null) {
                FilledTonalButton({ secondary.feedback(feedback); secondary.onClick() }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(secondary.label)
                }
            }
        }
        return
    }
    val pressed = RoundedCornerShape(16.dp)
    val haptics = rememberHaptics()
    val firstSource = remember { MutableInteractionSource() }
    val secondSource = remember { MutableInteractionSource() }
    val firstDown by firstSource.collectIsPressedAsState()
    val secondDown by secondSource.collectIsPressedAsState()
    val firstWeight by animateFloatAsState(
        1f + when { firstDown -> 0.06f; secondDown -> -0.06f; else -> 0f },
        Motion.component(),
        label = "first-weight",
    )
    val secondWeight by animateFloatAsState(
        1f + when { secondDown -> 0.06f; firstDown -> -0.06f; else -> 0f },
        Motion.component(),
        label = "second-weight",
    )
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(
            onClick = { primary.feedback(haptics); primary.onClick() },
            shapes = ButtonShapes(if (secondary == null) CircleShape else RoundedCornerShape(28.dp, 8.dp, 8.dp, 28.dp), pressed),
            interactionSource = firstSource,
            modifier = Modifier.weight(firstWeight).height(56.dp),
        ) { ButtonContent(primary) }
        if (secondary != null) FilledTonalButton(
            onClick = { secondary.feedback(haptics); secondary.onClick() },
            shapes = ButtonShapes(RoundedCornerShape(8.dp, 28.dp, 28.dp, 8.dp), pressed),
            interactionSource = secondSource,
            modifier = Modifier.weight(secondWeight).height(56.dp),
        ) { ButtonContent(secondary) }
    }
}

@Composable
private fun RowScope.ButtonContent(button: ConnectedButton) {
    Icon(painterResource(button.icon), contentDescription = null, modifier = Modifier.size(24.dp))
    Spacer(Modifier.width(8.dp))
    FitText(button.label, style = MaterialTheme.typography.titleMedium, minSize = 13.sp)
}
