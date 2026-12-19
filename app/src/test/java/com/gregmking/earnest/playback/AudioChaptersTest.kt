package com.gregmking.earnest.playback

import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.extractor.metadata.id3.ApicFrame
import androidx.media3.extractor.metadata.id3.ChapterFrame
import androidx.media3.extractor.metadata.id3.Id3Frame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.id3.UrlLinkFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AudioChaptersTest {
    private fun chap(id: String, start: Int, title: String?, url: String? = null, picture: ByteArray? = null) = ChapterFrame(
        id, start, start + 1000, -1, -1,
        listOfNotNull<Id3Frame>(
            title?.let { TextInformationFrame("TIT2", null, listOf(it)) },
            url?.let { UrlLinkFrame("WXXX", null, it) },
            picture?.let { ApicFrame("image/jpeg", null, 3, it) },
        ).toTypedArray(),
    )

    @Test fun `reads ID3 chapters with their titles, links and embedded artwork`() {
        val chapters = AudioChapters.from(
            Metadata(
                chap("c1", 60_000, "Second", "https://example.com", byteArrayOf(1, 2, 3)),
                chap("c0", 0, "First"),
                chap("c2", 90_000, null),
            ),
            savePicture = { bytes, mime -> "file:///cache/${bytes.size}.$mime" },
        ).sortedBy { it.startMs }
        assertEquals(listOf("First", "Second"), chapters.map { it.title })
        assertEquals("https://example.com", chapters[1].url)
        assertEquals("file:///cache/3.image/jpeg", chapters[1].imageUrl)
    }

    @Test fun `hasChapters distinguishes tracks with and without chapter metadata`() {
        assertFalse(AudioChapters.hasChapters(Tracks.EMPTY))
        val plainTrack = Tracks.Group(TrackGroup(Format.Builder().setMetadata(Metadata(TextInformationFrame("TIT2", null, listOf("Song")))).build()), false, intArrayOf(0), booleanArrayOf(true))
        assertFalse(AudioChapters.hasChapters(Tracks(listOf(plainTrack))))
        val chapterTrack = Tracks.Group(TrackGroup(Format.Builder().setMetadata(Metadata(chap("c0", 0, "Intro"))).build()), false, intArrayOf(0), booleanArrayOf(true))
        assertTrue(AudioChapters.hasChapters(Tracks(listOf(chapterTrack))))
    }
}
