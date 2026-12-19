package com.gregmking.earnest.data.ai

import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.ads.AdRepository
import com.gregmking.earnest.data.db.TranscriptDao
import com.gregmking.earnest.settings.AdsMode
import com.gregmking.earnest.settings.SettingsRepository
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

/**
 * Tier 2 on-device transcript analysis: once an episode has a complete, timed transcript (either
 * fetched automatically from the show's feed or transcribed manually on the phone), runs on-device
 * Gemini Nano to detect ad breaks (when Ads is on) and generate chapters (when the episode has no
 * publisher, ID3, or show-notes chapters). Call while the app is in the foreground.
 */
@Singleton
class TranscriptAnalyzer @Inject constructor(
    private val podcasts: PodcastRepository,
    private val transcripts: TranscriptDao,
    private val ads: AdRepository,
    private val chapterModel: ChapterModel,
    private val settings: SettingsRepository,
) {
    private val active = ConcurrentHashMap.newKeySet<Long>()

    suspend fun analyze(episodeId: Long) {
        val transcript = transcripts.transcriptNow(episodeId) ?: return
        if (!transcript.complete || !transcript.timed) return
        if (transcript.adsChecked && transcript.chaptersChecked) return
        if (!active.add(episodeId)) return
        try {
            if (settings.ads.first() != AdsMode.Off && !transcript.adsChecked) {
                ads.checkWithModel(episodeId)
            }
            if (!transcript.chaptersChecked) {
                // Make sure feed/JSON/show-notes chapters have loaded before deciding chapters are missing.
                podcasts.episodeNow(episodeId)?.let { podcasts.loadChapters(it) }
                if (podcasts.hasChapters(episodeId)) {
                    transcripts.setChaptersChecked(episodeId)
                } else if (chapterModel.available()) {
                    val generated = chapterModel.find(transcripts.linesNow(episodeId)) ?: return
                    if (generated.size >= 2) podcasts.offerModelChapters(episodeId, generated)
                    transcripts.setChaptersChecked(episodeId)
                }
            }
        } finally {
            active.remove(episodeId)
        }
    }
}
