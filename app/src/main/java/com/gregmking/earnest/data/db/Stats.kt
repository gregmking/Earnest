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

    /** Emits whenever a listening stretch is added, so stats and recaps stay live. */
    @Query("SELECT COUNT(*) FROM listening_sessions")
    fun observeCount(): Flow<Int>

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
        """SELECT l.showTitle AS title,
             SUM(l.msPlayed) AS ms,
             COUNT(DISTINCT COALESCE(l.episodeGuid, CAST(l.episodeId AS TEXT), l.episodeTitle)) AS episodes,
             MAX(s.id) AS showId,
             MAX(s.imageUrl) AS imageUrl
           FROM listening_sessions l
           LEFT JOIN shows s ON (l.feedUrl IS NOT NULL AND s.feedUrl = l.feedUrl)
             OR (l.showId IS NOT NULL AND s.id = l.showId)
             OR s.title = l.showTitle COLLATE NOCASE
           WHERE l.playedAt >= :from AND l.playedAt < :to AND l.msPlayed > 0 AND l.showTitle != ''
           GROUP BY l.showTitle COLLATE NOCASE
           ORDER BY ms DESC, episodes DESC
           LIMIT :limit""",
    )
    suspend fun topShows(from: Long, to: Long, limit: Int): List<TopShow>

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
