package com.gregmking.earnest.transcription

import android.content.Context
import com.gregmking.earnest.data.network.await
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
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
    private val client: OkHttpClient,
) {
    private val root get() = File(context.noBackupFilesDir, "audio")
    private val locks = Array(16) { Mutex() }

    /** Where the copy of [audioUrl] is kept, whether or not it's there. Named by the address, so the player can find it. */
    fun file(audioUrl: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(audioUrl.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(root, hash.take(32))
    }

    /** The copy of [audioUrl], if it's been fully downloaded. */
    fun copyOf(audioUrl: String): File? = file(audioUrl).takeIf { it.isFile }

    /**
     * Downloads [audioUrl] unless it's here already. Serialized per URL so concurrent offline
     * download and transcription jobs share one transfer instead of racing on the same file.
     * [onProgress] gets 0 to 1 when the size is known.
     */
    suspend fun download(audioUrl: String, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val lock = locks[(audioUrl.hashCode() and 0x7fffffff) % locks.size]
        lock.withLock {
            copyOf(audioUrl)?.let { return@withLock it }
            root.mkdirs()
            val target = file(audioUrl)
            val partial = File(root, "${target.name}.${UUID.randomUUID()}.part")
            try {
                client.newCall(Request.Builder().url(audioUrl).build()).await().use { response ->
                    if (!response.isSuccessful) throw IOException("Episode download answered ${response.code}")
                    val total = response.body.contentLength()
                    var done = 0L
                    response.body.byteStream().use { input ->
                        partial.outputStream().buffered().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var reported = -1
                            while (true) {
                                coroutineContext.ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                output.write(buffer, 0, n)
                                done += n
                                if (total > 0) {
                                    val percent = (done * 100 / total).toInt()
                                    if (percent != reported) { reported = percent; onProgress(done.toFloat() / total) }
                                }
                            }
                        }
                    }
                }
                if (!partial.renameTo(target)) throw IOException("Couldn't keep the episode's audio")
                target
            } finally {
                partial.delete()
            }
        }
    }

    fun delete(audioUrl: String) {
        file(audioUrl).delete()
    }

    fun hasCopies(): Boolean = root.listFiles()?.any { it.isFile && !it.name.endsWith(".part") } == true

    /** Space the copies take, in bytes. */
    fun size(): Long = root.listFiles()?.sumOf { it.length() } ?: 0

    /** Removes every copy; the player goes back to streaming. */
    fun clear() {
        root.deleteRecursively()
    }
}
