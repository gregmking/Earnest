package com.gregmking.earnest.feature.episode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimestampsTest {
    private fun times(text: String, durationMs: Long? = null) = timestamps(text, durationMs).map { text.substring(it.start, it.end) to it.ms }

    @Test fun `finds minutes and hours, in brackets or not`() = assertEquals(
        listOf("0:00" to 0L, "18:40" to 1_120_000L, "1:02:15" to 3_735_000L, "75:30" to 4_530_000L),
        times("0:00 Cold open\n(18:40) The storm\n1:02:15 - Letters\n75:30 Afterword"),
    )

    @Test fun `leaves times of day, ratios and other numbers alone`() =
        assertTrue(times("Live at 10:30 am and 7:15pm, 9:05 p.m. In 16:9, build 1.2:30, 4:75, 1:72:10, 12:34:56:78").isEmpty())

    @Test fun `leaves times past the end alone`() = assertEquals(listOf("4:12" to 252_000L), times("4:12 and 59:00", 3_000_000))
}
