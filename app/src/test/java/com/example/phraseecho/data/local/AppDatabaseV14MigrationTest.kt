package com.example.phraseecho.data.local

import androidx.room.migration.Migration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class AppDatabaseV14MigrationTest {

    @Test
    fun `database should expose a v13 to v14 migration`() {
        val migrationField = AppDatabase::class.java.declaredFields
            .firstOrNull { it.name == "MIGRATION_13_14" }

        assertNotNull(
            "AppDatabase.MIGRATION_13_14 is not declared yet",
            migrationField
        )
        assertEquals(Migration::class.java, migrationField!!.type)
    }

    @Test
    fun `database should expose the default category callback for builder registration`() {
        val callbackField = AppDatabase::class.java.declaredFields
            .firstOrNull { it.name == "DEFAULT_CATEGORY_CALLBACK" }

        assertNotNull(
            "AppDatabase.DEFAULT_CATEGORY_CALLBACK is not declared yet",
            callbackField
        )
    }
}
