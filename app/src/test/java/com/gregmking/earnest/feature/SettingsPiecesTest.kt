package com.gregmking.earnest.feature

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.material3.Button
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import com.gregmking.earnest.core.design.EarnestTheme
import com.gregmking.earnest.core.design.isDark
import com.gregmking.earnest.data.backup.TransferResult
import com.gregmking.earnest.feature.player.SpeedSheet
import com.gregmking.earnest.feature.settings.message
import com.gregmking.earnest.feature.welcome.WelcomeScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The speed sheet, the welcome, the question before a link, and how dark a cover is. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w412dp-h892dp-420dpi")
class SettingsPiecesTest {
    @get:Rule val rule = createComposeRule()

    @Test fun `the speed sheet steps by a tenth, picks a preset and resets`() {
        val speeds = mutableListOf<Float>()
        rule.setContent { EarnestTheme { SpeedSheet(1f, false, onSpeed = { speeds += it }, onTrimSilence = {}, onDismiss = {}) } }
        rule.onNodeWithText("Reset").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Faster").performClick()
        rule.onNodeWithText("1.8").performClick()
        rule.onNodeWithContentDescription("Slower").performClick()
        rule.onNodeWithText("Reset").performClick()
        assertEquals(listOf(1.1f, 1.8f, 1.7f, 1f), speeds)
    }

    @Test fun `trim silence in speed sheet exposes whole-row switch semantics`() {
        var trimmed = false
        rule.setContent { EarnestTheme { SpeedSheet(1f, trimmed, onSpeed = {}, onTrimSilence = { trimmed = it }, onDismiss = {}) } }
        val row = rule.onNodeWithText("Trim silence")
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        row.assertIsOff()
        row.performClick()
        assertTrue(trimmed)
    }

    @Test fun `the welcome offers both ways in`() {
        val chosen = mutableListOf<String>()
        rule.setContent { EarnestTheme { WelcomeScreen(importing = false, onFindShow = { chosen += "find" }, onImport = { chosen += "import" }) } }
        rule.onNodeWithText("Find a show").assertIsDisplayed().performClick()
        rule.onNodeWithText("Import from another app").assertIsDisplayed().performClick()
        assertEquals(listOf("find", "import"), chosen)
    }

    @Test fun `the welcome says why an import didn't work`() {
        val snackbar = SnackbarHostState()
        rule.setContent {
            LaunchedEffect(Unit) { snackbar.showSnackbar("That file has no podcast feeds in it.") }
            EarnestTheme { WelcomeScreen(importing = false, onFindShow = {}, onImport = {}, snackbar = snackbar) }
        }
        rule.onNodeWithText("That file has no podcast feeds in it.").assertIsDisplayed()
    }

    @Test fun `an import that followed nothing only says what failed`() {
        val resources = ApplicationProvider.getApplicationContext<Application>().resources
        assertEquals("3 shows couldn't be read", resources.message(TransferResult.Imported(followed = 0, failed = 3)))
        assertEquals("Following 2 shows. 1 show couldn't be read", resources.message(TransferResult.Imported(followed = 2, failed = 1)))
    }

    @Test fun `a cover counts as dark by its average`() {
        fun cover(top: Int, bottom: Int): Bitmap = createBitmap(8, 8).apply { for (y in 0 until 8) for (x in 0 until 8) setPixel(x, y, if (y < 6) top else bottom) }
        assertTrue(isDark(cover(Color.rgb(20, 24, 60), Color.WHITE)))
        assertFalse(isDark(cover(Color.rgb(250, 220, 190), Color.BLACK)))
    }
}
