package com.example.phraseecho.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.phraseecho.data.local.dao.CategoryDao
import com.example.phraseecho.data.local.dao.EntryDao
import com.example.phraseecho.data.local.dao.ReviewLogDao
import com.example.phraseecho.data.local.dao.RadioExposureDao
import com.example.phraseecho.data.local.dao.StatisticsDao
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.data.local.entity.ReviewLog
import com.example.phraseecho.data.local.entity.RadioExposure

/**
 * Room database definition.
 *
 * Database metadata:
 * - Name: vocab_database
 * - Version: 18
 * - Tables: 4 (entries, review_logs, categories, radio_exposures)
 *
 * TypeConverters:
 * - Converts EntryType enum only.
 * - Does not convert JSON (tags is handled directly in the Repository layer).
 *
 * Version History:
 * - v1: Initial schema
 * - v2: Added phonetic and targetLanguageCode columns
 * - v3-v6: Smart icon feature (removed)
 * - v7: Removed icon columns and tables
 * - v8: Database reset (fallbackToDestructiveMigration)
 * - v9: Migrated review grading from Boolean (Right/Wrong) to Ternary (Forgot/Fuzzy/Good)
 * - v10: Added categories table, SRS algorithm fields, sceneId -> categoryId migration
 * - v11: Schema hotfix (maxLevelReached, indices, foreign key)
 * - v12: Added lastGrade column and performance indices
 * - v13: Added review_logs composite index for statistics queries
 * - v14: Category foreign-key fix, default category initialization, and safe rebuild migration
 * - v15: Library Paging sort indices (indices only, no data changes)
 * - v16: Repaired historical isMastered values using EchoFlow v4.4 formula
 * - v17: Added EchoFlow v5 directCapturedAt and scheduledDueAt nullable columns
 * - v18: Added device-local Radio exposure table and index
 */
