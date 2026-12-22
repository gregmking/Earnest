package com.gregmking.earnest.feature.player

import android.app.Application
import android.graphics.SurfaceTexture
import android.view.Surface
import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class VideoOutputTest {
    private class Call(val name: String, val surface: Surface, val valid: Boolean)

    private val texture = SurfaceTexture(0)

    /** A player that only notes the surfaces it's given and asked to drop, and whether each was usable then. */
    private fun player(calls: MutableList<Call>) =
        Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, args ->
            val surface = args?.firstOrNull() as Surface
            calls += Call(method.name, surface, surface.isValid)
            null
        } as Player

    @Test fun `the surface is released with its view, after the player lets go`() {
        val calls = mutableListOf<Call>()
        val output = VideoOutput().apply { player = player(calls) }
        output.onSurfaceTextureAvailable(texture, 16, 9)
        assertEquals(listOf("setVideoSurface"), calls.map { it.name })
        assertTrue(calls[0].surface.isValid)
        assertTrue(output.onSurfaceTextureDestroyed(texture))
        assertEquals(listOf("setVideoSurface", "clearVideoSurface"), calls.map { it.name })
        assertSame(calls[0].surface, calls[1].surface)
        assertTrue(calls[1].valid)
        assertFalse(calls[0].surface.isValid)
    }

    @Test fun `a new player takes over the surface`() {
        val first = mutableListOf<Call>()
        val second = mutableListOf<Call>()
        val output = VideoOutput().apply { player = player(first) }
        output.onSurfaceTextureAvailable(texture, 16, 9)
        output.player = player(second)
        assertEquals(listOf("setVideoSurface", "clearVideoSurface"), first.map { it.name })
        assertEquals(listOf("setVideoSurface"), second.map { it.name })
        assertTrue(second[0].valid)
    }
}
