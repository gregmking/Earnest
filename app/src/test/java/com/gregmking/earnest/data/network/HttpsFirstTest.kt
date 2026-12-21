package com.gregmking.earnest.data.network

import android.app.Application
import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class HttpsFirstTest {
    private val asked = mutableListOf<String>()

    /** What each address answers; null doesn't connect. */
    private var answers: (String) -> Int? = { 200 }
    private val client = OkHttpClient.Builder().addInterceptor(HttpsFirst()).addInterceptor { chain ->
        val url = chain.request().url.toString()
        asked += url
        val code = answers(url) ?: throw IOException("refused")
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("").code(code).body("".toResponseBody()).build()
    }.build()

    private fun get(url: String): Response = client.newCall(Request.Builder().url(url).build()).execute().also { it.close() }

    @Test fun `an http address is asked for over https`() {
        val response = get("http://example.com/feed?a=1")
        assertEquals(listOf("https://example.com/feed?a=1"), asked)
        assertEquals("https", response.request.url.scheme)
    }

    @Test fun `a host with nothing on https is asked over http, and remembered`() {
        answers = { if (it.startsWith("https")) null else 200 }
        assertEquals(200, get("http://example.com/a").code)
        assertEquals(200, get("http://example.com/b").code)
        assertEquals(listOf("https://example.com/a", "http://example.com/a", "http://example.com/b"), asked)
    }

    @Test fun `a page missing on https is looked for over http`() {
        answers = { if (it.startsWith("https")) 404 else 200 }
        assertEquals(200, get("http://example.com/a").code)
    }

    @Test fun `being offline doesn't mark a host as http only`() {
        answers = { null }
        runCatching { get("http://example.com/a") }
        answers = { 200 }
        asked.clear()
        get("http://example.com/a")
        assertEquals(listOf("https://example.com/a"), asked)
    }

    @Test fun `a sign-in over https isn't retried without encryption`() {
        answers = { 401 }
        assertEquals(401, get("http://example.com/private").code)
        assertEquals(listOf("https://example.com/private"), asked)
    }

    @Test fun `https addresses and ones with their own port are left alone`() {
        answers = { null }
        runCatching { get("https://example.com/a") }
        runCatching { get("http://example.com:8000/a") }
        assertEquals(listOf("https://example.com/a", "http://example.com:8000/a"), asked)
    }
}
