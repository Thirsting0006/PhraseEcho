import SwiftData

/// Device-local latest Radio exposure. It is intentionally excluded from the
/// JSON backup and does not participate in Entry.updatedAt.
@Model
public final class RadioExposure {
    #Index<RadioExposure>([\.lastHeardAt])

    @Attribute(.unique) public var entryId: Int64
    public var lastHeardAt: Int64

    public init(entryId: Int64, lastHeardAt: Int64) {
        self.entryId = entryId
        self.lastHeardAt = lastHeardAt
    }
}
