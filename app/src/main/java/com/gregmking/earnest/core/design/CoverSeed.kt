package com.gregmking.earnest.core.design

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Seeds already worked out, by artwork address; covers don't change color between screens. */
private val seeds = ConcurrentHashMap<String, Int>()
private const val NONE = 0

/**
 * The seed color of the artwork at [url], for [CoverTheme]: loaded small from Coil's cache
 * (usually already there from a list), then picked as Android picks wallpaper colors. Null while
 * loading, and for artwork with no usable color.
 */
@Composable
fun rememberCoverSeed(url: String?): Int? {
    val context = LocalContext.current
    return produceState(url?.let { seeds[it]?.takeIf { s -> s != NONE } }, url) {
        if (url == null) { value = null; return@produceState }
        seeds[url]?.let { value = it.takeIf { s -> s != NONE }; return@produceState }
        val request = ImageRequest.Builder(context).data(url).size(SEED_PX).allowHardware(false).build()
        val bitmap: Bitmap = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap() ?: return@produceState
        val seed = withContext(Dispatchers.Default) { CoverColors.seed(bitmap) }
        seeds[url] = seed ?: NONE
        value = seed
    }.value
}

private const val SEED_PX = 128
