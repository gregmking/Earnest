package com.gregmking.earnest.data.feed

import org.junit.Assert.assertEquals
import org.junit.Test

class ChaptersJsonTest {
    @Test fun readsNavigableChapters() {
        val chapters = ChaptersJson.parse(
            """
            {"version":"1.2.0","chapters":[
              {"startTime":754.5,"title":"The roads","url":"https://example.com"},
              {"startTime":0,"title":"Intro","img":"https://example.com/a.jpg"},
              {"startTime":120,"title":"Art only","toc":false},
              {"startTime":300}
            ]}
            """.trimIndent(),
        )
        assertEquals(listOf("Intro", "The roads"), chapters.map { it.title })
        assertEquals(754_500L, chapters[1].startMs)
        assertEquals("https://example.com/a.jpg", chapters[0].imageUrl)
    }
}
