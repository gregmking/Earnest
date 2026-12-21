package com.gregmking.earnest.feature.stats

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gregmking.earnest.data.ListeningStats
import com.gregmking.earnest.data.ListeningSummary
import com.gregmking.earnest.data.StatsPeriod
import com.gregmking.earnest.data.StatsRange
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.WeekFields
import java.util.Locale
import javax.inject.Inject

/**
 * The years with a recap, newest first: every year with a listen, the current one only from
 * December, once most of it has been heard.
 */
internal fun recapYears(firstPlay: Long?, today: LocalDate, zone: ZoneId): List<Int> {
    if (firstPlay == null) return emptyList()
    val first = Instant.ofEpochMilli(firstPlay).atZone(zone).year
    val last = if (today.month == Month.DECEMBER) today.year else today.year - 1
    return (last downTo first).toList()
}

/** Today's local date, ticking over at midnight so a recap appears without restarting the app. */
private fun todayFlow(): Flow<LocalDate> = flow {
    while (true) {
        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)
        emit(now.toLocalDate())
        val tomorrow = now.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        delay((tomorrow - now.toInstant().toEpochMilli()).coerceAtLeast(1_000L))
    }
}.distinctUntilChanged()

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class StatsViewModel @Inject constructor(
    private val stats: ListeningStats,
    private val saved: SavedStateHandle,
) : ViewModel() {
    val period: StateFlow<StatsPeriod> = saved.getStateFlow(PERIOD, StatsPeriod.Week)

    fun select(period: StatsPeriod) { saved[PERIOD] = period }

    /** The selected period's stats; keeps showing the last while the next loads. Null at first. */
    val summary: StateFlow<ListeningSummary?> = combine(period, stats.changes) { p, _ -> p }
        .mapLatest { p ->
            val zone = ZoneId.systemDefault()
            stats.summary(StatsRange.of(p, ZonedDateTime.now(zone), WeekFields.of(Locale.getDefault()).firstDayOfWeek), zone)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val recapYears: StateFlow<List<Int>> = combine(stats.firstPlay, todayFlow()) { first, today ->
        recapYears(first, today, ZoneId.systemDefault())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private companion object {
        const val PERIOD = "period"
    }
}

/** History › Your listening: minutes this week, or that the year's recap is out. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ListeningRowViewModel @Inject constructor(stats: ListeningStats) : ViewModel() {
    sealed interface Line {
        data class Minutes(val minutes: Long) : Line
        data class RecapReady(val year: Int) : Line
        data object Nothing : Line
    }

    val line: StateFlow<Line?> = combine(stats.changes, stats.firstPlay, todayFlow()) { _, first, today -> first to today }
        .mapLatest { (first, today) ->
            val zone = ZoneId.systemDefault()
            val years = recapYears(first, today, zone)
            when {
                first == null -> Line.Nothing
                years.isNotEmpty() && (today.month == Month.DECEMBER || today.dayOfYear <= 7) -> Line.RecapReady(years.first())
                else -> {
                    val range = StatsRange.of(StatsPeriod.Week, ZonedDateTime.now(zone), WeekFields.of(Locale.getDefault()).firstDayOfWeek)
                    Line.Minutes(stats.minutes(range))
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = RecapViewModel.Factory::class)
class RecapViewModel @AssistedInject constructor(
    @Assisted val year: Int,
    stats: ListeningStats,
) : ViewModel() {
    val summary: StateFlow<ListeningSummary?> = stats.changes
        .mapLatest {
            val zone = ZoneId.systemDefault()
            stats.summary(StatsRange.year(year, zone), zone)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    @AssistedFactory
    interface Factory {
        fun create(year: Int): RecapViewModel
    }
}
