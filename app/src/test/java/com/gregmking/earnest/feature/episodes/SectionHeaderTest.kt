package com.gregmking.earnest.feature.episodes

import android.app.Application
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class SectionHeaderTest {
    @get:Rule val rule = createComposeRule()

    /** The episode page does this with its show notes, and it used to crash. */
    @Test fun `a heading can share its name with the row under it`() {
        rule.setContent {
            LazyColumn {
                sectionHeader("notes") { "Show notes" }
                item(key = "notes") { Text("In this episode") }
            }
        }
        rule.onNodeWithText("Show notes").assertIsDisplayed()
        rule.onNodeWithText("In this episode").assertIsDisplayed()
    }
}
