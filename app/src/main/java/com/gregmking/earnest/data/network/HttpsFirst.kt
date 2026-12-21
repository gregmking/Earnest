package com.gregmking.earnest.data.network

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Asks for a plain http address over https first, and only falls back to http when the host has
 * nothing there. Hosts that turn out to be http only are remembered until the app restarts, so
 * they're not asked twice each time.
 */
class HttpsFirst : Interceptor {
    private val httpOnly: MutableSet<String> = ConcurrentHashMap.newKeySet()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        // An address with a port of its own names one server, which speaks one or the other.
        if (url.isHttps || url.port != 80 || request.method !in SAFE || url.host in httpOnly) return chain.proceed(request)
        val secure = request.newBuilder().url(url.newBuilder().scheme("https").build()).build()
        try {
            val response = chain.withConnectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS).proceed(secure)
            if (response.code < 400 || response.code in ANSWERS) return response
            response.close()
        } catch (e: IOException) {
            if (chain.call().isCanceled()) throw e
        }
        return chain.proceed(request).also { if (it.isSuccessful) httpOnly += url.host }
    }

    private companion object {
        val SAFE = setOf("GET", "HEAD")

        /** Asking for a sign-in, refusing a range, or saying to slow down: the right place, all the same. */
        val ANSWERS = setOf(401, 416, 429)
        const val CONNECT_SECONDS = 5
    }
}
