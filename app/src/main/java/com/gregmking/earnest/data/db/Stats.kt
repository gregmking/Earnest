package com.gregmking.earnest.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Totals over a time range, from [ListenSessionEntity]. */
data class ListenTotals(
    val sessions: Int,
    val ms: Long,
    val episodes: Int,
    val shows: Int,
    val trimmedMs: Long,
    val adsSkippedMs: Long,
) {
    val savedMs: Long get() = trimmedMs + adsSkippedMs
}

/** A show's listening over a range; [showId] is null if the show is no longer in the database. */
data class TopShow(
    val title: String,
    val ms: Long,
    val episodes: Int,
    val showId: Long?,
    val imageUrl: String?,
)

/** Raw aggregated listening per show before resolving the best matching [ShowEntity]. */
data class TopShowAggregate(
    val title: String,
    val feedUrl: String?,
    val showId: Long?,
    val ms: Long,
    val episodes: Int,
)

/** Resolved show id and artwork for a [TopShow]. */
data class ShowMatch(val id: Long, val imageUrl: String?)

/** When a listening stretch happened, and how long it ran. */
data class ListenTime(val playedAt: Long, val ms: Long)

@Dao
interface StatsDao {
    @Insert
    suspend fun insert(session: ListenSessionEntity): Long

    @Insert
    suspend fun insertAll(sessions: List<ListenSessionEntity>)

    @Query("SELECT * FROM listening_sessions ORDER BY playedAt ASC, id ASC")
    suspend fun allNow(): List<ListenSessionEntity>

    /** Adds to a stretch that's still going. Returns how many rows it found: 0 if it's gone. */
    @Query(
        """UPDATE listening_sessions SET msPlayed = msPlayed + :msPlayed, trimmedMs = trimmedMs + :trimmedMs,
             adsSkippedMs = adsSkippedMs + :adsSkippedMs WHERE id = :id""",
    )
    suspend fun extend(id: Long, msPlayed: Long, trimmedMs: Long, adsSkippedMs: Long): Int

    /** A number that goes up whenever a stretch is added or goes on, so stats and recaps stay live. */
    @Query("SELECT COUNT(*) + COALESCE(SUM(msPlayed + trimmedMs + adsSkippedMs), 0) FROM listening_sessions")
    fun observeRecorded(): Flow<Long>

    /** When the first real listening stretch occurred, or null with none. */
    @Query("SELECT MIN(playedAt) FROM listening_sessions WHERE msPlayed > 0")
    fun observeFirstPlay(): Flow<Long?>

    @Query(
        """SELECT COUNT(*) AS sessions,
             COALESCE(SUM(msPlayed), 0) AS ms,
             COUNT(DISTINCT CASE WHEN msPlayed > 0 THEN COALESCE(episodeGuid, CAST(episodeId AS TEXT), episodeTitle) END) AS episodes,
             COUNT(DISTINCT CASE WHEN msPlayed > 0 AND showTitle != '' THEN LOWER(showTitle) END) AS shows,
             COALESCE(SUM(trimmedMs), 0) AS trimmedMs,
             COALESCE(SUM(adsSkippedMs), 0) AS adsSkippedMs
           FROM listening_sessions WHERE playedAt >= :from AND playedAt < :to""",
    )
    suspend fun totals(from: Long, to: Long): ListenTotals

    @Query(
        """SELECT MAX(showTitle) AS title,
             MAX(feedUrl) AS feedUrl,
             MAX(showId) AS showId,
             SUM(msPlayed) AS ms,
             COUNT(DISTINCT COALESCE(episodeGuid, CAST(episodeId AS TEXT), episodeTitle)) AS episodes
           FROM listening_sessions
           WHERE playedAt >= :from AND playedAt < :to AND msPlayed > 0 AND showTitle != ''
           GROUP BY showTitle COLLATE NOCASE
           ORDER BY ms DESC, episodes DESC
           LIMIT :limit""",
    )
    suspend fun topShowAggregates(from: Long, to: Long, limit: Int): List<TopShowAggregate>

    @Query(
        """SELECT id, imageUrl FROM shows
           WHERE (:feedUrl IS NOT NULL AND feedUrl = :feedUrl)
              OR (:showId IS NOT NULL AND id = :showId)
              OR title = :title COLLATE NOCASE
           ORDER BY CASE
             WHEN :feedUrl IS NOT NULL AND feedUrl = :feedUrl THEN 0
             WHEN :showId IS NOT NULL AND id = :showId THEN 1
             ELSE 2
           END, followed DESC, id DESC
           LIMIT 1""",
    )
    suspend fun matchShow(feedUrl: String?, showId: Long?, title: String): ShowMatch?

    @Query(
        """SELECT playedAt, msPlayed AS ms FROM listening_sessions
           WHERE playedAt >= :from AND playedAt < :to AND msPlayed > 0
           ORDER BY playedAt""",
    )
    suspend fun times(from: Long, to: Long): List<ListenTime>

    /** Shows first listened to in the range. */
    @Query(
        """SELECT COUNT(*) FROM (
             SELECT MIN(playedAt) AS firstAt FROM listening_sessions
             WHERE msPlayed > 0 AND showTitle != ''
             GROUP BY showTitle COLLATE NOCASE
           ) WHERE firstAt >= :from AND firstAt < :to""",
    )
    suspend fun newShows(from: Long, to: Long): Int
}
