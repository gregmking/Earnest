package com.gregmking.earnest.data.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChaptersJsonTest {
    @Test fun readsNavigableChaptersAndArtworkOnlyMarkers() {
        val chapters = ChaptersJson.parse(
            """
            {"version":"1.2.0","chapters":[
              {"startTime":754.5,"title":"The roads","url":"https://example.com"},
              {"startTime":0,"title":"Intro","img":"https://example.com/a.jpg"},
              {"startTime":120,"title":"Hidden no art","toc":false},
              {"startTime":240,"img":"https://example.com/b.jpg","toc":false},
              {"startTime":300}
            ]}
            """.trimIndent(),
        )
        assertEquals(3, chapters.size)
        assertEquals("Intro", chapters[0].title)
        assertEquals("https://example.com/a.jpg", chapters[0].imageUrl)
        assertTrue(chapters[0].toc)

        // toc = false with artwork is kept for Now Playing cover transitions, hidden from chapter list.
        assertEquals(240_000L, chapters[1].startMs)
        assertEquals("https://example.com/b.jpg", chapters[1].imageUrl)
        assertFalse(chapters[1].toc)

        assertEquals("The roads", chapters[2].title)
        assertEquals(754_500L, chapters[2].startMs)
        assertTrue(chapters[2].toc)
    }
}
