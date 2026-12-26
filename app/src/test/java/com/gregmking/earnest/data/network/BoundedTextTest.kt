package com.gregmking.earnest.data.network

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoundedTextTest {
    @Test fun `limit counts encoded bytes not characters and accepts the exact boundary`() = runBlocking {
        val value = "café"
        assertEquals(value, value.toResponseBody("text/plain; charset=utf-8".toMediaType()).use { it.boundedString(5) })
        assertNull(value.toResponseBody("text/plain; charset=utf-8".toMediaType()).use { it.boundedString(4) })
    }

    @Test fun `normal response body BOM and charset decoding are preserved`() = runBlocking {
        val value = "café"
        val bytes = byteArrayOf(0xff.toByte(), 0xfe.toByte()) + value.toByteArray(Charsets.UTF_16LE)
        val body = bytes.toResponseBody("text/plain; charset=utf-8".toMediaType())
        assertEquals(value, body.use { it.boundedString(bytes.size) })
    }
}
