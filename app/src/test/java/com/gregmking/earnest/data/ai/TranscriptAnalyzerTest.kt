package com.gregmking.earnest.data.ai

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.ads.AdModel
import com.gregmking.earnest.data.ads.AdRepository
import com.gregmking.earnest.data.db.ChapterEntity
import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.data.db.EpisodeEntity
import com.gregmking.earnest.data.db.ShowEntity
import com.gregmking.earnest.data.db.TranscriptEntity
import com.gregmking.earnest.data.db.TranscriptLineEntity
import com.gregmking.earnest.data.transcript.FetchOutcome
import com.gregmking.earnest.data.transcript.TranscriptRepository
import com.gregmking.earnest.settings.AdsMode
import com.gregmking.earnest.settings.SettingsRepository
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class TranscriptAnalyzerTest {
    @get:Rule val temp = TemporaryFolder()

    private lateinit var db: EarnestDatabase
    private lateinit var podcasts: PodcastRepository
    private lateinit var settings: SettingsRepository
    private var episodeId = 0L

    @Before fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, EarnestDatabase::class.java).allowMainThreadQueries().build()
        podcasts = PodcastRepository(db, OkHttpClient())
        settings = SettingsRepository(PreferenceDataStoreFactory.create { File(temp.root, "settings-${System.nanoTime()}.preferences_pb") })
        val showId = db.shows().insert(
            ShowEntity(
                feedUrl = "https://example.com/feed", title = "Show", author = null, description = null, imageUrl = null, link = null,
                categories = "", followed = true, followedAt = 1, etag = null, lastModified = null, refreshedAt = 1,
            ),
        )
        episodeId = db.episodes().insert(
            listOf(
                EpisodeEntity(
                    showId = showId, guid = "ep-1", title = "Episode 1", description = null, publishedAt = 1, durationMs = 600_000,
                    audioUrl = "https://example.com/ep1.mp3", audioType = "audio/mpeg", audioBytes = null, imageUrl = null, link = null,
                    season = null, number = null, type = null, chaptersUrl = null,
                ),
            ),
        ).single()
        val lines = List(8) { i ->
            TranscriptLineEntity(episodeId, i, i * 60_000L, i * 60_000L + 50_000L, null, "Segment $i discussion")
        }
        db.transcripts().replace(
            TranscriptEntity(episodeId, TranscriptEntity.SOURCE_SHOW, timed = true, complete = true, progress = 1f, createdAt = 1L),
            lines,
        )
    }

    @After fun tearDown() = db.close()

    @Test fun `runs ad and chapter models once when ads are on and episode has no chapters`() = runBlocking {
        var calls = 0
        val ai = object : OnDeviceAi() {
            override suspend fun available() = true
            override suspend fun generate(instruction: String, prompt: String, maxOutputTokens: Int): String {
                calls++
                return if (instruction.contains("advertisements")) "2-2" else "0: Opening Remarks\n4: Deep Dive"
            }
        }
        val ads = AdRepository(db.chapters(), db.transcripts(), db.episodes(), db.ads(), AdModel(ai), settings)
        val analyzer = TranscriptAnalyzer(podcasts, db.transcripts(), ads, ChapterModel(ai), settings)

        analyzer.analyze(episodeId)
        assertEquals(2, calls)
        val t = db.transcripts().transcriptNow(episodeId)!!
        assertTrue(t.adsChecked)
        assertTrue(t.chaptersChecked)
        assertEquals(1, ads.adBreaks(episodeId).first().size)
        val chapters = db.chapters().forEpisode(episodeId).first()
        assertEquals(listOf("Opening Remarks", "Deep Dive"), chapters.map { it.title })
        assertTrue(chapters.all { it.source == ChapterEntity.CHAPTERS_MODEL })

        // Calling again is a no-op once checked.
        analyzer.analyze(episodeId)
        assertEquals(2, calls)
    }

    @Test fun `skips ad model when Ads is Off, and runs it later if turned on`() = runBlocking {
        settings.setAds(AdsMode.Off)
        var adCalls = 0
        var chapterCalls = 0
        val ai = object : OnDeviceAi() {
            override suspend fun available() = true
            override suspend fun generate(instruction: String, prompt: String, maxOutputTokens: Int): String {
                return if (instruction.contains("advertisements")) {
                    adCalls++; "2-2"
                } else {
                    chapterCalls++; "0: Start\n5: Finale"
                }
            }
        }
        val ads = AdRepository(db.chapters(), db.transcripts(), db.episodes(), db.ads(), AdModel(ai), settings)
        val analyzer = TranscriptAnalyzer(podcasts, db.transcripts(), ads, ChapterModel(ai), settings)

        analyzer.analyze(episodeId)
        assertEquals(0, adCalls)
        assertEquals(1, chapterCalls)
        assertFalse(db.transcripts().transcriptNow(episodeId)!!.adsChecked)
        assertTrue(db.transcripts().transcriptNow(episodeId)!!.chaptersChecked)

        settings.setAds(AdsMode.Auto)
        analyzer.analyze(episodeId)
        assertEquals(1, adCalls)
        assertEquals(1, chapterCalls)
        assertTrue(db.transcripts().transcriptNow(episodeId)!!.adsChecked)
    }

    @Test fun `skips chapter model when episode already has publisher chapters`() = runBlocking {
        db.chapters().replace(
            episodeId,
            listOf(ChapterEntity(episodeId, 0, "Real Intro", null, null, ChapterEntity.CHAPTERS_FEED)),
        )
        var chapterCalls = 0
        val ai = object : OnDeviceAi() {
            override suspend fun available() = true
            override suspend fun generate(instruction: String, prompt: String, maxOutputTokens: Int): String {
                if (!instruction.contains("advertisements")) chapterCalls++
                return "NONE"
            }
        }
        val ads = AdRepository(db.chapters(), db.transcripts(), db.episodes(), db.ads(), AdModel(ai), settings)
        val analyzer = TranscriptAnalyzer(podcasts, db.transcripts(), ads, ChapterModel(ai), settings)

        analyzer.analyze(episodeId)
        assertEquals(0, chapterCalls)
        assertTrue(db.transcripts().transcriptNow(episodeId)!!.chaptersChecked)
        assertEquals(listOf("Real Intro"), db.chapters().forEpisode(episodeId).first().map { it.title })
    }

    @Test fun `ensureShowTranscript deduplicates concurrent fetches and reuses stored transcript`() = runBlocking {
        val showId = db.shows().followedNow().single().id
        val ep2 = db.episodes().insert(
            listOf(
                EpisodeEntity(
                    showId = showId, guid = "ep-2", title = "Episode 2", description = null, publishedAt = 2, durationMs = 600_000,
                    audioUrl = "https://example.com/ep2.mp3", audioType = "audio/mpeg", audioBytes = null, imageUrl = null, link = null,
                    season = null, number = null, type = null, chaptersUrl = null,
                    transcriptUrl = "https://example.com/ep2.vtt", transcriptType = "text/vtt",
                ),
            ),
        ).single()
        val episode = db.episodes().episodeNow(ep2)!!
        val hits = AtomicInteger(0)
        val vtt = "WEBVTT\n\n00:00:00.000 --> 00:00:05.000\nHello listeners.\n"
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            hits.incrementAndGet()
            Thread.sleep(40)
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(vtt.toResponseBody("text/vtt".toMediaType()))
                .build()
        }.build()
        val repo = TranscriptRepository(db.transcripts(), client)
        val results = listOf(
            async { repo.ensureShowTranscript(episode) },
            async { repo.ensureShowTranscript(episode) },
            async { repo.ensureShowTranscript(episode) },
        ).awaitAll()
        assertTrue(results.all { it == FetchOutcome.Saved })
        assertEquals(1, hits.get())
        assertEquals(FetchOutcome.Saved, repo.ensureShowTranscript(episode))
        assertEquals(1, hits.get())
    }
}
