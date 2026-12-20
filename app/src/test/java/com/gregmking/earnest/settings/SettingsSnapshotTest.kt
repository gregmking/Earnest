package com.gregmking.earnest.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.gregmking.earnest.core.design.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsSnapshotTest {
    @get:Rule val files = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val store by lazy { PreferenceDataStoreFactory.create(scope = scope) { files.root.resolve("settings.preferences_pb") } }

    @Test fun `listening totals and ranking stay out of backed up preferences`() = runBlocking {
        val local = PreferenceDataStoreFactory.create(scope = scope) { files.root.resolve("local.preferences_pb") }
        val settings = SettingsRepository(store, scope, local)
        settings.recordListening("Second", 3000, 100)
        settings.recordListening("First", 5000, 300)
        settings.recordAd(12000)
        assertEquals(SettingsRepository.Listening(8000, 400, 12000, listOf("First", "Second")), settings.listening.first())
        assertEquals(true, store.data.first().asMap().isEmpty())
    }

    @After fun tearDown() = scope.cancel()

    @Test fun `the snapshot holds what was saved, and follows changes`() = runBlocking {
        val before = SettingsRepository(store, scope)
        before.setKeepPlaying(false)
        before.setTrimSilence(true)
        before.setThemeMode(ThemeMode.Dark)
        before.setSkipForwardSeconds(60)

        // As Settings first sees it on a later open: the saved choices, never the defaults.
        val opened = SettingsRepository(store, scope).snapshot.filterNotNull().first()
        assertEquals(false, opened.keepPlaying)
        assertEquals(true, opened.trimSilence)
        assertEquals(ThemeMode.Dark, opened.themeMode)
        assertEquals(60, opened.skipForwardSeconds)

        before.setKeepPlaying(true)
        assertEquals(true, before.snapshot.filterNotNull().first { it.keepPlaying }.keepPlaying)
    }
}
