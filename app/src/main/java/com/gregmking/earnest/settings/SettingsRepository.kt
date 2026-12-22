package com.gregmking.earnest.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.gregmking.earnest.core.design.ThemeMode
import com.gregmking.earnest.di.ApplicationScope
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * App settings. Every flow here emits only when its own value changes: the store's data changes
 * whenever any setting is written, and a repeat of an unchanged value would restart whatever
 * collects it.
 */
@Singleton
class SettingsRepository @Inject constructor(
    private val store: DataStore<Preferences>,
    @param:ApplicationScope scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    /**
     * Everything Settings shows, read once when the app starts and kept up to date, so the screen
     * opens with your choices already in place rather than showing defaults for a frame first.
     * Null only until the store has been read.
     */
    val snapshot: StateFlow<SettingsSnapshot?> = store.data
        .map { prefs ->
            SettingsSnapshot(
                themeMode = prefs.themeMode(),
                speed = prefs[SPEED] ?: 1f,
                trimSilence = prefs[TRIM_SILENCE] ?: false,
                enhanceDialogue = prefs[ENHANCE_DIALOGUE] ?: false,
                skipBackSeconds = normalizeSkip(prefs[SKIP_BACK], DEFAULT_SKIP_BACK),
                skipForwardSeconds = normalizeSkip(prefs[SKIP_FORWARD], DEFAULT_SKIP_FORWARD),
                keepPlaying = prefs[KEEP_PLAYING] ?: true,
                lastChecked = prefs[LAST_CHECKED],
                skipAdButton = prefs.skipAdButton(),
                autoDownload = prefs[AUTO_DOWNLOAD] ?: false,
                downloadOnWifiOnly = prefs[DOWNLOAD_WIFI_ONLY] ?: true,
                removePlayedDownloads = prefs[REMOVE_PLAYED_DOWNLOADS] ?: true,
            )
        }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, null)

    val themeMode: Flow<ThemeMode> = store.data.map { it.themeMode() }.distinctUntilChanged()

    private fun Preferences.themeMode() =
        this[THEME]?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } } ?: ThemeMode.System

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

    /** Make voices clearer and level out volume across hosts and shows. */
    val enhanceDialogue: Flow<Boolean> = store.data.map { it[ENHANCE_DIALOGUE] ?: false }.distinctUntilChanged()

    suspend fun setEnhanceDialogue(on: Boolean) {
        store.edit { it[ENHANCE_DIALOGUE] = on }
    }

    /** Automatically download newly arriving episodes from followed shows. */
    val autoDownload: Flow<Boolean> = store.data.map { it[AUTO_DOWNLOAD] ?: false }.distinctUntilChanged()

    suspend fun setAutoDownload(on: Boolean) {
        store.edit { it[AUTO_DOWNLOAD] = on }
    }

    /** Wait for Wi-Fi before auto-downloading episodes. */
    val downloadOnWifiOnly: Flow<Boolean> = store.data.map { it[DOWNLOAD_WIFI_ONLY] ?: true }.distinctUntilChanged()

    suspend fun setDownloadOnWifiOnly(on: Boolean) {
        store.edit { it[DOWNLOAD_WIFI_ONLY] = on }
    }

    /** Delete downloaded audio once an episode is played (saved episodes are kept). */
    val removePlayedDownloads: Flow<Boolean> = store.data.map { it[REMOVE_PLAYED_DOWNLOADS] ?: true }.distinctUntilChanged()

    suspend fun setRemovePlayedDownloads(on: Boolean) {
        store.edit { it[REMOVE_PLAYED_DOWNLOADS] = on }
    }

    /** How far the skip buttons go, in seconds: one of [SKIP_SECONDS]. */
    val skipBackSeconds: Flow<Int> = store.data.map { normalizeSkip(it[SKIP_BACK], DEFAULT_SKIP_BACK) }.distinctUntilChanged()
    val skipForwardSeconds: Flow<Int> = store.data.map { normalizeSkip(it[SKIP_FORWARD], DEFAULT_SKIP_FORWARD) }.distinctUntilChanged()

    suspend fun setSkipBackSeconds(seconds: Int) {
        store.edit { it[SKIP_BACK] = normalizeSkip(seconds, DEFAULT_SKIP_BACK) }
    }

    suspend fun setSkipForwardSeconds(seconds: Int) {
        store.edit { it[SKIP_FORWARD] = normalizeSkip(seconds, DEFAULT_SKIP_FORWARD) }
    }

    /** When an episode ends, play the next one from New. */
    val keepPlaying: Flow<Boolean> = store.data.map { it[KEEP_PLAYING] ?: true }.distinctUntilChanged()

    suspend fun setKeepPlaying(on: Boolean) {
        store.edit { it[KEEP_PLAYING] = on }
    }

    /** When your shows were last checked for new episodes; null if never. */
    val lastChecked: Flow<Long?> = store.data.map { it[LAST_CHECKED] }.distinctUntilChanged()

    suspend fun setLastChecked(at: Long) {
        store.edit { it[LAST_CHECKED] = at }
    }

    /** Whether detected ad breaks show a Skip ad button (and let Skip forward jump past them). */
    val skipAdButton: Flow<Boolean> = store.data.map { it.skipAdButton() }.distinctUntilChanged()

    suspend fun setSkipAdButton(on: Boolean) {
        store.edit { it[SKIP_AD_BUTTON] = on }
    }

    private fun Preferences.skipAdButton(): Boolean =
        this[SKIP_AD_BUTTON] ?: (this[ADS] != "Off")

    /**
     * When History was last cleared: it lists only what's played after. The episodes keep their own
     * times, which Remove played downloads goes by. 0 if never cleared.
     */
    val historyClearedAt: Flow<Long> = store.data.map { it[HISTORY_CLEARED] ?: 0L }.distinctUntilChanged()

    suspend fun setHistoryClearedAt(at: Long) {
        store.edit { it[HISTORY_CLEARED] = at }
    }

    /** The episodes in the player, in order, to put back when the app starts. */
    val queue: Flow<List<Long>> = store.data
        .map { prefs -> prefs[QUEUE].orEmpty().split(',').mapNotNull { it.toLongOrNull() } }
        .distinctUntilChanged()

    /** Those of [queue] put in Up next by hand, which stay there when something else is played. */
    val pickedInQueue: Flow<Set<Long>> = store.data
        .map { prefs ->
            // Saved before Earnest told the two apart: what was waiting after the current episode
            // stays, rather than vanishing the first time something else is played.
            val picked = prefs[QUEUE_PICKED]
                ?: return@map prefs[QUEUE].orEmpty().split(',').mapNotNullTo(HashSet()) { it.toLongOrNull() }.minus(setOfNotNull(prefs[LAST_EPISODE]))
            picked.split(',').mapNotNullTo(HashSet()) { it.toLongOrNull() }.toSet()
        }
        .distinctUntilChanged()

    suspend fun setQueue(ids: List<Long>, picked: Collection<Long> = emptyList()) {
        store.edit {
            it[QUEUE] = ids.joinToString(",")
            it[QUEUE_PICKED] = picked.joinToString(",")
        }
    }

    /** The episode last in the player, to put back (paused) when the app starts. */
    val lastEpisodeId: Flow<Long?> = store.data.map { it[LAST_EPISODE] }.distinctUntilChanged()

    suspend fun setLastEpisodeId(id: Long?) {
        store.edit { if (id == null) it.remove(LAST_EPISODE) else it[LAST_EPISODE] = id }
    }

    /** Empties the player's saved queue, whose episode ids mean nothing in a library that's made anew. */
    suspend fun forgetQueue() {
        store.edit {
            it.remove(QUEUE)
            it.remove(QUEUE_PICKED)
            it.remove(LAST_EPISODE)
        }
    }

    /** User settings for a backup file (excluding transient queue/last-checked state). */
    suspend fun choices(): Map<String, Any> {
        val p = store.data.first()
        return buildMap {
            p[THEME]?.let { put(THEME.name, it) }
            p[SPEED]?.let { put(SPEED.name, it.toDouble()) }
            p[TRIM_SILENCE]?.let { put(TRIM_SILENCE.name, it) }
            p[ENHANCE_DIALOGUE]?.let { put(ENHANCE_DIALOGUE.name, it) }
            p[SKIP_BACK]?.let { put(SKIP_BACK.name, normalizeSkip(it, DEFAULT_SKIP_BACK)) }
            p[SKIP_FORWARD]?.let { put(SKIP_FORWARD.name, normalizeSkip(it, DEFAULT_SKIP_FORWARD)) }
            p[KEEP_PLAYING]?.let { put(KEEP_PLAYING.name, it) }
            put(SKIP_AD_BUTTON.name, p.skipAdButton())
            p[AUTO_DOWNLOAD]?.let { put(AUTO_DOWNLOAD.name, it) }
            p[DOWNLOAD_WIFI_ONLY]?.let { put(DOWNLOAD_WIFI_ONLY.name, it) }
            p[REMOVE_PLAYED_DOWNLOADS]?.let { put(REMOVE_PLAYED_DOWNLOADS.name, it) }
            p[SHOWS_SORT]?.let { put(SHOWS_SORT.name, it) }
            p[SHOWS_GRID]?.let { put(SHOWS_GRID.name, it) }
        }
    }

    /** Applies settings from a backup file; unknown or out-of-range values are ignored. */
    suspend fun restoreChoices(values: Map<String, Any>) {
        store.edit { p ->
            (values[THEME.name] as? String)?.takeIf { n -> ThemeMode.entries.any { it.name == n } }?.let { p[THEME] = it }
            (values[SPEED.name] as? Number)?.toFloat()?.takeIf { it in 0.5f..3f }?.let { p[SPEED] = it }
            (values[TRIM_SILENCE.name] as? Boolean)?.let { p[TRIM_SILENCE] = it }
            (values[ENHANCE_DIALOGUE.name] as? Boolean)?.let { p[ENHANCE_DIALOGUE] = it }
            (values[SKIP_BACK.name] as? Number)?.toInt()?.let { p[SKIP_BACK] = normalizeSkip(it, DEFAULT_SKIP_BACK) }
            (values[SKIP_FORWARD.name] as? Number)?.toInt()?.let { p[SKIP_FORWARD] = normalizeSkip(it, DEFAULT_SKIP_FORWARD) }
            (values[KEEP_PLAYING.name] as? Boolean)?.let { p[KEEP_PLAYING] = it }
            (values[SKIP_AD_BUTTON.name] as? Boolean)?.let { p[SKIP_AD_BUTTON] = it }
            (values[AUTO_DOWNLOAD.name] as? Boolean)?.let { p[AUTO_DOWNLOAD] = it }
            (values[DOWNLOAD_WIFI_ONLY.name] as? Boolean)?.let { p[DOWNLOAD_WIFI_ONLY] = it }
            (values[REMOVE_PLAYED_DOWNLOADS.name] as? Boolean)?.let { p[REMOVE_PLAYED_DOWNLOADS] = it }
            (values[SHOWS_SORT.name] as? String)?.takeIf { n -> ShowsSort.entries.any { it.name == n } }?.let { p[SHOWS_SORT] = it }
            (values[SHOWS_GRID.name] as? Boolean)?.let { p[SHOWS_GRID] = it }
        }
    }

    companion object {
        /** The choices for each skip button. */
        val SKIP_SECONDS = listOf(10, 15, 30, 60)
        const val DEFAULT_SKIP_BACK = 10
        const val DEFAULT_SKIP_FORWARD = 30

        internal fun normalizeSkip(seconds: Int?, fallback: Int): Int {
            if (seconds == null) return fallback
            if (seconds in SKIP_SECONDS) return seconds
            return SKIP_SECONDS.minByOrNull { kotlin.math.abs(it - seconds) } ?: fallback
        }

        private val SKIP_BACK = intPreferencesKey("skip_back_seconds")
        private val SKIP_FORWARD = intPreferencesKey("skip_forward_seconds")
        private val SPEED = floatPreferencesKey("speed")
        private val TRIM_SILENCE = booleanPreferencesKey("trim_silence")
        private val ENHANCE_DIALOGUE = booleanPreferencesKey("enhance_dialogue")
        private val AUTO_DOWNLOAD = booleanPreferencesKey("auto_download")
        private val DOWNLOAD_WIFI_ONLY = booleanPreferencesKey("download_wifi_only")
        private val REMOVE_PLAYED_DOWNLOADS = booleanPreferencesKey("remove_played_downloads")
        private val KEEP_PLAYING = booleanPreferencesKey("keep_playing")
        private val LAST_CHECKED = longPreferencesKey("last_checked")
        private val HISTORY_CLEARED = longPreferencesKey("history_cleared")
        private val QUEUE = stringPreferencesKey("queue")
        private val QUEUE_PICKED = stringPreferencesKey("queue_picked")
        private val LAST_EPISODE = longPreferencesKey("last_episode")
        private val THEME = stringPreferencesKey("theme")
        private val ADS = stringPreferencesKey("ads")
        private val SKIP_AD_BUTTON = booleanPreferencesKey("skip_ad_button")
        private val SHOWS_SORT = stringPreferencesKey("shows_sort")
        private val SHOWS_GRID = booleanPreferencesKey("shows_grid")
        private val WELCOMED = booleanPreferencesKey("welcomed")
    }
}

/** Orders for the Shows tab: newest episode first, by name, or most recently followed. */
enum class ShowsSort { Recent, Title, Followed }

/** The settings on the Settings screen, as saved. */
data class SettingsSnapshot(
    val themeMode: ThemeMode,
    val speed: Float,
    val trimSilence: Boolean,
    val skipBackSeconds: Int,
    val skipForwardSeconds: Int,
    val keepPlaying: Boolean,
    val lastChecked: Long?,
    val skipAdButton: Boolean,
    val enhanceDialogue: Boolean = false,
    val autoDownload: Boolean = false,
    val downloadOnWifiOnly: Boolean = true,
    val removePlayedDownloads: Boolean = true,
)
