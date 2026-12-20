package com.gregmking.earnest.data.downloads

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.gregmking.earnest.data.db.EpisodeDao
import com.gregmking.earnest.transcription.EpisodeAudio
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.IOException
import kotlinx.coroutines.CancellationException

/** Downloads a single episode's audio to local storage for offline playback. */
@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val episodes: EpisodeDao,
    private val audio: EpisodeAudio,
    private val downloads: DownloadRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val episodeId = inputData.getLong(KEY_EPISODE_ID, -1L)
        if (episodeId <= 0L) return Result.failure()
        val auto = inputData.getBoolean(KEY_AUTO, false)

        val episode = episodes.episodeNow(episodeId) ?: run {
            downloads.markFinished(episodeId)
            return Result.failure()
        }
        val existing = audio.copyOf(episode.audioUrl)
        if (existing != null && episode.isDownloaded) {
            downloads.markFinished(episodeId)
            return Result.success()
        }

        return try {
            downloads.reportProgress(episodeId, 0f)
            val file = audio.download(episode.audioUrl) { progress ->
                downloads.reportProgress(episodeId, progress)
            }
            episodes.setDownloaded(
                id = episodeId,
                downloadedAt = System.currentTimeMillis(),
                downloadBytes = file.length(),
                autoDownloaded = auto,
            )
            downloads.markFinished(episodeId)
            Result.success()
        } catch (e: CancellationException) {
            downloads.markFinished(episodeId)
            throw e
        } catch (_: IOException) {
            if (runAttemptCount < 3) {
                downloads.reportProgress(episodeId, 0f)
                Result.retry()
            } else {
                downloads.markFinished(episodeId)
                Result.failure()
            }
        } catch (_: Exception) {
            downloads.markFinished(episodeId)
            Result.failure()
        }
    }

    companion object {
        const val KEY_EPISODE_ID = "episode_id"
        const val KEY_AUTO = "auto"
    }
}
