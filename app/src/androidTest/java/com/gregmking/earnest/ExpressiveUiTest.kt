package com.gregmking.earnest

import com.gregmking.earnest.feature.player.SleepTimerSheet
import com.gregmking.earnest.playback.SleepTimer
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.AccessibilityManager
import com.gregmking.earnest.feature.player.rememberControlTimeout
import com.gregmking.earnest.navigation.showAlongsideLibrary
import com.gregmking.earnest.feature.home.ActiveDownloadItem
import com.gregmking.earnest.feature.home.DownloadingRow
import com.gregmking.earnest.data.downloads.DownloadTask
import com.gregmking.earnest.data.downloads.DownloadStatus
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.gregmking.earnest.core.design.EarnestTheme
import com.gregmking.earnest.core.design.ThemeMode
import com.gregmking.earnest.core.ui.ConnectedButton
import com.gregmking.earnest.core.ui.ConnectedButtons
import com.gregmking.earnest.data.db.*
import com.gregmking.earnest.data.network.LoginRequired
import com.gregmking.earnest.data.network.ProtectionSpace
import com.gregmking.earnest.data.transcript.StoredTranscript
import com.gregmking.earnest.feature.search.FeedLoginDialog
import com.gregmking.earnest.feature.show.ShowPreferences
import com.gregmking.earnest.feature.transcript.TranscriptState
import com.gregmking.earnest.feature.transcript.TranscriptView
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Synthetic fixtures only. Do not modify the device font, accessibility or network settings. */
class ExpressiveUiTest {
    @get:Rule val rule = createComposeRule()

