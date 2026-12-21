package com.gregmking.earnest.data.db

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Verifies upgrading an existing v3 database to v4 through [AddVideoAndChapterArtwork]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class DatabaseMigrationTest {

    @Test fun `migrates v3 to v8, preserving episodes and clearing cached JSON chapters`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = File(context.cacheDir, "migration-v3-v8-test.db").apply { delete() }
        try {
            createSchemaDatabase(dbFile, version = 3)
            val migrated = Room.databaseBuilder(context, EarnestDatabase::class.java, dbFile.absolutePath)
                .addMigrations(AddVideoAndChapterArtwork, AddAutoChapters, AddDownloadsSavedNotifications, ShowPreferences, AddListeningSessions, AddFormerUrls)
                .allowMainThreadQueries()
                .build()
            try {
                val show = migrated.shows().showNow(1L)!!
                assertEquals("Primary Technology", show.title)
                assertNull(show.etag)
                assertNull(show.lastModified)
                assertFalse(show.serial)
                assertNull(show.speedOverride)
                assertEquals(0, show.introSeconds)
                assertEquals(0, show.outroSeconds)
                assertFalse(show.notifyNew)
                assertNull(show.autoDownload)
                assertFalse(show.autoDownloadPaused)

                val jsonEp = migrated.episodes().episodeNow(10L)!!
                assertNull(jsonEp.videoUrl)
                assertNull(jsonEp.videoType)
                assertFalse(jsonEp.hasVideo)
                assertNull(jsonEp.savedAt)
                assertNull(jsonEp.downloadedAt)
                assertFalse(jsonEp.autoDownloaded)
                // Cached JSON chapters were cleared so toc = false artwork chapters are fetched afresh.
                assertTrue(migrated.chapters().forEpisode(10L).first().isEmpty())

                val podloveEp = migrated.episodes().episodeNow(11L)!!
                assertEquals("Podlove Episode", podloveEp.title)
                val keptChapters = migrated.chapters().forEpisode(11L).first()
                assertEquals(1, keptChapters.size)
                assertEquals("Intro", keptChapters[0].title)
                assertTrue(keptChapters[0].toc)
            } finally {
                migrated.close()
            }
        } finally {
            dbFile.delete()
        }
    }

    @Test fun `migrates v4 to v8, adding chaptersChecked and v6 columns`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = File(context.cacheDir, "migration-v4-v8-test.db").apply { delete() }
        try {
            createSchemaDatabase(dbFile, version = 4)
            val migrated = Room.databaseBuilder(context, EarnestDatabase::class.java, dbFile.absolutePath)
                .addMigrations(AddAutoChapters, AddDownloadsSavedNotifications, ShowPreferences, AddListeningSessions, AddFormerUrls)
                .allowMainThreadQueries()
                .build()
            try {
                val transcript = migrated.transcripts().transcriptNow(10L)!!
                assertTrue(transcript.complete)
                assertTrue(transcript.adsChecked)
                assertFalse(transcript.chaptersChecked)
                val ep = migrated.episodes().episodeNow(10L)!!
                assertFalse(ep.isSaved)
                assertFalse(ep.isDownloaded)
            } finally {
                migrated.close()
            }
        } finally {
            dbFile.delete()
        }
    }

    @Test fun `migrates v5 to v8, preserving data and adding downloads, saved, and notifications`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = File(context.cacheDir, "migration-v5-v8-test.db").apply { delete() }
        try {
            createSchemaDatabase(dbFile, version = 5)
            val migrated = Room.databaseBuilder(context, EarnestDatabase::class.java, dbFile.absolutePath)
                .addMigrations(AddDownloadsSavedNotifications, ShowPreferences, AddListeningSessions, AddFormerUrls)
                .allowMainThreadQueries()
                .build()
            try {
                val show = migrated.shows().showNow(1L)!!
                assertFalse(show.serial)
                assertNull(show.speedOverride)
                assertEquals(0, show.introSeconds)
                assertEquals(0, show.outroSeconds)
                assertFalse(show.notifyNew)
                assertNull(show.autoDownload)
                assertFalse(show.autoDownloadPaused)

                val ep = migrated.episodes().episodeNow(10L)!!
                assertNull(ep.savedAt)
                assertNull(ep.downloadedAt)
                assertNull(ep.downloadBytes)
                assertFalse(ep.autoDownloaded)

                migrated.episodes().setSaved(10L, 5000L)
                assertEquals(1, migrated.episodes().savedCount().first())
            } finally {
                migrated.close()
            }
        } finally {
            dbFile.delete()
        }
    }

    @Test fun `migrates v9 to v10, keeping shows and reading their feeds afresh`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = File(context.cacheDir, "migration-v9-v10-test.db").apply { delete() }
        try {
            createSchemaDatabase(dbFile, version = 9)
            val migrated = Room.databaseBuilder(context, EarnestDatabase::class.java, dbFile.absolutePath)
                .addMigrations(AddFormerUrls)
                .allowMainThreadQueries()
                .build()
            try {
                val show = migrated.shows().showNow(1L)!!
                assertEquals("Primary Technology", show.title)
                assertNull(show.formerUrls)
                assertNull(show.etag)
                assertNull(show.lastModified)
            } finally {
                migrated.close()
            }
        } finally {
            dbFile.delete()
        }
    }

    private fun createSchemaDatabase(file: File, version: Int) {
        val schemaFile = File("schemas/com.gregmking.earnest.data.db.EarnestDatabase/$version.json")
        val root = Json.parseToJsonElement(schemaFile.readText()).jsonObject["database"]!!.jsonObject
        val sqlite = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            sqlite.version = version
            for (entity in root["entities"]!!.jsonArray) {
                val obj = entity.jsonObject
                val table = obj["tableName"]!!.jsonPrimitive.content
                sqlite.execSQL(obj["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                obj["indices"]?.jsonArray?.forEach { idx ->
                    sqlite.execSQL(idx.jsonObject["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            root["setupQueries"]?.jsonArray?.forEach { q ->
                sqlite.execSQL(q.jsonPrimitive.content)
            }
            sqlite.execSQL(
                """
                INSERT INTO shows (id, feedUrl, title, author, description, imageUrl, link, categories, followed, followedAt, etag, lastModified, refreshedAt)
                VALUES (1, 'https://feeds.transistor.fm/primary-technology', 'Primary Technology', 'Stephen & Jason', NULL, NULL, NULL, '', 1, 1000, '"etag-v3"', 'Fri, 18 Dec 2026 00:00:00 GMT', 1000)
                """.trimIndent(),
            )
            if (version == 3) {
                sqlite.execSQL(
                    """
                    INSERT INTO episodes (id, showId, guid, title, description, publishedAt, durationMs, audioUrl, audioType, audioBytes, imageUrl, link, season, number, type, chaptersUrl, transcriptUrl, transcriptType, isNew, played, positionMs, lastPlayedAt)
                    VALUES
                      (10, 1, 'ep-json', 'JSON Chapters Episode', NULL, 2000, 3600000, 'https://example.com/10.mp3', 'audio/mpeg', NULL, NULL, NULL, NULL, NULL, NULL, 'https://example.com/10.chapters.json', NULL, NULL, 1, 0, 12000, 3000),
                      (11, 1, 'ep-podlove', 'Podlove Episode', NULL, 1900, 1800000, 'https://example.com/11.mp3', 'audio/mpeg', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 0, 0, 0, NULL)
                    """.trimIndent(),
                )
                sqlite.execSQL(
                    """
                    INSERT INTO chapters (episodeId, startMs, title, url, imageUrl, source)
                    VALUES
                      (10, 0, 'Cached JSON Intro', NULL, NULL, 'feed'),
                      (11, 0, 'Intro', NULL, NULL, 'feed')
                    """.trimIndent(),
                )
            } else {
                sqlite.execSQL(
                    """
                    INSERT INTO episodes (id, showId, guid, title, description, publishedAt, durationMs, audioUrl, audioType, audioBytes, imageUrl, link, season, number, type, chaptersUrl, transcriptUrl, transcriptType, videoUrl, videoType, isNew, played, positionMs, lastPlayedAt)
                    VALUES (10, 1, 'ep-json', 'Episode With Transcript', NULL, 2000, 3600000, 'https://example.com/10.mp3', 'audio/mpeg', NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'https://example.com/10.vtt', 'text/vtt', NULL, NULL, 1, 0, 0, NULL)
                    """.trimIndent(),
                )
                sqlite.execSQL(
                    """
                    INSERT INTO transcripts (episodeId, source, timed, complete, progress, createdAt, adsChecked)
                    VALUES (10, 'show', 1, 1, 1.0, 2000, 1)
                    """.trimIndent(),
                )
            }
        } finally {
            sqlite.close()
        }
    }
}
