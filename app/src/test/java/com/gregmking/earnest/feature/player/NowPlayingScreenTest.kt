package com.gregmking.earnest.feature.player

import android.app.Application
import android.content.Context
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.core.design.EarnestTheme
import com.gregmking.earnest.core.ui.LocalSnackbarHostState
import com.gregmking.earnest.data.ListeningStats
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
import com.gregmking.earnest.feature.transcript.TranscriptViewModel
import com.gregmking.earnest.playback.Args
import com.gregmking.earnest.playback.PlayerConnection
import com.gregmking.earnest.settings.SettingsRepository
import com.gregmking.earnest.transcription.EpisodeAudio
import com.gregmking.earnest.transcription.SpeechModels
import com.gregmking.earnest.transcription.Transcriptions
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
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

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h914dp-420dpi")
class NowPlayingScreenTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val files = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: EarnestDatabase
    private lateinit var player: ExoPlayer
    private var closed = false
    private var held = false

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, EarnestDatabase::class.java).allowMainThreadQueries().build()
        player = ExoPlayer.Builder(context).build()
        val show = runBlocking {
            db.shows().insert(
                ShowEntity(
                    feedUrl = "https://example.com/feed", title = "Field Notes", author = null, description = null, imageUrl = null, link = null,
                    categories = "", followed = true, followedAt = 1, etag = null, lastModified = null, refreshedAt = 1,
                ),
            )
        }
        val id = runBlocking {
            db.episodes().insert(
                listOf(
                    EpisodeEntity(
                        showId = show, guid = "a", title = "The long way to the harbor", description = null, publishedAt = 1, durationMs = 2_400_000,
                        audioUrl = "https://example.com/a.mp3", audioType = null, audioBytes = null, imageUrl = null, link = null,
                        season = null, number = null, type = null, chaptersUrl = null, isNew = true,
                    ),
                ),
            ).single().also { db.chapters().replace(it, listOf(ChapterEntity(it, 0, "Leaving the inland road", null, null))) }
        }
        player.setSeekBackIncrementMs(10_000)
        player.setSeekForwardIncrementMs(30_000)
        player.setMediaItem(
            MediaItem.Builder().setMediaId("$id").setUri("https://example.com/a.mp3").setMediaMetadata(
                MediaMetadata.Builder().setTitle("The long way to the harbor").setArtist("Field Notes").setDurationMs(2_400_000).build(),
            ).build(),
        )
    }

    @After fun tearDown() {
        player.release()
        db.close()
    }

    private fun show() {
        val settings = SettingsRepository(PreferenceDataStoreFactory.create { files.newFile("settings.preferences_pb") })
        val podcasts = PodcastRepository(db, OkHttpClient())
        val transcripts = TranscriptRepository(db.transcripts(), OkHttpClient())
        val ai = object : OnDeviceAi() { override suspend fun available() = false }
        val ads = AdRepository(db.chapters(), db.transcripts(), db.episodes(), db.ads(), AdModel(ai), settings)
        val analyzer = TranscriptAnalyzer(podcasts, db.transcripts(), ads, ChapterModel(ai), settings)
        val downloads = DownloadRepository(context, db.episodes(), db.shows(), EpisodeAudio(context, OkHttpClient()), settings, MainScope())
        val vm = PlayerViewModel(PlayerConnection(context, MainScope()), podcasts, transcripts, analyzer, settings, ads, downloads, ListeningStats(db))
        val transcriptVm = TranscriptViewModel(
            transcripts, podcasts, Transcriptions(context), SpeechModels(context, OkHttpClient()), settings, ads, analyzer,
        )
        rule.setContent {
            CompositionLocalProvider(LocalSnackbarHostState provides remember { SnackbarHostState() }) {
                EarnestTheme { NowPlayingScreen(player, vm, transcriptVm, onClose = { closed = true }, onOpenEpisode = {}, onOpenShow = {}, onScrubbing = { held = it }) }
            }
        }
        // Its details come from the database a moment later.
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Playing from New").fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Leaving the inland road").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test @Config(qualifiers = "w320dp-h568dp-mdpi")
    fun `everything fits on a small phone`() = checkControls()

    @Test @Config(qualifiers = "w914dp-h411dp-land-420dpi")
    fun `everything fits in landscape`() = checkControls()

    @Test fun `everything fits on a Pixel`() = checkControls()

    private fun checkControls() {
        show()
        rule.onNodeWithText("The long way to the harbor").assertIsDisplayed()
        rule.onNodeWithContentDescription("Volume").assertIsDisplayed()
        rule.onNodeWithText("This phone").assertIsDisplayed()
        for (control in listOf("Playback speed, 1.0 times", "Skip back 10 seconds", "Play", "Skip forward 30 seconds", "Next episode")) {
            rule.onNodeWithContentDescription(control).assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        }
        rule.onNodeWithContentDescription("Close player").performClick()
        assertTrue(closed)
    }

    @Test fun `the chapter and where it plays from are shown`() {
        show()
        rule.onNodeWithText("Playing from New").assertIsDisplayed()
        rule.onNodeWithText("Leaving the inland road").assertIsDisplayed().performClick()
        rule.onNodeWithText("Chapters").assertIsDisplayed()
    }

    @Test fun `an ad break offers Skip ad and Not an ad`() {
        runBlocking {
            val id = player.currentMediaItem!!.mediaId.toLong()
            db.chapters().replace(
                id,
                listOf(
                    ChapterEntity(id, 0, "Leaving the inland road", null, null),
                    ChapterEntity(id, 600_000, "Sponsor: Acme", null, null),
                    ChapterEntity(id, 660_000, "The harbor", null, null),
                ),
            )
        }
        show()
        rule.runOnIdle { player.seekTo(610_000) }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Skip ad").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Skip ad").assertIsDisplayed()
        rule.onNodeWithText("Not an ad").assertIsDisplayed().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Skip ad").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun `chapters can be stepped through`() {
        show()
        rule.onNodeWithContentDescription("Previous chapter").assertIsDisplayed().assertIsEnabled()
        // The only chapter: there's nothing after it.
        rule.onNodeWithContentDescription("Next chapter").assertIsDisplayed().assertIsNotEnabled()
    }

    @Test fun `tapping a chapter in the list plays from it`() {
        runBlocking {
            val id = player.currentMediaItem!!.mediaId.toLong()
            db.chapters().replace(
                id,
                listOf(
                    ChapterEntity(id, 0, "Leaving the inland road", null, null),
                    ChapterEntity(id, 600_000, "Low tide", null, null),
                    ChapterEntity(id, 1_200_000, "The harbor", null, null),
                ),
            )
        }
        show()
        rule.onNodeWithText("Leaving the inland road").performClick()
        rule.onNodeWithText("The harbor").assertIsDisplayed()
        // Once it plays, the moving bars never let the screen go idle.
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("The harbor").performClick()
        rule.runOnUiThread {
            assertEquals(1_200_000L, player.currentPosition)
            assertTrue(player.playWhenReady)
        }
    }

    @Test fun `the sleep timer offers its lengths`() {
        show()
        rule.onNodeWithContentDescription("Sleep timer").performClick()
        for (option in listOf("15 minutes", "30 minutes", "45 minutes", "1 hour", "End of episode")) rule.onNodeWithText(option).assertIsDisplayed()
    }

    @Test fun `Up next lists what follows`() {
        player.addMediaItem(
            MediaItem.Builder().setMediaId("99").setUri("https://example.com/b.mp3")
                .setMediaMetadata(MediaMetadata.Builder().setTitle("What the rain left").setArtist("Field Notes").setDurationMs(2_820_000).build()).build(),
        )
        show()
        rule.onNodeWithContentDescription("Up next").performClick()
        rule.onNodeWithText("What the rain left").assertIsDisplayed()
        rule.onNodeWithText("Field Notes · 47 min").assertIsDisplayed()
        rule.onNodeWithText("Clear").performClick()
        rule.onNodeWithText("Nothing up next").assertIsDisplayed()
    }

    @Test fun `the skip buttons follow the player's lengths`() {
        player.setSeekBackIncrementMs(15_000)
        player.setSeekForwardIncrementMs(45_000)
        show()
        rule.onNodeWithContentDescription("Skip back 15 seconds").assertIsDisplayed()
        rule.onNodeWithContentDescription("Skip forward 45 seconds").assertIsDisplayed()
        // Changed in Settings while the player is up.
        rule.runOnIdle { player.setSeekBackIncrementMs(5_000) }
        rule.onNodeWithContentDescription("Skip back 5 seconds").assertIsDisplayed()
    }

    private fun setVideoEpisode(watching: Boolean) {
        val showId = runBlocking { db.shows().followedNow().first().id }
        val vidId = runBlocking {
            db.episodes().insert(
                listOf(
                    EpisodeEntity(
                        showId = showId, guid = "pt-vid", title = "Primary Technology", description = null,
                        publishedAt = 2, durationMs = 3_600_000,
                        audioUrl = "https://example.com/pt.mp3", audioType = "audio/mpeg", audioBytes = null,
                        imageUrl = null, link = null, season = null, number = null, type = null, chaptersUrl = null,
                        videoUrl = "https://example.com/pt.m3u8", videoType = "application/x-mpegURL", isNew = true,
                    ),
                ),
            ).single().also { db.chapters().replace(it, listOf(ChapterEntity(it, 0, "Leaving the inland road", null, null))) }
        }
        player.setMediaItem(
            MediaItem.Builder().setMediaId("$vidId").setUri("https://example.com/pt.mp3").setMediaMetadata(
                MediaMetadata.Builder().setTitle("Primary Technology").setArtist("Field Notes").setDurationMs(3_600_000)
                    .setExtras(Bundle().apply { putBoolean(Args.HAS_VIDEO, true); putBoolean(Args.IS_VIDEO, watching) }).build(),
            ).build(),
        )
    }

    @Test fun `video episodes show the Audio and Video toggle`() {
        setVideoEpisode(watching = false)
        show()
        rule.onNodeWithText("Audio").assertIsDisplayed()
        rule.onNodeWithText("Video").assertIsDisplayed()
    }

    @Test fun `the page is held still only while video is fullscreen`() {
        setVideoEpisode(watching = true)
        show()
        assertFalse(held)
        rule.onNodeWithContentDescription("Fullscreen").performClick()
        rule.runOnIdle { assertTrue(held) }
        rule.onNodeWithContentDescription("Exit fullscreen").performClick()
        rule.runOnIdle { assertFalse(held) }
    }
}
