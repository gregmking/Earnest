package com.gregmking.earnest.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ShowDao {
    /**
     * The shows you follow. New episodes are counted from [since], as the New tab lists them.
     * One pass over each show's episodes for all four numbers: this runs again on every change
     * to episodes, which includes a saved position every few seconds while something plays.
     */
    @Query(
        """
        SELECT s.*,
            COALESCE(SUM(e.isNew = 1 AND e.played = 0 AND e.publishedAt >= :since), 0) AS newCount,
            COALESCE(SUM(e.positionMs > 0 AND e.played = 0), 0) AS inProgressCount,
            COUNT(e.id) AS episodeCount,
            MAX(e.publishedAt) AS latestAt
        FROM shows s LEFT JOIN episodes e ON e.showId = s.id
        WHERE s.followed = 1
        GROUP BY s.id
        """,
    )
    fun followed(since: Long): Flow<List<ShowSummary>>

    @Query("SELECT * FROM shows WHERE followed = 1")
    suspend fun followedNow(): List<ShowEntity>

    @Query("SELECT COUNT(*) FROM shows")
    suspend fun count(): Int

    @Query("SELECT * FROM shows WHERE id = :id")
    fun show(id: Long): Flow<ShowEntity?>

    @Query("SELECT * FROM shows WHERE id = :id")
    suspend fun showNow(id: Long): ShowEntity?

    @Query("SELECT * FROM shows WHERE feedUrl = :feedUrl")
    suspend fun byFeedUrl(feedUrl: String): ShowEntity?

    /** The show at [feedUrl] now, or else the one that moved from there. */
    @Query(
        """
        SELECT * FROM shows
        WHERE feedUrl = :feedUrl OR instr(char(10) || formerUrls || char(10), char(10) || :feedUrl || char(10)) > 0
        ORDER BY feedUrl = :feedUrl DESC, followed DESC, id LIMIT 1
        """,
    )
    suspend fun byAnyFeedUrl(feedUrl: String): ShowEntity?

    @Query("UPDATE shows SET formerUrls = :formerUrls WHERE id = :id")
    suspend fun setFormerUrls(id: Long, formerUrls: String)

    @Query("SELECT feedUrl, formerUrls FROM shows WHERE followed = 1")
    fun followedAddresses(): Flow<List<FeedAddresses>>

    @Insert
    suspend fun insert(show: ShowEntity): Long

    /** A feed that hadn't changed: only when it was checked moves on, nothing else about the show. */
    @Query("UPDATE shows SET refreshedAt = :now WHERE id = :id")
    suspend fun setRefreshedAt(id: Long, now: Long)

    @Update
    suspend fun update(show: ShowEntity)

    /** Unfollowing also turns off the show's notifications and its auto-download choice, so following again starts fresh. */
    @Query(
        """
        UPDATE shows SET followed = :followed,
            followedAt = CASE WHEN :followed THEN :now ELSE followedAt END,
            notifyNew = CASE WHEN :followed THEN notifyNew ELSE 0 END,
            autoDownload = CASE WHEN :followed THEN autoDownload ELSE NULL END,
            autoDownloadPaused = CASE WHEN :followed THEN autoDownloadPaused ELSE 0 END
        WHERE id = :id
        """,
    )
    suspend fun setFollowed(id: Long, followed: Boolean, now: Long)

    /** Follows a show again as if it had never been unfollowed, with the choices made for it. */
    @Query(
        """
        UPDATE shows SET followed = 1, followedAt = :followedAt, notifyNew = :notifyNew,
            autoDownload = :autoDownload, autoDownloadPaused = :autoDownloadPaused
        WHERE id = :id
        """,
    )
    suspend fun restoreFollowed(id: Long, followedAt: Long?, notifyNew: Boolean, autoDownload: Boolean?, autoDownloadPaused: Boolean)

    @Query("UPDATE shows SET followedAt = :followedAt WHERE id = :id")
    suspend fun setFollowedAt(id: Long, followedAt: Long)

    @Query("UPDATE shows SET notifyNew = :notify WHERE id = :id")
    suspend fun setNotifyNew(id: Long, notify: Boolean)

    @Query("UPDATE shows SET autoDownload = :autoDownload, autoDownloadPaused = 0 WHERE id = :id")
    suspend fun setAutoDownload(id: Long, autoDownload: Boolean?)

    @Query("UPDATE shows SET autoDownloadPaused = :paused WHERE id = :id")
    suspend fun setAutoDownloadPaused(id: Long, paused: Boolean)

    @Query("UPDATE shows SET autoDownloadPaused = 0 WHERE id = (SELECT showId FROM episodes WHERE id = :episodeId) AND autoDownloadPaused = 1")
    suspend fun resumeAutoDownloadForEpisode(episodeId: Long)

    /** Shows you looked at but never followed, played, saved, or downloaded, so they don't pile up. */
    @Query(
        """
        DELETE FROM shows WHERE followed = 0 AND refreshedAt < :before
            AND NOT EXISTS (SELECT 1 FROM episodes e WHERE e.showId = shows.id AND (e.lastPlayedAt IS NOT NULL OR e.played = 1 OR e.savedAt IS NOT NULL OR e.downloadedAt IS NOT NULL))
        """,
    )
    suspend fun deleteUnused(before: Long)
}

