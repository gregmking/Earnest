package com.gregmking.earnest

import android.content.Intent
import android.os.Bundle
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
import com.gregmking.earnest.settings.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var settings: SettingsRepository

    /** Goes up by one each time Now Playing should open (from the playback notification). */
    private var openNowPlaying by mutableIntStateOf(0)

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
                EarnestTheme(theme) { AppShell(openNowPlaying = openNowPlaying) }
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
        if (intent?.action != ACTION_OPEN_NOW_PLAYING) return
        openNowPlaying++
        setIntent(Intent(intent).setAction(Intent.ACTION_MAIN))
    }

    companion object {
        /** Open straight to Now Playing. */
        const val ACTION_OPEN_NOW_PLAYING = "com.gregmking.earnest.OPEN_NOW_PLAYING"
    }
}
