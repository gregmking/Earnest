package com.gregmking.earnest.playback.widget

import android.app.Application
import android.content.Context
import android.graphics.Color
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.R
import com.gregmking.earnest.core.design.CoverColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every size of the widget, with and without an episode, as a launcher would draw it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w412dp-h892dp-320dpi")
class EarnestWidgetTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val state = WidgetState("A natural history of the tide clock", "Field Notes", "https://example.com/a.jpg", playing = true, skipBack = 15, skipForward = 45)

    private fun look(): Look {
        val art = createBitmap(64, 64).apply { eraseColor(Color.rgb(30, 110, 130)) }
        val seed = CoverColors.seed(art)!!
        return Look(art, CoverColors.scheme(seed, false), CoverColors.scheme(seed, true))
    }

    private fun draw(size: WidgetSize, state: WidgetState, look: Look?): View {
        val view = EarnestWidget.layout(context, size, state, look).apply(ContextThemeWrapper(context, android.R.style.Theme_DeviceDefault), FrameLayout(context))
        val w = (maxOf(size.minWidth, 120f) * 2).toInt()
        val h = (size.minHeight * 2).toInt()
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h)
        return view
    }

    private fun View.text(id: Int) = findViewById<TextView>(id).text.toString()

    @Test fun `visible controls are at least 48 dp even at minimum widget size`() {
        for (size in WidgetSize.entries) {
            val root = draw(size, state, look())
            for (id in listOf(R.id.widget_play_pause, R.id.widget_back, R.id.widget_forward)) {
                val button = root.findViewById<View>(id) ?: continue
                if (button.visibility != View.VISIBLE) continue
                org.junit.Assert.assertTrue("${size.name} $id ${button.width} x ${button.height}", button.width >= 96 && button.height >= 96)
            }
        }
    }

    @Test fun `every size shows the episode and its controls`() {
        for (size in WidgetSize.entries) {
            val view = draw(size, state, look())
            assertEquals(size.name, state.title, view.text(R.id.widget_title))
            assertEquals(size.name, "Field Notes", view.text(R.id.widget_subtitle))
            assertEquals(size.name, "Pause", view.findViewById<View>(R.id.widget_play_pause).contentDescription)
            assertEquals(size.name, View.VISIBLE, view.findViewById<View>(R.id.widget_art).visibility)
            view.findViewById<View>(R.id.widget_forward)?.let { assertEquals("Skip forward 45 seconds", it.contentDescription) }
            view.findViewById<View>(R.id.widget_back)?.let { assertEquals("Skip back 15 seconds", it.contentDescription) }
        }
    }

    @Test fun `with nothing to resume it offers New, and there's nothing to skip in`() {
        for (size in WidgetSize.entries) {
            val view = draw(size, WidgetState(null, null, null, playing = false), null)
            assertEquals(size.name, "Earnest", view.text(R.id.widget_title))
            assertEquals(size.name, "Play new episodes", view.text(R.id.widget_subtitle))
            view.findViewById<View>(R.id.widget_forward)?.let { assertFalse(it.isEnabled) }
        }
    }
}
