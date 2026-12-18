package com.gregmking.earnest.core.ui

import androidx.annotation.PluralsRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.gregmking.earnest.R
import java.text.NumberFormat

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
