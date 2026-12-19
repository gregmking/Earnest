package com.gregmking.earnest.playback

import com.gregmking.earnest.data.db.EpisodeEntity
import com.gregmking.earnest.data.db.EpisodeWithShow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumeTest {
    private fun episode(id: Long, played: Boolean = false) = EpisodeWithShow(
        EpisodeEntity(
            id = id, showId = 1, guid = "$id", title = "Episode $id", description = null, publishedAt = 0, durationMs = null,
            audioUrl = "https://example.com/$id.mp3", audioType = null, audioBytes = null, imageUrl = null, link = null,
            season = null, number = null, type = null, chaptersUrl = null, played = played,
        ),
        showTitle = "Field Notes", showImageUrl = null,
    )

    private fun ids(queue: List<EpisodeWithShow>) = queue.map { it.episode.id }

    @Test fun `the queue comes back from the last episode on`() {
        val found = listOf(episode(1), episode(2), episode(3), episode(4))
        assertEquals(listOf(2L, 3L, 4L), ids(resumeQueue(listOf(1, 2, 3, 4), last = 2, found)))
    }

    @Test fun `episodes played or gone since are left out`() {
        val found = listOf(episode(1), episode(2, played = true), episode(4))
        assertEquals(listOf(1L, 4L), ids(resumeQueue(listOf(1, 2, 3, 4), last = 1, found)))
    }

    @Test fun `an out of date queue gives just the last episode`() {
        assertEquals(listOf(9L), ids(resumeQueue(listOf(1, 2), last = 9, listOf(episode(1), episode(2), episode(9)))))
        assertEquals(listOf(9L), ids(resumeQueue(emptyList(), last = 9, listOf(episode(9)))))
    }

    @Test fun `nothing left to play gives nothing`() {
        assertTrue(resumeQueue(listOf(1), last = 1, listOf(episode(1, played = true))).isEmpty())
    }

    @Test fun `the last minute counts as finished`() {
        val hour = 3_600_000L
        assertTrue(nearEnd(hour - 59_000, hour))
        assertFalse(nearEnd(hour - 60_000, hour))
    }

    @Test fun `trailers and unknown lengths have to play out`() {
        assertFalse(nearEnd(80_000, 90_000))
        assertFalse(nearEnd(80_000, -9_223_372_036_854_775_807L)) // C.TIME_UNSET
    }
}
