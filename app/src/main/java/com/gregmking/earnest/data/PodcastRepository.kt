package com.gregmking.earnest.data

import android.util.Xml
import androidx.room.withTransaction
import com.gregmking.earnest.data.db.ChapterEntity
import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.data.db.EpisodeEntity
import com.gregmking.earnest.data.db.EpisodeWithShow
import com.gregmking.earnest.data.db.ShowEntity
import com.gregmking.earnest.data.network.FeedAuth
import com.gregmking.earnest.data.network.FeedLogin
import com.gregmking.earnest.data.network.LoginRequired
import com.gregmking.earnest.data.network.protectionSpace
import com.gregmking.earnest.data.db.ShowSummary
import com.gregmking.earnest.data.feed.ChaptersJson
import com.gregmking.earnest.data.feed.Feed
import com.gregmking.earnest.data.feed.FeedChapter
import com.gregmking.earnest.data.feed.FeedEpisode
import com.gregmking.earnest.data.feed.FeedParser
import com.gregmking.earnest.data.feed.NotesChapters
import com.gregmking.earnest.data.network.await
import com.gregmking.earnest.data.network.boundedString
import com.gregmking.earnest.data.opml.Opml
import com.gregmking.earnest.data.opml.OpmlFeed
import java.io.IOException
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

// A chapter list normally needs only a few kilobytes, even with links and artwork URLs.
private const val MAX_CHAPTER_BYTES = 1024 * 1024

/** The address isn't a podcast feed Earnest can read. */
class NotAFeedException(cause: Throwable? = null) : IOException("Not a podcast feed", cause)

/**
 * Shows and episodes: following, reading feeds, and what you've played. Feeds come straight from
 * each publisher; nothing goes anywhere else.
 */
