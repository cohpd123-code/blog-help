// 서버 통신. 설계 문서 §5.6, 서버명세 1.1·2장. MainActor 아님 (Store 가 결과를 받아 화면에 반영).
// 쿠키는 플랫폼 저장소를 끄고 키체인 "session" 에 직접 보관한다 (Keychain.swift). 비밀번호·쿠키 값은 출력하지 않는다.
import Foundation

enum API {
    static let defaultBase = "https://blog-doumi.onrender.com"

    struct Fail: Error {
        let status: Int
        let message: String
        var syncURL: String? = nil   // 401 본문의 sync {url, key} (수파베이스 로그인 화면을 띄울 때)
        var syncKey: String? = nil
        var reason: String? = nil    // 401 본문의 reason ("pending" = 가입 승인 대기)
    }

    /// 수파베이스 로그인 표 (Store+Sync.swift 가 넣는다). 승인 회원이면 서버 비밀번호 없이 통과 (웹 api() 의 Authorization)
    static var bearer: (@Sendable () async -> String)? = nil

    static var base: URL { URL(string: baseString) ?? URL(string: defaultBase)! }

    private static var baseString: String {   // 설정값 "server" 또는 기본값, 끝의 / 는 뗌
        var s = Rules.jsTrim(UserDefaults.standard.string(forKey: "server") ?? "")
        if s.isEmpty { s = defaultBase }
        while s.hasSuffix("/") { s.removeLast() }
        return s
    }

    private static let offline = "인터넷이 끊겼어요. 연결을 확인하고 다시 눌러 주세요."

    /// 서버가 문구를 주지 않았을 때 (상태 숫자는 보여 주지 않는다, 고도화안 P0-1)
    static func statusMessage(_ status: Int) -> String {
        if status == 404 { return "서버가 방금 다시 켜져서 작업을 잃어버렸어요. 한 번 더 눌러 주세요." }
        if (500...599).contains(status) { return "서버에 잠깐 문제가 있어요. 1분 뒤 다시 눌러 주세요." }
        return "서버와 연결이 잠깐 끊겼어요. 잠시 뒤 다시 눌러 주세요."
    }

    private static let session: URLSession = {
        let c = URLSessionConfiguration.default
        c.httpShouldSetCookies = false
        c.httpCookieAcceptPolicy = .never
        c.httpCookieStorage = nil
        c.urlCache = nil
        c.requestCachePolicy = .reloadIgnoringLocalCacheData   // 작업 상태 폴링이 옛 답을 받지 않게
        c.timeoutIntervalForRequest = 90
        return URLSession(configuration: c)
    }()

    static func get<T: Decodable>(_ path: String, as type: T.Type) async throws -> T {
        let data = try await send(path, body: nil)
        return try decode(data, type)
    }

    static func post<B: Encodable, T: Decodable>(_ path: String, _ body: B, as type: T.Type) async throws -> T {
        let enc = JSONEncoder()
        enc.outputFormatting = .withoutEscapingSlashes
        let data = try enc.encode(body)
        return try await postData(path, data, as: type)
    }

    // 404 재요청용: 처음 인코딩한 본문을 그대로 다시 보낸다
    static func postData<T: Decodable>(_ path: String, _ body: Data, as type: T.Type) async throws -> T {
        let data = try await send(path, body: body)
        return try decode(data, type)
    }

    /// 모양이 자유로운 JSON 응답을 사전으로 (인스타 바로 올리기·작업 상태)
    static func json(_ path: String, _ body: [String: Any]? = nil) async throws -> [String: Any] {
        let data = try await send(path, body: try body.map { try JSONSerialization.data(withJSONObject: $0) })
        return ((try? JSONSerialization.jsonObject(with: data, options: [])) as? [String: Any]) ?? [:]
    }

