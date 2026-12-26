package com.gregmking.earnest.data.network

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.ResponseBody

/**
 * Reads a small text resource only if its complete, decoded body fits. OkHttp's transparent
 * gzip decoding happens before this source, and chunked responses have no content length.
 * The advertised length is therefore an early rejection only; always check the actual bytes.
 *
 * Keep the bounded body in Okio's buffer, then use OkHttp's normal charset/BOM-aware decoding.
 * Never hand truncated text to a parser. The caller closes the enclosing response.
 */
internal suspend fun ResponseBody.boundedString(maxBytes: Int): String? {
    require(maxBytes >= 0)
    currentCoroutineContext().ensureActive()
    if (contentLength() > maxBytes) return null
    val limit = maxBytes.toLong()
    val source = source()
    while (source.buffer.size <= limit) {
        currentCoroutineContext().ensureActive()
        // Read incrementally so cancellation can be noticed between reads. One extra byte
        // distinguishes a body exactly at the limit from a longer one.
        if (!source.request(minOf(source.buffer.size + 8192, limit + 1))) break
    }
    currentCoroutineContext().ensureActive()
    return if (source.buffer.size > limit) null else string()
}
