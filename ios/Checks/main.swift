// 규칙 점검: Core/*.swift 와 함께 swiftc 로 만들어 저장소 맨 위 폴더에서 실행한다 (.github/workflows/ios.yml 1단계).
// 정답 파일 ios/Checks/golden/*.json (웹 함수·서버 조립으로 만든 것, 형식은 설계 문서 §9.1) 과 글자 단위로 비교.
// 실패하면 "실패: …" 를 찍고 exit(1). assert 는 쓰지 않는다(최적화 빌드에서 빠짐).
import Foundation
import CryptoKit

var fails: [String] = []
var checked = 0

func check(_ ok: Bool, _ what: String) {
    checked += 1
    if !ok { fails.append(what) }
}

func same<T: Equatable>(_ got: T, _ want: T, _ what: String) {
    checked += 1
    if got != want { fails.append("\(what) — 나온 값: \(String(reflecting: got)) / 정답: \(String(reflecting: want))") }
}

let goldenDir = URL(fileURLWithPath: "ios/Checks/golden", isDirectory: true)

func load(_ name: String) -> Data {
    guard let d = try? Data(contentsOf: goldenDir.appendingPathComponent(name)) else {
        print("정답 파일 없음: ios/Checks/golden/\(name) (저장소 맨 위 폴더에서 실행하고, tools\\golden.bat 로 만든 파일을 올려 주세요)")
        exit(1)
    }
    return d
}

func json(_ d: Data) -> Any? { try? JSONSerialization.jsonObject(with: d, options: []) }

// 3.7 웹 규칙 공유: 앱 번들 대신 저장소의 rules.js 를 macOS JavaScriptCore 로 실행 (Rules 의 옮긴 함수가 이걸 거친다)
let rulesURL = URL(fileURLWithPath: "ios/BlogDoumi/Resources/rules.js")
guard let rulesData = try? Data(contentsOf: rulesURL) else {
    print("실패: ios/BlogDoumi/Resources/rules.js 가 없어요 (tools\\golden.bat 다시 실행)")
    exit(1)
}
RulesJS.source = String(decoding: rulesData, as: UTF8.self)

func encoded<T: Encodable>(_ v: T) -> [String: Any] {
    let enc = JSONEncoder()
    enc.outputFormatting = .withoutEscapingSlashes
    guard let d = try? enc.encode(v), let o = json(d) as? [String: Any] else { return [:] }
    return o
}

// ---------- 1) 정답 파일과 비교: exportText · exportCaption · categoryOf · wrapText ----------
struct GDraft: Decodable { let name: String; let draft: Draft }
struct GInfo: Decodable { let name: String; let info: Info }
struct GWrap: Decodable { let name: String; let text: String; let max: Double }
struct Inputs: Decodable { let drafts: [GDraft]; let infos: [GInfo]; let wraps: [GWrap] }
struct Expected: Decodable {
    let exportText: [String: String]
    let exportCaption: [String: String]
    let categoryOf: [String: String]
    let wrapText: [String: [String]]
}

let inputsData = load("inputs.json")
let expectedData = load("expected.json")
let webData = load("web_backup.json")

var inputs = Inputs(drafts: [], infos: [], wraps: [])
var expected = Expected(exportText: [:], exportCaption: [:], categoryOf: [:], wrapText: [:])
do {
    inputs = try JSONDecoder().decode(Inputs.self, from: inputsData)
    expected = try JSONDecoder().decode(Expected.self, from: expectedData)
} catch {
    print("실패: 정답 파일 모양이 설계 문서 §9.1 과 달라요 — \(error)")
    exit(1)
}

// 인터뷰 질문 묶음 + '\n질문: 답' 이 붙는 한줄평
struct Feels: Decodable { let feelings: [GInfo] }
struct FeelsWant: Decodable { let questions: [String: [String]]; let feeling: [String: String] }
if let fi = try? JSONDecoder().decode(Feels.self, from: inputsData), let fw = try? JSONDecoder().decode(FeelsWant.self, from: expectedData) {
    check(fi.feelings.count >= 9, "실패: 정답 파일에 한줄평 견본이 모자라요")
    for g in fi.feelings {
        var p = Post(id: "x", created: 0, updated: 0)
        p.info = g.info
        same(Rules.questions(p).map { $0.q }, fw.questions[g.name] ?? [], "실패: questions '\(g.name)'")
        same(Rules.feeling(p), fw.feeling[g.name] ?? "", "실패: feeling '\(g.name)'")
    }
} else {
    fails.append("실패: 정답 파일에 feelings·questions·feeling 이 없어요 (tools\\golden.bat 다시 실행)")
}

var drafts: [String: Draft] = [:]
for g in inputs.drafts { drafts[g.name] = g.draft }
var infos: [String: Info] = [:]
for g in inputs.infos { infos[g.name] = g.info }

check(RulesJS.ready, "실패: 규칙 엔진(JavaScriptCore + rules.js)이 켜지지 않았어요 — \(RulesJS.lastError)")
RulesJS.resetCounts()   // 아래 golden 비교가 모두 rules.js 를 거쳤는지 (예전 Swift 본문으로 빠진 횟수 0)
check(!expected.exportText.isEmpty, "실패: expected.json 의 exportText 가 비어 있어요")
for (name, want) in expected.exportText.sorted(by: { $0.key < $1.key }) {
    guard let d = drafts[name] else { fails.append("실패: exportText 견본 '\(name)' 이 inputs.json 에 없어요"); continue }
    same(Rules.exportText(d), want, "실패: exportText '\(name)'")
}
check(!expected.exportCaption.isEmpty, "실패: expected.json 의 exportCaption 이 비어 있어요")
for (name, want) in expected.exportCaption.sorted(by: { $0.key < $1.key }) {
    guard let d = drafts[name] else { fails.append("실패: exportCaption 견본 '\(name)' 이 inputs.json 에 없어요"); continue }
    same(Rules.exportCaption(d), want, "실패: exportCaption '\(name)'")
}
if let d = drafts["reels_exp"], let acc = d.account, !acc.isEmpty {   // me = 연결한 내 인스타 아이디와 같은 계정 태그는 뺀다 (웹 exportCaption(d, me))
    let mine = Rules.exportCaption(d, me: acc.uppercased())
    check(!mine.contains(acc), "실패: exportCaption 이 내 계정 태그(me)를 빼지 않았어요")
    same(Rules.exportCaption(d, me: "someone_else"), expected.exportCaption["reels_exp"] ?? "", "실패: exportCaption 다른 계정 me 는 그대로")
} else {
    fails.append("실패: exportCaption me 견본 reels_exp(account) 가 inputs.json 에 없어요")
}
check(!expected.categoryOf.isEmpty, "실패: expected.json 의 categoryOf 가 비어 있어요")
for (name, want) in expected.categoryOf.sorted(by: { $0.key < $1.key }) {
    guard let i = infos[name] else { fails.append("실패: categoryOf 견본 '\(name)' 이 inputs.json 에 없어요"); continue }
    same(Rules.categoryOf(i), want, "실패: categoryOf '\(name)'")
}
check(!expected.wrapText.isEmpty, "실패: expected.json 의 wrapText 가 비어 있어요")
let fakeWidth: (String) -> Double = { Double($0.unicodeScalars.count * 40) }   // 코드포인트 수 × 40
for w in inputs.wraps {
    guard let want = expected.wrapText[w.name] else { fails.append("실패: wrapText 정답 '\(w.name)' 이 expected.json 에 없어요"); continue }
    same(Rules.wrapText(w.text, max: w.max, measure: fakeWidth), want, "실패: wrapText '\(w.name)'")
}

