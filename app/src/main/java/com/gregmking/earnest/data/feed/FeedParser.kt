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
    // The podcast namespace goes by a few addresses, and feeds use all of them.
    private val PODCAST = setOf(
        "https://podcastindex.org/namespace/1.0",
        "http://podcastindex.org/namespace/1.0",
        "https://github.com/Podcastindex-org/podcast-namespace/blob/main/docs/1.0.md",
    )
    private const val CONTENT = "http://purl.org/rss/1.0/modules/content/"
    private const val PSC = "http://podlove.org/simple-chapters"
    private const val MEDIA = "http://search.yahoo.com/mrss/"

    /** [parser] is Android's own (Xml.newPullParser()) in the app, and kXML in tests. */
    fun parse(input: InputStream, parser: XmlPullParser, encoding: String? = null): Feed {
        try {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            parser.setInput(HtmlCodes(input), encoding)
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
        var fallbackImage: String? = null
        var link: String? = null
        var newFeedUrl: String? = null
        var serial = false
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
                ns == ITUNES && p.name == "type" -> serial = text(p).equals("serial", ignoreCase = true)
                ns == ITUNES && p.name == "author" -> author = text(p)
                ns == ITUNES && p.name == "summary" -> summary = text(p)
                ns == ITUNES && p.name == "image" -> { itunesImage = p.attr("href") ?: itunesImage; skip(p) }
                ns == ITUNES && p.name == "new-feed-url" -> newFeedUrl = text(p)
                ns == MEDIA && p.name == "thumbnail" -> { fallbackImage = fallbackImage ?: p.attr("url"); skip(p) }
                ns in PODCAST && p.name == "images" -> { fallbackImage = fallbackImage ?: bestSrcsetImage(p.attr("srcset")); skip(p) }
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
            imageUrl = (itunesImage ?: rssImage ?: fallbackImage).orBlankNull(),
            link = link.orBlankNull(),
            categories = categories,
            serial = serial,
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
        var audioSure = false
        var video: VideoCandidate? = null
        var itunesImage: String? = null
        var fallbackImage: String? = null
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
                ns.isEmpty() && p.name == "image" -> fallbackImage = fallbackImage ?: readRssImage(p)
                // The first enclosure that says it's audio wins, or else the first that could be; video
                // enclosures are captured too.
                ns.isEmpty() && p.name == "enclosure" -> {
                    val url = p.attr("url")
                    val mime = p.attr("type")
                    if (url != null) {
                        when {
                            isVideoMime(mime) || (!isAudioMime(mime) && isHlsMime(mime, url)) -> {
                                video = pickVideo(video, VideoCandidate(url, mime, isHls = isHlsMime(mime, url), height = 0, bitrate = 0))
                            }
                            !audioSure && (isAudio(mime, url) || (audioUrl == null && couldBeAudio(mime, url))) -> {
                                audioSure = isAudio(mime, url)
                                audioUrl = url
                                audioType = mime
                                audioBytes = p.attr("length")?.toLongOrNull()?.takeIf { it > 0 }
                            }
                        }
                    }
                    skip(p)
                }
                ns == CONTENT && p.name == "encoded" -> encoded = text(p)
                ns == ITUNES && p.name == "summary" -> summary = text(p)
                ns == ITUNES && p.name == "title" -> title = title ?: text(p)
                ns == ITUNES && p.name == "duration" -> duration = text(p)
                ns == ITUNES && p.name == "image" -> { itunesImage = p.attr("href") ?: itunesImage; skip(p) }
                ns == ITUNES && p.name == "season" -> season = text(p).trim().toIntOrNull()
                ns == ITUNES && p.name == "episode" -> number = text(p).trim().toIntOrNull()
                ns == ITUNES && p.name == "episodeType" -> type = text(p).trim().lowercase(Locale.ROOT)
                ns in PODCAST && p.name == "chapters" -> { chaptersUrl = p.attr("url"); skip(p) }
                ns in PODCAST && p.name == "images" -> { fallbackImage = fallbackImage ?: bestSrcsetImage(p.attr("srcset")); skip(p) }
                // Podcasting 2.0 alternate enclosures (e.g. Transistor / Apple Podcasts HLS video or MP4 video).
                ns in PODCAST && p.name == "alternateEnclosure" -> {
                    val alt = readAlternateEnclosure(p)
                    if (alt != null) {
                        if (alt.isVideo) {
                            video = pickVideo(video, VideoCandidate(alt.url, alt.mime, isHls = alt.isHls, height = alt.height, bitrate = alt.bitrate))
                        } else if (audioUrl == null && alt.isAudio) {
                            audioUrl = alt.url
                            audioType = alt.mime
                            audioBytes = alt.length
                        }
                    }
                }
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
                ns == MEDIA && p.name == "thumbnail" -> { fallbackImage = fallbackImage ?: p.attr("url"); skip(p) }
                // Some feeds put audio, video, or episode artwork in Media RSS (top-level or inside media:group).
                ns == MEDIA && p.name == "content" -> {
                    val m = readMediaContent(p)
                    if (m.image != null) fallbackImage = fallbackImage ?: m.image
                    if (m.video != null) video = pickVideo(video, m.video)
                    if (audioUrl == null && m.audioUrl != null) {
                        audioUrl = m.audioUrl
                        audioType = m.audioType
                    }
                    skip(p)
                }
                ns == MEDIA && p.name == "group" -> {
                    val depthGroup = p.depth
                    while (p.next() != XmlPullParser.END_DOCUMENT) {
                        if (p.eventType == XmlPullParser.END_TAG && p.depth == depthGroup) break
                        if (p.eventType != XmlPullParser.START_TAG) continue
                        val gns = p.namespace.orEmpty()
                        when {
                            gns == MEDIA && p.name == "thumbnail" -> fallbackImage = fallbackImage ?: p.attr("url")
                            gns == MEDIA && p.name == "content" -> {
                                val m = readMediaContent(p)
                                if (m.image != null) fallbackImage = fallbackImage ?: m.image
                                if (m.video != null) video = pickVideo(video, m.video)
                                if (audioUrl == null && m.audioUrl != null) {
                                    audioUrl = m.audioUrl
                                    audioType = m.audioType
                                }
                            }
                        }
                        skip(p)
                    }
                }
                else -> skip(p)
            }
        }
        // Video-only feeds have no separate audio enclosure; play their stream as audio too.
        val audio = audioUrl?.trim()?.takeIf { it.isNotEmpty() } ?: video?.url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val resolvedAudioType = if (audioUrl != null) audioType else video?.mime
        val name = title?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return FeedEpisode(
            guid = guid?.trim()?.takeIf { it.isNotEmpty() } ?: audio,
            title = name,
            // content:encoded is usually the richest; descriptions are often a shortened copy.
            description = encoded.orBlankNull() ?: description.orBlankNull() ?: summary.orBlankNull(),
            publishedAt = pubDate?.let(::parseDate) ?: 0L,
            durationMs = duration?.let(::parseDuration),
            audioUrl = audio,
            audioType = resolvedAudioType,
            audioBytes = audioBytes,
            imageUrl = (itunesImage ?: fallbackImage).orBlankNull(),
            link = link.orBlankNull(),
            season = season,
            number = number,
            type = type,
            chaptersUrl = chaptersUrl.orBlankNull(),
            chapters = chapters,
            transcriptUrl = transcript?.first,
            transcriptType = transcript?.second,
            videoUrl = video?.url?.trim()?.takeIf { it.isNotEmpty() },
            videoType = video?.mime,
        )
    }

    private data class VideoCandidate(val url: String, val mime: String?, val isHls: Boolean, val height: Int, val bitrate: Long)

    private data class MediaContent(
        val image: String? = null,
        val video: VideoCandidate? = null,
        val audioUrl: String? = null,
        val audioType: String? = null,
    )

    private fun readMediaContent(p: XmlPullParser): MediaContent {
        val url = p.attr("url") ?: return MediaContent()
        val mime = p.attr("type")
        val medium = p.attr("medium")
        return when {
            medium.equals("image", ignoreCase = true) || mime?.startsWith("image/", ignoreCase = true) == true -> MediaContent(image = url)
            medium.equals("audio", ignoreCase = true) || isAudioMime(mime) -> MediaContent(audioUrl = url, audioType = mime)
            medium.equals("video", ignoreCase = true) || isVideoMime(mime) || isHlsMime(mime, url) -> {
                val h = p.attr("height")?.toIntOrNull() ?: 0
                val b = p.attr("bitrate")?.toLongOrNull() ?: 0L
                MediaContent(video = VideoCandidate(url, mime, isHls = isHlsMime(mime, url), height = h, bitrate = b))
            }
            else -> MediaContent()
        }
    }

    private data class AlternateEnclosure(
        val url: String,
        val mime: String?,
        val length: Long?,
        val height: Int,
        val bitrate: Long,
        val isHls: Boolean,
        val isVideo: Boolean,
        val isAudio: Boolean,
    )

    private fun readAlternateEnclosure(p: XmlPullParser): AlternateEnclosure? {
        val mime = p.attr("type")
        val length = p.attr("length")?.toLongOrNull()?.takeIf { it > 0 }
        val height = p.attr("height")?.toIntOrNull() ?: 0
        val bitrate = p.attr("bitrate")?.toLongOrNull() ?: 0L
        val title = p.attr("title").orEmpty()
        var url: String? = null
        val depth = p.depth
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.END_TAG && p.depth == depth) break
            if (p.eventType != XmlPullParser.START_TAG) continue
            val ns = p.namespace.orEmpty()
            if (ns in PODCAST && p.name == "source") {
                val uri = p.attr("uri")
                // Prefer standard HTTP(S) streams over torrent/ipfs sources.
                if (uri != null && (uri.startsWith("https://", ignoreCase = true) || uri.startsWith("http://", ignoreCase = true))) {
                    url = url ?: uri
                }
            }
            skip(p)
        }
        val chosen = url ?: return null
        val hls = isHlsMime(mime, chosen)
        val audioOnlyTitle = title.contains("audio", ignoreCase = true) && !title.contains("video", ignoreCase = true)
        val isAudio = isAudioMime(mime) || (hls && audioOnlyTitle && height == 0)
        val isVideo = !isAudio && (isVideoMime(mime) || (hls && (height > 0 || !audioOnlyTitle)))
        return AlternateEnclosure(chosen, mime, length, height, bitrate, hls, isVideo, isAudio)
    }

    /** Prefers adaptive HLS streams, then the highest resolution / bitrate progressive video. */
    private fun pickVideo(current: VideoCandidate?, next: VideoCandidate): VideoCandidate {
        if (current == null) return next
        if (next.isHls != current.isHls) return if (next.isHls) next else current
        if (next.height != current.height) return if (next.height > current.height) next else current
        if (next.bitrate != current.bitrate) return if (next.bitrate > current.bitrate) next else current
        return current
    }

    private fun isAudioMime(mime: String?): Boolean = mime?.startsWith("audio/", ignoreCase = true) == true

    /** Says it's audio, by its type or by its file name when the type is missing or wrong. */
    private fun isAudio(mime: String?, url: String): Boolean = isAudioMime(mime) || extension(url) in AUDIO_FILES

    /** Doesn't say it's something else: artwork, a transcript or a document. */
    private fun couldBeAudio(mime: String?, url: String): Boolean =
        extension(url) !in OTHER_FILES && OTHER_TYPES.none { mime?.trim()?.startsWith(it, ignoreCase = true) == true }

    private fun extension(url: String): String =
        url.substringBefore('?').substringBefore('#').substringAfterLast('/').substringAfterLast('.', "").lowercase(Locale.ROOT)

    private val AUDIO_FILES = setOf("mp3", "m4a", "m4b", "aac", "ogg", "oga", "opus", "flac", "wav")
    private val OTHER_FILES = setOf("jpg", "jpeg", "png", "gif", "webp", "svg", "pdf", "epub", "zip", "txt", "htm", "html", "srt", "vtt", "json")
    private val OTHER_TYPES = listOf("image/", "text", "application/pdf", "application/epub", "application/zip", "application/json", "application/srt")

    private fun isVideoMime(mime: String?): Boolean = mime?.startsWith("video/", ignoreCase = true) == true

    private fun isHlsMime(mime: String?, url: String): Boolean {
        val m = mime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
        if (m == "application/x-mpegurl" || m == "application/vnd.apple.mpegurl" || m == "audio/mpegurl") return true
        val path = url.substringBefore('?').substringBefore('#')
        return path.endsWith(".m3u8", ignoreCase = true)
    }

    /** Picks the widest image URL from a Podcasting 2.0 `srcset` attribute. */
    private fun bestSrcsetImage(srcset: String?): String? {
        if (srcset.isNullOrBlank()) return null
        return srcset.split(',').mapNotNull { entry ->
            val parts = entry.trim().split(Regex("\\s+"))
            val url = parts.firstOrNull()?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) } ?: return@mapNotNull null
            val width = parts.getOrNull(1)?.removeSuffix("w")?.toIntOrNull() ?: 0
            url to width
        }.maxByOrNull { it.second }?.first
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
