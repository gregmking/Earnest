package com.gregmking.earnest.core.ui

import android.content.ActivityNotFoundException
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.gregmking.earnest.R

/** Opens a link, or does nothing when no app can (a work profile without a browser). */
fun UriHandler.openSafely(uri: String) {
    try { openUri(uri) } catch (_: IllegalArgumentException) { } catch (_: ActivityNotFoundException) { }
}

/**
 * Shows where a link in [content] goes, and asks, before leaving for the browser, when [ask] is
 * on. Show notes come from the show, and a link's text needn't say where it leads.
 */
@Composable
fun AskBeforeLinks(ask: Boolean, content: @Composable () -> Unit) {
    val browser = LocalUriHandler.current
    val asking by rememberUpdatedState(ask)
    var link by rememberSaveable { mutableStateOf<String?>(null) }
    val handler = remember(browser) {
        object : UriHandler {
            override fun openUri(uri: String) { if (asking) link = uri else browser.openSafely(uri) }
        }
    }
    CompositionLocalProvider(LocalUriHandler provides handler, content = content)
    link?.let { uri ->
        AlertDialog(
            onDismissRequest = { link = null },
            title = { Text(stringResource(R.string.open_link_title)) },
            text = { Text(uri, maxLines = 6, overflow = TextOverflow.Ellipsis) },
            confirmButton = { TextButton(onClick = { link = null; browser.openSafely(uri) }) { Text(stringResource(R.string.open_link)) } },
            dismissButton = { TextButton(onClick = { link = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
