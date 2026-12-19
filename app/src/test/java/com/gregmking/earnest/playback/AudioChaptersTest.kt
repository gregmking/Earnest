package com.gregmking.earnest.playback

import androidx.media3.common.Metadata
import androidx.media3.extractor.metadata.id3.ApicFrame
import androidx.media3.extractor.metadata.id3.ChapterFrame
import androidx.media3.extractor.metadata.id3.Id3Frame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.id3.UrlLinkFrame
import org.junit.Assert.assertEquals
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
}
