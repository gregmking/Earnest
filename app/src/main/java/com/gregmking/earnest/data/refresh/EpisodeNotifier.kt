package com.gregmking.earnest.data.refresh

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.gregmking.earnest.MainActivity
import com.gregmking.earnest.R
import com.gregmking.earnest.data.db.EpisodeDao
import com.gregmking.earnest.data.db.ShowDao
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Posts clean, grouped notifications when shows the user opted into publish new episodes.
 * Off by default per show so Earnest stays quiet unless asked.
 */
@Singleton
class EpisodeNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val episodes: EpisodeDao,
    private val shows: ShowDao,
    private val imageLoader: ImageLoader,
) {
    /** Creates the notification channel idempotently on app launch. */
    fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_new_episodes),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.notification_channel_new_episodes_description)
        }
        manager.createNotificationChannel(channel)
    }

    /** Posts notifications for any newly arrived episodes whose show has notifications enabled. */
    suspend fun notifyNewEpisodes(newEpisodeIds: List<Long>) {
        if (newEpisodeIds.isEmpty()) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        ensureChannel()

        val items = episodes.withShowNow(newEpisodeIds)
            .filter { !it.episode.played }
            .sortedByDescending { it.episode.publishedAt }
        if (items.isEmpty()) return

        val enabledShows = mutableMapOf<Long, Boolean>()
        val eligible = items.filter { item ->
            enabledShows.getOrPut(item.episode.showId) {
                shows.showNow(item.episode.showId)?.notifyNew == true
            }
        }
        if (eligible.isEmpty()) return

        val manager = NotificationManagerCompat.from(context)
        val toShow = eligible.take(MAX_INDIVIDUAL)
        for (item in toShow) {
            val id = notificationId(item.episode.id)
            val art = loadArtwork(item.imageUrl)
            val openIntent = PendingIntent.getActivity(
                context,
                id,
                Intent(context, MainActivity::class.java)
                    .setAction(MainActivity.ACTION_OPEN_EPISODE)
                    .putExtra(MainActivity.EXTRA_EPISODE_ID, item.episode.id)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val playIntent = PendingIntent.getBroadcast(
                context,
                id * 3 + 1,
                Intent(context, EpisodeNotificationReceiver::class.java)
                    .setAction(EpisodeNotificationReceiver.ACTION_PLAY)
                    .putExtra(EpisodeNotificationReceiver.EXTRA_EPISODE_ID, item.episode.id)
                    .putExtra(EpisodeNotificationReceiver.EXTRA_NOTIFICATION_ID, id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val queueIntent = PendingIntent.getBroadcast(
                context,
                id * 3 + 2,
                Intent(context, EpisodeNotificationReceiver::class.java)
                    .setAction(EpisodeNotificationReceiver.ACTION_UP_NEXT)
                    .putExtra(EpisodeNotificationReceiver.EXTRA_EPISODE_ID, item.episode.id)
                    .putExtra(EpisodeNotificationReceiver.EXTRA_NOTIFICATION_ID, id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_podcasts)
                .setContentTitle(item.episode.title)
                .setContentText(item.showTitle)
                .setSubText(context.getString(R.string.notification_new_episode))
                .setLargeIcon(art)
                .setContentIntent(openIntent)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
                .setGroup(GROUP_KEY)
                .addAction(R.drawable.ic_play_arrow_fill, context.getString(R.string.play), playIntent)
                .addAction(R.drawable.ic_playlist_add, context.getString(R.string.up_next), queueIntent)
                .build()
            manager.notify(id, notification)
        }

        if (eligible.size > 1) {
            val inbox = NotificationCompat.InboxStyle()
            eligible.take(MAX_INDIVIDUAL).forEach { inbox.addLine("${it.showTitle}: ${it.episode.title}") }
            val summaryText = context.resources.getQuantityString(R.plurals.new_episode_count, eligible.size, eligible.size)
            val openApp = PendingIntent.getActivity(
                context,
                SUMMARY_ID,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val summary = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_podcasts)
                .setContentTitle(summaryText)
                .setContentText(eligible.map { it.showTitle }.distinct().joinToString(", "))
                .setStyle(inbox.setBigContentTitle(summaryText))
                .setContentIntent(openApp)
                .setAutoCancel(true)
                .setGroup(GROUP_KEY)
                .setGroupSummary(true)
                .build()
            manager.notify(SUMMARY_ID, summary)
        }
    }

    private suspend fun loadArtwork(url: String?): Bitmap? {
        if (url.isNullOrBlank()) return null
        return runCatching {
            val request = ImageRequest.Builder(context)
                .data(url)
                .size(192)
                .allowHardware(false)
                .build()
            (imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap()
        }.getOrNull()
    }

    companion object {
        const val CHANNEL_ID = "new_episodes"
        private const val GROUP_KEY = "com.gregmking.earnest.NEW_EPISODES"
        private const val SUMMARY_ID = 40_000
        private const val MAX_INDIVIDUAL = 5

        fun notificationId(episodeId: Long): Int = 40_001 + (episodeId.hashCode() and 0x0FFF_FFFF)
    }
}
