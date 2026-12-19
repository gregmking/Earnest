package com.gregmking.earnest.data.transcript

import com.gregmking.earnest.data.db.EpisodeEntity
import com.gregmking.earnest.data.db.TranscriptDao
import com.gregmking.earnest.data.db.TranscriptEntity
import com.gregmking.earnest.data.db.TranscriptLineEntity
import com.gregmking.earnest.data.network.await
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** A transcript as stored: its record and its lines so far. */
data class StoredTranscript(val transcript: TranscriptEntity, val lines: List<TranscriptLineEntity>)

/** How fetching a show's own transcript went. */
enum class FetchOutcome { Saved, Offline, Failed }

/**
 * Episode transcripts: the show's own, fetched from its feed's link the first time it's opened,
 * and ones transcribed on the phone. Either way they're kept here, and nothing about them leaves
 * the phone.
 */
@Singleton
class TranscriptRepository @Inject constructor(
    private val dao: TranscriptDao,
    private val client: OkHttpClient,
) {
    /** The episode's transcript and its lines, as they're saved; null if it has none yet. */
    fun transcript(episodeId: Long): Flow<StoredTranscript?> =
        combine(dao.transcript(episodeId), dao.lines(episodeId)) { t, lines -> t?.let { StoredTranscript(it, lines) } }

    suspend fun hasTranscript(episodeId: Long): Boolean = dao.transcriptNow(episodeId) != null

    /** Fetches and saves the show's own transcript for [episode], which must have one. */
    suspend fun fetchShowTranscript(episode: EpisodeEntity): FetchOutcome {
        val url = episode.transcriptUrl ?: return FetchOutcome.Failed
        val body = try {
            withContext(Dispatchers.IO) {
                client.newCall(Request.Builder().url(url).build()).await().use { response ->
                    if (response.isSuccessful) response.body.string() else null
                }
            } ?: return FetchOutcome.Failed
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            return FetchOutcome.Offline
        } catch (_: Exception) {
            return FetchOutcome.Failed
        }
        val parsed = withContext(Dispatchers.Default) { TranscriptFormats.parse(episode.transcriptType, body) }
            ?: return FetchOutcome.Failed
        save(episode.id, TranscriptEntity.SOURCE_SHOW, parsed.timed, parsed.lines)
        return FetchOutcome.Saved
    }

    /** Replaces the episode's transcript with [lines]. */
    suspend fun save(episodeId: Long, source: String, timed: Boolean, lines: List<TranscriptLine>, complete: Boolean = true, progress: Float = 1f) {
        dao.replace(
            TranscriptEntity(episodeId, source, timed, complete, progress, System.currentTimeMillis()),
            lines.mapIndexed { i, l -> TranscriptLineEntity(episodeId, i, l.startMs, l.endMs, l.speaker, l.text) },
        )
    }

    suspend fun delete(episodeId: Long) = dao.remove(episodeId)

    /** Takes away a transcript that was being made and never finished. */
    suspend fun dropUnfinished(episodeId: Long) {
        if (dao.transcriptNow(episodeId)?.complete == false) dao.remove(episodeId)
    }
}
