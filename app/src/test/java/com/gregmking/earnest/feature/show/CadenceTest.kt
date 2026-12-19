package com.gregmking.earnest.feature.show

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CadenceTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L
    private fun every(vararg days: Int) = days.toList().runningFold(now - day) { at, gap -> at - gap * day }

    @Test fun `names the usual gap`() {
        assertEquals(Cadence.Daily, cadence(every(1, 1, 3, 1, 1, 1, 1, 3), now))
        assertEquals(Cadence.SeveralAWeek, cadence(every(3, 4, 3, 4, 3), now))
        assertEquals(Cadence.Weekly, cadence(every(7, 7, 14, 7, 6, 1), now))
        assertEquals(Cadence.EveryTwoWeeks, cadence(every(14, 14, 21, 14), now))
        assertEquals(Cadence.Monthly, cadence(every(30, 31, 28, 31), now))
    }

    @Test fun `says nothing when it can't tell`() {
        assertNull(cadence(every(7, 7), now))
        assertNull(cadence(every(60, 90, 45, 120), now))
    }

    @Test fun `says nothing once a show has gone quiet`() = assertNull(cadence(every(7, 7, 7, 7), now + 60 * day))
}
