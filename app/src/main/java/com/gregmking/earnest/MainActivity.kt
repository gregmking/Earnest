package com.gregmking.earnest

import android.app.SearchManager
import android.content.Intent
import android.os.Bundle
import android.provider.MediaStore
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

    /** Goes up by one each time Now Playing should open (from the notification, the widget or a shortcut). */
    private var openNowPlaying by mutableIntStateOf(0)

    /** Goes up by one each time search should open (from its shortcut). */
    private var openSearch by mutableIntStateOf(0)

    /** Episode opened directly from a new-episode notification (seq, episodeId). */
    private var openEpisode by mutableStateOf<Pair<Int, Long>?>(null)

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
        setIntent(Intent(intent).setAction(Intent.ACTION_MAIN))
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
