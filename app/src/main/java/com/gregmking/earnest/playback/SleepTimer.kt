package com.gregmking.earnest.playback

import android.os.Bundle

/** The sleep timer as the service reports it: off, a time to stop at, or the end of the episode. */
data class SleepTimer(
    /** Wall-clock time playback stops, or 0. */
    val endsAt: Long = 0,
    val endOfEpisode: Boolean = false,
    val endOfChapter: Boolean = false,
) {
    val on: Boolean get() = endsAt > 0 || endOfEpisode || endOfChapter

    /** For the session's extras, which is how the app hears about it. */
    fun toBundle() = Bundle().apply {
        putBoolean("chapter", endOfChapter)
        putLong(SLEEP_AT, endsAt)
        putBoolean(SLEEP_END_OF_EPISODE, endOfEpisode)
    }

    companion object {
        private const val SLEEP_AT = "sleep_at"
        private const val SLEEP_END_OF_EPISODE = "sleep_end_of_episode"

        val OFF = SleepTimer()

        fun from(extras: Bundle) = SleepTimer(extras.getLong(SLEEP_AT), extras.getBoolean(SLEEP_END_OF_EPISODE), extras.getBoolean("chapter"))
    }
}

/** Arguments of [Commands.SET_SLEEP_TIMER]. */
internal object SleepArgs {
    const val END_OF_CHAPTER = -2
    const val EXTEND_FIVE = -5
    const val EXTEND_FIFTEEN = -15
    const val OFF = 0
    const val END_OF_EPISODE = -1
    private const val MINUTES = "minutes"

    fun bundle(minutes: Int) = Bundle().apply { putInt(MINUTES, minutes) }
    fun minutes(args: Bundle): Int = args.getInt(MINUTES, OFF)
}
