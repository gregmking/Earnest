package com.gregmking.earnest.transcription

import android.content.Context
import com.gregmking.earnest.data.network.NetworkModule
import com.gregmking.earnest.data.network.await
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import kotlin.coroutines.coroutineContext

/**
 * The speech models Earnest can transcribe with: Moonshine, an open English model (MIT licence),
 * as sherpa-onnx packages it. Downloaded once from sherpa-onnx's GitHub releases, pinned by file
 * and checked against its SHA-256 before use.
 */
enum class SpeechModel(
    val folder: String,
    val downloadBytes: Long,
    val sha256: String,
) {
    /** Moonshine Base: the more accurate. */
    Standard("sherpa-onnx-moonshine-base-en-int8", 250_807_309, "21870cecaa2e44e4e2bf63e02d1072bed183ccd10284871353bd9d24dad14e5e"),
    /** Moonshine Tiny: under half the download, a little less accurate. */
    Small("sherpa-onnx-moonshine-tiny-en-int8", 107_600_538, "d5fe6ec4334fef36255b2a4010412cad4c007e33103fec62fb5d17cad88086f2");

    val url get() = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$folder.tar.bz2"

    companion object {
        /** The files sherpa-onnx needs from the download; the rest (test audio) is skipped. */
        val FILES = listOf("preprocess.onnx", "encode.int8.onnx", "uncached_decode.int8.onnx", "cached_decode.int8.onnx", "tokens.txt", "LICENSE")
    }
}

/** Downloaded speech models, kept in the app's own storage (not backed up). */
@Singleton
class SpeechModels @Inject constructor(
    @ApplicationContext private val context: Context,
    client: OkHttpClient,
) {
    private val client = NetworkModule.uncached(client)

    /** One at a time: two transcriptions started together share the download. */
    private val installing = Mutex()
    private val root get() = File(context.noBackupFilesDir, "speech")

    fun dir(model: SpeechModel) = File(root, model.folder)

    private val _installed = MutableStateFlow(SpeechModel.entries.filter(::isReady).toSet())
    /** The models on the phone now. */
    val installed: StateFlow<Set<SpeechModel>> = _installed

    fun isReady(model: SpeechModel) = SpeechModel.FILES.all { File(dir(model), it).isFile }

    /** Space the model takes, in bytes. */
    fun sizeOnDisk(model: SpeechModel): Long = dir(model).listFiles()?.sumOf { it.length() } ?: 0

    /**
     * Downloads, checks and unpacks [model] if it isn't here yet. [onProgress] gets 0 to 1 for the
     * download, then [onUnpack] is called as unpacking starts. Throws
     * if the download fails or doesn't match its checksum; a partial download is never used.
     */
    suspend fun ensure(model: SpeechModel, onProgress: (Float) -> Unit, onUnpack: () -> Unit) = withContext(Dispatchers.IO) {
        installing.withLock { install(model, onProgress, onUnpack) }
    }

    private suspend fun install(model: SpeechModel, onProgress: (Float) -> Unit, onUnpack: () -> Unit) {
        if (isReady(model)) return
        root.mkdirs()
        val archive = File(context.cacheDir, "${model.folder}.tar.bz2")
        try {
            download(model, archive, onProgress)
            onUnpack()
            val unpacking = File(root, "${model.folder}.unpacking").apply { deleteRecursively(); mkdirs() }
            TarArchiveInputStream(BZip2CompressorInputStream(archive.inputStream().buffered())).use { tar ->
                while (true) {
                    val entry = tar.nextEntry ?: break
                    val name = entry.name.substringAfterLast('/')
                    if (entry.isDirectory || name !in SpeechModel.FILES) continue
                    coroutineContext.ensureActive()
                    File(unpacking, name).outputStream().use { tar.copyTo(it) }
                }
            }
            if (!SpeechModel.FILES.all { File(unpacking, it).isFile }) throw IOException("Speech model download is missing files")
            dir(model).deleteRecursively()
            if (!unpacking.renameTo(dir(model))) throw IOException("Couldn't move the speech model into place")
            _installed.value = _installed.value + model
        } finally {
            archive.delete()
            File(root, "${model.folder}.unpacking").deleteRecursively()
        }
    }

    private suspend fun download(model: SpeechModel, to: File, onProgress: (Float) -> Unit) {
        val digest = MessageDigest.getInstance("SHA-256")
        client.newCall(Request.Builder().url(model.url).build()).await().use { response ->
            if (!response.isSuccessful) throw IOException("Speech model download answered ${response.code}")
            val total = response.body.contentLength().takeIf { it > 0 } ?: model.downloadBytes
            var done = 0L
            var reported = -1
            response.body.byteStream().use { input ->
                to.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        done += n
                        val percent = (done * 100 / total).toInt()
                        if (percent != reported) { reported = percent; onProgress((done.toFloat() / total).coerceAtMost(1f)) }
                    }
                }
            }
        }
        val sum = digest.digest().joinToString("") { "%02x".format(it) }
        if (sum != model.sha256) throw IOException("Speech model download didn't match its checksum")
    }

    fun delete(model: SpeechModel) {
        dir(model).deleteRecursively()
        _installed.value = _installed.value - model
    }
}
