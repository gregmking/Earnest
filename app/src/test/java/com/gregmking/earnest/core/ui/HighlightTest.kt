package com.gregmking.earnest.core.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class HighlightTest {
    private fun marked(text: String, query: String) =
        highlight(text, queryWords(query), Color.Red).let { out -> out.spanStyles.map { out.text.substring(it.start, it.end) } }

    @Test fun `picks out each word, ignoring case and accents`() {
        assertEquals(listOf("History"), marked("History on Foot", "history"))
        assertEquals(listOf("Café", "cafe"), marked("Café to cafe", " CAFE "))
        assertEquals(listOf("tide", "clock"), marked("A natural history of the tide clock", "clock tide"))
    }

    @Test fun `nothing typed marks nothing`() = assertEquals(emptyList<String>(), marked("History on Foot", "  "))
}
