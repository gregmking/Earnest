package com.gregmking.earnest.navigation

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PlayerSheetTest {
    @get:Rule val rule = createComposeRule()

    private var open by mutableStateOf(true)
    private var scrub: (Boolean) -> Unit = {}

    private fun show() = rule.setContent {
        PlayerSheet(open = open, onClose = { open = false }) { modifier, onScrubbing ->
            scrub = onScrubbing
            Box(modifier.fillMaxSize().testTag("sheet"))
        }
    }

    /** Drags down [fraction] of the sheet, slowly enough not to be a flick. */
    private fun dragDown(fraction: Float) = rule.onNodeWithTag("sheet").performTouchInput {
        down(center)
        repeat(20) { moveBy(Offset(0f, height * fraction / 20), delayMillis = 40) }
        // Held still before letting go, so there's no speed left.
        repeat(5) { moveBy(Offset.Zero, delayMillis = 40) }
        up()
    }

    @Test fun `a long swipe down closes it`() {
        show()
        dragDown(0.4f)
        rule.waitForIdle()
        assertFalse(open)
        rule.onNodeWithTag("sheet").assertDoesNotExist()
    }

    @Test fun `a quick flick closes it`() {
        show()
        rule.onNodeWithTag("sheet").performTouchInput {
            down(center)
            repeat(4) { moveBy(Offset(0f, height * 0.03f), delayMillis = 10) }
            up()
        }
        rule.waitForIdle()
        assertFalse(open)
    }

    @Test fun `a short swipe settles back`() {
        show()
        dragDown(0.1f)
        rule.waitForIdle()
        assertTrue(open)
        assertEquals(0.dp, rule.onNodeWithTag("sheet").getUnclippedBoundsInRoot().top)
    }

    @Test fun `it stays put while the seek bar is in use`() {
        show()
        rule.runOnIdle { scrub(true) }
        dragDown(0.4f)
        rule.waitForIdle()
        assertTrue(open)
    }

    @Test fun `it opens again after a swipe closed it`() {
        show()
        dragDown(0.4f)
        rule.runOnIdle { open = true }
        rule.onNodeWithTag("sheet").assertIsDisplayed()
        assertEquals(0.dp, rule.onNodeWithTag("sheet").getUnclippedBoundsInRoot().top)
    }
}
