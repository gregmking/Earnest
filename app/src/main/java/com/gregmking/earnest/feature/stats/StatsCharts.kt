package com.gregmking.earnest.feature.stats

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * A row of rounded bars, one per value, the [highlight] one in the accent color, with [labels]
 * under them: one per bar, or fewer that each start an equal run of bars. Read as a whole by
 * TalkBack, as [description].
 */
@Composable
internal fun ListenBars(
    values: List<Long>,
    highlight: Int?,
    labels: List<String>,
    description: String,
    modifier: Modifier = Modifier,
    height: Dp = 96.dp,
    accent: Color = MaterialTheme.colorScheme.primary,
    rest: Color = MaterialTheme.colorScheme.secondaryContainer,
) {
    val max = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)
    Column(modifier.semantics { contentDescription = description }) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val gap = 4.dp.toPx()
            val barWidth = ((size.width - gap * (values.size - 1)) / values.size).coerceAtLeast(1f)
            val minBar = barWidth.coerceAtMost(6.dp.toPx())
            values.forEachIndexed { i, v ->
                val h = (size.height * v / max).coerceAtLeast(minBar)
                drawRoundRect(
                    color = if (i == highlight) accent else rest,
                    topLeft = Offset(i * (barWidth + gap), size.height - h),
                    size = Size(barWidth, h),
                    cornerRadius = CornerRadius(barWidth / 2, barWidth / 2),
                )
            }
        }
        val perBar = labels.size == values.size
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            labels.forEach { label ->
                Box(Modifier.weight(1f), contentAlignment = if (perBar) Alignment.Center else Alignment.CenterStart) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/** An hour of the day as the phone shows times: "10 PM", or "22:00" in 24-hour time. */
internal fun hourLabel(context: Context, hour: Int, locale: Locale): String {
    val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else DateFormat.getBestDateTimePattern(locale, "h a")
    return LocalTime.of(hour, 0).format(DateTimeFormatter.ofPattern(pattern, locale))
}

/** Labels under the 24 hour bars: midnight, 6 AM, noon and 6 PM, each over its six hours. */
internal fun hourAxis(context: Context, locale: Locale): List<String> = List(4) { hourLabel(context, it * 6, locale) }

/** Weekday initials, Monday first, matching [com.gregmking.earnest.data.ListenPatterns.byWeekday]. */
internal fun weekdayAxis(locale: Locale): List<String> =
    DayOfWeek.entries.map { it.getDisplayName(TextStyle.NARROW, locale) }

/** Month initials, January first. */
internal fun monthAxis(locale: Locale): List<String> =
    Month.entries.map { it.getDisplayName(TextStyle.NARROW, locale) }

/** A month's full name, as it stands alone ("March"). */
internal fun monthName(month: Int, locale: Locale): String =
    Month.of(month).getDisplayName(TextStyle.FULL_STANDALONE, locale)
