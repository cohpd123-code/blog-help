// 수파베이스와 SDK 없이 REST 로 주고받기 (웹 static/sync.js 의 sbRaw·sbErr). MainActor 아님.
// 로그인 표·이메일·비밀번호 값은 출력하지 않는다. 비밀 키(sb_secret_)는 앱에 없다 — 공개 키(sb_publishable_)만 쓴다.
import Foundation

struct SupaConf: Codable, Equatable {
    let url: String   // https://<ref>.supabase.co (끝 / 없음)
    let key: String   // sb_publishable_…

    /// 서버가 준 값이 https:// 주소 + 공개 키일 때만 쓴다 (보안: 다른 값이면 동기화를 켜지 않음)
    static func valid(_ url: String?, _ key: String?) -> SupaConf? {
        guard var u = url?.trimmingCharacters(in: .whitespacesAndNewlines), let k = key?.trimmingCharacters(in: .whitespacesAndNewlines),
              u.lowercased().hasPrefix("https://"), k.hasPrefix("sb_publishable_"), !k.contains("\n") else { return nil }
        while u.hasSuffix("/") { u.removeLast() }
        guard let host = URL(string: u)?.host, !host.isEmpty else { return nil }
        return SupaConf(url: u, key: k)
    }
}

/// 로그인 표 (웹 auth). 키체인 "sbAuth" 에 JSON 으로. conf = 이 표를 받은 수파베이스 (다른 곳으로는 보내지 않음)
struct SupaAuth: Codable, Equatable {
    var access_token: String
    var refresh_token: String
    var expires_at: Int          // 초
    var user: SupaUser
    var conf: SupaConf
}

struct SupaUser: Codable, Equatable {
    var id: String
    var email: String
}

/// /api/me 의 sync (모양이 달라도 /api/me 읽기가 깨지지 않게 절대 throw 하지 않는다)
struct MeSync: Decodable {
    var url: String? = nil
    var key: String? = nil

    enum K: String, CodingKey { case url, key }

    init(from decoder: Decoder) throws {
        guard let c = try? decoder.container(keyedBy: K.self) else { return }
        url = try? c.decode(String.self, forKey: .url)
        key = try? c.decode(String.self, forKey: .key)
    }
}

enum Supa {
    struct Fail: Error {
        let status: Int      // 0 = 인터넷 끊김
        let message: String
    }

    static let offline = "인터넷이 끊겼어요. 연결되면 다시 맞춰요"

    private static let session: URLSession = {
        let c = URLSessionConfiguration.ephemeral   // 쿠키·캐시를 남기지 않음
        c.httpShouldSetCookies = false
        c.httpCookieAcceptPolicy = .never
        c.urlCache = nil
        c.requestCachePolicy = .reloadIgnoringLocalCacheData
        c.timeoutIntervalForRequest = 60
        return URLSession(configuration: c)
    }()

    /// 요청 하나. 응답 본문과 상태 숫자. 연결 실패면 Fail(0)
    static func send(_ conf: SupaConf, _ path: String, method: String = "GET", body: Data? = nil, type: String = "application/json",
                     token: String? = nil, head: [String: String] = [:]) async throws -> (Data, Int) {
        guard let url = URL(string: conf.url + path) else { throw Fail(status: 0, message: offline) }
        var req = URLRequest(url: url)
        req.httpMethod = method
        req.timeoutInterval = 60
        req.setValue(conf.key, forHTTPHeaderField: "apikey")
        if let t = token, !t.isEmpty { req.setValue("Bearer " + t, forHTTPHeaderField: "Authorization") }
        if let b = body {
            req.httpBody = b
            req.setValue(type, forHTTPHeaderField: "Content-Type")
        }
        for (k, v) in head { req.setValue(v, forHTTPHeaderField: k) }
        let pair: (Data, URLResponse)
        do {
            pair = try await session.data(for: req)
        } catch {
            throw Fail(status: 0, message: offline)
        }
        guard let http = pair.1 as? HTTPURLResponse else { throw Fail(status: 0, message: offline) }
        return (pair.0, http.statusCode)
    }

    static func parse(_ d: Data) -> Any? { try? JSONSerialization.jsonObject(with: d, options: [.fragmentsAllowed]) }

    /// 웹 sbErr 와 같은 문구
    static func errText(_ j: Any?, _ st: Int) -> String {
        let o = j as? [String: Any] ?? [:]
        var m = ""
        for k in ["msg", "message", "error_description", "error"] {
            if let v = o[k] as? String, !v.isEmpty { m = v; break }
        }
        let mc = m + ((o["error_code"] as? String) ?? "")
        func has(_ s: String, _ re: String, ci: Bool = true) -> Bool {
            s.range(of: re, options: ci ? [.regularExpression, .caseInsensitive] : [.regularExpression]) != nil
        }
        if has(mc, "invalid login|invalid_credentials") { return "이메일이나 비밀번호가 맞지 않아요" }
        if has(mc, "already registered|user_already_exists") { return "이미 가입한 이메일이에요. 로그인해 주세요" }
        if has(m, "password") && has(m, "least|short|weak") { return "비밀번호를 8자 이상으로 해 주세요" }
        if has(m, "email") && has(m, "invalid|valid") { return "이메일 주소를 확인해 주세요" }
        if has(m, "not_approved", ci: false) { return "관리자가 가입을 승인하면 쓸 수 있어요" }
        if has(m, "admin_only", ci: false) { return "관리자만 할 수 있어요" }
        if has(m, "not_self", ci: false) { return "내 계정은 바꿀 수 없어요" }
        if has(m, "quota", ci: false) { return "내 글 보관함(50MB)이 가득 찼어요. 오래된 글을 백업 받고 지워 주세요" }
        if has(m, "row-level security|Unauthorized") && st == 403 { return "내 사진 보관함(150MB)이 가득 찼어요. 오래된 글을 지우면 비워져요" }
        if has(m, "signup.*disabled|signups not allowed") { return "지금은 가입을 받지 않아요" }
        if st == 429 { return "요청이 많아요. 잠시 뒤 다시 해 주세요" }
        return "동기화 서버 오류(\(st))예요. 잠시 뒤 다시 해 주세요"
    }

    /// JSON 글자 하나 ("…" 따옴표·이스케이프 포함)
    static func quote(_ s: String) -> String {
        guard let d = try? JSONEncoder().encode(s) else { return "\"\"" }
        return String(decoding: d, as: UTF8.self)
    }
}
