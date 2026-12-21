package com.gregmking.earnest.data.backup

import android.content.Context
import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import androidx.room.withTransaction
import com.gregmking.earnest.data.ListeningStats
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.data.db.ListenSessionEntity
import com.gregmking.earnest.settings.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class BackupShow(
    val feedUrl: String,
    val title: String,
    val followedAt: Long?,
    val notifyNew: Boolean,
    val autoDownload: Boolean?,
    /** False for a show that's here only for what you've played or saved from it. */
    val followed: Boolean = true,
)

data class BackupEpisodeState(
    val feedUrl: String,
    val guid: String,
    val played: Boolean,
    val positionMs: Long,
    val lastPlayedAt: Long?,
    val savedAt: Long?,
)

data class BackupQueueRef(val feedUrl: String, val guid: String)

data class BackupListen(
    val playedAt: Long,
    val feedUrl: String?,
    val showTitle: String,
    val episodeGuid: String?,
    val episodeTitle: String?,
    val msPlayed: Long,
    val trimmedMs: Long,
    val adsSkippedMs: Long,
)

data class BackupContents(
    val createdAt: Long,
    val settings: Map<String, Any>,
    val shows: List<BackupShow>,
    val episodes: List<BackupEpisodeState>,
    val queue: List<BackupQueueRef>,
    val lastEpisode: BackupQueueRef?,
    val listens: List<BackupListen>,
)

/**
 * Single-file JSON backup of Earnest: followed shows, others you've played or saved from, per-show
 * flags, episode playback progress, played/saved states, Up Next queue, listening history for stats/recaps, and settings.
 * Private feed Basic auth credentials are never exported.
 */
object BackupFile {
    const val FORMAT = "earnest-backup"
    const val VERSION = 1
    const val MIME = "application/json"

    fun write(out: OutputStream, b: BackupContents) {
        JsonWriter(out.bufferedWriter()).use { w ->
            w.setIndent("  ")
            w.beginObject()
            w.name("format").value(FORMAT)
            w.name("version").value(VERSION.toLong())
            w.name("createdAt").value(b.createdAt)
            w.name("settings").beginObject()
            for ((name, value) in b.settings.toSortedMap()) {
                when (value) {
                    is Boolean -> w.name(name).value(value)
                    is Number -> w.name(name).value(value)
                    is String -> w.name(name).value(value)
                }
            }
            w.endObject()
            // Listed apart, so a version of Earnest from before they were kept doesn't follow them.
            for ((name, shows) in listOf("shows" to b.shows.filter { it.followed }, "otherShows" to b.shows.filterNot { it.followed })) {
                w.name(name).beginArray()
                for (s in shows) {
                    w.beginObject()
                    w.name("feedUrl").value(s.feedUrl)
                    w.name("title").value(s.title)
                    s.followedAt?.let { w.name("followedAt").value(it) }
                    w.name("notifyNew").value(s.notifyNew)
                    s.autoDownload?.let { w.name("autoDownload").value(it) }
                    w.endObject()
                }
                w.endArray()
            }
            w.name("episodes").beginArray()
            for (e in b.episodes) {
                w.beginObject()
                w.name("feedUrl").value(e.feedUrl)
                w.name("guid").value(e.guid)
                w.name("played").value(e.played)
                w.name("positionMs").value(e.positionMs)
                e.lastPlayedAt?.let { w.name("lastPlayedAt").value(it) }
                e.savedAt?.let { w.name("savedAt").value(it) }
                w.endObject()
            }
            w.endArray()
            w.name("queue").beginArray()
            for (q in b.queue) {
                w.beginObject().name("feedUrl").value(q.feedUrl).name("guid").value(q.guid).endObject()
            }
            w.endArray()
            b.lastEpisode?.let { last ->
                w.name("lastEpisode").beginObject()
                    .name("feedUrl").value(last.feedUrl)
                    .name("guid").value(last.guid)
                    .endObject()
            }
            w.name("listens").beginArray()
            for (l in b.listens) {
                w.beginObject()
                w.name("playedAt").value(l.playedAt)
                l.feedUrl?.let { w.name("feedUrl").value(it) }
                w.name("showTitle").value(l.showTitle)
                l.episodeGuid?.let { w.name("episodeGuid").value(it) }
                l.episodeTitle?.let { w.name("episodeTitle").value(it) }
                w.name("msPlayed").value(l.msPlayed)
                if (l.trimmedMs > 0L) w.name("trimmedMs").value(l.trimmedMs)
                if (l.adsSkippedMs > 0L) w.name("adsSkippedMs").value(l.adsSkippedMs)
                w.endObject()
            }
            w.endArray()
            w.endObject()
        }
    }

