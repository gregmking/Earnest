package com.gregmking.earnest.feature.player

import android.app.Application
import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.core.design.EarnestTheme
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.playback.PlayerConnection
import com.gregmking.earnest.settings.SettingsRepository
import kotlinx.coroutines.MainScope
import okhttp3.OkHttpClient
import org.junit.After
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

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, EarnestDatabase::class.java).allowMainThreadQueries().build()
        player = ExoPlayer.Builder(context).build()
        player.setMediaItem(
            MediaItem.Builder().setUri("https://example.com/a.mp3").setMediaMetadata(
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
        val vm = PlayerViewModel(PlayerConnection(context, MainScope()), PodcastRepository(db, OkHttpClient()), settings)
        rule.setContent {
            EarnestTheme { NowPlayingScreen(player, vm, onClose = { closed = true }, onOpenEpisode = {}, onOpenShow = {}) }
        }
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
        rule.onNodeWithContentDescription("Next episode").assertIsDisplayed()
        rule.onNodeWithContentDescription("Close player").performClick()
        assertTrue(closed)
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
}
