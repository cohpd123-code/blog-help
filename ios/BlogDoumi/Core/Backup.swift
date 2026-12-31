// 백업 파일 만들기·합치기. 웹과 같은 모양 {"app":"blogdoumi","v":1,"posts":[…],"monthly":{…}}. 설계 문서 §5.3, 화면명세 3장.
import Foundation

enum Backup {
    struct NotBackup: Error {}

    private struct FileBody: Encodable {
        let app: String
        let v: Int
        let posts: [Post]
        let monthly: [String: [String: String]]   // 직접 적은 달별 숫자 (평가 V02 2단계, 웹처럼 늘 키가 있다)
    }

    // 모든 글, 글마다 job 빼고 media = []
    static func make(_ posts: [Post], monthly: [String: [String: String]] = [:]) throws -> Data {
        let rows: [Post] = posts.map { (p: Post) -> Post in
            var q = p
            q.job = nil
            q.media = []
            q.syncRev = nil   // 동기화 표시는 기기 전용 (웹 backupFile = syncData)
            q.syncDirty = nil
            q.syncSig = nil
            q.voiceMade = nil   // 만든 소리는 이 기기 파일이라 뺀다 (문장은 voice 로 들어감)
            return q
        }
        let enc = JSONEncoder()
        enc.outputFormatting = .withoutEscapingSlashes
        return try enc.encode(FileBody(app: "blogdoumi", v: 1, posts: rows, monthly: monthly))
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
            rec.voiceMade = old?.voiceMade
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

    /// 백업의 monthly 를 이 기기 것(mine)에 더한 값. 이 기기에 없는 달만, 달 키는 YYYY-MM 만 (웹 restore 와 같게).
    /// 값은 글자로 (숫자면 글자로 바꾸고 나머지는 버림 — 한 칸이 이상해도 전체를 못 읽는 일이 없게). 더한 달이 없으면 nil
    static func mergeMonthly(_ data: Data, mine: [String: [String: String]]) -> [String: [String: String]]? {
        guard let top = (try? JSONSerialization.jsonObject(with: data, options: [])) as? [String: Any],
              let inc = top["monthly"] as? [String: Any] else { return nil }
        var out = mine
        var n = 0
        for (ym, v) in inc where ym.range(of: #"^\d{4}-\d{2}$"#, options: .regularExpression) != nil {
            guard let o = v as? [String: Any] else { continue }
            var m: [String: String] = [:]
            for (k, x) in o {
                if let s = x as? String { m[k] = s } else if let num = x as? NSNumber, CFGetTypeID(num) != CFBooleanGetTypeID() { m[k] = num.stringValue }
            }
            let had: [String: String] = out[ym] ?? [:]   // 빈 칸만 채운다: 이달 칸은 팔로워 때문에 늘 있어 달째로 보면 못 채운다 (웹 restore 와 같게)
            let add = m.filter { !$0.value.isEmpty && (had[$0.key] ?? "").isEmpty }
            if add.isEmpty { continue }
            out[ym] = had.merging(add) { _, new in new }
            n += 1
        }
        return n > 0 ? out : nil
    }
}
