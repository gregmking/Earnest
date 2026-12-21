package com.gregmking.earnest.data.backup

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.gregmking.earnest.data.db.EarnestDatabase
import com.gregmking.earnest.di.ApplicationScope
import com.gregmking.earnest.settings.SettingsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FilterOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The library as Android's own cloud backup keeps it (see data_extraction_rules.xml): the same
 * contents as a backup file, compressed. The database itself won't do. Its latest changes sit in a
 * second file until SQLite folds them in, and every episode's show notes can take it past the
 * 25 MB Android allows, which stops the backup altogether.
 *
 * On a new phone Android puts the file back before Earnest first runs. [begin] notices, and
 * [RestoreLibraryWorker] reads the shows' feeds again and puts your place in them.
 */
@Singleton
class LibrarySnapshot @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:ApplicationScope private val scope: CoroutineScope,
    private val backup: Backup,
    private val settings: SettingsRepository,
    private val db: EarnestDatabase,
) {
    private val file = File(context.filesDir, PATH)

    /**
     * Where this install has got to with a file Android put back: [PENDING], [DONE], or the
     * addresses of the shows still to be read, one per line. Never backed up itself.
     */
    private val stateFile = File(context.noBackupFilesDir, "library-restore")
    private val lock = Mutex()

    private fun state(): String? = stateFile.takeIf { it.exists() }?.readText()

    /** Call when the app starts. True if there's a library to bring back, which takes a connection. */
    suspend fun begin(): Boolean = lock.withLock {
        withContext(Dispatchers.IO) {
            if (state() == null) {
                // Restored settings bring a queue of episodes by the old phone's ids.
                if (db.shows().count() == 0) settings.forgetQueue()
                stateFile.writeText(if (file.exists()) PENDING else DONE)
            }
            state() != DONE
        }
    }

    /** Brings the file up to date with the library. Leaves one that's still to be restored alone. */
    suspend fun save(): Unit = lock.withLock {
        withContext(Dispatchers.IO) {
            if (state() != DONE) return@withContext
            val contents = backup.collect()
            file.parentFile?.mkdirs()
            val target = AtomicFile(file)
            val out = target.startWrite()
            try {
                // Closing the compressor closes the file too, so it's finished by hand instead.
                val zip = GZIPOutputStream(out)
                BackupFile.write(object : FilterOutputStream(zip) {
                    override fun write(b: ByteArray, off: Int, len: Int) = zip.write(b, off, len)
                    override fun close() = zip.finish()
                }, contents)
                target.finishWrite(out)
            } catch (e: Throwable) {
                target.failWrite(out)
                throw e
            }
        }
    }

    /** [save], where not managing to is no reason to stop. */
    suspend fun trySave() {
        try {
            save()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't save the library for Android's backup", e)
        }
    }

    /** [trySave], without waiting for it: the app is leaving the screen. */
    fun saveSoon() {
        scope.launch { trySave() }
    }

    /**
     * Puts the library back from the file. True once there's nothing more to do; false to try
     * again later for shows that couldn't be read, unless this is the [lastTry].
     */
    suspend fun restore(lastTry: Boolean): Boolean = lock.withLock {
        withContext(Dispatchers.IO) {
            val state = state()
            if (state == null || state == DONE) return@withContext true
            val saved = try {
                GZIPInputStream(AtomicFile(file).openRead()).use(BackupFile::read)
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't read the library Android restored", e)
                stateFile.writeText(DONE)
                return@withContext true
            }
            // The settings came back by themselves.
            val wanted = saved.copy(settings = emptyMap())
            val result = backup.restore(if (state == PENDING) wanted else wanted.onlyShows(state.lines().toSet()))
            val done = result.failedFeeds.isEmpty() || lastTry
            stateFile.writeText(if (done) DONE else result.failedFeeds.joinToString("\n"))
            done
        }
    }

    /** Just [feeds], once the rest is back: anything you've changed since stands. */
    private fun BackupContents.onlyShows(feeds: Set<String>) = copy(
        shows = shows.filter { it.feedUrl in feeds },
        episodes = episodes.filter { it.feedUrl in feeds },
        queue = emptyList(),
        lastEpisode = null,
        listens = emptyList(),
    )

    internal companion object {
        /** In the app's files; named in data_extraction_rules.xml. */
        const val PATH = "backup/library.json.gz"
        private const val PENDING = "pending"
        private const val DONE = "done"
        private const val TAG = "LibrarySnapshot"
    }
}

/** Follows your shows again on a new phone, once it's online (see [LibrarySnapshot]). */
@HiltWorker
class RestoreLibraryWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val library: LibrarySnapshot,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result =
        if (library.restore(lastTry = runAttemptCount >= MAX_RETRIES)) Result.success() else Result.retry()

    companion object {
        private const val NAME = "restore-library"
        private const val MAX_RETRIES = 4

        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<RestoreLibraryWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
