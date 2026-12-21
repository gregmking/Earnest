package com.gregmking.earnest.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.navigation3.runtime.NavKey
import com.gregmking.earnest.R
import com.gregmking.earnest.core.ui.AppIcons
import kotlinx.serialization.Serializable

sealed interface Route : NavKey

@Serializable data object NewRoute : Route
@Serializable data object ShowsRoute : Route
@Serializable data object HistoryRoute : Route
@Serializable data object SavedRoute : Route
@Serializable data object DownloadsRoute : Route
@Serializable data object StatsRoute : Route
@Serializable data class RecapRoute(val year: Int) : Route
@Serializable data object SettingsRoute : Route
@Serializable data object LicensesRoute : Route
@Serializable data class ShowRoute(val showId: Long) : Route
@Serializable data class EpisodeRoute(val episodeId: Long) : Route
@Serializable data class TranscriptRoute(val episodeId: Long, val title: String) : Route

/** The bottom-nav tabs, in order. New is where the app opens. */
enum class Tab(
    val route: Route,
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    @DrawableRes val selectedIcon: Int,
) {
    New(NewRoute, R.string.tab_new, AppIcons.Inbox, AppIcons.InboxFilled),
    Shows(ShowsRoute, R.string.tab_shows, AppIcons.GridView, AppIcons.GridViewFilled),
    History(HistoryRoute, R.string.tab_history, AppIcons.History, AppIcons.HistoryFilled),
}
