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
    // 기기 간 동기화 (Store+Sync.swift, 웹 sync.js). nil = 키 없음
    var remote: Bool? = nil   // 줄인 사진을 내 계정 보관함 <계정id>/<id>.jpg 에 올림
    var th: Bool? = nil       // 썸네일을 <계정id>/<id>_t.jpg 에 올림
    var w: Double? = nil      // 웹이 적는 사진 크기 (받은 값을 그대로 지킨다)
    var h: Double? = nil
    var gone: Bool? = nil     // 보관함에서도 지워짐 → 썸네일만 (기기 전용)
    var noUp: Bool? = nil     // 못 읽는 사진이라 이 기기에만 (기기 전용)

    enum CodingKeys: String, CodingKey { case id, name, kind, t, file, thumb, remote, th, w, h, gone, noUp }

    /// 이 기기에 원본 파일이 없으면(다른 기기에서 넣은 사진·영상) 썸네일을 사진으로 대신 쓴다. 둘 다 없으면 nil
    var local: MediaItem? {
        if !file.isEmpty { return self }
        guard let t = thumb, !t.isEmpty else { return nil }
        var m = self
        m.kind = "사진"
        m.file = t
        return m
    }

    /// 보관함 경로에 써도 되는 사진 id 인가 (웹 rules.js 와 같은 /^[\w-]{1,64}$/)
    static func safeID(_ id: String) -> Bool {
        id.range(of: "^[A-Za-z0-9_-]{1,64}$", options: .regularExpression) != nil
    }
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
    var start: Double?        // 릴스 영상 장면을 몇 초부터 쓸지 (R-03, 0 이면 키 없음)
    var whole: Bool?          // 릴스 메뉴판처럼 글씨를 끝까지 보여야 하는 장면 → 꽉 채워 훑기 (서버가 true 일 때만 키를 씀)
    var x: Double?            // 릴스: AI 가 본 그 장면 주인공 가로 위치 0~1 (화면이 그 ±0.08 안에서 따라감, 2026-12-20)

    enum CodingKeys: String, CodingKey { case media, text, sec, cap, start, whole, x }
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
    var best: Int?            // 릴스 대표 사진 번호 (서버 AI, 인스타 표지 자리)
    var cardHead: String?     // 정보 카드 머리말 (서버 card_head: 글 종류·분야로 권유 하나, 없으면 예전 문구)
    var hooks: [String]?      // 릴스 첫 장면 훅 후보 (R-01). 고르면 첫 블록 text 가 된다
    var hashtags: [String] = []
    var media: [DraftMedia] = []
    var made: String?
    var revision = 0
    var auto = 0
    var isReels: Bool { kind == "reels" }

    enum CodingKeys: String, CodingKey {
        case kind, title, notice, ad, blocks, caption, account, link, place, map, mapName, pin, card, cardHead, best, hooks, hashtags, media, made, revision, auto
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
    var attached: [String]?   // 가이드 필수 첨부 중 넣었다고 체크한 것 (B-04, 웹 p.attached)
    var stats: Stats?         // 조회수 등 성과 (G-01·R-04, 웹 p.stats)
    var after: [String: Bool]?   // 게시 뒤 할 일 체크 (R-05, 웹 p.after: label = 유료 파트너십 레이블)
    var igPosted: String?     // 인스타에 올린 미디어 id (성과 불러오기용, 웹 p.igPosted)
    var music: String?        // 릴스 배경 음악 id (웹 p.music, '' = 없음, 키 없음 = 마지막에 고른 곡)
    var igJob: IgJob?         // 인스타에 올리는 중인 서버 작업 (웹 p.igJob = {id, at}, 끝나면 키 없음)
    var trashed: Int?         // 휴지통에 넣은 시각 ms (웹 p.trashed, 키 없음 = 휴지통 아님). 2일 지나면 지움
    // 기기 간 동기화 (웹 sync.js, 기기 전용 칸 = rules.js SYNC_SKIP). nil = 키 없음
    var syncRev: Int? = nil       // 서버 판 번호 (0·nil = 아직 안 올림)
    var syncDirty: Bool? = nil    // 안 보낸 수정이 있음
    var syncSig: String? = nil    // 마지막으로 맞춘 내용 (rules.js syncSig)

    enum CodingKeys: String, CodingKey {
        case id, created, updated, media, info, draft, prevDraft, undone, warns, job, error, url, doneAt
        case copied, copiedText, savedPhotos, titleCopied, dirty, mediaChanged, openFields, piece
        case attached, stats, after, igPosted, music, igJob, trashed
        case syncRev, syncDirty, syncSig
    }
}

