package com.gregmking.earnest.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A show Earnest knows about: one you follow, or one you opened from search to look at. Its
 * details come from its feed and are replaced on each refresh.
 */
@Entity(tableName = "shows", indices = [Index(value = ["feedUrl"], unique = true)])
data class ShowEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val feedUrl: String,
    val title: String,
    val author: String?,
    val description: String?,
    val imageUrl: String?,
    val link: String?,
    /** Top-level categories, one per line. */
    val categories: String,
    val followed: Boolean,
    /** When you followed it; kept after unfollowing, for ordering if you follow again. */
    val followedAt: Long?,
    /** The feed's HTTP validators, so an unchanged feed isn't downloaded again. */
    val etag: String?,
    val lastModified: String?,
    /** When the feed was last read successfully. */
    val refreshedAt: Long,
    /** Notify when a new episode arrives for this show (opt-in per show). */
    @ColumnInfo(defaultValue = "0") val notifyNew: Boolean = false,
    /** Per-show auto-download override: null follows the global setting, true always downloads, false never does. */
    val autoDownload: Boolean? = null,
    /** Quietly paused after several consecutive auto-downloaded episodes went unplayed; resets on play. */
    @ColumnInfo(defaultValue = "0") val autoDownloadPaused: Boolean = false,
    @ColumnInfo(defaultValue = "0") val serial: Boolean = false,
    val speedOverride: Float? = null,
    @ColumnInfo(defaultValue = "0") val introSeconds: Int = 0,
    @ColumnInfo(defaultValue = "0") val outroSeconds: Int = 0,
    /** Addresses the feed has moved from, one per line, which directories may still list it by. */
    val formerUrls: String? = null,
) {
    val categoryList: List<String> get() = categories.lines().filter { it.isNotBlank() }
}

/**
 * An episode of a show. Feed details are replaced on each refresh; [isNew], [played], [positionMs]
 * and [lastPlayedAt] are yours and survive it.
 */
@Entity(
    tableName = "episodes",
    foreignKeys = [ForeignKey(ShowEntity::class, ["id"], ["showId"], onDelete = ForeignKey.CASCADE)],
    indices = [
        Index(value = ["showId", "guid"], unique = true),
        Index(value = ["isNew", "publishedAt"]),
        Index(value = ["lastPlayedAt"]),
        Index(value = ["savedAt"]),
        Index(value = ["downloadedAt"]),
    ],
)
data class EpisodeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val showId: Long,
    val guid: String,
    val title: String,
    val description: String?,
    val publishedAt: Long,
    val durationMs: Long?,
    val audioUrl: String,
    val audioType: String?,
    val audioBytes: Long?,
    val imageUrl: String?,
    val link: String?,
    val season: Int?,
    val number: Int?,
    val type: String?,
    val chaptersUrl: String?,
    /** The show's own transcript file and its type, fetched automatically when the episode plays or opens. */
    val transcriptUrl: String? = null,
    val transcriptType: String? = null,
    /** An optional video stream for this episode (HLS or progressive video). */
    val videoUrl: String? = null,
    val videoType: String? = null,
    /** In the New tab: the newest episode when you follow a show, and each one that arrives after. */
    val isNew: Boolean = false,
    val played: Boolean = false,
    /** Where you stopped; 0 when not started or played. */
    val positionMs: Long = 0,
    /** When you last listened, for History; null if never. */
    val lastPlayedAt: Long? = null,
    /** When you saved/bookmarked this episode; null if not saved. */
    val savedAt: Long? = null,
    /** When this episode was downloaded for offline playback; null if streaming only. */
    val downloadedAt: Long? = null,
    /** Size on disk of the downloaded audio file, in bytes. */
    val downloadBytes: Long? = null,
    /** Original cache key, even if the publisher rotates signed enclosure URLs. */
    val downloadedUrl: String? = null,
    /** True if downloaded automatically (used for smart auto-pause on inactive shows). */
    @ColumnInfo(defaultValue = "0") val autoDownloaded: Boolean = false,
) {
    val hasVideo: Boolean get() = !videoUrl.isNullOrBlank()
    val isSaved: Boolean get() = savedAt != null
    val isDownloaded: Boolean get() = downloadedAt != null
    val playbackUrl: String get() = downloadedUrl ?: audioUrl

    /** False for an episode that's only a live playlist (HLS): there's no single file to keep. */
    val canDownload: Boolean
        get() = !audioUrl.substringBefore('?').substringBefore('#').endsWith(".m3u8", ignoreCase = true) &&
            audioType?.contains("mpegurl", ignoreCase = true) != true
}

/**
 * A chapter of an episode. [source] says where it came from: the feed or its chapters file
 * ([CHAPTERS_FEED]), the audio file itself ([CHAPTERS_AUDIO]), times in the show notes
 * ([CHAPTERS_NOTES]), or auto-generated from the transcript ([CHAPTERS_MODEL]). An episode's
 * chapters all come from one source, the best one it has.
 */
