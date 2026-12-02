package com.example.phraseecho.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AppDatabaseV15MigrationInstrumentationTest {
    companion object {
        private const val DATABASE_NAME = "app_database_v15_migration_test.db"
    }

    @get:Rule
    val migrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java
    )

    @Test
    fun v14ToV15PreservesEntryDataAndAddsOnlyLibraryIndexes() {
        val oldDatabase = migrationTestHelper.createDatabase(DATABASE_NAME, 14)
        oldDatabase.execSQL(
            "INSERT INTO categories (id, name, isDefault, sortOrder, createdAt) " +
                "VALUES (1, 'General', 1, 0, 1700000000000)"
        )
        oldDatabase.execSQL(
            """
            INSERT INTO entries (
                id, type, text, translation, notes, userAudioPath, ttsAudioPath,
                categoryId, tags, weight, level, streak, nextReviewAt, lastReviewedAt,
                isMastered, totalReviews, correctReviews, createdAt, updatedAt,
                phonetic, targetLanguageCode, easinessFactor, currentInterval,
                maxLevelReached, lastGrade
            ) VALUES (
                101, 'WORD', 'keep-me', '保留', NULL, NULL, NULL,
                1, '[]', 50, 2, 1, 1000, 900,
                0, 3, 2, 1700000001000, 1700000002000,
                NULL, 'en-US', 2.5, 0, 2, 3
            )
            """.trimIndent()
        )
        oldDatabase.close()

        val migrated = migrationTestHelper.runMigrationsAndValidate(
            DATABASE_NAME,
            15,
            true,
            AppDatabase.MIGRATION_14_15
        )
        try {
            assertEquals(1L, scalarLong(migrated, "SELECT COUNT(*) FROM entries"))
            migrated.query(
                "SELECT text, translation, totalReviews, lastGrade FROM entries WHERE id = 101"
            ).use {
                assertTrue(it.moveToFirst())
                assertEquals("keep-me", it.getString(0))
                assertEquals("保留", it.getString(1))
                assertEquals(3, it.getInt(2))
                assertEquals(3, it.getInt(3))
            }

            assertTrue(hasIndex(migrated, "idx_entries_library_lang_updated"))
            assertTrue(hasIndex(migrated, "idx_entries_library_lang_category_updated"))
        } finally {
            migrated.close()
        }
    }

    private fun scalarLong(database: androidx.sqlite.db.SupportSQLiteDatabase, sql: String): Long =
        database.compileStatement(sql).simpleQueryForLong()

    private fun hasIndex(database: androidx.sqlite.db.SupportSQLiteDatabase, name: String): Boolean =
        database.query(
            "SELECT 1 FROM sqlite_master WHERE type = 'index' AND name = ?",
            arrayOf(name)
        ).use { it.moveToFirst() }
}
