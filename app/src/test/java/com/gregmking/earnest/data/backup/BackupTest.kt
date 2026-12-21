package com.gregmking.earnest.data.backup

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.core.design.ThemeMode
import com.gregmking.earnest.data.ListeningStats
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.data.db.EpisodeEntity
import com.gregmking.earnest.data.db.ShowEntity
import com.gregmking.earnest.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class BackupTest {
    @get:Rule val temp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var db: EarnestDatabase
    private lateinit var settings: SettingsRepository
    private lateinit var backup: Backup

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, EarnestDatabase::class.java).allowMainThreadQueries().build()
        settings = SettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope) { temp.root.resolve("settings-${System.nanoTime()}.preferences_pb") },
            scope,
        )
        backup = Backup(context, db, PodcastRepository(db, OkHttpClient()), settings)
    }

    @After fun tearDown() {
        db.close()
        scope.cancel()
    }

    @Test fun `round-trips shows, progress, saved episodes, queue, listens and settings`() = runBlocking {
        val showId = db.shows().insert(
            ShowEntity(
                feedUrl = "https://example.com/feed", title = "Field Notes", author = null, description = null,
                imageUrl = null, link = null, categories = "", followed = true, followedAt = 100L,
                etag = null, lastModified = null, refreshedAt = 100L, notifyNew = true, autoDownload = true,
            ),
        )
        val epId = db.episodes().insert(
            listOf(
                EpisodeEntity(
                    showId = showId, guid = "ep-1", title = "Episode 1", description = null, publishedAt = 100L,
                    durationMs = 1_800_000L, audioUrl = "https://example.com/1.mp3", audioType = null,
                    audioBytes = null, imageUrl = null, link = null, season = null, number = null,
                    type = null, chaptersUrl = null, played = false, positionMs = 420_000L,
                    lastPlayedAt = 500L, savedAt = 600L,
                ),
            ),
        ).single()
        settings.setThemeMode(ThemeMode.Dark)
        settings.setSpeed(1.5f)
        settings.setSkipAdButton(false)
        settings.setQueue(listOf(epId))
        settings.setLastEpisodeId(epId)
        ListeningStats(db).recordListening(epId, "Field Notes", elapsedMs = 300_000L, trimmedMs = 15_000L, playedAt = 700L)

        val collected = backup.collect()
        val bytes = ByteArrayOutputStream().also { BackupFile.write(it, collected) }.toByteArray()
        val parsed = BackupFile.read(ByteArrayInputStream(bytes))

        assertEquals(1, parsed.shows.size)
        assertEquals(true, parsed.shows.single().notifyNew)
        assertEquals(true, parsed.shows.single().autoDownload)
        assertEquals(1, parsed.episodes.size)
        assertEquals(420_000L, parsed.episodes.single().positionMs)
        assertEquals(600L, parsed.episodes.single().savedAt)
        assertEquals(listOf(BackupQueueRef("https://example.com/feed", "ep-1")), parsed.queue)
        assertEquals(BackupQueueRef("https://example.com/feed", "ep-1"), parsed.lastEpisode)
        assertEquals(1, parsed.listens.size)
        assertEquals(300_000L, parsed.listens.single().msPlayed)

        // Restore onto a fresh state with the show present but progress cleared.
        db.episodes().setState(epId, played = false, positionMs = 0L, lastPlayedAt = null)
        db.episodes().setSaved(epId, null)
        settings.setThemeMode(ThemeMode.Light)
        settings.setSpeed(1f)
        settings.setSkipAdButton(true)
        settings.setQueue(emptyList())
        settings.setLastEpisodeId(null)

        val restored = backup.restore(parsed)
        assertEquals(1, restored.shows)
        assertEquals(1, restored.episodes)
        assertEquals(0, restored.listens)
        assertTrue(restored.settings)
        val after = db.episodes().episodeNow(epId)!!
        assertEquals(420_000L, after.positionMs)
        assertEquals(600L, after.savedAt)
        assertEquals(ThemeMode.Dark, settings.themeMode.first())
        assertEquals(1.5f, settings.speed.first())
        assertEquals(false, settings.skipAdButton.first())
        assertEquals(listOf(epId), settings.queue.first())
        assertEquals(epId, settings.lastEpisodeId.first())

        // Restoring a backup with a new listen session imports and counts it without duplicating existing ones.
        val withNewListen = parsed.copy(
            shows = emptyList(),
            episodes = emptyList(),
            settings = emptyMap(),
            listens = parsed.listens + parsed.listens.single().copy(playedAt = 800L, msPlayed = 120_000L),
        )
        val listensOnly = backup.restore(withNewListen)
        assertEquals(0, listensOnly.shows)
        assertEquals(0, listensOnly.episodes)
        assertEquals(1, listensOnly.listens)
        assertEquals(2, db.stats().allNow().size)
    }
}
