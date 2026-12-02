package com.example.phraseecho.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AppDatabaseV18MigrationInstrumentationTest {
    companion object {
        private const val DATABASE_NAME = "app_database_v18_migration_test.db"
    }

    @get:Rule
    val migrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java
    )

    @Test
    fun v17ToV18PreservesLearningDataAndCascadesLocalExposure() {
        val oldDatabase = migrationTestHelper.createDatabase(DATABASE_NAME, 17)
        oldDatabase.execSQL(
            "INSERT INTO categories (id, name, isDefault, sortOrder, createdAt) " +
                "VALUES (1, 'General', 1, 0, 1700000000000)"
        )
        insertEntry(oldDatabase, 7)
        oldDatabase.execSQL(
            "INSERT INTO review_logs " +
                "(id, entryId, grade, levelBefore, levelAfter, reviewedAt, replayCount, isRevealed, scheduledDueAt) " +
                "VALUES (9, 7, 2, 1, 2, 1700000001000, 0, 0, 1700000000000)"
        )
        oldDatabase.close()

        val migrated = migrationTestHelper.runMigrationsAndValidate(
            DATABASE_NAME,
            18,
            true,
            AppDatabase.MIGRATION_17_18
        )
        try {
            assertEquals(1L, migrated.compileStatement("SELECT COUNT(*) FROM entries").simpleQueryForLong())
            assertEquals(1L, migrated.compileStatement("SELECT COUNT(*) FROM review_logs").simpleQueryForLong())

            migrated.execSQL("INSERT INTO radio_exposures(entryId, lastHeardAt) VALUES (7, 100)")
            migrated.execSQL("INSERT OR REPLACE INTO radio_exposures(entryId, lastHeardAt) VALUES (7, 200)")
            assertEquals(1L, migrated.compileStatement("SELECT COUNT(*) FROM radio_exposures").simpleQueryForLong())
            assertEquals(200L, migrated.compileStatement("SELECT lastHeardAt FROM radio_exposures WHERE entryId = 7").simpleQueryForLong())

            val indexCursor = migrated.query("PRAGMA index_list('radio_exposures')")
            var hasLastHeardIndex = false
            indexCursor.use {
                val nameIndex = it.getColumnIndex("name")
                while (it.moveToNext()) {
                    if (it.getString(nameIndex) == "idx_radio_exposures_last_heard") hasLastHeardIndex = true
                }
            }
            assertTrue(hasLastHeardIndex)

            migrated.execSQL("DELETE FROM entries WHERE id = 7")
            insertEntry(migrated, 7)
            assertEquals(0L, migrated.compileStatement("SELECT COUNT(*) FROM radio_exposures").simpleQueryForLong())
        } finally {
            migrated.close()
        }
    }

    private fun insertEntry(database: androidx.sqlite.db.SupportSQLiteDatabase, id: Long) {
        database.execSQL(
            """
            INSERT INTO entries (
                id, type, text, translation, notes, userAudioPath, ttsAudioPath,
                categoryId, tags, weight, level, streak, nextReviewAt, lastReviewedAt,
                isMastered, totalReviews, correctReviews, createdAt, updatedAt,
                phonetic, targetLanguageCode, easinessFactor, currentInterval,
                maxLevelReached, lastGrade, directCapturedAt
            ) VALUES (
                $id, 'PHRASE', 'entry-$id', 'translation-$id', NULL, NULL, NULL,
                1, '[]', 50, 1, 0, 0, 0,
                0, 0, 0, 1700000000000, 1700000000000,
                NULL, 'en-US', 2.5, 0,
                1, NULL, 1700000000000
            )
            """.trimIndent()
        )
    }
}
