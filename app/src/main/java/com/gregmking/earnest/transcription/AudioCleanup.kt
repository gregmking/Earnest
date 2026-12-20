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
import kotlinx.coroutines.flow.first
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
                .collectLatest { (played, remove) ->
                    if (!remove) return@collectLatest
                    // Derive deadlines from persisted completion times so restarts and other
                    // completions never restart an earlier episode’s grace period.
                    for (entry in played) {
                        val due = entry.playedAt + PLAYED_REMOVE_GRACE_MS
                        while (true) {
                            val remaining = due - System.currentTimeMillis()
                            if (remaining <= 0) break
                            delay(remaining.coerceAtMost(3_600_000L))
                        }
                        if (!settings.removePlayedDownloads.first()) return@collectLatest
                        val ep = episodes.episodeNow(entry.id) ?: continue
                        if (ep.played && !ep.isSaved && ep.lastPlayedAt == entry.playedAt &&
                            (ep.downloadedAt ?: Long.MAX_VALUE) <= entry.playedAt
                        ) {
                            // Updating Room invalidates this collector. Finish only this removal.
                            withContext(NonCancellable) { downloads.remove(entry.id) }
                        }
                    }
                }
        }
    }

    private companion object {
        const val PLAYED_REMOVE_GRACE_MS = 24 * 60 * 60 * 1000L
    }
}