// ---------- 8.5 묶음 golden: attachList · rhythm · monthly · portfolio · resultReport ----------
struct GAttach: Decodable { let name: String; let info: Info }
struct GRhythmIn: Decodable { let name: String; let now: Int }
struct GMonthIn: Decodable { let name: String; let ym: String; let extra: [String: String]? }
struct GPerfs: Decodable { let posts: [Post]; let rhythm: [GRhythmIn]; let monthly: [GMonthIn] }
struct PerfInputs: Decodable { let attaches: [GAttach]; let perfs: GPerfs }
let expTop: [String: Any] = (json(expectedData) as? [String: Any]) ?? [:]
func intOrNil(_ v: Any?) -> Int? { (v as? NSNumber).map { $0.intValue } }
if let pin = try? JSONDecoder().decode(PerfInputs.self, from: inputsData) {
    let wantA = (expTop["attachList"] as? [String: [String]]) ?? [:]
    check(!wantA.isEmpty, "실패: expected.json 에 attachList 가 없어요 (tools\\golden.bat 다시 실행)")
    for g in pin.attaches { same(Rules.attachList(g.info), wantA[g.name] ?? ["(정답 없음)"], "실패: attachList '\(g.name)'") }

    let posts = pin.perfs.posts
    check(posts.count >= 5, "실패: perfs 견본 글을 다 읽지 못했어요 (\(posts.count)개)")
    let wantR = (expTop["rhythm"] as? [String: [String: Any]]) ?? [:]
    check(!wantR.isEmpty, "실패: expected.json 에 rhythm 이 없어요")
    for g in pin.perfs.rhythm {
        let r = Rules.rhythm(posts, now: g.now), w = wantR[g.name] ?? [:]
        same(r.week, intOrNil(w["week"]) ?? -1, "실패: rhythm '\(g.name)' week")
        same(r.last, (w["last"] as? [String: String]) ?? [:], "실패: rhythm '\(g.name)' last")
        same(r.gap, intOrNil(w["gap"]), "실패: rhythm '\(g.name)' gap")
        same(r.warn, (w["warn"] as? Bool) ?? !r.warn, "실패: rhythm '\(g.name)' warn")
        same([r.blog, r.reels], [intOrNil(w["blog"]) ?? -1, intOrNil(w["reels"]) ?? -1], "실패: rhythm '\(g.name)' blog·reels")
        same([r.gapBlog, r.gapReels], [intOrNil(w["gapBlog"]), intOrNil(w["gapReels"])], "실패: rhythm '\(g.name)' gapBlog·gapReels")
        same(r.warnBlog, (w["warnBlog"] as? Bool) ?? !r.warnBlog, "실패: rhythm '\(g.name)' warnBlog")
    }
    let wantM = (expTop["monthly"] as? [String: [String: Any]]) ?? [:]
    check(!wantM.isEmpty, "실패: expected.json 에 monthly 가 없어요")
    for g in pin.perfs.monthly {
        let m = Rules.monthly(posts, extra: g.extra, ym: g.ym), w = wantM[g.name] ?? [:]
        var rows: [String: [Int]] = [:]
        for r in m.rows { rows[r.area] = [r.n, r.views] }
        var wrows: [String: [Int]] = [:]
        for (a, v) in (w["rows"] as? [String: [String: Any]]) ?? [:] { wrows[a] = [intOrNil(v["n"]) ?? -1, intOrNil(v["views"]) ?? -1] }
        same(rows, wrows, "실패: monthly '\(g.name)' rows")
        same([m.n, m.views, m.coupang, m.apply, m.picked], ["n", "views", "coupang", "apply", "picked"].map { intOrNil(w[$0]) ?? -1 }, "실패: monthly '\(g.name)' 합계")
        same(m.rate, intOrNil(w["rate"]), "실패: monthly '\(g.name)' rate")
        same(m.focus, (w["focus"] as? String) ?? "", "실패: monthly '\(g.name)' focus")
    }
    same(Rules.portfolio(posts), ((expTop["portfolio"] as? [String: String]) ?? [:])["all"] ?? "", "실패: portfolio")
    same(Rules.portfolio(posts, ch: ["neighbors": "1234", "visitors": "310", "followers": "856"]),
         ((expTop["portfolio"] as? [String: String]) ?? [:])["channel"] ?? "", "실패: portfolio 채널 숫자")
    let wantRep = (expTop["resultReport"] as? [String: String]) ?? [:]
    check(!wantRep.isEmpty, "실패: expected.json 에 resultReport 가 없어요")
    for (id, want) in wantRep.sorted(by: { $0.key < $1.key }) {
        guard let p = posts.first(where: { $0.id == id }) else { fails.append("실패: resultReport 견본 '\(id)' 이 perfs 에 없어요"); continue }
        same(Rules.resultReport(p), want, "실패: resultReport '\(id)'")
    }
} else {
    fails.append("실패: inputs.json 에 attaches·perfs 가 없거나 모양이 달라요 (tools\\golden.bat 다시 실행)")
}
var nv = Post(id: "nv", created: 0, updated: 0)
nv.url = "https://blog.naver.com/s/9"; nv.doneAt = 1_000
same(Rules.needViews(nv, now: 1_000 + 8 * 86_400_000), true, "실패: needViews 발행 8일째 조회수 없음")
nv.stats = Stats(views: 10)
same(Rules.needViews(nv, now: 1_000 + 8 * 86_400_000), false, "실패: needViews 조회수 적음")
// 평가 V02 3단계: 광고 릴스 유료 파트너십 레이블 체크 (웹 needLabel·labelOk)
var lb = Post(id: "lb", created: 0, updated: 0)
var lbd = Draft(kind: "reels", title: "릴스")
lbd.notice = ["[광고] 업체에서 제공받아 쓴 글이에요"]
lb.draft = lbd; lb.url = "https://www.instagram.com/reel/x"; lb.doneAt = 1_000
check(Rules.trackNote(lb, now: 1_000 + 8 * 86_400_000).hasPrefix("인스타 앱에서 이 릴스의 **유료 파트너십 레이블**"), "실패: needLabel 안내가 조회수 안내보다 먼저 나오지 않아요")
lb.labelOk = 1_700_000_000_000
check(!Rules.needLabel(lb), "실패: labelOk 체크 뒤에도 needLabel")
same((try? JSONEncoder().encode(lb)).flatMap { try? JSONDecoder().decode(Post.self, from: $0) }?.labelOk, 1_700_000_000_000, "실패: labelOk 저장·읽기")
lb.info["유형"] = "쿠팡"; lb.labelOk = 0
check(!Rules.needLabel(lb), "실패: 쿠팡 릴스에 needLabel")
var hk = Draft(title: "t")
hk.hooks = ["훅 하나"]; hk.blocks = [Block(media: 1, text: "a", sec: 2, start: 3)]
let hkBack = (try? JSONEncoder().encode(hk)).flatMap { try? JSONDecoder().decode(Draft.self, from: $0) }
same(hkBack?.hooks, ["훅 하나"], "실패: draft hooks 저장·읽기 (R-01)")
same(hkBack?.blocks.first?.start, 3, "실패: block start 저장·읽기 (R-03)")
// 릴스 화면 모양 V03 (2026-12-30, 웹 app.js cardSec·wideOf·framed·beatsOf·hiParts·fxOf)
func cardLen(_ s: Double?) -> Double {
    var d = Draft()
    d.cardSec = s
    return Rules.cardSec(d)
}
same(cardLen(nil), 2.8, "실패: cardSec 기본 2.8")
same(cardLen(0), 2.8, "실패: cardSec 0 이면 기본")
same(cardLen(4.5), 4.5, "실패: cardSec 4.5")
same(cardLen(0.2), 1, "실패: cardSec 1초 이상")
same(cardLen(60), 8, "실패: cardSec 8초 이하")
same(Rules.wideOf(sw: 3000, sh: 4000), false, "실패: 세로 3:4 사진은 가로가 아님 (wideOf)")
same(Rules.wideOf(sw: 800, sh: 1000), false, "실패: 4:5 는 경계(0.8)라 가로가 아님")
same(Rules.wideOf(sw: 1000, sh: 1000), true, "실패: 정사각은 훑기 (wideOf)")
let plainB = Block(media: 1, text: "a"), wholeB = Block(media: 1, text: "a", whole: true)
same(Rules.framed(plainB, sw: 2300, sh: 1000, video: true), true, "실패: 가로 2.2배 넘는 파노라마는 액자")
same(Rules.framed(plainB, sw: 2000, sh: 1000, video: false), false, "실패: 가로 2:1 은 꽉 채우기")
same(Rules.framed(wholeB, sw: 900, sh: 1200, video: false), true, "실패: 메뉴판 사진은 액자")
same(Rules.framed(wholeB, sw: 900, sh: 1200, video: true), false, "실패: 영상은 whole 이어도 꽉 채우기")
same(Rules.beatsOf("태백에만 있는 물닭갈비", 2.4, "물닭갈비"), ["태백에만 있는", "물닭갈비"], "실패: beatsOf 색 낱말 앞에서 끊기")
same(Rules.beatsOf("사리 추가 각 3,000원", 2.4, "3,000원"), ["사리 추가", "각 3,000원"], "실패: beatsOf '각 3,000원' 붙이기")
same(Rules.beatsOf("잠깐! 볶음밥 남았어요", 2, nil), ["잠깐!", "볶음밥 남았어요"], "실패: beatsOf 잠깐! 은 따로")
same(Rules.beatsOf("채소부터 듬뿍", 2.4, "듬뿍"), ["채소부터 듬뿍"], "실패: beatsOf 짧으면 한 조각")
same(Rules.beatsOf("마무리는 볶음밥이죠", 2.4, "볶음밥"), ["마무리는", "볶음밥이죠"], "실패: beatsOf 8~9자는 색 낱말이 뒤에 있으면 두 조각")
same(Rules.beatsOf("마무리는 볶음밥이죠", 2.4, nil), ["마무리는 볶음밥이죠"], "실패: beatsOf 9자까지는 한 조각")
same(Rules.beatsOf("마무리는 꼭 볶음밥이죠", 2.4, "볶음밥"), ["마무리는 꼭", "볶음밥이죠"], "실패: beatsOf 10자부터 두 조각")
check(abs(Rules.beatCut(["태백에만 있는", "물닭갈비"], "태백에만 있는 물닭갈비", 2.4) - 1.44) < 0.001, "실패: beatCut 60% 까지만")
check(abs(Rules.beatCut(["사리 추가", "각 3,000원"], "사리 추가 각 3,000원", 2.4) - 0.8727) < 0.001, "실패: beatCut 글자 수 비율")
check(abs(Rules.beatCut(["잠깐!", "볶음밥 남았어요"], "잠깐! 볶음밥 남았어요", 2) - 0.7) < 0.001, "실패: beatCut 0.7초 이상")
same(Rules.beatsOf("태백에만 있는 물닭갈비", 1.4, "물닭갈비").count, 1, "실패: beatsOf 1.5초보다 짧은 장면은 한 조각")
same(Rules.beatsOf("국물이 자작해서 밥이랑 좋아요", 2, nil), ["국물이 자작해서", "밥이랑 좋아요"], "실패: beatsOf 색 낱말이 없으면 비슷한 길이로")
func hiText(_ l: String, _ hi: String?) -> [String] { Rules.hiParts(l, hi).map { (p: (String, Bool)) -> String in "\(p.0)|\(p.1)" } }
same(hiText("각 3,000원 추가", "3,000원"), ["각 |false", "3,000원|true", " 추가|false"], "실패: hiParts 색 낱말")
same(hiText("맵기 3단계", "볶음밥"), ["맵기 3단계|false"], "실패: hiParts 색 낱말이 다른 줄에 있으면 숫자도 안 칠함")
same(hiText("맵기 3단계", nil), ["맵기 |false", "3단계|true"], "실패: hiParts 색 낱말이 없으면 숫자")
var v3 = Draft(kind: "reels", title: "t", blocks: [plainB, plainB, Block(media: 1, text: "b", hi: "b", step: "채소"), Block(media: 1, text: "c", stop: true)], card: [["가격", "9,000원"]])
v3.cardName = "태백 닭갈비"; v3.cardFoot = "2026년 12월 방문 기준"; v3.cardSec = 4.5; v3.tease = "끝에 한 장 정리!"; v3.badge = ["1인분", "9,000원"]; v3.cardRead = "공기밥 1,000원"
let fxWant: [String] = ["", "whoosh", "pop", "thud", "ding"]
for (i, want) in fxWant.enumerated() { same(Rules.fxOf(v3, i), want, "실패: fxOf 효과음 이름 \(i)") }
same(Rules.secs(v3), 13, "실패: secs 에 cardSec 4.5초 (12.5 → 13)")
let v3back: Draft? = (try? JSONEncoder().encode(v3)).flatMap { try? JSONDecoder().decode(Draft.self, from: $0) }
same(v3back, v3, "실패: V03 새 칸 저장·읽기")
var v3p = Post(id: "v3", created: 0, updated: 0)
v3p.draft = v3; v3p.cardOk = "공기밥 1,000원"
same((try? JSONEncoder().encode(v3p)).flatMap { try? JSONDecoder().decode(Post.self, from: $0) }?.cardOk, "공기밥 1,000원", "실패: cardOk 저장·읽기")
let v3s = RulesJS.raw("syncData", [v3p]) ?? ""
check(["cardName", "cardFoot", "cardSec", "tease", "badge", "cardRead", "\"hi\"", "\"step\"", "\"stop\""].allSatisfy { v3s.contains($0) }, "실패: 동기화에서 V03 새 칸이 빠졌어요")
let v3old = encoded(Draft(title: "예전"))
check(["cardName", "cardFoot", "cardSec", "tease", "badge", "cardRead"].allSatisfy { v3old[$0] == nil }, "실패: 없는 V03 칸이 써졌어요")

// 한 조각씩 붙이기 (P1-4): 웹 pieces → {name, photos:[n], cap, text}
struct GPiece: Decodable, Equatable { let name: String; let photos: [Int]; let cap: String; let text: String }
struct PiecesWant: Decodable { let pieces: [String: [GPiece]] }
if let pw = try? JSONDecoder().decode(PiecesWant.self, from: expectedData), !pw.pieces.isEmpty {
    for (name, want) in pw.pieces.sorted(by: { $0.key < $1.key }) {
        guard let d = drafts[name] else { fails.append("실패: pieces 견본 '\(name)' 이 inputs.json 에 없어요"); continue }
        let got: [GPiece] = Rules.pieces(d).map { GPiece(name: Rules.pieceName($0), photos: $0.photos, cap: $0.cap, text: $0.text) }
        same(got, want, "실패: pieces '\(name)'")
        check(Rules.pieces(d).first?.title == true && Rules.pieces(d).last?.end == true, "실패: pieces '\(name)' 첫 조각은 제목, 끝 조각은 end")
    }
} else {
    fails.append("실패: expected.json 에 pieces 가 없어요 (tools\\golden.bat 다시 실행)")
}

same(RulesJS.fallbacks, 0, "실패: golden 비교 중 rules.js 대신 예전 Swift 본문을 쓴 횟수 (\(RulesJS.lastError))")
let shaWant = (expTop["rulesSha"] as? String) ?? ""
let shaGot = SHA256.hash(data: rulesData).map { String(format: "%02x", $0) }.joined()
check(!shaWant.isEmpty, "실패: expected.json 에 rulesSha 가 없어요 (tools\\golden.bat 다시 실행)")
same(shaGot, shaWant, "실패: 앱의 rules.js 가 golden 을 만든 rules.js 와 달라요 (tools\\golden.bat 이 복사했는지 확인)")

// 서버로 보낼 때 모양: 블로그 초안에 kind·ad·caption·account 키 없음, 블록마다 media·text 키, 필수 키 늘 있음
for g in inputs.drafts {
    let o = encoded(g.draft)
    for k in ["title", "notice", "blocks", "hashtags", "media", "revision", "auto"] {
        check(o[k] != nil, "실패: 초안 '\(g.name)' 을 쓸 때 '\(k)' 키가 빠졌어요")
    }
    if g.draft.kind == nil {
        for k in ["kind", "ad", "caption", "account"] {
            check(o[k] == nil, "실패: 블로그 초안 '\(g.name)' 에 '\(k)' 키가 써졌어요")
        }
    }
    for b in (o["blocks"] as? [[String: Any]]) ?? [] {
        check(b["media"] != nil && b["text"] != nil, "실패: 초안 '\(g.name)' 의 블록에 media 또는 text 키가 없어요")
    }
}

