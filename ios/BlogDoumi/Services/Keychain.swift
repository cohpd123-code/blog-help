// 비밀 값(로그인 쿠키 "session", 인스타 토큰 "igToken")은 키체인에 둔다. 값은 출력하지 않는다. MainActor 아님.
// 키체인 저장이 안 되는 드문 경우(서명 문제 등)에는 예전처럼 UserDefaults 에 둬서 로그인이 풀리지 않게 한다.
import Foundation
import Security

enum Keychain {
    private static let service = "blogdoumi"   // 번들 ID 가 SideStore 에서 바뀌어도 같은 이름

    private static func query(_ key: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword,
         kSecAttrService as String: service,
         kSecAttrAccount as String: key]
    }

    private static func get(_ key: String) -> String? {
        var q = query(key)
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var out: CFTypeRef? = nil
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let d = out as? Data else { return nil }
        return String(data: d, encoding: .utf8)
    }

    @discardableResult private static func put(_ key: String, _ value: String) -> Bool {
        SecItemDelete(query(key) as CFDictionary)
        var q = query(key)
        q[kSecValueData as String] = Data(value.utf8)
        q[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly   // 백업·다른 기기로 안 넘어감
        return SecItemAdd(q as CFDictionary, nil) == errSecSuccess
    }

    /// 읽기: 키체인 → (없으면) 예전 UserDefaults
    static func read(_ key: String) -> String? {
        get(key) ?? UserDefaults.standard.string(forKey: key)
    }

    /// 쓰기: 키체인에 넣고 UserDefaults 쪽은 지운다. nil 이면 둘 다 지운다
    static func write(_ key: String, _ value: String?) {
        guard let v = value else {
            SecItemDelete(query(key) as CFDictionary)
            UserDefaults.standard.removeObject(forKey: key)
            return
        }
        if put(key, v) {
            UserDefaults.standard.removeObject(forKey: key)
        } else {
            UserDefaults.standard.set(v, forKey: key)
        }
    }

    /// 앱을 켤 때 한 번: UserDefaults 에 남은 예전 값을 키체인으로 옮긴다 (이전 사용자 로그인이 풀리지 않게)
    static func migrate(_ keys: [String]) {
        for k in keys {
            if let v = UserDefaults.standard.string(forKey: k), !v.isEmpty { write(k, v) }
        }
    }
}
