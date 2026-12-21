package com.gregmking.earnest.data

import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.data.db.ListenSessionEntity
import com.gregmking.earnest.data.db.ListenTime
import com.gregmking.earnest.data.db.ListenTotals
import com.gregmking.earnest.data.db.TopShow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject
import javax.inject.Singleton

/** Calendar spans on Your listening: "this month" means the current calendar month. */
enum class StatsPeriod { Week, Month, Year, AllTime }

/** Epoch milliseconds, [from] inclusive and [to] exclusive. */
data class StatsRange(val from: Long, val to: Long) {
    companion object {
        fun of(period: StatsPeriod, now: ZonedDateTime, firstDay: DayOfWeek): StatsRange {
            val today = now.toLocalDate()
            val start = when (period) {
                StatsPeriod.Week -> today.with(TemporalAdjusters.previousOrSame(firstDay))
                StatsPeriod.Month -> today.withDayOfMonth(1)
                StatsPeriod.Year -> today.withDayOfYear(1)
                StatsPeriod.AllTime -> return StatsRange(0, Long.MAX_VALUE)
            }
            return StatsRange(start.atStartOfDay(now.zone).toInstant().toEpochMilli(), Long.MAX_VALUE)
        }

        /** The whole of [year], in [zone]. */
        fun year(year: Int, zone: ZoneId) = StatsRange(
            LocalDate.of(year, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli(),
            LocalDate.of(year + 1, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli(),
        )
    }
}

/** Everything Your listening and the yearly recap show for a range. */
data class ListeningSummary(
    val totals: ListenTotals,
    val topShows: List<TopShow>,
    val patterns: ListenPatterns,
    /** Shows listened to for the first time in the range. */
    val newShows: Int,
) {
    val isEmpty: Boolean get() = totals.ms <= 0L
}

/** When listening happens: time played by hour, weekday and month, and days in a row. */
data class ListenPatterns(
    /** Milliseconds played by hour of day, 0 to 23. */
    val byHour: List<Long>,
    /** Milliseconds played by weekday, Monday first. */
    val byWeekday: List<Long>,
    /** Milliseconds played by month, January first. */
    val byMonth: List<Long>,
    val activeDays: Int,
    val longestStreak: Int,
    val busiestDay: LocalDate?,
    val busiestDayMs: Long,
) {
    val peakHour: Int? get() = byHour.indices.maxByOrNull { byHour[it] }?.takeIf { byHour[it] > 0 }
    val peakMonth: Int? get() = byMonth.indices.maxByOrNull { byMonth[it] }?.takeIf { byMonth[it] > 0 }?.plus(1)

    companion object {
        fun of(times: List<ListenTime>, zone: ZoneId): ListenPatterns {
            val byHour = LongArray(24)
            val byWeekday = LongArray(7)
            val byMonth = LongArray(12)
            val byDay = LinkedHashMap<LocalDate, Long>()
            for (t in times) {
                val at = Instant.ofEpochMilli(t.playedAt).atZone(zone)
                byHour[at.hour] += t.ms
                byWeekday[at.dayOfWeek.value - 1] += t.ms
                byMonth[at.monthValue - 1] += t.ms
                val day = at.toLocalDate()
                byDay[day] = (byDay[day] ?: 0L) + t.ms
            }
            var longest = 0
            var run = 0
            var last: LocalDate? = null
            for (day in byDay.keys.sorted()) {
                run = if (last != null && day == last.plusDays(1)) run + 1 else 1
                longest = maxOf(longest, run)
                last = day
            }
            val busiest = byDay.maxByOrNull { it.value }
            return ListenPatterns(
                byHour = byHour.toList(),
                byWeekday = byWeekday.toList(),
                byMonth = byMonth.toList(),
                activeDays = byDay.size,
                longestStreak = longest,
                busiestDay = busiest?.key,
                busiestDayMs = busiest?.value ?: 0L,
            )
        }
    }
}

/** Records and summarizes podcast listening sessions for Your listening and yearly recaps. */
@Singleton
class ListeningStats @Inject constructor(private val db: EarnestDatabase) {
    private val dao = db.stats()

    val changes: Flow<Int> = dao.observeCount().distinctUntilChanged()
    val firstPlay: Flow<Long?> = dao.observeFirstPlay().distinctUntilChanged()

    suspend fun recordListening(
        episodeId: Long?,
        showTitle: String,
        elapsedMs: Long,
        trimmedMs: Long = 0L,
        playedAt: Long = System.currentTimeMillis(),
    ) {
        if (elapsedMs <= 0L && trimmedMs <= 0L) return
        val ep = episodeId?.let { db.episodes().episodeNow(it) }
        val show = ep?.let { db.shows().showNow(it.showId) }
        dao.insert(
            ListenSessionEntity(
                playedAt = playedAt,
                showId = show?.id,
                feedUrl = show?.feedUrl,
                showTitle = show?.title ?: showTitle,
                episodeId = ep?.id ?: episodeId,
                episodeGuid = ep?.guid,
                episodeTitle = ep?.title,
                msPlayed = elapsedMs.coerceAtLeast(0L),
                trimmedMs = trimmedMs.coerceAtLeast(0L),
            ),
        )
    }

    suspend fun recordAdSkip(
        episodeId: Long?,
        skippedMs: Long,
        playedAt: Long = System.currentTimeMillis(),
    ) {
        if (skippedMs <= 0L) return
        val ep = episodeId?.let { db.episodes().episodeNow(it) }
        val show = ep?.let { db.shows().showNow(it.showId) }
        dao.insert(
            ListenSessionEntity(
                playedAt = playedAt,
                showId = show?.id,
                feedUrl = show?.feedUrl,
                showTitle = show?.title.orEmpty(),
                episodeId = ep?.id ?: episodeId,
                episodeGuid = ep?.guid,
                episodeTitle = ep?.title,
                msPlayed = 0L,
                adsSkippedMs = skippedMs,
            ),
        )
    }

    suspend fun summary(range: StatsRange, zone: ZoneId, top: Int = TOP): ListeningSummary = ListeningSummary(
        totals = dao.totals(range.from, range.to),
        topShows = dao.topShowAggregates(range.from, range.to, top).map { agg ->
            val match = dao.matchShow(agg.feedUrl, agg.showId, agg.title)
            TopShow(
                title = agg.title,
                ms = agg.ms,
                episodes = agg.episodes,
                showId = match?.id,
                imageUrl = match?.imageUrl,
            )
        },
        patterns = ListenPatterns.of(dao.times(range.from, range.to), zone),
        newShows = dao.newShows(range.from, range.to),
    )

    suspend fun minutes(range: StatsRange): Long {
        val ms = dao.totals(range.from, range.to).ms
        return if (ms <= 0L) 0L else ((ms + 30_000L) / 60_000L).coerceAtLeast(1L)
    }

    private companion object {
        const val TOP = 5
    }
}
