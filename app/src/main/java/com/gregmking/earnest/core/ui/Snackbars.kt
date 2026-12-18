package com.gregmking.earnest.core.ui

import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import com.gregmking.earnest.core.haptics.rememberHaptics

/**
 * The app's snackbar host: Material's snackbar, which can be swiped off sideways in either
 * direction, as on the rest of Android, rather than waiting out its few seconds over the rows
 * underneath.
 */
@Composable
fun EarnestSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    val haptics = rememberHaptics()
    SnackbarHost(state, modifier) { data ->
        // A fresh swipe state for each snackbar, so the next one doesn't arrive already swiped away.
        key(data) {
            SwipeToDismissBox(
                state = rememberSwipeToDismissBoxState(),
                backgroundContent = {},
                onDismiss = {
                    haptics.release()
                    data.dismiss()
                },
            ) {
                Snackbar(data)
            }
        }
    }
}

/** The app's one snackbar host, above the navigation bar, for short messages from any page. */
val LocalSnackbarHostState = staticCompositionLocalOf<SnackbarHostState> { error("No SnackbarHostState provided") }
