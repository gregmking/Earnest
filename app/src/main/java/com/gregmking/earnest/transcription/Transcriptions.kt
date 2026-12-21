package com.gregmking.earnest.transcription

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.gregmking.earnest.data.network.onMeteredNetwork
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** How transcribing an episode on the phone is going. */
sealed interface TranscriptionStatus {
    data class Running(val stage: TranscriptionWorker.Stage, val fraction: Float) : TranscriptionStatus
    data class Failed(val network: Boolean) : TranscriptionStatus
}

/** Starts, stops and follows on-device transcription, one background job per episode. */
@Singleton
class Transcriptions @Inject constructor(@ApplicationContext private val context: Context) {
    private val work get() = WorkManager.getInstance(context)

    private fun name(episodeId: Long) = "transcribe-$episodeId"

    fun onMeteredNetwork() = context.onMeteredNetwork()

    fun start(episodeId: Long) {
        val request = OneTimeWorkRequestBuilder<TranscriptionWorker>()
            .setInputData(workDataOf(TranscriptionWorker.KEY_EPISODE to episodeId))
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag(TAG)
            .build()
        // A failed or stopped run is replaced; one already going is left alone.
        work.enqueueUniqueWork(name(episodeId), ExistingWorkPolicy.KEEP, request)
    }

    fun stop(episodeId: Long) {
        work.cancelUniqueWork(name(episodeId))
    }

    /** The episode's transcription while it runs, or after it failed; null otherwise. */
    fun status(episodeId: Long): Flow<TranscriptionStatus?> = work.getWorkInfosForUniqueWorkFlow(name(episodeId)).map { infos ->
        val info = infos.lastOrNull() ?: return@map null
        when (info.state) {
            WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED -> {
                val stage = info.progress.getString(TranscriptionWorker.KEY_STAGE)
                    ?.let { s -> TranscriptionWorker.Stage.entries.firstOrNull { it.name == s } } ?: TranscriptionWorker.Stage.Model
                TranscriptionStatus.Running(stage, info.progress.getFloat(TranscriptionWorker.KEY_FRACTION, 0f))
            }
            WorkInfo.State.FAILED -> TranscriptionStatus.Failed(info.outputData.getString(TranscriptionWorker.KEY_ERROR) == TranscriptionWorker.ERROR_NETWORK)
            else -> null
        }
    }

    private companion object {
        const val TAG = "transcription"
    }
}
