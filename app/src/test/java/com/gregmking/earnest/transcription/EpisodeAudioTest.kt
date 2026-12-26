package com.gregmking.earnest.transcription

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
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

/** Downloads from a server that can be slow, change its files, or answer with something else. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class EpisodeAudioTest {
    @get:Rule val temp = TemporaryFolder()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val audio by lazy { EpisodeAudio(context, OkHttpClient()) }
    private val ranges = CopyOnWriteArrayList<String?>()
    private lateinit var server: HttpServer
    private lateinit var url: String

    private var body = ByteArray(4_000_000) { (it % 251).toByte() }
    private var tag: String? = "\"one\""
    private var type = "audio/mpeg"
    private var slow = true
    private var resumeEnd: Int? = null
    private var rangeHeaderOverride: String? = null
    private var unsolicitedPartial = false
    private var shortChunkedRange = false
    private var chunkedRange = false

    @Before fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = Executors.newCachedThreadPool()
            createContext("/a.mp3", ::answer)
            start()
        }
        url = "http://127.0.0.1:${server.address.port}/a.mp3"
    }

    @After fun tearDown() { scope.cancel(); server.stop(0) }

    private fun answer(ex: HttpExchange) {
        val range = ex.requestHeaders.getFirst("Range")
        ranges += range
        ex.responseHeaders.add("Content-Type", type)
        tag?.let { ex.responseHeaders.add("ETag", it) }
        val from = range?.takeIf { ex.requestHeaders.getFirst("If-Range") == tag }?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()
        val partial = from != null || unsolicitedPartial
        val start = from ?: 0
        val end = if (from != null) resumeEnd ?: body.lastIndex else body.lastIndex
        if (partial) ex.responseHeaders.add("Content-Range", rangeHeaderOverride ?: "bytes $start-$end/${body.size}")
        val rest = body.copyOfRange(start, end + 1)
        // A chunked response can end cleanly even when it sent fewer bytes than Content-Range promised.
        val short = from != null && shortChunkedRange
        val count = if (short) minOf(100_000, (rest.size - 1).coerceAtLeast(0)) else rest.size
        try {
            val chunked = from != null && (chunkedRange || short)
            ex.sendResponseHeaders(if (partial) 206 else 200, if (chunked) 0L else rest.size.toLong())
            for (at in 0 until count step 100_000) {
                ex.responseBody.write(rest, at, minOf(100_000, count - at))
                ex.responseBody.flush()
                if (slow) Thread.sleep(20)
            }
            ex.close()
        } catch (_: IOException) {
            // The download was stopped.
        }
    }

    /** Starts the download and stops it partway. */
    private suspend fun stopPartway() {
        var reached = 0f
        val job = scope.launch { audio.download(url) { reached = it } }
        while (reached < 0.3f) delay(5)
        job.cancelAndJoin()
        assertNull(audio.copyOf(url))
        slow = false
    }

    @Test fun `a stopped download carries on from where it was`() = runBlocking {
        stopPartway()
        val have = audio.partialBytes(url)
        assertTrue(have in 1_000_000 until body.size)
        assertFalse(audio.hasCopies())
        var first = -1f
        val file = audio.download(url) { if (first < 0) first = it }
        assertEquals(listOf(null, "bytes=$have-"), ranges.toList())
        assertTrue(first >= 0.25f)
        assertArrayEquals(body, file.readBytes())
        assertEquals(listOf(file.name), file.parentFile!!.list()!!.toList())
    }

    @Test fun `a capped range doesn't become a completed download`() = runBlocking {
        stopPartway()
        val have = audio.partialBytes(url)
        resumeEnd = (have + (body.size - have) / 2 - 1).toInt()
        assertArrayEquals(body, audio.download(url) {}.readBytes())
        assertEquals(listOf(null, "bytes=$have-", null), ranges.toList())
    }

    @Test fun `a malformed range is fetched whole instead`() = runBlocking {
        stopPartway()
        val have = audio.partialBytes(url)
        rangeHeaderOverride = "bytes $have-bad/${body.size}"
        assertArrayEquals(body, audio.download(url) {}.readBytes())
        assertEquals(listOf(null, "bytes=$have-", null), ranges.toList())
    }

    @Test fun `a range with an inconsistent body length is fetched whole instead`() = runBlocking {
        stopPartway()
        val have = audio.partialBytes(url)
        rangeHeaderOverride = "bytes $have-${body.size}/${body.size + 1}"
        assertArrayEquals(body, audio.download(url) {}.readBytes())
        assertEquals(listOf(null, "bytes=$have-", null), ranges.toList())
    }

    @Test fun `a complete chunked range is accepted and reports progress`() = runBlocking {
        stopPartway()
        val have = audio.partialBytes(url)
        chunkedRange = true
        var progress = 0f
        assertArrayEquals(body, audio.download(url) { progress = it }.readBytes())
        assertEquals(1f, progress, 0f)
        assertEquals(listOf(null, "bytes=$have-"), ranges.toList())
    }

    @Test fun `a short chunked range stays partial and can be resumed again`() = runBlocking {
        stopPartway()
        val have = audio.partialBytes(url)
        shortChunkedRange = true
        var progress = 0f
        assertTrue(runCatching { audio.download(url) { progress = it } }.exceptionOrNull() is IOException)
        assertNull(audio.copyOf(url))
        val next = audio.partialBytes(url)
        assertTrue(next > have)
        assertTrue(progress < 1f)
        shortChunkedRange = false
        assertArrayEquals(body, audio.download(url) {}.readBytes())
        assertEquals(listOf(null, "bytes=$have-", "bytes=$next-"), ranges.toList())
    }

    @Test fun `an unsolicited partial response is never published`() = runBlocking {
        slow = false
        unsolicitedPartial = true
        assertTrue(runCatching { audio.download(url) {} }.exceptionOrNull() is IOException)
        assertNull(audio.copyOf(url))
        assertEquals(0, audio.partialBytes(url))
    }

    @Test fun `a file that changed since is fetched whole`() = runBlocking {
        stopPartway()
        tag = "\"two\""
        body = ByteArray(3_000_000) { (it % 13).toByte() }
        assertArrayEquals(body, audio.download(url) {}.readBytes())
    }

    @Test fun `without a way to tell it's the same file, it starts over`() = runBlocking {
        tag = null
        stopPartway()
        assertArrayEquals(body, audio.download(url) {}.readBytes())
        assertEquals(listOf<String?>(null, null), ranges.toList())
    }

    @Test fun `a sign-in page isn't kept, and doesn't cost what was downloaded`() = runBlocking {
        stopPartway()
        val have = audio.partialBytes(url)
        val real = body
        body = "<html><body>Sign in to Hotel Wi-Fi</body></html>".toByteArray()
        tag = null
        type = "text/html"
        assertTrue(runCatching { audio.download(url) {} }.exceptionOrNull() is NotAudioException)
        assertNull(audio.copyOf(url))
        assertEquals(have, audio.partialBytes(url))
        body = real
        tag = "\"one\""
        type = "audio/mpeg"
        assertArrayEquals(body, audio.download(url) {}.readBytes())
    }

    @Test fun `a file too small to be an episode isn't kept`() = runBlocking {
        body = ByteArray(500)
        assertTrue(runCatching { audio.download(url) {} }.exceptionOrNull() is NotAudioException)
        assertEquals(0, audio.partialBytes(url))
    }

    @Test fun `cancelling forgets what was downloaded, and so does time`() = runBlocking {
        stopPartway()
        audio.dropOldPartials()
        assertTrue(audio.partialBytes(url) > 0)
        audio.dropPartial(url)
        assertEquals(0, audio.partialBytes(url))
        slow = true
        stopPartway()
        audio.dropOldPartials(before = System.currentTimeMillis() + 60_000)
        assertEquals(0, audio.partialBytes(url))
    }

    @Test fun `web pages, errors and playlists aren't audio, whatever they're called`() {
        fun start(s: String) = s.toByteArray(Charsets.ISO_8859_1)
        assertFalse(isAudio("audio/mpeg", start("  <!DOCTYPE html>")))
        assertFalse(isAudio("text/html; charset=utf-8", start("ID3")))
        assertFalse(isAudio(null, start("{\"error\":\"gone\"}")))
        assertFalse(isAudio(null, start("#EXTM3U\n#EXT-X-VERSION:3")))
        assertFalse(isAudio("application/vnd.apple.mpegurl", start("")))
        assertTrue(isAudio("text/plain", start("ID3\u0004")))
        assertTrue(isAudio(null, start("\u00FF\u00FB")))
    }

    @Test fun `episodes stay out of the web cache`() = runBlocking {
        slow = false
        val cache = Cache(temp.newFolder("http"), 50L * 1024 * 1024)
        EpisodeAudio(context, OkHttpClient.Builder().cache(cache).build()).download(url) {}
        assertEquals(0, cache.size())
    }

    @Test fun `two transcriptions starting together get the speech model one at a time`() = runBlocking {
        val now = AtomicInteger()
        val most = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            most.accumulateAndGet(now.incrementAndGet()) { a, b -> maxOf(a, b) }
            Thread.sleep(100)
            now.decrementAndGet()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("").code(503).body("".toResponseBody()).build()
        }.build()
        val models = SpeechModels(context, client)
        List(3) { scope.async { runCatching { models.ensure(SpeechModel.Small, {}, {}) } } }.awaitAll()
        assertEquals(1, most.get())
        assertFalse(File(context.cacheDir, SpeechModel.Small.folder + ".tar.bz2").exists())
    }
}
