package com.gregmking.earnest.feature.search

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Alignment
import com.gregmking.earnest.core.haptics.rememberHaptics
import com.gregmking.earnest.core.motion.Motion
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import android.content.SharedPreferences
import androidx.compose.foundation.clickable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gregmking.earnest.R
import com.gregmking.earnest.core.ui.Artwork

private enum class BrowseState { Loading, Error, Empty, Results }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun Discover(vm: SearchViewModel, recent: SharedPreferences, onQuery: (String) -> Unit) {
    val trending by vm.trending.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val selected by vm.category.collectAsStateWithLifecycle()
    val haptics = rememberHaptics()
    val failed by vm.trendError.collectAsStateWithLifecycle()
    val categoryFailure by vm.categoryError.collectAsStateWithLifecycle()
    val busy by vm.discovering.collectAsStateWithLifecycle()
    var history by remember { mutableStateOf(recent.getString("queries", null).orEmpty().lines().filter(String::isNotBlank)) }
    LaunchedEffect(vm) { vm.ensureDiscovery() }
    Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (history.isNotEmpty()) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(stringResource(R.string.recent_queries), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton({ recent.edit().clear().apply(); history = emptyList() }) { Text(stringResource(R.string.clear)) }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(history) { term -> AssistChip({ onQuery(term) }, { Text(term) }) }
            }
        }
        if (!vm.configured) {
            Text(stringResource(R.string.search_intro))
            return@Column
        }
        // A category picked far down the page shows its shows up here: scroll back to them, or it
        // looks as if nothing happened.
        val showsHere = remember { BringIntoViewRequester() }
        var picked by remember { mutableStateOf(false) }
        LaunchedEffect(selected) { if (picked) showsHere.bringIntoView() }
        Text(selected ?: stringResource(R.string.trending), Modifier.bringIntoViewRequester(showsHere).semantics { heading() },
            style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // A fresh list for each category also resets an off-screen carousel, where
        // scrollToItem would otherwise have to wait for the next layout.
        val carousel = key(selected) { rememberLazyListState() }
        val titleHeight = with(androidx.compose.ui.platform.LocalDensity.current) {
            MaterialTheme.typography.labelLarge.lineHeight.toDp() * 2
        }
        Box(Modifier.fillMaxWidth().heightIn(min = 126.dp + titleHeight), contentAlignment = Alignment.Center) {
            Crossfade(when {
                busy -> BrowseState.Loading
                failed -> BrowseState.Error
                trending.isEmpty() -> BrowseState.Empty
                else -> BrowseState.Results
            }, animationSpec = Motion.fade(), label = "trending") { state ->
                when (state) {
                    BrowseState.Loading -> LoadingIndicator()
                    BrowseState.Error, BrowseState.Empty -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(when {
                            state == BrowseState.Error -> R.string.trends_failure
                            selected == null -> R.string.discovery_empty
                            else -> R.string.no_trends
                        }))
                        TextButton({ vm.discover() }) { Text(stringResource(R.string.try_again)) }
                    }
                    BrowseState.Results -> LazyRow(Modifier.fillMaxWidth(), state = carousel,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(trending, key = { it.feedUrl }) { result ->
                            Column(Modifier.width(120.dp).clickable(enabled = !busy) { vm.open(result.feedUrl) }) {
                                Artwork(result.imageUrl, 120.dp)
                                Text(result.title, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        if (categoryFailure) {
            Text(stringResource(R.string.category_failure))
            TextButton(vm::loadCategories) { Text(stringResource(R.string.try_again)) }
        }
        if (categories.isNotEmpty()) {
            Text(stringResource(R.string.categories), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                categories.forEach { name ->
                    FilterChip(selected == name, { haptics.tick(); picked = true; vm.discover(name.takeUnless { it == selected }) }, { Text(name) })
                }
            }
        }
    }
}
