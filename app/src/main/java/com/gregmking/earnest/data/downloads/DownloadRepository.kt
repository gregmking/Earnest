package com.gregmking.earnest.data.downloads

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.gregmking.earnest.data.db.EpisodeDao
import com.gregmking.earnest.data.db.ShowDao
import com.gregmking.earnest.di.ApplicationScope
import com.gregmking.earnest.settings.SettingsRepository
import com.gregmking.earnest.transcription.EpisodeAudio
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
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
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    private val workManager get() = WorkManager.getInstance(context)

    /**
     * Active or queued downloads, mapping episodeId to progress (0f = queued/indeterminate, 0..1f = progress).
     * Read from WorkManager, so downloads waiting for Wi-Fi or carried over from before a restart show too.
     * Lazy: this repository is created while the app itself is still being set up, before WorkManager can be.
     */
    val activeProgress: StateFlow<Map<Long, Float>> by lazy {
        workManager.getWorkInfosByTagFlow(TAG_DOWNLOAD)
            .map { infos ->
                infos.asSequence()
                    .filter { !it.state.isFinished }
                    .mapNotNull { info -> episodeIdOf(info.tags)?.let { it to info.progress.getFloat(KEY_PROGRESS, 0f) } }
                    .toMap()
            }
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.Eagerly, emptyMap())
    }

    /** Queues an offline download for [episodeId]. Manual downloads work on any connection unless [wifiOnly] is set. */
    fun enqueue(episodeId: Long, auto: Boolean = false, wifiOnly: Boolean = false) {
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
            .addTag(EPISODE_TAG_PREFIX + episodeId)
            .build()
        // Asking by hand takes over an auto-download still waiting for Wi-Fi, but never restarts one
        // that's already under way.
        val underway = (activeProgress.value[episodeId] ?: 0f) > 0f
        workManager.enqueueUniqueWork(
            workName(episodeId),
            if (auto || underway) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    /** Cancels a queued or in-progress download. */
    fun cancel(episodeId: Long) {
        workManager.cancelUniqueWork(workName(episodeId))
    }

    /** Removes a downloaded episode's local audio file and clears its downloaded state. */
    suspend fun remove(episodeId: Long) = withContext(Dispatchers.IO) {
        cancel(episodeId)
        val ep = episodes.episodeNow(episodeId)
        if (ep != null && episodes.countOtherDownloadsWithUrl(ep.playbackUrl, ep.id) == 0) {
            audio.delete(ep.playbackUrl)
        }
        episodes.setDownloaded(episodeId, downloadedAt = null, downloadBytes = null, autoDownloaded = false)
    }

    /** Cancels active downloads and deletes every downloaded audio copy. */
    suspend fun clearAll() = withContext(Dispatchers.IO) {
        workManager.cancelAllWorkByTag(TAG_DOWNLOAD)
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
            if (!show.followed || !enabled || show.autoDownloadPaused) continue
            val unplayedAuto = episodes.unplayedAutoDownloadedCount(showId)
            if (unplayedAuto >= AUTO_PAUSE_THRESHOLD) {
                shows.setAutoDownloadPaused(showId, true)
                continue
            }
            enqueue(episode.id, auto = true, wifiOnly = wifiOnly)
        }
    }

    /** Reconciles DB download flags with files actually present on disk. */
    suspend fun reconcile() = withContext(Dispatchers.IO) {
        for (ep in episodes.downloadedEpisodesNow()) {
            if (audio.copyOf(ep.playbackUrl) == null) {
                episodes.setDownloaded(ep.id, downloadedAt = null, downloadBytes = null, autoDownloaded = false)
            }
        }
    }

    companion object {
        const val TAG_DOWNLOAD = "earnest-download"
        /** Worker progress key: 0..1 once the size is known. */
        const val KEY_PROGRESS = "progress"
        private const val EPISODE_TAG_PREFIX = "earnest-download-episode:"
        /** Quietly pause auto-downloading for a show after this many consecutive unplayed auto-downloads. */
        const val AUTO_PAUSE_THRESHOLD = 5

        fun workName(episodeId: Long) = "download-$episodeId"

        private fun episodeIdOf(tags: Set<String>): Long? =
            tags.firstNotNullOfOrNull { tag -> tag.takeIf { it.startsWith(EPISODE_TAG_PREFIX) }?.removePrefix(EPISODE_TAG_PREFIX)?.toLongOrNull() }
    }
}
