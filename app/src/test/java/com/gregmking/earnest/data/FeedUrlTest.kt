package com.gregmking.earnest.data

import com.gregmking.earnest.data.PodcastRepository.Companion.normalizeFeedUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FeedUrlTest {
    @Test fun acceptsTheWaysFeedsAreShared() {
        assertEquals("https://example.com/feed.xml", normalizeFeedUrl("https://example.com/feed.xml"))
        assertEquals("http://example.com/feed", normalizeFeedUrl("  http://example.com/feed "))
        assertEquals("https://example.com/feed", normalizeFeedUrl("example.com/feed"))
        assertEquals("https://example.com/feed", normalizeFeedUrl("feed://example.com/feed"))
        assertEquals("https://example.com/feed", normalizeFeedUrl("pcast://example.com/feed"))
        assertEquals("https://example.com/feed", normalizeFeedUrl("feed:https://example.com/feed"))
    }

    @Test fun refusesWhatIsNotAnAddress() {
        assertNull(normalizeFeedUrl(""))
        assertNull(normalizeFeedUrl("history podcast"))
        assertNull(normalizeFeedUrl("ftp://example.com/feed"))
        assertNull(normalizeFeedUrl("localhost"))
    }
}
