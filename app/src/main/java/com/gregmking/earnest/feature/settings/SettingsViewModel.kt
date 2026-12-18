package com.gregmking.earnest.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gregmking.earnest.core.design.ThemeMode
import com.gregmking.earnest.settings.SettingsRepository
import com.gregmking.earnest.settings.SettingsSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(private val settings: SettingsRepository) : ViewModel() {
    /**
     * Your settings as saved. The app reads them at launch, so this already holds them when
     * Settings opens; null only if the screen beats that first read.
     */
    val state: StateFlow<SettingsSnapshot?> = settings.snapshot

    fun setThemeMode(mode: ThemeMode) { viewModelScope.launch { settings.setThemeMode(mode) } }
    fun setSkipBackSeconds(seconds: Int) { viewModelScope.launch { settings.setSkipBackSeconds(seconds) } }
    fun setSkipForwardSeconds(seconds: Int) { viewModelScope.launch { settings.setSkipForwardSeconds(seconds) } }
    fun setSpeed(speed: Float) { viewModelScope.launch { settings.setSpeed(speed) } }
    fun setTrimSilence(on: Boolean) { viewModelScope.launch { settings.setTrimSilence(on) } }
    fun setKeepPlaying(on: Boolean) { viewModelScope.launch { settings.setKeepPlaying(on) } }
    fun setPlayedNearEnd(on: Boolean) { viewModelScope.launch { settings.setPlayedNearEnd(on) } }
    fun setMatchCoverBrightness(on: Boolean) { viewModelScope.launch { settings.setMatchCoverBrightness(on) } }
    fun setAskBeforeLinks(on: Boolean) { viewModelScope.launch { settings.setAskBeforeLinks(on) } }
}
