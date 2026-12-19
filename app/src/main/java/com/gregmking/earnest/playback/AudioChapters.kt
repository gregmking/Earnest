package com.gregmking.earnest.playback

import androidx.media3.common.Metadata
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.Chapter
import androidx.media3.extractor.metadata.id3.ApicFrame
import androidx.media3.extractor.metadata.id3.ChapterFrame
import androidx.media3.extractor.metadata.id3.UrlLinkFrame
import com.gregmking.earnest.data.feed.FeedChapter

/** Chapters written into an episode's audio file (ID3 CHAP frames in an MP3, or a container's own chapters). */
@androidx.annotation.OptIn(UnstableApi::class)
object AudioChapters {
    /** Fast in-memory check before dispatching IO work on track changes (such as HLS bitrate switches). */
    fun hasChapters(tracks: Tracks): Boolean {
        for (group in tracks.groups) {
            for (i in 0 until group.length) {
                val metadata = group.getTrackFormat(i).metadata ?: continue
                for (m in 0 until metadata.length()) {
                    if (metadata.get(m) is Chapter) return true
                }
            }
        }
        return false
    }

    fun from(tracks: Tracks, savePicture: ((ByteArray, String?) -> String?)? = null): List<FeedChapter> = buildList {
        for (group in tracks.groups) for (i in 0 until group.length) group.getTrackFormat(i).metadata?.let { addAll(from(it, savePicture)) }
    }.distinctBy { it.startMs }.sortedBy { it.startMs }

    fun from(metadata: Metadata, savePicture: ((ByteArray, String?) -> String?)? = null): List<FeedChapter> = (0 until metadata.length()).mapNotNull { i ->
        val chapter = metadata.get(i) as? Chapter ?: return@mapNotNull null
        if (chapter.startTimeMs < 0) return@mapNotNull null
        val title = chapter.title?.value?.trim().orEmpty()
        val frame = chapter as? ChapterFrame
        val url = frame?.let { f ->
            (0 until f.subFrameCount).firstNotNullOfOrNull { (f.getSubFrame(it) as? UrlLinkFrame)?.url?.takeIf(String::isNotBlank) }
        }
        val imageUrl = if (savePicture != null && frame != null) {
            (0 until frame.subFrameCount).firstNotNullOfOrNull { idx ->
                val apic = frame.getSubFrame(idx) as? ApicFrame ?: return@firstNotNullOfOrNull null
                savePicture(apic.pictureData, apic.mimeType)
            }
        } else {
            null
        }
        val navigable = !chapter.isHidden && title.isNotEmpty()
        if (!navigable && imageUrl == null) return@mapNotNull null
        FeedChapter(chapter.startTimeMs, title, url, imageUrl, toc = navigable)
    }
}
