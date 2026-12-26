package com.gregmking.earnest.transcription

import android.content.Context
import com.gregmking.earnest.data.network.NetworkModule
import com.gregmking.earnest.data.network.await
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.coroutines.coroutineContext

/**
 * Copies of episodes' audio kept on the phone while they're transcribed and listened to. The
 * player plays a copy in place of the stream when there is one, so the transcript's times (and
 * the ads found in it) match what's heard: shows that insert ads can serve different audio on
 * every request. A copy goes when the episode is played.
 */
@Singleton
class EpisodeAudio @Inject constructor(
    @ApplicationContext private val context: Context,
    client: OkHttpClient,
) {
    private val client = NetworkModule.uncached(client)
    private val root get() = File(context.noBackupFilesDir, "audio")

    /** One download per address at a time: an offline download and a transcription share the same file. */
    private val locks = ConcurrentHashMap<String, Mutex>()

    /** Where the copy of [audioUrl] is kept, whether or not it's there. Named by the address, so the player can find it. */
    fun file(audioUrl: String): File {
        // Looked up every time the player opens audio (each seek), so no String.format per byte.
        val digest = MessageDigest.getInstance("SHA-256").digest(audioUrl.toByteArray())
        val name = CharArray(32)
        for (i in 0 until 16) {
            val b = digest[i].toInt() and 0xff
            name[2 * i] = HEX[b ushr 4]
            name[2 * i + 1] = HEX[b and 0x0f]
        }
        return File(root, String(name))
    }

    /** The copy of [audioUrl], if it's been fully downloaded. */
    fun copyOf(audioUrl: String): File? = file(audioUrl).takeIf { it.isFile }

    /** Downloads [audioUrl] unless it's here already. [onProgress] gets 0 to 1 when the size is known. */
    suspend fun download(audioUrl: String, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        locks.getOrPut(audioUrl) { Mutex() }.withLock { downloadLocked(audioUrl, onProgress) }
    }

    /**
     * What a stopped download got is kept, and the next one carries on from there when the server
     * can say it's still the same file; if not, it starts over.
     */
    private suspend fun downloadLocked(audioUrl: String, onProgress: (Float) -> Unit): File {
        copyOf(audioUrl)?.let { return it }
        root.mkdirs()
        val target = file(audioUrl)
        val partial = partialOf(target)
        if (!fetch(audioUrl, target, onProgress)) {
            drop(target)
            if (!fetch(audioUrl, target, onProgress)) {
                drop(target)
                throw IOException("Episode download did not return a complete file")
            }
        }
        coroutineContext.ensureActive()
        if (partial.length() < MIN_BYTES) {
            drop(target)
            throw NotAudioException()
        }
        if (!partial.renameTo(target)) throw IOException("Couldn't keep the episode's audio")
        validatorOf(target).delete()
        return target
    }

    /** Gets the file, or the rest of it. False if the rest can't be had, and it has to start over. */
    private suspend fun fetch(audioUrl: String, target: File, onProgress: (Float) -> Unit): Boolean {
        val partial = partialOf(target)
        val have = partial.length()
        val validator = if (have > 0) runCatching { validatorOf(target).readText() }.getOrNull()?.takeIf { it.isNotBlank() } else null
        val request = Request.Builder().url(audioUrl).header("Accept-Encoding", "identity").apply {
            if (validator != null) {
                header("Range", "bytes=$have-")
                // Changed since: the server sends all of it instead.
                header("If-Range", validator)
            }
        }.build()
        client.newCall(request).await().use { response ->
            if (response.code == 416 && validator != null) return false
            if (!response.isSuccessful) throw IOException("Episode download answered ${response.code}")
            val resumed = response.code == 206
            val length = response.body.contentLength()
            val total = if (resumed) {
                // Only a response to our conditional Range request can be joined to the partial.
                // If a server sends a shorter range rather than all the rest, retry from zero.
                if (validator == null) return false
                fullRangeTotal(response.headers.values("Content-Range").singleOrNull(), have, length) ?: return false
            } else length
            if (!resumed) {
                // Checked before what's here is given up: a Wi-Fi sign-in page answers for any address.
                if (!isAudio(response.header("Content-Type"), response.peekBody(SNIFF_BYTES).bytes())) throw NotAudioException()
                partial.delete()
                // A weak validator only says the file is about the same, which isn't enough to join two halves.
                val tag = response.header("ETag")?.takeIf { !it.startsWith("W/") } ?: response.header("Last-Modified")
                validatorOf(target).writeText(tag.orEmpty())
            }
            var done = if (resumed) have else 0L
            response.body.byteStream().use { input ->
                FileOutputStream(partial, resumed).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var reported = -1
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (total >= 0 && n.toLong() > total - done) {
                            throw IOException("Episode download exceeded its declared size")
                        }
                        output.write(buffer, 0, n)
                        done += n
                        if (total > 0) {
                            val percent = (done * 100 / total).toInt()
                            if (percent != reported) { reported = percent; onProgress(done.toFloat() / total) }
                        }
                    }
                }
            }
            // A clean EOF isn't proof of completion for an unknown-length (e.g. chunked)
            // range body. Leave the bytes we did get as a partial, never as a playable copy.
            if (total >= 0 && done != total) throw IOException("Episode download ended before its declared size")
        }
        return true
    }

    private fun partialOf(target: File) = File(root, target.name + PART)

    /** Says which version of the file the partial one is of. */
    private fun validatorOf(target: File) = File(root, target.name + ".version" + PART)

    private fun drop(target: File) {
        partialOf(target).delete()
        validatorOf(target).delete()
    }

    /** How much of [audioUrl] a stopped download left, in bytes. */
    fun partialBytes(audioUrl: String): Long = partialOf(file(audioUrl)).length()

    /** Forgets a download that was cancelled, once it has stopped. */
    suspend fun dropPartial(audioUrl: String) = withContext(Dispatchers.IO) {
        locks.getOrPut(audioUrl) { Mutex() }.withLock { drop(file(audioUrl)) }
    }

    /** Clears out what downloads left that nobody came back for. */
    fun dropOldPartials(before: Long = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(7)) {
        root.listFiles()?.forEach { if (it.name.endsWith(PART) && it.lastModified() < before) it.delete() }
    }

    /** The copy of [audioUrl], unless what was kept isn't audio, which earlier versions didn't check. */
    fun soundCopyOf(audioUrl: String): File? = copyOf(audioUrl)?.takeIf { copy ->
        isAudio(null, copy.inputStream().use { it.readNBytes(SNIFF_BYTES.toInt()) })
    }

    fun delete(audioUrl: String) {
        file(audioUrl).delete()
    }

    fun hasCopies(): Boolean = root.listFiles()?.any { it.isFile && !it.name.endsWith(PART) } == true

    /** Space the copies take, in bytes. */
    fun size(): Long = root.listFiles()?.sumOf { it.length() } ?: 0

    /** Removes every copy; the player goes back to streaming. */
    fun clear() {
        root.deleteRecursively()
    }
}

