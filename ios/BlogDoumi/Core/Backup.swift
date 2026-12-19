// 백업 파일 만들기·합치기. 웹과 같은 모양 {"app":"blogdoumi","v":1,"posts":[…]}. 설계 문서 §5.3, 화면명세 3장.
import Foundation

enum Backup {
    struct NotBackup: Error {}

    private struct FileBody: Encodable {
        let app: String
        let v: Int
        let posts: [Post]
    }

    // 모든 글, 글마다 job 빼고 media = []
    static func make(_ posts: [Post]) throws -> Data {
        let rows: [Post] = posts.map { (p: Post) -> Post in
            var q = p
            q.job = nil
            q.media = []
            q.syncRev = nil   // 동기화 표시는 기기 전용 (웹 backupFile = syncData)
            q.syncDirty = nil
            q.syncSig = nil
            return q
        }
        let enc = JSONEncoder()
        enc.outputFormatting = .withoutEscapingSlashes
        return try enc.encode(FileBody(app: "blogdoumi", v: 1, posts: rows))
    }

    static func fileName(_ d: Date) -> String {   // 블로그도우미_백업_YYYYMMDD.json
        "블로그도우미_백업_" + Rules.dayString(d).replacingOccurrences(of: "-", with: "") + ".json"
    }

    // 웹 restore 와 같은 규칙. 파일 내용을 JSON 으로 먼저 검사(확장자·종류를 믿지 않음). v 는 검사하지 않음.
    static func merge(_ data: Data, into posts: [Post]) throws -> (posts: [Post], changed: [Post], n: Int) {
        guard let top = (try? JSONSerialization.jsonObject(with: data, options: [])) as? [String: Any],
              (top["app"] as? String) == "blogdoumi",
              let rows = top["posts"] as? [Any] else { throw NotBackup() }
        var all = posts
        var changed: [Post] = []
        let dec = JSONDecoder()
        for row in rows {
            guard let x = row as? [String: Any],
                  let id = x["id"] as? String, !id.isEmpty,
                  x["info"] is [String: Any],
                  let one = try? JSONSerialization.data(withJSONObject: x, options: []),
                  var rec = try? dec.decode(Post.self, from: one) else { continue }   // 깨진 줄은 건너뜀
            let old = all.first(where: { $0.id == id })
            if let o = old, o.updated >= rec.updated { continue }   // 이 기기 것이 같거나 새것이면 그대로
            rec.media = old?.media ?? []                            // 이 기기에 있던 사진은 지키기
            rec.job = nil
            rec.syncRev = old?.syncRev ?? 0                         // 내 계정에도 다시 보낸다 (웹 restore)
            rec.syncDirty = true
            rec.syncSig = nil
            all.removeAll { $0.id == id }
            all.append(rec)
            changed.append(rec)
        }
        all.sort { $0.created > $1.created }
        return (all, changed, changed.count)
    }
}
