package com.gregmking.earnest.data.downloads

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.gregmking.earnest.R
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.data.db.EpisodeDao
import com.gregmking.earnest.data.db.EpisodeEntity
import com.gregmking.earnest.data.db.ShowDao
import com.gregmking.earnest.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import com.gregmking.earnest.transcription.EpisodeAudio
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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

        val before = audio.partialBytes(episode.audioUrl)
        return try {
            val file = coroutineScope {
                // WorkManager carries progress to the screens; a slow write is overtaken by the next.
                val progress = MutableStateFlow(0f)
                val reporter = launch {
                    var visible = !auto
                    progress.collectLatest {
                        setProgress(workDataOf(DownloadRepository.KEY_PROGRESS to it))
                        // One you asked for shows in a notification. Before Android 16 that also lets it run longer;
                        // from there on, one that runs out of time carries on in its next turn.
                        if (visible) visible = show(episode, it)
                    }
                }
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
            // As long as each try gets further, it's worth another.
            if (runAttemptCount < 3 || audio.partialBytes(episode.audioUrl) > before) Result.retry() else Result.failure()
        } catch (_: Exception) {
            Result.failure()
        }
    }

    /** False when the system won't have it, as when a retry starts with the app in the background; it downloads all the same. */
    private suspend fun show(episode: EpisodeEntity, fraction: Float): Boolean = try {
        setForeground(foregroundInfo(episode, fraction))
        true
    } catch (_: IllegalStateException) {
        currentCoroutineContext().ensureActive()
        false
    }

    private fun foregroundInfo(episode: EpisodeEntity, fraction: Float): ForegroundInfo {
        val context = applicationContext
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.downloading_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(AppIcons.Download)
            .setContentTitle(episode.title)
            .setContentText(context.getString(R.string.downloading))
            .setProgress(100, (fraction * 100).toInt(), fraction <= 0f)
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, context.getString(R.string.cancel), WorkManager.getInstance(context).createCancelPendingIntent(id))
            .build()
        // One each, clear of the new-episode notifications, which go by episode id.
        return ForegroundInfo(NOTIFICATION_BASE + (episode.id % NOTIFICATION_BASE).toInt(), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION_BASE = 1_000_000_000
        const val KEY_EPISODE_ID = "episode_id"
        const val KEY_AUTO = "auto"
    }
}
