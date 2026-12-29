// 기기 저장. 설계 문서 §5.4. MainActor 아님.
// <Application Support>/BlogDoumi/posts/<글id>.json · media/<사진id>.<확장자> · thumbs/<사진id>.jpg
// 경로는 늘 루트 기준 상대 경로로 저장한다(재설치 때 절대 경로가 바뀜).
import Foundation

enum Disk {
    static var root: URL { made }

    private static let made: URL = {
        let fm = FileManager.default
        let base = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first ?? fm.temporaryDirectory
        let r = base.appendingPathComponent("BlogDoumi", isDirectory: true)
        for sub in ["posts", "media", "thumbs", "voice"] {   // 처음엔 Application Support 도 없음
            try? fm.createDirectory(at: r.appendingPathComponent(sub, isDirectory: true), withIntermediateDirectories: true)
        }
        return r
    }()

    static func url(_ rel: String) -> URL { root.appendingPathComponent(rel) }

    private static func postURL(_ id: String) -> URL {   // 불러온 백업의 id 로 폴더 밖에 쓰지 않게
        url("posts/" + id.replacingOccurrences(of: "/", with: "_") + ".json")
    }

    // created 최신순. 못 읽은 파일은 건너뛰고 지우지 않으며 그 수를 돌려준다.
    static func loadAll() -> (posts: [Post], failed: Int) {
        let dir = root.appendingPathComponent("posts", isDirectory: true)
        guard let files = try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil) else {
            return ([], 1)
        }
        let dec = JSONDecoder()
        var posts: [Post] = []
        var failed = 0
        for f in files where f.pathExtension == "json" {
            if let d = try? Data(contentsOf: f), let p = try? dec.decode(Post.self, from: d) {
                posts.append(p)
            } else {
                failed += 1
            }
        }
        posts.sort { $0.created > $1.created }
        return (posts, failed)
    }

    // updated 는 고치지 않는다 (Store 가 저장 전에 정함, 불러온 글은 파일 값 그대로)
    static func write(_ p: Post) throws {
        let enc = JSONEncoder()
        enc.outputFormatting = .withoutEscapingSlashes
        let data = try enc.encode(p)
        try data.write(to: postURL(p.id), options: .atomic)
    }

    static func removePost(_ id: String) {
        try? FileManager.default.removeItem(at: postURL(id))
    }

    // gone 의 원본·썸네일을 지운다. all(바뀐 뒤 전체 글)이 같은 id 를 쓰면 남긴다.
    // 못 읽은 글이 있으면(loadFailed > 0) 그 글이 쓰는 사진일 수 있으니 아무것도 안 지운다.
    static func removeMedia(_ gone: [MediaItem], keepingFor all: [Post], loadFailed: Int) {
        guard loadFailed == 0 else { return }
        let used = Set(all.flatMap { p in p.media.map { $0.id } })
        let fm = FileManager.default
        for m in gone where !used.contains(m.id) {
            if !m.file.isEmpty { try? fm.removeItem(at: url(m.file)) }
            if let t = m.thumb, !t.isEmpty { try? fm.removeItem(at: url(t)) }
        }
    }

    /// 어느 글도 안 쓰는 릴스 음성 파일 지우기 (글을 지웠거나 다시 만든 뒤). 못 읽은 글이 있으면 그 글 것일 수 있어 그대로 둔다
    static func sweepVoice(keepingFor all: [Post], loadFailed: Int) {
        guard loadFailed == 0 else { return }
        let used = Set(all.flatMap { p in (p.voiceMade ?? [:]).values.map { $0.file } })
        for f in (try? FileManager.default.contentsOfDirectory(atPath: url("voice").path)) ?? [] where !used.contains("voice/" + f) {
            try? FileManager.default.removeItem(at: url("voice/" + f))
        }
    }

    // 고른 파일(임시)을 media/<새id>.<확장자 소문자> 로 복사
    static func adopt(_ tmp: URL) throws -> (id: String, rel: String) {
        let id = Rules.uid()
        let ext = tmp.pathExtension.lowercased()
        let rel = ext.isEmpty ? "media/\(id)" : "media/\(id).\(ext)"
        try FileManager.default.copyItem(at: tmp, to: url(rel))
        return (id, rel)
    }

    static func writeThumb(_ data: Data, id: String) throws -> String {
        let rel = "thumbs/\(id).jpg"
        try data.write(to: url(rel), options: .atomic)
        return rel
    }

    /// 3.6 S-02 자동 백업: 앱 Documents/자동백업 ('파일' 앱 › 나의 iPhone › 먹놀키 › 자동백업). 옛 파일은 Rules.oldBackups 로 정리.
    /// 앱을 지우면 함께 지워진다 → 폰을 바꿀 땐 [백업 받기]로 따로 보관
    static func autoBackup(_ data: Data, name: String) throws {
        let fm = FileManager.default
        guard let docs = fm.urls(for: .documentDirectory, in: .userDomainMask).first else { throw CocoaError(.fileNoSuchFile) }
        let dir = docs.appendingPathComponent("자동백업", isDirectory: true)
        try fm.createDirectory(at: dir, withIntermediateDirectories: true)
        try data.write(to: dir.appendingPathComponent(name), options: .atomic)
        for old in Rules.oldBackups((try? fm.contentsOfDirectory(atPath: dir.path)) ?? []) {
            try? fm.removeItem(at: dir.appendingPathComponent(old))
        }
    }

    // 임시 폴더 안 새 하위 폴더/이름 (내보낼 사진·릴스·백업 파일). 같은 이름이 겹치지 않게 폴더를 새로 만든다.
    static func tempURL(_ name: String) -> URL {
        let fm = FileManager.default
        let dir = fm.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try? fm.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir.appendingPathComponent(name.replacingOccurrences(of: "/", with: "_"))
    }
}
