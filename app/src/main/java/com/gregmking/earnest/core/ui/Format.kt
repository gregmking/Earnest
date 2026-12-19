package com.gregmking.earnest.core.ui

import android.text.format.DateUtils
import androidx.annotation.PluralsRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.gregmking.earnest.R
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A whole number in the user's format: "1,204". */
fun formatNumber(n: Int): String = NumberFormat.getIntegerInstance().format(n)

/** "1 show", "1,204 episodes", from a plurals resource that takes the formatted number. */
@Composable
fun count(@PluralsRes id: Int, n: Int): String = pluralStringResource(id, n, formatNumber(n))

/** A position or length on the clock: "3:48", "1:02:15". */
fun clockTime(ms: Long): String {
    val total = (ms + 500) / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Total running time: "44 min", "1 hr 32 min", "2 hr". */
@Composable
fun runningTime(ms: Long): String {
    val minutes = ((ms + 30_000) / 60_000).coerceAtLeast(1).toInt()
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> stringResource(R.string.running_time_minutes, m)
        m == 0 -> stringResource(R.string.running_time_hours, h)
        else -> stringResource(R.string.running_time_hours_minutes, h, m)
    }
}

/** A publish date: "Today", "Yesterday", "Dec 10", or "Dec 4, 2025" for other years. */
@Composable
fun publishDate(ms: Long): String {
    if (ms <= 0L) return ""
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val today = LocalDate.now(zone)
    val context = LocalContext.current
    return when (day) {
        today -> stringResource(R.string.today)
        today.minusDays(1) -> stringResource(R.string.yesterday)
        else -> {
            val year = if (day.year == today.year) DateUtils.FORMAT_NO_YEAR else DateUtils.FORMAT_SHOW_YEAR
            DateUtils.formatDateTime(context, ms, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or year)
        }
    }
}

/** How long ago something happened: "just now", "12 minutes ago", "yesterday". */
@Composable
fun timeAgo(ms: Long): String {
    val now = System.currentTimeMillis()
    return if (now - ms < DateUtils.MINUTE_IN_MILLIS) stringResource(R.string.just_now)
    else DateUtils.getRelativeTimeSpanString(ms, now, DateUtils.MINUTE_IN_MILLIS).toString().lowercase()
}

/** Which part of a dated list an episode falls in. */
enum class DateGroup { Today, Yesterday, ThisWeek, Earlier }

fun dateGroup(ms: Long, now: Long = System.currentTimeMillis()): DateGroup {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return when {
        !day.isBefore(today) -> DateGroup.Today
        day == today.minusDays(1) -> DateGroup.Yesterday
        day.isAfter(today.minusDays(7)) -> DateGroup.ThisWeek
        else -> DateGroup.Earlier
    }
}

@Composable
fun DateGroup.label(): String = stringResource(
    when (this) {
        DateGroup.Today -> R.string.today
        DateGroup.Yesterday -> R.string.yesterday
        DateGroup.ThisWeek -> R.string.this_week
        DateGroup.Earlier -> R.string.earlier
    },
)
