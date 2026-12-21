package com.gregmking.earnest.feature.home

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.core.design.EarnestTheme
import com.gregmking.earnest.core.ui.LocalSnackbarHostState
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.data.downloads.DownloadRepository
import com.gregmking.earnest.feature.search.LocalPodcastSearch
import com.gregmking.earnest.feature.search.PodcastSearch
import com.gregmking.earnest.settings.SettingsRepository
import com.gregmking.earnest.transcription.EpisodeAudio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the tabs have in common: their refresh messages, and keeping their place. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w412dp-h915dp-420dpi")
class TabsTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val temp = TemporaryFolder()

    private class Refreshing(r: PodcastRepository, s: SettingsRepository, d: DownloadRepository) : RefreshingViewModel(r, s, d)

    private fun refreshing(): RefreshingViewModel {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, EarnestDatabase::class.java).allowMainThreadQueries().build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val settings = SettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { temp.root.resolve("s.preferences_pb") }, scope)
        val client = OkHttpClient()
        val downloads = DownloadRepository(context, db.episodes(), db.shows(), EpisodeAudio(context, client), settings, scope)
        return Refreshing(PodcastRepository(db, client), settings, downloads)
    }

    @Test fun `a refresh problem's message stays for its time, then is done with`() {
        val vm = refreshing()
        val host = SnackbarHostState()
        rule.mainClock.autoAdvance = false
        rule.setContent { CompositionLocalProvider(LocalSnackbarHostState provides host) { RefreshProblems(vm) } }
        rule.mainClock.advanceTimeBy(200)
        vm.problem.value = RefreshProblem.Offline
        rule.mainClock.advanceTimeBy(1_000)
        rule.runOnIdle { assertNotNull(host.currentSnackbarData) }

        rule.runOnIdle { host.currentSnackbarData?.dismiss() }
        rule.mainClock.advanceTimeBy(200)
        rule.runOnIdle {
            assertNull(host.currentSnackbarData)
            assertNull(vm.problem.value)
        }
    }

    @Test fun `a newer refresh problem isn't cleared with the one before it`() {
        val vm = refreshing()
        vm.problem.value = RefreshProblem.Offline
        vm.problemShown(RefreshProblem.SomeFailed)
        assertEquals(RefreshProblem.Offline, vm.problem.value)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test fun `a tab comes back to its place once its list has loaded`() {
        val list = LazyListState()
        var shown by mutableStateOf(true)
        var loading by mutableStateOf(false)
        rule.setContent {
            val searchState = rememberSearchBarState()
            val search = remember { PodcastSearch(searchState, TextFieldState()) }
            EarnestTheme {
                CompositionLocalProvider(LocalPodcastSearch provides search) {
                    if (shown) TabScaffold(
                        title = "Shows", subtitle = null, contentPadding = PaddingValues(), onSettings = {},
                        listState = list, loading = loading, empty = if (loading) ({}) else null,
                    ) { items(100) { Text("Show $it") } }
                }
            }
        }
        rule.runOnIdle { list.requestScrollToItem(40) }
        rule.runOnIdle { assertEquals(40, list.firstVisibleItemIndex) }

        rule.runOnIdle { shown = false }
        rule.runOnIdle { loading = true; shown = true }
        rule.runOnIdle { loading = false }
        rule.runOnIdle { assertEquals(40, list.firstVisibleItemIndex) }
    }
}
