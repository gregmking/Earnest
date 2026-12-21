package com.gregmking.earnest.playback

import android.content.ContentResolver
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaConstants
import com.gregmking.earnest.R
import com.gregmking.earnest.core.text.spokenKey
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.settings.SettingsRepository
import com.gregmking.earnest.data.db.EpisodeWithShow
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * What Android Auto browses: New, In progress, Shows and Downloads, each show leading to its
 * episodes. An episode keeps its usual id, so tapping one plays it as the app does: from where
 * you left it, with New after it.
 */
@OptIn(UnstableApi::class)
class CarLibrary @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val repository: PodcastRepository,
    private val settings: SettingsRepository,
) {
    /** One page of what's inside [parentId]. */
    suspend fun children(parentId: String, page: Int, pageSize: Int): List<MediaItem> {
        val from = page.coerceAtLeast(0).toLong() * pageSize.coerceAtLeast(1)
        return all(parentId).drop(from.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()).take(pageSize.coerceAtLeast(1))
    }

    private suspend fun all(parentId: String): List<MediaItem> = when (parentId) {
        ROOT -> listOf(tab(TAB_NEW), tab(TAB_PROGRESS), tab(TAB_SHOWS), tab(TAB_DOWNLOADS))
        TAB_NEW -> repository.newQueue().map(::episode)
        TAB_PROGRESS -> repository.history(settings.historyClearedAt.first()).first().filter { !it.episode.played }.take(MOST).map(::episode)
        TAB_SHOWS -> repository.followedShows().first().sortedByDescending { it.latestAt ?: 0 }.map {
            folder("$SHOW${it.show.id}", it.show.title, it.show.author, CarArtProvider.show(context, it.show.id).takeIf { _ -> it.show.imageUrl != null })
        }
        TAB_DOWNLOADS -> repository.downloadedEpisodes().first().take(MOST).map(::episode)
        else -> showId(parentId)?.let { id ->
            repository.show(id).first()?.let { show ->
                repository.episodesNow(repository.archive(show).take(MOST).map { it.id }).map(::episode)
            }
        }.orEmpty()
    }

    /** The folder or episode behind an id. */
    suspend fun item(mediaId: String): MediaItem? = when (mediaId) {
        ROOT -> folder(ROOT, context.getString(R.string.app_name))
        TAB_NEW, TAB_PROGRESS, TAB_SHOWS, TAB_DOWNLOADS -> tab(mediaId)
        else -> showId(mediaId)?.let { id ->
            repository.show(id).first()?.let { folder(mediaId, it.title, it.author, CarArtProvider.show(context, id).takeIf { _ -> it.imageUrl != null }) }
        } ?: mediaId.toLongOrNull()?.let { repository.episodesNow(listOf(it)).firstOrNull()?.let(::episode) }
    }

    /** What the car's search shows for [query]: your shows by that name, then episodes. */
    suspend fun search(query: String): List<MediaItem> {
        val said = spokenKey(query)
        if (said.isEmpty()) return emptyList()
        val shows = repository.followedShows().first().filter { said in spokenKey(it.show.title) }
        return shows.map { folder("$SHOW${it.show.id}", it.show.title, it.show.author, CarArtProvider.show(context, it.show.id).takeIf { _ -> it.show.imageUrl != null }) } +
            repository.searchEpisodes(query).map(::episode)
    }

    /**
     * The episode a spoken request means ("play Field Notes"), or null when nothing fits: the
     * newest unplayed episode of a show by that name, else an episode with that title. The
     * Assistant may also say what it heard in [extras], as if for music.
     */
    suspend fun spoken(query: String, extras: Bundle? = null): Long? {
        val said = listOfNotNull(
            extras?.getString(MediaStore.EXTRA_MEDIA_ALBUM), extras?.getString(MediaStore.EXTRA_MEDIA_ARTIST), extras?.getString(MediaStore.EXTRA_MEDIA_TITLE), query,
        ).map(::spokenKey).filter { it.isNotEmpty() }.distinct()
        val shows = repository.followedShows().first()
        for (words in said) {
            val show = shows.firstOrNull { spokenKey(it.show.title) == words }
                ?: shows.firstOrNull { spokenKey(it.show.title).startsWith("$words ") }
                // "the latest episode of Field Notes"
                ?: shows.filter { spokenKey(it.show.title).let { name -> name.isNotEmpty() && words.endsWith(" $name") } }.maxByOrNull { it.show.title.length }
                ?: continue
            val episodes = repository.archive(show.show)
            (episodes.firstOrNull { !it.played && (!show.show.serial || it.type != "trailer") }
                ?: episodes.firstOrNull { it.type != "trailer" } ?: episodes.firstOrNull())?.let { return it.id }
        }
        return said.firstNotNullOfOrNull { words -> repository.searchEpisodes(words).firstOrNull()?.episode?.id }
    }

    /** An episode as a list in the car shows it, with how much of it you've heard. */
    fun episode(e: EpisodeWithShow): MediaItem {
        val item = e.toMediaItem()
        val extras = Bundle(item.mediaMetadata.extras ?: Bundle.EMPTY).apply {
            val length = e.episode.durationMs ?: 0
            putInt(
                MediaConstants.EXTRAS_KEY_COMPLETION_STATUS,
                when {
                    e.episode.played -> MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_FULLY_PLAYED
                    e.episode.positionMs > 0 -> MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_PARTIALLY_PLAYED
                    else -> MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_NOT_PLAYED
                },
            )
            if (!e.episode.played && e.episode.positionMs > 0 && length > 0) {
                putDouble(MediaConstants.EXTRAS_KEY_COMPLETION_PERCENTAGE, (e.episode.positionMs.toDouble() / length).coerceIn(0.0, 1.0))
            }
        }
        val art = CarArtProvider.episode(context, e.episode.id).takeIf { e.imageUrl != null }
        return item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setSubtitle(e.showTitle).setArtworkUri(art).setExtras(extras).build()).build()
    }

    private fun tab(id: String): MediaItem = when (id) {
        TAB_NEW -> folder(id, context.getString(R.string.tab_new), art = icon(R.drawable.ic_inbox))
        TAB_PROGRESS -> folder(id, context.getString(R.string.tab_in_progress), art = icon(R.drawable.ic_history))
        TAB_DOWNLOADS -> folder(id, context.getString(R.string.downloads), art = icon(R.drawable.ic_download))
        else -> folder(id, context.getString(R.string.tab_shows), art = icon(R.drawable.ic_podcasts), grid = true)
    }

    private fun folder(id: String, title: String, subtitle: String? = null, art: Uri? = null, grid: Boolean = false): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle(title).setSubtitle(subtitle).setArtworkUri(art).setIsBrowsable(true).setIsPlayable(false)
                .setExtras(
                    Bundle().apply {
                        // How Auto lays out what's inside: shows as a grid of artwork, episodes as a list.
                        putInt(
                            MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                            if (grid) MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM else MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                        )
                        putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
                    },
                )
                .build(),
        )
        .build()

    private fun icon(@DrawableRes id: Int): Uri = Uri.Builder().scheme(ContentResolver.SCHEME_ANDROID_RESOURCE).authority(context.packageName)
        .appendPath(context.resources.getResourceTypeName(id)).appendPath(context.resources.getResourceEntryName(id)).build()

    private fun showId(id: String): Long? = if (id.startsWith(SHOW)) id.removePrefix(SHOW).toLongOrNull() else null

    companion object {
        const val ROOT = "root"
        const val TAB_NEW = "tab:new"
        const val TAB_PROGRESS = "tab:progress"
        const val TAB_SHOWS = "tab:shows"
        const val TAB_DOWNLOADS = "tab:downloads"
        private const val SHOW = "show:"

        /** The most episodes in one list: plenty while driving, and small enough to send. */
        private const val MOST = 100
    }
}

object Car {
    /** Android Auto on the phone, and the media app in cars that run Android themselves. */
    private val PACKAGES = setOf("com.google.android.projection.gearhead", "com.android.car.media")

    /**
     * Whether a caller really is Android Auto, not just an app using its name: both real ones are
     * part of the system, which no other app can install over. With a [uid], the name must also
     * belong to that caller.
     */
    fun isCar(context: Context, packageName: String?, uid: Int? = null): Boolean {
        if (packageName == null || packageName !in PACKAGES) return false
        val pm = context.packageManager
        if (uid != null && pm.getPackagesForUid(uid)?.contains(packageName) != true) return false
        val info = try { pm.getApplicationInfo(packageName, 0) } catch (_: PackageManager.NameNotFoundException) { return false }
        return info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    }
}
