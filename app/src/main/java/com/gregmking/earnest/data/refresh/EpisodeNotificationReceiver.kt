package com.gregmking.earnest.data.refresh

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.gregmking.earnest.di.ApplicationScope
import com.gregmking.earnest.playback.PlayerConnection
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Handles quick Play and Up Next actions from new-episode notifications. */
@AndroidEntryPoint
class EpisodeNotificationReceiver : BroadcastReceiver() {
    @Inject lateinit var playback: PlayerConnection
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        val episodeId = intent.getLongExtra(EXTRA_EPISODE_ID, -1L)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        if (notificationId != 0) NotificationManagerCompat.from(context).cancel(notificationId)
        if (episodeId <= 0L) return
        val action = intent.action
        if (action != ACTION_PLAY && action != ACTION_UP_NEXT) return

        // Keep the broadcast alive until PlaybackService receives the command on cold start.
        val pending = goAsync()
        appScope.launch {
            try {
                withTimeoutOrNull(DELIVERY_TIMEOUT_MS) {
                    when (action) {
                        ACTION_PLAY -> playback.playEpisodeAndWait(episodeId)
                        ACTION_UP_NEXT -> playback.addToUpNextAndWait(episodeId)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_PLAY = "com.gregmking.earnest.NOTIFICATION_PLAY"
        const val ACTION_UP_NEXT = "com.gregmking.earnest.NOTIFICATION_UP_NEXT"
        const val EXTRA_EPISODE_ID = "episode_id"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
        private const val DELIVERY_TIMEOUT_MS = 8_000L
    }
}
