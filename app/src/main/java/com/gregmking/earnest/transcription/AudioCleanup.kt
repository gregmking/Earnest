package com.gregmking.earnest.transcription

import com.gregmking.earnest.data.db.EpisodeDao
import com.gregmking.earnest.data.downloads.DownloadRepository
import com.gregmking.earnest.di.ApplicationScope
import com.gregmking.earnest.settings.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
        // Room reports every change to episodes (a saved position every few seconds while playing),
        // so only a change in what's eligible does any work.
        scope.launch(Dispatchers.IO) {
            episodes.playedTransientAudioUrls().distinctUntilChanged().collect { urls ->
                if (!audio.hasCopies()) return@collect
                urls.forEach { url -> audio.copyOf(url)?.delete() }
            }
        }
        scope.launch(Dispatchers.IO) {
            combine(episodes.playedAutoRemovableDownloads().distinctUntilChanged(), settings.removePlayedDownloads, ::Pair)
                .collectLatest { (ids, remove) ->
                    if (!remove || ids.isEmpty()) return@collectLatest
                    // A grace period, so Undo on "Marked played" (which changes the list and cancels
                    // this wait) doesn't come back to an episode whose download is already gone.
                    delay(PLAYED_REMOVE_GRACE_MS)
                    // Each removal changes the list, which would cancel this block part way through.
                    withContext(NonCancellable) { ids.forEach { downloads.remove(it) } }
                }
        }
    }

    private companion object {
        const val PLAYED_REMOVE_GRACE_MS = 15_000L
    }
}
