package com.gregmking.earnest.feature

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.core.design.EarnestTheme
import com.gregmking.earnest.core.design.page
import com.gregmking.earnest.core.ui.LocalNowPlaying
import com.gregmking.earnest.core.ui.LocalSnackbarHostState
import com.gregmking.earnest.core.ui.NowPlaying
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.ads.AdModel
import com.gregmking.earnest.data.ads.AdRepository
import com.gregmking.earnest.data.ai.ChapterModel
import com.gregmking.earnest.data.ai.OnDeviceAi
import com.gregmking.earnest.data.ai.TranscriptAnalyzer
import com.gregmking.earnest.data.db.ChapterEntity
import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.data.db.EpisodeEntity
import com.gregmking.earnest.data.db.ShowEntity
import com.gregmking.earnest.data.downloads.DownloadRepository
import com.gregmking.earnest.data.transcript.TranscriptRepository
import com.gregmking.earnest.feature.episode.EpisodeScreen
import com.gregmking.earnest.feature.episode.EpisodeViewModel
import com.gregmking.earnest.feature.player.LocalPlayerActions
import com.gregmking.earnest.feature.player.PlayerActions
import com.gregmking.earnest.feature.show.ShowScreen
import com.gregmking.earnest.feature.show.ShowViewModel
import com.gregmking.earnest.settings.SettingsRepository
import com.gregmking.earnest.transcription.EpisodeAudio
import java.io.File
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A show's page and an episode's page, on a database with a weekly show. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w412dp-h1400dp-420dpi")
class PagesTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var db: EarnestDatabase
    private lateinit var repository: PodcastRepository
    private lateinit var ids: List<Long>
    private var show = 0L
    private val done = mutableListOf<String>()

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), EarnestDatabase::class.java).allowMainThreadQueries().build()
        repository = PodcastRepository(db, OkHttpClient())
        val now = System.currentTimeMillis()
        runBlocking {
            show = db.shows().insert(
                ShowEntity(
                    feedUrl = "https://example.com/feed", title = "Paper Trail", author = "June Ashby", description = "Forgotten diaries, ledgers and letters, read closely.",
                    imageUrl = null, link = null, categories = "History", followed = true, followedAt = 1, etag = null, lastModified = null, refreshedAt = now,
                ),
            )
            ids = db.episodes().insert(
                listOf("The lighthouse keepers' logbooks", "Mapping the old post roads", "A census taker's diary", "Letters never sent", "The ferry ledger").mapIndexed { i, title ->
                    EpisodeEntity(
                        showId = show, guid = title, title = title, description = "<p>One winter, line by line.</p><p>18:40 The storm of January 1881</p>".takeIf { i == 0 },
                        publishedAt = now - i * 7 * 86_400_000L, durationMs = 3_120_000, audioUrl = "https://example.com/$i.mp3", audioType = null, audioBytes = null,
                        imageUrl = null, link = "https://example.com/$i", season = null, number = null, type = "full", chaptersUrl = null,
                        positionMs = if (i == 0) 1_200_000 else 0, played = i == 2,
                    )
                },
            )
            db.chapters().replace(
                ids[0],
                listOf("Cold open" to 0L, "The keeper's ledger" to 252_000L, "Fastnet, winter of 1881" to 1_120_000L, "Afterword" to 2_840_000L)
                    .map { (title, at) -> ChapterEntity(ids[0], at, title, null, null) },
            )
        }
    }

    @After fun tearDown() = db.close()

    private fun set(loaded: Long? = null, waitFor: String, content: @Composable () -> Unit) {
        val actions = PlayerActions(
            play = { id, at -> done += "play ${ids.indexOf(id)} $at" }, togglePause = { done += "pause" }, playNew = {}, playNext = { done += "next ${ids.indexOf(it)}" },
            addToUpNext = {}, removeFromUpNext = {},
            setPlayed = { _, _ -> }, openShow = {}, positionOf = { id -> 1_300_000L.takeIf { id == loaded } },
            unfollow = { done += "unfollow" },
        )
        rule.setContent {
            EarnestTheme {
                CompositionLocalProvider(
                    LocalPlayerActions provides actions,
                    LocalNowPlaying provides NowPlaying(loaded, playing = false),
                    LocalSnackbarHostState provides remember { SnackbarHostState() },
                ) {
                    Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.page) { content() }
                }
            }
        }
        rule.waitUntil(5_000) { rule.onAllNodesWithText(waitFor).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun showPage(id: Long = show, waitFor: String = "Mapping the old post roads") = set(waitFor = waitFor) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm = androidx.compose.runtime.remember {
            val settings = SettingsRepository(PreferenceDataStoreFactory.create { File(context.cacheDir, "pages-show-${System.nanoTime()}.preferences_pb") })
            val downloads = DownloadRepository(context, db.episodes(), db.shows(), EpisodeAudio(context, OkHttpClient()), settings, MainScope())
            ShowViewModel(id, repository, settings, downloads)
        }
        ShowScreen(id, PaddingValues(), onBack = {}, onOpenEpisode = {}, vm = vm)
    }

    private fun episodePage(loaded: Long? = null, id: Long = ids[0], waitFor: String = "Afterword") = set(loaded, waitFor) {
        val vm = androidx.compose.runtime.remember {
            val client = OkHttpClient()
            val transcripts = TranscriptRepository(db.transcripts(), client)
            val context = ApplicationProvider.getApplicationContext<Context>()
            val settings = SettingsRepository(PreferenceDataStoreFactory.create { File(context.cacheDir, "pages-test-${System.nanoTime()}.preferences_pb") })
            val ai = object : OnDeviceAi() { override suspend fun available() = false }
            val ads = AdRepository(db.chapters(), db.transcripts(), db.episodes(), db.ads(), AdModel(ai), settings)
            val analyzer = TranscriptAnalyzer(repository, db.transcripts(), ads, ChapterModel(ai), settings)
            EpisodeViewModel(id, repository, transcripts, analyzer)
        }
        EpisodeScreen(id, PaddingValues(), onBack = {}, onOpenShow = { done += "show" }, onOpenTranscript = { _, _ -> done += "transcript" }, vm = vm)
    }

    @Test fun `a show says how often it comes out, and plays its latest`() {
        showPage()
        rule.onNodeWithText("History · Weekly").assertIsDisplayed()
        rule.onNodeWithText("5 episodes").assertIsDisplayed()
        rule.onNodeWithText("Following").assertIsDisplayed()
        rule.onNodeWithText("Latest").performClick()
        assertEquals(listOf("play 0 null"), done)
    }

    @Test fun `Following goes through the unfollow that can be undone`() {
        showPage()
        rule.onNodeWithText("Following").performClick()
        assertEquals(listOf("unfollow"), done)
    }

    @Test fun `a show that's gone says so`() = showPage(id = 999, waitFor = "Show not found")

    @Test fun `an episode that's gone says so`() = episodePage(id = 999, waitFor = "Episode not found")

    @Test fun `hiding played episodes takes them out of the list`() {
        showPage()
        rule.onNodeWithText("A census taker's diary").assertIsDisplayed()
        rule.onNodeWithText("Hide played").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("A census taker's diary").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("The ferry ledger").performScrollTo().assertIsDisplayed()
    }

    @Test fun `an episode names its show and who makes it, and its times play from there`() {
        episodePage()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("June Ashby", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Today · 52 min · 32 min left").assertIsDisplayed()
        rule.onNode(hasText("18:40 The storm", substring = true)).performFirstLinkClick()
        rule.onNodeWithContentDescription("More options").performClick()
        rule.onNodeWithText("Play next").performClick()
        assertEquals(listOf("play 0 1120000", "next 0"), done)
    }

    @Test fun `the chapter you're in is marked`() {
        episodePage(loaded = ids[0])
        rule.onNodeWithText("Fastnet, winter of 1881").assertIsSelected()
        rule.onNodeWithText("Today · 52 min · 30 min left").assertIsDisplayed()
    }
}