@Database(
    entities = [Entry::class, ReviewLog::class, Category::class, RadioExposure::class],
    version = 18,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun entryDao(): EntryDao
    abstract fun reviewLogDao(): ReviewLogDao
    abstract fun categoryDao(): CategoryDao
    abstract fun radioExposureDao(): RadioExposureDao
    abstract fun statisticsDao(): StatisticsDao
    
    companion object {
        /**
         * Initializes the one required category on a brand-new database.
         * Existing rows are preserved by INSERT OR IGNORE.
         */
        val DEFAULT_CATEGORY_CALLBACK = object : RoomDatabase.Callback() {
            override fun onCreate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    INSERT OR IGNORE INTO categories
                        (id, name, isDefault, sortOrder, createdAt)
                    VALUES (1, 'General', 1, 0, ${System.currentTimeMillis()})
                    """.trimIndent()
                )
            }
        }

        /**
         * Phase 119: Migration from v8 to v9
         * 
         * Changes:
         * - ReviewLog.isCorrect (Boolean) -> ReviewLog.grade (Int)
         * - Data mapping: false -> 1 (Forgot), true -> 3 (Good)
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // 1. Create new table with grade field
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS review_logs_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        entryId INTEGER NOT NULL,
                        grade INTEGER NOT NULL,
                        levelBefore INTEGER NOT NULL,
                        levelAfter INTEGER NOT NULL,
                        reviewedAt INTEGER NOT NULL,
                        FOREIGN KEY(entryId) REFERENCES entries(id) ON DELETE CASCADE
                    )
                """.trimIndent())
                
                // 2. Copy data with conversion: isCorrect=0 -> grade=1, isCorrect=1 -> grade=3
                database.execSQL("""
                    INSERT INTO review_logs_new (id, entryId, grade, levelBefore, levelAfter, reviewedAt)
                    SELECT id, entryId, CASE WHEN isCorrect = 0 THEN 1 ELSE 3 END, levelBefore, levelAfter, reviewedAt
                    FROM review_logs
                """.trimIndent())
                
                // 3. Drop old table
                database.execSQL("DROP TABLE review_logs")
                
                // 4. Rename new table
                database.execSQL("ALTER TABLE review_logs_new RENAME TO review_logs")
                
                // 5. Recreate indices
                database.execSQL("CREATE INDEX IF NOT EXISTS idx_entry ON review_logs(entryId)")
                database.execSQL("CREATE INDEX IF NOT EXISTS idx_reviewed ON review_logs(reviewedAt)")
            }
        }
        
        /**
         * Migration from v11 to v12:
         * 1. Add nullable lastGrade column (default NULL)
         * 2. Backfill historical lastGrade from the latest review_logs row
         * 3. Create scheduling performance indices
         */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // Step 1: Add lastGrade column
                database.execSQL("""
                    ALTER TABLE entries 
                    ADD COLUMN lastGrade INTEGER DEFAULT NULL
                """.trimIndent())
                
                // Step 2: Backfill historical data (zero data loss)
                database.execSQL("""
                    UPDATE entries 
                    SET lastGrade = (
                        SELECT grade 
                        FROM review_logs 
                        WHERE review_logs.entryId = entries.id 
                        ORDER BY reviewedAt DESC 
                        LIMIT 1
                    )
                    WHERE totalReviews > 0
                """.trimIndent())
                
                // Step 3: Create indices matching Entity annotations
                database.execSQL("""
                    CREATE INDEX IF NOT EXISTS idx_lastgrade 
                    ON entries(lastGrade)
                """.trimIndent())
                
                database.execSQL("""
                    CREATE INDEX IF NOT EXISTS idx_current_interval 
                    ON entries(currentInterval)
                """.trimIndent())
                
                database.execSQL("""
                    CREATE INDEX IF NOT EXISTS idx_nextreview_mastered 
                    ON entries(nextReviewAt, isMastered)
                """.trimIndent())
            }
        }
        
        /**
         * Migration from v12 to v13:
         * Adds composite index on review_logs(entryId, reviewedAt) for statistics queries.
         */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("""
                    CREATE INDEX IF NOT EXISTS idx_reviewlogs_entry_time 
                    ON review_logs(entryId, reviewedAt)
                """.trimIndent())
            }
        }

        /**
         * Phase 154: Migration from v13 to v14.
         *
         * Rebuilds entries with the Category foreign key while preserving every
         * Entry and ReviewLog column explicitly. Room wraps this migration in a
         * single transaction; validation failures therefore roll back all steps.
         */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(database: SupportSQLiteDatabase) {
                val beforeEntryCount = database.compileStatement(
                    "SELECT COUNT(*) FROM entries"
                ).simpleQueryForLong()
                val beforeCategoryCount = database.compileStatement(
                    "SELECT COUNT(*) FROM categories"
                ).simpleQueryForLong()
                val beforeReviewLogCount = database.compileStatement(
                    "SELECT COUNT(*) FROM review_logs"
                ).simpleQueryForLong()
                val sqliteSequenceExists = database.compileStatement(
                    "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'sqlite_sequence'"
                ).simpleQueryForLong() > 0L
                val previousEntriesSequence = if (sqliteSequenceExists) {
                    database.compileStatement(
                        "SELECT COALESCE((SELECT seq FROM sqlite_sequence WHERE name = 'entries'), 0)"
                    ).simpleQueryForLong()
                } else {
                    0L
                }
                val previousReviewLogsSequence = if (sqliteSequenceExists) {
                    database.compileStatement(
                        "SELECT COALESCE((SELECT seq FROM sqlite_sequence WHERE name = 'review_logs'), 0)"
                    ).simpleQueryForLong()
                } else {
                    0L
                }

                database.execSQL(
                    """
                    INSERT OR IGNORE INTO categories
                        (id, name, isDefault, sortOrder, createdAt)
                    VALUES (1, 'General', 1, 0, ${System.currentTimeMillis()})
                    """.trimIndent()
                )
                database.execSQL(
                    "UPDATE categories SET isDefault = CASE WHEN id = 1 THEN 1 ELSE 0 END"
                )
                database.execSQL(
                    """
                    UPDATE entries
                    SET categoryId = 1
                    WHERE categoryId NOT IN (SELECT id FROM categories)
                    """.trimIndent()
                )

                database.execSQL(
                    """
                    CREATE TEMP TABLE review_logs_v14_backup (
                        id INTEGER NOT NULL,
                        entryId INTEGER NOT NULL,
                        grade INTEGER NOT NULL,
                        levelBefore INTEGER NOT NULL,
                        levelAfter INTEGER NOT NULL,
                        reviewedAt INTEGER NOT NULL,
                        replayCount INTEGER NOT NULL,
                        isRevealed INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    """
                    INSERT INTO review_logs_v14_backup
                        (id, entryId, grade, levelBefore, levelAfter, reviewedAt,
                         replayCount, isRevealed)
                    SELECT id, entryId, grade, levelBefore, levelAfter, reviewedAt,
                           replayCount, isRevealed
                    FROM review_logs
                    """.trimIndent()
                )
                database.execSQL("DROP TABLE review_logs")

                database.execSQL(
                    """
                    CREATE TABLE entries_new_v14 (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        type TEXT NOT NULL,
                        text TEXT NOT NULL,
                        translation TEXT NOT NULL,
                        notes TEXT,
                        userAudioPath TEXT,
                        ttsAudioPath TEXT,
                        categoryId INTEGER NOT NULL DEFAULT 1,
                        tags TEXT NOT NULL,
                        weight INTEGER NOT NULL,
                        level INTEGER NOT NULL,
                        streak INTEGER NOT NULL,
                        nextReviewAt INTEGER NOT NULL,
                        lastReviewedAt INTEGER NOT NULL,
                        isMastered INTEGER NOT NULL,
                        totalReviews INTEGER NOT NULL,
                        correctReviews INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        phonetic TEXT DEFAULT NULL,
                        targetLanguageCode TEXT NOT NULL DEFAULT 'en-US',
                        easinessFactor REAL NOT NULL DEFAULT 2.5,
                        currentInterval INTEGER NOT NULL DEFAULT 0,
                        maxLevelReached INTEGER NOT NULL DEFAULT 1,
                        lastGrade INTEGER DEFAULT NULL,
                        FOREIGN KEY(categoryId) REFERENCES categories(id)
                            ON UPDATE NO ACTION ON DELETE SET DEFAULT
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    """
                    INSERT INTO entries_new_v14 (
                        id, type, text, translation, notes, userAudioPath,
                        ttsAudioPath, categoryId, tags, weight, level, streak,
                        nextReviewAt, lastReviewedAt, isMastered, totalReviews,
                        correctReviews, createdAt, updatedAt, phonetic,
                        targetLanguageCode, easinessFactor, currentInterval,
                        maxLevelReached, lastGrade
                    )
                    SELECT id, type, text, translation, notes, userAudioPath,
                           ttsAudioPath, categoryId, tags, weight, level, streak,
                           nextReviewAt, lastReviewedAt, isMastered, totalReviews,
                           correctReviews, createdAt, updatedAt, phonetic,
                           targetLanguageCode, easinessFactor, currentInterval,
                           maxLevelReached, lastGrade
                    FROM entries
                    """.trimIndent()
                )
                database.execSQL("DROP TABLE entries")
                database.execSQL("ALTER TABLE entries_new_v14 RENAME TO entries")

                database.execSQL("CREATE INDEX IF NOT EXISTS idx_text_lang ON entries(text, targetLanguageCode)")
                database.execSQL("CREATE INDEX IF NOT EXISTS idx_category ON entries(categoryId)")
                database.execSQL("CREATE INDEX IF NOT EXISTS idx_next_review ON entries(nextReviewAt)")
                database.execSQL("CREATE INDEX IF NOT EXISTS idx_created ON entries(createdAt)")
                database.execSQL("CREATE INDEX IF NOT EXISTS idx_type ON entries(type)")
                database.execSQL("CREATE INDEX IF NOT EXISTS idx_language ON entries(targetLanguageCode)")
                database.execSQL("CREATE INDEX IF NOT EXISTS idx_entries_lang_time ON entries(targetLanguageCode, createdAt)")
                database.execSQL("CREATE INDEX IF NOT EXISTS idx_lastgrade ON entries(lastGrade)")
                database.execSQL("CREATE INDEX IF NOT EXISTS idx_nextreview_mastered ON entries(nextReviewAt, isMastered)")
                database.execSQL("CREATE INDEX IF NOT EXISTS idx_current_interval ON entries(currentInterval)")

                database.execSQL(
                    """
                    CREATE TABLE review_logs (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        entryId INTEGER NOT NULL,
                        grade INTEGER NOT NULL,
                        levelBefore INTEGER NOT NULL,
                        levelAfter INTEGER NOT NULL,
                        reviewedAt INTEGER NOT NULL,
                        replayCount INTEGER NOT NULL DEFAULT 0,
                        isRevealed INTEGER NOT NULL DEFAULT 0,
                        FOREIGN KEY(entryId) REFERENCES entries(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    """
                    INSERT INTO review_logs
                        (id, entryId, grade, levelBefore, levelAfter, reviewedAt,
                         replayCount, isRevealed)
                    SELECT id, entryId, grade, levelBefore, levelAfter, reviewedAt,
                           replayCount, isRevealed
                    FROM review_logs_v14_backup
                    """.trimIndent()
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS idx_entry ON review_logs(entryId)")
                database.execSQL("CREATE INDEX IF NOT EXISTS idx_reviewed ON review_logs(reviewedAt)")
                database.execSQL("CREATE INDEX IF NOT EXISTS idx_reviewlogs_entry_time ON review_logs(entryId, reviewedAt)")
                database.execSQL("DROP TABLE review_logs_v14_backup")

                val restoredEntriesSequence = maxOf(
                    previousEntriesSequence,
                    database.compileStatement("SELECT COALESCE(MAX(id), 0) FROM entries")
                        .simpleQueryForLong()
                )
                val restoredReviewLogsSequence = maxOf(
                    previousReviewLogsSequence,
                    database.compileStatement("SELECT COALESCE(MAX(id), 0) FROM review_logs")
                        .simpleQueryForLong()
                )
                database.execSQL(
                    "UPDATE sqlite_sequence SET seq = CASE WHEN seq < ? THEN ? ELSE seq END WHERE name = 'entries'",
                    arrayOf<Any?>(restoredEntriesSequence, restoredEntriesSequence)
                )
                database.execSQL(
                    """
                    INSERT INTO sqlite_sequence(name, seq)
                    SELECT 'entries', ?
                    WHERE NOT EXISTS (
                        SELECT 1 FROM sqlite_sequence WHERE name = 'entries'
                    )
                    """.trimIndent(),
                    arrayOf<Any?>(restoredEntriesSequence)
                )
                database.execSQL(
                    "UPDATE sqlite_sequence SET seq = CASE WHEN seq < ? THEN ? ELSE seq END WHERE name = 'review_logs'",
                    arrayOf<Any?>(restoredReviewLogsSequence, restoredReviewLogsSequence)
                )
                database.execSQL(
                    """
                    INSERT INTO sqlite_sequence(name, seq)
                    SELECT 'review_logs', ?
                    WHERE NOT EXISTS (
                        SELECT 1 FROM sqlite_sequence WHERE name = 'review_logs'
                    )
                    """.trimIndent(),
                    arrayOf<Any?>(restoredReviewLogsSequence)
                )

                val afterEntryCount = database.compileStatement(
                    "SELECT COUNT(*) FROM entries"
                ).simpleQueryForLong()
                val afterCategoryCount = database.compileStatement(
                    "SELECT COUNT(*) FROM categories"
                ).simpleQueryForLong()
                val afterReviewLogCount = database.compileStatement(
                    "SELECT COUNT(*) FROM review_logs"
                ).simpleQueryForLong()
                val orphanEntryCategories = database.compileStatement(
                    "SELECT COUNT(*) FROM entries WHERE categoryId NOT IN (SELECT id FROM categories)"
                ).simpleQueryForLong()
                val orphanReviewLogs = database.compileStatement(
                    "SELECT COUNT(*) FROM review_logs WHERE entryId NOT IN (SELECT id FROM entries)"
                ).simpleQueryForLong()
                val defaultCategoryCount = database.compileStatement(
                    "SELECT COUNT(*) FROM categories WHERE isDefault = 1"
                ).simpleQueryForLong()
                val categoryOne = database.compileStatement(
                    "SELECT COUNT(*) FROM categories WHERE id = 1 AND isDefault = 1"
                ).simpleQueryForLong()
                val foreignKeysValid = database.query("PRAGMA foreign_key_check").use {
                    !it.moveToFirst()
                }

                check(afterEntryCount == beforeEntryCount) {
                    "Entry count changed during v13->v14 migration"
                }
                check(afterReviewLogCount == beforeReviewLogCount) {
                    "ReviewLog count changed during v13->v14 migration"
                }
                check(afterCategoryCount >= beforeCategoryCount) {
                    "Category count decreased during v13->v14 migration"
                }
                check(orphanEntryCategories == 0L) {
                    "Entry category orphan detected after v13->v14 migration"
                }
                check(orphanReviewLogs == 0L) {
                    "ReviewLog entry orphan detected after v13->v14 migration"
                }
                check(defaultCategoryCount == 1L && categoryOne == 1L) {
                    "Default category invariant failed after v13->v14 migration"
                }
                check(foreignKeysValid) {
                    "foreign_key_check failed after v13->v14 migration"
                }
            }
        }

        /**
         * Library Paging indexes. This migration intentionally does not touch
         * rows or columns; it only supports the two primary ordered paths.
         */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS idx_entries_library_lang_updated
                    ON entries(targetLanguageCode, updatedAt DESC, id DESC)
                    """.trimIndent()
                )
                database.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS idx_entries_library_lang_category_updated
                    ON entries(targetLanguageCode, categoryId, updatedAt DESC, id DESC)
                    """.trimIndent()
                )
            }
        }

        /**
         * Repairs the persisted mastery flag using the authoritative EchoFlow
         * v4.4 formula. No table, column, index, or user content is changed.
         */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    UPDATE entries
                    SET isMastered = CASE
                        WHEN maxLevelReached >= 4
                         AND totalReviews > 0
                         AND correctReviews * 10 >= totalReviews * 7
                         AND easinessFactor >= 2.3
                        THEN 1
                        ELSE 0
                    END
                    """.trimIndent()
                )
            }
        }

        /** Adds the two nullable EchoFlow v5 facts without rewriting old rows. */
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "ALTER TABLE entries ADD COLUMN directCapturedAt INTEGER DEFAULT NULL"
                )
                database.execSQL(
                    "ALTER TABLE review_logs ADD COLUMN scheduledDueAt INTEGER DEFAULT NULL"
                )
            }
        }

        /** Adds bounded, device-local Radio exposure state without touching learning data. */
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS radio_exposures (
                        entryId INTEGER NOT NULL,
                        lastHeardAt INTEGER NOT NULL,
                        PRIMARY KEY(entryId),
                        FOREIGN KEY(entryId) REFERENCES entries(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS idx_radio_exposures_last_heard ON radio_exposures(lastHeardAt)"
                )
            }
        }
        
        /**
         * Phase 133: Migration from v10 to v11
         * 
         * CRITICAL HOTFIX: Fix schema and data issues from v10
         * 
         * Issues Fixed:
         * 1. Data: maxLevelReached was 0 for migrated entries (should be level)
         * 2. Schema: maxLevelReached DEFAULT 0 (should be 1)
         * 3. Schema: Foreign key ON DELETE CASCADE (should be SET DEFAULT)
         * 4. Missing indices: idx_language, idx_entries_lang_time
         * 
         * Strategy: Recreate entries table with correct schema + fix historic data
         */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // ========== Step 1: Fix historic data (maxLevelReached = 0) ==========
                database.execSQL("""
                    UPDATE entries 
                    SET maxLevelReached = CASE 
                        WHEN maxLevelReached = 0 THEN level 
                        ELSE maxLevelReached 
                    END
                    WHERE maxLevelReached = 0
                """.trimIndent())
                
                // ========== Step 2: Create new entries table with CORRECT schema ==========
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS `entries_new_v11` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, 
                        `type` TEXT NOT NULL, 
                        `text` TEXT NOT NULL, 
                        `phonetic` TEXT, 
                        `translation` TEXT NOT NULL, 
                        `notes` TEXT, 
                        `userAudioPath` TEXT, 
                        `ttsAudioPath` TEXT, 
                        `categoryId` INTEGER NOT NULL DEFAULT 1, 
                        `tags` TEXT NOT NULL DEFAULT '[]', 
                        `weight` INTEGER NOT NULL DEFAULT 50, 
                        `level` INTEGER NOT NULL DEFAULT 1, 
                        `streak` INTEGER NOT NULL DEFAULT 0, 
                        `isMastered` INTEGER NOT NULL DEFAULT 0, 
                        `nextReviewAt` INTEGER NOT NULL DEFAULT 0, 
                        `lastReviewedAt` INTEGER NOT NULL DEFAULT 0, 
                        `totalReviews` INTEGER NOT NULL DEFAULT 0, 
                        `correctReviews` INTEGER NOT NULL DEFAULT 0, 
                        `targetLanguageCode` TEXT NOT NULL DEFAULT 'en-US', 
                        `createdAt` INTEGER NOT NULL, 
                        `updatedAt` INTEGER NOT NULL, 
                        `easinessFactor` REAL NOT NULL DEFAULT 2.5, 
                        `currentInterval` INTEGER NOT NULL DEFAULT 0, 
                        `maxLevelReached` INTEGER NOT NULL DEFAULT 1,
                        FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON DELETE SET DEFAULT
                    )
                """.trimIndent())
                
                // ========== Step 3: Copy all data to new table ==========
                database.execSQL("""
                    INSERT INTO entries_new_v11 
                    SELECT * FROM entries
                """.trimIndent())
                
                // ========== Step 4: Swap tables ==========
                database.execSQL("DROP TABLE entries")
                database.execSQL("ALTER TABLE entries_new_v11 RENAME TO entries")
                
                // ========== Step 5: Recreate ALL indices (7 total) ==========
                // Original 5 indices
                database.execSQL("CREATE INDEX IF NOT EXISTS `idx_text_lang` ON `entries` (`text`, `targetLanguageCode`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `idx_category` ON `entries` (`categoryId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `idx_next_review` ON `entries` (`nextReviewAt`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `idx_created` ON `entries` (`createdAt`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `idx_type` ON `entries` (`type`)")
                
                // Missing indices (Phase 118 context system)
                database.execSQL("CREATE INDEX IF NOT EXISTS `idx_language` ON `entries` (`targetLanguageCode`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `idx_entries_lang_time` ON `entries` (`targetLanguageCode`, `createdAt`)")
            }
        }
        
        /**
         * Phase 121: Migration from v9 to v10
         * 
         * CRITICAL FIX: Added FOREIGN KEY constraint to match Room Entity definition
         * 
         * Changes:
         * 1. Create categories table
         * 2. Pre-populate default categories (General, Daily, Travel, Work, Media, Other)
         * 3. Create new entries table WITH FOREIGN KEY constraint
         * 4. Migrate data with on-the-fly sceneId -> categoryId mapping
         * 5. Add new SRS algorithm fields: easinessFactor, currentInterval, maxLevelReached
         * 6. Add new review tracking fields: replayCount, isRevealed
         * 7. Create all necessary indices
         */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // ========== Step 1: Create categories table ==========
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS `categories` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, 
                        `name` TEXT NOT NULL, 
                        `isDefault` INTEGER NOT NULL DEFAULT 0, 
                        `sortOrder` INTEGER NOT NULL DEFAULT 0, 
                        `createdAt` INTEGER NOT NULL
                    )
                """.trimIndent())
                
                // ========== Step 2: Pre-populate default categories ==========
                // IMPORTANT: Only "General" is default (isDefault=1), all others can be deleted (isDefault=0)
                val now = System.currentTimeMillis()
                database.execSQL("INSERT OR IGNORE INTO categories (id, name, isDefault, sortOrder, createdAt) VALUES (1, 'General', 1, 0, $now)")
                database.execSQL("INSERT OR IGNORE INTO categories (name, isDefault, sortOrder, createdAt) VALUES ('Daily', 0, 1, $now)")
                database.execSQL("INSERT OR IGNORE INTO categories (name, isDefault, sortOrder, createdAt) VALUES ('Travel', 0, 2, $now)")
                database.execSQL("INSERT OR IGNORE INTO categories (name, isDefault, sortOrder, createdAt) VALUES ('Work', 0, 3, $now)")
                database.execSQL("INSERT OR IGNORE INTO categories (name, isDefault, sortOrder, createdAt) VALUES ('Media', 0, 4, $now)")
                database.execSQL("INSERT OR IGNORE INTO categories (name, isDefault, sortOrder, createdAt) VALUES ('Other', 0, 5, $now)")
                
                // ========== Step 3: Create new entries table WITH FOREIGN KEY ==========
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS `entries_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, 
                        `type` TEXT NOT NULL, 
                        `text` TEXT NOT NULL, 
                        `phonetic` TEXT, 
                        `translation` TEXT NOT NULL, 
                        `notes` TEXT, 
                        `userAudioPath` TEXT, 
                        `ttsAudioPath` TEXT, 
                        `categoryId` INTEGER NOT NULL DEFAULT 1, 
                        `tags` TEXT NOT NULL DEFAULT '[]', 
                        `weight` INTEGER NOT NULL DEFAULT 50, 
                        `level` INTEGER NOT NULL DEFAULT 1, 
                        `streak` INTEGER NOT NULL DEFAULT 0, 
                        `isMastered` INTEGER NOT NULL DEFAULT 0, 
                        `nextReviewAt` INTEGER NOT NULL DEFAULT 0, 
                        `lastReviewedAt` INTEGER NOT NULL DEFAULT 0, 
                        `totalReviews` INTEGER NOT NULL DEFAULT 0, 
                        `correctReviews` INTEGER NOT NULL DEFAULT 0, 
                        `targetLanguageCode` TEXT NOT NULL DEFAULT 'en-US', 
                        `createdAt` INTEGER NOT NULL, 
                        `updatedAt` INTEGER NOT NULL, 
                        `easinessFactor` REAL NOT NULL DEFAULT 2.5, 
                        `currentInterval` INTEGER NOT NULL DEFAULT 0, 
                        `maxLevelReached` INTEGER NOT NULL DEFAULT 0,
                        FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON DELETE CASCADE
                    )
                """.trimIndent())
                
                // ========== Step 4: Copy data with on-the-fly sceneId -> categoryId mapping ==========
                database.execSQL("""
                    INSERT INTO entries_new (
                        id, type, text, phonetic, translation, notes, userAudioPath, ttsAudioPath,
                        tags, weight, level, streak, isMastered, nextReviewAt, lastReviewedAt,
                        totalReviews, correctReviews, targetLanguageCode, createdAt, updatedAt,
                        categoryId, easinessFactor, currentInterval, maxLevelReached
                    )
                    SELECT 
                        id, type, text, phonetic, translation, notes, userAudioPath, ttsAudioPath,
                        tags, weight, level, streak, isMastered, nextReviewAt, lastReviewedAt,
                        totalReviews, correctReviews, targetLanguageCode, createdAt, updatedAt,
                        CASE 
                            WHEN sceneId = 'daily' THEN (SELECT id FROM categories WHERE name = 'Daily')
                            WHEN sceneId = 'travel' THEN (SELECT id FROM categories WHERE name = 'Travel')
                            WHEN sceneId = 'work' THEN (SELECT id FROM categories WHERE name = 'Work')
                            WHEN sceneId = 'media' THEN (SELECT id FROM categories WHERE name = 'Media')
                            WHEN sceneId = 'other' THEN (SELECT id FROM categories WHERE name = 'Other')
                            ELSE 1 
                        END,
                        2.5, 0, 0
                    FROM entries
                """.trimIndent())
                
                // ========== Step 5: Swap tables ==========
                database.execSQL("DROP TABLE entries")
                database.execSQL("ALTER TABLE entries_new RENAME TO entries")
                
                // ========== Step 6: Recreate all indices ==========
                database.execSQL("CREATE INDEX IF NOT EXISTS `idx_text_lang` ON `entries` (`text`, `targetLanguageCode`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `idx_category` ON `entries` (`categoryId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `idx_next_review` ON `entries` (`nextReviewAt`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `idx_created` ON `entries` (`createdAt`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `idx_type` ON `entries` (`type`)")
                
                // ========== Step 7: Add new columns to review_logs table ==========
                database.execSQL("ALTER TABLE review_logs ADD COLUMN `replayCount` INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE review_logs ADD COLUMN `isRevealed` INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
