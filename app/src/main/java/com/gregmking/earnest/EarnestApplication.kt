package com.gregmking.earnest

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.gregmking.earnest.data.refresh.EpisodeNotifier
import com.gregmking.earnest.data.refresh.RefreshWorker
import com.gregmking.earnest.playback.widget.EarnestWidget
import com.gregmking.earnest.transcription.AudioCleanup
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import javax.inject.Provider

@HiltAndroidApp
class EarnestApplication : Application(), SingletonImageLoader.Factory, Configuration.Provider {
    @Inject lateinit var imageLoader: Provider<ImageLoader>
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var audioCleanup: AudioCleanup
    @Inject lateinit var notifier: EpisodeNotifier

    override fun onCreate() {
        super.onCreate()
        notifier.ensureChannel()
        RefreshWorker.schedule(this)
        AppShortcuts.publish(this)
        EarnestWidget.refreshPreview(this)
        audioCleanup.start()
    }

    // Artwork loads through the app's own HTTP client and disk cache.
    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader.get()

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()
}
