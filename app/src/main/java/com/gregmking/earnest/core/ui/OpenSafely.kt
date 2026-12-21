package com.gregmking.earnest.core.ui

import android.content.ActivityNotFoundException
import androidx.compose.ui.platform.UriHandler

/** Opens a link, or does nothing when no app can (a work profile without a browser). */
fun UriHandler.openSafely(uri: String) {
    try { openUri(uri) } catch (_: IllegalArgumentException) { } catch (_: ActivityNotFoundException) { }
}
