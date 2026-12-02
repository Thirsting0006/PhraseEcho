/// Initial weighting rules shared by the Add persistence path.
public enum WeightCalculator {
    public static func calculate(text: String, type: EntryType) -> Int {
        switch type {
        case .sentence:
            return 60
        case .word:
            switch text.trimmingCharacters(in: .whitespacesAndNewlines).utf16.count {
            case ...5: return 70
            case 6...10: return 50
            default: return 30
            }
        }
    }
}
