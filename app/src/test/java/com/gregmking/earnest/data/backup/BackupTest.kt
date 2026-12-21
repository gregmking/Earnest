package com.gregmking.earnest.data.backup

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.core.design.ThemeMode
import com.gregmking.earnest.data.ListeningStats
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.data.db.EpisodeEntity
import com.gregmking.earnest.data.db.ShowEntity
import com.gregmking.earnest.feature.settings.message
import com.gregmking.earnest.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    private lateinit var stats: ListeningStats

    /** Feed addresses to the episodes in them; any other address answers 404. */
    private val feeds = mutableMapOf<String, List<String>>()
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        val guids = feeds[chain.request().url.toString()]
        val body = """<rss version="2.0"><channel><title>Show</title>""" + guids.orEmpty().joinToString("") {
            """<item><title>$it</title><guid>$it</guid><enclosure url="https://example.com/$it.mp3" type="audio/mpeg" length="1"/></item>"""
        } + "</channel></rss>"
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("")
            .code(if (guids == null) 404 else 200).body(body.toResponseBody("application/rss+xml".toMediaType())).build()
    }.build()

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, EarnestDatabase::class.java).allowMainThreadQueries().build()
        settings = SettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope) { temp.root.resolve("settings-${System.nanoTime()}.preferences_pb") },
            scope,
        )
        stats = ListeningStats(db)
        backup = Backup(context, db, PodcastRepository(db, client), settings, stats)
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
        stats.recordListening(epId, "Field Notes", elapsedMs = 300_000L, trimmedMs = 15_000L, playedAt = 700L)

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

    private fun contents(
        shows: List<BackupShow> = emptyList(),
        episodes: List<BackupEpisodeState> = emptyList(),
        createdAt: Long = 1_000L,
    ) = BackupContents(createdAt, emptyMap(), shows, episodes, emptyList(), null, emptyList())

    private fun reread(b: BackupContents) =
        BackupFile.read(ByteArrayInputStream(ByteArrayOutputStream().also { BackupFile.write(it, b) }.toByteArray()))

    private suspend fun show(url: String, followed: Boolean) = db.shows().insert(
        ShowEntity(
            feedUrl = url, title = "Show", author = null, description = null, imageUrl = null, link = null, categories = "",
            followed = followed, followedAt = 100L, etag = null, lastModified = null, refreshedAt = 1L,
        ),
    )

    private suspend fun episode(showId: Long, guid: String, played: Boolean = false, lastPlayedAt: Long? = null, savedAt: Long? = null) =
        db.episodes().insert(
            listOf(
                EpisodeEntity(
                    showId = showId, guid = guid, title = guid, description = null, publishedAt = 1L, durationMs = null,
                    audioUrl = "https://example.com/$guid.mp3", audioType = null, audioBytes = null, imageUrl = null, link = null,
                    season = null, number = null, type = null, chaptersUrl = null, played = played, lastPlayedAt = lastPlayedAt, savedAt = savedAt,
                ),
            ),
        ).single()

    @Test fun `a show you don't follow is kept for its saved episodes, and stays unfollowed`() = runBlocking {
        val url = "https://example.com/gone"
        episode(show(url, followed = false), "kept", savedAt = 5L)
        show("https://example.com/only-looked-at", followed = false)
        val file = reread(backup.collect())
        assertEquals(listOf(url to false), file.shows.map { it.feedUrl to it.followed })

        db.clearAllTables()
        feeds[url] = listOf("kept", "another")
        val result = backup.restore(file)

        val back = db.shows().byFeedUrl(url)!!
        assertFalse(back.followed)
        assertEquals(5L, db.episodes().byShowAndGuid(back.id, "kept")!!.savedAt)
        assertEquals(0, result.shows)
        assertEquals(1, result.episodes)
        assertEquals(0, result.missingEpisodes)
    }

    @Test fun `restoring keeps when each show was followed`() = runBlocking {
        val url = "https://example.com/feed"
        feeds[url] = listOf("a")
        backup.restore(contents(shows = listOf(BackupShow(url, "Show", 42L, notifyNew = false, autoDownload = null))))
        assertEquals(42L, db.shows().byFeedUrl(url)!!.followedAt)
        // One you already follow keeps its own.
        backup.restore(contents(shows = listOf(BackupShow(url, "Show", 7L, notifyNew = false, autoDownload = null))))
        assertEquals(42L, db.shows().byFeedUrl(url)!!.followedAt)
    }

    @Test fun `restoring counts shows it couldn't read and episodes that are gone`() = runBlocking {
        val here = "https://example.com/here"
        val dead = "https://example.com/dead"
        feeds[here] = listOf("new")
        fun played(url: String, guid: String) = BackupEpisodeState(url, guid, played = true, positionMs = 0L, lastPlayedAt = 5L, savedAt = null)
        val result = backup.restore(
            contents(
                shows = listOf(here, dead).map { BackupShow(it, "Show", null, notifyNew = false, autoDownload = null) },
                episodes = listOf(played(here, "new"), played(here, "dropped"), played(dead, "x"), played(dead, "y")),
            ),
        )
        assertEquals(1, result.shows)
        assertEquals(setOf(dead), result.failedFeeds)
        assertEquals(1, result.episodes)
        assertEquals(1, result.missingEpisodes)
    }

    @Test fun `a backup leaves out what was cleared from History`() = runBlocking {
        val id = show("https://example.com/feed", followed = true)
        episode(id, "before", played = true, lastPlayedAt = 10L)
        episode(id, "after", played = true, lastPlayedAt = 30L)
        settings.setHistoryClearedAt(20L)
        assertEquals(mapOf("before" to null, "after" to 30L), backup.collect().episodes.associate { it.guid to it.lastPlayedAt })
    }

    @Test fun `a backup from before History was cleared brings it back`() = runBlocking {
        val url = "https://example.com/feed"
        val id = show(url, followed = true)
        episode(id, "in-backup", played = true, lastPlayedAt = 10L)
        episode(id, "not-in-backup", played = true, lastPlayedAt = 15L)
        settings.setHistoryClearedAt(20L)
        val file = temp.newFile()
        file.outputStream().use {
            BackupFile.write(it, contents(episodes = listOf(BackupEpisodeState(url, "in-backup", true, 0L, 10L, null)), createdAt = 12L))
        }
        backup.import(Uri.fromFile(file))
        val history = db.episodes().history(settings.historyClearedAt.first()).first()
        assertEquals(listOf("in-backup"), history.map { it.episode.guid })
    }

    @Test fun `listening after a backup isn't counted twice when it's restored`() = runBlocking {
        val e = episode(show("https://example.com/feed", followed = true), "a")
        stats.recordListening(e, "Show", elapsedMs = 10_000L, playedAt = 1_000L)
        val file = backup.collect()
        stats.recordListening(e, "Show", elapsedMs = 10_000L, playedAt = 11_000L)
        backup.restore(file)
        assertEquals(20_000L, db.stats().allNow().sumOf { it.msPlayed })
    }

    private fun snapshot() = LibrarySnapshot(ApplicationProvider.getApplicationContext(), scope, backup, settings, db)

    /** Android has put back the app's files on a new phone: all of them but those it never backs up. */
    private fun newPhone() {
        db.clearAllTables()
        ApplicationProvider.getApplicationContext<Context>().noBackupFilesDir.listFiles()!!.forEach { it.deleteRecursively() }
    }

    @Test fun `Android's backup brings the library back on a new phone`() = runBlocking {
        val good = "https://example.com/good"
        val slow = "https://example.com/slow"
        val a = episode(show(good, followed = true), "a", savedAt = 5L)
        episode(show(slow, followed = true), "b", played = true, lastPlayedAt = 6L)
        settings.setQueue(listOf(a))
        assertFalse(snapshot().begin())
        snapshot().save()

        newPhone()
        settings.setQueue(listOf(999L))
        assertTrue(snapshot().begin())
        assertEquals(emptyList<Long>(), settings.queue.first())
        // Nothing's back yet, so this mustn't replace the file with an empty library.
        snapshot().save()

        feeds[good] = listOf("a")
        assertFalse(snapshot().restore(lastTry = false))
        val back = db.shows().byFeedUrl(good)!!
        val restored = db.episodes().byShowAndGuid(back.id, "a")!!
        assertEquals(5L, restored.savedAt)
        assertEquals(listOf(restored.id), settings.queue.first())
        assertNull(db.shows().byFeedUrl(slow))

        // Trying again is only for the show that's missing: what you've done since stands.
        db.episodes().setSaved(restored.id, null)
        feeds[slow] = listOf("b")
        assertTrue(snapshot().begin())
        assertTrue(snapshot().restore(lastTry = false))
        assertNull(db.episodes().episodeNow(restored.id)!!.savedAt)
        assertTrue(db.episodes().byShowAndGuid(db.shows().byFeedUrl(slow)!!.id, "b")!!.played)
        assertFalse(snapshot().begin())
    }

    @Test fun `updating Earnest isn't taken for a new phone`() = runBlocking {
        val e = episode(show("https://example.com/feed", followed = true), "a")
        settings.setQueue(listOf(e))
        ApplicationProvider.getApplicationContext<Context>().noBackupFilesDir.resolve("library-restore").delete()
        assertFalse(snapshot().begin())
        assertEquals(listOf(e), settings.queue.first())
    }

    @Test fun `a restore's result waits for something to show it`() = runBlocking {
        val url = "https://example.com/feed"
        feeds[url] = listOf("a")
        val file = temp.newFile()
        file.outputStream().use { BackupFile.write(it, contents(shows = listOf(BackupShow(url, "Show", 1L, notifyNew = false, autoDownload = null)))) }
        val transfers = LibraryTransfers(ApplicationProvider.getApplicationContext(), scope, backup, PodcastRepository(db, client))
        transfers.restore(Uri.fromFile(file))
        withTimeout(10_000) { transfers.running.first { it == null } }
        val result = withTimeout(10_000) { transfers.results.first() } as TransferResult.Restored
        assertEquals(1, result.result.shows)
        assertTrue(db.shows().byFeedUrl(url)!!.followed)
    }

    @Test fun `a file that isn't a backup says so`() = runBlocking {
        val file = temp.newFile().apply { writeText("{}") }
        val transfers = LibraryTransfers(ApplicationProvider.getApplicationContext(), scope, backup, PodcastRepository(db, client))
        transfers.restore(Uri.fromFile(file))
        assertEquals(TransferResult.Failed(Transfer.Restore), withTimeout(10_000) { transfers.results.first() })
    }

    @Test fun `a restore's message names what didn't come back`() {
        val resources = ApplicationProvider.getApplicationContext<Context>().resources
        fun say(shows: Int, failed: Int, missing: Int) = resources.message(
            TransferResult.Restored(RestoreResult(shows, List(failed) { "$it" }.toSet(), 0, 0, settings = true, missingEpisodes = missing)),
        )
        assertEquals("Restored 2 shows. 1 show couldn't be read. 3 episodes are no longer in their shows' feeds", say(2, 1, 3))
        assertEquals("Settings restored. 2 shows couldn't be read", say(0, 2, 0))
        assertEquals("Settings restored. Everything else in that backup is already here.", say(0, 0, 0))
    }
}
