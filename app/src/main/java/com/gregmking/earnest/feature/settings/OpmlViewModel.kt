package com.gregmking.earnest.feature.settings

import android.app.Application
import android.net.Uri
import android.util.Xml
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.opml.Opml
import com.gregmking.earnest.data.opml.OpmlException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** How an import or export went, for a snackbar. */
sealed interface OpmlResult {
    data class Imported(val followed: Int, val failed: Int) : OpmlResult
    data object Empty : OpmlResult
    data object Unreadable : OpmlResult
    data object Exported : OpmlResult
    data object ExportFailed : OpmlResult
}

/** Moving shows in and out as OPML files, through Android's own file picker. */
@HiltViewModel
class OpmlViewModel @Inject constructor(
    private val app: Application,
    private val repository: PodcastRepository,
) : AndroidViewModel(app) {
    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing

    private val results = Channel<OpmlResult>(Channel.BUFFERED)
    val resultFlow = results.receiveAsFlow()

    fun import(uri: Uri) {
        if (_importing.value) return
        viewModelScope.launch {
            _importing.value = true
            try {
                val feeds = withContext(Dispatchers.IO) {
                    app.contentResolver.openInputStream(uri)?.use { Opml.parse(it, Xml.newPullParser()) } ?: throw OpmlException()
                }
                if (feeds.isEmpty()) {
                    results.send(OpmlResult.Empty)
                } else {
                    val summary = repository.importOpml(feeds)
                    results.send(OpmlResult.Imported(summary.followed, summary.failed))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                results.send(OpmlResult.Unreadable)
            } finally {
                _importing.value = false
            }
        }
    }

    fun export(uri: Uri) {
        viewModelScope.launch {
            try {
                val text = repository.exportOpml()
                withContext(Dispatchers.IO) {
                    app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) }
                }
                results.send(OpmlResult.Exported)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                results.send(OpmlResult.ExportFailed)
            }
        }
    }
}