@Entity(
    tableName = "chapters",
    primaryKeys = ["episodeId", "startMs"],
    foreignKeys = [ForeignKey(EpisodeEntity::class, ["id"], ["episodeId"], onDelete = ForeignKey.CASCADE)],
)
data class ChapterEntity(
    val episodeId: Long,
    val startMs: Long,
    val title: String,
    val url: String?,
    val imageUrl: String?,
    @ColumnInfo(defaultValue = CHAPTERS_FEED) val source: String = CHAPTERS_FEED,
    @ColumnInfo(defaultValue = "1") val toc: Boolean = true,
) {
    companion object {
        const val CHAPTERS_FEED = "feed"
        const val CHAPTERS_AUDIO = "audio"
        const val CHAPTERS_NOTES = "notes"
        const val CHAPTERS_MODEL = "model"

        /** Higher is better: a source never replaces a better one. */
        fun rank(source: String?) = when (source) {
            CHAPTERS_FEED -> 4
            CHAPTERS_AUDIO -> 3
            CHAPTERS_NOTES -> 2
            CHAPTERS_MODEL -> 1
            else -> 0
        }
    }
}

/**
 * An episode's transcript: where it came from, whether its lines have times, and (while it's being
 * made on the phone) how far along it is. Its lines are [TranscriptLineEntity] rows.
 */
@Entity(
    tableName = "transcripts",
    foreignKeys = [ForeignKey(EpisodeEntity::class, ["id"], ["episodeId"], onDelete = ForeignKey.CASCADE)],
)
data class TranscriptEntity(
    @PrimaryKey val episodeId: Long,
    /** [SOURCE_SHOW] or [SOURCE_DEVICE]. */
    val source: String,
    val timed: Boolean,
    /** False while it's still being transcribed. */
    val complete: Boolean = true,
    /** 0 to 1, while it's being transcribed. */
    val progress: Float = 1f,
    val createdAt: Long,
    /** True once Gemini Nano has read it for ads (see AdModel), so it's read only once. */
    @ColumnInfo(defaultValue = "0") val adsChecked: Boolean = false,
    /** True once Gemini Nano has tried generating chapters from it (see ChapterModel), so it runs only once. */
    @ColumnInfo(defaultValue = "0") val chaptersChecked: Boolean = false,
) {
    companion object {
        /** The show's own, from its feed. */
        const val SOURCE_SHOW = "show"
        /** Transcribed on this phone. */
        const val SOURCE_DEVICE = "device"
    }
}

/** A line of a transcript, in order by [position]. Untimed transcripts have no times. */
@Entity(
    tableName = "transcript_lines",
    primaryKeys = ["episodeId", "position"],
    foreignKeys = [ForeignKey(EpisodeEntity::class, ["id"], ["episodeId"], onDelete = ForeignKey.CASCADE)],
)
data class TranscriptLineEntity(
    val episodeId: Long,
    val position: Int,
    val startMs: Long?,
    val endMs: Long?,
    val speaker: String?,
    val text: String,
)

/** A followed show with what's waiting in it, for the Shows tab. */
data class ShowSummary(
    @Embedded val show: ShowEntity,
    val newCount: Int,
    val inProgressCount: Int,
    val episodeCount: Int,
    /** The newest episode's publish time, for "Recently updated" order. */
    val latestAt: Long?,
)

/** An episode with the show it belongs to, for lists that mix shows (New, History, search). */
data class EpisodeWithShow(
    @Embedded val episode: EpisodeEntity,
    @ColumnInfo(name = "showTitle") val showTitle: String,
    @ColumnInfo(name = "showImageUrl") val showImageUrl: String?,
) {
    /** The episode's own artwork when it has one, else the show's. */
    val imageUrl: String? get() = episode.imageUrl ?: showImageUrl
}

/**
 * A mark on part of an episode about ads: an ad break Gemini Nano found ([KIND_MODEL]), or a stretch
 * you said isn't an ad ([KIND_NOT_AD]), which no rule or model then marks again.
 */
@Entity(
    tableName = "ad_marks",
    primaryKeys = ["episodeId", "startMs", "kind"],
    foreignKeys = [ForeignKey(EpisodeEntity::class, ["id"], ["episodeId"], onDelete = ForeignKey.CASCADE)],
)
data class AdMarkEntity(
    val episodeId: Long,
    val startMs: Long,
    val endMs: Long,
    val kind: String,
) {
    companion object {
        const val KIND_MODEL = "model"
        const val KIND_NOT_AD = "not_ad"
    }
}

/**
 * One stretch of podcast listening, kept independently of whether the show is still followed so
 * listening stats and yearly recaps stay accurate over time.
 */
@Entity(
    tableName = "listening_sessions",
    indices = [Index(value = ["playedAt"]), Index(value = ["showId"])],
)
data class ListenSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Epoch ms when this listening stretch was recorded. */
    val playedAt: Long,
    val showId: Long? = null,
    val feedUrl: String? = null,
    val showTitle: String,
    val episodeId: Long? = null,
    val episodeGuid: String? = null,
    val episodeTitle: String? = null,
    /** Real listening time in milliseconds. */
    val msPlayed: Long,
    /** Estimated time saved by Trim silence during this stretch. */
    val trimmedMs: Long = 0,
    /** Time saved by skipping ads during this stretch. */
    val adsSkippedMs: Long = 0,
)
