package com.gregmking.earnest.data.search

import com.gregmking.earnest.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import com.gregmking.earnest.data.network.await
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** A show found by search, before it's followed. */
data class SearchResult(
    val feedUrl: String,
    val title: String,
    val author: String?,
    val imageUrl: String?,
    val category: String?,
    val episodeCount: Int?,
)

/** Search isn't set up in this build: it was built without a Podcast Index key. */
class SearchNotConfiguredException : IOException("No Podcast Index key in this build")

/**
 * Podcast search through [Podcast Index](https://podcastindex.org), a free, open directory. Only
 * the search words go out, signed with the app's key as the API requires.
 */
@Singleton
class PodcastIndex @Inject constructor(private val client: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    val configured: Boolean get() = BuildConfig.PODCAST_INDEX_KEY.isNotEmpty() && BuildConfig.PODCAST_INDEX_SECRET.isNotEmpty()

    suspend fun search(query: String): List<SearchResult> = withContext(Dispatchers.IO) {
        if (!configured) throw SearchNotConfiguredException()
        val url = "https://api.podcastindex.org/api/1.0/search/byterm".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("max", "40")
            .build()
        parse(request(url))
    }

    suspend fun trending(category: String?): List<SearchResult> = withContext(Dispatchers.IO) {
        val url = "https://api.podcastindex.org/api/1.0/podcasts/trending".toHttpUrl().newBuilder()
            .addQueryParameter("max", "20")
            .apply { if (category != null) addQueryParameter("cat", category) }
            .build()
        parse(request(url))
    }

    @Serializable private class Categories(val feeds: List<Category> = emptyList())
    @Serializable private class Category(val name: String = "")

    suspend fun categories(): List<String> = withContext(Dispatchers.IO) {
        val body = request("https://api.podcastindex.org/api/1.0/categories/list".toHttpUrl())
        json.decodeFromString<Categories>(body).feeds.map { it.name }.filter { it.isNotBlank() }.distinct().sorted()
    }

    private suspend fun request(url: okhttp3.HttpUrl): String {
        if (!configured) throw SearchNotConfiguredException()
        val now = (System.currentTimeMillis() / 1000).toString()
        val request = Request.Builder().url(url)
            .header("X-Auth-Key", BuildConfig.PODCAST_INDEX_KEY)
            .header("X-Auth-Date", now)
            .header("Authorization", sha1(BuildConfig.PODCAST_INDEX_KEY + BuildConfig.PODCAST_INDEX_SECRET + now))
            .build()
        return client.newCall(request).await().use { response ->
            if (!response.isSuccessful) throw IOException("Podcast Index answered ${response.code}")
            response.body.string()
        }
    }

    internal fun parse(body: String): List<SearchResult> =
        json.decodeFromString<SearchResponse>(body).feeds
            .filter { it.url.isNotBlank() && it.title.isNotBlank() && !it.dead }
            .distinctBy { it.url }
            .map { feed ->
                SearchResult(
                    feedUrl = feed.url,
                    title = feed.title.trim(),
                    author = (feed.author.ifBlank { feed.ownerName }).trim().ifEmpty { null },
                    imageUrl = (feed.artwork.ifBlank { feed.image }).trim().ifEmpty { null },
                    category = feed.categories?.values?.firstOrNull(),
                    episodeCount = feed.episodeCount?.takeIf { it > 0 },
                )
            }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    @Serializable
    private class SearchResponse(val feeds: List<IndexFeed> = emptyList())

    @Serializable
    private class IndexFeed(
        val url: String = "",
        val title: String = "",
        val author: String = "",
        val ownerName: String = "",
        val image: String = "",
        val artwork: String = "",
        val categories: Map<String, String>? = null,
        val episodeCount: Int? = null,
        @SerialName("dead") private val deadFlag: Int = 0,
    ) {
        val dead: Boolean get() = deadFlag != 0
    }
}
