import Foundation
import SwiftData

extension PhraseStore {
    public func snapshot() throws -> StoreSnapshot {
        var value: StoreSnapshot?
        do {
            try modelContext.transaction {
                value = try readSnapshot()
            }
            return try unwrap(value)
        } catch {
            modelContext.rollback()
            throw error
        }
    }

    public func exportBackup(appVersion: String, createdAt: Int64) throws -> Data {
        var payload: BackupPayload?
        do {
            try modelContext.transaction {
                let snapshot = try readSnapshot()
                payload = BackupPayload(
                    manifest: BackupManifest(
                        formatVersion: BackupValidator.formatVersion,
                        appVersion: appVersion,
                        createdAt: createdAt,
                        categoryCount: snapshot.categories.count,
                        entryCount: snapshot.entries.count,
                        reviewLogCount: snapshot.reviewLogs.count
                    ),
                    categories: snapshot.categories.map(toWire),
                    entries: snapshot.entries.map(toWire),
                    reviewLogs: snapshot.reviewLogs.map(toWire)
                )
            }
            return try BackupCodec.encode(try unwrap(payload))
        } catch {
            modelContext.rollback()
            throw error
        }
    }

    public func restoreBackup(_ payload: BackupPayload) throws {
        try restoreBackup(payload, failurePoint: nil)
    }

    func restoreBackup(_ payload: BackupPayload, failurePoint: PhraseStoreFailurePoint? = nil) throws {
        try BackupValidator.validate(payload)
        do {
            try modelContext.transaction {
                let oldLogs = try modelContext.fetch(FetchDescriptor<ReviewLog>())
                let oldExposures = try modelContext.fetch(FetchDescriptor<RadioExposure>())
                let oldEntries = try modelContext.fetch(FetchDescriptor<Entry>())
                let oldCategories = try modelContext.fetch(FetchDescriptor<Category>())
                oldLogs.forEach(modelContext.delete)
                oldExposures.forEach(modelContext.delete)
                oldEntries.forEach(modelContext.delete)
                oldCategories.forEach(modelContext.delete)
                if failurePoint == .afterRestoreDeletes { throw PhraseStoreError.injectedFailure }

                var categoriesByID: [Int64: Category] = [:]
                for dto in payload.categories {
                    let category = Category(id: dto.id, name: dto.name, isDefault: dto.isDefault, sortOrder: dto.sortOrder, createdAt: dto.createdAt)
                    categoriesByID[dto.id] = category
                    modelContext.insert(category)
                }
                var entriesByID: [Int64: Entry] = [:]
                for dto in payload.entries {
                    guard let category = categoriesByID[dto.categoryId] else { throw PhraseStoreError.missingDefaultCategory }
                    let entry = Entry(
                        id: dto.id, type: dto.type, text: dto.text, translation: dto.translation,
                        notes: dto.notes, categoryId: dto.categoryId, tags: dto.tags, weight: dto.weight,
                        level: dto.level, streak: dto.streak, isMastered: dto.isMastered,
                        nextReviewAt: dto.nextReviewAt, lastReviewedAt: dto.lastReviewedAt,
                        totalReviews: dto.totalReviews, correctReviews: dto.correctReviews,
                        createdAt: dto.createdAt, updatedAt: dto.updatedAt, phonetic: dto.phonetic,
                        targetLanguageCode: dto.targetLanguageCode, easinessFactor: dto.easinessFactor,
                        currentInterval: dto.currentInterval, maxLevelReached: dto.maxLevelReached,
                        lastGrade: dto.lastGrade, category: category,
                        directCapturedAt: dto.directCapturedAt
                    )
                    entriesByID[dto.id] = entry
                    modelContext.insert(entry)
                }
                for dto in payload.reviewLogs {
                    guard let entry = entriesByID[dto.entryId] else { throw PhraseStoreError.entryNotFound(dto.entryId) }
                    modelContext.insert(ReviewLog(
                        id: dto.id, entryId: dto.entryId, grade: dto.grade,
                        levelBefore: dto.levelBefore, levelAfter: dto.levelAfter,
                        reviewedAt: dto.reviewedAt, replayCount: dto.replayCount,
                        isRevealed: dto.isRevealed, entry: entry,
                        scheduledDueAt: dto.scheduledDueAt
                    ))
                }
                if failurePoint == .afterRestoreInsertions { throw PhraseStoreError.injectedFailure }
                try modelContext.save()
            }
        } catch {
            modelContext.rollback()
            throw error
        }
    }

