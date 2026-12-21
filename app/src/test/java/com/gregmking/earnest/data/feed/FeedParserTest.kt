package com.gregmking.earnest.data.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.kxml2.io.KXmlParser
import java.time.ZonedDateTime

class FeedParserTest {
    private fun parse(xml: String) = FeedParser.parse(xml.byteInputStream(), KXmlParser(), "UTF-8")

    @Test fun `serial is a channel attribute and episodic is the default`() {
        assertEquals(false, parse(feed).serial)
        assertEquals(true, parse(feed.replace("<channel>", "<channel><itunes:type>serial</itunes:type>")).serial)
    }

    private val feed = """
        <?xml version="1.0" encoding="UTF-8"?>
        <rss version="2.0"
            xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"
            xmlns:content="http://purl.org/rss/1.0/modules/content/"
            xmlns:podcast="https://podcastindex.org/namespace/1.0"
            xmlns:psc="http://podlove.org/simple-chapters">
          <channel>
            <title>Paper Trail</title>
            <link>https://example.com</link>
            <description><![CDATA[<p>Forgotten diaries &amp; letters.</p>]]></description>
            <itunes:author>June Ashby</itunes:author>
            <itunes:image href="https://example.com/art.jpg"/>
            <image><url>https://example.com/small.jpg</url><title>Paper Trail</title></image>
            <itunes:category text="History"/>
            <itunes:category text="Society &amp; Culture"><itunes:category text="Documentary"/></itunes:category>
            <item>
              <title>The lighthouse keepers' logbooks</title>
              <guid isPermaLink="false">pt-142</guid>
              <pubDate>Wed, 17 Dec 2026 10:00:00 GMT</pubDate>
              <description>Short</description>
              <content:encoded><![CDATA[<p>Long notes</p>]]></content:encoded>
              <enclosure url="https://cdn.example.com/142.mp3" length="45000000" type="audio/mpeg"/>
              <itunes:duration>1:02:15</itunes:duration>
              <itunes:episode>142</itunes:episode>
              <itunes:season>3</itunes:season>
              <itunes:episodeType>Full</itunes:episodeType>
              <podcast:chapters url="https://example.com/142.json" type="application/json+chapters"/>
              <podcast:transcript url="https://example.com/142.html" type="text/html"/>
              <podcast:transcript url="https://example.com/142.vtt" type="text/vtt" language="en"/>
              <podcast:transcript url="https://example.com/142.pdf" type="application/pdf"/>
            </item>
            <item>
              <title>Mapping the old post roads</title>
              <pubDate>Thu, 4 Dec 2025 09:30 EST</pubDate>
              <enclosure url="https://cdn.example.com/141.mp3" type="audio/mpeg"/>
              <itunes:duration>2820</itunes:duration>
              <psc:chapters version="1.2">
                <psc:chapter start="00:12:00" title="The roads"/>
                <psc:chapter start="00:00:00" title="Intro" href="https://example.com"/>
              </psc:chapters>
            </item>
            <item>
              <title>A post with no audio</title>
              <guid>no-audio</guid>
            </item>
          </channel>
        </rss>
    """.trimIndent()

    @Test fun readsTheChannel() {
        val f = parse(feed)
        assertEquals("Paper Trail", f.title)
        assertEquals("June Ashby", f.author)
        assertEquals("<p>Forgotten diaries &amp; letters.</p>", f.description)
        assertEquals("https://example.com/art.jpg", f.imageUrl)
        assertEquals(listOf("History", "Society & Culture"), f.categories)
    }

    @Test fun readsEpisodesAndSkipsOnesWithoutAudio() {
        val (first, second) = parse(feed).episodes.also { assertEquals(2, it.size) }
        assertEquals("pt-142", first.guid)
        assertEquals("<p>Long notes</p>", first.description)
        assertEquals(ZonedDateTime.parse("2026-12-17T10:00:00Z").toInstant().toEpochMilli(), first.publishedAt)
        assertEquals(3_735_000L, first.durationMs)
        assertEquals(45_000_000L, first.audioBytes)
        assertEquals(142, first.number)
        assertEquals(3, first.season)
        assertEquals("full", first.type)
        assertEquals("https://example.com/142.json", first.chaptersUrl)

        // No guid: the audio URL stands in.
        assertEquals("https://cdn.example.com/141.mp3", second.guid)
        assertEquals(ZonedDateTime.parse("2025-12-04T09:30:00-05:00").toInstant().toEpochMilli(), second.publishedAt)
        assertEquals(2_820_000L, second.durationMs)
        assertEquals(listOf("Intro", "The roads"), second.chapters.map { it.title })
        assertEquals(720_000L, second.chapters[1].startMs)
    }

    @Test fun readsThePodcastNamespaceByItsOtherAddress() {
        val other = feed.replace("https://podcastindex.org/namespace/1.0", "https://github.com/Podcastindex-org/podcast-namespace/blob/main/docs/1.0.md")
        val first = parse(other).episodes.first()
        assertEquals("https://example.com/142.json", first.chaptersUrl)
        assertEquals("https://example.com/142.vtt", first.transcriptUrl)
    }

