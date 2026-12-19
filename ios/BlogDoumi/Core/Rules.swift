// 웹(static/index.html) 규칙을 그대로 옮긴 것. 설계 문서 §5.7·§5.8, 화면명세 1·5·14·15·19장.
// Foundation 만 쓴다 (Actions 1단계에서 swiftc 로 따로 컴파일·실행됨).
import Foundation

enum WarnBtn: Equatable {
    case ask(label: String, q: String)
    case prefill(label: String, text: String)
    case pickMore
    case goInfo
    case goQa     // 짧다는 경고: 정보 탭의 인터뷰 질문으로
}

struct WarnRow: Equatable {
    let text: String
    let buttons: [WarnBtn]
}

// 따라하기 한 단계. 조건(when)은 화면 묶음이 상태로 판정한다. textReels 는 릴스 초안일 때 문구(없으면 text 와 같음).
struct Tip: Equatable {
    let id: String
    let go: Bool
    let text: String
    let textReels: String
}

enum Rules {
    // ---------- 상수 (화면명세 1장·19장 원문 그대로) ----------
    static let TYPES: [(name: String, code: String, desc: String)] = [
        ("체험단", "exp", "가게·서비스 방문 후기"), ("제품리뷰", "prod", "받은 제품 사용 후기"),
        ("쿠팡", "cp", "쿠팡파트너스 링크 글"), ("내돈내산", "own", "내 돈으로 간 곳·산 것")]
    static let CHANNELS: [(value: String, code: String, band: String, desc: String)] = [
        ("블로그", "blog", "네이버 블로그", "블로그 글"), ("인스타", "ig", "인스타 릴스", "릴스·캡션"),
        ("둘다", "both", "둘 다", "블로그 + 릴스 한 번에")]
    static let GUIDE: Set<String> = ["체험단", "제품리뷰"]
    static let FIELDS: [(key: String, label: String, hint: String)] = [
        ("대상", "가게·제품 이름", "예) 판교 OO파스타"),
        ("소개", "가게·제품 소개", "업체 소개·대표 메뉴·꼭 강조할 점. 가이드를 붙여넣으면 채워져요"),
        ("제공받은것", "제공받은 것", "예) 2인 식사권 / 원고료도 받았으면 식사권 및 원고료"),
        ("쿠팡링크", "쿠팡 링크", "쿠팡파트너스에서 만든 링크"),
        ("필수키워드", "필수 키워드", "쉼표로 구분"),
        ("필수해시태그", "필수 해시태그", "예) #판교맛집 #파스타"),
        ("최소사진수", "최소 사진 수", "숫자만"),
        ("최소글자수", "최소 글자 수", "숫자만"),
        ("지도", "주소", "글 끝에 위치·네이버 지도 링크로 들어가요"),
        ("마감일", "리뷰 마감일", ""),
        ("키워드횟수", "키워드 최소 횟수", "본문에 몇 번 이상 (숫자만)"),
        ("제목키워드", "제목에 꼭 넣을 키워드", "쉼표로 구분"),
        ("영상필수", "영상 필수", "필수면 예"),
        ("금지사항", "가이드 금지 사항", "예) 다른 업체 언급 금지"),
        ("계정태그", "인스타 계정 태그", "예) @pangyo_pasta (가이드에 있으면 채워져요)")]
    static let BLOG_ONLY = ["최소글자수", "키워드횟수", "제목키워드"]
    static let SHOW: [(type: String, keys: [String])] = [
        ("체험단", ["소개", "마감일", "제공받은것", "필수키워드", "키워드횟수", "제목키워드", "필수해시태그", "최소사진수", "최소글자수", "영상필수", "지도", "금지사항"]),
        ("제품리뷰", ["소개", "마감일", "제공받은것", "필수키워드", "키워드횟수", "제목키워드", "필수해시태그", "최소사진수", "최소글자수", "영상필수", "금지사항"]),
        ("쿠팡", ["쿠팡링크", "제공받은것"]),
        ("내돈내산", ["지도", "필수키워드", "필수해시태그", "제공받은것"])]
    static let AREAS = ["맛집", "가전", "뷰티", "육아"]
    static let PLATFORMS = ["리뷰노트", "레뷰", "디너의여왕", "리뷰플레이스", "서울오빠", "강남맛집", "미블", "링블", "태그바이", "투잡커넥트"]
    /// 인터뷰 질문 (웹 QA · QA_MORE): (질문, 예시). 답한 만큼 글이 길어진다
    static let QA: [String: [(q: String, ex: String)]] = [
        "맛집": [("주문한 메뉴와 가격", "예) 크림파스타 18,000원, 마르게리타 피자"), ("가장 맛있던 메뉴와 맛", "예) 크림이 꾸덕하고 면이 쫄깃했어요"), ("누구와, 어떤 날", "예) 남편과 금요일 저녁 데이트"), ("웨이팅·예약·주차", "예) 7시에 10분 기다림, 건물 주차 2시간 무료"), ("아쉬웠던 점 하나", "예) 피자가 조금 짰어요"), ("다시 갈지, 누구에게 추천할지", "예) 데이트로 또 갈래요")],
        "방문": [("받은 서비스·프로그램", "예) 60분 전신 관리"), ("가장 좋았던 순간", "예) 어깨 뭉친 곳을 오래 풀어 주셨어요"), ("누구와, 언제", "예) 혼자 토요일 오전"), ("예약·대기·주차", "예) 네이버 예약, 대기 없음"), ("아쉬웠던 점 하나", "예) 샤워실이 좁았어요"), ("다시 갈지, 누구에게 추천할지", "예) 거북목 직장인에게 추천")],
        "제품": [("쓰게 된 계기·쓰는 상황", "예) 아침마다 바빠서 / 원룸 주방에서"), ("써 본 기간", "예) 2주 동안 매일"), ("가장 좋았던 점 (구체적으로)", "예) 5분이면 세척 끝"), ("아쉬웠던 점 하나", "예) 생각보다 무거워요"), ("누구에게 추천할지", "예) 1~2인 가구")],
    ]
    static let QA_MORE: [String: [(q: String, ex: String)]] = [
        "뷰티": [("내 피부 타입·고민", "예) 수부지, 볼에 붉은기")],
        "육아": [("아이 나이(개월)·반응", "예) 18개월, 혼자서도 잘 써요")],
        "가전": [("놓은 곳·크기 느낌", "예) 원룸 주방 선반에 딱 맞아요")],
    ]