/** Where a show's feed is, and where it has been (see [ShowEntity.formerUrls]). */
data class FeedAddresses(val feedUrl: String, val formerUrls: String?)

data class PlayedDownload(val id: Long, val playedAt: Long)

data class BackupEpisodeRow(
    val feedUrl: String,
    val guid: String,
    val played: Boolean,
    val positionMs: Long,
    val lastPlayedAt: Long?,
    val savedAt: Long?,
)

data class QueueRefRow(val id: Long, val feedUrl: String, val guid: String)

@Dao
interface EpisodeDao {
    @Query("SELECT id FROM episodes WHERE showId = :showId AND instr(lower(description), lower(:term)) > 0")
    fun matchingNotes(showId: Long, term: String): Flow<List<Long>>


    @Query("SELECT id FROM episodes WHERE showId = :showId AND played = 0 AND publishedAt < :before")
    suspend fun unplayedBefore(showId: Long, before: Long): List<Long>

    @Query("UPDATE episodes SET played = 1, positionMs = 0, lastPlayedAt = :now WHERE showId = :showId AND played = 0 AND publishedAt < :before")
    suspend fun markBefore(showId: Long, before: Long, now: Long)

    @Query("SELECT * FROM episodes WHERE showId = :showId ORDER BY publishedAt DESC, id DESC")
    fun forShow(showId: Long): Flow<List<EpisodeEntity>>

    /**
     * [forShow] without the show notes, which a show's episode list never shows: they're most of
     * the data, a whole back catalogue's worth, read again on every change to episodes (a saved
     * position every few seconds while something plays) and kept while the page is open.
     * Lists every column but description; one added to [EpisodeEntity] belongs here too.
     */
    @Query(
        """
        SELECT
        id, showId, guid, title, NULL AS description, publishedAt, durationMs, audioUrl, audioType,
        audioBytes, imageUrl, link, season, number, type, chaptersUrl, transcriptUrl, transcriptType,
        videoUrl, videoType, isNew, played, positionMs, lastPlayedAt, savedAt, downloadedAt,
        downloadBytes, downloadedUrl, autoDownloaded
        FROM episodes WHERE showId = :showId ORDER BY publishedAt DESC, id DESC
        """,
    )
    fun forShowList(showId: Long): Flow<List<EpisodeEntity>>

    @Query("SELECT * FROM episodes WHERE showId = :showId")
    suspend fun forShowNow(showId: Long): List<EpisodeEntity>

