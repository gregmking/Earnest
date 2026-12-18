package com.gregmking.earnest

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import javax.inject.Provider

@HiltAndroidApp
class EarnestApplication : Application(), SingletonImageLoader.Factory {
    @Inject lateinit var imageLoader: Provider<ImageLoader>

    // Artwork loads through the app's own HTTP client and disk cache.
    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader.get()
}
