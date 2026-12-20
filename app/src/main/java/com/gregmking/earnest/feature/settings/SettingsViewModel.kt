package com.gregmking.earnest.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gregmking.earnest.core.design.ThemeMode
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.downloads.DownloadRepository
import com.gregmking.earnest.settings.AdsMode
import com.gregmking.earnest.settings.SettingsRepository
import com.gregmking.earnest.settings.SettingsSnapshot
import com.gregmking.earnest.transcription.EpisodeAudio
import com.gregmking.earnest.transcription.SpeechModel
import com.gregmking.earnest.transcription.SpeechModels
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val models: SpeechModels,
    private val audio: EpisodeAudio,
    private val downloads: DownloadRepository,
    repository: PodcastRepository,
) : ViewModel() {
    /**
     * Your settings as saved. The app reads them at launch, so this already holds them when
     * Settings opens; null only if the screen beats that first read.
     */
    val state: StateFlow<SettingsSnapshot?> = settings.snapshot

    val listening = settings.listening

    fun setThemeMode(mode: ThemeMode) { viewModelScope.launch { settings.setThemeMode(mode) } }
    fun setSkipBackSeconds(seconds: Int) { viewModelScope.launch { settings.setSkipBackSeconds(seconds) } }
    fun setSkipForwardSeconds(seconds: Int) { viewModelScope.launch { settings.setSkipForwardSeconds(seconds) } }
    fun setKeepPlaying(on: Boolean) { viewModelScope.launch { settings.setKeepPlaying(on) } }
    fun setPlayedNearEnd(on: Boolean) { viewModelScope.launch { settings.setPlayedNearEnd(on) } }
    fun setMatchCoverBrightness(on: Boolean) { viewModelScope.launch { settings.setMatchCoverBrightness(on) } }
    fun setAskBeforeLinks(on: Boolean) { viewModelScope.launch { settings.setAskBeforeLinks(on) } }
    fun setAutoDownload(on: Boolean) { viewModelScope.launch { settings.setAutoDownload(on) } }
    fun setDownloadOnWifiOnly(on: Boolean) { viewModelScope.launch { settings.setDownloadOnWifiOnly(on) } }
    fun setRemovePlayedDownloads(on: Boolean) { viewModelScope.launch { settings.setRemovePlayedDownloads(on) } }

    /** Speech models on the phone, for transcribing. */
    val installedModels: StateFlow<Set<SpeechModel>> = models.installed
    /** Total disk space used by downloaded speech models, in bytes. */
    val speechModelsSize: StateFlow<Long> = models.installed
        .map { installed -> withContext(Dispatchers.IO) { installed.sumOf(models::sizeOnDisk) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)
    fun setAds(mode: AdsMode) { viewModelScope.launch { settings.setAds(mode) } }
    fun setSpeechModel(model: SpeechModel) { viewModelScope.launch { settings.setSpeechModel(model) } }
    fun removeSpeechModels() { viewModelScope.launch(Dispatchers.IO) { SpeechModel.entries.forEach(models::delete) } }

    /** Goes up to measure again when nothing the database tracks has changed (clearing transcript copies alone). */
    private val remeasure = MutableStateFlow(0)
    /** Space taken by downloaded and transcript audio copies, in bytes, measured again whenever downloads change. */
    val keptAudio: StateFlow<Long> = combine(remeasure, repository.downloadedBytes().distinctUntilChanged()) { _, _ -> audio.size() }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    fun clearKeptAudio() {
        viewModelScope.launch(Dispatchers.IO) {
            downloads.clearAll()
            remeasure.value++
        }
    }
}
