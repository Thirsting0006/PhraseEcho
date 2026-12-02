package com.example.phraseecho.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AppDatabaseV16MigrationInstrumentationTest {
    companion object {
        private const val DATABASE_NAME = "app_database_v16_migration_test.db"
    }

    @get:Rule
    val migrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java
    )

    @Test
    fun v15ToV16RepairsMasteryWithoutChangingEntries() {
        val oldDatabase = migrationTestHelper.createDatabase(DATABASE_NAME, 15)
        oldDatabase.execSQL(
            "INSERT INTO categories (id, name, isDefault, sortOrder, createdAt) " +
                "VALUES (1, 'General', 1, 0, 1700000000000)"
        )
        insertEntry(oldDatabase, id = 1, mastered = 0, maxLevel = 4, total = 10, correct = 7, ef = 2.3)
        insertEntry(oldDatabase, id = 2, mastered = 1, maxLevel = 4, total = 10, correct = 6, ef = 2.3)
        insertEntry(oldDatabase, id = 3, mastered = 1, maxLevel = 4, total = 0, correct = 0, ef = 2.5)
        insertEntry(oldDatabase, id = 4, mastered = 1, maxLevel = 3, total = 10, correct = 9, ef = 2.5)
        insertEntry(oldDatabase, id = 5, mastered = 1, maxLevel = 4, total = 10, correct = 9, ef = 2.29)
        oldDatabase.close()

        val migrated = migrationTestHelper.runMigrationsAndValidate(
            DATABASE_NAME,
            16,
            true,
            AppDatabase.MIGRATION_15_16
        )
        try {
            assertEquals(5L, migrated.compileStatement("SELECT COUNT(*) FROM entries").simpleQueryForLong())
            assertEquals(1L, mastered(migrated, 1))
            assertEquals(0L, mastered(migrated, 2))
            assertEquals(0L, mastered(migrated, 3))
            assertEquals(0L, mastered(migrated, 4))
            assertEquals(0L, mastered(migrated, 5))
        } finally {
            migrated.close()
        }
    }

    private fun insertEntry(
        database: androidx.sqlite.db.SupportSQLiteDatabase,
        id: Long,
        mastered: Int,
        maxLevel: Int,
        total: Int,
        correct: Int,
        ef: Double
    ) {
        database.execSQL(
            """
            INSERT INTO entries (
                id, type, text, translation, notes, userAudioPath, ttsAudioPath,
                categoryId, tags, weight, level, streak, nextReviewAt, lastReviewedAt,
                isMastered, totalReviews, correctReviews, createdAt, updatedAt,
                phonetic, targetLanguageCode, easinessFactor, currentInterval,
                maxLevelReached, lastGrade
            ) VALUES (
                $id, 'WORD', 'entry-$id', 'translation-$id', NULL, NULL, NULL,
                1, '[]', 50, 4, 0, 0, 0,
                $mastered, $total, $correct, 1700000000000, 1700000000000,
                NULL, 'en-US', $ef, 432000000,
                $maxLevel, 3
            )
            """.trimIndent()
        )
    }

    private fun mastered(database: androidx.sqlite.db.SupportSQLiteDatabase, id: Long): Long =
        database.compileStatement("SELECT isMastered FROM entries WHERE id = $id").simpleQueryForLong()
}
