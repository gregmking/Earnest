package com.gregmking.earnest.audit

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.database.sqlite.SQLiteDatabase
import android.util.Xml
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.data.ListeningStats
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.ads.AdBreak
import com.gregmking.earnest.data.ads.AdRules
import com.gregmking.earnest.data.backup.Backup
import com.gregmking.earnest.data.db.ChapterEntity
import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.data.db.EpisodeEntity
import com.gregmking.earnest.data.db.ShowEntity
import com.gregmking.earnest.data.feed.ChaptersJson
import com.gregmking.earnest.data.feed.FeedParser
import com.gregmking.earnest.feature.home.HistoryViewModel
import com.gregmking.earnest.settings.SettingsRepository
import com.gregmking.earnest.transcription.EpisodeAudio
import com.gregmking.earnest.transcription.SpeechModel
import com.gregmking.earnest.transcription.SpeechModels
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Cache
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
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

/** Each test passes only if the audit finding it names is real. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class AuditDataTest {
    @get:Rule val temp = TemporaryFolder()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val open = mutableListOf<EarnestDatabase>()
    private lateinit var db: EarnestDatabase
    private lateinit var repository: PodcastRepository

    /** Address to feed text; null answers 404. */
    private val feeds = mutableMapOf<String, String?>()
    private val hold = mutableMapOf<String, CountDownLatch>()
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        val url = chain.request().url.toString()
        hold[url]?.await()
        val body = feeds[url]
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("")
            .code(if (body == null) 404 else 200).body(body.orEmpty().toResponseBody("application/rss+xml".toMediaType())).build()
    }.build()

    private fun memory() = Room.inMemoryDatabaseBuilder(context, EarnestDatabase::class.java).allowMainThreadQueries().build().also { open += it }
    private fun settings() = SettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { temp.root.resolve("s-${System.nanoTime()}.preferences_pb") }, scope)

    @Before fun setUp() { db = memory(); repository = PodcastRepository(db, client) }
    @After fun tearDown() { open.forEach { it.close() }; scope.cancel() }

    private fun rss(title: String, items: List<Pair<String, String>>, extra: String = ""): String {
        val now = ZonedDateTime.now(ZoneOffset.UTC)
        return """<?xml version="1.0"?><rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"><channel><title>$title</title>$extra""" +
            items.mapIndexed { i, (guid, name) ->
                "<item><title>$name</title><guid>$guid</guid><pubDate>${DateTimeFormatter.RFC_1123_DATE_TIME.format(now.minusHours(i + 1L))}</pubDate>" +
                    """<enclosure url="https://example.com/$guid.mp3" type="audio/mpeg" length="1"/></item>"""
            }.joinToString("") + "</channel></rss>"
    }

    private suspend fun show(followed: Boolean = true, url: String = "https://example.com/feed") = db.shows().insert(
        ShowEntity(feedUrl = url, title = "Field Notes", author = null, description = null, imageUrl = null, link = null, categories = "",
            followed = followed, followedAt = 100, etag = null, lastModified = null, refreshedAt = 1),
    )

    private suspend fun episode(show: Long, guid: String, notes: String? = null) = db.episodes().insert(
        listOf(EpisodeEntity(showId = show, guid = guid, title = guid, description = notes, publishedAt = 1, durationMs = 1_000_000,
            audioUrl = "https://example.com/$guid.mp3", audioType = null, audioBytes = null, imageUrl = null, link = null,
            season = null, number = null, type = null, chaptersUrl = null)),
    ).single()

    private fun serve(block: (HttpServer) -> Unit): HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newCachedThreadPool(); block(this); start()
    }

    @Test fun `F02 the merged manifest refuses cleartext and names no network config`() {
        val info = context.applicationInfo
        val allowed = info.flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC != 0
        println("AUDIT F02 targetSdk=${info.targetSdkVersion} usesCleartextTraffic=$allowed")
        assertFalse(allowed)
        assertTrue(info.targetSdkVersion >= 28)
        // An http address is kept as http, never tried as https.
        assertEquals("http://example.com/feed", PodcastRepository.normalizeFeedUrl("http://example.com/feed"))
    }

    @Test fun `F04 an interrupted download starts again from zero`() = runBlocking {
        val ranges = CopyOnWriteArrayList<String>()
        val server = serve { s -> s.createContext("/a.mp3") { ex ->
            ranges += "range=" + ex.requestHeaders.getFirst("Range")
            ex.sendResponseHeaders(200, 4_000_000)
            try { repeat(40) { ex.responseBody.write(ByteArray(100_000)); ex.responseBody.flush(); Thread.sleep(50) }; ex.close() } catch (_: Exception) {}
        } }
        val audio = EpisodeAudio(context, OkHttpClient())
        val url = "http://127.0.0.1:${server.address.port}/a.mp3"
        var reached = 0f
        val job = scope.launch { audio.download(url) { reached = it } }
        while (reached < 0.4f) delay(10)
        job.cancelAndJoin()
        val left = File(context.noBackupFilesDir, "audio").listFiles().orEmpty().map { it.name }
        println("AUDIT F04 stopped at ${(reached * 100).toInt()}%, files left: $left")
        assertTrue(left.isEmpty())
        var first = -1f
        audio.download(url) { if (first < 0) first = it }
        println("AUDIT F04 requests: $ranges, second run's first progress: $first")
        assertEquals(listOf("range=null", "range=null"), ranges.toList())
        assertTrue(first < 0.1f)
        server.stop(0)
    }

    @Test fun `F05 a sign-in page is kept as the episode`() = runBlocking {
        val page = "<html><body>Sign in to Hotel Wi-Fi</body></html>"
        val web = OkHttpClient.Builder().addInterceptor { c -> Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).message("").code(200).body(page.toResponseBody("text/html".toMediaType())).build() }.build()
        val audio = EpisodeAudio(context, web)
        val file = audio.download("https://example.com/ep.mp3") {}
        println("AUDIT F05 kept: " + file.readText())
        assertEquals(page, audio.copyOf("https://example.com/ep.mp3")!!.readText())
    }

    private fun parse(item: String, ns: String = "http://www.itunes.com/dtds/podcast-1.0.dtd") = FeedParser.parse(
        """<?xml version="1.0"?><rss version="2.0" xmlns:itunes="$ns"><channel><title>T</title>$item</channel></rss>""".byteInputStream(), Xml.newPullParser(),
    )

    @Test fun `F05b a stream-only episode's audio address is its playlist`() {
        val e = parse("""<item><title>E</title><enclosure url="https://example.com/v.m3u8" type="application/x-mpegURL"/></item>""").episodes.single()
        println("AUDIT F05b audioUrl=${e.audioUrl}")
        assertTrue(e.audioUrl.endsWith(".m3u8"))
    }

    @Test fun `F06a chapter links are stored unchecked`() {
        val c = ChaptersJson.parse("""{"chapters":[{"startTime":0,"title":"A","url":"example.com/no scheme"}]}""").single()
        println("AUDIT F06a url=${c.url}")
        assertEquals("example.com/no scheme", c.url)
    }

    @Test fun `F08 restoring loses unfollowed shows' saved episodes without a word`() = runBlocking {
        val gone = show(followed = false, url = "https://example.com/gone")
        val kept = episode(gone, "saved-one")
        repository.setSaved(kept, true); repository.finish(kept)
        val contents = Backup(context, db, repository, settings()).collect()
        val fresh = memory()
        val result = Backup(context, fresh, PodcastRepository(fresh, client), settings()).restore(contents)
        println("AUDIT F08 in file: shows=${contents.shows.size} episodes=${contents.episodes.size}; restored: $result")
        assertEquals(1, contents.episodes.size)
        assertEquals(0, contents.shows.size)
        assertEquals(0, result.episodes)
        assertEquals(0, result.failedShows)
    }

    @Test fun `F08b restoring loses when you followed`() = runBlocking {
        show()
        val contents = Backup(context, db, repository, settings()).collect()
        feeds["https://example.com/feed"] = rss("Field Notes", listOf("a" to "A"))
        val fresh = memory()
        Backup(context, fresh, PodcastRepository(fresh, client), settings()).restore(contents)
        val at = fresh.shows().followedNow().single().followedAt
        println("AUDIT F08b followedAt in file=${contents.shows.single().followedAt} restored=$at")
        assertEquals(100L, contents.shows.single().followedAt)
        assertTrue(at != 100L)
    }

    @Test fun `F09 the newest changes are outside the file Android backs up`() = runBlocking {
        val live = Room.databaseBuilder(context, EarnestDatabase::class.java, "earnest.db").allowMainThreadQueries().build().also { open += it }
        live.shows().insert(ShowEntity(feedUrl = "https://example.com/x", title = "X", author = null, description = null, imageUrl = null, link = null, categories = "", followed = true, followedAt = 1, etag = null, lastModified = null, refreshedAt = 1))
        val file = context.getDatabasePath("earnest.db")
        val wal = File(file.path + "-wal")
        val copy = File(temp.root, "earnest.db"); file.copyTo(copy)
        val rows = runCatching { SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READWRITE).use { d -> d.rawQuery("SELECT COUNT(*) FROM shows", null).use { it.moveToFirst(); it.getInt(0) } } }
        println("AUDIT F09 wal bytes=${wal.length()} db bytes=${file.length()} rows in the copied db alone=$rows")
        assertTrue(wal.length() > 0)
        assertTrue(rows.getOrNull() != 1)
    }

    @Test fun `F11 the second of two back to back sponsor chapters is dropped`() {
        val chapters = listOf(ChapterEntity(1, 0, "Intro", null, null), ChapterEntity(1, 60_000, "Sponsor: Acme", null, null), ChapterEntity(1, 120_000, "Sponsor: Beta", null, null), ChapterEntity(1, 180_000, "Interview", null, null))
        val found = AdRules.fromChapters(chapters, 3_000_000)
        val merged = AdRules.merge(found, emptyList())
        println("AUDIT F11 found=$found merged=$merged")
        assertEquals(2, found.size)
        assertEquals(listOf(AdBreak(60_000, 120_000, AdBreak.FROM_CHAPTERS)), merged)
    }

    @Test fun `F14 a refresh stopped partway never reports the episodes it stored`() = runBlocking {
        val a = "https://example.com/a"; val b = "https://example.com/b"
        feeds[a] = rss("A", listOf("a1" to "A1")); feeds[b] = rss("B", listOf("b1" to "B1"))
        val id = repository.follow(a); repository.follow(b)
        feeds[a] = rss("A", listOf("a2" to "A2", "a1" to "A1"))
        hold[b] = CountDownLatch(1)
        val job = scope.launch { repository.refreshAll() }
        while (db.episodes().forShowNow(id).size < 2) delay(10)
        job.cancel(); hold.remove(b)!!.countDown(); job.join()
        val next = repository.refreshAll()
        println("AUDIT F14 stored=${db.episodes().forShowNow(id).map { it.title }} next refresh's new ids=${next.newEpisodeIds}")
        assertTrue(next.newEpisodeIds.isEmpty())
    }

    @Test fun `F15 clearing history keeps a played download forever`() = runBlocking {
        val e = episode(show(), "e")
        db.episodes().setDownloaded(e, 1_000, 10, false); repository.finish(e)
        assertEquals(1, db.episodes().playedAutoRemovableDownloads().first().size)
        repository.clearHistory()
        val after = db.episodes().playedAutoRemovableDownloads().first()
        println("AUDIT F15 removable after clear=$after downloaded=${repository.episodeNow(e)!!.isDownloaded}")
        assertTrue(after.isEmpty())
        assertTrue(repository.episodeNow(e)!!.isDownloaded)
    }

    @Test fun `F17 an episode marked unplayed is under Played`() = runBlocking {
        val e = episode(show(), "e")
        repository.setPlayed(e, true); repository.setPlayed(e, false)
        val vm = HistoryViewModel(repository)
        val collect = scope.launch { vm.state.collect {} }
        val end = System.currentTimeMillis() + 10_000
        while (vm.state.value == null && System.currentTimeMillis() < end) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(10) }
        val s = vm.state.value!!
        println("AUDIT F17 played section=${s.played.map { it.episode.title to it.episode.played }}")
        assertEquals(listOf(false), s.played.map { it.episode.played })
        collect.cancel()
    }

    @Test fun `F18 a moved show is offered again and can be followed twice`() = runBlocking {
        val old = "https://old.example.com/feed"; val new = "https://new.example.com/feed"
        feeds[old] = rss("S", listOf("a" to "A"), "<itunes:new-feed-url>$new</itunes:new-feed-url>"); feeds[new] = rss("S", listOf("a" to "A"))
        val id = repository.follow(old); repository.refresh(id)
        val followed = repository.followedFeedUrls().first()
        repository.follow(old)
        val now = db.shows().followedNow().map { it.title to it.feedUrl }
        println("AUDIT F18 followed set=$followed; after following the search result: $now")
        assertFalse(old in followed)
        assertEquals(2, now.size)
    }

    @Test fun `F19 a bad new address replaces the working one`() = runBlocking {
        val old = "https://old.example.com/feed"
        feeds[old] = rss("S", listOf("a" to "A"), "<itunes:new-feed-url>https://dead.example.com/feed</itunes:new-feed-url>")
        val id = repository.follow(old); repository.refresh(id)
        val again = runCatching { repository.refresh(id) }
        println("AUDIT F19 address=${db.shows().showNow(id)!!.feedUrl} next refresh=$again")
        assertTrue(again.isFailure)
    }

    @Test fun `F24 two transcriptions started together break each other's model download`() = runBlocking {
        val bytes = ByteArrayOutputStream().also { o -> TarArchiveOutputStream(BZip2CompressorOutputStream(o)).use { tar ->
            for (n in SpeechModel.FILES) { val data = java.util.Random(n.hashCode().toLong()).let { r -> ByteArray(400_000).also(r::nextBytes) }
                (tar as org.apache.commons.compress.archivers.ArchiveOutputStream<TarArchiveEntry>).putArchiveEntry(TarArchiveEntry("m/$n").apply { size = data.size.toLong() }); tar.write(data, 0, data.size); (tar as org.apache.commons.compress.archivers.ArchiveOutputStream<TarArchiveEntry>).closeArchiveEntry() }
        } }.toByteArray()
        SpeechModel::class.java.getDeclaredField("sha256").apply { isAccessible = true }
            .set(SpeechModel.Small, MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        val server = serve { s -> s.createContext("/m") { ex ->
            ex.sendResponseHeaders(200, bytes.size.toLong())
            try { for (i in bytes.indices step 100_000) { ex.responseBody.write(bytes, i, minOf(100_000, bytes.size - i)); ex.responseBody.flush(); Thread.sleep(50) }; ex.close() } catch (_: Exception) {}
        } }
        val web = OkHttpClient.Builder().addInterceptor { c -> c.proceed(c.request().newBuilder().url("http://127.0.0.1:${server.address.port}/m").build()) }.build()
        val alone = SpeechModels(context, web)
        alone.ensure(SpeechModel.Small, {}, {}); assertTrue(alone.isReady(SpeechModel.Small)); alone.delete(SpeechModel.Small)
        val one = scope.async { runCatching { alone.ensure(SpeechModel.Small, {}, {}) } }
        delay(500)
        val two = scope.async { runCatching { alone.ensure(SpeechModel.Small, {}, {}) } }
        val results = listOf(one.await(), two.await())
        println("AUDIT F24 alone: ok; together: $results ready=${alone.isReady(SpeechModel.Small)}")
        server.stop(0)
        assertTrue(results.any { it.isFailure })
    }

    @Test fun `F25 every ten seconds is another row`() = runBlocking {
        val e = episode(show(), "e"); val stats = ListeningStats(db)
        repeat(6) { stats.recordListening(e, "Field Notes", 10_000, 0, 1_000L + it * 10_000) }
        println("AUDIT F25 rows for one minute=" + db.stats().allNow().size)
        assertEquals(6, db.stats().allNow().size)
    }

    @Test fun `F31 an image listed first is taken as the audio`() {
        val e = parse("""<item><title>E</title><enclosure url="https://example.com/cover.jpg" type="image/jpeg"/><enclosure url="https://example.com/e.mp3" type="audio/mpeg"/></item>""").episodes.single()
        println("AUDIT F31 audioUrl=${e.audioUrl}")
        assertTrue(e.audioUrl.endsWith("cover.jpg"))
    }

    @Test fun `F32 a download is also written to the web cache`() = runBlocking {
        val server = serve { s -> s.createContext("/a.mp3") { ex -> ex.sendResponseHeaders(200, 3_000_000); ex.responseBody.use { it.write(ByteArray(3_000_000)) } } }
        val cache = Cache(temp.newFolder("http"), 50L * 1024 * 1024)
        EpisodeAudio(context, OkHttpClient.Builder().cache(cache).build()).download("http://127.0.0.1:${server.address.port}/a.mp3") {}
        println("AUDIT F32 web cache holds ${cache.size()} bytes after a 3000000 byte download")
        assertTrue(cache.size() >= 3_000_000)
        server.stop(0)
    }

    @Test fun `S4a an undeclared nbsp fails the whole feed`() {
        val r = runCatching { parse("""<item><title>A</title><description>one&nbsp;two</description><enclosure url="https://example.com/e.mp3" type="audio/mpeg"/></item>""") }
        println("AUDIT S4a result=$r cause=${r.exceptionOrNull()?.cause}")
        assertTrue(r.isFailure)
    }

    @Test fun `S4b changed ids bring back an episode already heard`() = runBlocking {
        val url = "https://example.com/feed"
        feeds[url] = rss("S", listOf("a" to "Heard")); val id = repository.follow(url)
        repository.finish(repository.episodes(id).first().single().id)
        feeds[url] = rss("S", listOf("https://host2/a" to "Heard")); repository.refresh(id)
        val all = repository.episodes(id).first().map { it.title to it.played }
        println("AUDIT S4b episodes=$all unplayed in New=" + repository.newQueue().map { it.episode.title })
        assertEquals(2, all.size)
    }
}
