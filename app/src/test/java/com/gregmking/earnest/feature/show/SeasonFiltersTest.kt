package com.gregmking.earnest.feature.show

import org.junit.Assert.assertEquals
import org.junit.Test

class SeasonFiltersTest {
    @Test fun `no filters when a season would show the same as All seasons`() {
        assertEquals(emptyList<Int>(), seasonFilters(emptyList()))
        assertEquals(emptyList<Int>(), seasonFilters(listOf(null, null)))
        assertEquals(emptyList<Int>(), seasonFilters(listOf(1, 1, 1)))
    }

    @Test fun `filters when picking a season narrows the list`() {
        assertEquals(listOf(1, 2), seasonFilters(listOf(2, 1, 2, 1)))
        // One season plus bonus episodes outside it: Season 1 leaves the bonuses out.
        assertEquals(listOf(1), seasonFilters(listOf(1, null, 1)))
    }
}
