package com.gregmking.earnest.data.refresh

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.gregmking.earnest.playback.Args
import com.gregmking.earnest.playback.Commands
import com.gregmking.earnest.playback.PlaybackService
import com.gregmking.earnest.playback.addToUpNext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

/**
 * Handles quick Play and Up next actions from new-episode notifications. Like the widget, it goes
 * through a short-lived media controller and keeps the broadcast alive until it's done, so the
 * actions work when the app isn't running.
 */
class EpisodeNotificationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val episodeId = intent.getLongExtra(EXTRA_EPISODE_ID, -1L)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        if (notificationId != 0) NotificationManagerCompat.from(context).cancel(notificationId)
        val action = intent.action?.takeIf { it == ACTION_PLAY || it == ACTION_UP_NEXT } ?: return
        if (episodeId <= 0L) return
        val app = context.applicationContext
        val pending = goAsync()
        scope.launch {
            try {
                act(app, action, episodeId)
            } catch (e: Exception) {
                Log.w(TAG, "Notification action $action failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun act(context: Context, action: String, episodeId: Long) {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val controller = MediaController.Builder(context, token).buildAsync().await()
        try {
            fun command(name: String, args: Bundle = Bundle.EMPTY) = controller.sendCustomCommand(SessionCommand(name, Bundle.EMPTY), args)
            val play = action == ACTION_PLAY || run {
                // Up next goes after what you were listening to, so bring that back first.
                if (controller.mediaItemCount == 0) command(Commands.RESTORE).await()
                // Nothing to come back to: there's no queue to join, so it plays, as Up next does in the app.
                controller.mediaItemCount == 0
            }
            if (play) command(Commands.PLAY_EPISODE, Args.playEpisode(episodeId, null)).await() else controller.addToUpNext(episodeId)
        } finally {
            controller.release()
        }
    }

    companion object {
        private const val TAG = "EpisodeNotification"
        const val ACTION_PLAY = "com.gregmking.earnest.NOTIFICATION_PLAY"
        const val ACTION_UP_NEXT = "com.gregmking.earnest.NOTIFICATION_UP_NEXT"
        const val EXTRA_EPISODE_ID = "episode_id"
        const val EXTRA_NOTIFICATION_ID = "notification_id"

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    }
}