    @Query("SELECT * FROM episodes WHERE id = :id")
    fun episode(id: Long): Flow<EpisodeEntity?>

    @Query("SELECT * FROM episodes WHERE id = :id")
    suspend fun episodeNow(id: Long): EpisodeEntity?

    @Query("SELECT e.*, s.title AS showTitle, s.imageUrl AS showImageUrl FROM episodes e JOIN shows s ON s.id = e.showId WHERE e.id = :id")
    fun withShow(id: Long): Flow<EpisodeWithShow?>

    // A serial archive or refresh can exceed the SQLite bind parameter limit on older devices.
    @Transaction
    suspend fun withShowNow(ids: List<Long>): List<EpisodeWithShow> =
        ids.distinct().chunked(900).flatMap { withShowBatch(it) }

    @Query("SELECT e.*, s.title AS showTitle, s.imageUrl AS showImageUrl FROM episodes e JOIN shows s ON s.id = e.showId WHERE e.id IN (:ids)")
    suspend fun withShowBatch(ids: List<Long>): List<EpisodeWithShow>

    @Query("SELECT id FROM episodes WHERE id IN (:ids) AND downloadedAt IS NULL")
    fun pendingDownloads(ids: List<Long>): Flow<List<Long>>

    /** The same episodes as they change, in no particular order. */
    @Query("SELECT e.*, s.title AS showTitle, s.imageUrl AS showImageUrl FROM episodes e JOIN shows s ON s.id = e.showId WHERE e.id IN (:ids)")
    fun withShows(ids: List<Long>): Flow<List<EpisodeWithShow>>

    /** What keeps playing after an episode: New's unplayed episodes, in New's order. */
    @Query(
        """
        SELECT e.id FROM episodes e JOIN shows s ON s.id = e.showId
        WHERE s.followed = 1 AND e.isNew = 1 AND e.played = 0 AND e.publishedAt >= :since
        ORDER BY e.publishedAt DESC, e.id DESC
        """,
    )
    suspend fun unplayedNewIds(since: Long): List<Long>

    /**
     * Where you stopped, and that you listened just now (for History). One marked played while it
     * plays stays so. Saving the same place again (an episode left paused as you switch to another)
     * isn't listening, so it doesn't bring the episode back into a cleared History.
     */
    @Query(
        """
        UPDATE episodes SET positionMs = :positionMs,
            lastPlayedAt = CASE WHEN positionMs = :positionMs AND lastPlayedAt IS NOT NULL THEN lastPlayedAt ELSE :now END
        WHERE id = :id AND played = 0
        """,
    )
    suspend fun savePosition(id: Long, positionMs: Long, now: Long)

    /** Listening to a played episode again: it's in progress, from [positionMs]. */
    @Query("UPDATE episodes SET played = 0, positionMs = :positionMs, lastPlayedAt = :now WHERE id = :id")
    suspend fun startAgain(id: Long, positionMs: Long, now: Long)

    /** Your state on an episode, put back as it was (Undo). */
    @Query("UPDATE episodes SET played = :played, positionMs = :positionMs, lastPlayedAt = :lastPlayedAt WHERE id = :id")
    suspend fun setState(id: Long, played: Boolean, positionMs: Long, lastPlayedAt: Long?)

    /** Played to the end. */
    @Query("UPDATE episodes SET played = 1, positionMs = 0, lastPlayedAt = :now WHERE id = :id")
    suspend fun finish(id: Long, now: Long)

    /** The length the player found: feeds leave it out, or give one without the ads put in since. */
    @Query("SELECT durationMs FROM episodes WHERE id = :id")
    fun durationOf(id: Long): Flow<Long?>

    @Query("UPDATE episodes SET durationMs = :durationMs WHERE id = :id AND durationMs IS NOT :durationMs")
    suspend fun setDuration(id: Long, durationMs: Long)

