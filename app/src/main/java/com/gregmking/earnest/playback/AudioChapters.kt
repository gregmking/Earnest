package com.gregmking.earnest.playback

import androidx.media3.common.Metadata
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.Chapter
import androidx.media3.extractor.metadata.id3.ChapterFrame
import androidx.media3.extractor.metadata.id3.UrlLinkFrame
import com.gregmking.earnest.data.feed.FeedChapter

/** Chapters written into an episode's audio file (ID3 CHAP frames in an MP3, or a container's own chapters). */
@androidx.annotation.OptIn(UnstableApi::class)
object AudioChapters {
    fun from(tracks: Tracks): List<FeedChapter> = buildList {
        for (group in tracks.groups) for (i in 0 until group.length) group.getTrackFormat(i).metadata?.let { addAll(from(it)) }
    }.distinctBy { it.startMs }.sortedBy { it.startMs }

    fun from(metadata: Metadata): List<FeedChapter> = (0 until metadata.length()).mapNotNull { i ->
        val chapter = metadata.get(i) as? Chapter ?: return@mapNotNull null
        if (chapter.isHidden) return@mapNotNull null
        val title = chapter.title?.value?.trim().orEmpty()
        if (title.isEmpty() || chapter.startTimeMs < 0) return@mapNotNull null
        val url = (chapter as? ChapterFrame)?.let { frame ->
            (0 until frame.subFrameCount).firstNotNullOfOrNull { (frame.getSubFrame(it) as? UrlLinkFrame)?.url?.takeIf(String::isNotBlank) }
        }
        FeedChapter(chapter.startTimeMs, title, url, null)
    }
}
