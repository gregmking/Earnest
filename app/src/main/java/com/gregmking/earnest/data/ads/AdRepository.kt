package com.gregmking.earnest.data.ads

import com.gregmking.earnest.data.db.AdDao
import com.gregmking.earnest.data.db.AdMarkEntity
import com.gregmking.earnest.data.db.ChapterDao
import com.gregmking.earnest.data.db.ChapterEntity
import com.gregmking.earnest.data.db.EpisodeDao
import com.gregmking.earnest.data.db.TranscriptDao
import com.gregmking.earnest.settings.AdsMode
import com.gregmking.earnest.settings.SettingsRepository
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn

/**
 * An episode's ad breaks, worked out on the phone from its chapters, its transcript and what Gemini
 * Nano found, less the ones you said weren't ads. Found afresh whenever any of those change.
 */
@Singleton
class AdRepository @Inject constructor(
    private val chapters: ChapterDao,
    private val transcripts: TranscriptDao,
    private val episodes: EpisodeDao,
    private val marks: AdDao,
    private val model: AdModel,
    private val settings: SettingsRepository,
) {
    private val checking = ConcurrentHashMap.newKeySet<Long>()

    fun adBreaks(episodeId: Long): Flow<List<AdBreak>> = combine(
        chapters.forEpisode(episodeId),
        transcripts.lines(episodeId),
        marks.marks(episodeId),
        episodes.durationOf(episodeId),
    ) { chapterList, lines, markList, duration ->
        val found = AdRules.fromChapters(chapterList.filter { it.toc && it.source != ChapterEntity.CHAPTERS_MODEL }, duration) +
            AdRules.fromTranscript(lines) +
            markList.filter { it.kind == AdMarkEntity.KIND_MODEL }.map { AdBreak(it.startMs, it.endMs, AdBreak.FROM_MODEL) }
        val notAds = markList.filter { it.kind == AdMarkEntity.KIND_NOT_AD }.map { AdBreak(it.startMs, it.endMs, it.kind) }
        AdRules.merge(found, notAds)
    }.flowOn(Dispatchers.Default).distinctUntilChanged()

    /** Says [ad] isn't an ad: it's no longer marked or skipped. */
    suspend fun notAnAd(episodeId: Long, ad: AdBreak) =
        marks.insert(listOf(AdMarkEntity(episodeId, ad.startMs, ad.endMs, AdMarkEntity.KIND_NOT_AD)))

    suspend fun undoNotAnAd(episodeId: Long, ad: AdBreak) = marks.delete(episodeId, ad.startMs, AdMarkEntity.KIND_NOT_AD)

    /**
     * Has Gemini Nano read the episode's finished, timed transcript for ads, once, when Ads is on.
     * Call it while the app is on screen: the system lets only apps in front use the model. Does
     * nothing when Ads is off, on a phone without Gemini Nano, or when it's already been read.
     */
    suspend fun checkWithModel(episodeId: Long) {
        if (settings.ads.first() == AdsMode.Off) return
        val transcript = transcripts.transcriptNow(episodeId) ?: return
        if (!transcript.complete || !transcript.timed || transcript.adsChecked) return
        if (!checking.add(episodeId)) return
        try {
            if (!model.available()) return
            val found = model.find(transcripts.linesNow(episodeId)) ?: return
            marks.replaceModel(episodeId, found.map { AdMarkEntity(episodeId, it.startMs, it.endMs, AdMarkEntity.KIND_MODEL) })
            transcripts.setAdsChecked(episodeId)
        } finally {
            checking.remove(episodeId)
        }
    }
}
