package com.gregmking.earnest

import android.app.Application
import android.content.Intent
import android.content.pm.ShortcutManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class AppShortcutsTest {
    @Test fun `shortcuts go to the open app instead of starting it over`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        AppShortcuts.publish(context)
        val shortcuts = context.getSystemService(ShortcutManager::class.java).dynamicShortcuts
        assertEquals(setOf(AppShortcuts.ID_PLAY_NEW, AppShortcuts.ID_SEARCH), shortcuts.map { it.id }.toSet())
        assertTrue(shortcuts.all { it.intent!!.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP != 0 })
    }
}
