package com.gregmking.earnest.playback

import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException

/**
 * Progressive playback can open the header, then immediately reopen the same file at the
 * saved position. Follow the publisher's redirects once for that pair of requests. Never
 * share a resolved address across players, episodes or fresh starts (ads can change).
 */
@OptIn(UnstableApi::class)
internal class SeekDataSource(private val upstream: DataSource) : DataSource by upstream {
    private var original: Uri? = null
    private var target: Uri? = null
    private var resolvedAt = 0L

    override fun open(dataSpec: DataSpec): Long {
        val redirect = target
        target = null
        // Media3 requests ICY metadata and may validate the range with the first response's ETag.
        val plainGet = dataSpec.httpMethod == DataSpec.HTTP_METHOD_GET && dataSpec.httpRequestHeaders.keys.all {
            it.equals("Icy-MetaData", ignoreCase = true) || it.equals("If-Range", ignoreCase = true)
        }
        if (plainGet && dataSpec.position > 0 && dataSpec.uri == original && redirect != null &&
            SystemClock.elapsedRealtime() - resolvedAt < 30_000
        ) {
            try {
                return upstream.open(dataSpec.withUri(redirect))
            } catch (e: IOException) {
                upstream.close()
                if (Thread.currentThread().isInterrupted) throw e
                // A signed address may already have expired. Ask the publisher again.
            }
        }
        val length = upstream.open(dataSpec)
        val resolved = upstream.uri
        if (plainGet && dataSpec.position == 0L && resolved != null && resolved != dataSpec.uri &&
            (resolved.scheme == "https" || (resolved.scheme == "http" && dataSpec.uri.scheme == "http"))
        ) {
            original = dataSpec.uri
            target = resolved
            resolvedAt = SystemClock.elapsedRealtime()
        }
        return length
    }
}
