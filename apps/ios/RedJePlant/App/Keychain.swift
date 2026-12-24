import Foundation
import RJPCore
import Security

/// The plant code and its keys, in the keychain of this phone: readable after its first unlock, never in a backup and never
/// in iCloud.
nonisolated struct Keychain: SyncSecrets {
    struct Refused: Error { let status: OSStatus }

    private var item: [CFString: Any] {
        [kSecClass: kSecClassGenericPassword, kSecAttrService: "nl.redjeplant.app.sync", kSecAttrAccount: "garden", kSecUseDataProtectionKeychain: true]
    }

    func read() throws -> Data? {
        var found: CFTypeRef?
        let status = SecItemCopyMatching(item.merging([kSecReturnData: true, kSecMatchLimit: kSecMatchLimitOne]) { $1 } as CFDictionary, &found)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess, let data = found as? Data else { throw Refused(status: status) }
        return data
    }

    func write(_ secret: Data?) throws {
        guard let secret else {
            let status = SecItemDelete(item as CFDictionary)
            if status != errSecSuccess && status != errSecItemNotFound { throw Refused(status: status) }
            return
        }
        let value: [CFString: Any] = [kSecValueData: secret, kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]
        var status = SecItemUpdate(item as CFDictionary, value as CFDictionary)
        if status == errSecItemNotFound { status = SecItemAdd(item.merging(value) { $1 } as CFDictionary, nil) }
        if status != errSecSuccess { throw Refused(status: status) }
    }
}
