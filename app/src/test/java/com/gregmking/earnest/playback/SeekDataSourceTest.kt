package com.gregmking.earnest.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class SeekDataSourceTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val redirects = AtomicInteger()
    private val source = SeekDataSource(OkHttpDataSource.Factory(OkHttpClient()).createDataSource())
    @Volatile private var expired = false

    @Before fun start() {
        server.createContext("/episode") { exchange ->
            exchange.responseHeaders.add("Location", "/media/" + redirects.incrementAndGet())
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.createContext("/media/") { exchange ->
            if (expired && exchange.requestURI.path == "/media/1") {
                exchange.sendResponseHeaders(403, -1)
                exchange.close()
            } else {
                val seek = exchange.requestHeaders.getFirst("Range") == "bytes=2-"
                val data = (if (seek) "cd" else "abcd").toByteArray()
                if (seek) exchange.responseHeaders.add("Content-Range", "bytes 2-3/4")
                exchange.sendResponseHeaders(if (seek) 206 else 200, data.size.toLong())
                exchange.responseBody.use { it.write(data) }
            }
        }
        server.start()
    }

    @After fun stop() = server.stop(0)

    private fun read(position: Long): Char {
        val headers = mutableMapOf("Icy-MetaData" to "1")
        if (position > 0) headers["If-Range"] = "\"episode\""
        val spec = DataSpec.Builder().setUri("http://127.0.0.1:${server.address.port}/episode")
            .setHttpRequestHeaders(headers).setPosition(position).build()
        try {
            source.open(spec)
            val byte = ByteArray(1)
            assertEquals(1, source.read(byte, 0, 1))
            return byte[0].toInt().toChar()
        } finally {
            source.close()
        }
    }

    @Test fun `resume skips the second redirect but starting over resolves again`() {
        assertEquals('a', read(0))
        assertEquals('c', read(2))
        assertEquals(1, redirects.get())
        assertEquals('a', read(0))
        assertEquals(2, redirects.get())
    }

    @Test fun `expired address falls back to the publisher`() {
        read(0)
        expired = true
        assertEquals('c', read(2))
        assertEquals(2, redirects.get())
    }
}