/// 인스타 올리기 서버 작업 (웹 p.igJob). at = 시작 시각 ms (15분 넘으면 결과를 못 받은 것으로)
struct IgJob: Codable, Equatable {
    var id: String
    var at: Int
}

/// 성과 (웹 p.stats). views 는 숫자 문자열("150")도 숫자로 읽는다 (웹 +views)
struct Stats: Codable, Equatable {
    var views: Int?
    var at: Int?
    var reach: Int?
    var saved: Int?
    var shares: Int?
    var watch: Double?        // 평균 시청 초

    enum CodingKeys: String, CodingKey { case views, at, reach, saved, shares, watch }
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
        remote = c.soft(Bool.self, .remote)
        th = c.soft(Bool.self, .th)
        w = c.soft(Double.self, .w)
        h = c.soft(Double.self, .h)
        gone = c.soft(Bool.self, .gone)
        noUp = c.soft(Bool.self, .noUp)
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
        start = c.soft(Double.self, .start)
        whole = c.soft(Bool.self, .whole)
        x = c.soft(Double.self, .x)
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
        try c.encodeIfPresent(start, forKey: .start)
        try c.encodeIfPresent(whole, forKey: .whole)
        try c.encodeIfPresent(x, forKey: .x)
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
        cardHead = c.soft(String.self, .cardHead)
        best = c.softInt(.best)
        hooks = c.soft([String].self, .hooks)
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
        attached = c.soft([String].self, .attached)
        stats = c.soft(Stats.self, .stats)
        after = c.soft([String: Bool].self, .after)
        igPosted = c.soft(String.self, .igPosted)
        music = c.soft(String.self, .music)
        igJob = c.soft(IgJob.self, .igJob)
        trashed = c.softInt(.trashed)
        syncRev = c.softInt(.syncRev)
        syncDirty = c.soft(Bool.self, .syncDirty)
        syncSig = c.soft(String.self, .syncSig)
    }
}

extension Stats {
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        func n(_ k: CodingKeys) -> Int? {   // 숫자 또는 숫자 문자열 ('1,200' 같은 건 nil = 웹 NaN)
            if let v = c.softInt(k) { return v }
            if let s = c.soft(String.self, k) { return Int(s.trimmingCharacters(in: .whitespaces)) }
            return nil
        }
        views = n(.views)
        at = n(.at)
        reach = n(.reach)
        saved = n(.saved)
        shares = n(.shares)
        watch = c.soft(Double.self, .watch)
    }
}

/// 동기화 수파베이스 주소·공개 키 (Services/Supa.swift 가 씀. 규칙 점검이 검사할 수 있게 Core 에 둠)
struct SupaConf: Codable, Equatable {
    let url: String   // https://<ref>.supabase.co (끝 / 없음)
    let key: String   // sb_publishable_…

    /// 이 앱의 수파베이스 (보안: 서버 주소를 악성으로 바꿔도 비밀번호가 다른 곳으로 가지 않게 이 주소만 받는다)
    static let host = "blvydacsogfiektodsql.supabase.co"

    /// 서버가 준 값이 https://<이 앱의 수파베이스> + 공개 키일 때만 쓴다 (다른 값이면 동기화를 켜지 않음)
    static func valid(_ url: String?, _ key: String?) -> SupaConf? {
        guard var u = url?.trimmingCharacters(in: .whitespacesAndNewlines), let k = key?.trimmingCharacters(in: .whitespacesAndNewlines),
              k.hasPrefix("sb_publishable_"), !k.contains("\n") else { return nil }
        while u.hasSuffix("/") { u.removeLast() }
        guard let c = URLComponents(string: u), c.scheme?.lowercased() == "https", c.host?.lowercased() == host,
              c.user == nil, c.password == nil, c.port == nil, c.path.isEmpty, c.query == nil, c.fragment == nil else { return nil }
        return SupaConf(url: u, key: k)
    }
}
