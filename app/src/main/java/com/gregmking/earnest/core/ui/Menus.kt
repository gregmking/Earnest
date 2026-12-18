package com.gregmking.earnest.core.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** One item of a [GroupedMenu]. */
class MenuAction(
    @param:StringRes val label: Int,
    /** None leaves its space empty, such as beside the options that aren't chosen. */
    @param:DrawableRes val icon: Int?,
    /** A second line under the label, such as a running timer. */
    val supporting: (@Composable () -> Unit)? = null,
    val onClick: () -> Unit,
)

/**
 * A Material 3 Expressive menu: each of [groups] is a [DropdownMenuGroup], set apart by
 * [MenuDefaults.GroupSpacing], with items shaped by their place in the group. Empty groups are
 * left out. Picking an item closes the menu, then runs its action.
 */
@Composable
fun GroupedMenu(expanded: Boolean, onDismissRequest: () -> Unit, groups: List<List<MenuAction>>) {
    // Scrolls when the window is too short for every item, such as a phone in landscape.
    DropdownMenuPopup(expanded, onDismissRequest, modifier = Modifier.verticalScroll(rememberScrollState())) {
        val shown = groups.filter { it.isNotEmpty() }
        shown.forEachIndexed { g, items ->
            if (g > 0) Spacer(Modifier.height(MenuDefaults.GroupSpacing))
            DropdownMenuGroup(shapes = MenuDefaults.groupShape(g, shown.size)) {
                items.forEachIndexed { i, item ->
                    DropdownMenuItem(
                        onClick = { onDismissRequest(); item.onClick() },
                        text = { Text(stringResource(item.label)) },
                        shape = MenuDefaults.itemShape(i, items.size).shape,
                        leadingIcon = { if (item.icon != null) Icon(painterResource(item.icon), contentDescription = null) else Spacer(Modifier.size(24.dp)) },
                        supportingText = item.supporting,
                    )
                }
            }
        }
    }
}
