package com.gregmking.earnest.data.feed

/** A podcast feed as read from its RSS, before it's stored. */
data class Feed(
    val title: String,
    val author: String?,
    val description: String?,
    val imageUrl: String?,
    val link: String?,
    val categories: List<String>,
    /** Where the publisher says the feed has moved (itunes:new-feed-url), if anywhere. */
    val newFeedUrl: String?,
    val episodes: List<FeedEpisode>,
    val serial: Boolean = false,
)

data class FeedEpisode(
    /** The publisher's id for the episode; falls back to the audio URL, then the title. */
    val guid: String,
    val title: String,
    /** Show notes, usually HTML. */
    val description: String?,
    /** Publish time, in epoch milliseconds; 0 when the feed doesn't say. */
    val publishedAt: Long,
    val durationMs: Long?,
    val audioUrl: String,
    val audioType: String?,
    val audioBytes: Long?,
    val imageUrl: String?,
    val link: String?,
    val season: Int?,
    val number: Int?,
    /** "full", "trailer" or "bonus" (itunes:episodeType). */
    val type: String?,
    /** A Podcasting 2.0 JSON chapters file, fetched when the episode is opened. */
    val chaptersUrl: String?,
    /** Chapters written into the feed itself (Podlove Simple Chapters). */
    val chapters: List<FeedChapter>,
    /** The show's own transcript (Podcasting 2.0), the best of those offered; read when opened. */
    val transcriptUrl: String? = null,
    val transcriptType: String? = null,
    /** An optional video stream (podcast:alternateEnclosure, video enclosure or Media RSS). */
    val videoUrl: String? = null,
    val videoType: String? = null,
)

data class FeedChapter(
    val startMs: Long,
    val title: String,
    val url: String? = null,
    val imageUrl: String? = null,
    /** False for artwork-only markers (Podcasting 2.0 toc = false), hidden from the chapters list. */
    val toc: Boolean = true,
)