    /** The New tab: new episodes of followed shows published since [since], newest first. */
    @Query(
        """
        SELECT e.*, s.title AS showTitle, s.imageUrl AS showImageUrl FROM episodes e JOIN shows s ON s.id = e.showId
        WHERE s.followed = 1 AND e.isNew = 1 AND e.publishedAt >= :since
        ORDER BY e.publishedAt DESC, e.id DESC
        """,
    )
    fun newEpisodes(since: Long): Flow<List<EpisodeWithShow>>

    /**
     * History: everything you've started or played, most recent first, since it was last cleared
     * ([clearedAt]). An episode put back to unplayed, with no place kept, isn't part of it.
     */
    @Query(
        """
        SELECT e.*, s.title AS showTitle, s.imageUrl AS showImageUrl FROM episodes e JOIN shows s ON s.id = e.showId
        WHERE e.lastPlayedAt > :clearedAt AND (e.played = 1 OR e.positionMs > 0)
        ORDER BY e.lastPlayedAt DESC, e.publishedAt DESC
        """,
    )
    fun history(clearedAt: Long): Flow<List<EpisodeWithShow>>

    /** Episodes of followed shows whose titles contain [query], for search's "In your shows". */
    @Query(
        """
        SELECT e.*, s.title AS showTitle, s.imageUrl AS showImageUrl FROM episodes e JOIN shows s ON s.id = e.showId
        WHERE s.followed = 1 AND e.title LIKE '%' || :query || '%' ESCAPE '\'
        ORDER BY e.publishedAt DESC LIMIT 20
        """,
    )
    suspend fun search(query: String): List<EpisodeWithShow>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(episodes: List<EpisodeEntity>): List<Long>

    @Update
    suspend fun update(episodes: List<EpisodeEntity>)

    @Query("DELETE FROM episodes WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    /**
     * Played episodes' audio addresses, for letting go of copies kept for transcripts. Leaves out
     * any address an episode still has downloaded (the same audio can be in two shows). The
     * downloaded addresses are listed once, not looked up again for every played episode: this
     * runs for the whole time the app is alive, again on every change to episodes.
     */
    @Query(
        """
        SELECT DISTINCT audioUrl FROM episodes WHERE played = 1 AND downloadedAt IS NULL
            AND audioUrl NOT IN (SELECT COALESCE(downloadedUrl, audioUrl) FROM episodes WHERE downloadedAt IS NOT NULL)
        """,
    )
    fun playedTransientAudioUrls(): Flow<List<String>>

    /**
     * Downloaded episodes played since they were downloaded, for Remove played downloads. Saved
     * episodes are kept, and so is a played episode downloaded again to hear it once more.
     */
    @Query("""
        SELECT id, lastPlayedAt AS playedAt FROM episodes
        WHERE played = 1 AND savedAt IS NULL AND lastPlayedAt >= downloadedAt
        ORDER BY lastPlayedAt, id
    """)
    fun playedAutoRemovableDownloads(): Flow<List<PlayedDownload>>

    @Query("SELECT e.*, s.title AS showTitle, s.imageUrl AS showImageUrl FROM episodes e JOIN shows s ON s.id = e.showId WHERE e.savedAt IS NOT NULL ORDER BY e.savedAt DESC, e.publishedAt DESC")
    fun savedEpisodes(): Flow<List<EpisodeWithShow>>

    @Query("SELECT COUNT(*) FROM episodes WHERE savedAt IS NOT NULL")
    fun savedCount(): Flow<Int>

    @Query("UPDATE episodes SET savedAt = :savedAt WHERE id = :id")
    suspend fun setSaved(id: Long, savedAt: Long?)

    @Query("SELECT e.*, s.title AS showTitle, s.imageUrl AS showImageUrl FROM episodes e JOIN shows s ON s.id = e.showId WHERE e.downloadedAt IS NOT NULL ORDER BY e.downloadedAt DESC, e.publishedAt DESC")
    fun downloadedEpisodes(): Flow<List<EpisodeWithShow>>

    @Query("SELECT * FROM episodes WHERE downloadedAt IS NOT NULL")
    suspend fun downloadedEpisodesNow(): List<EpisodeEntity>

    @Query("SELECT COUNT(*) FROM episodes WHERE downloadedAt IS NOT NULL")
    fun downloadedCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(downloadBytes), 0) FROM episodes WHERE downloadedAt IS NOT NULL")
    fun downloadedBytes(): Flow<Long>

