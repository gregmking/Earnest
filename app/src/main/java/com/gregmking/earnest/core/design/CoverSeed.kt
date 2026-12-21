package com.gregmking.earnest.core.design

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** What a cover's colors say: its [seed] for [CoverTheme], whether it's [dark], and sampled backdrop data. */
data class CoverLook(
    val seed: Int?,
    val dark: Boolean,
    val image: ImageBitmap? = null,
    val edges: ArtEdges? = null,
)

/** Looks already worked out, by artwork address; covers don't change color between screens. */
private val looks = ConcurrentHashMap<String, CoverLook>()

/**
 * The look of the artwork at [url]: loaded small from Coil's cache (usually already there from a
 * list), with its seed picked as Android picks wallpaper colors and edges measured for ambient backdrop.
 */
@Composable
fun rememberCoverLook(url: String?): CoverLook? {
    val context = LocalContext.current
    return produceState(url?.let(looks::get), url) {
        if (url == null) { value = null; return@produceState }
        looks[url]?.let { value = it; return@produceState }
        val request = ImageRequest.Builder(context).data(url).size(SEED_PX).allowHardware(false).build()
        val bitmap: Bitmap = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap() ?: return@produceState
        value = withContext(Dispatchers.Default) {
            CoverLook(
                seed = CoverColors.seed(bitmap),
                dark = isDark(bitmap),
                image = bitmap.asImageBitmap(),
                edges = ArtEdges.of(bitmap),
            )
        }.also { looks[url] = it }
    }.value
}

/** The seed color of the artwork at [url]; null while loading, and for artwork with no usable color. */
@Composable
fun rememberCoverSeed(url: String?): Int? = rememberCoverLook(url)?.seed

/** Whether a picture's average color is in the darker half of perceived lightness. */
internal fun isDark(bitmap: Bitmap): Boolean {
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    val lab = DoubleArray(3)
    ColorUtils.colorToLAB(
        Color.rgb(
            pixels.sumOf { Color.red(it).toLong() }.div(pixels.size).toInt(),
            pixels.sumOf { Color.green(it).toLong() }.div(pixels.size).toInt(),
            pixels.sumOf { Color.blue(it).toLong() }.div(pixels.size).toInt(),
        ),
        lab,
    )
    return lab[0] < 50.0
}

private const val SEED_PX = 128
