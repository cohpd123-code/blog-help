// 글·사진·초안 모델. JSON 키 = 웹 키(한글 포함) 그대로. 설계 문서 §5.1·§5.2.
// 읽기: 키 없음·null·형이 다름 → 기본값. 모르는 키는 버린다.
// 쓰기: Block 은 media·text 를 늘 쓴다(서버가 b["media"] 로 읽음). Draft·Post 는 합성 인코딩(nil 이면 키 없음).
import Foundation

struct Info: Codable, Equatable {            // 느낌칩만 배열, 나머지는 전부 문자열
    var s: [String: String] = [:]
    var chips: [String] = []                 // JSON 키 "느낌칩"
    var answers: [String: String]? = nil     // JSON 키 "답" (인터뷰 질문 → 답). nil = 키 없음
    subscript(_ k: String) -> String {
        get { s[k] ?? "" }
        set { s[k] = newValue }
    }

    struct DynamicKey: CodingKey {
        var stringValue: String
        var intValue: Int? { nil }
        init(_ s: String) { stringValue = s }
        init?(stringValue: String) { self.stringValue = stringValue }
        init?(intValue: Int) { stringValue = String(intValue) }
    }
}

struct MediaItem: Codable, Equatable, Identifiable {
    var id: String
    var name: String
    var kind: String          // "사진" | "영상"
    var t: String             // "YYYY:MM:DD HH:MM:SS"
    var file: String          // "media/<id>.<확장자>" (루트 기준 상대 경로)
    var thumb: String?        // "thumbs/<id>.jpg" 또는 nil

    enum CodingKeys: String, CodingKey { case id, name, kind, t, file, thumb }
}

struct Job: Codable, Equatable {
    var id: String
    var kind: String          // draft | revise | guide
    var at: Int               // 시작 ms
    var msg: String

    enum CodingKeys: String, CodingKey { case id, kind, at, msg }
}

struct DraftMedia: Codable, Equatable {
    var file: String
    var kind: String

    enum CodingKeys: String, CodingKey { case file, kind }
}

struct Block: Codable, Equatable {
    var media: Int?           // 1부터 세는 번호 또는 nil(JSON null)
    var text: String = ""
    var sec: Double?          // 릴스만, 없으면 2 로 봄
    var cap: String?          // 블로그 사진 설명 (사진 있는 블록만, 없으면 키를 쓰지 않음)

    enum CodingKeys: String, CodingKey { case media, text, sec, cap }
}

struct Draft: Codable, Equatable {
    var kind: String?         // "reels" 또는 nil(= 블로그, 키를 쓰지 않음)
    var title = ""
    var notice: [String] = []
    var ad: String?
    var blocks: [Block] = []
    var caption: String?
    var account: String?
    var link: String?
    var place: String?
    var map: String?          // 지도 검색 링크 (서버가 맛집·가게 글에 넣음)
    var mapName: String?      // "네이버 지도" 또는 해외 주소면 "구글 지도" (없으면 네이버 지도)
    var pin: String?          // 릴스 둘째 장면 📍 위치 칩 (릴스디벨롭안_V01)
    var card: [[String]]?     // 릴스 마지막 정보 카드 [이름, 값] 줄
    var hashtags: [String] = []
    var media: [DraftMedia] = []
    var made: String?
    var revision = 0
    var auto = 0
    var isReels: Bool { kind == "reels" }

    enum CodingKeys: String, CodingKey {
        case kind, title, notice, ad, blocks, caption, account, link, place, map, mapName, pin, card, hashtags, media, made, revision, auto
    }
}

struct Post: Codable, Equatable, Identifiable {
    var id: String
    var created: Int
    var updated: Int
    var media: [MediaItem] = []
    var info = Info()
    var draft: Draft?
    var prevDraft: Draft?
    var undone = false
    var warns: [String] = []
    var job: Job?
    var error = ""
    var url = ""
    var doneAt: Int?
    var copied = false, copiedText = false, savedPhotos = false, titleCopied = false
    var dirty = false, mediaChanged = false
    var openFields: Bool?     // 세부 칸 펼침 (웹 p.openFields ?? true: 키가 없으면 펼침, 접으면 false 로 기억)
    var piece: Int?           // [한 조각씩 붙이기] 다음에 복사할 조각 번호 (웹 p.piece, 붙이기 전엔 키 없음)

    enum CodingKeys: String, CodingKey {
        case id, created, updated, media, info, draft, prevDraft, undone, warns, job, error, url, doneAt
        case copied, copiedText, savedPhotos, titleCopied, dirty, mediaChanged, openFields, piece
    }
}

// ---------- 너그러운 읽기 도우미 (형이 다르거나 null 이면 nil) ----------
fileprivate extension KeyedDecodingContainer {
    func soft<T: Decodable>(_ type: T.Type, _ key: K) -> T? {
        do { return try decodeIfPresent(type, forKey: key) } catch { return nil }
    }
    func softInt(_ key: K) -> Int? {
        if let v = soft(Int.self, key) { return v }
        if let d = soft(Double.self, key), d.isFinite, d.magnitude < 9.0e15 { return Int(d) }
        return nil
    }
}

