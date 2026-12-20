package com.gregmking.earnest.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.gregmking.earnest.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

/**
 * The app's handle on [PlaybackService]: one MediaController for the whole process. Screens ask
 * it to play; Now Playing and the mini player read [player].
 */
@Singleton
class PlayerConnection @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val _player = MutableStateFlow<MediaController?>(null)
    val player: StateFlow<Player?> = _player.asStateFlow()
    private var connecting = false // touched on the main thread only

    private val _sleepTimer = MutableStateFlow(SleepTimer.OFF)
    val sleepTimer: StateFlow<SleepTimer> = _sleepTimer.asStateFlow()

    /**
     * Connects once. If nothing is loaded, puts the last episode back paused, so the mini player
     * shows it. A failed connection is tried again a moment later, and a lost one is made again.
     */
    fun connect() {
        if (connecting) return
        connecting = true
        scope.launch(Dispatchers.Main) {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            var wait = 500L
            while (true) {
                try {
                    val controller = MediaController.Builder(context, token)
                        .setListener(object : MediaController.Listener {
                            override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
                                _sleepTimer.value = SleepTimer.from(extras)
                            }

                            override fun onDisconnected(controller: MediaController) {
                                if (_player.value !== controller) return
                                Log.w(TAG, "Lost the connection to playback; reconnecting")
                                _player.value = null
                                _sleepTimer.value = SleepTimer.OFF
                                controller.release()
                                connecting = false
                                connect()
                            }
                        })
                        .buildAsync().await()
                    _sleepTimer.value = SleepTimer.from(controller.sessionExtras)
                    if (controller.mediaItemCount == 0) {
                        runCatching {
                            controller.sendCustomCommand(SessionCommand(Commands.RESTORE, Bundle.EMPTY), Bundle.EMPTY).await()
                        }
                    }
                    _player.value = controller
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Couldn't connect to playback; trying again", e)
                    delay(wait)
                    wait = (wait * 2).coerceAtMost(10_000)
                }
            }
        }
    }

    /** Plays an episode from where you left it, or from [startMs] (a chapter). */
    fun playEpisode(episodeId: Long, startMs: Long? = null) =
        send(SessionCommand(Commands.PLAY_EPISODE, Bundle.EMPTY), Args.playEpisode(episodeId, startMs))

    /** Plays [episodeId] and suspends until the command is delivered (used from notification actions). */
    suspend fun playEpisodeAndWait(episodeId: Long, startMs: Long? = null) {
        connect()
        kotlinx.coroutines.withContext(Dispatchers.Main) {
            _player.filterNotNull().first()
                .sendCustomCommand(SessionCommand(Commands.PLAY_EPISODE, Bundle.EMPTY), Args.playEpisode(episodeId, startMs))
                .await()
        }
    }

    /** Puts [episodeId] at the end of Up Next, or plays it if nothing is loaded. */
    fun addToUpNext(episodeId: Long) {
        connect()
        scope.launch(Dispatchers.Main) { addToUpNextAndWait(episodeId) }
    }

    /** Puts [episodeId] at the end of Up Next (or plays it if idle) and suspends until delivered. */
    suspend fun addToUpNextAndWait(episodeId: Long) {
        connect()
        kotlinx.coroutines.withContext(Dispatchers.Main) {
            val controller = _player.filterNotNull().first()
            if (controller.mediaItemCount == 0) {
                controller.sendCustomCommand(
                    SessionCommand(Commands.PLAY_EPISODE, Bundle.EMPTY),
                    Args.playEpisode(episodeId, null),
                ).await()
            } else {
                controller.addToUpNext(episodeId)
            }
        }
    }

    /** Plays New's unplayed episodes. */
    fun playNew() = send(SessionCommand(Commands.PLAY_NEW, Bundle.EMPTY), Bundle.EMPTY)

    /** Plays what was asked for by voice: a show, an episode, or (with no words) where you left off. */
    fun playFromSearch(query: String, extras: Bundle) {
        connect()
        val asked = MediaItem.RequestMetadata.Builder().setSearchQuery(query).setExtras(extras).build()
        scope.launch(Dispatchers.Main) {
            _player.filterNotNull().first().run {
                setMediaItem(MediaItem.Builder().setRequestMetadata(asked).build())
                prepare()
                play()
            }
        }
    }

    /** Stops in [minutes], at the end of the episode ([SleepArgs.END_OF_EPISODE]), or turns the timer off ([SleepArgs.OFF]). */
    fun setSleepTimer(minutes: Int) = send(SessionCommand(Commands.SET_SLEEP_TIMER, Bundle.EMPTY), SleepArgs.bundle(minutes))

    /** Switches the current episode between audio and video playback. */
    fun setVideoMode(video: Boolean) = send(SessionCommand(Commands.SET_VIDEO_MODE, Bundle.EMPTY), Args.videoMode(video))

    private fun send(command: SessionCommand, args: Bundle) {
        connect()
        scope.launch(Dispatchers.Main) { _player.filterNotNull().first().sendCustomCommand(command, args) }
    }

    private companion object {
        const val TAG = "PlayerConnection"
    }
}
