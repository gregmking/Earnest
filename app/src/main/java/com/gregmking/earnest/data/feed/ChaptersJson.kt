package com.gregmking.earnest.data.feed

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Podcasting 2.0 JSON chapters (podcast:chapters): a list of start times and titles. Chapters
 * marked toc = false are for artwork changes, not navigation, and are left out.
 */
object ChaptersJson {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }

    fun parse(body: String): List<FeedChapter> =
        json.decodeFromString<File>(body).chapters
            .filter { it.toc != false && !it.title.isNullOrBlank() && it.startTime >= 0 }
            .map { FeedChapter((it.startTime * 1000).toLong(), it.title!!.trim(), it.url?.takeIf(String::isNotBlank), it.img?.takeIf(String::isNotBlank)) }
            .sortedBy { it.startMs }

    @Serializable
    private class File(val chapters: List<Chapter> = emptyList())

    @Serializable
    private class Chapter(
        val startTime: Double = -1.0,
        val title: String? = null,
        val url: String? = null,
        val img: String? = null,
        val toc: Boolean? = null,
    )
}
