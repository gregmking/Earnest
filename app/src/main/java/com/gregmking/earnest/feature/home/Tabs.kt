package com.gregmking.earnest.feature.home

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.gregmking.earnest.R
import com.gregmking.earnest.core.ui.AppIcons

/*
 * The three tabs. Each is empty until following shows arrives (step 2 of the build plan); the
 * frame, header and empty states are final.
 */

/** New: every unplayed episode from the shows you follow, newest first. */
@Composable
fun NewTab(padding: PaddingValues, onSettings: () -> Unit, onFindShow: () -> Unit) {
    TabScaffold(
        title = stringResource(R.string.tab_new),
        subtitle = null,
        contentPadding = padding,
        onSettings = onSettings,
        action = HeaderAction(AppIcons.PlayArrowFilled, stringResource(R.string.play_all), enabled = false) {},
        empty = {
            EmptyState(
                title = stringResource(R.string.new_empty_title),
                message = stringResource(R.string.new_empty_message),
                action = HeaderAction(AppIcons.Search, stringResource(R.string.find_a_show), onClick = onFindShow),
            )
        },
    )
}

/** Shows: the shows you follow. */
@Composable
fun ShowsTab(padding: PaddingValues, onSettings: () -> Unit, onFindShow: () -> Unit) {
    TabScaffold(
        title = stringResource(R.string.tab_shows),
        subtitle = null,
        contentPadding = padding,
        onSettings = onSettings,
        action = HeaderAction(AppIcons.Add, stringResource(R.string.add_show), onClick = onFindShow),
        empty = {
            EmptyState(
                title = stringResource(R.string.shows_empty_title),
                message = stringResource(R.string.shows_empty_message),
            )
        },
    )
}

/** History: episodes in progress, then the ones you've played. */
@Composable
fun HistoryTab(padding: PaddingValues, onSettings: () -> Unit) {
    TabScaffold(
        title = stringResource(R.string.tab_history),
        subtitle = null,
        contentPadding = padding,
        onSettings = onSettings,
        empty = {
            EmptyState(
                title = stringResource(R.string.history_empty_title),
                message = stringResource(R.string.history_empty_message),
            )
        },
    )
}
