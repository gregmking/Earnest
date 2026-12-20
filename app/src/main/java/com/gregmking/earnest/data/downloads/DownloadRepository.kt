package com.gregmking.earnest.data.downloads

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.work.WorkInfo
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

enum class DownloadStatus { Queued, WaitingForNetwork, WaitingForUnmetered, Running, Failed }
internal enum class Connection { Unknown, Offline, Metered, Unmetered }
data class DownloadTask(val id: String, val status: DownloadStatus, val progress: Float)

internal fun downloadStatus(state: WorkInfo.State, required: NetworkType, network: Connection): DownloadStatus? =
    when (state) {
        WorkInfo.State.SUCCEEDED, WorkInfo.State.CANCELLED -> null
        WorkInfo.State.FAILED -> DownloadStatus.Failed
        WorkInfo.State.RUNNING -> DownloadStatus.Running
        else -> when {
            network == Connection.Offline -> DownloadStatus.WaitingForNetwork
            network == Connection.Metered && required == NetworkType.UNMETERED -> DownloadStatus.WaitingForUnmetered
            else -> DownloadStatus.Queued
        }
    }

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

    private val hidden = context.getSharedPreferences("dismissed_downloads", Context.MODE_PRIVATE)
    private val dismissed = MutableStateFlow(hidden.getStringSet("ids", emptySet()).orEmpty())

    // Storage and backoff can delay work too. Only report a network constraint when known.
    private val connectivity = callbackFlow {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        fun publish() {
            val network = manager?.activeNetwork
            trySend(when {
                manager == null -> Connection.Unknown
                network == null -> Connection.Offline
                manager.isActiveNetworkMetered -> Connection.Metered
                else -> Connection.Unmetered
            })
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = publish()
            override fun onLost(network: Network) = publish()
        }
        try {
            manager?.registerDefaultNetworkCallback(callback)
            publish()
        } catch (_: RuntimeException) {
            trySend(Connection.Unknown)
        }
        awaitClose {
            try {
                manager?.unregisterNetworkCallback(callback)
            } catch (_: IllegalArgumentException) {
                // Registration failed or the system already unregistered the callback.
            }
        }
    }.distinctUntilChanged()

    val tasks: StateFlow<Map<Long, DownloadTask>> by lazy {
        combine(workManager.getWorkInfosByTagFlow(TAG_DOWNLOAD), connectivity, dismissed) { infos, network, ignored ->
            val result = mutableMapOf<Long, DownloadTask>()
            for (info in infos) {
                val id = episodeIdOf(info.tags) ?: continue
                val status = downloadStatus(info.state, info.constraints.requiredNetworkType, network) ?: continue
                if (status == DownloadStatus.Failed && (info.id.toString() in ignored || id in result)) continue
                result[id] = DownloadTask(info.id.toString(), status, info.progress.getFloat(KEY_PROGRESS, 0f))
            }
            result.toMap()
        }.stateIn(scope, SharingStarted.Eagerly, emptyMap())
    }

    private fun dismissFailures(ids: Set<String>) {
        if (ids.isEmpty()) return
        dismissed.update { it + ids }
        hidden.edit().putStringSet("ids", dismissed.value).apply()
    }

    suspend fun retry(id: Long) = enqueue(id, wifiOnly = settings.downloadOnWifiOnly.first())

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
        val underway = tasks.value[episodeId]?.status == DownloadStatus.Running
        workManager.enqueueUniqueWork(
            workName(episodeId),
            if (auto || underway) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    /** Cancels a queued or in-progress download. */
    fun cancel(episodeId: Long) {
        val task = tasks.value[episodeId]
        if (task?.status == DownloadStatus.Failed) dismissFailures(setOf(task.id))
        else workManager.cancelUniqueWork(workName(episodeId))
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
        dismissFailures(tasks.value.values.filter { it.status == DownloadStatus.Failed }.map { it.id }.toSet())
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
