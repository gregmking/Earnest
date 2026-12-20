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
import com.gregmking.earnest.transcription.SpeechModel
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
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
    @param:javax.inject.Named("local") private val local: DataStore<Preferences> = store,
) {

    data class Listening(val time: Long, val trimmed: Long, val ads: Long, val top: List<String>)

    private val timeKey = longPreferencesKey("listened")
    private val trimKey = longPreferencesKey("trimmed")
    private val adsKey = longPreferencesKey("ad_time")
    val listening = local.data.map { prefs ->
        val top = prefs.asMap().entries.filter { it.key.name.startsWith("listened:") }
            .sortedByDescending { it.value as Long }.take(3).map { it.key.name.substringAfter(':') }
        Listening(prefs[timeKey] ?: 0, prefs[trimKey] ?: 0, prefs[adsKey] ?: 0, top)
    }.distinctUntilChanged()

    suspend fun recordListening(show: String, elapsed: Long, trimmed: Long) {
        local.edit {
            it[timeKey] = (it[timeKey] ?: 0) + elapsed
            it[trimKey] = (it[trimKey] ?: 0) + trimmed
            if (show.isNotBlank()) {
                val key = longPreferencesKey("listened:$show")
                it[key] = (it[key] ?: 0) + elapsed
            }
        }
    }

    suspend fun undoAd(ms: Long) {
        if (ms > 0) local.edit { it[adsKey] = ((it[adsKey] ?: 0) - ms).coerceAtLeast(0) }
    }

    suspend fun recordAd(ms: Long) {
        if (ms > 0) local.edit { it[adsKey] = (it[adsKey] ?: 0) + ms }
    }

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
                skipBackSeconds = prefs[SKIP_BACK] ?: DEFAULT_SKIP_BACK,
                skipForwardSeconds = prefs[SKIP_FORWARD] ?: DEFAULT_SKIP_FORWARD,
                keepPlaying = prefs[KEEP_PLAYING] ?: true,
                playedNearEnd = prefs[PLAYED_NEAR_END] ?: true,
                matchCoverBrightness = prefs[MATCH_COVER_BRIGHTNESS] ?: false,
                askBeforeLinks = prefs[ASK_BEFORE_LINKS] ?: true,
                lastChecked = prefs[LAST_CHECKED],
                speechModel = prefs[SPEECH_MODEL]?.let { name -> SpeechModel.entries.firstOrNull { it.name == name } } ?: SpeechModel.Standard,
                ads = adsMode(prefs[ADS]),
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
    val skipBackSeconds: Flow<Int> = store.data.map { it[SKIP_BACK] ?: DEFAULT_SKIP_BACK }.distinctUntilChanged()
    val skipForwardSeconds: Flow<Int> = store.data.map { it[SKIP_FORWARD] ?: DEFAULT_SKIP_FORWARD }.distinctUntilChanged()

    suspend fun setSkipBackSeconds(seconds: Int) {
        store.edit { it[SKIP_BACK] = seconds }
    }

    suspend fun setSkipForwardSeconds(seconds: Int) {
        store.edit { it[SKIP_FORWARD] = seconds }
    }

    /** When an episode ends, play the next one from New. */
    val keepPlaying: Flow<Boolean> = store.data.map { it[KEEP_PLAYING] ?: true }.distinctUntilChanged()

    suspend fun setKeepPlaying(on: Boolean) {
        store.edit { it[KEEP_PLAYING] = on }
    }

    /** An episode left in its last minute counts as played. */
    val playedNearEnd: Flow<Boolean> = store.data.map { it[PLAYED_NEAR_END] ?: true }.distinctUntilChanged()

    suspend fun setPlayedNearEnd(on: Boolean) {
        store.edit { it[PLAYED_NEAR_END] = on }
    }

    /** Now Playing goes light or dark with the cover, rather than with the app. */
    val matchCoverBrightness: Flow<Boolean> = store.data.map { it[MATCH_COVER_BRIGHTNESS] ?: false }.distinctUntilChanged()

    suspend fun setMatchCoverBrightness(on: Boolean) {
        store.edit { it[MATCH_COVER_BRIGHTNESS] = on }
    }

    /** Show where a link goes, and ask, before leaving for the browser. */
    val askBeforeLinks: Flow<Boolean> = store.data.map { it[ASK_BEFORE_LINKS] ?: true }.distinctUntilChanged()

    suspend fun setAskBeforeLinks(on: Boolean) {
        store.edit { it[ASK_BEFORE_LINKS] = on }
    }

    /** When your shows were last checked for new episodes; null if never. */
    val lastChecked: Flow<Long?> = store.data.map { it[LAST_CHECKED] }.distinctUntilChanged()

    suspend fun setLastChecked(at: Long) {
        store.edit { it[LAST_CHECKED] = at }
    }

    /** The speech model for transcribing on the phone. */
    val speechModel: Flow<SpeechModel> = store.data.map { prefs ->
        prefs[SPEECH_MODEL]?.let { name -> SpeechModel.entries.firstOrNull { it.name == name } } ?: SpeechModel.Standard
    }.distinctUntilChanged()

    /** What happens at an ad break: nothing, a Skip ad button, or a skip on its own. */
    val ads: Flow<AdsMode> = store.data.map { adsMode(it[ADS]) }.distinctUntilChanged()

    suspend fun setAds(mode: AdsMode) {
        store.edit { it[ADS] = mode.name }
    }

    private fun adsMode(name: String?) = AdsMode.entries.firstOrNull { it.name == name } ?: AdsMode.Button

    suspend fun setSpeechModel(model: SpeechModel) {
        store.edit { it[SPEECH_MODEL] = model.name }
    }

    /** The episodes in the player, in order, to put back when the app starts. */
    val queue: Flow<List<Long>> = store.data
        .map { prefs -> prefs[QUEUE].orEmpty().split(',').mapNotNull { it.toLongOrNull() } }
        .distinctUntilChanged()

    suspend fun setQueue(ids: List<Long>) {
        store.edit { it[QUEUE] = ids.joinToString(",") }
    }

    /** The episode last in the player, to put back (paused) when the app starts. */
    val lastEpisodeId: Flow<Long?> = store.data.map { it[LAST_EPISODE] }.distinctUntilChanged()

    suspend fun setLastEpisodeId(id: Long?) {
        store.edit { if (id == null) it.remove(LAST_EPISODE) else it[LAST_EPISODE] = id }
    }

    companion object {
        /** The choices for each skip button. */
        val SKIP_SECONDS = listOf(5, 10, 15, 30, 45, 60)
        const val DEFAULT_SKIP_BACK = 10
        const val DEFAULT_SKIP_FORWARD = 30

        private val SKIP_BACK = intPreferencesKey("skip_back_seconds")
        private val SKIP_FORWARD = intPreferencesKey("skip_forward_seconds")
        private val SPEED = floatPreferencesKey("speed")
        private val TRIM_SILENCE = booleanPreferencesKey("trim_silence")
        private val ENHANCE_DIALOGUE = booleanPreferencesKey("enhance_dialogue")
        private val AUTO_DOWNLOAD = booleanPreferencesKey("auto_download")
        private val DOWNLOAD_WIFI_ONLY = booleanPreferencesKey("download_wifi_only")
        private val REMOVE_PLAYED_DOWNLOADS = booleanPreferencesKey("remove_played_downloads")
        private val KEEP_PLAYING = booleanPreferencesKey("keep_playing")
        private val PLAYED_NEAR_END = booleanPreferencesKey("played_near_end")
        private val MATCH_COVER_BRIGHTNESS = booleanPreferencesKey("match_cover_brightness")
        private val ASK_BEFORE_LINKS = booleanPreferencesKey("ask_before_links")
        private val LAST_CHECKED = longPreferencesKey("last_checked")
        private val QUEUE = stringPreferencesKey("queue")
        private val LAST_EPISODE = longPreferencesKey("last_episode")
        private val THEME = stringPreferencesKey("theme")
        private val SPEECH_MODEL = stringPreferencesKey("speech_model")
        private val ADS = stringPreferencesKey("ads")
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
    val playedNearEnd: Boolean,
    val matchCoverBrightness: Boolean,
    val askBeforeLinks: Boolean,
    val lastChecked: Long?,
    val speechModel: SpeechModel,
    val ads: AdsMode,
    val enhanceDialogue: Boolean = false,
    val autoDownload: Boolean = false,
    val downloadOnWifiOnly: Boolean = true,
    val removePlayedDownloads: Boolean = true,
)

/** What happens at an ad break. */
enum class AdsMode { Off, Button, Auto }