// ---------- 2) 웹 백업 읽기 → 다시 쓰기 → 다시 읽기 ----------
let POST_KEYS: Set<String> = ["id", "created", "updated", "media", "info", "draft", "prevDraft", "undone", "warns", "job",
                              "error", "url", "doneAt", "copied", "copiedText", "savedPhotos", "titleCopied", "dirty",
                              "mediaChanged", "openFields", "piece", "attached", "stats", "after", "igPosted", "music", "igJob"]

func nullBlocks(_ d: Any?) -> Int {   // 블록 media 가 null 인 수
    guard let o = d as? [String: Any], let bs = o["blocks"] as? [[String: Any]] else { return 0 }
    return bs.filter { $0["media"] is NSNull }.count
}

func throwsNotBackup(_ s: String) -> Bool {
    do { _ = try Backup.merge(Data(s.utf8), into: []); return false } catch is Backup.NotBackup { return true } catch { return false }
}

let webTop = (json(webData) as? [String: Any]) ?? [:]
let webRows = ((webTop["posts"] as? [Any]) ?? []).compactMap { $0 as? [String: Any] }
var webByID: [String: [String: Any]] = [:]
for r in webRows {
    if let id = r["id"] as? String, !id.isEmpty, r["info"] is [String: Any], webByID[id] == nil { webByID[id] = r }
}
check(webRows.count >= 3, "실패: web_backup.json 에 글이 3개 이상 있어야 해요")
check(webRows.count > webByID.count, "실패: web_backup.json 에 건너뛸 줄(id 없음·info null)이 없어요")

