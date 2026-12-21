package com.gregmking.earnest.feature.settings

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.gregmking.earnest.core.design.EarnestTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h914dp-xhdpi")
class SkipRowTest {
    @get:Rule val rule = createComposeRule()

    @Test fun `picking a length changes it`() {
        var seconds by mutableIntStateOf(30)
        rule.setContent {
            EarnestTheme { Column { SkipRow(seconds, forward = true, onChange = { seconds = it }, index = 0, count = 1) } }
        }
        rule.onNodeWithText("30 seconds").assertIsDisplayed()
        rule.onNode(isToggleable() and hasContentDescription("60 seconds")).performClick()
        rule.runOnIdle { assertEquals(60, seconds) }
        rule.onNode(isToggleable() and hasContentDescription("60 seconds")).assertIsOn()
        rule.onNodeWithText("60 seconds").assertIsDisplayed()
    }
}
