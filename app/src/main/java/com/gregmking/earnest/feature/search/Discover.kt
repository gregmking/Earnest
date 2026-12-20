package com.gregmking.earnest.feature.search

import android.content.SharedPreferences
import androidx.compose.foundation.clickable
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

@Composable
internal fun Discover(vm: SearchViewModel, recent: SharedPreferences, onQuery: (String) -> Unit) {
    val trending by vm.trending.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val selected by vm.category.collectAsStateWithLifecycle()
    val busy by vm.discovering.collectAsStateWithLifecycle()
    var history by remember { mutableStateOf(recent.getString("queries", null).orEmpty().lines().filter(String::isNotBlank)) }
    LaunchedEffect(vm) { if (trending.isEmpty() && !busy) vm.discover() }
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
        Text(selected ?: stringResource(R.string.trending), style = MaterialTheme.typography.titleLarge)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if (trending.isEmpty()) {
            Text(stringResource(R.string.discovery_empty))
            TextButton({ vm.discover() }) { Text(stringResource(R.string.try_again)) }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(trending, key = { it.feedUrl }) { result ->
                Column(Modifier.width(120.dp).clickable { vm.open(result.feedUrl) }) {
                    Artwork(result.imageUrl, 120.dp)
                    Text(result.title, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (categories.isNotEmpty()) {
            Text(stringResource(R.string.categories), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                categories.forEach { name ->
                    FilterChip(selected == name, { vm.discover(name.takeUnless { it == selected }) }, { Text(name) })
                }
            }
        }
    }
}
