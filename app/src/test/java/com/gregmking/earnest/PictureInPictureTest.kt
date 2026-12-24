package com.gregmking.earnest

import android.app.Activity
import android.app.Application
import android.app.PictureInPictureParams
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Now Playing clears the picture-in-picture options as its window closes, when Android may no longer know that window. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PictureInPictureTest {
    class Window : Activity() {
        var calls = 0
        var gone = false

        override fun setPictureInPictureParams(params: PictureInPictureParams) {
            calls++
            if (gone) throw IllegalStateException("setPictureInPictureParams: Can't find activity for token")
        }
    }

    private val params = PictureInPictureParams.Builder().build()

    @Test fun `an open window gets the options`() {
        val window = Robolectric.buildActivity(Window::class.java).setup().get()
        window.setPipParamsIfOpen(params)
        assertEquals(1, window.calls)
    }

    @Test fun `a window Android has already dropped doesn't crash the app`() {
        val window = Robolectric.buildActivity(Window::class.java).setup().get()
        window.gone = true
        window.setPipParamsIfOpen(params)
        assertEquals(1, window.calls)
    }

    @Test fun `a closing window is left alone`() {
        val window = Robolectric.buildActivity(Window::class.java).setup().get()
        window.gone = true
        window.finish()
        window.setPipParamsIfOpen(params)
        assertEquals(0, window.calls)
    }
}
