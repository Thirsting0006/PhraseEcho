package com.example.phraseecho.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.data.local.entity.ReviewLog
import com.example.phraseecho.domain.EntryType
import kotlinx.coroutines.runBlocking
import android.database.sqlite.SQLiteConstraintException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AppDatabaseV14BehaviorTest {

    private var database: AppDatabase? = null

    @After
    fun closeDatabase() {
        database?.close()
        database = null
    }

    private val instrumentationContext: Context
        get() = InstrumentationRegistry.getInstrumentation().context

    @Test
    fun duplicateExplicitEntryIdShouldPreserveEntryAndReviewLogs() = runBlocking {
        val context = instrumentationContext
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val entryDao = database!!.entryDao()
        val reviewLogDao = database!!.reviewLogDao()
        database!!.categoryDao().insert(
            Category(id = 1, name = "General", isDefault = 1)
        )
        val original = Entry(
            id = 42,
            type = EntryType.WORD,
            text = "original",
            translation = "原始",
            weight = 50
        )
        val reviewLog = ReviewLog(
            entryId = original.id,
            grade = 3,
            levelBefore = 1,
            levelAfter = 2
        )

        entryDao.insert(original)
        reviewLogDao.insert(reviewLog)

        assertThrows(SQLiteConstraintException::class.java) {
            runBlocking {
                entryDao.insert(original.copy(text = "replacement", translation = "替换"))
            }
        }

        assertEquals(original, entryDao.getById(original.id))
        val logs = reviewLogDao.getByEntryId(original.id)
        assertEquals(1, logs.size)
        assertEquals(reviewLog.entryId, logs.single().entryId)
        assertEquals(reviewLog.grade, logs.single().grade)
    }

    @Test
    fun newInMemoryDatabaseCreatesGeneralCategoryByCallback() = runBlocking {
        database = Room.inMemoryDatabaseBuilder(instrumentationContext, AppDatabase::class.java)
            .addCallback(AppDatabase.DEFAULT_CATEGORY_CALLBACK)
            .allowMainThreadQueries()
            .build()

        val category = database!!.categoryDao().getById(1)

        requireNotNull(category)
        assertEquals("General", category.name)
        assertEquals(1, category.isDefault)
    }
}
