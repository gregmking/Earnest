package com.gregmking.earnest.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.gregmking.earnest.core.design.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * App settings. Every flow here emits only when its own value changes: the store's data changes
 * whenever any setting is written, and a repeat of an unchanged value would restart whatever
 * collects it.
 */
@Singleton
class SettingsRepository @Inject constructor(private val store: DataStore<Preferences>) {

    val themeMode: Flow<ThemeMode> = store.data.map { prefs ->
        prefs[THEME]?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } } ?: ThemeMode.System
    }.distinctUntilChanged()

    suspend fun setThemeMode(mode: ThemeMode) {
        store.edit { it[THEME] = mode.name }
    }

    /** How the Shows tab orders shows. */
    val showsSort: Flow<ShowsSort> = store.data.map { prefs ->
        prefs[SHOWS_SORT]?.let { name -> ShowsSort.entries.firstOrNull { it.name == name } } ?: ShowsSort.Recent
    }.distinctUntilChanged()

    suspend fun setShowsSort(sort: ShowsSort) {
        store.edit { it[SHOWS_SORT] = sort.name }
    }

    /** The Shows tab as a grid of artwork (the default) or a list. */
    val showsGrid: Flow<Boolean> = store.data.map { it[SHOWS_GRID] ?: true }.distinctUntilChanged()

    suspend fun setShowsGrid(grid: Boolean) {
        store.edit { it[SHOWS_GRID] = grid }
    }

    /** Whether the first-run welcome has been seen. */
    val welcomed: Flow<Boolean> = store.data.map { it[WELCOMED] ?: false }.distinctUntilChanged()

    suspend fun setWelcomed() {
        store.edit { it[WELCOMED] = true }
    }

    /** Playback speed, kept from episode to episode. */
    val speed: Flow<Float> = store.data.map { it[SPEED] ?: 1f }.distinctUntilChanged()

    suspend fun setSpeed(speed: Float) {
        store.edit { it[SPEED] = speed }
    }

    /** Skip long pauses in speech. */
    val trimSilence: Flow<Boolean> = store.data.map { it[TRIM_SILENCE] ?: false }.distinctUntilChanged()

    suspend fun setTrimSilence(on: Boolean) {
        store.edit { it[TRIM_SILENCE] = on }
    }

    /** When an episode ends, play the next one from New. */
    val keepPlaying: Flow<Boolean> = store.data.map { it[KEEP_PLAYING] ?: true }.distinctUntilChanged()

    suspend fun setKeepPlaying(on: Boolean) {
        store.edit { it[KEEP_PLAYING] = on }
    }

    /** The episode last in the player, to put back (paused) when the app starts. */
    val lastEpisodeId: Flow<Long?> = store.data.map { it[LAST_EPISODE] }.distinctUntilChanged()

    suspend fun setLastEpisodeId(id: Long?) {
        store.edit { if (id == null) it.remove(LAST_EPISODE) else it[LAST_EPISODE] = id }
    }

    private companion object {
        val SPEED = floatPreferencesKey("speed")
        val TRIM_SILENCE = booleanPreferencesKey("trim_silence")
        val KEEP_PLAYING = booleanPreferencesKey("keep_playing")
        val LAST_EPISODE = longPreferencesKey("last_episode")
        val THEME = stringPreferencesKey("theme")
        val SHOWS_SORT = stringPreferencesKey("shows_sort")
        val SHOWS_GRID = booleanPreferencesKey("shows_grid")
        val WELCOMED = booleanPreferencesKey("welcomed")
    }
}

/** Orders for the Shows tab: newest episode first, by name, or most recently followed. */
enum class ShowsSort { Recent, Title, Followed }
