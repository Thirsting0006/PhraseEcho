package com.example.phraseecho.data.backup

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.phraseecho.data.local.AppDatabase
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.data.local.entity.ReviewLog
import com.example.phraseecho.data.local.preferences.SecurePreferencesManager
import com.example.phraseecho.data.repository.UserPreferencesRepository
import com.example.phraseecho.domain.EntryType
import com.example.phraseecho.domain.usecase.BackupDataManager
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupRestoreRoomTest {
    private var database: AppDatabase? = null

    @After
    fun closeDatabase() {
        database?.close()
    }

    @Test
    fun restoreReplacesAllRowsAndKeepsExplicitIdsAndForeignKeys() = runBlocking {
        database = openDatabase()
        val db = database!!
        val manager = manager(db)
        val expectedCategories = listOf(
            Category(id = 1, name = "General", isDefault = 1, sortOrder = 0, createdAt = 100),
            Category(id = 9, name = "Travel", isDefault = 0, sortOrder = 7, createdAt = 101),
            Category(id = 10, name = "Trabajo", isDefault = 0, sortOrder = 8, createdAt = 102)
        )
        val expectedEntries = listOf(
            Entry(
                id = 101, type = EntryType.WORD, text = "hello", translation = "hola", notes = "note-1",
                userAudioPath = "/recordings/hello.m4a", ttsAudioPath = "/tts/hello.wav", categoryId = 9,
                tags = "[\"travel\"]", weight = 73, level = 4, streak = 6, nextReviewAt = 1_000_001,
                lastReviewedAt = 1_000_000, isMastered = true, totalReviews = 8, correctReviews = 7,
                createdAt = 10_001, updatedAt = 10_002, phonetic = "/həˈləʊ/", targetLanguageCode = "en-US",
                easinessFactor = 2.8, currentInterval = 604_800_000, maxLevelReached = 5, lastGrade = 3
            ),
            Entry(
                id = 102, type = EntryType.SENTENCE, text = "buenos días", translation = "good morning", notes = null,
                userAudioPath = "/recordings/morning.m4a", ttsAudioPath = "/tts/morning.wav", categoryId = 10,
                tags = "[]", weight = 41, level = 2, streak = 1, nextReviewAt = 2_000_001,
                lastReviewedAt = 2_000_000, isMastered = false, totalReviews = 3, correctReviews = 2,
                createdAt = 20_001, updatedAt = 20_002, phonetic = null, targetLanguageCode = "es-ES",
                easinessFactor = 2.1, currentInterval = 43_200_000, maxLevelReached = 3, lastGrade = 2
            )
        )
        val expectedLogs = listOf(
            ReviewLog(id = 201, entryId = 101, grade = 3, levelBefore = 4, levelAfter = 5,
                reviewedAt = 30_001, replayCount = 2, isRevealed = true),
            ReviewLog(id = 202, entryId = 102, grade = 1, levelBefore = 2, levelAfter = 1,
                reviewedAt = 30_002, replayCount = 4, isRevealed = false)
        )

        expectedCategories.forEach { db.categoryDao().insert(it) }
        expectedEntries.forEach { db.entryDao().insert(it) }
        expectedLogs.forEach { db.reviewLogDao().insert(it) }

        val prepared = manager.prepareBackup().getOrThrow()
        val exported = BackupJsonCodec.decode(prepared.bytes.toString(Charsets.UTF_8))
        assertEquals(expectedCategories.map(::categoryDto), exported.categories)
        assertEquals(expectedEntries.map(::entryDto), exported.entries)
        assertEquals(expectedLogs.map(::logDto), exported.reviewLogs)

        // Mutate the local DB after export. Restore must replace this mutation with the snapshot.
        db.reviewLogDao().deleteAllForRestore()
        db.entryDao().deleteAllForRestore()
        db.categoryDao().deleteAllForRestore()
        db.categoryDao().insert(Category(id = 1, name = "General", isDefault = 1, sortOrder = 0, createdAt = 999))
        db.entryDao().insert(Entry(id = 999, type = EntryType.WORD, text = "temporary", translation = "temporary", weight = 50))

        val result = manager.restore(preview(exported))

        assertTrue(result is BackupDataManager.RestoreResult.Success)
        assertEquals(expectedCategories, db.categoryDao().getAllForBackup())
        val expectedRestoredEntries = expectedEntries.map { it.copy(userAudioPath = null, ttsAudioPath = null) }
        assertEquals(expectedRestoredEntries, db.entryDao().getAllForBackup())
        assertEquals(expectedLogs, db.reviewLogDao().getAllForBackup())

        val newEntryId = db.entryDao().insert(
            Entry(type = EntryType.WORD, text = "new", translation = "new", categoryId = 9, weight = 50)
        )
        assertTrue(newEntryId > 102L)
        db.reviewLogDao().insert(ReviewLog(entryId = 101, grade = 3, levelBefore = 5, levelAfter = 5, reviewedAt = 40_000))
        assertTrue(db.reviewLogDao().getAllForBackup().maxOf { it.id } > 202L)
    }

    @Test
    fun restoreIosPhase2FixturePreservesCompleteBusinessSnapshot() = runBlocking {
        database = openDatabase()
        val db = database!!
        db.categoryDao().insert(Category(id = 1, name = "Before restore", isDefault = 1, createdAt = 10))
        db.categoryDao().insert(Category(id = 2, name = "Temporary", isDefault = 0, createdAt = 11))
        db.entryDao().insert(
            Entry(
                id = 2,
                type = EntryType.WORD,
                text = "temporary",
                translation = "temporary",
                categoryId = 2,
                weight = 50
            )
        )
        db.reviewLogDao().insert(
            ReviewLog(id = 2, entryId = 2, grade = 3, levelBefore = 1, levelAfter = 2, reviewedAt = 12)
        )

        val payload = readPhase2Fixture()
        val result = manager(db).restore(preview(payload))

        assertTrue(result is BackupDataManager.RestoreResult.Success)
        assertEquals(
            listOf(
                Category(id = 1, name = "General", isDefault = 1, sortOrder = 0, createdAt = 1_690_000_000_000),
                Category(id = 37, name = "Historias", isDefault = 0, sortOrder = -6, createdAt = -7)
            ),
            db.categoryDao().getAllForBackup()
        )
        assertEquals(
            listOf(
                Entry(
                    id = 5,
                    type = EntryType.WORD,
                    text = "hello",
                    translation = "hola",
                    notes = null,
                    userAudioPath = null,
                    ttsAudioPath = null,
                    categoryId = 1,
                    tags = "[]",
                    weight = -7,
                    level = 99,
                    streak = -4,
                    nextReviewAt = -123,
                    lastReviewedAt = 0,
                    isMastered = false,
                    totalReviews = -2,
                    correctReviews = 99,
                    createdAt = -1,
                    updatedAt = 2,
                    phonetic = null,
                    targetLanguageCode = "en-US",
                    easinessFactor = 4.25,
                    currentInterval = -9,
                    maxLevelReached = 12,
                    lastGrade = null
                ),
                Entry(
                    id = 99,
                    type = EntryType.SENTENCE,
                    text = "¿Dónde está la estación?",
                    translation = "Where is the station?",
                    notes = "keep punctuation",
                    userAudioPath = null,
                    ttsAudioPath = null,
                    categoryId = 37,
                    tags = "[]",
                    weight = 0,
                    level = 0,
                    streak = 0,
                    nextReviewAt = 1_700_000_000_000,
                    lastReviewedAt = 1_699_990_000_000,
                    isMastered = true,
                    totalReviews = 20,
                    correctReviews = 18,
                    createdAt = 1_690_000_000_999,
                    updatedAt = 1_700_000_000_123,
                    phonetic = "/donde/",
                    targetLanguageCode = "es-ES",
                    easinessFactor = 2.1,
                    currentInterval = 2_592_000_000,
                    maxLevelReached = 5,
                    lastGrade = 3
                )
            ),
            db.entryDao().getAllForBackup()
        )
        assertEquals(
            listOf(
                ReviewLog(
                    id = 1_000,
                    entryId = 5,
                    grade = 0,
                    levelBefore = -8,
                    levelAfter = 77,
                    reviewedAt = -500,
                    replayCount = -2,
                    isRevealed = false
                ),
                ReviewLog(
                    id = 7_000,
                    entryId = 99,
                    grade = 3,
                    levelBefore = 4,
                    levelAfter = 5,
                    reviewedAt = 1_700_000_000_999,
                    replayCount = 7,
                    isRevealed = true
                )
            ),
            db.reviewLogDao().getAllForBackup()
        )

        val restoredCategoryIds = db.categoryDao().getAllForBackup().map { it.id }.toSet()
        val restoredEntryIds = db.entryDao().getAllForBackup().map { it.id }.toSet()
        assertEquals(setOf(1L, 37L), restoredCategoryIds)
        assertEquals(setOf(5L, 99L), restoredEntryIds)
        assertEquals(setOf(1_000L, 7_000L), db.reviewLogDao().getAllForBackup().map { it.id }.toSet())
        assertTrue(db.entryDao().getAllForBackup().all { it.categoryId in restoredCategoryIds })
        assertTrue(db.reviewLogDao().getAllForBackup().all { it.entryId in restoredEntryIds })
    }

    @Test
    fun reviewLogAbortRollsBackTheWholeRestore() = runBlocking {
        database = openDatabase()
        val db = database!!
        db.categoryDao().insert(Category(id = 1, name = "General", isDefault = 1, createdAt = 1))
        val oldCategory = Category(id = 2, name = "Original", isDefault = 0, sortOrder = 4, createdAt = 333)
        db.categoryDao().insert(oldCategory)
        db.entryDao().insert(Entry(id = 3, type = EntryType.WORD, text = "old", translation = "old", categoryId = 2, weight = 50))
        db.reviewLogDao().insert(ReviewLog(id = 4, entryId = 3, grade = 1, levelBefore = 1, levelAfter = 1, reviewedAt = 1))
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_backup_restore BEFORE INSERT ON review_logs " +
                "WHEN NEW.id = 200 BEGIN SELECT RAISE(ABORT, 'forced restore failure'); END"
        )
        val manager = manager(db)
        val payload = payload(
            categories = listOf(BackupCategoryDto(1, "General", 1, 0, 10)),
            entries = listOf(entry(101, 1, "en-US")),
            logs = listOf(BackupReviewLogDto(200, 101, 3, 1, 2, 100, 0, false, null))
        )

        val result = manager.restore(preview(payload))

        assertTrue(result is BackupDataManager.RestoreResult.Error)
        assertEquals("old", db.entryDao().getById(3)!!.text)
        assertEquals(1, db.entryDao().getAllForBackup().size)
        assertEquals(4L, db.reviewLogDao().getAllForBackup().single().id)
        assertEquals(listOf(Category(id = 1, name = "General", isDefault = 1, sortOrder = 0, createdAt = 1), oldCategory), db.categoryDao().getAllForBackup())
    }

    private fun openDatabase(): AppDatabase = Room.inMemoryDatabaseBuilder(
        instrumentationContext(), AppDatabase::class.java
    ).allowMainThreadQueries().build()

    private fun manager(db: AppDatabase): BackupDataManager {
        val context = instrumentationContext()
        return BackupDataManager(db, UserPreferencesRepository(context, SecurePreferencesManager(context)))
    }

    private fun instrumentationContext(): Context =
        InstrumentationRegistry.getInstrumentation().targetContext

    /**
     * The focused test command pushes the repository fixture to this fixed device path. Reading
     * it through the instrumentation shell keeps the JSON outside the test APK and avoids a
     * second, drifting copy.
     */
    private fun readPhase2Fixture(): BackupPayload {
        val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(
            "cat $PHASE2_FIXTURE_DEVICE_PATH"
        )
        val bytes = ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
        require(bytes.isNotEmpty()) {
            "Push test-fixtures/backup-v1/phase2-synthetic.json to $PHASE2_FIXTURE_DEVICE_PATH"
        }
        return BackupJsonCodec.decode(bytes.toString(Charsets.UTF_8))
    }

    private fun preview(payload: BackupPayload) = BackupDataManager.RestorePreview(
        payload, payload.manifest.appVersion, payload.manifest.createdAt,
        payload.manifest.categoryCount, payload.manifest.entryCount, payload.manifest.reviewLogCount
    )

    private fun payload(
        categories: List<BackupCategoryDto>,
        entries: List<BackupEntryDto>,
        logs: List<BackupReviewLogDto>
    ) = BackupPayload(
        BackupManifest(1, "2.1", 1, categories.size, entries.size, logs.size),
        categories, entries, logs
    )

    private fun entry(id: Long, categoryId: Long, language: String) = BackupEntryDto(
        id, "WORD", "text$id", "translation$id", null, categoryId, "[]", 50,
        2, 1, 123, 100, false, 4, 3, 10, 11, null, language, 2.5, 100, 2, 3, null
    )

    private fun categoryDto(category: Category) = BackupCategoryDto(
        category.id, category.name, category.isDefault, category.sortOrder, category.createdAt
    )

    private fun entryDto(entry: Entry) = BackupEntryDto(
        entry.id, entry.type.name, entry.text, entry.translation, entry.notes, entry.categoryId, entry.tags,
        entry.weight, entry.level, entry.streak, entry.nextReviewAt, entry.lastReviewedAt, entry.isMastered,
        entry.totalReviews, entry.correctReviews, entry.createdAt, entry.updatedAt, entry.phonetic,
        entry.targetLanguageCode, entry.easinessFactor, entry.currentInterval, entry.maxLevelReached, entry.lastGrade,
        entry.directCapturedAt
    )

    private fun logDto(log: ReviewLog) = BackupReviewLogDto(
        log.id, log.entryId, log.grade, log.levelBefore, log.levelAfter, log.reviewedAt,
        log.replayCount, log.isRevealed, log.scheduledDueAt
    )

    private companion object {
        const val PHASE2_FIXTURE_DEVICE_PATH = "/data/local/tmp/phraseecho-phase2-synthetic.json"
    }
}