/** The total size, only if the response describes all remaining bytes of the file. */
private fun fullRangeTotal(header: String?, offset: Long, length: Long): Long? {
    val range = CONTENT_RANGE.matchEntire(header.orEmpty()) ?: return null
    val (first, last, size) = range.destructured
    val start = first.toLongOrNull() ?: return null
    val end = last.toLongOrNull() ?: return null
    val total = size.toLongOrNull() ?: return null
    if (start != offset || total <= offset || end != total - 1) return null
    if (length >= 0 && length != total - offset) return null
    return total
}

/** The address answered with something other than an episode, such as a Wi-Fi sign-in page. */
class NotAudioException : IOException("The download isn't audio")

/** Rules out what's surely not an audio file: web pages, error messages and streaming playlists. */
internal fun isAudio(type: String?, start: ByteArray): Boolean {
    val mime = type?.substringBefore(';')?.trim()?.lowercase()
    if (mime != null && (mime == "text/html" || mime == "application/xhtml+xml" || "mpegurl" in mime)) return false
    val text = String(start, Charsets.ISO_8859_1).removePrefix("\u00EF\u00BB\u00BF").trimStart()
    return !text.startsWith("<") && !text.startsWith("{") && !text.startsWith("#EXTM3U")
}

private val CONTENT_RANGE = Regex("""bytes (\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)
private const val PART = ".part"
private const val SNIFF_BYTES = 64L

/** Under half a second of audio. */
private const val MIN_BYTES = 4 * 1024L
private val HEX = "0123456789abcdef".toCharArray()
