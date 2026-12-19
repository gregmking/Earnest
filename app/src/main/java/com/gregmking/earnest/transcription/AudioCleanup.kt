package com.gregmking.earnest.transcription

import com.gregmking.earnest.data.db.EpisodeDao
import com.gregmking.earnest.di.ApplicationScope
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Lets go of an episode's audio copy once it's played: the transcript stays, the audio goes. */
@Singleton
class AudioCleanup @Inject constructor(
    private val episodes: EpisodeDao,
    private val audio: EpisodeAudio,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    fun start() {
        scope.launch(Dispatchers.IO) {
            episodes.playedAudioUrls().collect { urls ->
                if (!audio.hasCopies()) return@collect
                urls.forEach { url -> audio.copyOf(url)?.delete() }
            }
        }
    }
}
