package com.gregmking.earnest.data.backup

import android.content.Context
import android.net.Uri
import android.util.Xml
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.opml.Opml
import com.gregmking.earnest.data.opml.OpmlException
import com.gregmking.earnest.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Something being written to or read from a file you picked. */
enum class Transfer { BackUp, Restore, ImportOpml, ExportOpml }

/** How a [Transfer] went, for a snackbar. */
sealed interface TransferResult {
    data class BackedUp(val contents: BackupContents) : TransferResult
    data class Restored(val result: RestoreResult) : TransferResult
    data class Imported(val followed: Int, val failed: Int) : TransferResult
    data object NoFeeds : TransferResult
    data object Exported : TransferResult
    data class Failed(val transfer: Transfer) : TransferResult
}

/**
 * Backups, restores, and OPML files, one at a time. Restoring reads every show's feed, which can
 * take minutes, so these belong to the app rather than to the screen that started them: leaving
 * Settings doesn't stop one partway, and its result is shown wherever you are by then.
 */
@Singleton
class LibraryTransfers @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:ApplicationScope private val scope: CoroutineScope,
    private val backup: Backup,
    private val podcasts: PodcastRepository,
) {
    private val _running = MutableStateFlow<Transfer?>(null)
    val running: StateFlow<Transfer?> = _running.asStateFlow()

    private val finished = Channel<TransferResult>(Channel.BUFFERED)

    /** Each result once, kept until something is there to show it. */
    val results: Flow<TransferResult> = finished.receiveAsFlow()

    fun backUp(uri: Uri) = start(Transfer.BackUp) { backup.export(uri)?.let(TransferResult::BackedUp) }

    fun restore(uri: Uri) = start(Transfer.Restore) { backup.import(uri)?.let(TransferResult::Restored) }

    fun importOpml(uri: Uri) = start(Transfer.ImportOpml) {
        val feeds = withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(uri)?.use { Opml.parse(it, Xml.newPullParser()) } ?: throw OpmlException()
        }
        if (feeds.isEmpty()) {
            TransferResult.NoFeeds
        } else {
            val summary = podcasts.importOpml(feeds)
            TransferResult.Imported(summary.followed, summary.failed)
        }
    }

    fun exportOpml(uri: Uri) = start(Transfer.ExportOpml) {
        val text = podcasts.exportOpml()
        withContext(Dispatchers.IO) {
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) }
        }?.let { TransferResult.Exported }
    }

    /** Runs [work], whose null means it failed, unless another transfer is still going. */
    private fun start(transfer: Transfer, work: suspend () -> TransferResult?) {
        if (!_running.compareAndSet(null, transfer)) return
        scope.launch {
            val result = try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } finally {
                _running.value = null
            }
            finished.send(result ?: TransferResult.Failed(transfer))
        }
    }
}
