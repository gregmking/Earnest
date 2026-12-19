package com.gregmking.earnest.data.feed

import com.gregmking.earnest.data.transcript.TranscriptFormats
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.util.Locale

/** The podcast feed could not be read as RSS. */
class FeedException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Reads a podcast's RSS feed: the channel, its items with audio enclosures, and the iTunes,
 * Podcasting 2.0 and Podlove extensions that podcast apps rely on. Items without audio are
 * skipped. Real feeds are often sloppy, so dates, durations and numbers are read leniently and a
 * bad value is dropped rather than failing the feed.
 */
object FeedParser {
    private const val ITUNES = "http://www.itunes.com/dtds/podcast-1.0.dtd"
    // The podcast namespace goes by two addresses, and feeds use both.
    private val PODCAST = setOf(
        "https://podcastindex.org/namespace/1.0",
        "https://github.com/Podcastindex-org/podcast-namespace/blob/main/docs/1.0.md",
    )
    private const val CONTENT = "http://purl.org/rss/1.0/modules/content/"
    private const val PSC = "http://podlove.org/simple-chapters"
    private const val MEDIA = "http://search.yahoo.com/mrss/"

    /** [parser] is Android's own (Xml.newPullParser()) in the app, and kXML in tests. */
    fun parse(input: InputStream, parser: XmlPullParser, encoding: String? = null): Feed {
        try {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            parser.setInput(input, encoding)
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.START_TAG && parser.name == "channel") return readChannel(parser)
            }
        } catch (e: FeedException) {
            throw e
        } catch (e: Exception) {
            throw FeedException("Not a readable feed", e)
        }
        throw FeedException("Not a podcast feed: no RSS channel")
    }

    private fun readChannel(p: XmlPullParser): Feed {
        var title: String? = null
        var author: String? = null
        var description: String? = null
        var summary: String? = null
        var itunesImage: String? = null
        var rssImage: String? = null
        var link: String? = null
        var newFeedUrl: String? = null
        val categories = mutableListOf<String>()
        val episodes = mutableListOf<FeedEpisode>()
        val depth = p.depth
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.END_TAG && p.depth == depth) break
            if (p.eventType != XmlPullParser.START_TAG) continue
            val ns = p.namespace.orEmpty()
            when {
                ns.isEmpty() && p.name == "item" -> readItem(p)?.let(episodes::add)
                ns.isEmpty() && p.name == "title" -> title = text(p)
                ns.isEmpty() && p.name == "description" -> description = text(p)
                ns.isEmpty() && p.name == "link" -> link = text(p)
                ns.isEmpty() && p.name == "image" -> rssImage = readRssImage(p)
                ns == ITUNES && p.name == "author" -> author = text(p)
                ns == ITUNES && p.name == "summary" -> summary = text(p)
                ns == ITUNES && p.name == "image" -> { itunesImage = p.attr("href") ?: itunesImage; skip(p) }
                ns == ITUNES && p.name == "new-feed-url" -> newFeedUrl = text(p)
                // Top-level categories only; a nested one is a subcategory of the one around it.
                ns == ITUNES && p.name == "category" && p.depth == depth + 1 -> {
                    p.attr("text")?.let { if (it !in categories) categories += it }
                }
                else -> if (!(ns == ITUNES && p.name == "category")) skip(p)
            }
        }
        return Feed(
            title = title?.takeIf { it.isNotBlank() } ?: throw FeedException("Feed has no title"),
            author = author.orBlankNull(),
            description = (description.orBlankNull() ?: summary.orBlankNull()),
            imageUrl = (itunesImage ?: rssImage).orBlankNull(),
            link = link.orBlankNull(),
            categories = categories,
            newFeedUrl = newFeedUrl.orBlankNull(),
            episodes = episodes,
        )
    }

    private fun readItem(p: XmlPullParser): FeedEpisode? {
        var guid: String? = null
        var title: String? = null
        var description: String? = null
        var encoded: String? = null
        var summary: String? = null
        var pubDate: String? = null
        var duration: String? = null
        var audioUrl: String? = null
        var audioType: String? = null
        var audioBytes: Long? = null
        var image: String? = null
        var link: String? = null
        var season: Int? = null
        var number: Int? = null
        var type: String? = null
        var chaptersUrl: String? = null
        var chapters: List<FeedChapter> = emptyList()
        var transcript: Pair<String, String?>? = null
        val depth = p.depth
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.END_TAG && p.depth == depth) break
            if (p.eventType != XmlPullParser.START_TAG) continue
            val ns = p.namespace.orEmpty()
            when {
                ns.isEmpty() && p.name == "guid" -> guid = text(p)
                ns.isEmpty() && p.name == "title" -> title = text(p)
                ns.isEmpty() && p.name == "description" -> description = text(p)
                ns.isEmpty() && p.name == "pubDate" -> pubDate = text(p)
                ns.isEmpty() && p.name == "link" -> link = text(p)
                // The first audio enclosure wins; some feeds add a video or a transcript after it.
                ns.isEmpty() && p.name == "enclosure" -> {
                    val url = p.attr("url")
                    val mime = p.attr("type")
                    if (audioUrl == null && url != null && (mime == null || !mime.startsWith("video") && !mime.startsWith("text"))) {
                        audioUrl = url
                        audioType = mime
                        audioBytes = p.attr("length")?.toLongOrNull()?.takeIf { it > 0 }
                    }
                    skip(p)
                }
                ns == CONTENT && p.name == "encoded" -> encoded = text(p)
                ns == ITUNES && p.name == "summary" -> summary = text(p)
                ns == ITUNES && p.name == "title" -> title = title ?: text(p)
                ns == ITUNES && p.name == "duration" -> duration = text(p)
                ns == ITUNES && p.name == "image" -> { image = p.attr("href") ?: image; skip(p) }
                ns == ITUNES && p.name == "season" -> season = text(p).trim().toIntOrNull()
                ns == ITUNES && p.name == "episode" -> number = text(p).trim().toIntOrNull()
                ns == ITUNES && p.name == "episodeType" -> type = text(p).trim().lowercase(Locale.ROOT)
                ns in PODCAST && p.name == "chapters" -> { chaptersUrl = p.attr("url"); skip(p) }
                // An episode may offer several: keep the one that reads best (timed, with speakers).
                ns in PODCAST && p.name == "transcript" -> {
                    val url = p.attr("url").orBlankNull()
                    val mime = p.attr("type")
                    val rank = TranscriptFormats.rank(mime)
                    if (url != null && rank != null && (transcript == null || rank < TranscriptFormats.rank(transcript.second)!!)) {
                        transcript = url to TranscriptFormats.normalize(mime)
                    }
                    skip(p)
                }
                ns == PSC && p.name == "chapters" -> chapters = readPodloveChapters(p)
                // Some feeds put the audio only in Media RSS.
                ns == MEDIA && p.name == "content" -> {
                    val url = p.attr("url")
                    val mime = p.attr("type")
                    if (audioUrl == null && url != null && mime?.startsWith("audio") == true) {
                        audioUrl = url
                        audioType = mime
                    }
                    skip(p)
                }
                else -> skip(p)
            }
        }
        val audio = audioUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val name = title?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return FeedEpisode(
            guid = guid?.trim()?.takeIf { it.isNotEmpty() } ?: audio,
            title = name,
            // content:encoded is usually the richest; descriptions are often a shortened copy.
            description = encoded.orBlankNull() ?: description.orBlankNull() ?: summary.orBlankNull(),
            publishedAt = pubDate?.let(::parseDate) ?: 0L,
            durationMs = duration?.let(::parseDuration),
            audioUrl = audio,
            audioType = audioType,
            audioBytes = audioBytes,
            imageUrl = image.orBlankNull(),
            link = link.orBlankNull(),
            season = season,
            number = number,
            type = type,
            chaptersUrl = chaptersUrl.orBlankNull(),
            chapters = chapters,
            transcriptUrl = transcript?.first,
            transcriptType = transcript?.second,
        )
    }

    private fun readRssImage(p: XmlPullParser): String? {
        var url: String? = null
        val depth = p.depth
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.END_TAG && p.depth == depth) break
            if (p.eventType == XmlPullParser.START_TAG) {
                if (p.name == "url") url = text(p) else skip(p)
            }
        }
        return url
    }

    private fun readPodloveChapters(p: XmlPullParser): List<FeedChapter> {
        val chapters = mutableListOf<FeedChapter>()
        val depth = p.depth
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.END_TAG && p.depth == depth) break
            if (p.eventType != XmlPullParser.START_TAG) continue
            if (p.name == "chapter") {
                val start = p.attr("start")?.let(::parseClock)
                val title = p.attr("title")
                if (start != null && !title.isNullOrBlank()) {
                    chapters += FeedChapter(start, title.trim(), p.attr("href").orBlankNull(), p.attr("image").orBlankNull())
                }
            }
            skip(p)
        }
        return chapters.sortedBy { it.startMs }
    }

    /** The text inside the current element, CDATA included, leaving the parser on its end tag. */
    private fun text(p: XmlPullParser): String {
        val out = StringBuilder()
        val depth = p.depth
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF -> p.text?.let(out::append)
                XmlPullParser.END_TAG -> if (p.depth == depth) break
            }
        }
        return out.toString().trim()
    }

    /** Skips the current element and everything inside it. */
    private fun skip(p: XmlPullParser) {
        if (p.eventType != XmlPullParser.START_TAG) return
        var level = 1
        while (level > 0) {
            when (p.next()) {
                XmlPullParser.START_TAG -> level++
                XmlPullParser.END_TAG -> level--
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    private fun XmlPullParser.attr(name: String): String? = getAttributeValue(null, name)?.trim()?.takeIf { it.isNotEmpty() }

    private fun String?.orBlankNull(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

    // RFC 822 dates as feeds actually write them: with or without the weekday or seconds, with
    // one-digit days, and with named zones (GMT, EST, PDT) or numeric offsets.
    private val rfc822: List<DateTimeFormatter> = listOf(
        "EEE, d MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm:ss z", "EEE, d MMM yyyy HH:mm Z", "EEE, d MMM yyyy HH:mm z",
        "d MMM yyyy HH:mm:ss Z", "d MMM yyyy HH:mm:ss z", "EEE, d MMM yy HH:mm:ss Z", "EEE, d MMM yy HH:mm:ss z",
    ).map {
        DateTimeFormatterBuilder().parseCaseInsensitive().parseLenient().appendPattern(it).toFormatter(Locale.ENGLISH)
    }

    private val usZones = mapOf(
        "EST" to "-0500", "EDT" to "-0400", "CST" to "-0600", "CDT" to "-0500",
        "MST" to "-0700", "MDT" to "-0600", "PST" to "-0800", "PDT" to "-0700",
        "UT" to "+0000", "UTC" to "+0000", "GMT" to "+0000", "Z" to "+0000",
    )

    /** An RSS (or ISO 8601) date in epoch milliseconds, or null when it can't be read. */
    fun parseDate(raw: String): Long? {
        val s = raw.trim().replace(Regex("\\s+"), " ")
        if (s.isEmpty()) return null
        // Named US zones read the same in every locale; java.time's own names vary by JDK.
        val normalized = Regex("\\s([A-Za-z]{1,3})$").find(s)?.let { m ->
            usZones[m.groupValues[1].uppercase(Locale.ROOT)]?.let { s.substring(0, m.range.first) + " " + it }
        } ?: s
        for (f in rfc822) {
            try {
                return ZonedDateTime.parse(normalized, f).toInstant().toEpochMilli()
            } catch (_: DateTimeParseException) {}
        }
        try { return OffsetDateTime.parse(s).toInstant().toEpochMilli() } catch (_: DateTimeParseException) {}
        try { return LocalDateTime.parse(s).toInstant(ZoneOffset.UTC).toEpochMilli() } catch (_: DateTimeParseException) {}
        try { return LocalDate.parse(s).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() } catch (_: DateTimeParseException) {}
        // Without its weekday, in case the weekday is wrong or misspelled ("Thurs").
        val comma = normalized.indexOf(',')
        if (comma in 1..9) {
            val rest = normalized.substring(comma + 1).trim()
            for (f in rfc822) {
                try { return ZonedDateTime.parse(rest, f).toInstant().toEpochMilli() } catch (_: DateTimeParseException) {}
            }
        }
        return null
    }

    /** "1:02:15", "62:15", "3735" (seconds) or "3735.5", in milliseconds; null when unreadable or zero. */
    fun parseDuration(raw: String): Long? = parseClock(raw)?.takeIf { it > 0 }

    /** A clock time or a count of seconds in milliseconds, zero included. */
    private fun parseClock(raw: String): Long? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        val parts = s.split(':')
        if (parts.size > 3) return null
        var seconds = 0.0
        for (part in parts) {
            val v = part.trim().toDoubleOrNull() ?: return null
            if (v < 0) return null
            seconds = seconds * 60 + v
        }
        return (seconds * 1000).toLong()
    }
}