    @Query("UPDATE episodes SET downloadedAt = :downloadedAt, downloadBytes = :downloadBytes, autoDownloaded = :autoDownloaded, downloadedUrl = :url WHERE id = :id")
    suspend fun setDownloaded(id: Long, downloadedAt: Long?, downloadBytes: Long?, autoDownloaded: Boolean, url: String? = null)

    @Query("UPDATE episodes SET downloadedAt = NULL, downloadedUrl = NULL, downloadBytes = NULL, autoDownloaded = 0 WHERE downloadedAt IS NOT NULL")
    suspend fun clearAllDownloads()

    @Query("SELECT COUNT(*) FROM (SELECT played, positionMs FROM episodes WHERE showId = :showId AND downloadedAt IS NOT NULL AND autoDownloaded = 1 ORDER BY downloadedAt DESC, id DESC LIMIT 5) WHERE played = 0 AND positionMs = 0")
    suspend fun unplayedAutoDownloadedCount(showId: Long): Int

    @Query("SELECT COUNT(*) FROM episodes WHERE COALESCE(downloadedUrl, audioUrl) = :audioUrl AND downloadedAt IS NOT NULL AND id != :excludeId")
    suspend fun countOtherDownloadsWithUrl(audioUrl: String, excludeId: Long): Int

    @Query("UPDATE episodes SET played = :played, positionMs = 0, lastPlayedAt = CASE WHEN :played THEN :now ELSE lastPlayedAt END WHERE id = :id")
    suspend fun setPlayed(id: Long, played: Boolean, now: Long)

    @Query("UPDATE episodes SET played = 1, positionMs = 0 WHERE id IN (:ids)")
    suspend fun markPlayed(ids: List<Long>)

    /** Forgets when episodes were played up to [clearedAt], so a backup's own times take their place. */
    @Query("UPDATE episodes SET lastPlayedAt = NULL WHERE lastPlayedAt <= :clearedAt")
    suspend fun forgetPlayedUntil(clearedAt: Long)

    @Query(
        """SELECT s.feedUrl AS feedUrl, e.guid AS guid, e.played AS played, e.positionMs AS positionMs,
             e.lastPlayedAt AS lastPlayedAt, e.savedAt AS savedAt
           FROM episodes e JOIN shows s ON s.id = e.showId
           WHERE e.played = 1 OR e.positionMs > 0 OR e.lastPlayedAt IS NOT NULL OR e.savedAt IS NOT NULL""",
    )
    suspend fun episodesWithStateNow(): List<BackupEpisodeRow>

    @Query("SELECT e.id AS id, s.feedUrl AS feedUrl, e.guid AS guid FROM episodes e JOIN shows s ON s.id = e.showId WHERE e.id IN (:ids)")
    suspend fun queueRefs(ids: List<Long>): List<QueueRefRow>

    @Query("SELECT * FROM episodes WHERE showId = :showId AND guid = :guid LIMIT 1")
    suspend fun byShowAndGuid(showId: Long, guid: String): EpisodeEntity?
}

@Dao
interface ChapterDao {
    @Query("SELECT * FROM chapters WHERE episodeId = :episodeId ORDER BY startMs")
    fun forEpisode(episodeId: Long): Flow<List<ChapterEntity>>

    /** Every chapter stored for a show's episodes, so a feed read can leave the unchanged ones alone. */
    @Query("SELECT c.* FROM chapters c JOIN episodes e ON e.id = c.episodeId WHERE e.showId = :showId")
    suspend fun forShowNow(showId: Long): List<ChapterEntity>

