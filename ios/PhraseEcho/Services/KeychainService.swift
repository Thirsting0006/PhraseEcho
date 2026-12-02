import Foundation
import Security

public enum KeychainServiceError: Error, Equatable, Sendable {
    case unexpectedStatus(OSStatus)
    case invalidStoredValue
}
/// The single credential boundary used by Phase6. It stores only the
/// OpenRouter API key in Keychain; no UserDefaults or build-time fallback is
/// involved.
public final class KeychainService: @unchecked Sendable {
    public static let defaultService = "com.thirsting0006.phraseecho"
    public static let defaultAccount = "openrouter-api-key"

    private let service: String
    private let account: String

    public init(service: String = KeychainService.defaultService,
                account: String = KeychainService.defaultAccount) {
        self.service = service
        self.account = account
    }

    public func readAPIKey() throws -> String? {
        var query = baseQuery()
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne

        var result: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess else { throw KeychainServiceError.unexpectedStatus(status) }
        guard let data = result as? Data, let value = String(data: data, encoding: .utf8) else {
            throw KeychainServiceError.invalidStoredValue
        }
        return value
    }

    public func saveAPIKey(_ value: String) throws {
        if value.isEmpty {
            try deleteAPIKey()
            return
        }
        let data = Data(value.utf8)
        let query = baseQuery()
        let attributes: [String: Any] = [kSecValueData as String: data]
        let updateStatus = SecItemUpdate(query as CFDictionary, attributes as CFDictionary)
        if updateStatus == errSecSuccess { return }
        guard updateStatus == errSecItemNotFound else {
            throw KeychainServiceError.unexpectedStatus(updateStatus)
        }

        var addQuery = query
        addQuery[kSecValueData as String] = data
        let addStatus = SecItemAdd(addQuery as CFDictionary, nil)
        guard addStatus == errSecSuccess else {
            // A concurrent writer may have created the item between update and
            // add; surface all other statuses instead of silently falling back.
            if addStatus == errSecDuplicateItem {
                let retry = SecItemUpdate(query as CFDictionary, attributes as CFDictionary)
                guard retry == errSecSuccess else { throw KeychainServiceError.unexpectedStatus(retry) }
                return
            }
            throw KeychainServiceError.unexpectedStatus(addStatus)
        }
    }

    public func deleteAPIKey() throws {
        let status = SecItemDelete(baseQuery() as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else {
            throw KeychainServiceError.unexpectedStatus(status)
        }
    }

    private func baseQuery() -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account
        ]
    }
}
