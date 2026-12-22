package com.gregmking.earnest.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class QueueUpgradeTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun `Up next saved before picks were kept counts as picked, apart from the current episode`() = runBlocking {
        val store = PreferenceDataStoreFactory.create { files.root.resolve("settings.preferences_pb") }
        // As 1.4.0 left it: the queue and the current episode, with no record of which were picked.
        store.edit {
            it[stringPreferencesKey("queue")] = "1,2,3"
            it[longPreferencesKey("last_episode")] = 1L
        }
        val settings = SettingsRepository(store)
        assertEquals(setOf(2L, 3L), settings.pickedInQueue.first())
        // Once saved by this version, what it says is what counts.
        settings.setQueue(listOf(1L, 2L, 3L), picked = listOf(3L))
        assertEquals(setOf(3L), settings.pickedInQueue.first())
        settings.setQueue(listOf(1L, 2L))
        assertEquals(emptySet<Long>(), settings.pickedInQueue.first())
    }
}
