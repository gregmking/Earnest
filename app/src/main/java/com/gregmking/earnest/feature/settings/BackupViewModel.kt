package com.gregmking.earnest.feature.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gregmking.earnest.data.backup.Backup
import com.gregmking.earnest.data.backup.BackupContents
import com.gregmking.earnest.data.backup.RestoreResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface BackupEvent {
    data class Exported(val contents: BackupContents) : BackupEvent
    data object ExportFailed : BackupEvent
    data class Restored(val result: RestoreResult) : BackupEvent
    data object RestoreFailed : BackupEvent
}

@HiltViewModel
class BackupViewModel @Inject constructor(private val backup: Backup) : ViewModel() {
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val events = Channel<BackupEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    fun export(uri: Uri) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            try {
                val contents = backup.export(uri)
                events.send(if (contents != null) BackupEvent.Exported(contents) else BackupEvent.ExportFailed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                events.send(BackupEvent.ExportFailed)
            } finally {
                _busy.value = false
            }
        }
    }

    fun restore(uri: Uri) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            try {
                val result = backup.import(uri)
                events.send(if (result != null) BackupEvent.Restored(result) else BackupEvent.RestoreFailed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                events.send(BackupEvent.RestoreFailed)
            } finally {
                _busy.value = false
            }
        }
    }
}
