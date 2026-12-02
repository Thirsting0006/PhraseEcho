package com.example.phraseecho.data.backup

/** Structural and data-safety validation for supported backups, not business-data auditing. */
object BackupValidator {
    const val LEGACY_FORMAT_VERSION = 1
    const val FORMAT_VERSION = 2
    const val MAX_BYTES = 64L * 1024L * 1024L

    fun validate(payload: BackupPayload) {
        val manifest = payload.manifest
        require(manifest.formatVersion == LEGACY_FORMAT_VERSION || manifest.formatVersion == FORMAT_VERSION) {
            "Unsupported backup format version"
        }
        require(manifest.categoryCount == payload.categories.size) { "Category count mismatch" }
        require(manifest.entryCount == payload.entries.size) { "Entry count mismatch" }
        require(manifest.reviewLogCount == payload.reviewLogs.size) { "Review log count mismatch" }
        require(payload.entries.isNotEmpty()) { "Backup contains no entries" }

        require(payload.categories.map { it.id }.all { it > 0L }) { "Category IDs must be positive" }
        require(payload.entries.map { it.id }.all { it > 0L }) { "Entry IDs must be positive" }
        require(payload.reviewLogs.map { it.id }.all { it > 0L }) { "Review log IDs must be positive" }
        require(payload.categories.map { it.id }.toSet().size == payload.categories.size) {
            "Duplicate category ID"
        }
        require(payload.entries.map { it.id }.toSet().size == payload.entries.size) {
            "Duplicate entry ID"
        }
        require(payload.reviewLogs.map { it.id }.toSet().size == payload.reviewLogs.size) {
            "Duplicate review log ID"
        }

        val general = payload.categories.filter { it.isDefault == 1 }
        require(general.size == 1 && general.single().id == 1L) {
            "Exactly Category(id=1) must be the default"
        }
        require(payload.categories.all { it.isDefault == 0 || it.isDefault == 1 }) {
            "Invalid category default flag"
        }

        val categoryIds = payload.categories.mapTo(HashSet()) { it.id }
        val entryIds = payload.entries.mapTo(HashSet()) { it.id }
        payload.entries.forEach { entry ->
            require(entry.type == "WORD" || entry.type == "SENTENCE") { "Invalid entry type" }
            require(entry.categoryId in categoryIds) { "Entry category foreign key is missing" }
            require(entry.easinessFactor.isFinite()) {
                "Invalid easiness factor"
            }
        }
        payload.reviewLogs.forEach { log ->
            require(log.entryId in entryIds) { "Review log entry foreign key is missing" }
        }
    }
}
