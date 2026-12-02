import Foundation

public enum CSVCodecError: Error, Equatable, Sendable {
    case invalidUTF8
    case malformedCSV
    case invalidHeader
    case invalidValue
    case languageMismatch
    case noValidRecords
}

/// A platform-neutral CSV row. Paths are retained as nil by the import
/// contract and are always emitted as empty columns; tags are similarly fixed
/// to the frozen empty-array representation on import.
public struct CSVRecord: Equatable, Sendable {
    public let type: String
    public let text: String
    public let phonetic: String?
    public let translation: String
    public let notes: String?
    public let tags: String
    public let categoryName: String
    public let weight: Int
    public let level: Int
    public let streak: Int
    public let isMastered: Bool
    public let nextReviewAt: Int64
    public let lastReviewedAt: Int64
    public let totalReviews: Int
    public let correctReviews: Int
    public let createdAt: Int64
    public let updatedAt: Int64
    public let targetLanguageCode: String
    public let userAudioPath: String?
    public let ttsAudioPath: String?
    public let easinessFactor: Double
    public let currentInterval: Int64
    public let maxLevelReached: Int
    public let lastGrade: Int?

    public init(
        type: String,
        text: String,
        phonetic: String?,
        translation: String,
        notes: String?,
        categoryName: String,
        weight: Int,
        level: Int,
        streak: Int,
        isMastered: Bool,
        nextReviewAt: Int64,
        lastReviewedAt: Int64,
        totalReviews: Int,
        correctReviews: Int,
        createdAt: Int64,
        updatedAt: Int64,
        targetLanguageCode: String,
        easinessFactor: Double,
        currentInterval: Int64,
        maxLevelReached: Int,
        lastGrade: Int?,
        userAudioPath: String? = nil,
        ttsAudioPath: String? = nil,
        tags: String = "[]"
    ) {
        self.type = type.uppercased()
        self.text = text
        self.phonetic = phonetic
        self.translation = translation
        self.notes = notes
        self.tags = tags
        self.categoryName = categoryName
        self.weight = weight
        self.level = level
        self.streak = streak
        self.isMastered = isMastered
        self.nextReviewAt = nextReviewAt
        self.lastReviewedAt = lastReviewedAt
        self.totalReviews = totalReviews
        self.correctReviews = correctReviews
        self.createdAt = createdAt
        self.updatedAt = updatedAt
        self.targetLanguageCode = targetLanguageCode
        self.userAudioPath = userAudioPath
        self.ttsAudioPath = ttsAudioPath
        self.easinessFactor = easinessFactor
        self.currentInterval = currentInterval
        self.maxLevelReached = maxLevelReached
        self.lastGrade = lastGrade
    }

    public init(entry: EntrySnapshot, categoryName: String) {
        self.init(
            type: entry.type, text: entry.text, phonetic: entry.phonetic,
            translation: entry.translation, notes: entry.notes,
            categoryName: categoryName, weight: entry.weight, level: entry.level,
            streak: entry.streak, isMastered: entry.isMastered,
            nextReviewAt: entry.nextReviewAt, lastReviewedAt: entry.lastReviewedAt,
            totalReviews: entry.totalReviews, correctReviews: entry.correctReviews,
            createdAt: entry.createdAt, updatedAt: entry.updatedAt,
            targetLanguageCode: entry.targetLanguageCode,
            easinessFactor: entry.easinessFactor, currentInterval: entry.currentInterval,
            maxLevelReached: entry.maxLevelReached, lastGrade: entry.lastGrade,
            tags: entry.tags
        )
    }
}

public struct CSVParseResult: Equatable, Sendable {
    public let records: [CSVRecord]
    public let skippedCount: Int

    public init(records: [CSVRecord], skippedCount: Int) {
        self.records = records
        self.skippedCount = skippedCount
    }
}

/// RFC 4180 codec for the stable, 24-column PhraseEcho CSV format.
public enum CSVCodec {
    public static let header = "type,text,phonetic,translation,notes,tags,categoryName,weight,level,streak,isMastered,nextReviewAt,lastReviewedAt,totalReviews,correctReviews,createdAt,updatedAt,targetLanguageCode,userAudioPath,ttsAudioPath,easinessFactor,currentInterval,maxLevelReached,lastGrade"
    public static let columnCount = 24