    @Test fun extendedTimeoutKeepsVideoControlsAvailable() {
        var hidden = false
        val accessibility = object : AccessibilityManager {
            override fun calculateRecommendedTimeoutMillis(originalTimeoutMillis: Long, containsIcons: Boolean,
                containsText: Boolean, containsControls: Boolean): Long = if (containsControls) 10000L else originalTimeoutMillis
        }
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalAccessibilityManager provides accessibility) {
                Box(rememberControlTimeout(3000L, true) { hidden = true })
            }
        }
        rule.mainClock.advanceTimeBy(4000)
        rule.runOnIdle { assertFalse(hidden) }
        rule.mainClock.advanceTimeBy(7000)
        rule.runOnIdle { assertTrue(hidden) }
    }

    @Test fun splitLayoutRequiresRoomAndNoSeparatingHinge() {
        for (width in listOf(320, 412, 600, 840)) {
            assertEquals(width == 840, showAlongsideLibrary(width.dp, 700.dp, false))
        }
        assertFalse(showAlongsideLibrary(840.dp, 700.dp, true))
        assertFalse(showAlongsideLibrary(840.dp, 380.dp, false))
    }

    @Test fun largeTextRtlActionsRemainReachable() {
        var tapped = false
        rule.setContent {
            EarnestTheme(ThemeMode.Light) {
                CompositionLocalProvider(
                    LocalDensity provides Density(LocalDensity.current.density, 2f),
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                ) {
                    Surface(Modifier.width(320.dp).statusBarsPadding()) {
                        ConnectedButtons(
                            ConnectedButton(R.drawable.ic_play_arrow_fill, "Play next episode") {},
                            ConnectedButton(R.drawable.ic_check, "Mark episode played") { tapped = true },
                        )
                    }
                }
            }
        }
        rule.enableAccessibilityChecks()
        rule.onNodeWithText("Mark episode played").assertIsDisplayed().performClick()
        rule.runOnIdle { assertTrue(tapped) }
    }

    @Test fun showPreferencesKeepIndependentValues() {
        val show = ShowEntity(id = 1, feedUrl = "https://example.org", title = "Sample", author = null,
            description = null, imageUrl = null, link = null, categories = "", followed = true, followedAt = 1L,
            etag = null, lastModified = null, refreshedAt = 1L, speedOverride = 3f, introSeconds = 120)
        rule.setContent {
            var current by remember { mutableStateOf(show) }
            EarnestTheme {
                ShowPreferences(current, true, {}, { current = current.copy(autoDownload = it) },
                    { current = current.copy(speedOverride = it) }, { _, _ -> }, {})
            }
        }
        rule.onNodeWithText("3×").assertIsDisplayed()
        rule.onNodeWithText("120 seconds").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Default (On)").performScrollTo().performClick()
        rule.onNode(hasText("Off") and isSelectable()).performClick()
        rule.onNodeWithText("3×").assertExists()
        rule.onNodeWithText("Default (On)").assertDoesNotExist()
    }

    @Test fun downloadFailureRetryAndCancel() {
        val ep = EpisodeEntity(showId = 1, guid = "a", title = "A long walk from the old pier to the north beach",
            description = null, publishedAt = 0, durationMs = null, audioUrl = "https://example.org/a",
            audioType = null, audioBytes = null, imageUrl = null, link = null, season = null, number = null,
            type = null, chaptersUrl = null)
        var status by mutableStateOf(DownloadStatus.WaitingForUnmetered)
        var cancelled = false
        rule.setContent {
            EarnestTheme {
                Box(Modifier.systemBarsPadding().width(320.dp)) {
                    DownloadingRow(ActiveDownloadItem(EpisodeWithShow(ep, "Harbor Radio", null),
                        DownloadTask("fixture", status, 0.5f)), 0, 1,
                        onRetry = { status = DownloadStatus.Running }, onCancel = { cancelled = true })
                }
            }
        }
        rule.onNodeWithText("Waiting for an unmetered connection").assertIsDisplayed()
        rule.runOnIdle { status = DownloadStatus.Failed }
        rule.onNodeWithText("Try again").performClick()
        rule.onNodeWithContentDescription("Cancel download").performClick()
        rule.runOnIdle { assertTrue(cancelled) }
    }

    @Test fun screenshotReturnsToLightPaletteAfterThemeChange() {
        var mode by mutableStateOf(ThemeMode.Light)
        rule.setContent {
            EarnestTheme(mode) {
                Box(Modifier.systemBarsPadding()) {
                    Surface(Modifier.width(320.dp).testTag("sample")) {
                        ConnectedButtons(ConnectedButton(R.drawable.ic_play_arrow_fill, "Play") {}, null)
                    }
                }
            }
        }
        fun capture() = rule.onNodeWithTag("sample").captureToImage().asAndroidBitmap()
        val light = capture()
        rule.runOnIdle { mode = ThemeMode.Dark }
        assertFalse(light.sameAs(capture()))
        rule.runOnIdle { mode = ThemeMode.Light }
        assertTrue(light.sameAs(capture()))
    }

    @Test fun usernameValidationAndPasswordIme() {
        val request = LoginRequired(ProtectionSpace("https://example.org", "Test", true), false)
        var submitted = false
        rule.setContent { EarnestTheme { FeedLoginDialog(request, {}) { submitted = true } } }
        val fields = rule.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("bad:name")
        rule.onNodeWithText("Sign in").assertIsNotEnabled()
        fields[0].performTextReplacement("reader")
        fields[0].performImeAction()
        fields[1].assertIsFocused().performTextInput("synthetic")
        fields[1].performImeAction()
        rule.runOnIdle { assertTrue(submitted) }
    }

    @Test fun timerAnnouncementChangesOnlyWhenDeadlineMoves() {
        var deadline by mutableLongStateOf(System.currentTimeMillis() + 600000L)
        rule.setContent { EarnestTheme { SleepTimerSheet(SleepTimer(endsAt = deadline), true, {}, {}) } }
        fun announcement() = rule.onNode(hasContentDescription("Stops at", substring = true))
            .fetchSemanticsNode().config[SemanticsProperties.ContentDescription]
        val initial = announcement()
        rule.mainClock.advanceTimeBy(2000)
        assertEquals(initial, announcement())
        rule.runOnIdle { deadline += 300000L }
        assertNotEquals(initial, announcement())
    }

    @Test fun clearingSearchReturnsToReadingPosition() {
        val lines = List(60) { i -> TranscriptLineEntity(1, i, i * 5000L, null, null, "Section $i") }
        val state = TranscriptState.Ready(StoredTranscript(TranscriptEntity(1, "show", true, createdAt = 0), lines))
        rule.setContent {
            EarnestTheme {
                Surface(Modifier.fillMaxSize().systemBarsPadding()) {
                    TranscriptView(state, { 0L }, {}, {}, {}, {})
                }
            }
        }
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(30)
        rule.onNodeWithText("Section 30").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performTextInput("Section 55")
        rule.onNode(hasText("Section 55") and !hasSetTextAction()).assertIsDisplayed()
        rule.onNodeWithContentDescription("Clear").performClick()
        rule.onNodeWithText("Section 30").assertIsDisplayed()
        rule.onNodeWithText("Current line").performClick()
        rule.onNodeWithText("Section 0").assertIsDisplayed()
    }

    @Test fun transcriptSearchClearAndQuote() {
        val lines = listOf("Harbor lights", "Docking at dawn").mapIndexed { i, text ->
            TranscriptLineEntity(1, i, i * 5000L, null, null, text)
        }
        val state = TranscriptState.Ready(StoredTranscript(TranscriptEntity(1, "show", true, createdAt = 0), lines))
        rule.setContent {
            EarnestTheme(ThemeMode.Dark) {
                Surface(Modifier.fillMaxSize().systemBarsPadding()) {
                    TranscriptView(state, { 0L }, {}, {}, {}, {})
                }
            }
        }
        rule.onNode(hasSetTextAction()).performTextInput("dawn")
        rule.onNodeWithText("Harbor lights").assertDoesNotExist()
        rule.onNodeWithContentDescription("Clear").performClick()
        rule.onNodeWithText("Harbor lights").assertIsDisplayed()
        rule.onNodeWithText("Share quote").performClick()
        rule.onNodeWithText("Copy quote").assertIsDisplayed()
    }
}