    /// Exports only the requested canonical learning language. The database
    /// order is stable and intentionally independent of CSV row insertion
    /// order: most recently updated first, then business ID descending.
    public func exportCSV(language: SupportedLanguage) throws -> Data {
        let languageCode = language.code
        let entries = try modelContext.fetch(FetchDescriptor<Entry>(
            predicate: #Predicate<Entry> { entry in entry.targetLanguageCode == languageCode },
            sortBy: [SortDescriptor(\.updatedAt, order: .reverse), SortDescriptor(\.id, order: .reverse)]
        ))
        guard !entries.isEmpty else { throw PhraseStoreError.emptyCSVExport }
        let categories = try modelContext.fetch(FetchDescriptor<Category>())
        let names = Dictionary(uniqueKeysWithValues: categories.map { ($0.id, $0.name) })
        let records = entries.map { entry in
            CSVRecord(entry: entrySnapshot(entry), categoryName: names[entry.categoryId] ?? "General")
        }
        return try CSVCodec.encode(records)
    }

    public func importCSV(records: [CSVRecord], skipped: Int, language: SupportedLanguage) throws -> CSVImportResult {
        try importCSV(records: records, skipped: skipped, language: language, failurePoint: nil)
    }

    internal func importCSV(
        records: [CSVRecord],
        skipped: Int,
        language: SupportedLanguage,
        failurePoint: PhraseStoreFailurePoint?
    ) throws -> CSVImportResult {
        guard !records.isEmpty else { throw PhraseStoreError.csvNoValidRecords }
        guard records.allSatisfy({ $0.targetLanguageCode == language.code }) else {
            throw PhraseStoreError.csvLanguageMismatch
        }

        var insertedCount = 0
        var updatedCount = 0
        do {
            try modelContext.transaction {
                var categories = try modelContext.fetch(FetchDescriptor<Category>())
                if !categories.contains(where: { $0.id == 1 && $0.isDefault == 1 }) {
                    guard !categories.contains(where: { $0.id == 1 }) else {
                        throw PhraseStoreError.missingDefaultCategory
                    }
                    let general = Category(id: 1, name: "General", isDefault: 1, sortOrder: 0, createdAt: records.map(\.createdAt).min() ?? 0)
                    modelContext.insert(general)
                    categories.append(general)
                }

                var categoriesByName: [String: Category] = [:]
                for category in categories.sorted(by: { $0.id < $1.id }) {
                    let key = categoryKey(category.name)
                    if categoriesByName[key] == nil { categoriesByName[key] = category }
                }
                var entries = try modelContext.fetch(FetchDescriptor<Entry>())
                var nextEntryID = entries.map(\.id).filter { $0 > 0 }.max() ?? 0
                for record in records {
                    let trimmedCategoryName = record.categoryName.trimmingCharacters(in: .whitespacesAndNewlines)
                    let categoryName = trimmedCategoryName.isEmpty ? "General" : trimmedCategoryName
                    let categoryKey = self.categoryKey(categoryName)
                    let category: Category
                    if let existingCategory = categoriesByName[categoryKey] {
                        category = existingCategory
                    } else {
                        // Category IDs are independent from entry IDs. Reuse
                        // the existing category allocator rather than sharing
                        // the entry high-water mark.
                        let nextCategoryID = try nextID(categories.map(\.id))
                        let maximumSortOrder = categories.map(\.sortOrder).max() ?? -1
                        guard maximumSortOrder < Int.max else { throw PhraseStoreError.idOverflow }
                        let created = Category(
                            id: nextCategoryID,
                            name: categoryName,
                            isDefault: 0,
                            sortOrder: maximumSortOrder + 1,
                            createdAt: record.createdAt
                        )
                        modelContext.insert(created)
                        categories.append(created)
                        categoriesByName[categoryKey] = created
                        category = created
                    }

                    let normalizedText = TextNormalizer.normalize(record.text)
                    let existing = entries.first {
                        $0.targetLanguageCode == language.code
                            && TextNormalizer.normalize($0.text) == normalizedText
                    }
                    let type = TextNormalizer.determineType(record.text).rawValue.uppercased()
                    if let existing {
                        existing.type = type
                        existing.text = record.text
                        existing.translation = record.translation
                        existing.notes = record.notes
                        existing.userAudioPath = nil
                        existing.ttsAudioPath = nil
                        existing.categoryId = category.id
                        existing.category = category
                        existing.tags = "[]"
                        existing.weight = record.weight
                        existing.level = record.level
                        existing.streak = record.streak
                        existing.isMastered = record.isMastered
                        existing.nextReviewAt = record.nextReviewAt
                        existing.lastReviewedAt = record.lastReviewedAt
                        existing.totalReviews = record.totalReviews
                        existing.correctReviews = record.correctReviews
                        existing.createdAt = record.createdAt
                        existing.updatedAt = record.updatedAt
                        existing.phonetic = record.phonetic
                        existing.targetLanguageCode = language.code
                        existing.easinessFactor = record.easinessFactor
                        existing.currentInterval = record.currentInterval
                        existing.maxLevelReached = record.maxLevelReached
                        existing.lastGrade = record.lastGrade
                        updatedCount += 1
                    } else {
                        guard nextEntryID < Int64.max else { throw PhraseStoreError.idOverflow }
                        nextEntryID += 1
                        let created = Entry(
                            id: nextEntryID,
                            type: type,
                            text: record.text,
                            translation: record.translation,
                            notes: record.notes,
                            userAudioPath: nil,
                            ttsAudioPath: nil,
                            categoryId: category.id,
                            tags: "[]",
                            weight: record.weight,
                            level: record.level,
                            streak: record.streak,
                            isMastered: record.isMastered,
                            nextReviewAt: record.nextReviewAt,
                            lastReviewedAt: record.lastReviewedAt,
                            totalReviews: record.totalReviews,
                            correctReviews: record.correctReviews,
                            createdAt: record.createdAt,
                            updatedAt: record.updatedAt,
                            phonetic: record.phonetic,
                            targetLanguageCode: language.code,
                            easinessFactor: record.easinessFactor,
                            currentInterval: record.currentInterval,
                            maxLevelReached: record.maxLevelReached,
                            lastGrade: record.lastGrade,
                            category: category
                        )
                        modelContext.insert(created)
                        entries.append(created)
                        insertedCount += 1
                    }
                }
                if failurePoint == .afterCSVImport { throw PhraseStoreError.injectedFailure }
                try modelContext.save()
            }
            return CSVImportResult(inserted: insertedCount, updated: updatedCount, skipped: max(skipped, 0))
        } catch {
            modelContext.rollback()
            throw error
        }
    }