    public static func encode(_ records: [CSVRecord]) throws -> Data {
        var output = header + "\r\n"
        for record in records {
            let fields: [String] = [
                record.type,
                record.text,
                record.phonetic ?? "",
                record.translation,
                record.notes ?? "",
                record.tags,
                record.categoryName,
                String(record.weight),
                String(record.level),
                String(record.streak),
                record.isMastered ? "true" : "false",
                String(record.nextReviewAt),
                String(record.lastReviewedAt),
                String(record.totalReviews),
                String(record.correctReviews),
                String(record.createdAt),
                String(record.updatedAt),
                record.targetLanguageCode,
                "",
                "",
                String(record.easinessFactor),
                String(record.currentInterval),
                String(record.maxLevelReached),
                record.lastGrade.map(String.init) ?? ""
            ]
            output += fields.map(escape).joined(separator: ",") + "\r\n"
        }
        guard let data = output.data(using: .utf8) else { throw CSVCodecError.invalidUTF8 }
        return data
    }

    public static func decode(_ data: Data, currentLanguage: SupportedLanguage) throws -> CSVParseResult {
        guard let source = String(data: data, encoding: .utf8) else { throw CSVCodecError.invalidUTF8 }
        let rows = try parseRows(source)
        guard let first = rows.first else { throw CSVCodecError.noValidRecords }
        var headerRow = first
        if let firstValue = headerRow.first, firstValue.first == "\u{FEFF}" {
            headerRow[0] = String(firstValue.dropFirst())
        }
        guard headerRow == header.split(separator: ",", omittingEmptySubsequences: false).map(String.init) else {
            throw CSVCodecError.invalidHeader
        }

        var records: [CSVRecord] = []
        var skipped = 0
        for row in rows.dropFirst() {
            if row.count == 1 && row[0].isEmpty { continue }
            guard (20...24).contains(row.count) else { skipped += 1; continue }
            do {
                if let explicit = value(row, 17) {
                    let normalizedLanguage = explicit.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !normalizedLanguage.isEmpty, normalizedLanguage != currentLanguage.code {
                        throw CSVCodecError.languageMismatch
                    }
                }
                records.append(try makeRecord(row, currentLanguage: currentLanguage))
            } catch let error as CSVCodecError where error == .languageMismatch {
                throw error
            } catch {
                skipped += 1
            }
        }
        guard !records.isEmpty else { throw CSVCodecError.noValidRecords }
        return CSVParseResult(records: records, skippedCount: skipped)
    }

    private static func makeRecord(_ row: [String], currentLanguage: SupportedLanguage) throws -> CSVRecord {
        let text = value(row, 1) ?? ""
        guard !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { throw CSVCodecError.invalidValue }
        let type = TextNormalizer.determineType(text).rawValue.uppercased()
        let weight = try requiredInt(row, 7)
        let level = try requiredInt(row, 8)
        let streak = try requiredInt(row, 9)
        let nextReviewAt = try requiredInt64(row, 11)
        let lastReviewedAt = try requiredInt64(row, 12)
        let totalReviews = try requiredInt(row, 13)
        let correctReviews = try requiredInt(row, 14)
        let createdAt = try requiredInt64(row, 15)
        let updatedAt = try requiredInt64(row, 16)
        let isMastered = try bool(row, 10)
        let easinessFactor = try optionalDouble(row, 20, default: 2.5)
        let currentInterval = try optionalInt64(row, 21, default: 0)
        let maxLevelReached = try optionalInt(row, 22, default: level)
        let lastGrade = try optionalInt(row, 23)
        guard easinessFactor.isFinite else { throw CSVCodecError.invalidValue }
        return CSVRecord(
            type: type,
            text: text,
            phonetic: optionalString(row, 2),
            translation: value(row, 3) ?? "",
            notes: optionalString(row, 4),
            categoryName: trimmedOptionalString(row, 6) ?? "General",
            weight: weight,
            level: level,
            streak: streak,
            isMastered: isMastered,
            nextReviewAt: nextReviewAt,
            lastReviewedAt: lastReviewedAt,
            totalReviews: totalReviews,
            correctReviews: correctReviews,
            createdAt: createdAt,
            updatedAt: updatedAt,
            targetLanguageCode: trimmedOptionalString(row, 17) ?? currentLanguage.code,
            easinessFactor: easinessFactor,
            currentInterval: currentInterval,
            maxLevelReached: maxLevelReached,
            lastGrade: lastGrade,
            userAudioPath: nil,
            ttsAudioPath: nil,
            tags: "[]"
        )
    }