extension Info {
    init(from decoder: Decoder) throws {
        self.init()
        let c = try decoder.container(keyedBy: DynamicKey.self)
        for k in c.allKeys {
            if k.stringValue == "느낌칩" {
                chips = (try? c.decode([String].self, forKey: k)) ?? []
            } else if k.stringValue == "답" {   // 객체면 문자열 값만 (null·다른 형은 버림)
                if let a = try? c.nestedContainer(keyedBy: DynamicKey.self, forKey: k) {
                    var m: [String: String] = [:]
                    for q in a.allKeys { if let v = try? a.decode(String.self, forKey: q) { m[q.stringValue] = v } }
                    answers = m
                }
            } else if let v = try? c.decode(String.self, forKey: k) {
                s[k.stringValue] = v
            }
        }
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: DynamicKey.self)
        for (k, v) in s where k != "느낌칩" && k != "답" {
            try c.encode(v, forKey: DynamicKey(k))
        }
        try c.encode(chips, forKey: DynamicKey("느낌칩"))
        if let a = answers { try c.encode(a, forKey: DynamicKey("답")) }
    }
}

extension MediaItem {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let i = c.soft(String.self, .id) ?? ""
        let k = c.soft(String.self, .kind) ?? "사진"
        let n = c.soft(String.self, .name) ?? ""
        id = i
        kind = k
        name = n.isEmpty ? (k == "영상" ? "VID_\(i).mp4" : "IMG_\(i).jpg") : n
        t = c.soft(String.self, .t) ?? ""
        file = c.soft(String.self, .file) ?? ""
        thumb = c.soft(String.self, .thumb)
    }
}

extension Job {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = c.soft(String.self, .id) ?? ""
        kind = c.soft(String.self, .kind) ?? ""
        at = c.softInt(.at) ?? 0
        msg = c.soft(String.self, .msg) ?? ""
    }
}

extension DraftMedia {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        file = c.soft(String.self, .file) ?? ""
        kind = c.soft(String.self, .kind) ?? "사진"
    }
}

extension Block {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        media = c.softInt(.media)
        text = c.soft(String.self, .text) ?? ""
        sec = c.soft(Double.self, .sec)
        cap = c.soft(String.self, .cap)
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        if let m = media {
            try c.encode(m, forKey: .media)
        } else {
            try c.encodeNil(forKey: .media)        // 키를 빼면 서버가 500
        }
        try c.encode(text, forKey: .text)
        try c.encodeIfPresent(sec, forKey: .sec)
        try c.encodeIfPresent(cap, forKey: .cap)
    }
}

extension Draft {
    init(from decoder: Decoder) throws {
        self.init()
        let c = try decoder.container(keyedBy: CodingKeys.self)
        kind = c.soft(String.self, .kind)
        title = c.soft(String.self, .title) ?? ""
        notice = c.soft([String].self, .notice) ?? []
        ad = c.soft(String.self, .ad)
        blocks = c.soft([Block].self, .blocks) ?? []
        caption = c.soft(String.self, .caption)
        account = c.soft(String.self, .account)
        link = c.soft(String.self, .link)
        place = c.soft(String.self, .place)
        map = c.soft(String.self, .map)
        mapName = c.soft(String.self, .mapName)
        pin = c.soft(String.self, .pin)
        card = c.soft([[String]].self, .card)
        hashtags = c.soft([String].self, .hashtags) ?? []
        media = c.soft([DraftMedia].self, .media) ?? []
        made = c.soft(String.self, .made)
        revision = c.softInt(.revision) ?? 0
        auto = c.softInt(.auto) ?? 0
    }
}

extension Post {
    // id 가 없거나 info 가 객체가 아니면 throw (그 글은 버림)
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        guard let pid = c.soft(String.self, .id), !pid.isEmpty else {
            throw DecodingError.dataCorruptedError(forKey: .id, in: c, debugDescription: "id 없음")
        }
        id = pid
        info = try c.decode(Info.self, forKey: .info)
        created = c.softInt(.created) ?? 0
        updated = c.softInt(.updated) ?? 0
        media = c.soft([MediaItem].self, .media) ?? []
        draft = c.soft(Draft.self, .draft)
        prevDraft = c.soft(Draft.self, .prevDraft)
        undone = c.soft(Bool.self, .undone) ?? false
        warns = c.soft([String].self, .warns) ?? []
        job = c.soft(Job.self, .job)
        error = c.soft(String.self, .error) ?? ""
        url = c.soft(String.self, .url) ?? ""
        doneAt = c.softInt(.doneAt)
        copied = c.soft(Bool.self, .copied) ?? false
        copiedText = c.soft(Bool.self, .copiedText) ?? false
        savedPhotos = c.soft(Bool.self, .savedPhotos) ?? false
        titleCopied = c.soft(Bool.self, .titleCopied) ?? false
        dirty = c.soft(Bool.self, .dirty) ?? false
        mediaChanged = c.soft(Bool.self, .mediaChanged) ?? false
        openFields = c.soft(Bool.self, .openFields)
        piece = c.softInt(.piece)
    }
}