    static let FEEL: [String: [String]] = [
        "맛집": ["맛있었어요", "양이 넉넉해요", "가성비 좋아요", "분위기 좋아요", "직원이 친절해요", "재방문 의사 있어요", "웨이팅이 있었어요", "주차가 편해요", "주차가 불편해요", "간이 조금 셌어요"],
        "가전": ["성능 만족해요", "사용법이 쉬워요", "디자인이 예뻐요", "관리가 편해요", "소음이 조금 있어요", "생각보다 커요", "가격 대비 만족해요"],
        "뷰티": ["발림성이 좋아요", "촉촉하게 느껴졌어요", "향이 좋아요", "오래 가는 편이에요", "바른 뒤 따갑거나 불편하진 않았어요(제 피부 기준)", "색이 예뻐요", "용량이 조금 적어요"],
        "육아": ["아이가 좋아해요", "세척이 편해요", "만듦새가 단단해 보여요", "가벼워요", "부피가 커요", "가격 대비 만족해요"],
        "": ["만족해요", "디자인이 좋아요", "가격 대비 만족해요", "쓰기 편해요", "아쉬운 점도 있어요"]]
    static let STEPS = ["접수", "사진", "초안", "검사", "복사", "발행"]
    static let QUICK_REELS = ["자막을 더 짧게", "첫 장면 훅을 더 강하게", "캡션 다시 써 줘", "커버 문구 다시 지어 줘", "전체를 20초 안으로"]
    static let QUICK = ["더 길게 써 줘", "더 짧게 줄여 줘", "말투를 더 친근하게", "더 담백하게", "제목 다시 지어 줘"]
    static let JOB: [String: String] = ["draft": "초안 쓰는 중", "revise": "고치는 중", "guide": "가이드 읽는 중"]
    static let DATA_NOTE = "무료 제미나이로 보내는 사진과 글(느낀 점, 붙여넣은 가이드)은 구글이 서비스 개선에 쓰고 사람이 볼 수도 있어요. 얼굴·영수증·집 안 사진, 연락처·주소 같은 개인정보는 빼 주세요."
    static let MAX_B64 = 15_000_000
    static let NAVER_URL = "^https?://((m\\.)?blog\\.naver\\.com|naver\\.me)/"
    static let INSTA_URL = "^https?://(www\\.)?instagram\\.com/"
    static let SITES: [(name: String, url: String)] = [
        ("리뷰노트", "https://www.reviewnote.co.kr/"), ("레뷰", "https://www.revu.net/"), ("디너의여왕", "https://dinnerqueen.net/"),
        ("리뷰플레이스", "https://www.reviewplace.co.kr/"), ("서울오빠", "https://www.seoulouba.co.kr/"),
        ("강남맛집", "https://xn--939au0g4vj8sq.net/"), ("미블", "https://www.mrblog.net/"), ("링블", "https://www.ringble.co.kr/"),
        ("태그바이", "https://tagby.io/")]   // '투잡커넥트'는 SITES 에 없다 → 사이트 버튼 안 나옴
    static let STYLE: [(group: String, items: [String])] = [
        ("길이", ["더 길게 써 줘", "더 짧게 줄여 줘"]), ("말투", ["말투를 더 친근하게", "더 담백하게"]),
        ("자막", ["자막을 더 짧게"]), ("훅", ["첫 장면 훅을 더 강하게"])]
    static let TIPS: [Tip] = [
        tip("new", true, "여기를 눌러 블로그에 올릴 사진·영상을 고르세요. 여러 장을 한 번에 골라도 돼요."),
        tip("chan", false, "먼저 어디에 올릴지 고르세요. 네이버 블로그, 인스타 릴스, 또는 [둘 다](한 번에 두 개)를 고를 수 있어요."),
        tip("cal", false, "마감일이 있으면 이 버튼으로 폰 달력에 넣어 두세요. 마감을 놓치지 않아요."),
        tip("type", false, "글 종류를 고르세요. 체험단 · 받은 제품 · 쿠팡 · 내 돈으로 간 곳(내돈내산) 중 하나예요."),
        tip("guide", false, "체험단 사이트의 가이드 글을 통째로 복사해 왔다면 이 버튼을 누르세요. 키워드·사진 수 칸이 저절로 채워져요. 없으면 [다음]."),
        tip("photos", false, "고른 사진이에요. 사진 하나를 누르고 옮길 자리를 누르면 순서가 바뀌어요. [추가]로 더 넣을 수 있어요."),
        tip("feel", false, "바로 아래에서 느낀 점을 체크하세요. 그 아래 질문에 짧게 답하면(메뉴·가격·누구와 등) 글이 길고 생생해져요."),
        tip("draft", true, "준비됐으면 [초안 만들기]를 누르세요 (인스타는 [릴스 초안 만들기]). 보통 20~40초 걸리고, 기다리는 동안 다른 앱을 써도 돼요."),
        tip("warns", false, "올리기 전에 고칠 것이 여기 나와요. 항목 옆 버튼을 누르면 AI 가 고쳐 줘요."),
        tip("blk", false, "문단이나 사진을 누르면 [더 짧게] [더 자세히] [다르게 쓰기] 버튼이 나와요."),
        tip("ask", false, "고칠 점을 말로 적어 보내도 돼요. 예: \"가격 이야기 빼 줘\". 마음에 안 들면 [되돌리기]."),
        tip("ship", true, "다 고쳤으면 [옮기기]를 누르세요. 네이버·인스타에 올리는 순서가 나와요."),
        tip("shipSteps", false, "위에서부터 차례로 하면 끝이에요: 사진 저장 → 제목 복사하고 네이버 열기 → 본문 복사 → 발행한 글 주소 넣기.",
            "위에서부터 차례로 하면 끝이에요: 영상 만들어 저장 → 캡션 복사 → 인스타에서 올리기 → 릴스 주소 넣기.")]

