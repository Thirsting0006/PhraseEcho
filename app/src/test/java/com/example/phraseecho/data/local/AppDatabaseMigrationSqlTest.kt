package com.example.phraseecho.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

class AppDatabaseMigrationSqlTest {

    /**
     * Captures execSQL calls only. This is a static SQL contract test and does not execute SQLite.
     */
    private fun createSqlCapturingDb(recordedSql: MutableList<String>): SupportSQLiteDatabase {
        return Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args?.isNotEmpty() == true && args[0] is String) {
                recordedSql += args[0] as String
                return@newProxyInstance null
            }

            // Minimal defaults for uncalled methods
            when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                java.lang.Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                java.lang.Float.TYPE -> 0f
                java.lang.Double.TYPE -> 0.0
                java.lang.Short.TYPE -> 0.toShort()
                java.lang.Byte.TYPE -> 0.toByte()
                java.lang.Character.TYPE -> 0.toChar()
                else -> null
            }
        } as SupportSQLiteDatabase
    }

    @Test
    fun `v11 to v12 static SQL contract should emit exact statements in order`() {
        val sql = mutableListOf<String>()
        val db = createSqlCapturingDb(sql)

        AppDatabase.MIGRATION_11_12.migrate(db)

        assertEquals(
            listOf(
                "ALTER TABLE entries \nADD COLUMN lastGrade INTEGER DEFAULT NULL",
                "UPDATE entries \nSET lastGrade = (\n    SELECT grade \n    FROM review_logs \n    WHERE review_logs.entryId = entries.id \n    ORDER BY reviewedAt DESC \n    LIMIT 1\n)\nWHERE totalReviews > 0",
                "CREATE INDEX IF NOT EXISTS idx_lastgrade \nON entries(lastGrade)",
                "CREATE INDEX IF NOT EXISTS idx_current_interval \nON entries(currentInterval)",
                "CREATE INDEX IF NOT EXISTS idx_nextreview_mastered \nON entries(nextReviewAt, isMastered)"
            ),
            sql
        )
    }

    @Test
    fun `v12 to v13 static SQL contract should emit exact statement`() {
        val sql = mutableListOf<String>()
        val db = createSqlCapturingDb(sql)

        AppDatabase.MIGRATION_12_13.migrate(db)

        assertEquals(
            listOf(
                "CREATE INDEX IF NOT EXISTS idx_reviewlogs_entry_time \nON review_logs(entryId, reviewedAt)"
            ),
            sql
        )
    }

    @Test
    fun `v15 to v16 should repair only the persisted mastery flag`() {
        val sql = mutableListOf<String>()
        val db = createSqlCapturingDb(sql)

        AppDatabase.MIGRATION_15_16.migrate(db)

        assertEquals(
            listOf(
                "UPDATE entries\n" +
                    "SET isMastered = CASE\n" +
                    "    WHEN maxLevelReached >= 4\n" +
                    "     AND totalReviews > 0\n" +
                    "     AND correctReviews * 10 >= totalReviews * 7\n" +
                    "     AND easinessFactor >= 2.3\n" +
                    "    THEN 1\n" +
                    "    ELSE 0\n" +
                    "END"
            ),
            sql
        )
    }

    @Test
    fun `v16 to v17 should add only nullable EchoFlow v5 fact columns`() {
        val sql = mutableListOf<String>()
        val db = createSqlCapturingDb(sql)

        AppDatabase.MIGRATION_16_17.migrate(db)

        assertEquals(
            listOf(
                "ALTER TABLE entries ADD COLUMN directCapturedAt INTEGER DEFAULT NULL",
                "ALTER TABLE review_logs ADD COLUMN scheduledDueAt INTEGER DEFAULT NULL"
            ),
            sql
        )
    }

    @Test
    fun `v17 to v18 should add bounded Radio exposure state`() {
        val sql = mutableListOf<String>()
        val db = createSqlCapturingDb(sql)

        AppDatabase.MIGRATION_17_18.migrate(db)

        assertEquals(
            listOf(
                "CREATE TABLE IF NOT EXISTS radio_exposures (\n" +
                    "    entryId INTEGER NOT NULL,\n" +
                    "    lastHeardAt INTEGER NOT NULL,\n" +
                    "    PRIMARY KEY(entryId),\n" +
                    "    FOREIGN KEY(entryId) REFERENCES entries(id)\n" +
                    "        ON UPDATE NO ACTION ON DELETE CASCADE\n" +
                    ")",
                "CREATE INDEX IF NOT EXISTS idx_radio_exposures_last_heard ON radio_exposures(lastHeardAt)"
            ),
            sql
        )
    }
}
