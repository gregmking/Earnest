package com.gregmking.earnest.feature.transcript

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.gregmking.earnest.core.design.EarnestTheme
import com.gregmking.earnest.transcription.TranscriptionStatus
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w412dp-h915dp-420dpi")
class TranscriptFailedTest {
    @get:Rule val rule = createComposeRule()

    @Test fun `when the show's transcript and the phone's both fail, both say so`() {
        rule.setContent {
            EarnestTheme {
                TranscriptView(
                    TranscriptState.Failed(modelDownloadBytes = null, lastRun = TranscriptionStatus.Failed(network = false)),
                    positionMs = null, onSeek = {}, onRetry = {}, onTranscribe = {}, onStop = {},
                )
            }
        }
        rule.onNodeWithText("Couldn't read the transcript").assertIsDisplayed()
        rule.onNodeWithText("Couldn't transcribe this episode").assertIsDisplayed()
    }
}
