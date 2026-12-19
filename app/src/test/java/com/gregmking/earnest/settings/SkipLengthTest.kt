package com.gregmking.earnest.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SkipLengthTest {
    @get:Rule val files = TemporaryFolder()
    private val settings by lazy {
        SettingsRepository(PreferenceDataStoreFactory.create { files.root.resolve("settings.preferences_pb") })
    }

    @Test fun `back 10 and forward 30 until changed`() = runBlocking {
        assertEquals(10, settings.skipBackSeconds.first())
        assertEquals(30, settings.skipForwardSeconds.first())
        settings.setSkipBackSeconds(15)
        settings.setSkipForwardSeconds(60)
        assertEquals(15, settings.skipBackSeconds.first())
        assertEquals(60, settings.skipForwardSeconds.first())
    }

    @Test fun `the defaults are among the choices`() {
        assertTrue(SettingsRepository.DEFAULT_SKIP_BACK in SettingsRepository.SKIP_SECONDS)
        assertTrue(SettingsRepository.DEFAULT_SKIP_FORWARD in SettingsRepository.SKIP_SECONDS)
    }
}
