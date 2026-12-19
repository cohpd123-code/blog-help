// 앱 버전·설치 출처·서명 만료·업데이트 확인. MainActor 아님.
// SideStore(무료 애플 ID)로 설치하면 앱 안에 embedded.mobileprovision 이 있고 7일 뒤 서명이 끝난다.
// 앱스토어·TestFlight 설치본에는 이 파일이 없다 → 업데이트·만료 안내를 끈다 (업데이트는 스토어가 함).
import Foundation

struct AppUpdate: Equatable {
    let build: Int
    let name: String
    let notes: [String]
}

enum AppInfo {
    static let versionURL = URL(string: "https://raw.githubusercontent.com/cohpd123-code/blog-help/main/app/version.json")!
    static let sourceURL = "https://raw.githubusercontent.com/cohpd123-code/blog-help/main/app/sidestore.json"

    static var build: Int { Int(Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "") ?? 0 }
    static var name: String { Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "" }

    /// 사이드로드(SideStore 등)로 설치했는지 (서명 프로필 파일이 앱 안에 있으면)
    static var sideloaded: Bool { Bundle.main.url(forResource: "embedded", withExtension: "mobileprovision") != nil }

    /// 서명 만료 시각. 프로필 파일이 없거나 못 읽으면 nil (시뮬레이터·스토어 설치본)
    static let expiration: Date? = {
        guard let url = Bundle.main.url(forResource: "embedded", withExtension: "mobileprovision"),
              let data = try? Data(contentsOf: url),
              let s = String(data: data, encoding: .isoLatin1),            // 서명 상자 안에 plist 글자가 그대로 들어 있다
              let a = s.range(of: "<?xml") ?? s.range(of: "<plist"),
              let b = s.range(of: "</plist>", range: a.upperBound..<s.endIndex),
              let xml = String(s[a.lowerBound..<b.upperBound]).data(using: .isoLatin1),   // 같은 방식으로 되돌리면 원래 바이트
              let plist = (try? PropertyListSerialization.propertyList(from: xml, options: [], format: nil)) as? [String: Any]
        else { return nil }
        return plist["ExpirationDate"] as? Date
    }()

    /// 만료까지 남은 날 (올림, 최소 1). 만료 정보가 없으면 nil
    static func daysLeft(now: Date = Date()) -> Int? {
        guard let e = expiration else { return nil }
        return max(1, Int((e.timeIntervalSince(now) / 86400).rounded(.up)))
    }

    /// version.json 의 ios 칸. 실패하면 nil (조용히)
    static func fetchLatest() async -> AppUpdate? {
        var req = URLRequest(url: versionURL, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        req.httpMethod = "GET"
        guard let pair = try? await URLSession.shared.data(for: req),
              (pair.1 as? HTTPURLResponse)?.statusCode == 200,
              let root = (try? JSONSerialization.jsonObject(with: pair.0, options: [])) as? [String: Any],
              let ios = root["ios"] as? [String: Any] else { return nil }
        let build: Int = (ios["build"] as? Int) ?? Int(ios["build"] as? String ?? "") ?? 0
        let name: String = (ios["name"] as? String) ?? ""
        let notes: [String] = (ios["notes"] as? [String]) ?? []
        guard build > 0 else { return nil }
        return AppUpdate(build: build, name: name, notes: notes)
    }
}