    fun read(input: InputStream): BackupContents = JsonReader(input.bufferedReader()).use { r ->
        var format: String? = null
        var version = 0
        var createdAt = 0L
        var settings: Map<String, Any> = emptyMap()
        val shows = mutableListOf<BackupShow>()
        val episodes = mutableListOf<BackupEpisodeState>()
        val queue = mutableListOf<BackupQueueRef>()
        var lastEpisode: BackupQueueRef? = null
        val listens = mutableListOf<BackupListen>()
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "format" -> format = r.nextString()
                "version" -> version = r.nextInt()
                "createdAt" -> createdAt = r.nextLong()
                "settings" -> settings = readSettings(r)
                "shows" -> r.array { readShow(r)?.let(shows::add) }
                "otherShows" -> r.array { readShow(r)?.let { shows.add(it.copy(followed = false)) } }
                "episodes" -> r.array { readEpisode(r)?.let(episodes::add) }
                "queue" -> r.array { readQueueRef(r)?.let(queue::add) }
                "lastEpisode" -> lastEpisode = if (r.peek() == JsonToken.NULL) { r.nextNull(); null } else readQueueRef(r)
                "listens" -> r.array { readListen(r)?.let(listens::add) }
                else -> r.skipValue()
            }
        }
        r.endObject()
        require(format == FORMAT && version in 1..VERSION) { "Not an Earnest backup" }
        BackupContents(createdAt, settings, shows, episodes, queue, lastEpisode, listens)
    }

    private inline fun JsonReader.array(each: () -> Unit) {
        beginArray()
        while (hasNext()) each()
        endArray()
    }

    private inline fun JsonReader.obj(field: (String) -> Unit) {
        beginObject()
        while (hasNext()) {
            val name = nextName()
            if (peek() == JsonToken.NULL) nextNull() else field(name)
        }
        endObject()
    }

    private fun readSettings(r: JsonReader): Map<String, Any> = buildMap {
        r.beginObject()
        while (r.hasNext()) {
            val name = r.nextName()
            when (r.peek()) {
                JsonToken.BOOLEAN -> put(name, r.nextBoolean())
                JsonToken.NUMBER -> {
                    val raw = r.nextString()
                    raw.toLongOrNull()?.let { put(name, it) } ?: raw.toDoubleOrNull()?.let { put(name, it) }
                }
                JsonToken.STRING -> put(name, r.nextString())
                else -> r.skipValue()
            }
        }
        r.endObject()
    }

    private fun readShow(r: JsonReader): BackupShow? {
        var feedUrl: String? = null
        var title = ""
        var followedAt: Long? = null
        var notifyNew = false
        var autoDownload: Boolean? = null
        r.obj { name ->
            when (name) {
                "feedUrl" -> feedUrl = r.nextString()
                "title" -> title = r.nextString()
                "followedAt" -> followedAt = r.nextLong()
                "notifyNew" -> notifyNew = r.nextBoolean()
                "autoDownload" -> autoDownload = r.nextBoolean()
                else -> r.skipValue()
            }
        }
        return BackupShow(feedUrl ?: return null, title, followedAt, notifyNew, autoDownload)
    }

    private fun readEpisode(r: JsonReader): BackupEpisodeState? {
        var feedUrl: String? = null
        var guid: String? = null
        var played = false
        var positionMs = 0L
        var lastPlayedAt: Long? = null
        var savedAt: Long? = null
        r.obj { name ->
            when (name) {
                "feedUrl" -> feedUrl = r.nextString()
                "guid" -> guid = r.nextString()
                "played" -> played = r.nextBoolean()
                "positionMs" -> positionMs = r.nextLong()
                "lastPlayedAt" -> lastPlayedAt = r.nextLong()
                "savedAt" -> savedAt = r.nextLong()
                else -> r.skipValue()
            }
        }
        return BackupEpisodeState(feedUrl ?: return null, guid ?: return null, played, positionMs, lastPlayedAt, savedAt)
    }

    private fun readQueueRef(r: JsonReader): BackupQueueRef? {
        var feedUrl: String? = null
        var guid: String? = null
        r.obj { name ->
            when (name) {
                "feedUrl" -> feedUrl = r.nextString()
                "guid" -> guid = r.nextString()
                else -> r.skipValue()
            }
        }
        return BackupQueueRef(feedUrl ?: return null, guid ?: return null)
    }

    private fun readListen(r: JsonReader): BackupListen? {
        var playedAt: Long? = null
        var feedUrl: String? = null
        var showTitle = ""
        var episodeGuid: String? = null
        var episodeTitle: String? = null
        var msPlayed = 0L
        var trimmedMs = 0L
        var adsSkippedMs = 0L
        r.obj { name ->
            when (name) {
                "playedAt" -> playedAt = r.nextLong()
                "feedUrl" -> feedUrl = r.nextString()
                "showTitle" -> showTitle = r.nextString()
                "episodeGuid" -> episodeGuid = r.nextString()
                "episodeTitle" -> episodeTitle = r.nextString()
                "msPlayed" -> msPlayed = r.nextLong()
                "trimmedMs" -> trimmedMs = r.nextLong()
                "adsSkippedMs" -> adsSkippedMs = r.nextLong()
                else -> r.skipValue()
            }
        }
        return BackupListen(playedAt ?: return null, feedUrl, showTitle, episodeGuid, episodeTitle, msPlayed, trimmedMs, adsSkippedMs)
    }
}