@Singleton
class PodcastRepository @Inject constructor(
    private val db: EarnestDatabase,
    private val client: OkHttpClient,
) {
    private val shows = db.shows()
    private val episodes = db.episodes()
    private val chapters = db.chapters()
    private val chapterLocks = Array(16) { Mutex() }

    fun followedShows(): Flow<List<ShowSummary>> = shows.followed(newSince())

    /** Every address the shows you follow are known by, past ones included. */
    fun followedFeedUrls(): Flow<Set<String>> = shows.followedAddresses().map { all ->
        all.flatMapTo(HashSet()) { listOf(it.feedUrl) + it.formerUrls.orEmpty().lines().filter(String::isNotEmpty) }
    }

    suspend fun markBefore(id: Long, before: Long): Set<Long> = db.withTransaction {
        val changed = episodes.unplayedBefore(id, before).toSet()
        if (changed.isNotEmpty()) episodes.markBefore(id, before, System.currentTimeMillis())
        changed
    }

    fun show(id: Long): Flow<ShowEntity?> = shows.show(id)
    fun episodes(showId: Long): Flow<List<EpisodeEntity>> = episodes.forShow(showId)

    fun matchingNotes(showId: Long, term: String) = episodes.matchingNotes(showId, term)

    suspend fun archive(show: ShowEntity): List<EpisodeEntity> {
        val list = episodeList(show.id).first()
        return if (show.serial) list.sortedWith(serialOrder) else list
    }

    /** A show's episodes for its page: as [episodes], but without their show notes (description is null). */
    fun episodeList(showId: Long): Flow<List<EpisodeEntity>> = episodes.forShowList(showId)
    fun episode(id: Long): Flow<EpisodeEntity?> = episodes.episode(id)
    fun chapters(episodeId: Long) = chapters.forEpisode(episodeId)
    /** What you've played since History was cleared (see SettingsRepository.historyClearedAt). */
    fun history(clearedAt: Long): Flow<List<EpisodeWithShow>> = episodes.history(clearedAt)
    fun savedEpisodes(): Flow<List<EpisodeWithShow>> = episodes.savedEpisodes()
    fun savedCount(): Flow<Int> = episodes.savedCount()
    fun downloadedEpisodes(): Flow<List<EpisodeWithShow>> = episodes.downloadedEpisodes()
    fun downloadedCount(): Flow<Int> = episodes.downloadedCount()
    fun downloadedBytes(): Flow<Long> = episodes.downloadedBytes()
    fun episodeWithShow(id: Long): Flow<EpisodeWithShow?> = episodes.withShow(id)

    /**
     * What to play when you start [episodeId]: that episode, then (with [keepPlaying]) New's
     * other unplayed episodes after it, or all of them when it isn't in New.
     */
    suspend fun playQueue(episodeId: Long, keepPlaying: Boolean): List<EpisodeWithShow> {
        val ids = if (!keepPlaying) {
            listOf(episodeId)
        } else {
            val start = episodes.episodeNow(episodeId)
            val serial = start?.let { shows.showNow(it.showId) }?.takeIf { it.serial }
            val newIds = if (serial != null) {
                archive(serial)
                    .filter { it.id == episodeId || (!it.played && it.type != "trailer") }.map { it.id }
            } else episodes.unplayedNewIds(newSince())
            val at = newIds.indexOf(episodeId)
            listOf(episodeId) + if (at >= 0) newIds.drop(at + 1) else newIds.filter { it != episodeId }
        }
        return episodesNow(ids)
    }

    /** New's unplayed episodes, for Play all. */
    suspend fun newQueue(): List<EpisodeWithShow> = episodesNow(episodes.unplayedNewIds(newSince()))

    suspend fun episodesNow(ids: List<Long>): List<EpisodeWithShow> {
        val byId = episodes.withShowNow(ids).associateBy { it.episode.id }
        return ids.mapNotNull(byId::get)
    }

    /** Keeps your place without counting as listening, so a paused episode stays out of a cleared History. */
    suspend fun keepPosition(episodeId: Long, positionMs: Long) = episodes.keepPosition(episodeId, positionMs)

    suspend fun savePosition(episodeId: Long, positionMs: Long) {
        episodes.savePosition(episodeId, positionMs, System.currentTimeMillis())
        shows.resumeAutoDownloadForEpisode(episodeId)
    }

    suspend fun episodeNow(episodeId: Long): EpisodeEntity? = episodes.episodeNow(episodeId)

    /** Listening to a played episode again puts it back in progress, so your place is kept. */
    suspend fun startAgain(episodeId: Long, positionMs: Long) {
        episodes.startAgain(episodeId, positionMs, System.currentTimeMillis())
        shows.resumeAutoDownloadForEpisode(episodeId)
    }

    suspend fun finish(episodeId: Long) {
        episodes.finish(episodeId, System.currentTimeMillis())
        shows.resumeAutoDownloadForEpisode(episodeId)
    }

    suspend fun setDuration(episodeId: Long, durationMs: Long) = episodes.setDuration(episodeId, durationMs)

    /**
     * Fills in an episode's chapters the first time they're needed: its chapters file (Podcasting
     * 2.0 JSON chapters) when it has one, otherwise times listed in its show notes. Chapters from the
     * feed are kept. Failures are quiet: chapters are a nice extra, never a reason to show an error.
     */
    suspend fun loadChapters(episode: EpisodeEntity) {
        val id = episode.id
        val lock = chapterLocks[(id.hashCode() and 0x7fffffff) % chapterLocks.size]
        lock.withLock {
            if (chapters.source(id) == ChapterEntity.CHAPTERS_FEED) return
            val file = episode.chaptersUrl?.let { fetchChapters(it) }.orEmpty()
            if (file.isNotEmpty()) {
                chapters.replace(id, file.distinctBy { it.startMs }.map { ChapterEntity(id, it.startMs, it.title, it.url, it.imageUrl, toc = it.toc) })
                return
            }
            val notes = withContext(Dispatchers.Default) { NotesChapters.parse(episode.description, episode.durationMs) }
            if (notes.isNotEmpty()) {
                chapters.offer(id, notes.map { ChapterEntity(id, it.startMs, it.title, null, null, ChapterEntity.CHAPTERS_NOTES) })
            }
        }
    }

    /** True when the episode already has feed chapters, which audio-embedded chapters never replace. */
    suspend fun hasFeedChapters(episodeId: Long): Boolean = chapters.source(episodeId) == ChapterEntity.CHAPTERS_FEED

    /** True when the episode already has chapters from any source. */
    suspend fun hasChapters(episodeId: Long): Boolean = chapters.count(episodeId) > 0

    /** Chapters written into the audio file itself; kept unless the feed gives better ones. */
    suspend fun offerAudioChapters(episodeId: Long, list: List<FeedChapter>) {
        if (list.size < 2 && list.none { it.imageUrl != null }) return
        chapters.offer(episodeId, list.distinctBy { it.startMs }.map { ChapterEntity(episodeId, it.startMs, it.title, it.url, it.imageUrl, ChapterEntity.CHAPTERS_AUDIO, toc = it.toc) })
    }

    /** Auto-generated chapters from the episode's transcript; kept only when no better source exists. */
    suspend fun offerModelChapters(episodeId: Long, list: List<FeedChapter>): Boolean {
        if (list.size < 2) return false
        return chapters.offer(
            episodeId,
            list.distinctBy { it.startMs }.map { ChapterEntity(episodeId, it.startMs, it.title, null, null, ChapterEntity.CHAPTERS_MODEL) },
        )
    }

    private suspend fun fetchChapters(url: String): List<FeedChapter> = try {
        val body = withContext(Dispatchers.IO) {
            client.newCall(Request.Builder().url(url).build()).await().use { response ->
                if (response.isSuccessful) response.body.boundedString(MAX_CHAPTER_BYTES) else null
            }
        }
        body?.let { withContext(Dispatchers.Default) { ChaptersJson.parse(it) } } ?: emptyList()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }

    private fun newSince() = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(NEW_DAYS)

    /** New episodes from the last [NEW_DAYS] days; older ones age out of New on their own. */
    fun newEpisodes(): Flow<List<EpisodeWithShow>> = episodes.newEpisodes(newSince())

    /** [list] kept up to date as its episodes are played or marked, in the same order. */
    fun live(list: List<EpisodeWithShow>): Flow<List<EpisodeWithShow>> = episodes.withShows(list.map { it.episode.id }).map { now ->
        val byId = now.associateBy { it.episode.id }
        list.map { byId[it.episode.id] ?: it }
    }

    suspend fun searchEpisodes(query: String): List<EpisodeWithShow> {
        val escaped = query.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return if (escaped.isEmpty()) emptyList() else episodes.search(escaped)
    }

    /**
     * The show at [feedUrl], read from its feed the first time and stored (unfollowed) so its page
     * can show it. Returns its id. A show already known comes back at once, also by an address it
     * has since moved from.
     */
    suspend fun openShow(feedUrl: String, login: FeedLogin? = null): Long {
        val url = normalizeFeedUrl(feedUrl) ?: throw NotAFeedException()
        shows.byAnyFeedUrl(url)?.let { return it.id }
        val fetched = fetch(url, null, null, login) as? FetchResult.Fetched ?: throw NotAFeedException()
        return db.withTransaction {
            // Opened twice at once: the first one stored it.
            shows.byAnyFeedUrl(url)?.id ?: moved(fetched.feed, url)?.let { shows.byFeedUrl(it) }?.let { known ->
                // The old address of a show that's already here by its new one.
                shows.setFormerUrls(known.id, known.formerUrls.plusLine(url))
                known.id
            } ?: run {
                val id = shows.insert(fetched.feed.toShow(url, fetched.etag, fetched.lastModified))
                merge(id, fetched.feed.episodes, markNew = false)
                id
            }
        }
    }

    suspend fun follow(showId: Long) = db.withTransaction {
        shows.setFollowed(showId, true, System.currentTimeMillis())
        // The newest episode goes to New, so a show you just followed has something to play.
        val all = episodes.forShowNow(showId)
        if (all.none { it.isNew }) {
            all.filter { !it.played }.maxByOrNull { it.publishedAt }?.let { episodes.update(listOf(it.copy(isNew = true))) }
        }
    }

    /** Unfollows a show. Returns it as it was, for [restoreFollow] (Undo). */
    suspend fun unfollow(showId: Long): ShowEntity? = db.withTransaction {
        shows.showNow(showId).also { shows.setFollowed(showId, false, System.currentTimeMillis()) }
    }

    /** Follows a show again, with its notification and auto-download choices from [before]. */
    suspend fun restoreFollow(before: ShowEntity) =
        shows.restoreFollowed(before.id, before.followedAt, before.notifyNew, before.autoDownload, before.autoDownloadPaused)

    suspend fun setNotifyNew(showId: Long, notify: Boolean) = shows.setNotifyNew(showId, notify)

    suspend fun setShowAutoDownload(showId: Long, autoDownload: Boolean?) = shows.setAutoDownload(showId, autoDownload)

    /** Saves or unsaves an episode. Returns it as it was, for [restoreSaved] (Undo). */
    suspend fun setSaved(episodeId: Long, saved: Boolean): EpisodeEntity? = db.withTransaction {
        episodes.episodeNow(episodeId).also {
            episodes.setSaved(episodeId, if (saved) System.currentTimeMillis() else null)
        }
    }

    suspend fun restoreSaved(episodeId: Long, savedAt: Long?) = episodes.setSaved(episodeId, savedAt)

    /** Follows the show at [feedUrl], reading it first if it's new to Earnest. */
    suspend fun follow(feedUrl: String): Long = openShow(feedUrl).also { follow(it) }

    /** Marks an episode played or unplayed. Returns it as it was, for [restoreState] (Undo). */
    suspend fun setPlayed(episodeId: Long, played: Boolean): EpisodeEntity? = db.withTransaction {
        episodes.episodeNow(episodeId).also { episodes.setPlayed(episodeId, played, System.currentTimeMillis()) }
    }

    /** Puts your state on an episode back to what it was in [before]. */
    suspend fun restoreState(before: EpisodeEntity) =
        episodes.setState(before.id, before.played, before.positionMs, before.lastPlayedAt)

    /** Follows every show in an OPML file, a few at a time. Shows already followed count as followed. */
    suspend fun importOpml(feeds: List<OpmlFeed>): ImportSummary = coroutineScope {
        val gate = Semaphore(4)
        val results = feeds.map { feed ->
            async { gate.withPermit { runCatching { follow(feed.url) } } }
        }.awaitAll()
        ImportSummary(followed = results.count { it.isSuccess }, failed = results.count { it.isFailure })
    }

    /** Your followed shows as an OPML file, for another app. */
    suspend fun exportOpml(): String {
        val followed = shows.followedNow().sortedBy { it.title.lowercase() }
        val created = DateTimeFormatter.RFC_1123_DATE_TIME.format(ZonedDateTime.now(ZoneOffset.UTC))
        return Opml.write(followed.map { OpmlFeed(it.feedUrl, it.title) }, created)
    }

    /** Checks one show's feed for changes. Returns how many new episodes arrived. */
    suspend fun refresh(showId: Long): Int = refreshWithNewIds(showId).size

    /** Checks one show's feed for changes. Returns the IDs of newly arrived episodes. */
    suspend fun refreshWithNewIds(showId: Long, login: FeedLogin? = null): List<Long> {
        val show = shows.showNow(showId) ?: return emptyList()
        return when (val result = fetch(show.feedUrl, show.etag.takeIf { login == null }, show.lastModified.takeIf { login == null }, login)) {
            FetchResult.NotModified -> {
                // Only the time: a whole-row write of the show as read before the request would
                // undo a follow or a setting changed while it was out.
                shows.setRefreshedAt(show.id, System.currentTimeMillis())
                emptyList()
            }
            is FetchResult.Fetched -> store(showId, result, atNewAddress(show, result.feed))
        }
    }

    /** Where [feed], read from [url], says it has moved to, if that's an address of its own. */
    private fun moved(feed: Feed, url: String): String? = feed.newFeedUrl?.let(::normalizeFeedUrl)?.takeIf { it != url }

    /** What came of following a feed to the address it says it moved to. */
    private sealed interface Move {
        data object None : Move
        /** Nothing readable there, for now at least. */
        data object Failed : Move
        class To(val url: String, val result: FetchResult.Fetched) : Move
    }

    /**
     * Reads [feed] from its new address before going by it: a mistyped or dead one would otherwise
     * take the place of an address that works. An address of a show already here isn't taken, nor
     * is one this show came from, which would send it back and forth.
     */
    private suspend fun atNewAddress(show: ShowEntity, feed: Feed): Move {
        val url = moved(feed, show.feedUrl) ?: return Move.None
        shows.byAnyFeedUrl(url)?.let { there ->
            // One only looked at is cleared away in time, and then the move can go ahead.
            return if (there.id != show.id && !there.followed) Move.Failed else Move.None
        }
        return try {
            val there = fetch(url, null, null, null) as? FetchResult.Fetched
            if (there == null || (there.feed.episodes.isEmpty() && feed.episodes.isNotEmpty())) Move.Failed else Move.To(url, there)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Move.Failed
        }
    }

    private suspend fun store(showId: Long, read: FetchResult.Fetched, move: Move): List<Long> = db.withTransaction {
        // Read again: the user's choices may have changed while the feed downloaded.
        val current = shows.showNow(showId) ?: return@withTransaction emptyList()
        // Someone may have opened the new address meanwhile.
        val to = (move as? Move.To)?.takeIf { shows.byFeedUrl(it.url) == null }
        val result = to?.result ?: read
        // Without validators the feed is read in full next time, so a move that didn't work is tried again.
        val unsettled = move == Move.Failed
        val updated = result.feed.toShow(
            to?.url ?: current.feedUrl,
            result.etag.takeUnless { unsettled },
            result.lastModified.takeUnless { unsettled },
        )
        shows.update(
            updated.copy(
                id = current.id,
                followed = current.followed,
                followedAt = current.followedAt,
                notifyNew = current.notifyNew,
                speedOverride = current.speedOverride,
                introSeconds = current.introSeconds,
                outroSeconds = current.outroSeconds,
                autoDownload = current.autoDownload,
                autoDownloadPaused = current.autoDownloadPaused,
                formerUrls = if (to != null) current.formerUrls.plusLine(current.feedUrl) else current.formerUrls,
            ),
        )
        merge(current.id, result.feed.episodes, markNew = current.followed)
    }

    private fun String?.plusLine(line: String): String = (orEmpty().lines().filter { it.isNotEmpty() && it != line } + line).joinToString("\n")

    /**
     * Checks every followed show, a few at a time. One unreadable feed doesn't stop the rest.
     * Returns how many new episodes arrived, their IDs, and how many shows couldn't be read.
     */
    suspend fun refreshAll(): RefreshSummary = coroutineScope {
        val gate = Semaphore(4)
        val results = shows.followedNow().map { show ->
            async { gate.withPermit { runCatching { refreshWithNewIds(show.id) } } }
        }.awaitAll()
        // Looked at from search and left alone for a while.
        shows.deleteUnused(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(7))
        val newIds = results.flatMap { it.getOrDefault(emptyList()) }
        RefreshSummary(
            checked = results.size,
            newEpisodes = newIds.size,
            failed = results.count { it.isFailure },
            newEpisodeIds = newIds,
        )
    }

    /**
     * Brings a show's stored episodes in line with its feed. Your state on each episode is kept.
     * An episode whose id changed is still the same one, so it's matched by when it came out as well.
     * Episodes gone from the feed are removed unless you've listened to, saved, or downloaded them.
     */
    private suspend fun merge(showId: Long, feedEpisodes: List<FeedEpisode>, markNew: Boolean): List<Long> {
        val existing = episodes.forShowNow(showId).associateBy { it.guid }
        // Each guid once; a feed that repeats one keeps its first (newest) copy.
        val incoming = feedEpisodes.distinctBy { it.guid }
        val sameUnderNewId = matchChangedIds(existing, incoming)
        val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(NEW_DAYS)
        // A show's first read never fills New with its back catalogue.
        val firstRead = existing.isEmpty()
        val added = mutableListOf<EpisodeEntity>()
        val changed = mutableListOf<EpisodeEntity>()
        for (item in incoming) {
            val old = existing[item.guid] ?: sameUnderNewId[item.guid]
            val fresh = item.toEntity(showId)
            if (old == null) {
                added += fresh.copy(isNew = markNew && !firstRead && item.publishedAt >= cutoff)
            } else {
                val merged = fresh.copy(
                    id = old.id, isNew = old.isNew, played = old.played,
                    positionMs = old.positionMs, lastPlayedAt = old.lastPlayedAt,
                    savedAt = old.savedAt, downloadedAt = old.downloadedAt,
                    downloadBytes = old.downloadBytes, autoDownloaded = old.autoDownloaded,
                    downloadedUrl = old.playbackUrl.takeIf { old.isDownloaded },
                    // Once you've listened, the length is the player's own, which the feed's may not match.
                    durationMs = old.durationMs.takeIf { old.lastPlayedAt != null || old.positionMs > 0 } ?: fresh.durationMs,
                )
                if (merged != old) changed += merged
            }
        }
        val gone = (existing.keys - incoming.map { it.guid }.toSet() - sameUnderNewId.values.map { it.guid }.toSet())
            .mapNotNull { existing[it] }
            .filter { it.lastPlayedAt == null && !it.played && it.positionMs == 0L && it.savedAt == null && it.downloadedAt == null }
        gone.map { it.id }.chunked(900).forEach { episodes.delete(it) }
        if (changed.isNotEmpty()) episodes.update(changed)
        val ids = if (added.isNotEmpty()) episodes.insert(added) else emptyList()

        // Chapters written into the feed. A chapters file (chaptersUrl) is read when the episode is opened.
        // Only episodes whose chapters differ from what's stored are written, so a feed read
        // doesn't rewrite every chapter of the back catalogue (and redraw what shows them).
        val withChapters = incoming.filter { it.chapters.isNotEmpty() }
        if (withChapters.isNotEmpty()) {
            val idByGuid = (existing + sameUnderNewId).mapValues { it.value.id } + added.zip(ids).associate { (e, id) -> e.guid to id }
            val stored = if (firstRead) emptyMap() else chapters.forShowNow(showId).groupBy { it.episodeId }
            for (item in withChapters) {
                val id = idByGuid[item.guid]?.takeIf { it > 0 } ?: continue
                val wanted = item.chapters.distinctBy { it.startMs }.map { ChapterEntity(id, it.startMs, it.title, it.url, it.imageUrl, toc = it.toc) }
                if (stored[id]?.sortedBy { it.startMs } == wanted.sortedBy { it.startMs }) continue
                chapters.replace(id, wanted)
            }
        }
        return added.zip(ids).mapNotNull { (e, id) -> id.takeIf { e.isNew && it > 0 } }
    }

    /**
     * Stored episodes that came back under another id, by that id, as happens when a show changes
     * hosts. They have to have come out at the same moment, with the same title or audio address:
     * a title or address alone isn't enough, since a daily bulletin can use one for every episode.
     */
    private fun matchChangedIds(existing: Map<String, EpisodeEntity>, incoming: List<FeedEpisode>): Map<String, EpisodeEntity> {
        val ids = incoming.mapTo(HashSet()) { it.guid }
        val left = existing.values.filter { it.guid !in ids && it.publishedAt > 0L }.groupByTo(HashMap()) { it.publishedAt }
        if (left.isEmpty()) return emptyMap()
        return buildMap {
            for (item in incoming) {
                if (item.guid in existing) continue
                val then = left[item.publishedAt] ?: continue
                val same = then.firstOrNull { it.title.equals(item.title, ignoreCase = true) }
                    ?: then.firstOrNull { it.audioUrl.substringBefore('?') == item.audioUrl.substringBefore('?') }
                    ?: continue
                then -= same
                put(item.guid, same)
            }
        }
    }

    private sealed interface FetchResult {
        data object NotModified : FetchResult
        class Fetched(val feed: Feed, val etag: String?, val lastModified: String?) : FetchResult
    }

    private suspend fun fetch(url: String, etag: String?, lastModified: String?, login: FeedLogin?): FetchResult {
        val request = Request.Builder().url(url)
            .tag(FeedLogin::class.java, login)
            // The validators below already skip unchanged feeds; there's no need to keep a copy.
            .cacheControl(CacheControl.Builder().noStore().build())
            .apply {
                etag?.let { header("If-None-Match", it) }
                lastModified?.let { header("If-Modified-Since", it) }
            }
            .build()
        return client.newCall(request).await().use { response ->
            response.protectionSpace()?.let { throw LoginRequired(it, login != null) }
            if (response.code == 304) return@use FetchResult.NotModified
            if (!response.isSuccessful) throw IOException("Feed answered ${response.code}")
            val feed = withContext(Dispatchers.Default) {
                try {
                    response.body.byteStream().use { stream ->
                        // The XML prolog names the encoding when the server doesn't.
                        FeedParser.parse(stream, Xml.newPullParser(), response.body.contentType()?.charset()?.name())
                    }
                } catch (e: Exception) {
                    throw NotAFeedException(e)
                }
            }
            if (login != null && response.request.header("Authorization") == login.header) {
                withContext(Dispatchers.IO) { (client.authenticator as? FeedAuth)?.save(login) }
            }
            FetchResult.Fetched(feed, response.header("ETag"), response.header("Last-Modified"))
        }
    }

    private fun Feed.toShow(feedUrl: String, etag: String?, lastModified: String?) = ShowEntity(
        feedUrl = feedUrl,
        title = title,
        author = author,
        description = description,
        imageUrl = imageUrl,
        link = link,
        serial = serial,
        categories = categories.joinToString("\n"),
        followed = false,
        followedAt = null,
        etag = etag,
        lastModified = lastModified,
        refreshedAt = System.currentTimeMillis(),
    )

    private fun FeedEpisode.toEntity(showId: Long) = EpisodeEntity(
        showId = showId,
        guid = guid,
        title = title,
        description = description,
        publishedAt = publishedAt,
        durationMs = durationMs,
        audioUrl = audioUrl,
        audioType = audioType,
        audioBytes = audioBytes,
        imageUrl = imageUrl,
        link = link,
        season = season,
        number = number,
        type = type,
        chaptersUrl = chaptersUrl,
        transcriptUrl = transcriptUrl,
        transcriptType = transcriptType,
        videoUrl = videoUrl,
        videoType = videoType,
    )

    companion object {
        /** How long a new episode stays in New. */
        const val NEW_DAYS = 30L

        /**
         * A feed address as typed or pasted: "feed://", "pcast://" and "itpc://" links become
         * https, a bare host gets https, and anything that still isn't http(s) is refused.
         */
        fun normalizeFeedUrl(raw: String): String? {
            var s = raw.trim()
            if (s.isEmpty() || s.any { it.isWhitespace() }) return null
            s = s.replaceFirst(Regex("(?i)^(feed|pcast|itpc|podcast):(?://)?"), "")
            if (!Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(s)) s = "https://$s"
            val url = s.toHttpUrlOrNull() ?: return null
            return url.takeIf { it.host.contains('.') && it.username.isEmpty() && it.password.isEmpty() }?.toString()
        }
    }
}

data class ImportSummary(val followed: Int, val failed: Int)

data class RefreshSummary(
    val checked: Int,
    val newEpisodes: Int,
    val failed: Int,
    val newEpisodeIds: List<Long> = emptyList(),
) {
    /** Every feed failed: likely the connection, not the feeds. */
    val allFailed: Boolean get() = checked > 0 && failed == checked
}

/** Numbered serials can publish a whole season simultaneously. */
internal val serialOrder = compareBy<EpisodeEntity>(
    { it.season ?: Int.MAX_VALUE }, { it.number ?: Int.MAX_VALUE }, { it.publishedAt }, { it.id },
)
