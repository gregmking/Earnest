package com.gregmking.earnest.data.refresh

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.gregmking.earnest.playback.PlayerConnection
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Handles quick Play and Up Next actions from new-episode notifications. */
@AndroidEntryPoint
class EpisodeNotificationReceiver : BroadcastReceiver() {
    @Inject lateinit var playback: PlayerConnection

    override fun onReceive(context: Context, intent: Intent) {
        val episodeId = intent.getLongExtra(EXTRA_EPISODE_ID, -1L)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        if (notificationId != 0) NotificationManagerCompat.from(context).cancel(notificationId)
        if (episodeId <= 0L) return
        when (intent.action) {
            ACTION_PLAY -> playback.playEpisode(episodeId)
            ACTION_UP_NEXT -> playback.addToUpNext(episodeId)
        }
    }

    companion object {
        const val ACTION_PLAY = "com.gregmking.earnest.NOTIFICATION_PLAY"
        const val ACTION_UP_NEXT = "com.gregmking.earnest.NOTIFICATION_UP_NEXT"
        const val EXTRA_EPISODE_ID = "episode_id"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
    }
}
