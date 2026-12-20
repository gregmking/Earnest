package com.gregmking.earnest.transcription

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.gregmking.earnest.R
import com.gregmking.earnest.core.ui.AppIcons
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.db.TranscriptEntity
import com.gregmking.earnest.data.transcript.TranscriptFormats
import com.gregmking.earnest.data.transcript.TranscriptRepository
import com.gregmking.earnest.settings.SettingsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Transcribes one episode on the phone, started from the transcript view: gets the speech model
 * (once), a copy of the episode's audio, then runs speech recognition over it, saving lines as it
 * goes so the transcript fills in while you listen. Runs in the foreground with a notification,
 * which has a Stop button.
 */
@HiltWorker
class TranscriptionWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val podcasts: PodcastRepository,
    private val transcripts: TranscriptRepository,
    private val models: SpeechModels,
    private val audio: EpisodeAudio,
    private val settings: SettingsRepository,
) : CoroutineWorker(context, params) {

    private val episodeId get() = inputData.getLong(KEY_EPISODE, -1)

    override suspend fun doWork(): Result {
        val episode = podcasts.episodeNow(episodeId) ?: return Result.failure()
        val model = settings.speechModel.first()
        return try {
            report(Stage.Model, 0f)
            models.ensure(model, onProgress = { report(Stage.Model, it) }, onUnpack = { report(Stage.Unpack, 0f) })
            report(Stage.Audio, 0f)
            val file = audio.copyOf(episode.playbackUrl) ?: audio.download(episode.audioUrl) { report(Stage.Audio, it) }
            report(Stage.Transcribe, 0f)
            transcribe(file, model)
            Result.success()
        } catch (e: CancellationException) {
            // Stopped: a half-made transcript would look finished, so it goes. Transcribe starts over.
            withContext(NonCancellable) { transcripts.dropUnfinished(episodeId) }
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Transcription failed: ${e.javaClass.simpleName}")
            transcripts.dropUnfinished(episodeId)
            Result.failure(workDataOf(KEY_ERROR to if (e is java.io.IOException) ERROR_NETWORK else ERROR_OTHER))
        }
    }

    private suspend fun transcribe(file: java.io.File, model: SpeechModel) = withContext(Dispatchers.Default) {
        val pieces = mutableListOf<TranscriptFormats.Piece>()
        var savedAt = 0
        var progress = 0f
        // Leaves a core free so the phone (and the episode playing) stays smooth.
        val threads = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 4)
        SpeechRecognizer(applicationContext.assets, models.dir(model), threads).use { recognizer ->
            suspend fun save(complete: Boolean) {
                transcripts.save(episodeId, TranscriptEntity.SOURCE_DEVICE, timed = true, TranscriptFormats.join(pieces), complete, progress)
                savedAt = pieces.size
            }
            AudioDecoder.decode(
                file,
                onProgress = { progress = it; report(Stage.Transcribe, it) },
            ) { samples ->
                pieces += recognizer.accept(samples)
                if (pieces.size - savedAt >= SAVE_EVERY) save(complete = false)
            }
            pieces += recognizer.finish()
            progress = 1f
            save(complete = true)
        }
    }

    private var lastReport = ""

    private fun report(stage: Stage, fraction: Float) {
        val key = "$stage:${(fraction * 100).toInt()}"
        if (key == lastReport) return
        lastReport = key
        setProgressAsync(workDataOf(KEY_STAGE to stage.name, KEY_FRACTION to fraction))
        setForegroundAsync(foregroundInfo(stage, fraction))
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(Stage.Model, 0f)

    private fun foregroundInfo(stage: Stage, fraction: Float): ForegroundInfo {
        val context = applicationContext
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.transcribing_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(AppIcons.Transcribe)
            .setContentTitle(context.getString(R.string.transcribing))
            .setContentText(context.getString(stage.label))
            .setProgress(100, (fraction * 100).toInt(), stage == Stage.Unpack)
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, context.getString(R.string.stop), WorkManager.getInstance(context).createCancelPendingIntent(id))
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    /** What the work is doing, for the transcript view and the notification. */
    enum class Stage(val label: Int) {
        Model(R.string.transcribing_model),
        /** Takes a while and its length isn't known, so it shows no percentage. */
        Unpack(R.string.transcribing_unpack),
        Audio(R.string.transcribing_audio),
        Transcribe(R.string.transcribing_speech),
    }

    companion object {
        const val KEY_EPISODE = "episode"
        const val KEY_STAGE = "stage"
        const val KEY_FRACTION = "fraction"
        const val KEY_ERROR = "error"
        const val ERROR_NETWORK = "network"
        const val ERROR_OTHER = "other"
        private const val CHANNEL = "transcription"
        private const val NOTIFICATION_ID = 7_401
        /** Lines are saved after this many new stretches of speech, about every half minute of audio. */
        private const val SAVE_EVERY = 8
        private const val TAG = "Transcription"
    }
}