    private static func parseRows(_ source: String) throws -> [[String]] {
        var rows: [[String]] = []
        var row: [String] = []
        var fieldScalars: [Unicode.Scalar] = []
        var inQuotes = false
        var afterClosingQuote = false
        let scalars = Array(source.unicodeScalars)
        var index = 0

        func fieldString() -> String { String(String.UnicodeScalarView(fieldScalars)) }
        func finishField() {
            row.append(fieldString())
            fieldScalars.removeAll(keepingCapacity: true)
            afterClosingQuote = false
        }
        func finishRow() {
            finishField()
            rows.append(row)
            row.removeAll(keepingCapacity: true)
        }

        while index < scalars.count {
            let scalar = scalars[index]
            if inQuotes {
                if scalar == "\"" {
                    if index + 1 < scalars.count && scalars[index + 1] == "\"" {
                        fieldScalars.append("\"")
                        index += 2
                        continue
                    }
                    inQuotes = false
                    afterClosingQuote = true
                } else {
                    fieldScalars.append(scalar)
                }
                index += 1
                continue
            }

            if scalar == "\"" {
                guard fieldScalars.isEmpty else { throw CSVCodecError.malformedCSV }
                inQuotes = true
                afterClosingQuote = false
            } else if scalar == "," {
                finishField()
            } else if scalar == "\r" || scalar == "\n" {
                if scalar == "\r", index + 1 < scalars.count, scalars[index + 1] == "\n" { index += 1 }
                finishRow()
            } else {
                guard !afterClosingQuote else { throw CSVCodecError.malformedCSV }
                fieldScalars.append(scalar)
            }
            index += 1
        }
        guard !inQuotes else { throw CSVCodecError.malformedCSV }
        if !row.isEmpty || !fieldScalars.isEmpty || afterClosingQuote { finishRow() }
        return rows
    }

    private static func escape(_ value: String) -> String {
        let requiresQuoting = value.unicodeScalars.contains {
            $0 == "," || $0 == "\"" || $0 == "\r" || $0 == "\n"
        }
        guard requiresQuoting else { return value }
        return "\"" + value.replacingOccurrences(of: "\"", with: "\"\"") + "\""
    }

    private static func value(_ row: [String], _ index: Int) -> String? {
        guard index < row.count else { return nil }
        return row[index]
    }

    private static func optionalString(_ row: [String], _ index: Int) -> String? {
        guard let value = value(row, index), !value.isEmpty else { return nil }
        return value
    }

    private static func trimmedOptionalString(_ row: [String], _ index: Int) -> String? {
        guard let value = value(row, index) else { return nil }
        let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }

    private static func requiredInt(_ row: [String], _ index: Int) throws -> Int {
        guard let raw = trimmedOptionalString(row, index), let parsed = Int64(raw),
              parsed >= Int64(Int32.min), parsed <= Int64(Int32.max)
        else { throw CSVCodecError.invalidValue }
        return Int(parsed)
    }

    private static func requiredInt64(_ row: [String], _ index: Int) throws -> Int64 {
        guard let raw = trimmedOptionalString(row, index), let parsed = Int64(raw) else { throw CSVCodecError.invalidValue }
        return parsed
    }

    private static func optionalInt(_ row: [String], _ index: Int) throws -> Int? {
        guard let raw = trimmedOptionalString(row, index) else { return nil }
        guard let parsed = Int64(raw), parsed >= Int64(Int32.min), parsed <= Int64(Int32.max)
        else { throw CSVCodecError.invalidValue }
        return Int(parsed)
    }

    private static func optionalInt(_ row: [String], _ index: Int, default defaultValue: Int) throws -> Int {
        try optionalInt(row, index) ?? defaultValue
    }

    private static func optionalInt64(_ row: [String], _ index: Int, default defaultValue: Int64) throws -> Int64 {
        guard let raw = trimmedOptionalString(row, index) else { return defaultValue }
        guard let parsed = Int64(raw) else { throw CSVCodecError.invalidValue }
        return parsed
    }

    private static func optionalDouble(_ row: [String], _ index: Int, default defaultValue: Double) throws -> Double {
        guard let raw = trimmedOptionalString(row, index) else { return defaultValue }
        guard let parsed = Double(raw), parsed.isFinite else { throw CSVCodecError.invalidValue }
        return parsed
    }

    private static func bool(_ row: [String], _ index: Int) throws -> Bool {
        guard let raw = trimmedOptionalString(row, index) else { return false }
        switch raw.lowercased() {
        case "true", "1": return true
        case "false", "0": return false
        default: throw CSVCodecError.invalidValue
        }
    }
}