    @Test fun keepsTheBestTranscript() {
        val (first, second) = parse(feed).episodes
        assertEquals("https://example.com/142.vtt", first.transcriptUrl)
        assertEquals("text/vtt", first.transcriptType)
        assertNull(second.transcriptUrl)
    }

    @Test fun rejectsANonFeed() {
        assertThrows(FeedException::class.java) { parse("<html><body>Not here</body></html>") }
        assertThrows(FeedException::class.java) { parse("not xml at all") }
    }

    @Test fun readsDatesLeniently() {
        val expected = ZonedDateTime.parse("2026-03-05T14:07:00Z").toInstant().toEpochMilli()
        assertEquals(expected, FeedParser.parseDate("Thu, 05 Mar 2026 14:07:00 +0000"))
        assertEquals(expected, FeedParser.parseDate("Thu, 5 Mar 2026 14:07:00 GMT"))
        assertEquals(expected, FeedParser.parseDate("thu, 5 mar 2026 14:07 UT"))
        assertEquals(expected, FeedParser.parseDate("5 Mar 2026 14:07:00 +0000"))
        assertEquals(expected, FeedParser.parseDate("Thurs, 05 Mar 2026 14:07:00 +0000")) // bad weekday
        assertEquals(expected, FeedParser.parseDate("2026-03-05T14:07:00Z"))
        assertEquals(expected, FeedParser.parseDate("Thu, 05 Mar 2026 06:07:00 PST"))
        assertNull(FeedParser.parseDate("sometime soon"))
    }

    @Test fun readsDurations() {
        assertEquals(3_735_000L, FeedParser.parseDuration("1:02:15"))
        assertEquals(3_735_000L, FeedParser.parseDuration("62:15"))
        assertEquals(3_735_000L, FeedParser.parseDuration("3735"))
        assertEquals(3_735_500L, FeedParser.parseDuration("3735.5"))
        assertNull(FeedParser.parseDuration("0"))
        assertNull(FeedParser.parseDuration("about an hour"))
    }

