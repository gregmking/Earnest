package com.gregmking.earnest.data

import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.data.db.ListenSessionEntity
import com.gregmking.earnest.data.db.ListenTime
import com.gregmking.earnest.data.db.ListenTotals
import com.gregmking.earnest.data.db.TopShow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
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
    val range: StatsRange,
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

/** How long [mediaMs] of an episode takes to hear at [speed]. */
internal fun listeningTime(mediaMs: Long, speed: Float): Long = if (speed > 0f) (mediaMs / speed).toLong() else mediaMs

/** Records and summarizes podcast listening sessions for Your listening and yearly recaps. */
@Singleton
class ListeningStats @Inject constructor(private val db: EarnestDatabase) {
    private val dao = db.stats()

    val changes: Flow<Long> = dao.observeRecorded().distinctUntilChanged()
    val firstPlay: Flow<Long?> = dao.observeFirstPlay().distinctUntilChanged()

    private val lock = Mutex()

    /** The stretch that listening adds to now: one episode, within one hour of the clock. */
    private data class Stretch(val rowId: Long, val episodeId: Long, val hour: Long)
    private var current: Stretch? = null

    /** Adds [elapsedMs] of listening, and the [trimmedMs] of listening time that trimming silence saved. */
    suspend fun recordListening(
        episodeId: Long?,
        showTitle: String,
        elapsedMs: Long,
        trimmedMs: Long = 0L,
        playedAt: Long = System.currentTimeMillis(),
    ) = record(episodeId, showTitle, elapsedMs.coerceAtLeast(0L), trimmedMs.coerceAtLeast(0L), 0L, playedAt)

    /** Adds an ad skipped, which would have taken [skippedMs] to listen to. */
    suspend fun recordAdSkip(
        episodeId: Long?,
        skippedMs: Long,
        playedAt: Long = System.currentTimeMillis(),
    ) = record(episodeId, "", 0L, 0L, skippedMs.coerceAtLeast(0L), playedAt)

    /**
     * The player reports every few seconds. Those go into one row for as long as it's the same
     * episode in the same hour, which is as finely as stats look at when you listen.
     */
    private suspend fun record(episodeId: Long?, showTitle: String, playedMs: Long, trimmedMs: Long, skippedMs: Long, playedAt: Long) {
        if (playedMs <= 0L && trimmedMs <= 0L && skippedMs <= 0L) return
        val hour = Instant.ofEpochMilli(playedAt).atZone(ZoneId.systemDefault()).truncatedTo(ChronoUnit.HOURS).toInstant().toEpochMilli()
        lock.withLock {
            val going = current?.takeIf { it.episodeId == episodeId && it.hour == hour }
            if (going != null && dao.extend(going.rowId, playedMs, trimmedMs, skippedMs) > 0) return
            val ep = episodeId?.let { db.episodes().episodeNow(it) }
            val show = ep?.let { db.shows().showNow(it.showId) }
            val row = dao.insert(
                ListenSessionEntity(
                    playedAt = playedAt,
                    showId = show?.id,
                    feedUrl = show?.feedUrl,
                    showTitle = show?.title ?: showTitle,
                    episodeId = ep?.id ?: episodeId,
                    episodeGuid = ep?.guid,
                    episodeTitle = ep?.title,
                    msPlayed = playedMs,
                    trimmedMs = trimmedMs,
                    adsSkippedMs = skippedMs,
                ),
            )
            current = episodeId?.let { Stretch(row, it, hour) }
        }
    }

    /**
     * Runs [copy], which reads the rows for a backup, with every row in it final: listening after
     * it starts a new one. Restoring tells rows apart by what's in them, so one that had grown
     * since would be counted twice.
     */
    suspend fun <T> withFinishedRows(copy: suspend () -> T): T = lock.withLock {
        current = null
        copy()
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
        range = range,
    )

    suspend fun minutes(range: StatsRange): Long {
        val ms = dao.totals(range.from, range.to).ms
        return if (ms <= 0L) 0L else ((ms + 30_000L) / 60_000L).coerceAtLeast(1L)
    }

    private companion object {
        const val TOP = 5
    }
}
