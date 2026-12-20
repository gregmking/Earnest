package com.gregmking.earnest.transcription

import com.gregmking.earnest.data.db.EpisodeDao
import com.gregmking.earnest.data.downloads.DownloadRepository
import com.gregmking.earnest.di.ApplicationScope
import com.gregmking.earnest.settings.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Keeps local audio tidy: reconciles downloaded files on launch, drops transient copies kept only
 * for transcripts once played, and removes played downloads after a brief grace window when that
 * setting is on (never removing saved episodes, and giving Undo or near-end rewinds time to cancel).
 */
@Singleton
class AudioCleanup @Inject constructor(
    private val episodes: EpisodeDao,
    private val audio: EpisodeAudio,
    private val downloads: DownloadRepository,
    private val settings: SettingsRepository,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    fun start() {
        scope.launch(Dispatchers.IO) {
            downloads.reconcile()
        }
        scope.launch(Dispatchers.IO) {
            episodes.playedTransientAudioUrls().collect { urls ->
                if (!audio.hasCopies()) return@collect
                urls.forEach { url ->
                    if (episodes.countOtherDownloadsWithUrl(url, excludeId = -1L) == 0) {
                        audio.copyOf(url)?.delete()
                    }
                }
            }
        }
        scope.launch(Dispatchers.IO) {
            combine(episodes.playedAutoRemovableDownloads(), settings.removePlayedDownloads, ::Pair).collectLatest { (list, remove) ->
                if (!remove || list.isEmpty()) return@collectLatest
                // Brief grace period so Undo on "Marked played" or rewinding near the end doesn't
                // immediately wipe a downloaded file.
                delay(PLAYED_REMOVE_GRACE_MS)
                if (!settings.removePlayedDownloads.first()) return@collectLatest
                for (ep in list) {
                    val fresh = episodes.episodeNow(ep.id) ?: continue
                    if (fresh.played && fresh.isDownloaded && !fresh.isSaved) {
                        downloads.remove(fresh.id)
                    }
                }
            }
        }
    }

    private companion object {
        const val PLAYED_REMOVE_GRACE_MS = 15_000L
    }
}
