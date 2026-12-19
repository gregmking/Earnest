package com.gregmking.earnest.transcription

import com.gregmking.earnest.data.db.EpisodeDao
import com.gregmking.earnest.data.downloads.DownloadRepository
import com.gregmking.earnest.di.ApplicationScope
import com.gregmking.earnest.settings.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Keeps local audio tidy: reconciles downloaded files on launch, drops transient copies kept only
 * for transcripts once played, and removes played downloads when that setting is on (never
 * removing saved episodes).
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
            combine(episodes.playedAutoRemovableDownloads(), settings.removePlayedDownloads, ::Pair).collect { (list, remove) ->
                if (!remove || list.isEmpty()) return@collect
                for (ep in list) {
                    downloads.remove(ep.id)
                }
            }
        }
    }
}
