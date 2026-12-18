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

    fun setKeepPlaying(on: Boolean) { viewModelScope.launch { settings.setKeepPlaying(on) } }
    fun setTrimSilence(on: Boolean) { viewModelScope.launch { settings.setTrimSilence(on) } }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settings.setThemeMode(mode) }
    }
}
