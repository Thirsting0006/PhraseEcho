package com.example.phraseecho.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AppDatabaseV14MigrationInstrumentationTest {

    companion object {
        private const val MIGRATION_DATABASE_NAME = "app_database_v14_migration_test.db"
        private const val DELETED_HIGH_WATER_MARK = 9_001L
    }

    @get:Rule
    val migrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java
    )

    @Test
    fun v13ToV14MigrationPreservesRowsAndRepairsCategoryForeignKey() {
        val oldDatabase = migrationTestHelper.createDatabase(MIGRATION_DATABASE_NAME, 13)
        insertV13Fixtures(oldDatabase)
        oldDatabase.close()

        val migratedDatabase = migrationTestHelper.runMigrationsAndValidate(
            MIGRATION_DATABASE_NAME,
            14,
            true,
            AppDatabase.MIGRATION_13_14
        )
        try {
            assertEquals(2L, scalarLong(migratedDatabase, "SELECT COUNT(*) FROM entries"))
            assertEquals(2L, scalarLong(migratedDatabase, "SELECT COUNT(*) FROM review_logs"))
            assertEquals(2L, scalarLong(migratedDatabase, "SELECT COUNT(*) FROM categories"))
            assertEquals(
                DELETED_HIGH_WATER_MARK,
                scalarLong(
                    migratedDatabase,
                    "SELECT seq FROM sqlite_sequence WHERE name = 'entries'"
                )
            )
            assertEquals(
                DELETED_HIGH_WATER_MARK,
                scalarLong(
                    migratedDatabase,
                    "SELECT seq FROM sqlite_sequence WHERE name = 'review_logs'"
                )
            )
            assertEquals(
                1L,
                scalarLong(
                    migratedDatabase,
                    "SELECT COUNT(*) FROM sqlite_sequence WHERE name = 'entries'"
                )
            )
            assertEquals(
                1L,
                scalarLong(
                    migratedDatabase,
                    "SELECT COUNT(*) FROM sqlite_sequence WHERE name = 'review_logs'"
                )
            )

            migratedDatabase.query(
                "SELECT text, translation, categoryId FROM entries WHERE id = 101"
            ).use {
                assertTrue(it.moveToFirst())
                assertEquals("preserve-entry", it.getString(0))
                assertEquals("保留条目", it.getString(1))
                assertEquals(1L, it.getLong(2))
            }
            migratedDatabase.query(
                "SELECT text, translation, categoryId FROM entries WHERE id = 102"
            ).use {
                assertTrue(it.moveToFirst())
                assertEquals("orphan-category", it.getString(0))
                assertEquals("孤儿分类", it.getString(1))
                assertEquals(1L, it.getLong(2))
            }

            migratedDatabase.query(
                "SELECT id, entryId, grade, levelBefore, levelAfter, reviewedAt, replayCount, isRevealed " +
                    "FROM review_logs ORDER BY id"
            ).use {
                assertTrue(it.moveToFirst())
                assertEquals(701L, it.getLong(0))
                assertEquals(101L, it.getLong(1))
                assertEquals(3, it.getInt(2))
                assertEquals(1, it.getInt(3))
                assertEquals(2, it.getInt(4))
                assertEquals(1_700_000_001_000L, it.getLong(5))
                assertEquals(4, it.getInt(6))
                assertEquals(1, it.getInt(7))
                assertTrue(it.moveToNext())
                assertEquals(702L, it.getLong(0))
                assertEquals(102L, it.getLong(1))
                assertEquals(2, it.getInt(2))
                assertEquals(2, it.getInt(3))
                assertEquals(1, it.getInt(4))
                assertEquals(1_700_000_002_000L, it.getLong(5))
                assertEquals(0, it.getInt(6))
                assertEquals(0, it.getInt(7))
                assertTrue(!it.moveToNext())
            }

            migratedDatabase.query(
                "SELECT name, isDefault FROM categories WHERE id = 1"
            ).use {
                assertTrue(it.moveToFirst())
                assertEquals("General", it.getString(0))
                assertEquals(1, it.getInt(1))
            }
            migratedDatabase.query(
                "SELECT name, isDefault FROM categories WHERE id = 7"
            ).use {
                assertTrue(it.moveToFirst())
                assertEquals("Travel", it.getString(0))
                assertEquals(0, it.getInt(1))
            }

            var categoryForeignKeyFound = false
            migratedDatabase.query("PRAGMA foreign_key_list(`entries`)").use {
                val tableIndex = it.getColumnIndex("table")
                val onDeleteIndex = it.getColumnIndex("on_delete")
                while (it.moveToNext()) {
                    if (it.getString(tableIndex) == "categories") {
                        categoryForeignKeyFound = true
                        assertEquals("SET DEFAULT", it.getString(onDeleteIndex))
                    }
                }
            }
            assertTrue(categoryForeignKeyFound)
            migratedDatabase.query("PRAGMA foreign_key_check").use {
                assertTrue(!it.moveToFirst())
            }

            migratedDatabase.execSQL(
                """
                INSERT INTO entries (
                    type, text, translation, categoryId, tags, weight, level, streak,
                    nextReviewAt, lastReviewedAt, isMastered, totalReviews, correctReviews,
                    createdAt, updatedAt
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    "WORD", "post-migration-entry", "迁移后", 1L, "[]", 50, 1, 0,
                    1_700_000_005_000L, 1_700_000_005_000L, 0, 0, 0,
                    1_700_000_005_000L, 1_700_000_005_000L
                )
            )
            val insertedEntryId = scalarLong(migratedDatabase, "SELECT MAX(id) FROM entries")
            assertTrue(insertedEntryId > DELETED_HIGH_WATER_MARK)

            migratedDatabase.execSQL(
                """
                INSERT INTO review_logs (entryId, grade, levelBefore, levelAfter, reviewedAt)
                VALUES (?, ?, ?, ?, ?)
                """.trimIndent(),
                arrayOf<Any?>(insertedEntryId, 4, 1, 2, 1_700_000_006_000L)
            )
            val insertedReviewLogId =
                scalarLong(migratedDatabase, "SELECT MAX(id) FROM review_logs")
            assertTrue(insertedReviewLogId > DELETED_HIGH_WATER_MARK)
        } finally {
            migratedDatabase.close()
        }
    }

    private fun insertV13Fixtures(database: SupportSQLiteDatabase) {
        database.execSQL(
            """
            INSERT INTO categories (id, name, isDefault, sortOrder, createdAt)
            VALUES (?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(1L, "General", 1, 0, 1_700_000_000_000L)
        )
        database.execSQL(
            """
            INSERT INTO categories (id, name, isDefault, sortOrder, createdAt)
            VALUES (?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(7L, "Travel", 1, 1, 1_700_000_000_001L)
        )
        insertEntry(database, 101L, 1L, "preserve-entry", "保留条目")
        insertEntry(database, 102L, 999L, "orphan-category", "孤儿分类")
        insertReviewLog(database, 701L, 101L, 3, 1, 2, 1_700_000_001_000L, 4, 1)
        insertReviewLog(database, 702L, 102L, 2, 2, 1, 1_700_000_002_000L, 0, 0)

        insertEntry(
            database,
            DELETED_HIGH_WATER_MARK,
            1L,
            "deleted-high-water-entry",
            "删除的高水位条目"
        )
        insertReviewLog(
            database,
            DELETED_HIGH_WATER_MARK,
            DELETED_HIGH_WATER_MARK,
            5,
            1,
            2,
            1_700_000_003_000L,
            0,
            1
        )
        database.execSQL(
            "DELETE FROM review_logs WHERE id = ?",
            arrayOf<Any?>(DELETED_HIGH_WATER_MARK)
        )
        database.execSQL(
            "DELETE FROM entries WHERE id = ?",
            arrayOf<Any?>(DELETED_HIGH_WATER_MARK)
        )
    }

    private fun insertEntry(
        database: SupportSQLiteDatabase,
        id: Long,
        categoryId: Long,
        text: String,
        translation: String
    ) {
        database.execSQL(
            """
            INSERT INTO entries (
                id, type, text, translation, notes, userAudioPath, ttsAudioPath,
                categoryId, tags, weight, level, streak, nextReviewAt, lastReviewedAt,
                isMastered, totalReviews, correctReviews, createdAt, updatedAt, phonetic,
                targetLanguageCode, easinessFactor, currentInterval, maxLevelReached, lastGrade
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                id, "WORD", text, translation, "note-$id", null, null, categoryId,
                "[]", 50, 2, 1, 1_700_000_003_000L, 1_700_000_004_000L,
                0, 4, 3, 1_700_000_000_100L, 1_700_000_000_200L, "/phonetic/",
                "en-US", 2.7, 86_400_000L, 2, 3
            )
        )
    }

    private fun insertReviewLog(
        database: SupportSQLiteDatabase,
        id: Long,
        entryId: Long,
        grade: Int,
        levelBefore: Int,
        levelAfter: Int,
        reviewedAt: Long,
        replayCount: Int,
        isRevealed: Int
    ) {
        database.execSQL(
            """
            INSERT INTO review_logs (
                id, entryId, grade, levelBefore, levelAfter, reviewedAt, replayCount, isRevealed
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                id, entryId, grade, levelBefore, levelAfter, reviewedAt, replayCount, isRevealed
            )
        )
    }

    private fun scalarLong(database: SupportSQLiteDatabase, sql: String): Long =
        database.compileStatement(sql).simpleQueryForLong()
}
