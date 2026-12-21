package com.gregmking.earnest.data.downloads

import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.ExperimentalCoroutinesApi
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.work.WorkInfo
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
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
import com.gregmking.earnest.data.network.onMeteredNetwork
import com.gregmking.earnest.di.ApplicationScope
import com.gregmking.earnest.settings.SettingsRepository
import com.gregmking.earnest.transcription.EpisodeAudio
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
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
        WorkInfo.State.BLOCKED -> DownloadStatus.Queued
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

    @OptIn(ExperimentalCoroutinesApi::class)
    val tasks: StateFlow<Map<Long, DownloadTask>> by lazy {
        val work = workManager.getWorkInfosByTagFlow(TAG_DOWNLOAD)
            .onEach { infos ->
                if (dismissed.value.isNotEmpty()) {
                    // WorkManager prunes finished requests. Do not retain UUIDs forever.
                    val failures = infos.filter { it.state == WorkInfo.State.FAILED }.mapTo(hashSetOf()) { it.id.toString() }
                    changeDismissals { it.intersect(failures) }
                }
            }
            .stateIn(scope, SharingStarted.Eagerly, emptyList())
        val pending = work.map { infos ->
            infos.mapNotNull { info ->
                if (info.state.isFinished && info.state != WorkInfo.State.FAILED) null else episodeIdOf(info.tags)
            }.distinct().sorted()
        }.distinctUntilChanged().flatMapLatest { ids ->
            // Completed and removed episodes can still have WorkManager records.
            if (ids.isEmpty()) flowOf(emptySet())
            else combine(ids.chunked(900).map(episodes::pendingDownloads)) { batches ->
                batches.flatMapTo(hashSetOf()) { it }
            }.distinctUntilChanged()
        }
        val network = work.map { infos -> infos.any { it.state == WorkInfo.State.ENQUEUED } }
            .distinctUntilChanged()
            .flatMapLatest { waiting -> if (waiting) connectivity else flowOf(Connection.Unknown) }
        combine(work, pending, network, dismissed) { infos, eligible, connection, ignored ->
            val result = mutableMapOf<Long, DownloadTask>()
            for (info in infos) {
                val id = episodeIdOf(info.tags) ?: continue
                if (id !in eligible) continue
                val status = downloadStatus(info.state, info.constraints.requiredNetworkType, connection) ?: continue
                if (status == DownloadStatus.Failed && (info.id.toString() in ignored || id in result)) continue
                result[id] = DownloadTask(info.id.toString(), status, info.progress.getFloat(KEY_PROGRESS, 0f))
            }
            result.toMap()
        }.stateIn(scope, SharingStarted.Eagerly, emptyMap())
    }

    @Synchronized
    private fun changeDismissals(change: (Set<String>) -> Set<String>) {
        val next = change(dismissed.value)
        if (next == dismissed.value) return
        dismissed.value = next
        hidden.edit().putStringSet("ids", next).apply()
    }

    fun onMeteredNetwork() = context.onMeteredNetwork()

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
        if (task?.status == DownloadStatus.Failed) changeDismissals { it + task.id }
        else workManager.cancelUniqueWork(workName(episodeId))
        scope.launch { episodes.episodeNow(episodeId)?.let { audio.dropPartial(it.audioUrl) } }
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
        changeDismissals { ids -> ids + tasks.value.values.filter { it.status == DownloadStatus.Failed }.map { it.id } }
        workManager.cancelAllWorkByTag(TAG_DOWNLOAD)
        audio.clear()
        episodes.clearAllDownloads()
    }

    /**
     * Runs [refresh] and queues auto-downloads for the episodes it found ([newIds]). Both finish
     * even if the screen that asked is left meanwhile: the next refresh wouldn't see them as new.
     */
    suspend fun <T> autoDownloadAfter(newIds: (T) -> List<Long>, refresh: suspend () -> T): T =
        scope.async { refresh().also { enqueueAutoDownloads(newIds(it)) } }.await()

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
            .filter { !it.played && !it.isDownloaded && it.canDownload }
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

    /** Reconciles DB download flags with files actually present on disk, and clears out what isn't an episode. */
    suspend fun reconcile() = withContext(Dispatchers.IO) {
        audio.dropOldPartials()
        for (ep in episodes.downloadedEpisodesNow()) {
            if (audio.soundCopyOf(ep.playbackUrl) == null) {
                audio.delete(ep.playbackUrl)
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
