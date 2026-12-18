package com.gregmking.earnest.feature.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.AppBarWithSearch
import androidx.compose.material3.ExpandedFullScreenSearchBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarState
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gregmking.earnest.R
import com.gregmking.earnest.core.motion.Motion
import com.gregmking.earnest.core.ui.AppIcons
import kotlinx.coroutines.launch

/**
 * The podcast search shared by the tabs: Material's app bar with search on each tab, which expands
 * into a full-screen search view. One [state] and query for the whole app, so the bar a tab shows
 * and the view it opens stay in step.
 */
@Stable
class PodcastSearch(val state: SearchBarState, val field: TextFieldState)

val LocalPodcastSearch = staticCompositionLocalOf<PodcastSearch> { error("No PodcastSearch provided") }

/** The top of every tab: the search bar, and Settings beside it. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PodcastSearchBar(onSettings: () -> Unit) {
    val search = LocalPodcastSearch.current
    AppBarWithSearch(
        state = search.state,
        inputField = { SearchField(search) },
        actions = {
            IconButton(onClick = onSettings, shapes = IconButtonDefaults.shapes()) {
                Icon(painterResource(AppIcons.Settings), contentDescription = stringResource(R.string.settings))
            }
        },
        colors = SearchBarDefaults.appBarWithSearchColors(appBarContainerColor = Color.Transparent),
        // The tab already keeps clear of the status bar.
        windowInsets = WindowInsets(0),
    )
}

/**
 * The full-screen search view the bar expands into. Results from Podcast Index arrive with
 * following shows; until then it explains what search will send.
 */
@Composable
fun PodcastSearchView() {
    val search = LocalPodcastSearch.current
    ExpandedFullScreenSearchBar(state = search.state, inputField = { SearchField(search) }) {
        Box(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 32.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(
                    stringResource(R.string.search_intro),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                PrivacyNote(Modifier.padding(top = 24.dp))
            }
        }
    }
}

/** What search sends, under every set of results. */
@Composable
fun PrivacyNote(modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(
            painterResource(AppIcons.Lock),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Text(
            stringResource(R.string.search_privacy),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The query field, in both the bar and the view: back arrow and clear button while expanded. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SearchField(search: PodcastSearch) {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val expanded = search.state.currentValue == SearchBarValue.Expanded
    SearchBarDefaults.InputField(
        textFieldState = search.field,
        searchBarState = search.state,
        onSearch = { keyboard?.hide() },
        placeholder = { Text(stringResource(R.string.search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = {
            if (expanded) {
                IconButton(onClick = { scope.launch { search.state.animateToCollapsed() } }, shapes = IconButtonDefaults.shapes()) {
                    Icon(painterResource(AppIcons.ArrowBack), contentDescription = stringResource(R.string.back))
                }
            } else {
                Icon(painterResource(AppIcons.Search), contentDescription = null)
            }
        },
        trailingIcon = {
            AnimatedVisibility(
                visible = expanded && search.field.text.isNotEmpty(),
                enter = scaleIn(Motion.component(), initialScale = 0.7f) + fadeIn(Motion.fade()),
                exit = scaleOut(Motion.component(), targetScale = 0.7f) + fadeOut(Motion.fade()),
            ) {
                IconButton(onClick = { search.field.clearText() }, shapes = IconButtonDefaults.shapes()) {
                    Icon(painterResource(AppIcons.Close), contentDescription = stringResource(R.string.clear))
                }
            }
        },
    )
}
