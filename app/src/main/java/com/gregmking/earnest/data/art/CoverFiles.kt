package com.gregmking.earnest.data.art

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Small copies of artwork as files, for what's drawn outside the app: the home screen widget and
 * Android Auto. Kept in the cache, so Android clears them when it needs the room.
 */
@Singleton
class CoverFiles @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val loader: Provider<ImageLoader>,
) {
    private val folder get() = File(context.cacheDir, "covers")

    /** The copy of the artwork at [url], if there's one already. */
    fun saved(url: String?): File? = url?.let(::fileFor)?.takeIf { it.isFile }

    /** The copy of the artwork at [url], made now if needed; null when the artwork can't be read. */
    suspend fun file(url: String?): File? = withContext(Dispatchers.IO) {
        if (url == null) return@withContext null
        saved(url)?.let { return@withContext it }
        val request = ImageRequest.Builder(context).data(url).size(SIZE_PX).allowHardware(false).build()
        val bitmap = (loader.get().execute(request) as? SuccessResult)?.image?.toBitmap() ?: return@withContext null
        val file = fileFor(url)
        try {
            folder.mkdirs()
            // Written beside it and moved into place, so nobody reads half a picture.
            val part = File.createTempFile("cover", null, folder)
            part.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            if (part.renameTo(file)) file else { part.delete(); null }
        } catch (_: IOException) {
            null
        }
    }

    /** Saves embedded artwork bytes (such as ID3 chapter pictures) to cache, returning a file URI. */
    fun savePicture(bytes: ByteArray, mimeType: String?): String? {
        if (bytes.isEmpty()) return null
        val ext = when (mimeType?.lowercase()) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val file = File(folder, "chap-$hash.$ext")
        if (file.isFile) return Uri.fromFile(file).toString()
        return try {
            folder.mkdirs()
            val part = File.createTempFile("chap", null, folder)
            part.writeBytes(bytes)
            if (part.renameTo(file)) Uri.fromFile(file).toString() else { part.delete(); null }
        } catch (_: IOException) {
            null
        }
    }

    private fun fileFor(url: String) =
        File(folder, MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) } + ".jpg")

    private companion object {
        const val SIZE_PX = 320
    }
}
