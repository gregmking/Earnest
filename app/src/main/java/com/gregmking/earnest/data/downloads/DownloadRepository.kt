package com.gregmking.earnest.data.downloads

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.gregmking.earnest.data.db.EpisodeDao
import com.gregmking.earnest.data.db.ShowDao
import com.gregmking.earnest.settings.SettingsRepository
import com.gregmking.earnest.transcription.EpisodeAudio
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.withContext

/**
 * Manages offline episode downloads and smart auto-download for followed shows.
 *
 * Audio files live in [EpisodeAudio] so [com.gregmking.earnest.playback.PlaybackService] plays
 * local copies automatically whenever present and on-device transcription can reuse them directly.
 */
@Singleton
class DownloadRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val episodes: EpisodeDao,
    private val shows: ShowDao,
    private val audio: EpisodeAudio,
    private val settings: SettingsRepository,
) {
    private val _activeProgress = MutableStateFlow<Map<Long, Float>>(emptyMap())

    /** Active or queued downloads, mapping episodeId to progress (0f = queued/indeterminate, 0..1f = progress). */
    val activeProgress: StateFlow<Map<Long, Float>> = _activeProgress.asStateFlow()

    /** Queues an offline download for [episodeId]. Manual downloads work on any connection unless [wifiOnly] is set. */
    fun enqueue(episodeId: Long, auto: Boolean = false, wifiOnly: Boolean = false) {
        _activeProgress.update { it + (episodeId to (it[episodeId] ?: 0f)) }
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(
                workDataOf(
                    DownloadWorker.KEY_EPISODE_ID to episodeId,
                    DownloadWorker.KEY_AUTO to auto,
                ),
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .setRequiresStorageNotLow(true)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .addTag(TAG_DOWNLOAD)
            .addTag(episodeTag(episodeId))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            workName(episodeId),
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    /** Cancels a queued or in-progress download. */
    fun cancel(episodeId: Long) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(episodeId))
        _activeProgress.update { it - episodeId }
    }

    /** Removes a downloaded episode's local audio file and clears its downloaded state. */
    suspend fun remove(episodeId: Long) = withContext(Dispatchers.IO) {
        cancel(episodeId)
        val ep = episodes.episodeNow(episodeId)
        if (ep != null && episodes.countOtherDownloadsWithUrl(ep.audioUrl, ep.id) == 0) {
            audio.delete(ep.audioUrl)
        }
        episodes.setDownloaded(episodeId, downloadedAt = null, downloadBytes = null, autoDownloaded = false)
    }

    /** Cancels active downloads and deletes every downloaded audio copy. */
    suspend fun clearAll() = withContext(Dispatchers.IO) {
        WorkManager.getInstance(context).cancelAllWorkByTag(TAG_DOWNLOAD)
        _activeProgress.value = emptyMap()
        audio.clear()
        episodes.clearAllDownloads()
    }

    /**
     * Checks newly arrived episodes after a feed refresh and enqueues auto-downloads for eligible
     * shows, respecting Wi-Fi-only settings and quietly pausing shows with 5+ unplayed auto-downloads.
     */
    suspend fun enqueueAutoDownloads(newEpisodeIds: List<Long>) {
        if (newEpisodeIds.isEmpty()) return
        val globalAuto = settings.autoDownload.first()
        val wifiOnly = settings.downloadOnWifiOnly.first()
        val incoming = episodes.withShowNow(newEpisodeIds)
            .map { it.episode }
            .filter { !it.played && !it.isDownloaded }
            // At most the newest arriving episode per show on one refresh so a feed hiccup never floods storage.
            .groupBy { it.showId }
            .mapValues { (_, list) -> list.maxBy { it.publishedAt } }

        for ((showId, episode) in incoming) {
            val show = shows.showNow(showId) ?: continue
            val enabled = show.autoDownload ?: globalAuto
            if (!enabled || show.autoDownloadPaused) continue
            val unplayedAuto = episodes.unplayedAutoDownloadedCount(showId)
            if (unplayedAuto >= AUTO_PAUSE_THRESHOLD) {
                shows.setAutoDownloadPaused(showId, true)
                continue
            }
            enqueue(episode.id, auto = true, wifiOnly = wifiOnly)
        }
    }

    /** Reconciles DB download flags with files on disk and restores queued WorkManager jobs after process restart. */
    suspend fun reconcile() = withContext(Dispatchers.IO) {
        for (ep in episodes.downloadedEpisodesNow()) {
            if (audio.copyOf(ep.audioUrl) == null) {
                episodes.setDownloaded(ep.id, downloadedAt = null, downloadBytes = null, autoDownloaded = false)
            }
        }
        runCatching {
            val infos = WorkManager.getInstance(context).getWorkInfosByTag(TAG_DOWNLOAD).await()
            val pendingIds = infos.mapNotNull { info ->
                if (info.state == WorkInfo.State.ENQUEUED || info.state == WorkInfo.State.RUNNING) {
                    info.tags.firstNotNullOfOrNull { tag -> tag.removePrefix(EPISODE_TAG_PREFIX).takeIf { it != tag }?.toLongOrNull() }
                } else null
            }
            if (pendingIds.isNotEmpty()) {
                _activeProgress.update { current ->
                    pendingIds.fold(current) { acc, id -> if (id in acc) acc else acc + (id to 0f) }
                }
            }
        }
    }

    internal fun reportProgress(episodeId: Long, progress: Float) {
        _activeProgress.update { it + (episodeId to progress.coerceIn(0f, 1f)) }
    }

    internal fun markFinished(episodeId: Long) {
        _activeProgress.update { it - episodeId }
    }

    companion object {
        const val TAG_DOWNLOAD = "earnest-download"
        private const val EPISODE_TAG_PREFIX = "ep:"
        /** Quietly pause auto-downloading for a show after this many consecutive unplayed auto-downloads. */
        const val AUTO_PAUSE_THRESHOLD = 5

        fun workName(episodeId: Long) = "download-$episodeId"
        fun episodeTag(episodeId: Long) = "$EPISODE_TAG_PREFIX$episodeId"
    }
}