    private static func tip(_ id: String, _ go: Bool, _ text: String, _ reels: String? = nil) -> Tip {
        Tip(id: id, go: go, text: text, textReels: reels ?? text)
    }

    static func siteURL(_ platform: String) -> String? { SITES.first(where: { $0.name == platform })?.url }

    // ---------- 작은 도구 ----------
    static func pad(_ n: Int) -> String { (n >= 0 && n < 10) ? "0\(n)" : "\(n)" }

    static func uid() -> String {
        let ms = Int(Date().timeIntervalSince1970 * 1000)
        let abc = Array("0123456789abcdefghijklmnopqrstuvwxyz")
        let tail = String((0..<5).map { _ in abc[Int.random(in: 0..<abc.count)] })
        return String(ms, radix: 36) + tail
    }

    static func mmss(_ s: Int) -> String {
        let v = s < 0 ? 0 : s
        return "\(v / 60):\(pad(v % 60))"
    }
    static func mmss(_ s: Double) -> String { mmss(s.isFinite ? Int(s.rounded(.down)) : 0) }

    static func num(_ v: String?) -> Int {   // 숫자만 뽑기, 없으면 0
        let digits = String((v ?? "").unicodeScalars.filter { $0.value >= 48 && $0.value <= 57 }.map { Character($0) })
        return Int(digits) ?? 0
    }

