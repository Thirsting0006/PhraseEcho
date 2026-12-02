package com.example.phraseecho.data.backup

import kotlinx.serialization.SerializationException
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Compact strict JSON codec. Unknown keys and missing required keys are errors. */
@OptIn(ExperimentalSerializationApi::class)
object BackupJsonCodec {
    private val json = Json {
        encodeDefaults = true
        explicitNulls = true
        ignoreUnknownKeys = false
        isLenient = false
        allowSpecialFloatingPointValues = false
    }

    fun encode(payload: BackupPayload): String {
        BackupValidator.validate(payload)
        return when (payload.manifest.formatVersion) {
            BackupValidator.FORMAT_VERSION -> json.encodeToString(BackupPayload.serializer(), payload)
            BackupValidator.LEGACY_FORMAT_VERSION -> {
                require(payload.entries.all { it.directCapturedAt == null } && payload.reviewLogs.all { it.scheduledDueAt == null }) {
                    "v1 backup cannot contain EchoFlow v5 facts"
                }
                json.encodeToString(BackupPayloadV1.serializer(), payload.toV1())
            }
            else -> error("Unsupported backup format version")
        }
    }

    fun decode(text: String): BackupPayload {
        try {
            val formatVersion = json.parseToJsonElement(text).jsonObject
                .getValue("manifest").jsonObject
                .getValue("formatVersion").jsonPrimitive.int
            val payload = when (formatVersion) {
                BackupValidator.FORMAT_VERSION -> json.decodeFromString(BackupPayload.serializer(), text)
                BackupValidator.LEGACY_FORMAT_VERSION -> json.decodeFromString(BackupPayloadV1.serializer(), text).toCurrent()
                else -> throw IllegalArgumentException("Unsupported backup format version")
            }
            BackupValidator.validate(payload)
            return payload
        } catch (error: SerializationException) {
            throw IllegalArgumentException("Invalid backup JSON", error)
        } catch (error: IllegalArgumentException) {
            throw error
        } catch (error: Exception) {
            throw IllegalArgumentException("Invalid backup JSON", error)
        }
    }

    fun encodedBytes(payload: BackupPayload): ByteArray = encode(payload).toByteArray(Charsets.UTF_8)

    @Serializable
    private data class BackupEntryV1(
        val id: Long,
        val type: String,
        val text: String,
        val translation: String,
        val notes: String?,
        val categoryId: Long,
        val tags: String,
        val weight: Int,
        val level: Int,
        val streak: Int,
        val nextReviewAt: Long,
        val lastReviewedAt: Long,
        val isMastered: Boolean,
        val totalReviews: Int,
        val correctReviews: Int,
        val createdAt: Long,
        val updatedAt: Long,
        val phonetic: String?,
        val targetLanguageCode: String,
        val easinessFactor: Double,
        val currentInterval: Long,
        val maxLevelReached: Int,
        val lastGrade: Int?
    )

    @Serializable
    private data class BackupReviewLogV1(
        val id: Long,
        val entryId: Long,
        val grade: Int,
        val levelBefore: Int,
        val levelAfter: Int,
        val reviewedAt: Long,
        val replayCount: Int,
        val isRevealed: Boolean
    )

    @Serializable
    private data class BackupPayloadV1(
        val manifest: BackupManifest,
        val categories: List<BackupCategoryDto>,
        val entries: List<BackupEntryV1>,
        val reviewLogs: List<BackupReviewLogV1>
    )

    private fun BackupPayload.toV1() = BackupPayloadV1(
        manifest = manifest,
        categories = categories,
        entries = entries.map {
            BackupEntryV1(
                it.id, it.type, it.text, it.translation, it.notes, it.categoryId, it.tags, it.weight,
                it.level, it.streak, it.nextReviewAt, it.lastReviewedAt, it.isMastered, it.totalReviews,
                it.correctReviews, it.createdAt, it.updatedAt, it.phonetic, it.targetLanguageCode,
                it.easinessFactor, it.currentInterval, it.maxLevelReached, it.lastGrade
            )
        },
        reviewLogs = reviewLogs.map {
            BackupReviewLogV1(
                it.id, it.entryId, it.grade, it.levelBefore, it.levelAfter, it.reviewedAt,
                it.replayCount, it.isRevealed
            )
        }
    )

    private fun BackupPayloadV1.toCurrent() = BackupPayload(
        manifest = manifest,
        categories = categories,
        entries = entries.map {
            BackupEntryDto(
                it.id, it.type, it.text, it.translation, it.notes, it.categoryId, it.tags, it.weight,
                it.level, it.streak, it.nextReviewAt, it.lastReviewedAt, it.isMastered, it.totalReviews,
                it.correctReviews, it.createdAt, it.updatedAt, it.phonetic, it.targetLanguageCode,
                it.easinessFactor, it.currentInterval, it.maxLevelReached, it.lastGrade, null
            )
        },
        reviewLogs = reviewLogs.map {
            BackupReviewLogDto(
                it.id, it.entryId, it.grade, it.levelBefore, it.levelAfter, it.reviewedAt,
                it.replayCount, it.isRevealed, null
            )
        }
    )
}
