package com.gregmking.earnest

import android.app.Application
import androidx.annotation.OptIn
import androidx.hilt.work.HiltWorkerFactory
import androidx.media3.cast.Cast
import androidx.media3.cast.CastParams
import androidx.media3.common.util.UnstableApi
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.gregmking.earnest.data.backup.LibrarySnapshot
import com.gregmking.earnest.data.backup.RestoreLibraryWorker
import com.gregmking.earnest.data.downloads.DownloadRepository
import com.gregmking.earnest.data.refresh.EpisodeNotifier
import com.gregmking.earnest.data.refresh.RefreshWorker
import com.gregmking.earnest.di.ApplicationScope
import com.gregmking.earnest.playback.widget.EarnestWidget
import com.gregmking.earnest.transcription.AudioCleanup
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@HiltAndroidApp
class EarnestApplication : Application(), SingletonImageLoader.Factory, Configuration.Provider {
    @Inject lateinit var imageLoader: Provider<ImageLoader>
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var audioCleanup: AudioCleanup
    @Inject lateinit var downloads: DownloadRepository
    @Inject lateinit var notifier: EpisodeNotifier
    @Inject lateinit var library: LibrarySnapshot
    @Inject @ApplicationScope lateinit var scope: CoroutineScope

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        // Initialize Media3 Google Cast cleanly when Google Play Services is available.
        try {
            val cast = Cast.getSingletonInstance(this)
            if (cast.needsInitialization()) {
                cast.initialize(
                    CastParams.Builder()
                        .setRemoteToLocalEnabled(true)
                        .setShowSystemOutputSwitcherOnCastButtonClick(true)
                        .build(),
                )
            }
        } catch (_: Throwable) {
        }
        audioCleanup.start()
        EarnestWidget.refreshPreview(this)
        // Housekeeping that nothing on screen waits for: off the main thread, so the first frame
        // (or the playback service, when that's what started the process) isn't held up by
        // system calls, drawing the shortcut icons and starting WorkManager.
        scope.launch {
            downloads.reconcile()
            notifier.ensureChannel()
            RefreshWorker.schedule(this@EarnestApplication)
            if (library.begin()) RestoreLibraryWorker.schedule(this@EarnestApplication)
            AppShortcuts.publish(this@EarnestApplication)
        }
    }

    // Artwork loads through the app's own HTTP client and disk cache.
    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader.get()

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()
}