    /// 파일 하나 + 글자 칸을 multipart 로 POST (/api/ig/reel). 오류 처리는 send 와 같다.
    /// 영상을 통째로 메모리에 올리지 않고 임시 파일에 1MB 씩 이어 붙여 그 파일에서 바로 보낸다 (평가보고서 V02 1단계)
    static func upload(_ path: String, fields: [String: String], file: URL, field: String, mime: String) async throws -> [String: Any] {
        let b = "----mukno\(UUID().uuidString)"
        let tmp = FileManager.default.temporaryDirectory.appendingPathComponent("upload-\(UUID().uuidString).bin")
        defer { try? FileManager.default.removeItem(at: tmp) }
        let readFail = Fail(status: 0, message: "영상 파일을 읽지 못했어요. 다시 눌러 주세요.")
        do {
            guard FileManager.default.createFile(atPath: tmp.path, contents: nil) else { throw readFail }
            let out = try FileHandle(forWritingTo: tmp)
            defer { try? out.close() }
            func w(_ s: String) throws { try out.write(contentsOf: Data(s.utf8)) }
            for (k, v) in fields { try w("--\(b)\r\nContent-Disposition: form-data; name=\"\(k)\"\r\n\r\n\(v)\r\n") }
            try w("--\(b)\r\nContent-Disposition: form-data; name=\"\(field)\"; filename=\"reel.mp4\"\r\nContent-Type: \(mime)\r\n\r\n")
            let inp = try FileHandle(forReadingFrom: file)
            defer { try? inp.close() }
            while let chunk = try inp.read(upToCount: 1 << 20), !chunk.isEmpty { try out.write(contentsOf: chunk) }
            try w("\r\n--\(b)--\r\n")
        } catch {
            throw readFail
        }
        let data = try await send(path, body: nil, type: "multipart/form-data; boundary=\(b)", file: tmp)
        return ((try? JSONSerialization.jsonObject(with: data, options: [])) as? [String: Any]) ?? [:]
    }

    private static func decode<T: Decodable>(_ data: Data, _ type: T.Type) throws -> T {
        do {
            return try JSONDecoder().decode(type, from: data)
        } catch {
            throw Fail(status: 200, message: statusMessage(200))
        }
    }

    // 서버명세 1.1: 연결 실패 → 0 / 401+login → 401 / 비2xx → error 또는 기본 문구
    private static func send(_ path: String, body: Data?, type: String = "application/json; charset=utf-8", file: URL? = nil) async throws -> Data {
        guard let url = URL(string: baseString + path) else { throw Fail(status: 0, message: offline) }
        var req = URLRequest(url: url)
        req.timeoutInterval = 90
        if body != nil || file != nil {
            req.httpMethod = "POST"
            req.setValue(type, forHTTPHeaderField: "Content-Type")
        }
        if let body = body {
            req.httpBody = body
        }
        if let cookie = Keychain.read("session"), !cookie.isEmpty {
            req.setValue(cookie, forHTTPHeaderField: "Cookie")
        }
        if let get = bearer {
            let tok = await get()
            if !tok.isEmpty { req.setValue("Bearer " + tok, forHTTPHeaderField: "Authorization") }
        }
        let pair: (Data, URLResponse)
        do {
            if let file = file {
                pair = try await session.upload(for: req, fromFile: file)   // 파일에서 바로 (메모리에 통째로 올리지 않음)
            } else {
                pair = try await session.data(for: req)
            }
        } catch {
            throw Fail(status: 0, message: offline)
        }
        let data = pair.0
        guard let http = pair.1 as? HTTPURLResponse else { throw Fail(status: 0, message: offline) }
        keepCookie(http)
        let status = http.statusCode
        let obj = ((try? JSONSerialization.jsonObject(with: data, options: [])) as? [String: Any]) ?? [:]
        let err = (obj["error"] as? String) ?? ""
        if status == 401 && err == "login" {
            let sync = obj["sync"] as? [String: Any]
            let reason = obj["reason"] as? String
            let msg = reason == "pending" ? "관리자가 가입을 승인하면 쓸 수 있어요" : sync != nil ? "로그인해 주세요" : "비밀번호를 넣어 주세요"
            throw Fail(status: 401, message: msg, syncURL: sync?["url"] as? String, syncKey: sync?["key"] as? String, reason: reason)
        }
        if !(200...299).contains(status) {
            throw Fail(status: status, message: err.isEmpty ? statusMessage(status) : err)
        }
        return data
    }

    // 모든 응답의 Set-Cookie 중 session= 으로 시작하는 것의 ; 앞부분을 저장 (여러 개면 ", " 로 합쳐 옴)
    private static func keepCookie(_ http: HTTPURLResponse) {
        guard let header = http.value(forHTTPHeaderField: "Set-Cookie") else { return }
        for part in header.components(separatedBy: ",") {
            let t = part.trimmingCharacters(in: .whitespaces)
            if t.hasPrefix("session=") {
                let v = t.components(separatedBy: ";")[0]
                if Keychain.read("session") != v { Keychain.write("session", v) }
            }
        }
    }
}
