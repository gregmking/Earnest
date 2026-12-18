package com.gregmking.earnest.data.opml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.kxml2.io.KXmlParser

class OpmlTest {
    private fun parse(xml: String) = Opml.parse(xml.byteInputStream(), KXmlParser())

    @Test fun readsFeedsInFolders() {
        val feeds = parse(
            """
            <?xml version="1.0"?>
            <opml version="1.0"><head><title>Pocket</title></head><body>
              <outline text="feeds">
                <outline type="rss" text="Paper Trail" xmlUrl="https://example.com/pt"/>
                <outline text="Small Engines" xmlUrl="https://example.com/se"/>
              </outline>
              <outline type="rss" title="Paper Trail again" xmlUrl="https://example.com/pt"/>
              <outline text="A folder with nothing"/>
            </body></opml>
            """.trimIndent(),
        )
        assertEquals(listOf(OpmlFeed("https://example.com/pt", "Paper Trail"), OpmlFeed("https://example.com/se", "Small Engines")), feeds)
    }

    @Test fun roundTrips() {
        val feeds = listOf(OpmlFeed("https://example.com/a?x=1&y=2", "Tom & Jerry's \"Show\""), OpmlFeed("https://example.com/b", null))
        val written = Opml.write(feeds, "Fri, 18 Dec 2026 12:00:00 GMT")
        assertEquals(listOf(feeds[0], OpmlFeed("https://example.com/b", "https://example.com/b")), parse(written))
    }

    @Test fun rejectsOtherFiles() {
        assertThrows(OpmlException::class.java) { parse("<rss><channel/></rss>") }
        assertThrows(OpmlException::class.java) { parse("hello") }
    }
}