data class RestoreResult(
    val shows: Int,
    /** Addresses of the shows whose feeds couldn't be read. */
    val failedFeeds: Set<String>,
    val episodes: Int,
    val listens: Int,
    val settings: Boolean,
    /** Episodes in the backup that no feed read had any more. */
    val missingEpisodes: Int = 0,
) {
    val failedShows: Int get() = failedFeeds.size
}

@Singleton
class Backup @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val db: EarnestDatabase,
    private val podcasts: PodcastRepository,
    private val settings: SettingsRepository,
    private val stats: ListeningStats,
) {
    suspend fun export(uri: Uri): BackupContents? = withContext(Dispatchers.IO) {
        val contents = collect()
        runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { BackupFile.write(it, contents) } ?: return@runCatching null
            contents
        }.getOrNull()
    }

    internal suspend fun collect(): BackupContents = stats.withFinishedRows { read() }

    private suspend fun read(): BackupContents {
        val historyClearedAt = settings.historyClearedAt.first()
        val queueIds = settings.queue.first()
        val lastId = settings.lastEpisodeId.first()
        val allIds = (queueIds + listOfNotNull(lastId)).distinct()
        val (shows, episodes, refMap, listens) = db.withTransaction {
            // Times that were cleared from History stay out of the file.
            val episodes = db.episodes().episodesWithStateNow().map { e ->
                BackupEpisodeState(e.feedUrl, e.guid, e.played, e.positionMs, e.lastPlayedAt?.takeIf { it > historyClearedAt }, e.savedAt)
            }.filter { it.played || it.positionMs > 0L || it.lastPlayedAt != null || it.savedAt != null }
            val refs = if (allIds.isEmpty()) emptyMap() else allIds.chunked(900)
                .flatMap { db.episodes().queueRefs(it) }
                .associate { it.id to BackupQueueRef(it.feedUrl, it.guid) }
            val followed = db.shows().followedNow()
            val others = (episodes.map { it.feedUrl } + refs.values.map { it.feedUrl }).toSet() - followed.mapTo(HashSet()) { it.feedUrl }
            val shows = (followed + others.mapNotNull { db.shows().byFeedUrl(it) }).sortedBy { it.title.lowercase() }.map {
                BackupShow(it.feedUrl, it.title, it.followedAt, it.notifyNew, it.autoDownload, it.followed)
            }
            val listens = db.stats().allNow().map {
                BackupListen(it.playedAt, it.feedUrl, it.showTitle, it.episodeGuid, it.episodeTitle, it.msPlayed, it.trimmedMs, it.adsSkippedMs)
            }
            Parts(shows, episodes, refs, listens)
        }
        return BackupContents(
            createdAt = System.currentTimeMillis(),
            settings = settings.choices(),
            shows = shows,
            episodes = episodes,
            queue = queueIds.mapNotNull(refMap::get),
            lastEpisode = lastId?.let(refMap::get),
            listens = listens,
        )
    }

    private data class Parts(
        val shows: List<BackupShow>,
        val episodes: List<BackupEpisodeState>,
        val refs: Map<Long, BackupQueueRef>,
        val listens: List<BackupListen>,
    )

    suspend fun import(uri: Uri): RestoreResult? = withContext(Dispatchers.IO) {
        val contents = runCatching { context.contentResolver.openInputStream(uri)?.use(BackupFile::read) }.getOrNull()
            ?: return@withContext null
        // A backup from before History was cleared brings back what it held then, and only that.
        val clearedAt = settings.historyClearedAt.first()
        if (contents.createdAt < clearedAt && contents.episodes.any { it.lastPlayedAt != null }) {
            db.episodes().forgetPlayedUntil(clearedAt)
            settings.setHistoryClearedAt(0L)
        }
        restore(contents)
    }

    internal suspend fun restore(b: BackupContents): RestoreResult {
        val gate = Semaphore(4)
        val showResults = coroutineScope {
            b.shows.map { show ->
                async {
                    gate.withPermit {
                        try {
                            val existing = db.shows().byFeedUrl(show.feedUrl)
                            val id = existing?.id ?: podcasts.openShow(show.feedUrl)
                            if (show.followed) {
                                if (existing?.followed != true) {
                                    podcasts.follow(id)
                                    show.followedAt?.let { db.shows().setFollowedAt(id, it) }
                                }
                                podcasts.setNotifyNew(id, show.notifyNew)
                                podcasts.setShowAutoDownload(id, show.autoDownload)
                            }
                            Result.success(id)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            Result.failure(e)
                        }
                    }
                }
            }.awaitAll()
        }
        val byResult = b.shows.zip(showResults)
        val failedFeeds = byResult.filter { it.second.isFailure }.mapTo(HashSet()) { it.first.feedUrl }

        val (restoredEpisodes, missing, restoredListens, restoredQueue, restoredLast) = db.withTransaction {
            val showByFeed = HashMap<String, Long>()
            for (s in db.shows().followedNow()) showByFeed[s.feedUrl] = s.id

            var epUpdates = 0
            var epMissing = 0
            for (e in b.episodes) {
                val showId = showByFeed[e.feedUrl] ?: db.shows().byFeedUrl(e.feedUrl)?.id
                val existing = showId?.let { db.episodes().byShowAndGuid(it, e.guid) }
                if (existing == null) {
                    // A show that couldn't be read is counted as that, not episode by episode.
                    if (e.feedUrl !in failedFeeds) epMissing++
                    continue
                }
                val mergedPlayed = existing.played || e.played
                val mergedPosition = if (mergedPlayed) 0L else maxOf(existing.positionMs, e.positionMs)
                val mergedLastPlayed = listOfNotNull(existing.lastPlayedAt, e.lastPlayedAt).maxOrNull()
                val mergedSaved = listOfNotNull(existing.savedAt, e.savedAt).maxOrNull()
                if (mergedPlayed != existing.played || mergedPosition != existing.positionMs ||
                    mergedLastPlayed != existing.lastPlayedAt || mergedSaved != existing.savedAt
                ) {
                    db.episodes().setState(existing.id, mergedPlayed, mergedPosition, mergedLastPlayed)
                    if (mergedSaved != existing.savedAt) db.episodes().setSaved(existing.id, mergedSaved)
                    epUpdates++
                }
            }

            val existingKeys = db.stats().allNow().mapTo(HashSet()) {
                ListenKey(it.playedAt, it.showTitle, it.msPlayed, it.trimmedMs, it.adsSkippedMs)
            }
            val newListens = b.listens.mapNotNull { l ->
                val key = ListenKey(l.playedAt, l.showTitle, l.msPlayed, l.trimmedMs, l.adsSkippedMs)
                if (!existingKeys.add(key)) return@mapNotNull null
                val showId = l.feedUrl?.let { showByFeed[it] ?: db.shows().byFeedUrl(it)?.id }
                val epId = if (showId != null && l.episodeGuid != null) db.episodes().byShowAndGuid(showId, l.episodeGuid)?.id else null
                ListenSessionEntity(
                    playedAt = l.playedAt,
                    showId = showId,
                    feedUrl = l.feedUrl,
                    showTitle = l.showTitle,
                    episodeId = epId,
                    episodeGuid = l.episodeGuid,
                    episodeTitle = l.episodeTitle,
                    msPlayed = l.msPlayed,
                    trimmedMs = l.trimmedMs,
                    adsSkippedMs = l.adsSkippedMs,
                )
            }
            if (newListens.isNotEmpty()) db.stats().insertAll(newListens)

            suspend fun resolveRef(ref: BackupQueueRef): Long? {
                val showId = showByFeed[ref.feedUrl] ?: db.shows().byFeedUrl(ref.feedUrl)?.id ?: return null
                return db.episodes().byShowAndGuid(showId, ref.guid)?.id
            }
            val queueIds = b.queue.mapNotNull { resolveRef(it) }
            val lastId = b.lastEpisode?.let { resolveRef(it) }
            RestoreParts(epUpdates, epMissing, newListens.size, queueIds, lastId)
        }

        if (b.settings.isNotEmpty()) settings.restoreChoices(b.settings)
        if (restoredQueue.isNotEmpty() && settings.queue.first().isEmpty()) settings.setQueue(restoredQueue)
        if (restoredLast != null && settings.lastEpisodeId.first() == null) settings.setLastEpisodeId(restoredLast)

        return RestoreResult(
            shows = byResult.count { it.first.followed && it.second.isSuccess },
            failedFeeds = failedFeeds,
            episodes = restoredEpisodes,
            listens = restoredListens,
            settings = b.settings.isNotEmpty(),
            missingEpisodes = missing,
        )
    }

    private data class ListenKey(
        val playedAt: Long,
        val showTitle: String,
        val msPlayed: Long,
        val trimmedMs: Long,
        val adsSkippedMs: Long,
    )

    private data class RestoreParts(
        val episodes: Int,
        val missing: Int,
        val listens: Int,
        val queue: List<Long>,
        val last: Long?,
    )
}