    // JS String.prototype.trim 이 지우는 글자 (설계 §5.7)
    static func isJSSpace(_ u: Unicode.Scalar) -> Bool {
        switch u.value {
        case 0x09...0x0D, 0x20, 0xA0, 0x1680, 0x2000...0x200A, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000, 0xFEFF: return true
        default: return false
        }
    }

    static func jsTrim(_ s: String) -> String {
        let u = s.unicodeScalars
        guard let a = u.firstIndex(where: { !isJSSpace($0) }), let b = u.lastIndex(where: { !isJSSpace($0) }) else { return "" }
        return String(String.UnicodeScalarView(u[a...b]))
    }

    // ---------- 글 상태 ----------
    static func isReels(_ p: Post) -> Bool { p.info["채널"] == "인스타" }
    static func both(_ p: Post) -> Bool { p.info["채널"] == "둘다" }
    static func whereTo(_ p: Post) -> String { isReels(p) ? "인스타" : "네이버" }

    static func feeling(_ p: Post) -> String {
        jsTrim((p.info.chips.map { $0 + "." } + [p.info["느낌"]] + answers(p).map { "\n\($0.q): \($0.a)" }).joined(separator: " "))
    }

    /// 인터뷰 질문 묶음 (웹 questions): 맛집 / 방문(체험단이거나 주소 있음) / 제품(+분야별 하나)
    static func questions(_ p: Post) -> [(q: String, ex: String)] {
        let kind = p.info["분야"] == "맛집" ? "맛집" : (p.info["유형"] == "체험단" || !jsTrim(p.info["지도"]).isEmpty) ? "방문" : "제품"
        return (QA[kind] ?? []) + (kind == "제품" ? (QA_MORE[p.info["분야"]] ?? []) : [])
    }