    @Query("SELECT COUNT(*) FROM chapters WHERE episodeId = :episodeId")
    suspend fun count(episodeId: Long): Int

    @Query("SELECT source FROM chapters WHERE episodeId = :episodeId LIMIT 1")
    suspend fun source(episodeId: Long): String?

    @Query("DELETE FROM chapters WHERE episodeId = :episodeId")
    suspend fun clear(episodeId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(chapters: List<ChapterEntity>)

    @Transaction
    suspend fun replace(episodeId: Long, chapters: List<ChapterEntity>) {
        clear(episodeId)
        insert(chapters)
    }

    /** Puts in [chapters] unless the episode already has chapters from a source as good or better. */
    @Transaction
    suspend fun offer(episodeId: Long, chapters: List<ChapterEntity>): Boolean {
        val incoming = chapters.firstOrNull()?.source ?: return false
        if (ChapterEntity.rank(source(episodeId)) >= ChapterEntity.rank(incoming)) return false
        replace(episodeId, chapters)
        return true
    }
}

@Dao
interface TranscriptDao {
    @Query("SELECT * FROM transcripts WHERE episodeId = :episodeId")
    fun transcript(episodeId: Long): Flow<TranscriptEntity?>

    @Query("SELECT * FROM transcripts WHERE episodeId = :episodeId")
    suspend fun transcriptNow(episodeId: Long): TranscriptEntity?

    @Query("SELECT * FROM transcript_lines WHERE episodeId = :episodeId ORDER BY position")
    fun lines(episodeId: Long): Flow<List<TranscriptLineEntity>>

    @Query("SELECT * FROM transcript_lines WHERE episodeId = :episodeId ORDER BY position")
    suspend fun linesNow(episodeId: Long): List<TranscriptLineEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(transcript: TranscriptEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLines(lines: List<TranscriptLineEntity>)

    @Query("DELETE FROM transcript_lines WHERE episodeId = :episodeId")
    suspend fun clearLines(episodeId: Long)

    @Query("DELETE FROM transcripts WHERE episodeId = :episodeId")
    suspend fun delete(episodeId: Long)

    @Query("UPDATE transcripts SET adsChecked = 1 WHERE episodeId = :episodeId")
    suspend fun setAdsChecked(episodeId: Long)

    @Query("UPDATE transcripts SET chaptersChecked = 1 WHERE episodeId = :episodeId")
    suspend fun setChaptersChecked(episodeId: Long)

    /** Takes away an episode's transcript and its lines. */
    @Transaction
    suspend fun remove(episodeId: Long) {
        clearLines(episodeId)
        delete(episodeId)
    }

    /** Replaces an episode's transcript and all its lines at once. */
    @Transaction
    suspend fun replace(transcript: TranscriptEntity, lines: List<TranscriptLineEntity>) {
        clearLines(transcript.episodeId)
        upsert(transcript)
        insertLines(lines)
    }
}

@Dao
interface AdDao {
    @Query("SELECT * FROM ad_marks WHERE episodeId = :episodeId ORDER BY startMs")
    fun marks(episodeId: Long): Flow<List<AdMarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(marks: List<AdMarkEntity>)

    @Query("DELETE FROM ad_marks WHERE episodeId = :episodeId AND kind = :kind")
    suspend fun clear(episodeId: Long, kind: String)

    @Query("DELETE FROM ad_marks WHERE episodeId = :episodeId AND startMs = :startMs AND kind = :kind")
    suspend fun delete(episodeId: Long, startMs: Long, kind: String)

    /** Replaces the ad breaks Gemini Nano found for an episode. */
    @Transaction
    suspend fun replaceModel(episodeId: Long, marks: List<AdMarkEntity>) {
        clear(episodeId, AdMarkEntity.KIND_MODEL)
        insert(marks)
    }
}
