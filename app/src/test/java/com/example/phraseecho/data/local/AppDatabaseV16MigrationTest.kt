package com.example.phraseecho.data.local

import androidx.room.migration.Migration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class AppDatabaseV16MigrationTest {
    @Test
    fun `database should expose a v15 to v16 mastery repair migration`() {
        val migrationField = AppDatabase::class.java.declaredFields
            .firstOrNull { it.name == "MIGRATION_15_16" }

        assertNotNull(
            "AppDatabase.MIGRATION_15_16 is not declared yet",
            migrationField
        )
        assertEquals(Migration::class.java, migrationField!!.type)
    }
}
