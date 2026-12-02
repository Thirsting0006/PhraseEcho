package com.example.phraseecho.data.backup

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupCodecTest {
    private val category = BackupCategoryDto(1, "General", 1, 0, 10)
    private val entry = BackupEntryDto(
        id = 7,
        type = "WORD",
        text = "hello",
        translation = "hola",
        notes = null,
        categoryId = 1,
        tags = "[]",
        weight = 50,
        level = 1,
        streak = 0,
        nextReviewAt = 0,
        lastReviewedAt = 0,
        isMastered = false,
        totalReviews = 3,
        correctReviews = 2,
        createdAt = 10,
        updatedAt = 11,
        phonetic = null,
        targetLanguageCode = "en-US",
        easinessFactor = 2.5,
        currentInterval = 0,
        maxLevelReached = 1,
        lastGrade = 3,
        directCapturedAt = 9
    )

    private val payload = BackupPayload(
        manifest = BackupManifest(
            formatVersion = 2,
            appVersion = "2.1",
            createdAt = 12,
            categoryCount = 1,
            entryCount = 1,
            reviewLogCount = 0
        ),
        categories = listOf(category),
        entries = listOf(entry),
        reviewLogs = emptyList()
    )

    @Test
    fun `round trip keeps compact JSON payload`() {
        val json = BackupJsonCodec.encode(payload)
        assertEquals(payload, BackupJsonCodec.decode(json))
        assert(!json.contains(" "))
        assert(json.contains("\"directCapturedAt\":9"))
    }

    @Test
    fun `v2 requires explicit nullable EchoFlow facts`() {
        val withLog = payload.copy(
            manifest = payload.manifest.copy(reviewLogCount = 1),
            reviewLogs = listOf(BackupReviewLogDto(11, 7, 3, 1, 2, 12, 0, false, 10))
        )
        val json = BackupJsonCodec.encode(withLog)
        assertThrows(IllegalArgumentException::class.java) {
            BackupJsonCodec.decode(json.replace(",\"directCapturedAt\":9", ""))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupJsonCodec.decode(json.replace(",\"scheduledDueAt\":10", ""))
        }
    }

    @Test
    fun `v1 decodes with absent EchoFlow facts as null`() {
        val withLog = payload.copy(
            manifest = payload.manifest.copy(reviewLogCount = 1),
            reviewLogs = listOf(BackupReviewLogDto(11, 7, 3, 1, 2, 12, 0, false, 10))
        )
        val v1 = BackupJsonCodec.encode(withLog).replace("\"formatVersion\":2", "\"formatVersion\":1")
            .replace(",\"directCapturedAt\":9", "")
            .replace(",\"scheduledDueAt\":10", "")
        val decoded = BackupJsonCodec.decode(v1)
        assertEquals(1, decoded.manifest.formatVersion)
        assertEquals(null, decoded.entries.single().directCapturedAt)
        assertEquals(null, decoded.reviewLogs.single().scheduledDueAt)
        assertThrows(IllegalArgumentException::class.java) {
            BackupJsonCodec.encode(withLog.copy(manifest = withLog.manifest.copy(formatVersion = 1)))
        }
    }

    @Test
    fun `shared v2 fixture round trips with EchoFlow facts`() {
        val source = File("../test-fixtures/backup-v2/echoflow-v5-synthetic.json").readText()
        val decoded = BackupJsonCodec.decode(source)

        assertEquals(2, decoded.manifest.formatVersion)
        assertEquals(1_700_000_000_000, decoded.entries.first().directCapturedAt)
        assertEquals(1_700_000_400_000, decoded.reviewLogs.first().scheduledDueAt)
        assertEquals(decoded, BackupJsonCodec.decode(BackupJsonCodec.encode(decoded)))
    }

    @Test
    fun `unknown and missing fields are rejected`() {
        val json = BackupJsonCodec.encode(payload)
        assertThrows(IllegalArgumentException::class.java) {
            BackupJsonCodec.decode(json.replace("\"entries\":", "\"unknown\":0,\"entries\":"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupJsonCodec.decode(json.replace(",\"reviewLogs\":[]", ""))
        }
    }

    @Test
    fun `validator enforces counts IDs and foreign keys`() {
        BackupValidator.validate(payload)
        assertThrows(IllegalArgumentException::class.java) {
            BackupValidator.validate(payload.copy(manifest = payload.manifest.copy(entryCount = 2)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupValidator.validate(payload.copy(entries = listOf(entry.copy(id = 0))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupValidator.validate(payload.copy(entries = listOf(entry.copy(categoryId = 9))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupValidator.validate(
                payload.copy(
                    categories = listOf(category.copy(id = 2)),
                    entries = listOf(entry.copy(categoryId = 2))
                )
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupValidator.validate(
                payload.copy(
                    categories = listOf(category, BackupCategoryDto(2, "Other", 2, 0, 10)),
                    manifest = payload.manifest.copy(categoryCount = 2)
                )
            )
        }
    }

    @Test
    fun `validator permits review count mismatch`() {
        BackupValidator.validate(payload.copy(entries = listOf(entry.copy(totalReviews = 99))))
    }

    @Test
    fun `validator permits persisted values outside business ranges`() {
        val historicalPayload = payload.copy(
            categories = listOf(category.copy(name = "历史默认分类", sortOrder = -1, createdAt = -1)),
            entries = listOf(
                entry.copy(
                    weight = 0,
                    level = 0,
                    streak = -1,
                    nextReviewAt = -1,
                    lastReviewedAt = -1,
                    totalReviews = -1,
                    correctReviews = 3,
                    createdAt = -1,
                    updatedAt = -1,
                    targetLanguageCode = "xx",
                    easinessFactor = 1.2,
                    currentInterval = -1,
                    maxLevelReached = 0,
                    lastGrade = 0
                )
            ),
            reviewLogs = listOf(BackupReviewLogDto(11, 7, 0, 0, 0, -1, -1, false, null)),
            manifest = payload.manifest.copy(
                appVersion = "",
                createdAt = -1,
                reviewLogCount = 1
            )
        )

        val restoredPayload = BackupJsonCodec.decode(BackupJsonCodec.encode(historicalPayload))
        assertEquals(historicalPayload, restoredPayload)
        BackupValidator.validate(restoredPayload)
    }

    @Test
    fun `validator rejects invalid type non finite factor and empty entries`() {
        assertThrows(IllegalArgumentException::class.java) {
            BackupValidator.validate(payload.copy(entries = listOf(entry.copy(type = "UNKNOWN"))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupValidator.validate(payload.copy(entries = listOf(entry.copy(easinessFactor = Double.NaN))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupValidator.validate(payload.copy(entries = emptyList(), manifest = payload.manifest.copy(entryCount = 0)))
        }
    }
}
