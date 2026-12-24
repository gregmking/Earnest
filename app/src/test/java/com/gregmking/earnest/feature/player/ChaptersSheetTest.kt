package com.gregmking.earnest.feature.player

import android.app.Application
import android.graphics.Insets
import android.view.WindowInsets
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.gregmking.earnest.core.design.EarnestTheme
import com.gregmking.earnest.data.db.ChapterEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** The chapters list while an episode plays, on a phone with a status bar and a gesture bar. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h918dp-420dpi")
class ChaptersSheetTest {
    @get:Rule val rule = createComposeRule()

    @Test fun `a short list`() = reachesTheEnd(chapters = 6)

    // These lists fit the screen, but not once they're kept clear of the status bar.
    @Test fun `a list almost as tall as the screen`() = reachesTheEnd(chapters = 13, statusBar = 67, gestureBar = 36)
    @Test fun `a list a little too tall for the screen`() = reachesTheEnd(chapters = 13, statusBar = 60, gestureBar = 40)
    @Test fun `a list just reaching the status bar`() = reachesTheEnd(chapters = 13, statusBar = 60, gestureBar = 24)

    @Test fun `a long list`() = reachesTheEnd(chapters = 30)

    /** Dragged all the way up, the last chapter shows in full, and tapping a chapter plays it. */
    private fun reachesTheEnd(chapters: Int, statusBar: Int = 52, gestureBar: Int = 24) {
        val list = List(chapters) { ChapterEntity(1, it * 60_000L, "Chapter ${it + 1}", null, null) }
        var position by mutableLongStateOf(330_000L)
        val tapped = mutableListOf<String>()
        // The moving bars never let the screen go idle, so time is moved by hand.
        rule.mainClock.autoAdvance = false
        rule.setContent {
            EarnestTheme { ChaptersSheet(list, position, 6_000_000, playing = true, onChapter = { tapped += it.title }, onDismiss = {}) }
        }
        fun play(ms: Int) = repeat(ms / 500) { rule.mainClock.advanceTimeBy(500); position += 500 }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            val density = 2.625f
            ShadowDialog.getLatestDialog().window!!.decorView.dispatchApplyWindowInsets(
                WindowInsets.Builder()
                    .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, (statusBar * density).toInt(), 0, 0))
                    .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, (gestureBar * density).toInt()))
                    .build(),
            )
        }
        play(1_500)
        repeat(8) {
            rule.onNode(hasScrollAction()).performTouchInput {
                val from = Offset(centerX, minOf(height * 0.4f, 900f))
                swipe(from, from.copy(y = 50f), 300)
            }
            play(1_500)
        }
        // The visible part of the row: its full height, above the gesture bar and below the status bar.
        val last = rule.onNodeWithText("Chapter $chapters").assertHeightIsAtLeast(56.dp).getBoundsInRoot()
        assertTrue("the last chapter is cut off: $last", last.height >= 55.dp && last.bottom <= (918 - gestureBar + 1).dp)
        assertTrue(rule.onNodeWithText("Chapters").getBoundsInRoot().top >= statusBar.dp)
        rule.onNodeWithText("Chapter ${chapters - 1}").performClick()
        play(500)
        assertEquals(listOf("Chapter ${chapters - 1}"), tapped)
    }
}
