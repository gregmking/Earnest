package com.gregmking.earnest.data.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesChaptersTest {
    @Test fun `reads a list of times and titles`() {
        val notes = """
            <p>This week we talk about boats.</p>
            <ul><li>(00:00) Intro</li><li>(04:12) – The harbor</li><li>[1:02:03] Listener mail</li></ul>
        """.trimIndent()
        val chapters = NotesChapters.parse(notes, durationMs = 4_000_000)
        assertEquals(listOf(0L, 252_000L, 3_723_000L), chapters.map { it.startMs })
        assertEquals(listOf("Intro", "The harbor", "Listener mail"), chapters.map { it.title })
    }

    @Test fun `reads times at the end of a line`() {
        val notes = "Intro - 0:00<br>Interview: 12:30<br>Wrap up (55:10)"
        assertEquals(listOf("Intro", "Interview", "Wrap up"), NotesChapters.parse(notes).map { it.title })
    }

    @Test fun `reads dashes and quotes written as codes`() {
        val notes = "(00:00) &#8211; Introduction<br>(02:26) &#x2013; Tom &amp; Ann&#8217;s boat<br>(10:35) &ndash; The harbor"
        assertEquals(listOf("Introduction", "Tom & Ann’s boat", "The harbor"), NotesChapters.parse(notes).map { it.title })
    }

    @Test fun `starts the first chapter at the start`() {
        val notes = "0:45 Cold open\n10:00 News\n20:00 Deep dive"
        assertEquals(0L, NotesChapters.parse(notes).first().startMs)
    }

    @Test fun `ignores a time or two in the text`() {
        assertTrue(NotesChapters.parse("At 12:30 she arrives.<br>At 40:00 he leaves.").isEmpty())
    }

    @Test fun `ignores times out of order or past the end`() {
        val notes = "0:00 Intro\n30:00 Middle\n10:00 Back again\n20:00 More\n99:00 Too late"
        assertTrue(NotesChapters.parse(notes, durationMs = 3_000_000).isEmpty())
    }
}
