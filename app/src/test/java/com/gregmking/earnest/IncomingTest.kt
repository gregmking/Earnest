package com.gregmking.earnest

import com.gregmking.earnest.data.network.protectionSpace
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IncomingTest {
    @Test fun `shared podcast addresses keep tokens and reject embedded credentials`() {
        for (scheme in listOf("feed", "podcast", "pcast", "itpc")) {
            assertEquals("https://shows.example.org/rss?key=test", sharedFeedUrl("Try $scheme://shows.example.org/rss?key=test"))
        }
        assertEquals("https://shows.example.org/rss", sharedFeedUrl("feed:https://shows.example.org/rss"))
        assertNull(sharedFeedUrl("https://user:pass@shows.example.org/rss"))
        assertNull(sharedFeedUrl("content://file"))
        assertEquals("https://example.org/f", sharedFeedUrl("podcast://https://example.org/f"))
        assertEquals("https://example.org/f", sharedFeedUrl("pcast:example.org/f"))
    }

    @Test fun `only HTTPS Basic challenges can ask for a password`() {
        fun challenge(url: String, code: Int, type: String) = Response.Builder()
            .request(Request.Builder().url(url).build()).protocol(Protocol.HTTP_1_1).code(code).message("test")
            .header("WWW-Authenticate", "$type realm=\"Private\"").build().protectionSpace()
        val url = "https://shows.example.org:8443/feed?key=test"
        assertNull(challenge(url, 403, "Basic"))
        assertNull(challenge(url, 401, "Bearer"))
        assertNull(challenge(url.replace("https:", "http:"), 401, "Basic"))
        val space = challenge(url, 401, "Basic")!!
        assertEquals("https://shows.example.org:8443/", space.origin)
        assertEquals("Private", space.realm)
    }
}
