package com.gregmking.earnest.core.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gregmking.earnest.core.haptics.rememberHaptics

/** One of a [ConnectedChoice]'s options: its [label], drawn as [icon] when it has one. */
class Choice(val label: String, @param:DrawableRes val icon: Int? = null)

/** Material's connected button group, picking one of a few options that sit beside a list's count. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ConnectedChoice(options: List<Choice>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberHaptics()
    Row(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, option ->
            ConnectedToggle(
                label = option.label,
                checked = i == selected,
                onCheckedChange = { if (i != selected) { haptics.tick(); onSelect(i) } },
                index = i,
                count = options.size,
                icon = option.icon,
                iconOnly = option.icon != null,
                modifier = Modifier.semantics { role = Role.RadioButton },
            )
        }
    }
}

/** Button [index] of [count] in a connected group, for groups whose buttons work separately. Space them by [ButtonGroupDefaults.ConnectedSpaceBetween]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ConnectedToggle(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    iconOnly: Boolean = false,
) {
    ToggleButton(
        checked = checked,
        onCheckedChange = onCheckedChange,
        shapes = when (index) {
            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
            count - 1 -> ButtonGroupDefaults.connectedTrailingButtonShapes()
            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
        },
        // The default container is the pages' own color, which would hide the group's shape.
        colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        modifier = modifier.heightIn(min = 40.dp),
    ) {
        if (icon != null) Icon(painterResource(icon), contentDescription = label.takeIf { iconOnly }, modifier = Modifier.size(20.dp))
        if (icon != null && !iconOnly) Spacer(Modifier.width(6.dp))
        if (!iconOnly) Text(label, maxLines = 1)
    }
}
