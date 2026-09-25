import Foundation
import Security

/// Stores exactly the four secret values `ConfigurationPort` exposes —
/// YouTube stream key, Torneopal API key, YouTube OAuth access/refresh
/// tokens — in the iOS Keychain via the standard `Security` framework
/// C API (`SecItemAdd`/`SecItemCopyMatching`/`SecItemUpdate`/
/// `SecItemDelete`). This is a well-established, stable API (unlike
/// HaishinKit's less-documented surface elsewhere in this project) — high
/// confidence this shape is correct, though still not compiled/run here.
///
/// **Deliberate improvement over Android**, not just a port: Android's
/// `DataStoreConfigAdapter` stores these same four values as plain
/// `DataStore` strings — `floorball-streamer-architecture.md` §14 flags
/// that as an open, never-fixed risk. This class actually addresses it on
/// iOS.
final class KeychainConfigStore {
    private let service: String

    init(service: String = "com.example.salibandystreamingapp.ios.secrets") {
        self.service = service
    }

    func get(_ key: String) -> String? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var result: AnyObject?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        guard status == errSecSuccess, let data = result as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    /// Empty-string convenience for the three `ConfigurationPort` methods
    /// that return non-optional `String` (`getYouTubeAccessToken`,
    /// `getYouTubeRefreshToken`, and — via `UserDefaultsConfigStore`, not
    /// this class — several others). Matches Android's `?: ""` fallback.
    func getOrEmpty(_ key: String) -> String {
        get(key) ?? ""
    }

    func set(_ value: String, forKey key: String) {
        guard let data = value.data(using: .utf8) else { return }
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key,
        ]
        if SecItemCopyMatching(query as CFDictionary, nil) == errSecSuccess {
            SecItemUpdate(query as CFDictionary, [kSecValueData as String: data] as CFDictionary)
        } else {
            var addQuery = query
            addQuery[kSecValueData as String] = data
            // .afterFirstUnlock (not .whenUnlocked) so a scheduled/background
            // stream isn't blocked by the device being locked mid-broadcast.
            addQuery[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlock
            SecItemAdd(addQuery as CFDictionary, nil)
        }
    }

    func delete(_ key: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key,
        ]
        SecItemDelete(query as CFDictionary)
    }

    enum Key {
        static let youTubeStreamKey = "youtube_stream_key"
        static let torneopalApiKey = "torneopal_api_key"
        static let youTubeAccessToken = "youtube_access_token"
        static let youTubeRefreshToken = "youtube_refresh_token"
    }
}
