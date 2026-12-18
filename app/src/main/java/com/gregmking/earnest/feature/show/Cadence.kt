package com.gregmking.earnest.feature.show

import androidx.annotation.StringRes
import com.gregmking.earnest.R
import java.util.concurrent.TimeUnit

/** How often a show puts out an episode. */
enum class Cadence(@param:StringRes val label: Int) {
    Daily(R.string.cadence_daily),
    SeveralAWeek(R.string.cadence_several_a_week),
    Weekly(R.string.cadence_weekly),
    EveryTwoWeeks(R.string.cadence_every_two_weeks),
    Monthly(R.string.cadence_monthly),
}

/**
 * Works out a show's cadence from when its recent episodes came out: the usual gap between them,
 * so one late or extra episode doesn't change it. Null when there are too few to tell, when they
 * keep no pattern, or when the show has gone quiet.
 */
fun cadence(publishedAt: List<Long>, now: Long = System.currentTimeMillis()): Cadence? {
    val recent = publishedAt.filter { it > 0 }.sortedDescending().take(11)
    if (recent.size < 4) return null
    val day = TimeUnit.DAYS.toMillis(1).toDouble()
    val gaps = recent.zipWithNext { later, earlier -> (later - earlier) / day }.sorted()
    val usual = gaps[gaps.size / 2]
    if ((now - recent.first()) / day > maxOf(usual * 4, 14.0)) return null
    return when {
        usual < 1.75 -> Cadence.Daily // every weekday counts too
        usual < 5 -> Cadence.SeveralAWeek
        usual in 5.0..9.0 -> Cadence.Weekly
        usual in 12.0..16.0 -> Cadence.EveryTwoWeeks
        usual in 25.0..35.0 -> Cadence.Monthly
        else -> null
    }
}