    /// 답한 질문만, 질문 순서대로 (웹 answers)
    static func answers(_ p: Post) -> [(q: String, a: String)] {
        questions(p).compactMap { x in
            guard let a = p.info.answers?[x.q], !a.isEmpty else { return nil }
            return (q: x.q, a: a)
        }
    }

    static func titleOf(_ p: Post) -> String {
        if let t = p.draft?.title, !t.isEmpty { return t }
        let name = p.info["대상"]
        return name.isEmpty ? "이름 없는 글" : name
    }

    static func noOf(_ p: Post) -> String {   // 송장번호 '1218-1430'
        let c = calendar().dateComponents([.month, .day, .hour, .minute], from: Date(timeIntervalSince1970: Double(p.created) / 1000))
        return "\(pad(c.month ?? 0))\(pad(c.day ?? 0))-\(pad(c.hour ?? 0))\(pad(c.minute ?? 0))"
    }

    static func needPhotos(_ p: Post) -> Int { Swift.max(0, num(p.info["최소사진수"]) - p.media.count) }

    static func isEmpty(_ p: Post) -> Bool {
        p.media.isEmpty && p.draft == nil && p.info["대상"].isEmpty && feeling(p).isEmpty
    }

    static func usedMedia(_ d: Draft) -> [DraftMedia] {   // 초안에 실제로 들어간 사진 (글 순서)
        d.blocks.compactMap { b in
            guard let m = b.media, m != 0, m >= 1, m <= d.media.count else { return nil }
            return d.media[m - 1]
        }
    }

    static func secs(_ d: Draft) -> Int {   // 릴스 전체 초
        var total = 0.0
        for b in d.blocks {
            let s = b.sec ?? 0
            total += s == 0 ? 2 : s          // JS b.sec || 2
        }
        return Int(total.rounded(.toNearestOrAwayFromZero))
    }

    static func showOf(_ p: Post) -> [String] {
        let base = SHOW.first(where: { $0.type == p.info["유형"] })?.keys ?? []
        let map: [String] = p.info["분야"] == "맛집" && p.info["유형"] != "쿠팡" && !base.contains("지도") ? ["지도"] : []
        let keys = (base + map).filter { !(isReels(p) && BLOG_ONLY.contains($0)) }
        return keys + ((isReels(p) || both(p)) && p.info["유형"] != "쿠팡" ? ["계정태그"] : [])
    }

    // ---------- 진행 단계 (화면명세 5장) ----------
    static func steps(_ p: Post) -> (done: [Bool], now: Int) {
        let done: [Bool] = !p.url.isEmpty ? Array(repeating: true, count: STEPS.count)
            : [!(p.info["대상"].isEmpty && feeling(p).isEmpty), !p.media.isEmpty, p.draft != nil,
               p.draft != nil && p.warns.isEmpty, p.copied, false]
        var now = done.firstIndex(of: false) ?? -1
        if let j = p.job { now = ["guide": 0, "draft": 2, "revise": 3][j.kind] ?? now }
        return (done, now)
    }

    static func trackNote(_ p: Post) -> String {   // 굵게 = **…**
        if let j = p.job {
            return "**\(JOB[j.kind] ?? "")**" + (j.msg.isEmpty ? "" : " — " + cutNote(j.msg))
        }
        let now = steps(p).now
        let notes = ["느낀 점을 체크해 주세요", "사진을 골라 주세요", "초안을 만들 차례예요",
                     "고칠 것 **\(p.warns.count)건** — 버튼 한 번으로 고쳐요", "오른쪽 위 [옮기기]로 \(whereTo(p))에 옮길 차례예요",
                     "발행했으면 [옮기기] 창 4번에 **글 주소**를 넣어 주세요"]
        if now >= 0 && now < notes.count { return notes[now] }
        return GUIDE.contains(p.info["유형"]) ? "**발행 완료** — 체험단 사이트에 글 주소를 제출하세요" : "**발행 완료**"
    }

    // ---------- 날짜 ----------
    static func calendar() -> Calendar {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone.current
        return c
    }