    // MARK: - Private Backup & CSV Helpers

    private func categoryKey(_ name: String) -> String {
        name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }

    private func readSnapshot() throws -> StoreSnapshot {
        let categories = try modelContext.fetch(FetchDescriptor<Category>()).sorted { $0.id < $1.id }
        let entries = try modelContext.fetch(FetchDescriptor<Entry>()).sorted { $0.id < $1.id }
        let logs = try modelContext.fetch(FetchDescriptor<ReviewLog>()).sorted { $0.id < $1.id }
        return StoreSnapshot(
            categories: categories.map(categorySnapshot),
            entries: entries.map(entrySnapshot),
            reviewLogs: logs.map { ReviewLogSnapshot(id: $0.id, entryID: $0.entryId, grade: $0.grade, levelBefore: $0.levelBefore, levelAfter: $0.levelAfter, reviewedAt: $0.reviewedAt, replayCount: $0.replayCount, isRevealed: $0.isRevealed, scheduledDueAt: $0.scheduledDueAt) }
        )
    }

    private func toWire(_ category: CategorySnapshot) -> BackupCategoryDTO {
        BackupCategoryDTO(id: category.id, name: category.name, isDefault: category.isDefault, sortOrder: category.sortOrder, createdAt: category.createdAt)
    }

    private func toWire(_ entry: EntrySnapshot) -> BackupEntryDTO {
        BackupEntryDTO(id: entry.id, type: entry.type, text: entry.text, translation: entry.translation, notes: entry.notes, categoryId: entry.categoryID, tags: entry.tags, weight: entry.weight, level: entry.level, streak: entry.streak, nextReviewAt: entry.nextReviewAt, lastReviewedAt: entry.lastReviewedAt, isMastered: entry.isMastered, totalReviews: entry.totalReviews, correctReviews: entry.correctReviews, createdAt: entry.createdAt, updatedAt: entry.updatedAt, phonetic: entry.phonetic, targetLanguageCode: entry.targetLanguageCode, easinessFactor: entry.easinessFactor, currentInterval: entry.currentInterval, maxLevelReached: entry.maxLevelReached, lastGrade: entry.lastGrade, directCapturedAt: entry.directCapturedAt)
    }

    private func toWire(_ log: ReviewLogSnapshot) -> BackupReviewLogDTO {
        BackupReviewLogDTO(id: log.id, entryId: log.entryID, grade: log.grade, levelBefore: log.levelBefore, levelAfter: log.levelAfter, reviewedAt: log.reviewedAt, replayCount: log.replayCount, isRevealed: log.isRevealed, scheduledDueAt: log.scheduledDueAt)
    }

    private func unwrap<T>(_ value: T?) throws -> T {
        guard let value else { throw PhraseStoreError.missingDefaultCategory }
        return value
    }
}
