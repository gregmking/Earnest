package com.gregmking.earnest.feature.search

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.data.db.EpisodeEntity
import com.gregmking.earnest.data.db.ShowEntity
import com.gregmking.earnest.data.search.PodcastIndex
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class SearchViewModelTest {
    private lateinit var db: EarnestDatabase
    private lateinit var vm: SearchViewModel
    private val asked = CopyOnWriteArrayList<String>()

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), EarnestDatabase::class.java).allowMainThreadQueries().build()
        runBlocking {
            val show = db.shows().insert(
                ShowEntity(
                    feedUrl = "https://example.com/feed", title = "Tidewater", author = null, description = null, imageUrl = null, link = null,
                    categories = "", followed = true, followedAt = 1, etag = null, lastModified = null, refreshedAt = 1,
                ),
            )
            db.episodes().insert(
                listOf(
                    EpisodeEntity(
                        showId = show, guid = "a", title = "A natural history of the tide clock", description = null, publishedAt = 1, durationMs = null,
                        audioUrl = "https://example.com/a.mp3", audioType = null, audioBytes = null, imageUrl = null, link = null,
                        season = null, number = null, type = null, chaptersUrl = null,
                    ),
                ),
            )
        }
        // Never reaches the network: remembers what would have been sent.
        val client = OkHttpClient.Builder().addInterceptor { chain -> asked += chain.request().url.toString(); throw IOException("offline") }.build()
        vm = SearchViewModel(PodcastIndex(client), PodcastRepository(db, client))
    }

    @Test fun `feed tokens never go to directory search`() {
        val url = "https://feeds.example.com/private?token=abc"
        vm.setQuery(url)
        val found = await { it is SearchState.Results } as SearchState.Results
        assertEquals(url, found.feedUrl)
        assertTrue(asked.isEmpty())
    }

    @Test fun `bare token URLs work with a port and a local search filter`() {
        vm.setScope(SearchScope.YourEpisodes)
        vm.setQuery("feeds.example.org:8443?token=abc")
        val result = await { it is SearchState.Results } as SearchState.Results
        assertEquals("https://feeds.example.org:8443/?token=abc", result.feedUrl)
        assertTrue(asked.isEmpty())
    }

    @Test fun `clearing a local search never dispatches the old term to the directory`() {
        vm.setScope(SearchScope.YourEpisodes)
        vm.setQuery("history")
        await { it is SearchState.Results }
        vm.setQuery("")
        await { it == SearchState.Idle }
        assertTrue(asked.isEmpty())
    }

    @After fun tearDown() = db.close()

    private fun await(check: (SearchState) -> Boolean): SearchState {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50))
            vm.state.value.let { if (check(it)) return it }
            Thread.sleep(10)
        }
        error("Still ${vm.state.value}")
    }

    @Test fun `searching only your episodes sends nothing`() {
        vm.setScope(SearchScope.YourEpisodes)
        vm.setQuery("history")
        val found = await { it is SearchState.Results } as SearchState.Results
        assertEquals(listOf("A natural history of the tide clock"), found.episodes.map { it.episode.title })
        assertTrue(asked.isEmpty())
    }

    @Test fun `marking a result played shows on it at once`() {
        vm.setScope(SearchScope.YourEpisodes)
        vm.setQuery("history")
        val found = await { it is SearchState.Results } as SearchState.Results
        runBlocking { db.episodes().finish(found.episodes.single().episode.id, 5) }
        await { it is SearchState.Results && it.episodes.single().episode.played }
    }

    @Test fun `only podcasts leaves your episodes out, and clearing the search goes back to both`() {
        vm.setQuery("history")
        assertEquals(1, (await { it is SearchState.Failed } as SearchState.Failed).episodes.size)
        vm.setScope(SearchScope.Podcasts)
        await { it is SearchState.Failed && it.episodes.isEmpty() }
        vm.setQuery("")
        await { it == SearchState.Idle }
        assertNull(vm.scope.value)
    }
}
