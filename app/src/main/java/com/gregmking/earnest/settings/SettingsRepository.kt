package com.gregmking.earnest.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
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

    private companion object {
        val THEME = stringPreferencesKey("theme")
        val SHOWS_SORT = stringPreferencesKey("shows_sort")
        val SHOWS_GRID = booleanPreferencesKey("shows_grid")
        val WELCOMED = booleanPreferencesKey("welcomed")
    }
}

/** Orders for the Shows tab: newest episode first, by name, or most recently followed. */
enum class ShowsSort { Recent, Title, Followed }
