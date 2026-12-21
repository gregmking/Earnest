package com.gregmking.earnest.audit

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.R
import com.gregmking.earnest.core.design.EarnestTheme
import com.gregmking.earnest.core.ui.LocalSnackbarHostState
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.db.ChapterEntity
import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.data.downloads.DownloadRepository
import com.gregmking.earnest.feature.episodes.ChapterRow
import com.gregmking.earnest.feature.home.RefreshProblem
import com.gregmking.earnest.feature.home.RefreshProblems
import com.gregmking.earnest.feature.home.RefreshingViewModel
import com.gregmking.earnest.settings.SettingsRepository
import com.gregmking.earnest.transcription.EpisodeAudio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w412dp-h915dp-420dpi")
class AuditUiTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val temp = TemporaryFolder()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    private class Vm(r: PodcastRepository, s: SettingsRepository, d: DownloadRepository) : RefreshingViewModel(r, s, d)

    @Test fun `F10 a refresh problem's message is gone at once`() {
        val db = Room.inMemoryDatabaseBuilder(context, EarnestDatabase::class.java).allowMainThreadQueries().build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val settings = SettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { temp.root.resolve("s.preferences_pb") }, scope)
        val client = OkHttpClient()
        val vm = Vm(PodcastRepository(db, client), settings, DownloadRepository(context, db.episodes(), db.shows(), EpisodeAudio(context, client), settings, scope))
        val host = SnackbarHostState(); val control = SnackbarHostState()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            LaunchedEffect(Unit) { control.showSnackbar("control") }
            CompositionLocalProvider(LocalSnackbarHostState provides host) { RefreshProblems(vm) }
        }
        rule.mainClock.advanceTimeBy(200)
        vm.problem.value = RefreshProblem.Offline
        var shown = 0
        repeat(60) { rule.mainClock.advanceTimeByFrame(); rule.runOnIdle { if (host.currentSnackbarData != null) shown++ } }
        println("AUDIT F10 frames with the message, of 60: $shown; control still showing: ${control.currentSnackbarData != null}; problem=${vm.problem.value}")
        assertNull(vm.problem.value)
        assertNotNull(control.currentSnackbarData)
        assertNull(host.currentSnackbarData)
    }

    private fun tapLink(url: String): Throwable? {
        shadowOf(context as Application).checkActivities(true)
        rule.setContent { EarnestTheme { Column { ChapterRow(ChapterEntity(1, 0, "Intro", url, null), 0, 1, false, false, Color.White, {}) } } }
        return runCatching { rule.onNodeWithContentDescription(context.getString(R.string.chapter_link)).performClick(); rule.waitForIdle() }.exceptionOrNull()
    }

    @Test fun `F06 a chapter link no app can open throws`() {
        val e = tapLink("example.com/no scheme")
        println("AUDIT F06 thrown: $e")
        assertNotNull(e)
        assertTrue(generateSequence(e) { it.cause }.any { it is IllegalArgumentException || it is android.content.ActivityNotFoundException })
    }

    private class Kept(val name: String, val log: MutableList<String>) : ViewModel() { override fun onCleared() { log += name } }

    @Test fun `F07 F14 F30 leaving Settings or a tab other than New ends its view model and saved state`() {
        val log = mutableListOf<String>(); val made = mutableListOf<String>()
        val stack = mutableStateListOf<String>("new")
        rule.setContent {
            NavDisplay(
                backStack = stack, onBack = {},
                entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
                entryProvider = { key ->
                    androidx.navigation3.runtime.NavEntry(key) {
                        viewModel<Kept>(initializer = { Kept(key, log) }); rememberSaveable { made += key; made.size }; Text(key)
                    }
                },
            )
        }
        fun tab(name: String) { rule.runOnIdle { stack.clear(); stack.add("new"); if (name != "new") stack.add(name) }; rule.waitForIdle() }
        rule.waitForIdle()
        tab("shows"); println("AUDIT F14 New to Shows cleared: $log"); assertEquals(emptyList<String>(), log)
        tab("new"); println("AUDIT F14 Shows to New cleared: $log"); assertEquals(listOf("shows"), log)
        tab("shows"); println("AUDIT F30 state made: $made"); assertEquals(listOf("new", "shows", "shows"), made)
        rule.runOnIdle { stack.add("settings") }; rule.waitForIdle()
        rule.runOnIdle { stack.removeAt(stack.lastIndex) }; rule.waitForIdle()
        println("AUDIT F07 after leaving Settings cleared: $log"); assertTrue("settings" in log)
    }
}
