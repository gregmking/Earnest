package com.gregmking.earnest.data.opml

import org.xmlpull.v1.XmlPullParser
import java.io.InputStream

/** One show in an OPML file. */
data class OpmlFeed(val url: String, val title: String?)

/** The file isn't OPML Earnest can read. */
class OpmlException(cause: Throwable? = null) : Exception("Not an OPML file", cause)

/**
 * OPML, the file podcast apps use to move subscriptions between them. Reading takes every
 * outline with a feed address, however the other app nested them in folders.
 */
object Opml {
    fun parse(input: InputStream, parser: XmlPullParser): List<OpmlFeed> {
        val feeds = mutableListOf<OpmlFeed>()
        var sawOpml = false
        try {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(input, null)
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG) continue
                when (parser.name.lowercase()) {
                    "opml" -> sawOpml = true
                    "outline" -> {
                        val url = attr(parser, "xmlUrl") ?: attr(parser, "xmlurl") ?: attr(parser, "url")?.takeIf { attr(parser, "type") == "rss" }
                        if (url != null) feeds += OpmlFeed(url, attr(parser, "title") ?: attr(parser, "text"))
                    }
                }
            }
        } catch (e: Exception) {
            throw OpmlException(e)
        }
        if (!sawOpml) throw OpmlException()
        return feeds.distinctBy { it.url }
    }

    /** An OPML 2.0 file listing [feeds], as other podcast apps expect it. */
    fun write(feeds: List<OpmlFeed>, created: String): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<opml version=\"2.0\">\n")
        append("  <head>\n    <title>Earnest subscriptions</title>\n    <dateCreated>").append(escape(created)).append("</dateCreated>\n  </head>\n")
        append("  <body>\n")
        for (feed in feeds) {
            val title = escape(feed.title ?: feed.url)
            append("    <outline type=\"rss\" text=\"").append(title).append("\" title=\"").append(title)
                .append("\" xmlUrl=\"").append(escape(feed.url)).append("\"/>\n")
        }
        append("  </body>\n</opml>\n")
    }

    private fun attr(p: XmlPullParser, name: String): String? =
        p.getAttributeValue(null, name)?.trim()?.takeIf { it.isNotEmpty() }

    private fun escape(s: String) = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")
        // Characters XML 1.0 doesn't allow at all.
        .filter { it == '\t' || it == '\n' || it == '\r' || it >= ' ' }
}
