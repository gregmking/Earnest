package com.gregmking.earnest.data.downloads

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.gregmking.earnest.data.db.EpisodeDao
import com.gregmking.earnest.data.db.ShowDao
import com.gregmking.earnest.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import com.gregmking.earnest.transcription.EpisodeAudio
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Downloads a single episode's audio to local storage for offline playback. */
@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val episodes: EpisodeDao,
    private val shows: ShowDao,
    private val settings: SettingsRepository,
    private val audio: EpisodeAudio,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val episodeId = inputData.getLong(KEY_EPISODE_ID, -1L)
        if (episodeId <= 0L) return Result.failure()
        val auto = inputData.getBoolean(KEY_AUTO, false)

        val episode = episodes.episodeNow(episodeId) ?: return Result.failure()
        if (episode.isDownloaded && audio.copyOf(episode.playbackUrl) != null) return Result.success()

        // A Wi-Fi constraint may keep this job pending long after the refresh that queued it.
        if (auto) {
            val show = shows.showNow(episode.showId) ?: return Result.success()
            if (episode.played || !show.followed || show.autoDownloadPaused ||
                !(show.autoDownload ?: settings.autoDownload.first())
            ) return Result.success()
            if (episodes.unplayedAutoDownloadedCount(show.id) >= DownloadRepository.AUTO_PAUSE_THRESHOLD) {
                shows.setAutoDownloadPaused(show.id, true)
                return Result.success()
            }
        }

        return try {
            val file = coroutineScope {
                // WorkManager carries progress to the screens; a slow write is overtaken by the next.
                val progress = MutableStateFlow(0f)
                val reporter = launch { progress.collectLatest { setProgress(workDataOf(DownloadRepository.KEY_PROGRESS to it)) } }
                audio.download(episode.audioUrl) { progress.value = it }.also { reporter.cancel() }
            }
            episodes.setDownloaded(
                id = episodeId,
                downloadedAt = System.currentTimeMillis(),
                downloadBytes = file.length(),
                autoDownloaded = auto,
                url = episode.audioUrl,
            )
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        } catch (_: Exception) {
            Result.failure()
        }
    }

    companion object {
        const val KEY_EPISODE_ID = "episode_id"
        const val KEY_AUTO = "auto"
    }
}
