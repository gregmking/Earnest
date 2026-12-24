package com.gregmking.earnest

import android.app.Activity
import android.app.SearchManager
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.graphics.drawable.Icon
import android.net.Uri
import com.gregmking.earnest.playback.widget.EarnestWidget
import com.gregmking.earnest.data.PodcastRepository
import android.content.Intent
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.gregmking.earnest.core.design.EarnestTheme
import com.gregmking.earnest.core.design.ThemeMode
import com.gregmking.earnest.data.backup.LibrarySnapshot
import com.gregmking.earnest.navigation.AppShell
import com.gregmking.earnest.playback.PlayerConnection
import com.gregmking.earnest.settings.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var settings: SettingsRepository

    @Inject lateinit var playback: PlayerConnection

    @Inject lateinit var library: LibrarySnapshot

    /** Goes up by one each time Now Playing should open (from the notification, the widget or a shortcut). */
    private var openNowPlaying by mutableIntStateOf(0)

    /** Goes up by one each time search should open (from its shortcut). */
    private var openSearch by mutableIntStateOf(0)

    /** Episode opened directly from a new-episode notification (seq, episodeId). */
    private var openEpisode by mutableStateOf<Pair<Int, Long>?>(null)

    private var feed by mutableStateOf<String?>(null)
    private var document by mutableStateOf<Uri?>(null)
    var floating by mutableStateOf(false)
        private set

    fun updatePip(watching: Boolean, playing: Boolean, ratio: Float) {
        if (!packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        fun action(icon: Int, label: Int, command: String, code: Int) =
            RemoteAction(Icon.createWithResource(this, icon), getString(label), getString(label),
                EarnestWidget.button(this, command, code))
        val commands = listOf(
            action(R.drawable.ic_skip_back, R.string.skip_back_setting, EarnestWidget.BACK, 2),
            action(if (playing) R.drawable.ic_pause_fill else R.drawable.ic_play_arrow_fill,
                if (playing) R.string.pause else R.string.play, EarnestWidget.PLAY_PAUSE, 1),
            action(R.drawable.ic_skip_forward, R.string.skip_forward_setting, EarnestWidget.FORWARD, 3),
        )
        setPipParamsIfOpen(PictureInPictureParams.Builder()
            .setAspectRatio(android.util.Rational((ratio.coerceIn(0.42f, 2.38f) * 1000).toInt(), 1000))
            .setActions(commands).setAutoEnterEnabled(watching && playing).build())
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        floating = isInPictureInPictureMode
    }

    override fun onStop() {
        if (floating) playback.setVideoMode(false)
        super.onStop()
        // Android backs the app up while it's closed.
        if (!isChangingConfigurations) library.saveSoon()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // The first frame waits (behind the system splash screen) until the saved theme is read,
        // a few milliseconds, so it's already in the right theme, without blocking the main thread.
        var initialTheme by mutableStateOf<ThemeMode?>(null)
        lifecycleScope.launch { initialTheme = settings.themeMode.first() }
        val content = findViewById<View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val ready = initialTheme != null
                if (ready) content.viewTreeObserver.removeOnPreDrawListener(this)
                return ready
            }
        })
        setContent {
            val first = initialTheme
            if (first != null) {
                val theme by settings.themeMode.collectAsStateWithLifecycle(first)
                EarnestTheme(theme) {
                    AppShell(
                        openNowPlaying = openNowPlaying,
                        openSearch = openSearch,
                        sharedFeed = feed,
                        document = document,
                        consumed = { feed = null; document = null },
                        openEpisode = openEpisode,
                    )
                }
            }
        }
        if (savedInstanceState == null) handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Consumes the intent, so recreating the activity (rotation) doesn't ask again. */
    private fun handleIntent(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_SEND, Intent.ACTION_VIEW -> {
                val uri = intent.data ?: intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                if (uri?.scheme == "content") {
                    document = uri
                } else {
                    val text = uri?.toString() ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                        ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString().orEmpty()
                    feed = sharedFeedUrl(text)
                    openSearch++
                }
            }
            ACTION_OPEN_NOW_PLAYING -> openNowPlaying++
            ACTION_PLAY_NEW -> {
                AppShortcuts.reportUsed(this, AppShortcuts.ID_PLAY_NEW)
                playback.playNew()
                openNowPlaying++
            }
            ACTION_OPEN_SEARCH -> {
                AppShortcuts.reportUsed(this, AppShortcuts.ID_SEARCH)
                openSearch++
            }
            ACTION_OPEN_EPISODE -> {
                val id = intent.getLongExtra(EXTRA_EPISODE_ID, -1L)
                if (id > 0L) openEpisode = ((openEpisode?.first ?: 0) + 1) to id
            }
            // "Play Field Notes on Earnest", said to the phone. In the car it goes straight to the player.
            MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH -> {
                playback.playFromSearch(intent.getStringExtra(SearchManager.QUERY).orEmpty(), intent.extras ?: Bundle())
                openNowPlaying++
            }
            else -> return
        }
        setIntent(Intent(Intent.ACTION_MAIN))
    }

    companion object {
        /** Open straight to Now Playing. */
        const val ACTION_OPEN_NOW_PLAYING = "com.gregmking.earnest.OPEN_NOW_PLAYING"

        /** Launcher shortcuts (see [AppShortcuts]). */
        const val ACTION_PLAY_NEW = "com.gregmking.earnest.PLAY_NEW"
        const val ACTION_OPEN_SEARCH = "com.gregmking.earnest.OPEN_SEARCH"
        const val ACTION_OPEN_EPISODE = "com.gregmking.earnest.OPEN_EPISODE"
        const val EXTRA_EPISODE_ID = "episode_id"
    }
}

/**
 * Sets the picture-in-picture options, unless Android has already let go of this window. It can do that
 * before the app hears about it, and then throws; the options no longer matter by that point.
 */
internal fun Activity.setPipParamsIfOpen(params: PictureInPictureParams) {
    if (isFinishing || isDestroyed) return
    try {
        setPictureInPictureParams(params)
    } catch (e: IllegalStateException) {
        Log.w("MainActivity", "Picture-in-picture options not set: the window is gone", e)
    }
}

internal fun sharedFeedUrl(text: String): String? {
    val link = Regex("""(?i)(?:https?://|(?:feed|itpc|pcast|podcast):)\S+""").find(text)?.value ?: return null
    return PodcastRepository.normalizeFeedUrl(link)
}
