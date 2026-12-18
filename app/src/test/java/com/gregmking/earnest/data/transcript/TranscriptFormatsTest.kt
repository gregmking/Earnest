package com.gregmking.earnest.data.transcript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptFormatsTest {
    @Test fun `JSON words join into lines by speaker and sentence`() {
        val json = """
            {"version":"1.0.0","segments":[
              {"speaker":"Ana","startTime":0.5,"endTime":0.9,"body":"Welcome"},
              {"speaker":"Ana","startTime":0.9,"endTime":1.2,"body":"back"},
              {"speaker":"Ana","startTime":1.2,"endTime":1.4,"body":"."},
              {"speaker":"Ben","startTime":1.6,"endTime":2.0,"body":"Thanks"},
              {"speaker":"Ben","startTime":2.0,"endTime":2.4,"body":"Ana!"}
            ]}
        """.trimIndent()
        val t = TranscriptFormats.parse("application/json", json)!!
        assertTrue(t.timed)
        assertEquals(
            listOf(TranscriptLine(500, 1400, "Ana", "Welcome back."), TranscriptLine(1600, 2400, "Ben", "Thanks Ana!")),
            t.lines,
        )
    }

    @Test fun `WebVTT cues keep their voices and times`() {
        val vtt = """
            WEBVTT

            1
            00:00:01.000 --> 00:00:03.500
            <v Ana>Hello and welcome.</v>

            2
            01:00:04.000 --> 01:00:06.000
            <v Ben>Glad to be here.
        """.trimIndent()
        val lines = TranscriptFormats.parse("text/vtt", vtt)!!.lines
        assertEquals(TranscriptLine(1000, 3500, "Ana", "Hello and welcome."), lines[0])
        assertEquals(TranscriptLine(3_604_000, 3_606_000, "Ben", "Glad to be here."), lines[1])
    }

    @Test fun `SRT reads comma times and a speaker written before the words`() {
        val srt = "1\r\n00:00:02,500 --> 00:00:04,000\r\nAna: First line\r\ncontinues here\r\n\r\n2\r\n00:00:10,000 --> 00:00:11,000\r\nAnd more\r\n"
        val lines = TranscriptFormats.parse("application/x-subrip", srt)!!.lines
        assertEquals(TranscriptLine(2500, 4000, "Ana", "First line continues here"), lines[0])
        // A long pause starts a new line; the speaker carries on.
        assertEquals(TranscriptLine(10_000, 11_000, "Ana", "And more"), lines[1])
    }

    @Test fun `HTML and plain text become untimed paragraphs`() {
        val html = TranscriptFormats.parse("text/html", "<p>Ana: Hi &amp; welcome.</p><p>Second paragraph</p>")!!
        assertFalse(html.timed)
        assertEquals(listOf(TranscriptLine(null, null, "Ana", "Hi & welcome."), TranscriptLine(null, null, null, "Second paragraph")), html.lines)
        assertEquals(1, TranscriptFormats.parse("text/plain", "Just words.")!!.lines.size)
    }

    @Test fun `a wrong type is read by what the file holds`() {
        assertTrue(TranscriptFormats.parse("text/plain", "WEBVTT\n\n00:01.000 --> 00:02.000\nHi")!!.timed)
        assertNull(TranscriptFormats.parse("text/vtt", "   "))
    }

    @Test fun `timed formats rank above text`() {
        assertTrue(TranscriptFormats.rank("application/json")!! < TranscriptFormats.rank("text/html")!!)
        assertTrue(TranscriptFormats.rank("text/vtt; charset=utf-8")!! < TranscriptFormats.rank("text/plain")!!)
        assertNull(TranscriptFormats.rank("application/pdf"))
    }
}
