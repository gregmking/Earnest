package com.gregmking.earnest.data.feed

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Podcasting 2.0 JSON chapters (podcast:chapters): a list of start times, titles and optional
 * artwork. Chapters marked toc = false are kept when they carry artwork, so Now Playing's cover
 * still updates with them without cluttering the chapters list.
 */
object ChaptersJson {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }

    fun parse(body: String): List<FeedChapter> =
        json.decodeFromString<File>(body).chapters
            .filter { chapter ->
                chapter.startTime >= 0 && (
                    (chapter.toc != false && !chapter.title.isNullOrBlank()) ||
                        !chapter.img.isNullOrBlank()
                    )
            }
            .map { chapter ->
                val navigable = chapter.toc != false && !chapter.title.isNullOrBlank()
                FeedChapter(
                    startMs = (chapter.startTime * 1000).toLong(),
                    title = chapter.title?.trim().orEmpty(),
                    url = chapter.url?.takeIf(String::isNotBlank),
                    imageUrl = chapter.img?.takeIf(String::isNotBlank),
                    toc = navigable,
                )
            }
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