do {
    let r1 = try Backup.merge(webData, into: [])
    same(r1.n, webByID.count, "실패: 웹 백업에서 읽은 글 수 (id 없거나 info 가 객체 아닌 줄만 건너뛰어야 함)")
    same(r1.posts.count, r1.n, "실패: 웹 백업 합친 결과 글 수")
    check(zip(r1.posts, r1.posts.dropFirst()).allSatisfy({ $0.0.created >= $0.1.created }), "실패: 불러온 글이 created 최신순이 아니에요")
    check(r1.posts.allSatisfy({ $0.job == nil && $0.media.isEmpty }), "실패: 불러온 글에 job 이 남았거나 사진이 생겼어요")

    let out = try Backup.make(r1.posts)
    let top = (json(out) as? [String: Any]) ?? [:]
    same(top["app"] as? String, "blogdoumi", "실패: 백업 app 값")
    same(top["v"] as? Int, 1, "실패: 백업 v 값")
    check(top["monthly"] is [String: Any], "실패: 백업에 monthly 키가 없어요 (웹처럼 늘 있어야 함)")
    // 평가 V02 2단계: 직접 적은 달별 숫자. 이 기기에 없는 달만·YYYY-MM 만·숫자는 글자로 (웹 restore 와 같게)
    let mOut = (json(try Backup.make([], monthly: ["2026-12": ["coupang": "12500"]])) as? [String: Any])?["monthly"] as? [String: Any]
    same((mOut?["2026-12"] as? [String: Any])?["coupang"] as? String, "12500", "실패: 백업에 monthly 값이 안 들어갔어요")
    let mInc = Data(#"{"app":"blogdoumi","posts":[],"monthly":{"2026-12":{"coupang":"1","neighbors":"300","visitors":""},"2026-11":{"apply":3,"picked":"2"},"2026/10":{"apply":"9"},"2026-09":"x"}}"#.utf8)
    let mMerged = Backup.mergeMonthly(mInc, mine: ["2026-12": ["coupang": "777"]]) ?? [:]
    same(mMerged["2026-12"]?["coupang"], "777", "실패: monthly 불러오기에서 이 기기 값이 져요")
    same(mMerged["2026-12"]?["neighbors"], "300", "실패: 있는 달의 빈 칸을 못 채웠어요")
    check(mMerged["2026-12"]?["visitors"] == nil, "실패: 백업의 빈칸을 옮겼어요")
    same(mMerged["2026-11"]?["apply"], "3", "실패: monthly 없던 달을 못 채웠어요 (숫자는 글자로)")
    same(mMerged["2026-11"]?["picked"], "2", "실패: monthly 달 안의 다른 칸을 버렸어요")
    check(mMerged["2026/10"] == nil && mMerged["2026-09"] == nil, "실패: monthly 이상한 달 키·값을 받았어요")
    check(Backup.mergeMonthly(Data(#"{"app":"blogdoumi","posts":[]}"#.utf8), mine: [:]) == nil, "실패: monthly 없는 예전 백업에서 무언가 더했어요")
    let rows = ((top["posts"] as? [Any]) ?? []).compactMap { $0 as? [String: Any] }
    same(rows.count, r1.n, "실패: 다시 쓴 백업의 글 수")
    for row in rows {
        let id = (row["id"] as? String) ?? ""
        check(!id.isEmpty, "실패: 다시 쓴 글에 id 가 없어요 (웹 불러오기 조건)")
        check(row["info"] is [String: Any], "실패: 다시 쓴 글 '\(id)' 의 info 가 객체가 아니에요")
        check(row["job"] == nil, "실패: 백업에 job 키가 들어갔어요 ('\(id)')")
        check((row["media"] as? [Any])?.isEmpty == true, "실패: 백업의 media 가 빈 배열이 아니에요 ('\(id)')")
        let info = (row["info"] as? [String: Any]) ?? [:]
        for (k, v) in info {
            check(k == "느낌칩" ? (v is [Any]) : k == "답" ? (v is [String: Any]) : (v is String), "실패: 다시 쓴 글 '\(id)' 의 info.\(k) 형이 틀렸어요")
        }
        guard let orig = webByID[id] else { fails.append("실패: 다시 쓴 글 '\(id)' 이 원본에 없어요"); continue }
        // 모르는 칸은 형·값 그대로 돌아와야 함 (평가보고서 V02 1단계: 아이폰에서 고쳐도 웹·서버의 새 칸을 지우지 않게)
        for k in Set(orig.keys).subtracting(POST_KEYS).subtracting(["job", "syncRev", "syncDirty", "syncSig", "trashed"]) {
            check(row[k] != nil && (row[k] as AnyObject).isEqual(orig[k]), "실패: '\(id)' 의 모르는 칸 \(k) 이 그대로 돌아오지 않았어요")
        }
        let oInfo = (orig["info"] as? [String: Any]) ?? [:]
        same((info["느낌칩"] as? [String]) ?? [], (oInfo["느낌칩"] as? [String]) ?? [], "실패: '\(id)' info.느낌칩 이 그대로 돌아오지 않았어요")
        same(info["답"] as? [String: String], oInfo["답"] as? [String: String], "실패: '\(id)' info.답(인터뷰 질문 답) 이 그대로 돌아오지 않았어요")
        for key in ["draft", "prevDraft"] {
            guard let od = orig[key] as? [String: Any] else { continue }
            let nd = (row[key] as? [String: Any]) ?? [:]
            check(!nd.isEmpty, "실패: '\(id)' 의 \(key) 가 사라졌어요")
            let lost = Set(od.keys).subtracting(nd.keys)
            check(lost.isEmpty, "실패: '\(id)' \(key) 의 키가 사라졌어요: \(lost.sorted())")
            same(nd["map"] as? String, od["map"] as? String, "실패: '\(id)' \(key) 의 map(네이버 지도 링크)")
            same(nd["mapName"] as? String, od["mapName"] as? String, "실패: '\(id)' \(key) 의 mapName(지도 이름)")
            if od["kind"] == nil { check(nd["kind"] == nil, "실패: '\(id)' 블로그 \(key) 에 kind 키가 생겼어요") }
            same(nullBlocks(nd), nullBlocks(od), "실패: '\(id)' \(key) 의 media:null 블록 수")
            for b in (nd["blocks"] as? [[String: Any]]) ?? [] {
                check(b["media"] != nil, "실패: '\(id)' \(key) 의 블록에 media 키가 없어요")
            }
        }
    }
    do {   // 모르는 칸 왕복 (글·초안·블록 세 층, 숫자·불·null·배열·객체)
        let src = #"{"app":"blogdoumi","v":1,"posts":[{"id":"u1","created":5,"updated":6,"info":{"상호":"가"},"monthly":{"n":3,"ok":true},"newList":[1,"a",null],"draft":{"title":"t","blocks":[{"media":1,"text":"a","see":"국밥 한 상","z":2.5}],"see":["한 상"],"best":1,"future":false}}]}"#
        let r = try Backup.merge(Data(src.utf8), into: [])
        let back = (json(try Backup.make(r.posts)) as? [String: Any]) ?? [:]
        let p0 = (((back["posts"] as? [Any]) ?? []).first as? [String: Any]) ?? [:]
        let orig0 = ((((json(Data(src.utf8)) as? [String: Any])?["posts"] as? [Any]) ?? []).first as? [String: Any]) ?? [:]
        for k in ["monthly", "newList"] { check((p0[k] as AnyObject?)?.isEqual(orig0[k]) == true, "실패: 글의 모르는 칸 \(k) 이 사라지거나 바뀌었어요") }
        let d0 = (p0["draft"] as? [String: Any]) ?? [:], od = (orig0["draft"] as? [String: Any]) ?? [:]
        for k in ["see", "future"] { check((d0[k] as AnyObject?)?.isEqual(od[k]) == true, "실패: 초안의 모르는 칸 \(k) 이 사라지거나 바뀌었어요") }
        same(d0["best"] as? Int, 1, "실패: 초안 best")
        let b0 = ((d0["blocks"] as? [[String: Any]]) ?? []).first ?? [:]
        same(b0["see"] as? String, "국밥 한 상", "실패: 블록의 모르는 칸 see")
        same(b0["z"] as? Double, 2.5, "실패: 블록의 모르는 칸 z")
    } catch { fails.append("실패: 모르는 칸 왕복 중 오류 \(error)") }

    if let first = webRows.first {   // ① (웹 글 키 목록 = 모델 키 목록)
        let extra = Set(first.keys).subtracting(POST_KEYS).subtracting(["zzz"])
        check(extra.isEmpty, "실패: 웹 글에 모델에 없는 키가 있어요: \(extra.sorted())")
    }

    let r2 = try Backup.merge(out, into: [])
    check(r2.posts == r1.posts, "실패: 백업을 다시 쓰고 다시 읽은 내용이 달라요")

    // 합치기 규칙
    if let p0 = r1.posts.first {
        let pic = MediaItem(id: "m1", name: "IMG_1.jpg", kind: "사진", t: "2026:12:18 10:00:00", file: "media/m1.jpg", thumb: "thumbs/m1.jpg")
        var newer = p0
        newer.updated = p0.updated + 1
        newer.media = [pic]
        let a = try Backup.merge(webData, into: [newer])
        check(!a.changed.contains(where: { $0.id == p0.id }), "실패: 합치기 — 기기 글이 더 새것인데 덮어썼어요")
        check(a.posts.first(where: { $0.id == p0.id }) == newer, "실패: 합치기 — 기기 글이 그대로 남지 않았어요")
        var older = p0
        older.updated = p0.updated - 1
        older.media = [pic]
        older.job = Job(id: "j", kind: "draft", at: 1, msg: "")
        let b = try Backup.merge(webData, into: [older])
        let got = b.posts.first(where: { $0.id == p0.id })
        check(b.changed.contains(where: { $0.id == p0.id }), "실패: 합치기 — 파일 글이 더 새것인데 건너뛰었어요")
        same(got?.media ?? [], [pic], "실패: 합치기 — 기기에 있던 사진이 지켜지지 않았어요")
        check(got?.job == nil, "실패: 합치기 — 들어온 글의 job 이 비워지지 않았어요")
    }
} catch {
    fails.append("실패: 웹 백업을 읽거나 쓰다가 오류 — \(error)")
}
check(throwsNotBackup("{\"app\":\"other\",\"v\":1,\"posts\":[]}"), "실패: app 이 다른 파일을 백업으로 받아들였어요")
check(throwsNotBackup("{\"app\":\"blogdoumi\",\"v\":1,\"posts\":{}}"), "실패: posts 가 배열이 아닌 파일을 받아들였어요")
check(throwsNotBackup("백업 아님"), "실패: JSON 이 아닌 파일을 받아들였어요")
check(!throwsNotBackup("{\"app\":\"blogdoumi\",\"posts\":[]}"), "실패: v 가 없는 백업을 거부했어요 (v 는 검사하지 않음)")

// ---------- 3) 손으로 만든 견본: steps · trackNote · dday · warnRows · applyGuide 등 ----------
func post(_ id: String, _ info: [String: String] = [:]) -> Post {
    var p = Post(id: id, created: 0, updated: 0)
    p.info.s = info
    return p
}

same(Rules.jsTrim("\u{3000}\u{FEFF}\t 가 나 \n\u{A0}"), "가 나", "실패: jsTrim 양 끝 공백")
same(Rules.jsTrim("\u{200B}가"), "\u{200B}가", "실패: jsTrim 은 \\u200B 를 지우지 않음")
same(Rules.num("10장 이상"), 10, "실패: num")
same(Rules.num(nil), 0, "실패: num(nil)")
same(Rules.pad(3) + Rules.pad(12) + Rules.pad(100), "0312100", "실패: pad")
same(Rules.mmss(67), "1:07", "실패: mmss")
same(Rules.secs(Draft(blocks: [Block(media: 1, text: "", sec: 1.5), Block(media: 2, text: ""), Block(media: 3, text: "", sec: 3.0)])), 7, "실패: secs")

var fp = post("f", ["느낌": "파스타 18000원"])
fp.info.chips = ["맛있었어요", "가성비 좋아요"]
same(Rules.feeling(fp), "맛있었어요. 가성비 좋아요. 파스타 18000원", "실패: feeling")

var sp = post("s")
same(Rules.steps(sp).done, [false, false, false, false, false, false], "실패: steps 빈 글")
same(Rules.steps(sp).now, 0, "실패: steps 빈 글 now")
same(Rules.trackNote(sp), "느낀 점을 체크해 주세요", "실패: trackNote 빈 글")
sp.info["대상"] = "판교 파스타"
sp.media = [MediaItem(id: "a", name: "a.jpg", kind: "사진", t: "", file: "media/a.jpg", thumb: nil)]
sp.draft = Draft(title: "제목")
sp.warns = ["a", "b"]
same(Rules.steps(sp).now, 3, "실패: steps 경고 있음")
same(Rules.trackNote(sp), "고칠 것 **2건** — 항목 옆 버튼으로 직접 해 주세요", "실패: trackNote 경고(직접)")
sp.warns = ["짧아요 — '더 길게'라고 요청", "제목 — '제목 고쳐'라고 요청"]
same(Rules.trackNote(sp), "고칠 것 **2건** — [모두 고치기] 한 번이면 돼요", "실패: trackNote 경고(모두)")
sp.warns.append("사진이 4장이에요")
same(Rules.trackNote(sp), "고칠 것 **3건** — 2건은 [모두 고치기], 1건은 직접", "실패: trackNote 경고(나눔)")
sp.warns = ["a", "b"]
same(Rules.progress(sp).text, "4/6 검사", "실패: progress 검사 단계")
sp.warns = []
same(Rules.trackNote(sp), "오른쪽 위 [네이버에 올리기]를 누를 차례예요", "실패: trackNote 올리기 (upTo 네이버)")
sp.copied = true
same(Rules.trackNote(sp), "발행했으면 [네이버에 올리기] → **④ 글 주소**에 넣어 주세요", "실패: trackNote 글 주소")
sp.draft = Draft(kind: "reels", title: "릴스")
same(Rules.upTo(sp), "인스타", "실패: upTo 릴스 초안")
same(Rules.trackNote(sp), "게시했으면 [인스타에 올리기] → **⑤ 릴스 주소**에 넣어 주세요", "실패: trackNote 릴스 주소")
sp.draft = Draft(title: "제목")
sp.copied = false
sp.warns = ["a", "b"]
sp.job = Job(id: "j", kind: "revise", at: 0, msg: "고칠 곳을 반영하는 중이에요 — 잠시만")
same(Rules.steps(sp).now, 3, "실패: steps 고치는 중")
same(Rules.progress(sp).text, "4/6 검사 중", "실패: progress 작업 중")
same(Rules.trackNote(sp), "**고치는 중** — 고칠 곳을 반영하는 중이에요", "실패: trackNote 작업 중")
sp.job = nil
sp.url = "https://blog.naver.com/x/1"
sp.info["유형"] = "체험단"
same(Rules.steps(sp).done, [true, true, true, true, true, true], "실패: steps 발행")
same(Rules.steps(sp).now, -1, "실패: steps 발행 now")
same(Rules.trackNote(sp), "**발행 완료** — 체험단 사이트에 글 주소를 제출하세요", "실패: trackNote 발행")
same(Rules.progress(sp).text, "6/6 발행 완료", "실패: progress 발행")
same(Rules.progress(sp).bar, 1.0, "실패: progress 발행 막대")
same(Rules.progress(post("pg")).text, "1/6 접수", "실패: progress 빈 글")
same(Rules.upTo(post("u1", ["채널": "인스타"])), "인스타", "실패: upTo 초안 없는 인스타 글")
same(Rules.upTo(post("u2", ["채널": "둘다"])), "네이버", "실패: upTo 초안 없는 둘다 글")

if let base = Rules.dayDate("2026-12-18") {
    let today = base.addingTimeInterval(8.5 * 3600)   // 오전 8시 30분에도 같은 날
    same(Rules.dayString(today), "2026-12-18", "실패: dayString 오전 9시 전")
    same(Rules.dday(post("d1", ["마감일": "2026-12-20"]), today: today), 2, "실패: dday D-2")
    same(Rules.dday(post("d2", ["마감일": "2026-12-18"]), today: today), 0, "실패: dday 오늘")
    same(Rules.dday(post("d3", ["마감일": "2026-12-17"]), today: today), -1, "실패: dday 지남")
    same(Rules.dday(post("d4"), today: today), nil, "실패: dday 없음")
    var done = post("d5", ["마감일": "2026-12-20"])
    done.url = "https://blog.naver.com/x/1"
    same(Rules.dday(done, today: today), nil, "실패: dday 발행하면 없음")
    var a = post("a", ["마감일": "2026-12-25"]), b = post("b"), c = post("c")
    a.created = 1; b.created = 2; c.created = 3
    same([b, c, a].sorted(by: { Rules.byDeadline($0, $1, today: today) }).map { $0.id }, ["a", "c", "b"], "실패: byDeadline")
} else {
    fails.append("실패: dayDate(\"2026-12-18\") 이 nil")
}
same(Rules.dayDate("2026-13-40") == nil, true, "실패: dayDate 틀린 날짜")

let wd = Draft(title: "판교 파스타 [확인 필요: 메뉴 가격]", blocks: [Block(media: nil, text: "맛있어요 [확인 필요] 그리고 [확인 필요:메뉴 가격]")])
let warns = ["필수 키워드 '판교맛집' 가 제목·본문에 없어요 — '판교맛집 넣어 줘'라고 요청",
             "[확인 필요] 2곳 — 내용을 알려 주며 고쳐 달라고 하거나 네이버에서 직접 고치기",
             "사진이 8장이에요. 최소 10장 필요 — 사진을 더 넣어 주세요",
             "쿠팡 링크 칸이 비어 있어요",
             "'제공받은 것' 칸이 비어 표시 문구에 '서비스'로 들어가요 — 실제로 받은 것을 적어 주세요"]
same(Rules.warnRows(warns, wd), [
    WarnRow(text: "필수 키워드 '판교맛집' 가 제목·본문에 없어요", buttons: []),
    WarnRow(text: "[확인 필요] 2곳", buttons: [.prefill(label: "메뉴 가격 알려 주기", text: "메뉴 가격: "),
                                            .ask(label: "모르면 빼기", q: "[확인 필요] 표시된 문장은 빼 줘")]),
    WarnRow(text: "사진이 8장이에요. 최소 10장 필요", buttons: [.pickMore]),
    WarnRow(text: "쿠팡 링크 칸이 비어 있어요", buttons: [.goInfo]),
    WarnRow(text: "'제공받은 것' 칸이 비어 표시 문구에 '서비스'로 들어가요", buttons: [.goInfo])], "실패: warnRows")
same(Rules.requests(warns), ["판교맛집 넣어 줘"], "실패: requests")
same(Rules.hardWarn(warns), "쿠팡 링크 칸이 비어 있어요", "실패: hardWarn")
same(Rules.hardWarn(["사진이 3장이에요"]), nil, "실패: hardWarn 없음")
same(Rules.needsCopyConfirm(warns), true, "실패: needsCopyConfirm")
same(Rules.needsCopyConfirm(["'제공받은 것' 칸이 비어 — x"]), false, "실패: needsCopyConfirm 제공받은 것만")

var gp = post("g", ["대상": "내가 적은 이름"])
gp.draft = Draft(title: "t")
let filled = Rules.applyGuide(&gp, ["대상": "가이드 이름", "플랫폼": "디너의 여왕", "분야": "여행", "소개": "소개글", "마감일": ""])
same(filled, 2, "실패: applyGuide 채운 칸 수")
same(gp.info["대상"], "내가 적은 이름", "실패: applyGuide 사람이 적은 칸을 덮음")
same(gp.info["플랫폼"], "디너의여왕", "실패: applyGuide 플랫폼 맞춤")
same(gp.info["분야"], "", "실패: applyGuide 분야 목록 밖 값")
same(gp.openFields == nil && gp.dirty, true, "실패: applyGuide dirty (가이드로 채워도 세부 칸 펼침 기억을 건드리지 않음)")
var gp2 = post("g2", ["플랫폼": "레뷰"])
same(Rules.applyGuide(&gp2, ["플랫폼": "리뷰노트", "분야": "맛집"]), 1, "실패: applyGuide 두 번째")
same(gp2.dirty, false, "실패: applyGuide 초안 없으면 dirty 아님")

var styles: [String: [String: String]] = [:]
same(Rules.learnStyle(&styles, key: "blog", q: "더 담백하게"), true, "실패: learnStyle 기억")
same(Rules.learnStyle(&styles, key: "blog", q: "더 짧게 줄여 줘"), true, "실패: learnStyle 기억 2")
same(Rules.learnStyle(&styles, key: "blog", q: "가격 이야기 빼 줘"), false, "실패: learnStyle 아무 문장")
same(Rules.styleOf(styles, post("b1", ["채널": "둘다"])), ["더 짧게 줄여 줘", "더 담백하게"], "실패: styleOf STYLE 순서")
same(Rules.styleOf(styles, post("r1", ["채널": "인스타"])), [], "실패: styleOf 릴스는 따로")
let sent = Rules.infoFor(fp, style: ["더 짧게 줄여 줘", "더 담백하게"])
same(sent["한줄평"] + "|" + sent["말투"], "맛있었어요. 가성비 좋아요. 파스타 18000원|더 짧게 줄여 줘, 더 담백하게", "실패: infoFor")
same(sent.s["내글말투"], "", "실패: infoFor 내글말투 없으면 빈 글자 (웹 localStorage.myStyle || '')")
same(Rules.infoFor(fp, style: [], mine: "~더라구요").s["내글말투"], "~더라구요", "실패: infoFor 내글말투")
var vp = fp
vp.media = [MediaItem(id: "a", name: "a.jpg", kind: "사진", t: "2026:11:03 12:00:00", file: "media/a.jpg", thumb: nil),
            MediaItem(id: "b", name: "b.jpg", kind: "사진", t: "", file: "media/b.jpg", thumb: nil),
            MediaItem(id: "c", name: "c.jpg", kind: "사진", t: "2026:10:30 19:00:00", file: "media/c.jpg", thumb: nil)]
same(Rules.infoFor(vp, style: []).s["방문일"], "2026:10:30 19:00:00", "실패: infoFor 방문일 = 가장 이른 사진 시각 (B-03)")
same(sent.s["방문일"], "", "실패: infoFor 사진 시각이 없으면 방문일 빈 글자")
same(Rules.infoFor(fp, style: [], insta: "@my_food").s["내인스타"], "@my_food", "실패: infoFor 내인스타 (G-04)")
same(sent.s["내인스타"], "", "실패: infoFor 내인스타 꺼 두면 빈 글자")
same(Rules.SHOW.first { $0.type == "쿠팡" }?.keys ?? [], ["쿠팡링크", "사용기간", "제공받은것"], "실패: 쿠팡 칸 (웹 SHOW)")
check(Rules.FIELDS.contains { $0.key == "필수첨부" } && (Rules.SHOW.first { $0.type == "체험단" }?.keys.contains("필수첨부") ?? false), "실패: 필수첨부 칸 (웹 FIELDS·SHOW)")

same(Rules.saveName("판교 파스타", 3, "IMG_1.HEIC", jpeg: true), "판교 파스타_03.jpg", "실패: saveName 사진")
same(Rules.saveName("글", 12, "a.b.mov", jpeg: false), "글_12.mov", "실패: saveName 원본")
same(Rules.reelFileName("판교 OO/파스타  집?"), "판교 OO 파스타 집_릴스.mp4", "실패: reelFileName")
same(Rules.reelFileName("..."), "먹놀키_릴스.mp4", "실패: reelFileName 빈 제목")
same(Rules.calTitle(post("c1", ["플랫폼": "레뷰"]).info), "[리뷰 마감] 체험단 · 레뷰", "실패: calTitle")
same([Rules.isNaverURL("https://m.blog.naver.com/a/1"), Rules.isNaverURL("https://naver.me/x"),
      Rules.isNaverURL("https://blog.naver.com.evil.com/"), Rules.isInstaURL("https://www.instagram.com/reel/x"),
      Rules.isInstaURL("instagram.com/x")], [true, true, false, true, false], "실패: 주소 검사")
same(Rules.wrapText("가나 다", max: 80, measure: fakeWidth), ["가나", "다"], "실패: wrapText 새 줄 앞 공백")
same(Rules.showOf(post("sh", ["유형": "쿠팡", "채널": "인스타"])), ["쿠팡링크", "사용기간", "제공받은것"], "실패: showOf 쿠팡 릴스")
same(Rules.showOf(post("sh2", ["유형": "내돈내산", "채널": "둘다"])).last, "계정태그", "실패: showOf 둘다 계정태그")
same(Rules.showOf(post("sh3", ["유형": "제품리뷰", "분야": "맛집", "채널": "블로그"])).last, "지도", "실패: showOf 제품리뷰+맛집 지도 칸")
same(Rules.showOf(post("sh4", ["유형": "쿠팡", "분야": "맛집", "채널": "블로그"])).contains("지도"), false, "실패: showOf 쿠팡 맛집에 지도 칸")
same(Rules.showOf(post("sh5", ["유형": "체험단", "분야": "맛집", "채널": "블로그"])).filter({ $0 == "지도" }).count, 1, "실패: showOf 체험단 지도 칸 중복")
same(Rules.TIPS.count, 14, "실패: TIPS 14개")
same(Rules.TIPS.first(where: { $0.id == "type" })?.text,
     "글 종류를 고르세요. 체험단 · 받은 제품 · 쿠팡 · 내 돈으로 간 곳(내돈내산) 중 하나예요. 그 아래 분야는 내 블로그 카테고리예요 — 고르면 질문·촬영 팁·글 구성이 맞춰져요.",
     "실패: TIPS type 문구 (웹 index.html TIPS 와 같아야 함)")
same(Rules.TIPS.first(where: { $0.id == "feel" })?.text,
     "바로 아래에서 느낀 점을 체크하세요. '질문에 답하면 글이 길어져요' 카드에 짧게 답하면(메뉴·가격·누구와 등) 글이 길고 생생해져요.",
     "실패: TIPS feel 문구 (웹 index.html TIPS 와 같아야 함)")

let blk = encoded(Block(media: nil, text: "글만"))
check(blk["media"] is NSNull, "실패: Block media nil 이 null 로 써지지 않았어요")
check(blk["sec"] == nil, "실패: Block sec 가 없는데 써졌어요")
check(blk["whole"] == nil, "실패: Block whole 이 없는데 써졌어요")
let wh = try? JSONDecoder().decode(Draft.self, from: Data("{\"blocks\":[{\"media\":1,\"text\":\"메뉴판\",\"whole\":true},{\"media\":1,\"text\":\"\",\"whole\":\"x\"}]}".utf8))
same(wh?.blocks.first?.whole, true, "실패: Block whole(메뉴판 액자) 읽기")
same(wh?.blocks.last?.whole, nil, "실패: Block whole 형이 다르면 nil")
same(wh?.blocks.first.flatMap { encoded($0)["whole"] as? Bool }, true, "실패: Block whole 다시 쓰기")
let lenient = try? JSONDecoder().decode(Draft.self, from: Data("{\"title\":\"t\",\"blocks\":[{\"text\":null}],\"revision\":null}".utf8))
same(lenient?.blocks.first?.text, "", "실패: Draft 읽기 text null")
same(lenient?.revision, 0, "실패: Draft 읽기 revision null")
check((try? JSONDecoder().decode(Post.self, from: Data("{\"info\":{}}".utf8))) == nil, "실패: id 없는 글을 읽었어요")
check((try? JSONDecoder().decode(Post.self, from: Data("{\"id\":\"x\",\"info\":null}".utf8))) == nil, "실패: info 가 null 인 글을 읽었어요")

// ---------- 릴스 디벨롭 (릴스디벨롭안_V01): 숫자 강조 조각 · 정보 카드 길이 · pin/card 보존 · 촬영 팁 ----------
func hiParts(_ l: String) -> [String] { Rules.numParts(l).filter { $0.1 }.map { $0.0 } }
// 숫자 강조 golden (웹 numParts → expected.json numParts: [[조각, 노랑]])
if let top = json(expectedData) as? [String: Any], let np = top["numParts"] as? [String: [[Any]]], !np.isEmpty {
    for (l, want) in np.sorted(by: { $0.key < $1.key }) {
        let w: [String] = want.map { (row: [Any]) -> String in "\((row.first as? String) ?? "")|\((row.last as? Bool) == true)" }
        same(Rules.numParts(l).map { (part: (String, Bool)) -> String in "\(part.0)|\(part.1)" }, w, "실패: numParts '\(l)' (golden)")
    }
} else {
    fails.append("실패: expected.json 에 numParts 가 없어요 (tools\\golden.bat 다시 실행)")
}
// W-03 소제목 줄 (웹 isHead·headOf)
same(Rules.isHead("📍 판교역 3번 출구"), true, "실패: isHead 그림 글자")
same(Rules.isHead("✔ 체크"), false, "실패: isHead ✔ 는 소제목 아님")
same(Rules.isHead("2인 세트"), false, "실패: isHead 숫자는 소제목 아님")
same(Rules.headOf("🍽️ 메뉴\n크림파스타 18,000원").0, "🍽️ 메뉴", "실패: headOf 소제목")
same(Rules.headOf("🍽️ 메뉴\n크림파스타 18,000원").1, "크림파스타 18,000원", "실패: headOf 나머지")
same(Rules.headOf("그냥 문단\n둘째 줄").0, "", "실패: headOf 소제목 없음")
same(hiParts("5단계라 맵다"), ["5단계"], "실패: numParts '5단계라' 는 조사 빼고 '5단계' 만 노랑")
same(Rules.numParts("5단계라 맵다").map { $0.0 }.joined(), "5단계라 맵다", "실패: numParts 조각을 이으면 원래 글")
same(hiParts("18,000원에 먹었어요"), ["18,000원"], "실패: numParts '18,000원에' → '18,000원'")
same(hiParts("7:30~9시 웨이팅"), ["7:30~9시"], "실패: numParts '7:30~9시'")
same(hiParts("웨이팅 10분 정도"), ["10분"], "실패: numParts '10분'")
same(hiParts("맵기 3단계 · 2인분"), ["3단계", "2인분"], "실패: numParts 숫자 조각 둘")
same(hiParts("할인 20%"), ["20%"], "실패: numParts '20%'")
same(hiParts("2인이 먹기 좋아요"), ["2인"], "실패: numParts '2인이' → '2인'")
same(hiParts("3개가"), ["3개"], "실패: numParts '3개가' → '3개'")
same(hiParts("1가"), ["1가"], "실패: numParts 한글이 한 글자면 빼지 않음 (웹과 같음)")
same(hiParts("숫자 없음"), [], "실패: numParts 숫자 없음")
same(Rules.numParts("A 1B").map { $0.0 }, ["A ", "1", "B"], "실패: numParts 영문은 단위가 아님")
same(Rules.secs(Draft(blocks: [Block(media: 1, text: "", sec: 2.0), Block(media: 2, text: "", sec: 2.0)], card: [["메뉴", "돈코츠 980엔"]])), 7, "실패: secs 정보 카드 +2.8초 (6.8 → 7)")
same(Rules.secs(Draft(blocks: [Block(media: 1, text: "", sec: 2.0)], card: [])), 2, "실패: secs 빈 정보 카드는 더하지 않음")
same(Rules.SHOTS["맛집"]?[5], "영상 3초: 면을 젓가락으로 들어 올리기·국물 뜨기 (릴스 첫 장면에 가장 좋아요)", "실패: 맛집 촬영 팁 (웹 SHOTS 와 같아야 함)")
same(Rules.SHOTS["맛집"]?.count, 8, "실패: 맛집 촬영 팁 8줄")
let reelIn = "{\"kind\":\"reels\",\"title\":\"t\",\"blocks\":[],\"pin\":\"신바시역 3분\",\"card\":[[\"메뉴\",\"돈코츠 980엔\"],[\"웨이팅\",\"10분\"]]}"
let reelD = try? JSONDecoder().decode(Draft.self, from: Data(reelIn.utf8))
same(reelD?.pin, "신바시역 3분", "실패: Draft 읽기 pin")
same(reelD?.card ?? [], [["메뉴", "돈코츠 980엔"], ["웨이팅", "10분"]], "실패: Draft 읽기 card")
let reelOut = reelD.map { encoded($0) } ?? [:]
same(reelOut["pin"] as? String, "신바시역 3분", "실패: Draft 쓰기 pin")
same(reelOut["card"] as? [[String]] ?? [], [["메뉴", "돈코츠 980엔"], ["웨이팅", "10분"]], "실패: Draft 쓰기 card")
let plainOut = encoded(Draft(title: "블로그"))
check(plainOut["pin"] == nil && plainOut["card"] == nil, "실패: pin·card 가 없는데 써졌어요")
var rp = post("reel-bk")
rp.updated = 5
rp.draft = reelD
let rbk = (try? Backup.make([rp])).flatMap { try? Backup.merge($0, into: []) }
same(rbk?.posts.first?.draft?.pin, "신바시역 3분", "실패: 백업 왕복 pin")
same(rbk?.posts.first?.draft?.card ?? [], [["메뉴", "돈코츠 980엔"], ["웨이팅", "10분"]], "실패: 백업 왕복 card")
same(rbk?.posts.first?.draft, reelD, "실패: 백업 왕복 초안 전체")

// ---------- 블로그 디벨롭 (블로그디벨롭안_V01): 사진 설명 cap · '질문에' 경고 버튼 ----------
let capIn = "{\"title\":\"t\",\"blocks\":[{\"media\":1,\"text\":\"라멘\",\"cap\":\"돈코츠 라멘\"},{\"media\":null,\"text\":\"글만\"}]}"
let capD = try? JSONDecoder().decode(Draft.self, from: Data(capIn.utf8))
same(capD?.blocks.first?.cap, "돈코츠 라멘", "실패: Draft 읽기 cap")
same(capD?.blocks.last?.cap, nil, "실패: cap 없는 블록에 cap 이 생겼어요")
let capBlocks = ((capD.map { encoded($0) } ?? [:])["blocks"] as? [[String: Any]]) ?? []
same(capBlocks.first?["cap"] as? String, "돈코츠 라멘", "실패: Draft 쓰기 cap")
check(capBlocks.count == 2 && capBlocks[1]["cap"] == nil, "실패: cap 이 없는데 써졌어요")
var cp = post("cap-bk")
cp.updated = 5
cp.draft = capD
let cbk = (try? Backup.make([cp])).flatMap { try? Backup.merge($0, into: []) }
same(cbk?.posts.first?.draft, capD, "실패: 백업 왕복 cap")
same(Rules.warnRows(["맛집 글이 짧아요 — 질문에 답하면 더 풍성해져요"], wd),
     [WarnRow(text: "맛집 글이 짧아요", buttons: [.goQa])], "실패: warnRows '질문에' 만 있으면 [질문에 답하러 가기] 버튼만")
same(Rules.warnRows(["글이 짧아요 — 질문에 답하거나 '더 길게'라고 요청"], wd),
     [WarnRow(text: "글이 짧아요", buttons: [.goQa])], "실패: warnRows '질문에' + 요청 (요청은 [모두 고치기]로)")
same(Rules.requests(["글이 짧아요 — 질문에 답하거나 '더 길게'라고 요청"]), ["더 길게"], "실패: requests '질문에' + 요청")

// ---------- P1-4·P1-5: 조각 진행 piece 백업 왕복 · '첫장면' 말투 키 ----------
var pc = post("piece-bk")
pc.updated = 5
pc.piece = 3
let pbk = (try? Backup.make([pc])).flatMap { try? Backup.merge($0, into: []) }
same(pbk?.posts.first?.piece, 3, "실패: 백업 왕복 piece")
// 8.5 묶음: 성과·첨부 체크·게시 뒤 체크·인스타 id·훅·장면 시작 지점이 백업을 오가도 그대로 (웹과 같은 키)
var perf = post("perf-bk")
perf.updated = 6
perf.url = "https://blog.naver.com/s/1"; perf.doneAt = 1_766_275_200_000
perf.stats = Stats(views: 320, at: 1_766_361_600_000, reach: 900, saved: 12, shares: 3, watch: 4.5)
perf.attached = ["지도", "배너"]
perf.after = ["label": true]
perf.igPosted = "1789"
var pd = Draft(kind: "reels", title: "t")
pd.hooks = ["훅 하나", "훅 둘"]
pd.blocks = [Block(media: 1, text: "훅 하나", sec: 2, start: 3), Block(media: nil, text: "b")]
perf.draft = pd
let perfBk = (try? Backup.make([perf])).flatMap { try? Backup.merge($0, into: []) }?.posts.first
same(perfBk?.stats, perf.stats, "실패: 백업 왕복 stats")
same(perfBk?.attached, ["지도", "배너"], "실패: 백업 왕복 attached")
same(perfBk?.after, ["label": true], "실패: 백업 왕복 after")
same(perfBk?.igPosted, "1789", "실패: 백업 왕복 igPosted")
same(perfBk?.draft, pd, "실패: 백업 왕복 hooks·blocks[].start")
let perfRow = encoded(perf)
check(perfRow["stats"] is [String: Any] && perfRow["attached"] is [Any] && perfRow["after"] is [String: Any], "실패: stats·attached·after 키 모양 (웹 p.stats·p.attached·p.after)")
check(encoded(post("np2"))["stats"] == nil && encoded(post("np2"))["attached"] == nil, "실패: 성과가 없는데 stats·attached 키가 써졌어요")
if let row = webByID["mk3i8j9k0l"], let od = row["draft"] as? [String: Any],
   let back = (try? Backup.merge(webData, into: []))?.posts.first(where: { $0.id == "mk3i8j9k0l" })?.draft {
    same(back.hooks ?? [], (od["hooks"] as? [String]) ?? ["(없음)"], "실패: 웹 백업 릴스 hooks 그대로")
}
check(encoded(post("np"))["piece"] == nil, "실패: piece 가 없는데 써졌어요 (웹은 조각 붙이기 전엔 키 없음)")
// 릴스 배경 음악 (웹 p.music): 고른 곡·'없음'('')이 백업을 오가도 그대로, 고르지 않았으면 키 없음 (= 마지막에 고른 곡)
var mu = post("music-bk")
mu.updated = 5
mu.music = "lofi"
same((try? Backup.make([mu])).flatMap { try? Backup.merge($0, into: []) }?.posts.first?.music, "lofi", "실패: 백업 왕복 music")
mu.music = ""
same((try? Backup.make([mu])).flatMap { try? Backup.merge($0, into: []) }?.posts.first?.music, "", "실패: 백업 왕복 music 없음('')")
check(encoded(post("nm"))["music"] == nil, "실패: 음악을 고르지 않았는데 music 키가 써졌어요")
let muWeb = "{\"app\":\"blogdoumi\",\"v\":1,\"posts\":[{\"id\":\"mw\",\"updated\":1,\"info\":{},\"music\":\"piano\"}]}"
same((try? Backup.merge(Data(muWeb.utf8), into: []))?.posts.first?.music, "piano", "실패: 웹 백업의 music 읽기")
// 인스타 올리는 중 (웹 p.igJob = {id, at}): 백업을 오가도 그대로, 없으면 키 없음, 웹 백업 읽기, 목록 진행 글자
var ij = post("igjob-bk")
ij.updated = 5
ij.igJob = IgJob(id: "a1b2c3d4", at: 1_766_275_200_000)
same((try? Backup.make([ij])).flatMap { try? Backup.merge($0, into: []) }?.posts.first?.igJob, ij.igJob, "실패: 백업 왕복 igJob")
let ijRow = (encoded(ij)["igJob"] as? [String: Any]) ?? [:]
check(ijRow["id"] as? String == "a1b2c3d4" && (ijRow["at"] as? NSNumber)?.int64Value == 1_766_275_200_000, "실패: igJob 키 모양 ({id, at})")
check(encoded(post("nij"))["igJob"] == nil, "실패: 올리는 중이 아닌데 igJob 키가 써졌어요")
let ijWeb = "{\"app\":\"blogdoumi\",\"v\":1,\"posts\":[{\"id\":\"iw\",\"updated\":1,\"info\":{},\"igJob\":{\"id\":\"j9\",\"at\":1766275200000}}]}"
same((try? Backup.merge(Data(ijWeb.utf8), into: []))?.posts.first?.igJob, IgJob(id: "j9", at: 1_766_275_200_000), "실패: 웹 백업의 igJob 읽기")
same(Rules.progress(ij).text, "인스타에 올리는 중…", "실패: 목록 진행 글자 '인스타에 올리는 중…' (웹 progress)")
// 3.5 한 번만: 예전 판의 openFields=false 를 기본(nil = 펼침)으로, true 는 그대로
var olds = [post("o1"), post("o2"), post("o3")]
olds[0].openFields = false
olds[1].openFields = true
same(Rules.openFieldsDefault(&olds), ["o1"], "실패: openFieldsDefault 바꾼 글")
same(olds.map { $0.openFields }, [nil, true, nil], "실패: openFieldsDefault 결과 (false → nil, true 유지)")
// 세부 칸 펼침: 웹 p.openFields ?? true — 지정 안 됨(키 없음)과 접음(false)을 구분
check(encoded(post("of"))["openFields"] == nil, "실패: openFields 를 정하지 않았는데 써졌어요 (웹은 키 없음 = 펼침)")
var ofp = post("of-bk")
ofp.updated = 5
ofp.openFields = false
same((try? Backup.make([ofp])).flatMap { try? Backup.merge($0, into: []) }?.posts.first?.openFields, false, "실패: 백업 왕복 openFields 접음")
// 3.6 S-02 주 1회 자동 백업
let DAY_MS = 86_400_000
same(Rules.autoBackupDue(last: nil, now: 1_000), true, "실패: 자동 백업 처음")
same(Rules.autoBackupDue(last: 10 * DAY_MS, now: 16 * DAY_MS), false, "실패: 자동 백업 6일째엔 안 함")
same(Rules.autoBackupDue(last: 10 * DAY_MS, now: 17 * DAY_MS), true, "실패: 자동 백업 7일째")
same(Rules.autoBackupDue(last: 10 * DAY_MS, now: 9 * DAY_MS), true, "실패: 자동 백업 시계가 뒤로 감")
same(Rules.oldBackups(["블로그도우미_백업_20261201.json", "메모.txt", "블로그도우미_백업_20261219.json", "블로그도우미_백업_20261208.json",
                       "블로그도우미_백업_20261124.json", "블로그도우미_백업_20261117.json"]),
     ["블로그도우미_백업_20261117.json"], "실패: 자동 백업 옛 파일 정리 (최근 4개만, 다른 파일은 그대로)")
var st2: [String: [String: String]] = [:]
same(Rules.learnStyle(&st2, key: "reels", q: "첫 장면을 더 강하게"), true, "실패: learnStyle 첫 장면")
same(st2["reels"]?["첫장면"], "첫 장면을 더 강하게", "실패: 말투 키 '첫장면' (웹 STYLE 과 같게)")
check(Rules.QUICK_REELS.contains("첫 장면을 더 강하게"), "실패: QUICK_REELS '첫 장면을 더 강하게'")
same(Rules.TIPS.map { $0.id }, ["new", "chan", "type", "drop", "photos", "guide", "feel", "cal", "draft", "warns", "blk", "ask", "ship", "shipSteps"], "실패: TIPS 순서 (웹 TIPS 와 같게)")

// ---------- 기기 간 동기화 golden: rules.js 의 syncData·syncSig·syncMerge·syncConflict 를 앱과 같은 입구(RulesJS.rawJSON)로 ----------
// JSON 비교 (키 순서 무시: NSDictionary 비교)
func anyJSON(_ s: String) -> Any? { try? JSONSerialization.jsonObject(with: Data(s.utf8), options: [.fragmentsAllowed]) }
if let sy = expTop["sync"] as? [String: Any], let cases = sy["cases"] as? [[String: Any]], !cases.isEmpty {
    for (k, c) in cases.enumerated() {
        let fn = (c["fn"] as? String) ?? ""
        guard !fn.isEmpty, let args = c["args"], let ad = try? JSONSerialization.data(withJSONObject: args, options: [.fragmentsAllowed]) else {
            fails.append("실패: sync.cases[\(k)] 모양이 달라요 (fn·args)"); continue
        }
        let got: Any? = RulesJS.rawJSON(fn, String(decoding: ad, as: UTF8.self)).flatMap { anyJSON($0) }
        let want: Any = c["want"] ?? NSNull()
        let same1: Bool = (got as? NSObject).map { $0.isEqual(want) } ?? false
        check(same1, "실패: sync.cases[\(k)] \(fn) 결과가 웹과 달라요")
    }
} else {
    fails.append("실패: expected.json 에 sync.cases 가 없어요 (tools\\golden.bat 다시 실행)")
}
// ---------- 릴스 명암 펴기 golden: 웹 rules.js 의 toneOf 와 Aim.tone 이 같은 값 (2026-12-28) ----------
if let ts = expTop["tone"] as? [[String: Any]], !ts.isEmpty {
    for t in ts {
        let name: String = t["name"] as? String ?? "", px: [UInt8] = (t["px"] as? [NSNumber] ?? []).map { $0.uint8Value }
        let got: [Double]? = Aim.tone(px, video: t["video"] as? Bool ?? false), want: [Double]? = (t["want"] as? [NSNumber])?.map { $0.doubleValue }
        check(got == nil ? want == nil : (want != nil && zip(got!, want!).allSatisfy { abs($0 - $1) < 1e-9 }), "실패: tone \(name) 이 웹과 달라요")
    }
} else {
    fails.append("실패: expected.json 에 tone 이 없어요 (tools\\golden.bat 다시 실행)")
}

// ---------- 릴스 주인공 따라가기 golden: 웹 rules.js 의 aimCols·aimAt·aimPath 와 Core/Aim.swift 가 같은 값 (2026-12-20) ----------
func dnum(_ v: Any?) -> Double? { (v as? NSNumber)?.doubleValue }
func near(_ a: Double?, _ b: Double?) -> Bool { a == nil ? b == nil : (b != nil && abs(a! - b!) < 1e-9) }
if let aim = expTop["aim"] as? [String: Any], let ims = aim["images"] as? [[String: Any]], let ps = aim["paths"] as? [[String: Any]], !ims.isEmpty {
    for im in ims {
        let name = (im["name"] as? String) ?? "?", w = intOrNil(im["w"]) ?? 0, h = intOrNil(im["h"]) ?? 0
        let px: [UInt8] = ((im["px"] as? [NSNumber]) ?? []).map { UInt8($0.intValue) }
        guard px.count == w * h * 4 else { fails.append("실패: aim \(name) 픽셀 수"); continue }
        let cols = Aim.cols(px, w: w, h: h), want = ((im["cols"] as? [NSNumber]) ?? []).map { $0.doubleValue }
        check(cols.count == want.count && zip(cols, want).allSatisfy { abs($0 - $1) < 1e-9 }, "실패: aim \(name) aimCols 가 웹과 달라요")
        for a in (im["at"] as? [[String: Any]]) ?? [] {
            let frac = dnum(a["frac"]) ?? 1
            check(near(Aim.at(cols, frac: frac), dnum(a["want"])), "실패: aim \(name) aimAt(\(frac)) 가 웹과 달라요")
        }
        let nrs = (im["near"] as? [[String: Any]]) ?? []
        check(!nrs.isEmpty, "실패: aim \(name) near 견본이 없어요 (tools\\golden.bat 다시 실행)")
        for a in nrs {
            let frac = dnum(a["frac"]) ?? 1, nv = dnum(a["near"])
            check(near(Aim.at(cols, frac: frac, near: nv), dnum(a["want"])), "실패: aim \(name) aimAt near \(nv ?? -1) 가 웹과 달라요")
        }
    }
    for (k, c) in ps.enumerated() {
        let xs: [Double?] = ((c["xs"] as? [Any]) ?? []).map { dnum($0) }
        let got = Aim.path(xs), want = (c["want"] as? [NSNumber])?.map { $0.doubleValue }
        check(got == nil ? want == nil : (want != nil && got!.count == want!.count && zip(got!, want!).allSatisfy { abs($0 - $1) < 1e-9 }), "실패: aim path \(k) 가 웹과 달라요")
    }
    check(abs(Aim.now([0.4, 0.6], t: 0.1) - 0.5) < 1e-9, "실패: Aim.now 0.2초 칸 사이 선형")
} else {
    fails.append("실패: expected.json 에 aim 이 없어요 (tools\\golden.bat 다시 실행)")
}
// 앱 모델의 동기화 칸: 없으면 키 없음, 있으면 백업 왕복에선 빠지고 불러온 글은 '보낼 글'(syncDirty) + 기기 판 번호
check(encoded(post("ns"))["syncRev"] == nil && encoded(post("ns"))["syncDirty"] == nil && encoded(post("ns"))["syncSig"] == nil, "실패: 동기화 칸이 없는데 써졌어요")
var syp = post("sync-bk")
syp.updated = 5
syp.syncRev = 3; syp.syncDirty = false; syp.syncSig = "x"
syp.media = [MediaItem(id: "m1", name: "a.jpg", kind: "사진", t: "2026:12:20 12:00:00", file: "media/m1.jpg", thumb: "thumbs/m1.jpg", remote: true, th: true)]
let spRow = encoded(syp)
check((spRow["syncRev"] as? NSNumber)?.intValue == 3 && spRow["syncSig"] as? String == "x", "실패: 동기화 칸 쓰기 (syncRev·syncSig)")
let spBack = (try? JSONEncoder().encode(syp)).flatMap { try? JSONDecoder().decode(Post.self, from: $0) }
same(spBack, syp, "실패: 동기화 칸·사진 remote·th 저장·읽기")
let spBk = (try? Backup.make([syp])).flatMap { try? Backup.merge($0, into: []) }?.posts.first
same(spBk?.syncDirty, true, "실패: 불러온 글은 내 계정에 다시 보낼 글 (syncDirty)")
same(spBk?.syncRev, 0, "실패: 기기에 없던 글을 불러오면 syncRev 0")
same(spBk?.syncSig, nil, "실패: 백업 파일에 syncSig 가 남았어요")
var spDev = post("sync-bk")
spDev.syncRev = 7
let spOld = (try? Backup.make([syp])).flatMap { try? Backup.merge($0, into: [spDev]) }?.posts.first
same(spOld?.syncRev, 7, "실패: 기기에 있던 글을 불러오면 그 글의 syncRev 를 지킴")
// 같은 글을 앱 모델로 한 번 더 왕복해도 syncSig 가 같아야 '고친 글'로 오해하지 않는다
let sig1: String? = RulesJS.call("syncSig", [syp])
let sig2: String? = spBack.flatMap { RulesJS.call("syncSig", [$0]) }
check(sig1 != nil && sig1 == sig2, "실패: 앱 모델 왕복 뒤 syncSig 가 달라요")
let spData: String = RulesJS.raw("syncData", [syp]) ?? ""
check(!spData.contains("thumbs/") && !spData.contains("media/m1") && !spData.contains("syncRev"), "실패: syncData 에 기기 경로·동기화 칸이 들어갔어요")
// 보관함 경로에 쓰는 사진 id (웹 /^[\w-]{1,64}$/)
check(MediaItem.safeID("mk1a2b3c4d") && MediaItem.safeID("a_b-C9"), "실패: safeID 정상 id")
check(!MediaItem.safeID("../x") && !MediaItem.safeID("a/b") && !MediaItem.safeID("") && !MediaItem.safeID(String(repeating: "a", count: 65)), "실패: safeID 이상한 id 를 받아들였어요")
// 기기에 원본이 없으면 썸네일로 대신 (영상도 사진으로)
let lv = MediaItem(id: "v1", name: "v.mp4", kind: "영상", t: "", file: "", thumb: "thumbs/v1.jpg")
same(lv.local?.file, "thumbs/v1.jpg", "실패: local — 원본 없으면 썸네일")
same(lv.local?.kind, "사진", "실패: local — 썸네일은 사진으로")
same(MediaItem(id: "v2", name: "v.mp4", kind: "영상", t: "", file: "", thumb: nil).local, nil, "실패: local — 둘 다 없으면 nil")

// 영상 720p 사본 (영상공유설계안_V01, 웹 sync.js vidFrom·fetchMedia·clipStart)
var vfd = Draft(kind: "reels", title: "릴스")
vfd.media = [DraftMedia(file: "v1", kind: "영상"), DraftMedia(file: "p1", kind: "사진")]
vfd.blocks = [Block(media: 1, text: "a", start: 75), Block(media: 2, text: "b"), Block(media: 1, text: "c", start: 62.5), Block(media: 1, text: "d", start: 90)]
same(Rules.vidFrom(vfd, "v1"), 61.5, "실패: vidFrom — 가장 이른 시작점 1초 앞")
same(Rules.vidFrom(vfd, "p1"), 0, "실패: vidFrom — 시작점 없으면 0")
same(Rules.vidFrom(vfd, "x"), 0, "실패: vidFrom — 쓰지 않는 영상은 0")
same(Rules.vidFrom(nil, "v1"), 0, "실패: vidFrom — 초안 없으면 0")
vfd.blocks = [Block(media: 1, text: "a", start: 0.4)]
same(Rules.vidFrom(vfd, "v1"), 0, "실패: vidFrom — 0 아래로 가지 않음")
var vm = MediaItem(id: "v1", name: "v.mp4", kind: "영상", t: "", file: "", thumb: nil)
vm.vr = true; vm.vo = 12
check(vm.needFetch, "실패: needFetch — 이 기기에 없는 영상 사본은 받기")
same(vm.clipOff, 0, "실패: clipOff — 받은 사본이 아니면 0")
vm.file = "media/v1_cp.mp4"; vm.cp = true; vm.cpo = 12
check(!vm.needFetch, "실패: needFetch — 같은 구간의 받은 사본은 다시 받지 않음")
same(vm.clipOff, 12, "실패: clipOff — 받은 사본은 vo 만큼 당김")
vm.vo = 20
check(vm.needFetch, "실패: needFetch — 구간이 바뀐 받은 사본은 새로 받기")
vm.gone = true
check(!vm.needFetch, "실패: needFetch — 지워진(gone) 것은 받지 않음")
vm.gone = nil; vm.noUpV = true; vm.vdur = 95
let vmBack = (try? JSONEncoder().encode(vm)).flatMap { try? JSONDecoder().decode(MediaItem.self, from: $0) }
same(vmBack, vm, "실패: 영상 사본 칸(vr·vo·cp·cpo·noUpV·vdur) 저장·읽기")
var vsp = post("vid-sync")
vsp.media = [vm]
let vsData: String = RulesJS.raw("syncData", [vsp]) ?? ""
check(vsData.contains("\"vr\":true") && vsData.contains("\"vo\":20"), "실패: syncData 에 vr·vo 가 빠졌어요")
check(!vsData.contains("cpo") && !vsData.contains("noUpV") && !vsData.contains("vdur") && !vsData.contains("\"cp\"") && !vsData.contains("_cp.mp4"), "실패: syncData 에 기기 전용 영상 칸이 들어갔어요")

// 동기화 주소: 이 앱의 수파베이스(https)만 받는다 (서버 주소를 악성으로 바꿔도 비밀번호가 다른 곳으로 가지 않게)
let supaOK = "https://blvydacsogfiektodsql.supabase.co"
check(SupaConf.valid(supaOK, "sb_publishable_x")?.url == supaOK && SupaConf.valid(supaOK + "/", "sb_publishable_x")?.url == supaOK, "실패: SupaConf 정상 주소")
for bad in ["http://blvydacsogfiektodsql.supabase.co", "https://evil.supabase.co", "https://blvydacsogfiektodsql.supabase.co.evil.com",
            "https://evil.com/blvydacsogfiektodsql.supabase.co", "https://x@blvydacsogfiektodsql.supabase.co", "https://blvydacsogfiektodsql.supabase.co:8443",
            "https://blvydacsogfiektodsql.supabase.co/x", "https://blvydacsogfiektodsql.supabase.co?x=1", ""] {
    check(SupaConf.valid(bad, "sb_publishable_x") == nil, "실패: SupaConf 다른 주소를 받아들였어요 \(bad)")
}
check(SupaConf.valid(supaOK, "sb_secret_x") == nil && SupaConf.valid(supaOK, nil) == nil, "실패: SupaConf 공개 키가 아닌 값을 받아들였어요")

// 달별 숫자 보낼 칸 (평가V03 P0-4): 다른 기기가 고친 칸을 오래된 값·빈 칸으로 덮지 않는지 (안드로이드 MonthlyDiffTest 와 같은 예)
let mdBase: [String: Any] = ["2026-12": ["visit": "100", "follow": "5"]]
same(Rules.monthlyDiff(["2026-12": ["visit": "100", "follow": "7", "post": ""]], base: mdBase, server: ["2026-12": ["visit": "300", "follow": "5"]]),
     ["2026-12": ["follow": "7"]], "monthlyDiff 바뀐 칸만")
same(Rules.monthlyDiff(["2026-12": ["visit": ""]], base: ["2026-12": ["visit": "100"]], server: [:]), ["2026-12": ["visit": ""]], "monthlyDiff 지운 칸")
same(Rules.monthlyDiff(["2026-11": ["visit": "9"], "2026-12": ["visit": "100", "follow": "", "post": "3"]], base: nil, server: ["2026-12": ["visit": "300"]]),
     ["2026-11": ["visit": "9"], "2026-12": ["post": "3"]], "monthlyDiff 처음엔 빈 서버 칸만")

// 평가 V04: 고친 칸만 저장 (창을 열어 둔 사이 다른 기기에서 온 숫자를 덮지 않게) · 주별 팔로워
same(Rules.monthTyped(["2026-12": ["neighbors": "500", "visitors": "7", "followers": "130"]], "2026-12", ["visitors": "9명"]),
     ["2026-12": ["neighbors": "500", "visitors": "9", "followers": "130"]], "monthTyped 고친 칸만")
same(Rules.monthTyped(["2026-12": ["visitors": "7"]], "2026-12", ["visitors": ""]), ["2026-12": ["visitors": ""]], "monthTyped 지운 칸")
for d in 1...31 { same(Rules.followKey(d), RulesJS.call("followKey", [d]) ?? "", "followKey \(d)일 (웹과 같게)") }
same(Rules.followWeeks(["2026-12": ["followersr": "100", "followersza": "110"], "2027-01": ["followersa": "130", "followersb": "128"]], today: "2027-01-03"),
     [Rules.FollowWeek(from: "2027-01-02", to: "2027-01-08", followers: 128, diff: -2), Rules.FollowWeek(from: "2026-12-26", to: "2027-01-01", followers: 130, diff: 30),
      Rules.FollowWeek(from: "2026-12-12", to: "2026-12-18", followers: 100, diff: nil)], "followWeeks")

// 네이버 영상 창 칸 (웹 rules.js videoMeta): 태그에서 #·특수문자를 빼고 10개까지
let vmd = Draft(title: "세부 스노쿨링 솔직후기", hashtags: ["#세부", "#스노쿨링!", "#a_b", "#세부", "#1", "#2", "#3", "#4", "#5", "#6", "#7", "#8"])
same(Rules.videoMeta(vmd, cap: ""), Rules.VideoMeta(title: "세부 스노쿨링 솔직후기", info: "세부 스노쿨링 솔직후기", tags: "세부, 스노쿨링, ab, 1, 2, 3, 4, 5, 6, 7"), "videoMeta 태그")
same(Rules.videoMeta(vmd, cap: "거북이").info, "거북이", "videoMeta 정보 = 사진 설명")

// 얼굴 흐리게 = 새 번호의 사진으로 바꿔 끼우기 (평가 V05 P0-3): 초안들도 새 번호를 가리키고, 흐리기 전 사진을 가진 기기는 새로 받는다
var bp = post("blur")
bp.media = [MediaItem(id: "m1", name: "a.jpg", kind: "사진", t: "", file: "media/m1.jpg", thumb: "thumbs/m1.jpg"), MediaItem(id: "m2", name: "b.jpg", kind: "사진", t: "", file: "media/m2.jpg", thumb: nil)]
bp.draft = Draft(title: "t", media: [DraftMedia(file: "m2", kind: "사진"), DraftMedia(file: "m1", kind: "사진")])
bp.prevDraft = Draft(title: "예전", media: [DraftMedia(file: "m1", kind: "사진")])
var blurred = MediaItem(id: "m9", name: "a.jpg", kind: "사진", t: "", file: "media/m9.jpg", thumb: nil)
Rules.swapMedia(&bp, "m1", blurred)
same(bp.media.map { $0.id }, ["m9", "m2"], "swapMedia 사진")
same(bp.draft?.media.map { $0.file } ?? [], ["m2", "m9"], "swapMedia 초안")
same(bp.prevDraft?.media.map { $0.file } ?? [], ["m9"], "swapMedia 되돌리기 초안")
// 늦게 온 초안·다른 기기의 예전 글도 흐린 사진으로 (두 번 흐리게 한 것까지)
var late = bp
late.draft = Draft(title: "늦게 온 초안", media: [DraftMedia(file: "m1", kind: "사진")])
let blurMap = ["m1": "m8", "m8": "m9"]
same(Rules.reblur(late, blurMap) { _ in nil }.draft?.media.map { $0.file } ?? [], ["m9"], "reblur 늦게 온 초안")
var oldPost = post("other")
oldPost.media = [MediaItem(id: "m1", name: "a.jpg", kind: "사진", t: "", file: "", thumb: nil)]
let kept = blurred
same(Rules.reblur(oldPost, blurMap) { $0 == "m9" ? kept : nil }.media.map { $0.id }, ["m9"], "reblur 다른 기기의 예전 글")
same(Rules.reblur(oldPost, blurMap) { _ in nil }, oldPost, "reblur 흐린 사진이 없으면 그대로")
blurred.file = ""; blurred.remote = true
check(blurred.needFetch, "실패: 흐린 사진은 다른 기기가 새로 받아야 해요")

// 직접 올린 릴스 링크 (웹 igCode·igHas, 서버 ig_code 와 같게)
for u in ["https://www.instagram.com/p/Hand_My-1/?igsh=x", "https://instagram.com/reel/Hand_My-1/", "https://www.instagram.com/mukno/reel/Hand_My-1", "https://www.instagram.com/reels/Hand_My-1/"] {
    same(Rules.igCode(u), "Hand_My-1", "igCode \(u)")
}
for u in ["https://www.instagram.com/share/reel/Hand_My-1/", "https://www.instagram.com/mukno/", ""] { same(Rules.igCode(u), "", "igCode 없음 \(u)") }
var lk = gp
lk.draft = Draft(kind: "reels", title: "t"); lk.url = "https://www.instagram.com/p/Hand_My-1/"; lk.igPosted = nil
check(Rules.igHas(lk), "실패: 링크를 넣은 릴스는 성과를 불러올 수 있어야 해요")
lk.url = ""
check(!Rules.igHas(lk), "실패: 주소가 없으면 성과 단추도 없어야 해요")

// 목록 나눠 보기 (웹 inChan·listAreas·sayPost, 2026-12-28 요청)
func lp(_ id: String, _ ch: String, _ a: String, url: String = "", at: Int? = nil) -> Post {
    var p = post(id); p.media = []; p.draft = nil; p.url = url; p.doneAt = at; p.created = 1
    p.info["채널"] = ch; p.info["분야"] = a; p.info["대상"] = id; p.info["유형"] = "내돈내산"; p.info["마감일"] = ""
    return p
}
let ll = [lp("블1", "블로그", "맛집"), lp("인1", "인스타", "제품"), lp("둘1", "둘다", "다이빙"), lp("끝1", "블로그", "", url: "u", at: 5), lp("끝2", "블로그", "맛집", url: "u", at: 9)]
let ld = Date()
same(Rules.listOfTab(ll, done: false, chan: "인스타", area: "", today: ld).map { $0.id }.sorted(), ["둘1", "인1"], "목록: 둘 다 만들 글은 인스타에도")
same(Rules.listOfTab(ll, done: false, chan: "블로그", area: "맛집", today: ld).map { $0.id }, ["블1"], "목록: 블로그 맛집")
same(Rules.listOfTab(ll, done: true, chan: "", area: "", today: ld).map { $0.id }, ["끝2", "끝1"], "목록: 최근 발행 순")
same(Rules.listAreas(ll, "블로그"), ["맛집", "다이빙", "기타"], "목록: 그 채널 분야만, 순서 고정")
same(Rules.say(ll[1], today: ld, now: 0), "인1, 제품, 인스타, 6단계 중 2단계 \(Rules.STEPS[1]), 사진 0장", "목록: 읽어 주기")

// ---------- 릴스 음성 (웹 voiceSpots·sayOf·voiceKey·voiceTalk·voiceDuck, 2026-12-29) ----------
do {   // 앞의 점검과 이름이 겹치지 않게
var vp = post("voice")
vp.draft = Draft(kind: "reels", title: "t", blocks: [Block(media: 1, text: "하나", sec: 2), Block(media: nil, text: "", sec: nil), Block(media: 1, text: "하나", sec: 3)], cardHead: "저장해 두세요", cardShare: "보내기")
same(Rules.voiceSpots(vp.draft!).map { $0.k }, ["1|하나", "null|", "1|하나", "card|저장해 두세요"], "음성: 장면 표시 글자")
same(Rules.voiceSpots(vp.draft!).map { $0.sec }, [2, 2, 3, 2.8], "음성: 장면 길이")
same(Rules.voiceWho(vp), "", "음성: 처음엔 없음")
vp.voice = VoicePick(who: "f", say: ["첫째", nil, "셋째", ""], of: ["1|하나", "null|", "1|하나", "card|저장해 두세요"])
same(Rules.sayOf(vp), ["첫째", nil, "셋째", ""], "음성: 같은 표시가 둘이면 차례대로")
let vk = Rules.voiceKey(vp, "f"), vm = Rules.voiceKey(vp, "me")
vp.voiceMade = ["f": VoiceMade(key: vk, file: "voice/a.m4a"), "me": VoiceMade(key: vm, file: "voice/b.m4a")]
check(Rules.voiceMade(vp)?.file == "voice/a.m4a", "실패: 바뀐 게 없으면 만든 음성을 그대로 써요")
var vq = vp
vq.voice?.say?[0] = "고침"
check(Rules.voiceMade(vq) == nil && Rules.voiceKey(vq, "me") == vm, "실패: 문장을 고치면 여성 음성은 다시, 녹음은 그대로")
vq = vp
vq.draft!.blocks[0].text = "바뀐 자막"
same(Rules.sayOf(vq), [nil, nil, "첫째", ""], "음성: 달라진 장면만 새로 쓴다")
vq = vp
vq.draft!.blocks[2].sec = 4
check(Rules.voiceMade(vq) == nil && Rules.voiceKey(vq, "me") != vm, "실패: 장면 길이가 바뀌면 녹음도 다시")
// 저장: say 의 null 그대로, 만든 소리는 기기에만 (동기화·백업에 안 감)
same(try? JSONDecoder().decode(Post.self, from: JSONEncoder().encode(vp)), vp, "음성: 저장했다 읽어도 같음")
check(((encoded(vp)["voice"] as? [String: Any])?["say"] as? [Any])?[1] is NSNull, "실패: 아직 안 쓴 문장은 null 로 저장해야 해요")
let vs = RulesJS.raw("syncData", [vp]) ?? ""
check(vs.contains("첫째") && !vs.contains("a.m4a"), "실패: 동기화에는 문장만 가고 소리 파일은 안 가야 해요")
let vb = (try? Backup.make([vp])) ?? Data()
check(String(decoding: vb, as: UTF8.self).contains("첫째") && !String(decoding: vb, as: UTF8.self).contains("a.m4a"), "실패: 백업에도 문장만")
var vOld = vp
vOld.updated -= 1
same((try? Backup.merge(vb, into: [vOld]))?.changed.first?.voiceMade, vp.voiceMade, "음성: 백업을 불러와도 이 기기 소리는 지킨다")
check(Rules.sayLong(String(repeating: "가", count: 21), 2) && !Rules.sayLong(String(repeating: "가 ", count: 20), 2), "실패: 2초 장면은 20자까지")
same(Rules.sayClean("  하나 \n 둘  "), "하나 둘", "음성: 문장 다듬기")
// 말하는 구간: 1~2초와 2.5~3초(0.5초 쉼)는 하나로, 5~6초는 따로. 작은 소리는 키운다
var vx = [Float](repeating: 0, count: 8000 * 8)
for (a, b) in [(1.0, 2.0), (2.5, 3.0), (5.0, 6.0)] { for k in Int(a * 8000)..<Int(b * 8000) { vx[k] = 0.03 * sin(Float(k) * 0.7) } }
let vt = Rules.voiceTalk(vx, rate: 8000)
same(vt.seg.map { $0.map { ($0 * 100).rounded() / 100 } }, [[1, 3], [5, 6]], "음성: 말하는 구간")
check(abs(vt.gain - 7.07) < 0.1, "실패: 작게 녹음된 소리는 키워야 해요 (\(vt.gain))")
same(Rules.voiceTalk([Float](repeating: 0, count: 8000), rate: 8000), Rules.Talk(seg: [], gain: 1), "음성: 조용하면 말 없음")
same([0, 1, 2, 3.05, 3.8, 4.9, 6.05].map { (Rules.duckAt(vt.seg, $0) * 100).rounded() / 100 }, [1, 0.22, 0.22, 0.22, 1, 0.74, 0.22], "음성: 말할 때만 음악이 작아짐")
same(Rules.voiceStart([2, 3, 2], 1, after: 0), 2.12, "음성: 장면 시작 0.12초 뒤")
same(Rules.voiceStart([2, 3, 2], 1, after: 2.5), 2.5, "음성: 앞 문장이 안 끝났으면 밀기")
}

// ---------- 결과 ----------
if fails.isEmpty {
    print("규칙 점검 통과: \(checked)개 확인")
} else {
    for f in fails { print(f) }
    print("실패: 규칙 점검 \(fails.count)건 실패 (\(checked)개 중)")
    exit(1)
}
