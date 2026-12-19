package com.gregmking.earnest.feature.episodes

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import com.gregmking.earnest.core.design.EarnestTheme
import com.gregmking.earnest.core.ui.LocalNowPlaying
import com.gregmking.earnest.core.ui.NowPlaying
import com.gregmking.earnest.core.ui.rememberMagneticStackState
import com.gregmking.earnest.data.db.EpisodeEntity
import com.gregmking.earnest.data.db.EpisodeWithShow
import com.gregmking.earnest.feature.player.LocalPlayerActions
import com.gregmking.earnest.feature.player.PlayerActions
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w412dp-h915dp-420dpi")
class EpisodeRowTest {
    @get:Rule val rule = createComposeRule()
    private val done = mutableListOf<String>()
    private val actions = PlayerActions(
        play = { id, _ -> done += "play $id" },
        togglePause = { done += "pause" },
        playNew = {},
        playNext = { done += "next $it" },
        addToUpNext = { done += "queue $it" },
        removeFromUpNext = { done += "unqueue $it" },
        setPlayed = { id, played -> done += "played $id $played" },
        openShow = { done += "show $it" },
    )

    private fun episode(id: Long, title: String, position: Long = 0, played: Boolean = false) = EpisodeWithShow(
        EpisodeEntity(
            id = id, showId = 7, guid = "g$id", title = title, description = null, publishedAt = 1_700_000_000_000,
            durationMs = 3_600_000, audioUrl = "https://example.com/$id.mp3", audioType = null, audioBytes = null, imageUrl = null,
            link = null, season = null, number = null, type = null, chaptersUrl = null, positionMs = position, played = played,
        ),
        "Paper Trail", null,
    )

    private fun show(
        vararg items: EpisodeWithShow,
        showsShow: Boolean = true,
        showsDate: Boolean = true,
        current: Long? = null,
        upNext: Set<Long> = emptySet(),
    ) = rule.setContent {
        EarnestTheme {
            CompositionLocalProvider(LocalPlayerActions provides actions, LocalNowPlaying provides NowPlaying(current, false, upNext)) {
                val stack = rememberMagneticStackState()
                Column {
                    items.forEachIndexed { i, e ->
                        EpisodeRow(e, i, items.size, stack, onClick = { done += "open ${e.episode.id}" }, showsShow = showsShow, showsDate = showsDate)
                    }
                }
            }
        }
    }

    @Test fun `the menu plays next, goes to the show, and leaves the show out on its own page`() {
        show(episode(1, "Logbooks"))
        rule.onNodeWithContentDescription("More options").performClick()
        rule.onNodeWithText("Play next").performClick()
        rule.onNodeWithText("Logbooks").performTouchInput { longClick() }
        rule.onNodeWithText("Go to show").performClick()
        assertEquals(listOf("next 1", "show 7"), done)
    }

    @Test fun `a show's own list doesn't offer to go there`() {
        show(episode(1, "Logbooks"), showsShow = false)
        rule.onNodeWithContentDescription("More options").performClick()
        rule.onNodeWithText("Play next").assertIsDisplayed()
        rule.onAllNodesWithText("Go to show").assertCountEquals(0)
        rule.onAllNodesWithText("Paper Trail", substring = true).assertCountEquals(0)
    }

    @Test fun `a right swipe marks played, a left swipe queues, and the row stays`() {
        show(episode(1, "Logbooks"))
        rule.onNodeWithText("Logbooks").performTouchInput { swipeRight() }
        rule.waitForIdle()
        rule.onNodeWithText("Logbooks").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertEquals(listOf("played 1 true", "queue 1"), done)
        rule.onNodeWithText("Logbooks").assertIsDisplayed()
    }

    @Test fun `an episode already up next is taken out by the swipe and the menu`() {
        show(episode(1, "Logbooks"), upNext = setOf(1L))
        rule.onNodeWithText("Logbooks").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("More options").performClick()
        rule.onNodeWithText("Remove from Up next").performClick()
        assertEquals(listOf("unqueue 1", "unqueue 1"), done)
    }

    @Test fun `the playing episode can't be queued`() {
        show(episode(1, "Logbooks"), current = 1L)
        rule.onNodeWithText("Logbooks").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("More options").performClick()
        rule.onAllNodesWithText("Add to Up next").assertCountEquals(0)
        assertEquals(emptyList<String>(), done)
    }

    @Test fun `only a started episode shows how far along it is`() {
        show(episode(1, "New one"), episode(2, "Half heard", position = 1_800_000), episode(3, "Finished", played = true))
        rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.5f, 0f..1f))).assertCountEquals(1)
        rule.onNodeWithText("30 min left").assertIsDisplayed()
        rule.onNodeWithText("Played · 1 hr").assertIsDisplayed()
    }

    @Test fun `under Today a row names only the show`() {
        show(episode(1, "Logbooks"), showsDate = false)
        rule.onNodeWithText("Paper Trail").assertIsDisplayed()
    }
}
