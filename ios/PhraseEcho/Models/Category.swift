import SwiftData

/// A user-visible learning category. `id` is the stable cross-platform business ID.
@Model
public final class Category {
    @Attribute(.unique) public var id: Int64
    public var name: String
    /// Wire-compatible 0/1 flag. Category id 1 is the only permitted default.
    public var isDefault: Int
    public var sortOrder: Int
    public var createdAt: Int64

    @Relationship(deleteRule: .nullify, inverse: \Entry.category)
    public var entries: [Entry] = []

    public init(
        id: Int64,
        name: String,
        isDefault: Int = 0,
        sortOrder: Int = 0,
        createdAt: Int64
    ) {
        self.id = id
        self.name = name
        self.isDefault = isDefault
        self.sortOrder = sortOrder
        self.createdAt = createdAt
    }
}
