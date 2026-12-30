// 글·사진·초안 모델. JSON 키 = 웹 키(한글 포함) 그대로. 설계 문서 §5.1·§5.2.
// 읽기: 키 없음·null·형이 다름 → 기본값. 모르는 키는 Post·Draft·Block 의 extra 에 그대로 보관했다가 다시 쓴다
// (웹·서버가 새 칸을 더해도 아이폰에서 고쳐 저장할 때 지우지 않게, 평가보고서 V02 1단계. 안드로이드 extra 와 같음).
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
    // 영상 720p 사본 (영상공유설계안_V01, 웹 sync.js vidRun·fetchMedia)
    var vr: Bool? = nil       // 사본이 내 계정 보관함 <계정id>/<id>.mp4 에 있음 (동기화 칸)
    var vo: Double? = nil     // 사본이 원본에서 잘라 낸 앞부분 초 (0 이면 키 없음, 동기화 칸)
    var cp: Bool? = nil       // 이 기기의 file 이 받은 사본 (기기 전용)
    var cpo: Double? = nil    // 받은 사본의 vo (원래 기기가 구간을 바꿔 다시 올렸으면 새로 받음, 기기 전용)
    var noUpV: Bool? = nil    // 올릴 수 없는 영상 (용량 초과·줄이기 실패), 다시 시도하지 않음 (기기 전용)
    var vdur: Double? = nil   // 올린 원본 영상 길이 초 (기기 전용)

    enum CodingKeys: String, CodingKey { case id, name, kind, t, file, thumb, remote, th, w, h, gone, noUp, vr, vo, cp, cpo, noUpV, vdur }

    /// 받은 사본(cp)은 원본에서 vo 초 뒤부터라 시작점에서 그만큼 뺀다 (웹 clipStart·sheet off)
    var clipOff: Double { cp == true ? (vo ?? 0) : 0 }

    /// 글을 열 때 받아야 하는가 (웹 fetchMedia need): 이 기기에 없는 사진·영상 사본·썸네일, 또는 구간이 바뀐 받은 사본
    var needFetch: Bool {
        guard gone != true, MediaItem.safeID(id) else { return false }
        if file.isEmpty && (remote == true || vr == true || (th == true && thumb == nil)) { return true }
        return cp == true && vr == true && (cpo ?? 0) != (vo ?? 0)
    }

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
    var feel: String? = nil   // 요청 때의 질문 답·느낀 점 (웹 job.feel, 끝나면 Post.draftFeel 로)

    enum CodingKeys: String, CodingKey { case id, kind, at, msg, feel }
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
    var whole: Bool?          // 릴스 메뉴판처럼 전체를 보여야 하는 사진 → 액자 (서버가 true 일 때만 키를 씀)
    var x: Double?            // 릴스: AI 가 본 그 장면 주인공 가로 위치 0~1 (화면이 그 ±0.08 안에서 따라감, 2026-12-20)
    var hi: String?           // 릴스: 자막에서 색을 넣을 낱말 (서버 dress, 2026-12-30)
    var step: String?         // 릴스: 위 가운데 순서 번호 옆 이름 ('채소')
    var stop: Bool?           // 릴스: 흑백 '잠깐!' 장면
    var extra: [String: JSONAny] = [:]   // 모르는 칸 (그대로 다시 씀)

    enum CodingKeys: String, CodingKey, CaseIterable { case media, text, sec, cap, start, whole, x, hi, step, stop }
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
    var cardShare: String?    // 끝 카드 둘째 알약 = 보내기 권유 (서버 card_share, 2026-12-20 회의)
    // 화면 모양 V03 (서버 card_more·badge_of, 2026-12-30). 예전 초안에는 없음
    var cardName: String?     // 끝 카드 머리의 가게 이름 (없으면 title)
    var cardFoot: String?     // 끝 카드 바닥글: 방문 기준·내 계정
    var cardSec: Double?      // 끝 카드 길이 초 (Rules.cardSec 로 읽을 것)
    var tease: String?        // 셋째 장면 예고 칩
    var badge: [String]?      // 첫 장면 가격 스티커 [작은 글, 가격]
    var cardRead: String?     // 메뉴판 사진에서 읽어 확인이 필요한 가격 줄 ('공기밥 1,000원')
    /// 끝 카드를 그릴지 (웹 hasCard): 줄이 있거나 보내기 권유가 있으면
    var hasCard: Bool { !(card ?? []).isEmpty || !(cardShare ?? "").isEmpty }
    var hooks: [String]?      // 릴스 첫 장면 훅 후보 (R-01). 고르면 첫 블록 text 가 된다
    var hashtags: [String] = []
    var media: [DraftMedia] = []
    var made: String?
    var revision = 0
    var auto = 0
    var extra: [String: JSONAny] = [:]   // 모르는 칸 (서버가 새로 더한 see 등, 그대로 다시 씀)
    var isReels: Bool { kind == "reels" }

    enum CodingKeys: String, CodingKey, CaseIterable {
        case kind, title, notice, ad, blocks, caption, account, link, place, map, mapName, pin, card, cardHead, cardShare, cardName, cardFoot, cardSec, tease, badge, cardRead, best, hooks, hashtags, media, made, revision, auto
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
    var cardOk: String?       // [맞아요]를 누른 메뉴판 가격 줄 (웹 p.cardOk). 초안의 cardRead 와 같으면 안내를 숨긴다
    var draftFeel: String?    // 이 초안이 본 질문 답·느낀 점 (웹 p.draftFeel). 지금 feeling 과 다르면 초안 위 [바뀐 내용 반영하기]
    var music: String?        // 릴스 배경 음악 id (웹 p.music, '' = 없음, 키 없음 = 마지막에 고른 곡)
    var voice: VoicePick?     // 릴스 음성 고르기·읽을 문장 (웹 p.voice, 키 없음 = 없음)
    var voiceMade: [String: VoiceMade]? = nil   // 만든 소리 (웹 p._voice, 기기 전용: rules.js SYNC_SKIP)
    var igJob: IgJob?         // 인스타에 올리는 중인 서버 작업 (웹 p.igJob = {id, at}, 끝나면 키 없음)
    var trashed: Int?         // 휴지통에 넣은 시각 ms (웹 p.trashed, 키 없음 = 휴지통 아님). 2일 지나면 지움
    var labelOk: Int?         // 유료 파트너십 레이블을 켰다고 체크한 시각 ms (웹 p.labelOk, 0·키 없음 = 체크 안 함)
    // 기기 간 동기화 (웹 sync.js, 기기 전용 칸 = rules.js SYNC_SKIP). nil = 키 없음
    var syncRev: Int? = nil       // 서버 판 번호 (0·nil = 아직 안 올림)
    var syncDirty: Bool? = nil    // 안 보낸 수정이 있음
    var syncSig: String? = nil    // 마지막으로 맞춘 내용 (rules.js syncSig)
    var extra: [String: JSONAny] = [:]   // 모르는 칸 (웹이 새로 더한 칸, 그대로 다시 씀)

    enum CodingKeys: String, CodingKey, CaseIterable {
        case id, created, updated, media, info, draft, prevDraft, undone, warns, job, error, url, doneAt
        case copied, copiedText, savedPhotos, titleCopied, dirty, mediaChanged, openFields, piece
        case attached, stats, after, igPosted, music, draftFeel, cardOk, igJob, trashed, labelOk, voice
        case voiceMade = "_voice"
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

/// 아무 JSON 값 (모르는 칸을 형 그대로 보관). 정수는 Double 로 (2^53 넘는 값은 정밀도가 줄어듦 — ms 시각까지는 그대로)
indirect enum JSONAny: Codable, Equatable {
    case null, bool(Bool), num(Double), str(String), arr([JSONAny]), obj([String: JSONAny])

    init(from decoder: Decoder) throws {
        let c = try decoder.singleValueContainer()
        if c.decodeNil() { self = .null }
        else if let b = try? c.decode(Bool.self) { self = .bool(b) }   // JSON true/false 만 (숫자 1 은 Bool 로 안 읽힘)
        else if let n = try? c.decode(Double.self) { self = .num(n) }
        else if let t = try? c.decode(String.self) { self = .str(t) }
        else if let a = try? c.decode([JSONAny].self) { self = .arr(a) }
        else { self = .obj(try c.decode([String: JSONAny].self)) }
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.singleValueContainer()
        switch self {
        case .null: try c.encodeNil()
        case .bool(let b): try c.encode(b)
        case .num(let n): try c.encode(n)
        case .str(let t): try c.encode(t)
        case .arr(let a): try c.encode(a)
        case .obj(let o): try c.encode(o)
        }
    }
}

/// 모델에 없는 키만 모은다 (같은 decoder 에서 이름 컨테이너를 한 번 더 연다)
fileprivate func unknownKeys<K: CodingKey & CaseIterable>(_ decoder: Decoder, _ known: K.Type) -> [String: JSONAny] {
    guard let c = try? decoder.container(keyedBy: Info.DynamicKey.self) else { return [:] }
    let names = Set(K.allCases.map { $0.stringValue })
    var out: [String: JSONAny] = [:]
    for k in c.allKeys where !names.contains(k.stringValue) {
        if let v = try? c.decode(JSONAny.self, forKey: k) { out[k.stringValue] = v }
    }
    return out
}

/// 보관한 모르는 키를 같은 객체에 다시 쓴다
fileprivate func writeUnknown(_ extra: [String: JSONAny], _ encoder: Encoder) throws {
    guard !extra.isEmpty else { return }
    var c = encoder.container(keyedBy: Info.DynamicKey.self)
    for (k, v) in extra { try c.encode(v, forKey: Info.DynamicKey(k)) }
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
        vr = c.soft(Bool.self, .vr)
        vo = c.soft(Double.self, .vo)
        cp = c.soft(Bool.self, .cp)
        cpo = c.soft(Double.self, .cpo)
        noUpV = c.soft(Bool.self, .noUpV)
        vdur = c.soft(Double.self, .vdur)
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
        hi = c.soft(String.self, .hi)
        step = c.soft(String.self, .step)
        stop = c.soft(Bool.self, .stop)
        extra = unknownKeys(decoder, CodingKeys.self)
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
        try c.encodeIfPresent(hi, forKey: .hi)
        try c.encodeIfPresent(step, forKey: .step)
        try c.encodeIfPresent(stop, forKey: .stop)
        try writeUnknown(extra, encoder)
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
        cardShare = c.soft(String.self, .cardShare)
        cardName = c.soft(String.self, .cardName)
        cardFoot = c.soft(String.self, .cardFoot)
        cardSec = c.soft(Double.self, .cardSec)
        tease = c.soft(String.self, .tease)
        badge = c.soft([String].self, .badge)
        cardRead = c.soft(String.self, .cardRead)
        best = c.softInt(.best)
        hooks = c.soft([String].self, .hooks)
        hashtags = c.soft([String].self, .hashtags) ?? []
        media = c.soft([DraftMedia].self, .media) ?? []
        made = c.soft(String.self, .made)
        revision = c.softInt(.revision) ?? 0
        auto = c.softInt(.auto) ?? 0
        extra = unknownKeys(decoder, CodingKeys.self)
    }

    // 예전 합성 인코딩과 같게: 값 있는 칸은 encode, nil 이면 키 없음 + 모르는 칸
    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encodeIfPresent(kind, forKey: .kind)
        try c.encode(title, forKey: .title)
        try c.encode(notice, forKey: .notice)
        try c.encodeIfPresent(ad, forKey: .ad)
        try c.encode(blocks, forKey: .blocks)
        try c.encodeIfPresent(caption, forKey: .caption)
        try c.encodeIfPresent(account, forKey: .account)
        try c.encodeIfPresent(link, forKey: .link)
        try c.encodeIfPresent(place, forKey: .place)
        try c.encodeIfPresent(map, forKey: .map)
        try c.encodeIfPresent(mapName, forKey: .mapName)
        try c.encodeIfPresent(pin, forKey: .pin)
        try c.encodeIfPresent(card, forKey: .card)
        try c.encodeIfPresent(cardHead, forKey: .cardHead)
        try c.encodeIfPresent(cardShare, forKey: .cardShare)
        try c.encodeIfPresent(cardName, forKey: .cardName)
        try c.encodeIfPresent(cardFoot, forKey: .cardFoot)
        try c.encodeIfPresent(cardSec, forKey: .cardSec)
        try c.encodeIfPresent(tease, forKey: .tease)
        try c.encodeIfPresent(badge, forKey: .badge)
        try c.encodeIfPresent(cardRead, forKey: .cardRead)
        try c.encodeIfPresent(best, forKey: .best)
        try c.encodeIfPresent(hooks, forKey: .hooks)
        try c.encode(hashtags, forKey: .hashtags)
        try c.encode(media, forKey: .media)
        try c.encodeIfPresent(made, forKey: .made)
        try c.encode(revision, forKey: .revision)
        try c.encode(auto, forKey: .auto)
        try writeUnknown(extra, encoder)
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
        draftFeel = c.soft(String.self, .draftFeel)
        cardOk = c.soft(String.self, .cardOk)
        voice = c.soft(VoicePick.self, .voice)
        voiceMade = c.soft([String: VoiceMade].self, .voiceMade)
        igJob = c.soft(IgJob.self, .igJob)
        trashed = c.softInt(.trashed)
        labelOk = c.softInt(.labelOk)
        syncRev = c.softInt(.syncRev)
        syncDirty = c.soft(Bool.self, .syncDirty)
        syncSig = c.soft(String.self, .syncSig)
        extra = unknownKeys(decoder, CodingKeys.self)
    }

    // 예전 합성 인코딩과 같게: 값 있는 칸은 encode, nil 이면 키 없음 + 모르는 칸
    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(created, forKey: .created)
        try c.encode(updated, forKey: .updated)
        try c.encode(media, forKey: .media)
        try c.encode(info, forKey: .info)
        try c.encodeIfPresent(draft, forKey: .draft)
        try c.encodeIfPresent(prevDraft, forKey: .prevDraft)
        try c.encode(undone, forKey: .undone)
        try c.encode(warns, forKey: .warns)
        try c.encodeIfPresent(job, forKey: .job)
        try c.encode(error, forKey: .error)
        try c.encode(url, forKey: .url)
        try c.encodeIfPresent(doneAt, forKey: .doneAt)
        try c.encode(copied, forKey: .copied)
        try c.encode(copiedText, forKey: .copiedText)
        try c.encode(savedPhotos, forKey: .savedPhotos)
        try c.encode(titleCopied, forKey: .titleCopied)
        try c.encode(dirty, forKey: .dirty)
        try c.encode(mediaChanged, forKey: .mediaChanged)
        try c.encodeIfPresent(openFields, forKey: .openFields)
        try c.encodeIfPresent(piece, forKey: .piece)
        try c.encodeIfPresent(attached, forKey: .attached)
        try c.encodeIfPresent(stats, forKey: .stats)
        try c.encodeIfPresent(after, forKey: .after)
        try c.encodeIfPresent(igPosted, forKey: .igPosted)
        try c.encodeIfPresent(music, forKey: .music)
        try c.encodeIfPresent(draftFeel, forKey: .draftFeel)
        try c.encodeIfPresent(cardOk, forKey: .cardOk)
        try c.encodeIfPresent(voice, forKey: .voice)
        try c.encodeIfPresent(voiceMade, forKey: .voiceMade)
        try c.encodeIfPresent(igJob, forKey: .igJob)
        try c.encodeIfPresent(trashed, forKey: .trashed)
        try c.encodeIfPresent(labelOk, forKey: .labelOk)
        try c.encodeIfPresent(syncRev, forKey: .syncRev)
        try c.encodeIfPresent(syncDirty, forKey: .syncDirty)
        try c.encodeIfPresent(syncSig, forKey: .syncSig)
        try writeUnknown(extra, encoder)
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
