package com.gregmking.earnest.data.ai

import com.gregmking.earnest.data.db.TranscriptLineEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterModelTest {
    private fun lines(count: Int, stepMs: Long = 60_000L) = List(count) { i ->
        TranscriptLineEntity(1L, i, i * stepMs, (i + 1) * stepMs, null, "Discussion line $i about topic")
    }

    @Test fun `parses line-indexed titles, skips ads and malformed lines`() {
        val window = lines(10)
        val parsed = ChapterModel.parse(
            """
            0: Introduction and Setup
            - [3] - "Deep Dive Into Audio"
            **4. Markdown Heading**
            [6] Bracket Space Topic
            5: Sponsor Message From Acme
            bad line without index
            99: Out Of Range
            8: Wrapping Up
            """.trimIndent(),
            window,
        )
        assertEquals(
            listOf(
                0L to "Introduction and Setup",
                180_000L to "Deep Dive Into Audio",
                240_000L to "Markdown Heading",
                360_000L to "Bracket Space Topic",
                480_000L to "Wrapping Up",
            ),
            parsed.map { it.startMs to it.title },
        )
    }

    @Test fun `NONE returns empty and merge enforces minimum spacing and at least two chapters`() {
        val window = lines(10, stepMs = 30_000L)
        assertTrue(ChapterModel.parse("NONE", window).isEmpty())
        val raw = ChapterModel.parse("0: Intro\n1: Too Close\n5: Main Topic", window)
        val merged = ChapterModel.merge(raw)
        assertEquals(listOf(0L to "Intro", 150_000L to "Main Topic"), merged.map { it.startMs to it.title })
        assertTrue(ChapterModel.merge(listOf(merged.first())).isEmpty())
    }

    @Test fun `find returns null when inference fails so callers can retry`() = runBlocking {
        val failingAi = object : OnDeviceAi() {
            override suspend fun available() = true
            override suspend fun generate(instruction: String, prompt: String, maxOutputTokens: Int): String? = null
        }
        assertNull(ChapterModel(failingAi).find(lines(4)))
    }
}