    private static func dayFormatter() -> DateFormatter {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = TimeZone.current
        f.dateFormat = "yyyy-MM-dd"
        return f
    }

    static func dayString(_ d: Date) -> String { dayFormatter().string(from: d) }
    static func dayDate(_ s: String) -> Date? { dayFormatter().date(from: s) }

    static func dday(_ p: Post, today: Date) -> Int? {   // 마감까지 남은 날 (마감일이 없거나 발행했으면 nil)
        let day = p.info["마감일"]
        guard !day.isEmpty, p.url.isEmpty, let d = dayDate(day) else { return nil }
        let cal = calendar()
        return cal.dateComponents([.day], from: cal.startOfDay(for: today), to: cal.startOfDay(for: d)).day
    }

    static func byDeadline(_ a: Post, _ b: Post, today: Date) -> Bool {   // 마감 가까운 순, 없으면 뒤에 (최근 것 먼저)
        let x = dday(a, today: today) ?? 1_000_000_000, y = dday(b, today: today) ?? 1_000_000_000
        if x != y { return x < y }
        return a.created > b.created
    }

    static func madeNow() -> String {   // toLocaleString('ko-KR') 꼴: 2026. 12. 18. 오후 2:30:00
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "ko_KR")
        f.timeZone = TimeZone.current
        f.dateFormat = "yyyy. M. d. a h:mm:ss"
        return f.string(from: Date())
    }

    // ---------- 카테고리 (화면명세 14장) ----------
    static func categoryOf(_ i: Info) -> String {
        let f = i["분야"], place = !jsTrim(i["지도"]).isEmpty
        switch i["유형"] {
        case "쿠팡": return "추천템"
        case "체험단":
            if f == "뷰티" { return "체험단 리뷰 → 뷰티·생활" }
            if f == "가전" || f == "육아" { return "체험단 리뷰 → 제품 체험" }
            return "체험단 리뷰 → 맛집·카페 체험"
        case "제품리뷰":
            if f == "육아" { return "육아 → 육아템 리뷰" }
            return f == "뷰티" ? "체험단 리뷰 → 뷰티·생활" : "체험단 리뷰 → 제품 체험"
        default: break
        }
        if f == "맛집" { return "맛집 기록 → 동네 맛집" }
        if f == "육아" { return place ? "육아 → 아이와 가볼 만한 곳" : "육아 → 육아템 리뷰" }
        if f == "가전" || f == "뷰티" { return "추천템" }
        return place ? "취미생활 → 주말 나들이" : "취미생활 → 취미 기록"
    }

    // ---------- 내보내기 (서버명세 8장, 설계 §5.7) ----------
    /// 지도 줄 이름: 서버가 해외 주소면 "구글 지도" 를 준다 (웹 d.mapName || '네이버 지도')
    static func mapLabel(_ d: Draft) -> String {
        if let n = d.mapName, !n.isEmpty { return n }
        return "네이버 지도"
    }

    static func exportText(_ d: Draft) -> String {   // 표시 문구가 본문 첫 줄. 제목은 따로 복사
        var out: [String] = d.notice.isEmpty ? [] : d.notice + [""]
        var run: [(n: Int, kind: String)] = []
        var n = 0
        func flush() {
            guard let first = run.first, let last = run.last else { return }
            var kinds: [String] = []
            for r in run where !kinds.contains(r.kind) { kinds.append(r.kind) }
            let tail: String = run.count > 1 ? "~" + pad(last.n) : ""
            out.append("[" + kinds.joined(separator: "·") + " " + pad(first.n) + tail + "]")
            run.removeAll()
        }
        for b in d.blocks {
            if let m = b.media, m != 0 {
                n += 1
                run.append((n: n, kind: (m >= 1 && m <= d.media.count) ? d.media[m - 1].kind : "사진"))
            }
            if !b.text.isEmpty { flush(); out.append(b.text); out.append("") }
        }
        flush()
        if let l = d.link, !l.isEmpty { out.append("구매 링크: " + l); out.append("") }
        if let p = d.place, !p.isEmpty { out.append("📍 위치: " + p); out.append("") }
        if let m = d.map, !m.isEmpty { out.append("🗺️ " + mapLabel(d) + ": " + m); out.append("") }
        out.append(d.hashtags.joined(separator: " "))
        return out.joined(separator: "\n")
    }

    static func exportCaption(_ d: Draft) -> String {   // 표시 문구가 캡션 첫 줄 ('더 보기' 전)
        var lines = d.notice
        if let c = d.caption { lines.append(c) }
        lines.append("")
        if let a = d.account { lines.append(a) }
        if let p = d.place { lines.append(p.isEmpty ? "" : "📍 위치: " + p) }
        if let l = d.link { lines.append(l.isEmpty ? "" : "구매 링크: " + l) }
        let s = lines.joined(separator: "\n") + "\n\n" + d.hashtags.joined(separator: " ")
        return jsTrim(s.replacingOccurrences(of: "\n{3,}", with: "\n\n", options: .regularExpression))
    }

    // 글자(코드포인트) 단위 줄 나누기. measure 는 글자 폭 재기 (시험 때는 가짜 폭)
    static func wrapText(_ text: String, max: Double, measure: (String) -> Double) -> [String] {
        var lines: [String] = []
        var line = ""
        for u in text.unicodeScalars {
            let c = String(u)
            if measure(line + c) > max && !line.isEmpty {
                lines.append(line)
                line = isJSSpace(u) ? "" : c
            } else {
                line += c
            }
        }
        if !line.isEmpty { lines.append(line) }
        return lines
    }

    static func saveName(_ k: Int, _ name: String, jpeg: Bool) -> String {
        guard jpeg else { return "\(pad(k))_\(name)" }
        return "\(pad(k))_\(name.replacingOccurrences(of: "\\.[^.]+\\z", with: "", options: .regularExpression)).jpg"
    }

    static func reelFileName(_ info: Info) -> String {   // 릴스_<대상>.mp4, [\\/:*?"<>|\s]+ → _
        let name = info["대상"].isEmpty ? "reel" : info["대상"]
        let bad = Set("\\/:*?\"<>|".unicodeScalars)
        var out = String.UnicodeScalarView()
        var inRun = false
        for u in name.unicodeScalars {
            if isJSSpace(u) || bad.contains(u) {
                if !inRun { out.append("_"); inRun = true }
            } else {
                out.append(u); inRun = false
            }
        }
        return "릴스_" + String(out) + ".mp4"
    }

    static func calTitle(_ info: Info) -> String {
        let name = info["대상"].isEmpty ? "체험단" : info["대상"]
        return "[리뷰 마감] \(name)" + (info["플랫폼"].isEmpty ? "" : " · " + info["플랫폼"])
    }

    static func isNaverURL(_ s: String) -> Bool { s.range(of: NAVER_URL, options: .regularExpression) != nil }
    static func isInstaURL(_ s: String) -> Bool { s.range(of: INSTA_URL, options: .regularExpression) != nil }
    static func isNaverUrl(_ s: String) -> Bool { isNaverURL(s) }   // 설계 §5.8 표기
    static func isInstaUrl(_ s: String) -> Bool { isInstaURL(s) }

    // ---------- 검사 경고 (서버명세 7.2, 화면명세 9-1) ----------
    private static func groups(_ pattern: String, _ s: String) -> [String] {   // 모든 일치의 1번 그룹
        guard let re = try? NSRegularExpression(pattern: pattern) else { return [] }
        let ns = s as NSString
        return re.matches(in: s, range: NSRange(location: 0, length: ns.length)).map { (m: NSTextCheckingResult) -> String in
            m.range(at: 1).location == NSNotFound ? "" : ns.substring(with: m.range(at: 1))
        }
    }

    private static let REQ = "'([^']+)'라고 요청"

    static func cutNote(_ w: String) -> String {   // ' — ' 부터 끝 자르기
        w.replacingOccurrences(of: "\\s*—.*\\z", with: "", options: .regularExpression)
    }

    static func requests(_ warns: [String]) -> [String] { warns.compactMap { groups(REQ, $0).first } }

    static func warnRows(_ warns: [String], _ d: Draft) -> [WarnRow] {
        let texts: [String] = d.blocks.map { $0.text }
        let all: String = [d.title, d.caption ?? "", texts.joined(separator: " ")].joined(separator: " ")
        var asks: [String] = []
        for a in groups("\\[확인 필요:?\\s*([^\\]]*)\\]", all).map({ jsTrim($0) }) where !asks.contains(a) { asks.append(a) }
        return warns.map { (s: String) -> WarnRow in
            var btns: [WarnBtn] = []
            if let f = groups(REQ, s).first {
                btns = (s.contains("질문에") ? [.goQa] : []) + [.ask(label: "'\(f)' 요청하기", q: f)]
            } else if s.contains("[확인 필요]") {
                btns = asks.filter { !$0.isEmpty }.map { WarnBtn.prefill(label: "\($0) 알려 주기", text: "\($0): ") }
                btns.append(.ask(label: "모르면 빼기", q: "[확인 필요] 표시된 문장은 빼 줘"))
            } else if s.contains("사진이") || s.contains("영상을") {
                btns = [.pickMore]
            } else if s.contains("칸") {
                btns = [.goInfo]
            }
            return WarnRow(text: cutNote(s), buttons: btns)
        }
    }

    static func hardWarn(_ warns: [String]) -> String? {   // 옮기기 창 맨 위 빨간 줄
        warns.first(where: { $0.contains("표시 문구") || $0.contains("쿠팡 링크") || $0.contains("'제공받은 것'") }).map { cutNote($0) }
    }

    static func needsCopyConfirm(_ warns: [String]) -> Bool {
        warns.contains(where: { $0.contains("표시 문구") || $0.contains("쿠팡 링크") })
    }

    // ---------- 내 말투 (화면명세 15장) ----------
    static func styleKey(_ p: Post) -> String { isReels(p) ? "reels" : "blog" }

    // STYLE 버튼 문구와 정확히 같을 때만 기억. 기억했으면 true
    static func learnStyle(_ all: inout [String: [String: String]], key: String, q: String) -> Bool {
        guard let g = STYLE.first(where: { $0.items.contains(q) })?.group else { return false }
        all[key, default: [:]][g] = q
        return true
    }

    static func styleOf(_ all: [String: [String: String]], _ p: Post) -> [String] {   // STYLE 묶음 순서
        let m = all[styleKey(p)] ?? [:]
        return STYLE.compactMap { m[$0.group] }
    }

    static func infoFor(_ p: Post, style: [String]) -> Info {   // 서버로 보내는 info (저장 안 함)
        var i = p.info
        i["한줄평"] = feeling(p)
        i["말투"] = style.joined(separator: ", ")
        return i
    }

    // ---------- 가이드 결과로 칸 채우기 (화면명세 4장 finish guide) ----------
    static func applyGuide(_ p: inout Post, _ r: [String: String]) -> Int {
        var n = 0
        for k in r.keys.sorted() where k != "느낌칩" {
            guard var v = r[k], !v.isEmpty, p.info[k].isEmpty else { continue }
            if k == "분야" && !AREAS.contains(v) { continue }
            if k == "플랫폼" {   // '디너의 여왕' → '디너의여왕'
                let packed = String(String.UnicodeScalarView(v.unicodeScalars.filter { !isJSSpace($0) }))
                v = PLATFORMS.first(where: { $0 == packed }) ?? v
            }
            p.info[k] = v
            n += 1
        }
        p.openFields = true
        if p.draft != nil && n > 0 { p.dirty = true }
        return n
    }
}
