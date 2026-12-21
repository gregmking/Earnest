package com.gregmking.earnest.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.data.db.EpisodeEntity
import com.gregmking.earnest.data.db.ShowEntity
import com.gregmking.earnest.feature.stats.recapYears
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ListeningStatsTest {
    private lateinit var db: EarnestDatabase
    private lateinit var stats: ListeningStats

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), EarnestDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        stats = ListeningStats(db)
    }

    @After fun tearDown() = db.close()

    @Test fun `summarizes minutes, top shows, time saved, streaks and peak hours`() = runBlocking {
        val zone = ZoneId.of("UTC")
        val show1 = db.shows().insert(
            ShowEntity(
                feedUrl = "https://example.com/a", title = "Field Notes", author = null, description = null,
                imageUrl = "https://example.com/a.jpg", link = null, categories = "", followed = true,
                followedAt = 1L, etag = null, lastModified = null, refreshedAt = 1L,
            ),
        )
        val show2 = db.shows().insert(
            ShowEntity(
                feedUrl = "https://example.com/b", title = "Paper Trail", author = null, description = null,
                imageUrl = null, link = null, categories = "", followed = true,
                followedAt = 1L, etag = null, lastModified = null, refreshedAt = 1L,
            ),
        )
        val ep1 = db.episodes().insert(
            listOf(
                EpisodeEntity(
                    showId = show1, guid = "g1", title = "Ep 1", description = null, publishedAt = 1L,
                    durationMs = 3_600_000, audioUrl = "https://example.com/1.mp3", audioType = null,
                    audioBytes = null, imageUrl = null, link = null, season = null, number = null,
                    type = null, chaptersUrl = null,
                ),
            ),
        ).single()
        val ep2 = db.episodes().insert(
            listOf(
                EpisodeEntity(
                    showId = show2, guid = "g2", title = "Ep 2", description = null, publishedAt = 1L,
                    durationMs = 3_600_000, audioUrl = "https://example.com/2.mp3", audioType = null,
                    audioBytes = null, imageUrl = null, link = null, season = null, number = null,
                    type = null, chaptersUrl = null,
                ),
            ),
        ).single()

        val day1 = ZonedDateTime.of(2026, 3, 14, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val day2 = ZonedDateTime.of(2026, 3, 15, 9, 30, 0, 0, zone).toInstant().toEpochMilli()
        stats.recordListening(ep1, "Field Notes", elapsedMs = 20 * 60_000L, trimmedMs = 90_000L, playedAt = day1)
        stats.recordListening(ep1, "Field Notes", elapsedMs = 15 * 60_000L, trimmedMs = 30_000L, playedAt = day2)
        stats.recordListening(ep2, "Paper Trail", elapsedMs = 10 * 60_000L, trimmedMs = 0L, playedAt = day2)
        stats.recordAdSkip(ep1, skippedMs = 60_000L, playedAt = day2)

        val summary = stats.summary(StatsRange.year(2026, zone), zone)
        assertEquals(45 * 60_000L, summary.totals.ms)
        assertEquals(120_000L, summary.totals.trimmedMs)
        assertEquals(60_000L, summary.totals.adsSkippedMs)
        assertEquals(2, summary.totals.shows)
        assertEquals(2, summary.totals.episodes)
        assertEquals(2, summary.newShows)
        assertEquals(listOf("Field Notes", "Paper Trail"), summary.topShows.map { it.title })
        assertEquals(show1, summary.topShows.first().showId)
        assertEquals("https://example.com/a.jpg", summary.topShows.first().imageUrl)
        assertEquals(9, summary.patterns.peakHour)
        assertEquals(3, summary.patterns.peakMonth)
        assertEquals(2, summary.patterns.longestStreak)
        assertEquals(LocalDate.of(2026, 3, 15), summary.patterns.busiestDay)
    }

    @Test fun `topShows does not double-count when multiple shows share a title`() = runBlocking {
        val zone = ZoneId.of("UTC")
        val showA = db.shows().insert(
            ShowEntity(
                feedUrl = "https://example.com/old", title = "Duplicate Name", author = null, description = null,
                imageUrl = "https://example.com/old.jpg", link = null, categories = "", followed = false,
                followedAt = null, etag = null, lastModified = null, refreshedAt = 1L,
            ),
        )
        val showB = db.shows().insert(
            ShowEntity(
                feedUrl = "https://example.com/new", title = "Duplicate Name", author = null, description = null,
                imageUrl = "https://example.com/new.jpg", link = null, categories = "", followed = true,
                followedAt = 2L, etag = null, lastModified = null, refreshedAt = 2L,
            ),
        )
        val ep = db.episodes().insert(
            listOf(
                EpisodeEntity(
                    showId = showB, guid = "g-dup", title = "Ep", description = null, publishedAt = 1L,
                    durationMs = 3_600_000, audioUrl = "https://example.com/dup.mp3", audioType = null,
                    audioBytes = null, imageUrl = null, link = null, season = null, number = null,
                    type = null, chaptersUrl = null,
                ),
            ),
        ).single()
        val at = ZonedDateTime.of(2026, 4, 1, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        stats.recordListening(ep, "Duplicate Name", elapsedMs = 10 * 60_000L, playedAt = at)

        val top = stats.summary(StatsRange.year(2026, zone), zone).topShows.single()
        assertEquals(10 * 60_000L, top.ms)
        assertEquals(showB, top.showId)
        assertEquals("https://example.com/new.jpg", top.imageUrl)
        assertEquals(true, showA != showB)
    }

    @Test fun `recapYears unlocks current year in December`() {
        val zone = ZoneId.of("UTC")
        val first = ZonedDateTime.of(2025, 5, 1, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(listOf(2025), recapYears(first, LocalDate.of(2026, 11, 30), zone))
        assertEquals(listOf(2026, 2025), recapYears(first, LocalDate.of(2026, 12, 1), zone))
    }

    private suspend fun episode(): Long {
        val show = db.shows().insert(
            ShowEntity(
                feedUrl = "https://example.com/s", title = "Show", author = null, description = null, imageUrl = null, link = null,
                categories = "", followed = true, followedAt = 1L, etag = null, lastModified = null, refreshedAt = 1L,
            ),
        )
        return db.episodes().insert(
            listOf(
                EpisodeEntity(
                    showId = show, guid = "s", title = "Ep", description = null, publishedAt = 1L, durationMs = null,
                    audioUrl = "https://example.com/s.mp3", audioType = null, audioBytes = null, imageUrl = null, link = null,
                    season = null, number = null, type = null, chaptersUrl = null,
                ),
            ),
        ).single()
    }

    @Test fun `an hour of listening is one row, and the next hour another`() = runBlocking {
        val ep = episode()
        val nine = ZonedDateTime.of(2026, 3, 14, 9, 0, 0, 0, ZoneId.systemDefault()).toInstant().toEpochMilli()
        val before = stats.changes.first()
        // Every ten seconds from 9:00:10 to 10:00:00.
        for (i in 1..360) stats.recordListening(ep, "Show", elapsedMs = 10_000L, trimmedMs = 100L, playedAt = nine + i * 10_000L)
        stats.recordAdSkip(ep, skippedMs = 5_000L, playedAt = nine + 3_600_000L)

        val rows = db.stats().allNow()
        assertEquals(listOf(359 * 10_000L, 10_000L), rows.map { it.msPlayed })
        assertEquals(360 * 100L, rows.sumOf { it.trimmedMs })
        assertEquals(5_000L, rows.last().adsSkippedMs)
        assertEquals(true, stats.changes.first() > before)
    }

    @Test fun `stats hear about a row that goes on`() = runBlocking {
        val ep = episode()
        stats.recordListening(ep, "Show", elapsedMs = 10_000L, playedAt = 1_000L)
        val first = stats.changes.first()
        stats.recordListening(ep, "Show", elapsedMs = 10_000L, playedAt = 11_000L)
        assertEquals(1, db.stats().allNow().size)
        assertEquals(true, stats.changes.first() > first)
    }

    @Test fun `skipped audio counts as the time it would have taken to hear`() {
        assertEquals(60_000L, listeningTime(60_000L, 1f))
        assertEquals(30_000L, listeningTime(60_000L, 2f))
        assertEquals(120_000L, listeningTime(60_000L, 0.5f))
    }
}
