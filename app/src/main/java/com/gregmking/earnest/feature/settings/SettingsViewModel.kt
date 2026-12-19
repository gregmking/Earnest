package com.gregmking.earnest.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gregmking.earnest.core.design.ThemeMode
import com.gregmking.earnest.settings.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(private val settings: SettingsRepository) : ViewModel() {
    val themeMode: StateFlow<ThemeMode> =
        settings.themeMode.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ThemeMode.System)

    val keepPlaying: StateFlow<Boolean> = settings.keepPlaying.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    val trimSilence: StateFlow<Boolean> = settings.trimSilence.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val skipBackSeconds: StateFlow<Int> =
        settings.skipBackSeconds.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsRepository.DEFAULT_SKIP_BACK)
    val skipForwardSeconds: StateFlow<Int> =
        settings.skipForwardSeconds.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsRepository.DEFAULT_SKIP_FORWARD)

    fun setSkipBackSeconds(seconds: Int) { viewModelScope.launch { settings.setSkipBackSeconds(seconds) } }
    fun setSkipForwardSeconds(seconds: Int) { viewModelScope.launch { settings.setSkipForwardSeconds(seconds) } }

    val speed: StateFlow<Float> = settings.speed.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 1f)
    fun setSpeed(speed: Float) { viewModelScope.launch { settings.setSpeed(speed) } }

    val matchCoverBrightness: StateFlow<Boolean> = settings.matchCoverBrightness.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    fun setMatchCoverBrightness(on: Boolean) { viewModelScope.launch { settings.setMatchCoverBrightness(on) } }

    val askBeforeLinks: StateFlow<Boolean> = settings.askBeforeLinks.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    fun setAskBeforeLinks(on: Boolean) { viewModelScope.launch { settings.setAskBeforeLinks(on) } }

    val lastChecked: StateFlow<Long?> = settings.lastChecked.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val playedNearEnd: StateFlow<Boolean> = settings.playedNearEnd.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    fun setPlayedNearEnd(on: Boolean) { viewModelScope.launch { settings.setPlayedNearEnd(on) } }

    fun setKeepPlaying(on: Boolean) { viewModelScope.launch { settings.setKeepPlaying(on) } }
    fun setTrimSilence(on: Boolean) { viewModelScope.launch { settings.setTrimSilence(on) } }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settings.setThemeMode(mode) }
    }
}