    @Test fun readsVideoAlternateEnclosuresAndVideoOnlyFeeds() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"
                xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"
                xmlns:podcast="https://podcastindex.org/namespace/1.0"
                xmlns:media="http://search.yahoo.com/mrss/">
              <channel>
                <title>Primary Technology</title>
                <item>
                  <title>HLS video episode</title>
                  <guid>pt-162</guid>
                  <enclosure url="https://media.example.com/162.mp3" length="103223429" type="audio/mpeg"/>
                  <podcast:alternateEnclosure type="video/mp4" height="720" bitrate="1500000" title="720p Video">
                    <podcast:source uri="https://media.example.com/162-720p.mp4"/>
                  </podcast:alternateEnclosure>
                  <podcast:alternateEnclosure type="application/x-mpegURL" length="0" bitrate="3670003" height="1080" title="HD Video Stream" rel="alternate">
                    <podcast:source uri="https://media.example.com/162.m3u8"/>
                  </podcast:alternateEnclosure>
                  <itunes:image href="https://img.example.com/ep162.jpg"/>
                </item>
                <item>
                  <title>Video-only episode</title>
                  <guid>vid-1</guid>
                  <enclosure url="https://media.example.com/only.mp4" type="video/mp4"/>
                  <media:thumbnail url="https://img.example.com/thumb.jpg"/>
                </item>
              </channel>
            </rss>
        """.trimIndent()
        val episodes = parse(xml).episodes
        assertEquals(2, episodes.size)

        val hls = episodes[0]
        assertEquals("https://media.example.com/162.mp3", hls.audioUrl)
        assertEquals("https://media.example.com/162.m3u8", hls.videoUrl)
        assertEquals("application/x-mpegURL", hls.videoType)
        assertEquals("https://img.example.com/ep162.jpg", hls.imageUrl)

        val videoOnly = episodes[1]
        assertEquals("https://media.example.com/only.mp4", videoOnly.audioUrl)
        assertEquals("https://media.example.com/only.mp4", videoOnly.videoUrl)
        assertEquals("video/mp4", videoOnly.videoType)
        assertEquals("https://img.example.com/thumb.jpg", videoOnly.imageUrl)
    }

    @Test fun doesNotClassifyAudioHlsAsVideo() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"
                xmlns:podcast="https://podcastindex.org/namespace/1.0"
                xmlns:media="http://search.yahoo.com/mrss/">
              <channel>
                <title>Audio HLS Show</title>
                <item>
                  <title>Audio HLS enclosure</title>
                  <guid>hls-audio-1</guid>
                  <enclosure url="https://media.example.com/audio.m3u8" type="audio/mpegurl"/>
                </item>
                <item>
                  <title>Media RSS audio HLS</title>
                  <guid>hls-audio-2</guid>
                  <media:content url="https://media.example.com/audio2.m3u8" medium="audio" type="application/x-mpegURL"/>
                </item>
                <item>
                  <title>Alternate audio HLS</title>
                  <guid>hls-audio-3</guid>
                  <enclosure url="https://media.example.com/ep3.mp3" type="audio/mpeg"/>
                  <podcast:alternateEnclosure type="audio/mpegurl" title="HLS Audio">
                    <podcast:source uri="https://media.example.com/ep3-audio.m3u8"/>
                  </podcast:alternateEnclosure>
                </item>
              </channel>
            </rss>
        """.trimIndent()
        val episodes = parse(xml).episodes
        assertEquals(3, episodes.size)
        episodes.forEach { assertNull(it.videoUrl) }
    }

    @Test fun readsHttpPodcastNamespaceAndMediaGroup() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"
                xmlns:podcast="http://podcastindex.org/namespace/1.0"
                xmlns:media="http://search.yahoo.com/mrss/">
              <channel>
                <title>Media Group Show</title>
                <item>
                  <title>Grouped episode</title>
                  <guid>mg-1</guid>
                  <enclosure url="https://media.example.com/ep1.mp3" type="audio/mpeg"/>
                  <podcast:transcript url="https://media.example.com/ep1.vtt" type="text/vtt"/>
                  <podcast:chapters url="https://media.example.com/ep1.json" type="application/json+chapters"/>
                  <media:group>
                    <media:content url="https://media.example.com/ep1-1080p.mp4" medium="video" type="video/mp4" height="1080"/>
                    <media:thumbnail url="https://img.example.com/mg-thumb.jpg"/>
                  </media:group>
                </item>
              </channel>
            </rss>
        """.trimIndent()
        val ep = parse(xml).episodes.single()
        assertEquals("https://media.example.com/ep1.vtt", ep.transcriptUrl)
        assertEquals("https://media.example.com/ep1.json", ep.chaptersUrl)
        assertEquals("https://media.example.com/ep1-1080p.mp4", ep.videoUrl)
        assertEquals("https://img.example.com/mg-thumb.jpg", ep.imageUrl)
    }

    private fun episode(item: String, title: String = "A") = parse(
        """<rss version="2.0"><channel><title>T</title><item><title>$title</title>$item</item></channel></rss>""",
    ).episodes.single()

    private val mp3 = """<enclosure url="https://example.com/e.mp3" type="audio/mpeg"/>"""

    @Test fun `HTML's named codes don't make a feed unreadable`() {
        val e = episode("<description>one&nbsp;two &amp; three&hellip; &frac12;</description>$mp3", title = "Caf&eacute; &lt;live&gt;")
        assertEquals("Caf\u00e9 <live>", e.title)
        assertEquals("one\u00a0two & three\u2026 \u00bd", e.description)
        // Attributes too, and accented letters written out are left alone.
        assertEquals("https://example.com/\u00e9.jpg", episode("""<enclosure url="https://example.com/a.mp3" type="audio/mpeg"/><media:thumbnail xmlns:media="http://search.yahoo.com/mrss/" url="https://example.com/&eacute;.jpg"/>""", title = "\u00e9").imageUrl)
    }

    @Test fun `codes inside CDATA are left as text`() {
        assertEquals("<p>a&nbsp;b ]] &eacute;</p>", episode("<description><![CDATA[<p>a&nbsp;b ]] &eacute;</p>]]></description>$mp3").description)
        // And it's over where it ends.
        assertEquals("a\u00a0b", episode("<description><![CDATA[x]]]></description><link>a&nbsp;b</link>$mp3").link)
    }

    @Test fun `a picture or document before the audio isn't taken for it`() {
        fun of(vararg enclosures: Pair<String, String?>) = episode(
            enclosures.joinToString("") { (file, type) -> """<enclosure url="https://example.com/$file"${type?.let { " type=\"$it\"" }.orEmpty()}/>""" },
        ).audioUrl.substringAfterLast('/')
        assertEquals("e.mp3", of("cover.jpg" to "image/jpeg", "e.mp3" to "audio/mpeg"))
        assertEquals("e.mp3", of("cover.jpg" to null, "e.mp3" to null))
        assertEquals("e.mp3", of("notes.pdf" to "application/pdf", "e.mp3?x=1" to "application/octet-stream").substringBefore('?'))
        // One that might be audio gives way to one that says so, but will do alone.
        assertEquals("e.mp3", of("listen" to null, "e.mp3" to "audio/mpeg"))
        assertEquals("listen", of("listen" to null))
        assertEquals("first.mp3", of("first.mp3" to "audio/mpeg", "second.mp3" to "audio/mpeg"))
        assertEquals(0, parse("""<rss version="2.0"><channel><title>T</title><item><title>A</title><enclosure url="https://example.com/a.png" type="image/png"/></item></channel></rss>""").episodes.size)
    }
}
