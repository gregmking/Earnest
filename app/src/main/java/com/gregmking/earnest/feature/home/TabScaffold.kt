package com.gregmking.earnest.feature.home

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.feature.search.PodcastSearchBar

/** A tab's header button ("Play all", "Add show"). */
class HeaderAction(@param:DrawableRes val icon: Int, val label: String, val enabled: Boolean = true, /** Quieter, for something rarely wanted. */ val tonal: Boolean = false, val onClick: () -> Unit)

/**
 * Shared frame for the tabs: pinned search bar, then a scrolling big title (with an optional
 * action beside it) and a count line, then the tab's content, or [empty] when there's nothing yet.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TabScaffold(
    title: String,
    subtitle: String?,
    contentPadding: PaddingValues,
    onSettings: () -> Unit,
    listState: LazyListState = rememberLazyListState(),
    /** The tab's content isn't here yet, so [listState] has nothing to hold its place in. */
    loading: Boolean = false,
    action: HeaderAction? = null,
    /** Beside the count line, such as filters. */
    controls: (@Composable () -> Unit)? = null,
    /** Pull to refresh, where the tab has it. */
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    empty: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit = {},
) {
    val layoutDirection = LocalLayoutDirection.current
    val haptics = rememberHaptics()
    Column(
        Modifier
            .fillMaxSize()
            .padding(
                start = contentPadding.calculateStartPadding(layoutDirection),
                end = contentPadding.calculateEndPadding(layoutDirection),
            )
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        PodcastSearchBar(onSettings = onSettings)
        // A list too short for the place it was left at would move it to the top for good.
        val whileLoading = remember { LazyListState() }
        val list: @Composable () -> Unit = { LazyColumn(
            state = if (loading) whileLoading else listState,
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(contentType = "title") {
                Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 20.dp, bottom = 12.dp)) {
                    Row(
                        // Same height with or without an action, so the title sits in the same place on every tab.
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Text(
                            title,
                            style = MaterialTheme.typography.headlineLarge,
                            modifier = Modifier.weight(1f).semantics { heading() },
                        )
                        if (action != null) Button(
                            onClick = { haptics.press(); action.onClick() },
                            shapes = ButtonDefaults.shapes(),
                            enabled = action.enabled,
                            colors = if (action.tonal) ButtonDefaults.filledTonalButtonColors() else ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(painterResource(action.icon), contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(action.label)
                        }
                    }
                    // The controls drop to a line of their own when large text leaves them no room.
                    if (subtitle != null || controls != null) FlowRow(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (subtitle != null) Text(
                            subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        controls?.invoke()
                    }
                }
            }
            if (empty != null) item(contentType = "empty") { empty() } else content()
        } }
        if (onRefresh != null) {
            PullToRefreshBox(isRefreshing = refreshing, onRefresh = { haptics.threshold(); onRefresh() }, modifier = Modifier.fillMaxSize()) { list() }
        } else {
            list()
        }
    }
}

/** A tab with nothing in it yet: a short explanation, and the way to fill it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EmptyState(
    title: String,
    message: String,
    action: HeaderAction? = null,
) {
    val haptics = rememberHaptics()
    Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 96.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.widthIn(max = 420.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(
                message,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (action != null) FilledTonalButton(
                onClick = { haptics.press(); action.onClick() },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.padding(top = 12.dp).heightIn(min = 48.dp),
            ) {
                Icon(painterResource(action.icon), contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(action.label)
            }
        }
    }
}
