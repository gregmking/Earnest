package com.gregmking.earnest.data.ads

import com.gregmking.earnest.data.db.ChapterEntity
import com.gregmking.earnest.data.db.TranscriptLineEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdRulesTest {
    private fun line(i: Int, startS: Long, text: String, lengthS: Long = 8) =
        TranscriptLineEntity(1, i, startS * 1000, (startS + lengthS) * 1000, null, text)

    @Test fun `chapters named as ads run to the next chapter`() {
        val chapters = listOf(
            ChapterEntity(1, 0, "Intro", null, null),
            ChapterEntity(1, 60_000, "Sponsor: Acme", null, null),
            ChapterEntity(1, 120_000, "The interview", null, null),
            ChapterEntity(1, 3_000_000, "Ad break", null, null),
        )
        assertEquals(
            listOf(AdBreak(60_000, 120_000, AdBreak.FROM_CHAPTERS), AdBreak(3_000_000, 3_090_000, AdBreak.FROM_CHAPTERS)),
            AdRules.fromChapters(chapters, durationMs = 3_090_000),
        )
    }

    @Test fun `a chapter that only mentions a word like adventure isn't an ad`() {
        val chapters = listOf(ChapterEntity(1, 0, "Adventures in baking", null, null), ChapterEntity(1, 60_000, "Address", null, null))
        assertTrue(AdRules.fromChapters(chapters, 120_000).isEmpty())
    }

    @Test fun `finds an ad read in a transcript`() {
        val lines = listOf(
            line(0, 0, "So that's what happened in the harbor."),
            line(1, 100, "This episode is brought to you by Acme."),
            line(2, 108, "Acme makes the best boots I've ever worn."),
            line(3, 116, "Go to acme dot com slash harbor and use code HARBOR for 20% off."),
            line(4, 124, "And now, back to the show."),
            line(5, 132, "Where were we? The harbor."),
        )
        assertEquals(listOf(AdBreak(100_000, 124_000, AdBreak.FROM_TRANSCRIPT)), AdRules.fromTranscript(lines))
    }

    @Test fun `finds an ad read held in one long line`() {
        val read = "This message comes from Acme, because how you make boots matters. Learn more at acme.com."
        val lines = listOf(
            TranscriptLineEntity(1, 0, 0, 20_000, null, read),
            TranscriptLineEntity(1, 1, 21_000, 40_000, null, "From the newsroom, this is the harbor report."),
        )
        assertEquals(listOf(AdBreak(0, 20_000, AdBreak.FROM_TRANSCRIPT)), AdRules.fromTranscript(lines))
    }

    @Test fun `one sponsor mention in conversation isn't an ad`() {
        val lines = listOf(
            line(0, 0, "The race was sponsored by the town council."),
            line(1, 8, "And it was a sunny day."),
            line(2, 16, "Everyone came out to watch."),
        )
        assertTrue(AdRules.fromTranscript(lines).isEmpty())
    }

    @Test fun `overlapping breaks join, chapters keep their edges, and not-ads stay out`() {
        val merged = AdRules.merge(
            listOf(
                AdBreak(100_000, 150_000, AdBreak.FROM_TRANSCRIPT),
                AdBreak(140_000, 200_000, AdBreak.FROM_MODEL),
                AdBreak(500_000, 560_000, AdBreak.FROM_MODEL),
                AdBreak(900_000, 960_000, AdBreak.FROM_CHAPTERS),
                AdBreak(910_000, 990_000, AdBreak.FROM_MODEL),
            ),
            notAds = listOf(AdBreak(520_000, 530_000, "not_ad")),
        )
        assertEquals(
            listOf(AdBreak(100_000, 200_000, AdBreak.FROM_TRANSCRIPT), AdBreak(900_000, 960_000, AdBreak.FROM_CHAPTERS)),
            merged,
        )
    }

    @Test fun `sponsor chapters back to back are one break to the end of the last`() {
        val chapters = listOf(
            ChapterEntity(1, 60_000, "Sponsor: Acme", null, null),
            ChapterEntity(1, 120_000, "Sponsor: Harbor Boots", null, null),
            ChapterEntity(1, 180_000, "The interview", null, null),
        )
        val found = AdRules.fromChapters(chapters, durationMs = 3_000_000)
        assertEquals(listOf(AdBreak(60_000, 180_000, AdBreak.FROM_CHAPTERS)), AdRules.merge(found, notAds = emptyList()))
    }

    @Test fun `reads the model's answer as times`() {
        val window = (0 until 10).map { line(it, it * 10L, "line $it") }
        assertEquals(listOf(AdBreak(20_000, 58_000, AdBreak.FROM_MODEL)), AdModel.parse("2-5", window))
        assertTrue(AdModel.parse("NONE", window).isEmpty())
        // Too short to be an ad.
        assertTrue(AdModel.parse("3", window).isEmpty())
    }

    @Test fun `splits a long transcript into overlapping windows`() {
        val lines = (0 until 400).map { line(it, it * 10L, "x".repeat(100)) }
        val windows = AdModel.windows(lines)
        assertTrue(windows.size > 1)
        assertEquals(lines.last(), windows.last().last())
        assertTrue(windows.all { w -> w.sumOf { it.text.length + 8 } <= 7_000 })
    }
}
