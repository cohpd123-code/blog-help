// 서버 작업 흐름: 시작·폴링·마무리·다시 검사·사진 줄여 보내기·로그인·시작(boot)·사진 넣기.
// 화면명세 4·16·20장, 서버명세 2·4·5장, 설계 문서 §5.6, 아이폰안 5-1.
import SwiftUI
import PhotosUI
import UIKit

// ---------- 요청·응답 모양 ----------
private struct SendMedia: Encodable { let name: String; let kind: String; let b64: String?; var sheet: String? = nil; var dur: Double? = nil; var lo: Bool? = nil }   // nil → 키 없음. sheet·dur·lo = 릴스용 영상 장면 모음
private struct DraftReq: Encodable { let info: Info; let media: [SendMedia] }
private struct ReviseReq: Encodable { let info: Info; let draft: Draft; let request: String }
private struct CheckReq: Encodable { let info: Info; let draft: Draft }
private struct GuideReq: Encodable { let text: String }
private struct LoginReq: Encodable { let password: String }
private struct JobStart: Decodable { let job: String }
private struct JobResp<R: Decodable>: Decodable { let status: String?; let msg: String?; let error: String?; let result: R? }
private struct DraftResult: Decodable { let draft: Draft; let warns: [String]?; let first: Draft?; let auto: Int?; let filled: String? }
private struct CheckResult: Decodable { let draft: Draft; let warns: [String]? }
private struct MinApp: Decodable { let ios: Int? }
private struct Me: Decodable { let ok: Bool?; let key: Bool?; let naver: Bool?; let minApp: MinApp?; let sync: MeSync? }

private enum JobOut {
    case run(String)
    case fail(String)
    case guide([String: String])
    case draft(DraftResult)
}

extension Store {
    func infoFor(_ p: Post) -> Info { Rules.infoFor(p, style: styleOf(p), mine: myStyle, insta: myInsta) }

    func wake() {   // 잠든 서버를 미리 깨운다. 결과 무시
        Task { _ = try? await API.get("/api/me", as: Me.self) }
    }

    func pollAll() {   // 초안 작업 + 인스타 올리기 작업 (웹 posts.forEach(poll); igWatch)
        for p in posts where p.job != nil { poll(p.id) }
        for p in posts where p.igJob != nil { igWatch(p.id) }
    }

    /// 앱이 다시 앞으로 올 때: 진행 중 작업 확인 · 서버가 끊겨 있었으면 다시 연결 · 서명 만료·업데이트 확인
    func onActive() {
        purgeOld()
        bgEnd("poll")
        pollAll()
        if serverDown { reconnect() }
        refreshExpire()
        checkUpdate(manual: false)
        igRefresh()   // 하루 한 번 팔로워 수
        if canSync { syncNow() }   // 화면으로 돌아올 때 받기 → 보내기
    }

    // ---------- 시작 ----------
    func boot() {
        guard !booted else { return }
        booted = true
        let r = Disk.loadAll()
        loadFailed = r.failed
        posts = r.posts.filter { $0.trashed == nil }
        bin = r.posts.filter { $0.trashed != nil }.sorted { ($0.trashed ?? 0) > ($1.trashed ?? 0) }
        purgeOld()   // 2일 지난 휴지통 글 지우기 (못 읽은 글이 있으면 사진은 남김 — Disk.removeMedia 규칙)
        for (i, q) in posts.enumerated() {   // 예전에 원본 없이 받은 글 고치기 (같은 사진·영상을 가진 다른 글의 파일)
            if let h = heal(q, among: posts + bin) { posts[i] = h; try? Disk.write(h) }
        }
        if !UserDefaults.standard.bool(forKey: "fieldsV2") {   // 3.5: 예전 판이 접어 둔 세부 칸을 기본(펼침)으로 (한 번만)
            var ok = true
            for id in Rules.openFieldsDefault(&posts) {
                if let p = post(id) { do { try Disk.write(p) } catch { ok = false } }
            }
            if ok { UserDefaults.standard.set(true, forKey: "fieldsV2") }
        }
        oldBlurs()
        sweepVoice()   // 안 쓰는 릴스 음성 파일 정리
        syncBoot()   // 동기화 로그인 표 읽기 (네트워크 안 씀)
        #if DEBUG
        if shot() { return }
        #endif
        let s = self
        Notify.onOpen = { id in s.openFromNotice(id) }
        if let id = Notify.pending { Notify.pending = nil; openFromNotice(id) }
        startNetWatch()
        refreshExpire()
        checkUpdate(manual: false)
        scheduleDue()
        Task { await self.checkMe() }
    }

    #if DEBUG
    private func shotVoice(_ id: String, _ mode: String) {
        guard let d = post(id)?.draft else { return }
        let spots = Rules.voiceSpots(d)
        edit(id) { q in
            if mode == "me" { q.voice = VoicePick(who: "me"); return }   // 아직 문장이 없는 내 목소리
            q.voice = VoicePick(who: mode == "rec" || mode == "live" ? "me" : "f", say: spots.map { Rules.sayClean($0.t.isEmpty ? "여기 정말 좋았어요" : $0.t) }, of: spots.map { $0.k })
        }
        if mode == "f" || mode == "me" { Task { try? await Task.sleep(nanoseconds: 800_000_000); self.voiceFocus += 1 } }
        if mode == "rec" || mode == "live" { voiceRecOpen() }
        guard mode == "mix", let p = post(id) else { return }
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        Task {   // 견본 소리: 첫 장면과 셋째 장면에서만 1초씩 작게 '삐' → 그때만 음악이 작아지고 삐 소리는 커져야 한다
            var note = "", at: [Double] = []
            let rate = 48000.0, secs = spots.map { $0.sec }, total = secs.reduce(0, +)
            var x = [Float](repeating: 0, count: Int(total * rate))
            let w = Float(2 * Double.pi * 1000 / rate)
            for i in [0, 2] where i < secs.count {
                let a = Rules.voiceStart(secs, i, after: 0)
                at.append(a)
                for k in 0..<Int(rate) where Int(a * rate) + k < x.count { x[Int(a * rate) + k] = 0.03 * sin(Float(k) * w) }
            }
            do {
                let tmp = Disk.tempURL("shot.m4a")
                try VoiceSound.write(x, rate: rate, to: tmp)
                try self.voiceKeep(id, "f", tmp, key: Rules.voiceKey(p, "f"))
                self.edit(id) { $0.music = "beat" }
                note += "삐 시작 \(at) / 전체 \(total)초\n"
                if let u = self.post(id).flatMap({ self.voiceURL($0) }) { let t = try await Task.detached(operation: { try VoiceSound.loud(u) }).value; note += "말하는 구간 \(t.seg)\n" }
                let ph = await VoiceSound.phone(self.post(id)?.voice?.say ?? [], secs: secs, who: "f")
                note += "아이폰 음성 \(VoiceSound.korean("f")?.name ?? "없음") → \(ph == nil ? "못 만듦" : "만듦")\n"
                if let u = ph?.url { try? FileManager.default.copyItem(at: u, to: docs.appendingPathComponent("phone.m4a")) }
                self.igUser = "mukno_test"
                self.shipOpen = true
                self.igReview()
                for _ in 0..<300 where !self.igReviewOpen { try await Task.sleep(nanoseconds: 500_000_000) }
                if let v = self.igVideo { try FileManager.default.copyItem(at: v, to: docs.appendingPathComponent("voice.mp4")); note += "영상 만듦\n" }
                else { note += "영상 못 만듦: \(self.stepFail["ig"] ?? "시간 넘음")\n" }
            } catch { note += "오류 \(self.reelMsg(error)) \(error)\n" }
            try? note.write(to: docs.appendingPathComponent("voice.txt"), atomically: true, encoding: .utf8)
        }
    }

    /// 릴스 새 화면(V03) 견본: 장면마다 720×1280 그림을 Documents/endcard_N.png 로 (ios-shots 가 꺼냄). 열린 글의 초안도 견본으로 바꿔 초안 화면에서 보이게 (저장하지 않음).
    /// 0 흑백 '잠깐' · 1 액자(메뉴판) · 2 한 장 정리 4줄 · 3 첫 장면 + 가격 스티커 · 4 순서 번호 + 예고 · 5 보내기 권유로 바뀐 카드 · 6 줄 없는 카드 · 7 장면이 바뀌는 순간 · 8 큰 '잠깐!' 글자
    private func shotReel(_ id: String) {
        guard let at = posts.firstIndex(where: { $0.id == id }), var d = posts[at].draft else { return }
        let fmt = UIGraphicsImageRendererFormat()
        fmt.scale = 1
        let dish: UIImage = UIGraphicsImageRenderer(size: CGSize(width: 900, height: 1200), format: fmt).image { c in   // 세로 사진: 상 위의 접시
            UIColor(red: 0.45, green: 0.30, blue: 0.20, alpha: 1).setFill()
            c.fill(CGRect(x: 0, y: 0, width: 900, height: 1200))
            UIColor(white: 0.95, alpha: 1).setFill()
            UIBezierPath(ovalIn: CGRect(x: 120, y: 330, width: 660, height: 660)).fill()
            let cols: [UIColor] = [.systemRed, .systemOrange, .systemGreen, .systemYellow]
            for k in 0..<12 {
                cols[k % 4].setFill()
                UIBezierPath(ovalIn: CGRect(x: 230 + (k % 4) * 115, y: 450 + (k / 4) * 140, width: 105, height: 105)).fill()
            }
        }
        let menu: UIImage = UIGraphicsImageRenderer(size: CGSize(width: 1200, height: 900), format: fmt).image { c in   // 가로 사진: 메뉴판
            UIColor(red: 0.98, green: 0.95, blue: 0.86, alpha: 1).setFill()
            c.fill(CGRect(x: 0, y: 0, width: 1200, height: 900))
            for (k, x) in ["차림표", "물닭갈비  9,000원", "우동사리  3,000원", "볶음밥  3,000원"].enumerated() {
                NSAttributedString(string: x, attributes: [.font: UIFont.systemFont(ofSize: 90, weight: .bold), .foregroundColor: UIColor.black]).draw(at: CGPoint(x: 120, y: 90 + k * 190))
            }
        }
        for (name, img) in [("shot_dish", dish), ("shot_menu", menu)] { try? img.jpegData(compressionQuality: 0.9)?.write(to: Disk.url("media/\(name).jpg"), options: .atomic) }
        posts[at].media = [MediaItem(id: "s1", name: "dish.jpg", kind: "사진", t: "2026:12:30 12:00:00", file: "media/shot_dish.jpg", thumb: nil),
                           MediaItem(id: "s2", name: "menu.jpg", kind: "사진", t: "2026:12:30 12:01:00", file: "media/shot_menu.jpg", thumb: nil)]
        d.media = [DraftMedia(file: "s1", kind: "사진"), DraftMedia(file: "s2", kind: "사진")]
        d.ad = "광고"
        d.blocks = [
            Block(media: 1, text: "태백에만 있는 물닭갈비", sec: 2, hi: "물닭갈비"),
            Block(media: 1, text: "국물이 자작한 닭갈비", sec: 2.4, hi: "국물"),
            Block(media: 1, text: "채소부터 듬뿍", sec: 2.4, hi: "듬뿍", step: "채소"),
            Block(media: 2, text: "사리 추가 각 3,000원", sec: 2.4, whole: true, hi: "3,000원", step: "사리"),
            Block(media: 1, text: "잠깐! 볶음밥 남았어요", sec: 2, hi: "볶음밥", stop: true),
            Block(media: 1, text: "마무리는 볶음밥", sec: 2.4)]
        d.pin = "태백 황지동"
        d.badge = ["1인분", "9,000원"]
        d.tease = "끝에 가격표 한 장 정리!"
        d.cardName = "태백 견본닭갈비"; d.cardFoot = "2026년 12월 방문 기준 · @mukno_test"; d.cardSec = 4.5; d.cardRead = "공기밥 1,000원"
        d.cardHead = "태백 가기 전에 저장"; d.cardShare = "같이 갈 사람에게 보내기"
        d.card = [["가격", "물닭갈비 9,000원"], ["사리", "우동·라면·쫄면 각 3,000원, 볶음밥 3,000원"], ["주차", "가게 앞 5대"], ["휴무", "매주 화요일"]]
        posts[at].draft = d
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        var bare = d
        bare.card = []
        let shots: [(d: Draft, i: Int, t: Double)] = [(d, 4, 1.5), (d, 3, 0.6), (d, 6, 1.5), (d, 0, 1), (d, 2, 1), (d, 6, 3.5), (bare, 6, 1.5), (d, 1, 0.03), (d, 4, 0.4)]
        for (k, x) in shots.enumerated() {
            let b: Block? = x.i < x.d.blocks.count ? x.d.blocks[x.i] : nil
            let src: CGImage? = (b?.media == 2 ? menu : dish).cgImage
            let sec: Double = b.map { Reel.secOf($0) } ?? Rules.cardSec(x.d)
            try? Reel.frameImage(x.d, scene: x.i, src: src, isVideo: false, t: x.t, sec: sec, width: 720).pngData()?.write(to: docs.appendingPathComponent("endcard_\(k).png"))
        }
    }

    /// 자동 촬영 전용 (GitHub Actions 의 ios-shots.yml 이 가상 아이폰에 환경 변수로 넘김, Debug 빌드에만 있음).
    /// SHOT_BACKUP=견본 백업 경로, SHOT_OPEN=열 글 id, SHOT_TAB=info|draft, SHOT_PIECE=조각 번호, SHOT_SET=세부 칸 펼침, SHOT_MUSIC=배경 음악 id,
    /// SHOT_VOICE=f 음성 고른 카드 · me 문장 없는 내 목소리 · rec 녹음 창 · live 녹음 중 모습 · mix 견본 소리로 영상을 만들어 확인 창까지 (Documents/voice.mp4·phone.m4a·voice.txt), SHOT_IGSETUP=인스타 연결 창, SHOT_IGJOB=인스타 올리는 중으로 보일 글 id, SHOT_PAN=릴스 훑기 견본, SHOT_ENDCARD=릴스 새 화면 견본 그림 9장(shotReel). 서버에는 묻지 않는다.
    private func shot() -> Bool {
        let env = ProcessInfo.processInfo.environment
        guard env["SHOT"] != nil else { return false }
        coachOff = env["SHOT_COACH"] == nil
        dark = env["SHOT_DARK"] != nil   // 다크모드는 앱 안 설정이라 촬영도 환경값으로
        if let f = env["SHOT_BACKUP"] { restore(URL(fileURLWithPath: f)) }
        toast = nil
        if let id = env["SHOT_OPEN"] { open(id) }
        if let id = curID {   // 8.5 묶음 견본 (열린 글에만, 촬영용 시뮬레이터 데이터라 저장돼도 됨)
            let now = nowMs
            if env["SHOT_IGSTATS"] != nil {   // 직접 올리고 링크만 넣은 릴스: 올리기 창 [인스타 성과 불러오기] + 불러온 성과 (SHOT_PUBLISHED·SHOT_ATTACH·SHOT_SHIP 와 함께)
                igUser = "mukno_test"
                edit(id) { q in q.stats = Stats(); q.stats?.views = 1520; q.stats?.reach = 1210; q.stats?.saved = 38; q.stats?.shares = 12; q.stats?.watch = 8.4; q.stats?.at = now }
            }
            if let a = env["SHOT_ATTACH"] {   // 가이드 필수 첨부 칸 + 첫 항목만 체크 (올리기 창 B-04)
                edit(id) { q in q.info["필수첨부"] = a; q.attached = Array(Rules.attachList(q.info).prefix(1)) }
            }
            if let d = env["SHOT_PUBLISHED"] {   // N일 전에 발행한 글로 (8 이상이면 '조회수 적기' 배지·안내, 올리기 창 조회수 칸)
                edit(id) { q in
                    if q.url.isEmpty { q.url = Rules.isReels(q) ? "https://www.instagram.com/reel/SHOTsample/" : "https://blog.naver.com/sample/223000000000" }
                    q.doneAt = now - (Int(d) ?? 8) * 86_400_000
                }
            }
            if env["SHOT_HOOKS"] != nil {   // 첫 장면 훅 후보 (R-01)
                edit(id) { q in q.draft?.hooks = ["웨이팅 40분, 그래도 또 와요", "판교에서 파스타 1등", "면 익힘 하나로 끝"] }
                Task { try? await Task.sleep(nanoseconds: 800_000_000); self.hookFocus += 1 }   // 훅 카드까지 내려야 05 와 다른 화면
            }
            if env["SHOT_ENDCARD"] != nil { shotReel(id) }
            if env["SHOT_VMETA"] != nil {   // 네이버 영상 창 칸 채우기: 첫 사진을 영상으로 바꾼 견본을 둘째 조각(사진 01 + 문단)에서
                edit(id) { q in
                    if var d = q.draft, !d.media.isEmpty { d.media[0].kind = "영상"; d.hashtags = d.hashtags + ["#판교맛집!"]; q.draft = d }
                    q.piece = 1
                }
                shipOpen = true
                pieceOpen = true
            }
            if env["SHOT_FEEL"] != nil {   // 질문 답·느낀 점 바뀜 안내 (초안이 본 답을 다르게)
                edit(id) { $0.draftFeel = "초안 뒤에 바꾸기 전 답" }
            }
            if let m = env["SHOT_MUSIC"] {   // 릴스 배경 음악 카드: 그 곡을 고른 상태로 그 카드까지 스크롤 (소리는 안 냄)
                edit(id) { $0.music = m }
                Task { try? await Task.sleep(nanoseconds: 800_000_000); self.musicFocus += 1 }
            }
        }
        if let v = env["SHOT_VOICE"], let id = curID { shotVoice(id, v) }
        if env["SHOT_TAB"] == "info" { tab = .info }
        if env["SHOT_SHIP"] != nil { ship() }
        if env["SHOT_SHIP"] != nil, env["SHOT_ATTACH"] != nil {   // 필수 첨부 단계까지 내려야 06 과 다른 화면
            Task { try? await Task.sleep(nanoseconds: 1_200_000_000); self.shipFocus += 1 }
        }
        if let k = env["SHOT_PIECE"], let id = curID {   // 올리기 창 [한 조각씩 붙이기] 화면, 값 = 조각 번호(0부터)
            edit(id) { $0.piece = Int(k) ?? 0 }
            shipOpen = true
            pieceOpen = true
        }
        if env["SHOT_SET"] != nil, curID != nil {   // 정보 탭 '올릴 곳·글 종류·세부 칸' 펼치고 그리로 스크롤 (화면이 뜬 뒤라야 스크롤됨)
            Task { try? await Task.sleep(nanoseconds: 800_000_000); self.openSet() }
        }   // 정보 탭 '올릴 곳·글 종류·세부 칸' 펼침
        if env["SHOT_UPDATE"] != nil {   // 업데이트 카드 견본
            update = AppUpdate(build: 99, name: "3.5", notes: ["글을 지워도 8초 안에 되돌릴 수 있어요", "초안이 다 되면 알림으로 알려 드려요", "서버 연결 안내를 쉽게 바꿨어요"])
        }
        if env["SHOT_EXPIRE"] != nil { expireDays = 2 }   // 서명 만료 카드 견본
        if env["SHOT_OLD"] != nil { minIOS = AppInfo.build + 1 }   // F-02 '앱을 업데이트해 주세요' 카드 견본
        if env["SHOT_MONTH"] != nil { monthOpen = String(Rules.kst(nowMs).prefix(7)) }   // 성과 보기 창
        if env["SHOT_RULES"] != nil {   // 3.7 rules.js 가 앱에 들어가 켜졌는지 (안 켜지면 이유가 보이게)
            show(RulesJS.ready ? "규칙 엔진 준비됨 · 웹과 같은 rules.js 로 내보내요" : "규칙 엔진 꺼짐 — \(RulesJS.lastError) · 예전 규칙으로 내보내요", 600_000)
        }
        if let v = env["SHOT_LDEMO"] {   // 목록 나눠 보기 견본 (저장하지 않음): 'done|채널|분야' 또는 '|채널|분야'
            let names: [(String, String, String, String)] = [("견본 OO초밥", "맛집", "인스타", "내돈내산"), ("견본 OO초밥 위례 본점", "맛집", "블로그", "내돈내산"), ("견본 OO카페", "카페·디저트", "블로그", "체험단"),
                ("견본 스노쿨링", "다이빙", "인스타", "내돈내산"), ("견본 OO키즈카페", "아이랑 갈 곳", "블로그", "내돈내산"), ("견본 유아 식판", "육아템", "둘다", "제품리뷰")]
            let ph: [MediaItem] = posts.first { !$0.media.isEmpty }?.media ?? []
            for i in 0..<30 {
                let x = names[i % names.count]
                var p = Post(id: "ldemo\(i)", created: nowMs - (i + 1) * 5 * 86_400_000, updated: nowMs, media: ph)
                p.info["대상"] = x.0; p.info["분야"] = x.1; p.info["채널"] = x.2; p.info["유형"] = x.3
                if x.3 == "체험단" { p.info["플랫폼"] = "리뷰노트" }
                if i >= 6 { p.url = "https://example.com/\(i)"; p.doneAt = p.created; if i % 2 == 0 { p.stats = Stats(); p.stats?.views = 300 + i * 41 } }
                else if i == 2 { p.info["마감일"] = Rules.kst(nowMs + 2 * 86_400_000) }
                posts.append(p)
            }
            let a = v.components(separatedBy: "|")
            showList(done: a[0] == "done", chan: a.count > 1 ? a[1] : "", area: a.count > 2 ? a[2] : "")
            if env["SHOT_LJUMP"] != nil {   // 글을 열어 발행하고 돌아오면 발행 완료 탭의 맨 위에 보이는지
                open("ldemo4")
                Task { @MainActor in
                    try? await Task.sleep(nanoseconds: 1_500_000_000)
                    if let i = self.posts.firstIndex(where: { $0.id == "ldemo4" }) { self.posts[i].url = "https://example.com/new"; self.posts[i].doneAt = self.nowMs }
                    self.back()
                }
            }
        }
        if env["SHOT_IGSETUP"] != nil { igSetupOpen = true }   // 인스타 연결 안내 창
        if env["SHOT_BIN"] != nil {   // 휴지통 견본: 마지막 글 2개를 휴지통으로 (펼침은 BinSection, 띠는 숨김)
            toBin(posts.suffix(2).map { $0.id })
            binTask?.cancel()
            binned = []
        }
        if let id = env["SHOT_IGJOB"], let i = posts.firstIndex(where: { $0.id == id }) {   // 목록 카드 '인스타에 올리는 중…' (저장하지 않음, igWatch 는 촬영 땐 안 돎)
            posts[i].igJob = IgJob(id: "shot", at: nowMs)
        }
        if env["SHOT_PAN"] != nil, let id = curID, let i = posts.firstIndex(where: { $0.id == id }) {
            // 릴스 훑기 견본 (릴스첫게시_점검보고_V01): 가로 16:9 사진 하나를 첫 장면과 둘째 장면(같은 사진 두 번)에 쓰고
            // 1.5초 뒤 재생 → 둘째 장면이 꽉 채워 훑는 중에 찍힌다. 저장하지 않음 (견본 백업의 사진은 비어 있음)
            let rel = "media/shot_pan.jpg"
            let fmt = UIGraphicsImageRendererFormat()
            fmt.scale = 1
            let img = UIGraphicsImageRenderer(size: CGSize(width: 1600, height: 900), format: fmt).image { c in
                let cols: [UIColor] = [.systemOrange, .systemYellow, .systemGreen, .systemTeal, .systemBlue, .systemPurple, .systemPink, .systemRed]
                for (j, col) in cols.enumerated() {
                    col.setFill()
                    c.fill(CGRect(x: CGFloat(j) * 200, y: 0, width: 200, height: 900))
                }
                for (j, t) in ["← 왼쪽", "가운데", "오른쪽 →"].enumerated() {
                    NSAttributedString(string: t, attributes: [.font: UIFont.systemFont(ofSize: 90, weight: .black), .foregroundColor: UIColor.white])
                        .draw(at: CGPoint(x: 60 + CGFloat(j) * 520, y: 400))
                }
            }
            try? img.jpegData(compressionQuality: 0.9)?.write(to: Disk.url(rel), options: .atomic)
            posts[i].media = [MediaItem(id: "m1", name: "IMG_m1.jpg", kind: "사진", t: "2026:12:18 12:00:00", file: rel, thumb: nil)]
            if (posts[i].draft?.blocks.count ?? 0) > 1 {
                posts[i].draft?.blocks[1].media = 1
            }
            Task { try? await Task.sleep(nanoseconds: 1_500_000_000); self.reelPlay() }
            // 같은 가로 사진의 처음(전체)과 끝(다가간 뒤)을 미리보기처럼 작게 읽은 그림으로 → Documents/pan_0·1.png
            if let d = posts[i].draft, d.blocks.count > 1, let item = posts[i].media.first {
                let small = UIGraphicsImageRenderer(size: CGSize(width: 400, height: 225), format: fmt).image { _ in img.draw(in: CGRect(x: 0, y: 0, width: 400, height: 225)) }
                let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
                Task {
                    let big = await Reel.fullOf(item, small.cgImage)
                    for (k, t) in [0.1, 2.3].enumerated() {
                        let out = UIGraphicsImageRenderer(size: CGSize(width: 720, height: 1280), format: fmt).image { _ in
                            Reel.draw(d, scene: 1, src: small.cgImage, isVideo: false, t: t, sec: 2.4, big: big)
                        }
                        try? out.pngData()?.write(to: docs.appendingPathComponent("pan_\(k).png"))
                    }
                }
            }
        }
        if env["SHOT_AIM"] != nil, let id = curID, let i = posts.firstIndex(where: { $0.id == id }) {
            // 주인공 따라가기 견본 (2026-12-20, 웹 s12 와 같은 그림): 가로 16:9 물속에 검은 사람이 왼쪽 25% → 첫 장면에서 가운데로 와야 함. 저장하지 않음
            let rel = "media/shot_aim.jpg"
            let fmt = UIGraphicsImageRendererFormat()
            fmt.scale = 1
            let img = UIGraphicsImageRenderer(size: CGSize(width: 960, height: 540), format: fmt).image { c in
                for y in 0..<540 {
                    UIColor(red: 20 / 255, green: CGFloat(110 + y * 40 / 540) / 255, blue: CGFloat(170 - y * 40 / 540) / 255, alpha: 1).setFill()
                    c.fill(CGRect(x: 0, y: y, width: 960, height: 1))
                }
                UIColor(red: 0.5, green: 0.48, blue: 0.35, alpha: 1).setFill()
                c.fill(CGRect(x: 0, y: 378, width: 960, height: 162))
                UIColor(red: 12 / 255, green: 14 / 255, blue: 20 / 255, alpha: 1).setFill()
                UIBezierPath(ovalIn: CGRect(x: 180, y: 216, width: 120, height: 38)).fill()
                let fin = UIBezierPath(); fin.move(to: CGPoint(x: 180, y: 232)); fin.addLine(to: CGPoint(x: 130, y: 211)); fin.addLine(to: CGPoint(x: 130, y: 259)); fin.close(); fin.fill()
            }
            try? img.jpegData(compressionQuality: 0.9)?.write(to: Disk.url(rel), options: .atomic)
            posts[i].media = [MediaItem(id: "m1", name: "IMG_m1.jpg", kind: "사진", t: "2026:12:18 12:00:00", file: rel, thumb: nil)]
            if (posts[i].draft?.blocks.count ?? 0) > 0 { posts[i].draft?.blocks[0].media = 1 }
        }
        if env["SHOT_MYSTYLE"] != nil {   // 내 말투 배우기 창 (견본 말투, 저장하지 않음)
            myStyle = "~더라구요 / ~답니다 / 'ㅎㅎ'"
            myStyleOpen = true
        }
        shotSync(env)   // 로그인·가입·승인 대기·내 계정·동기화 줄·다른 기기 사진 (Store+Sync.swift)
        if env["SHOT_LIST"] != nil { open(nil) }   // 글에 견본 값을 넣은 뒤 목록으로 (목록 카드·리듬 보드 촬영)
        return true
    }
    #endif

    /// /api/me: 로그인 확인 + 서버 깨우기. quiet 면 '깨우는 중'·'연결 못함' 토스트를 띄우지 않는다
    /// (목록 카드가 '연결하는 중…'·'서버에 연결하지 못했어요'를 이미 보여 줄 때 같은 말이 겹치지 않게)
    func checkMe(quiet: Bool = false) async {
        let slow = Task {
            // 8초: 깨어 있는 서버도 폰 통신 + 로그인 확인이면 2~3초라 예전 2.5초는 헛안내 (2026-12-22, 웹·안드로이드와 같게)
            try? await Task.sleep(nanoseconds: 8_000_000_000)
            if !Task.isCancelled && !quiet { self.show("서버를 깨우는 중이에요. 오래 안 쓰면 처음엔 1분쯤 걸려요", 60000) }
        }
        do {
            let me = try await API.get("/api/me", as: Me.self)
            slow.cancel()
            serverDown = false
            naverFill = me.naver == true
            minIOS = me.minApp?.ios   // F-02: 앱 빌드가 이보다 낮으면 목록 맨 위 카드 (ai 칸은 안드로이드처럼 쓰지 않음)
            if tooOld && AppInfo.sideloaded { checkUpdate(manual: false) }
            igRefresh()
            setConf(SupaConf.valid(me.sync?.url, me.sync?.key))   // 없으면 동기화·회원 기능이 숨는다
            Task { await self.syncStart() }
            if me.key != true {
                show("서버에 제미나이 키가 없어요. 배포 안내 3단계를 확인해 주세요", 8000)
            } else if toast?.text.hasPrefix("서버를") == true {
                toast = nil
            }
            pollAll()
            flushReports()
        } catch {
            slow.cancel()
            if toast?.text.hasPrefix("서버를") == true { toast = nil }   // '깨우는 중' 안내가 실패 뒤에 남지 않게
            serverDown = (error as? API.Fail)?.status != 401
            if let f = error as? API.Fail, f.status == 401 {
                needLogin = true
                take401(f)
            } else if curID != nil && !quiet {   // 목록에는 맨 위 안내 카드가 같은 말을 하므로 글 화면에서만 (중복·겹침 방지)
                show("서버에 연결하지 못했어요. 인터넷과 목록 오른쪽 위 ⋯ 메뉴의 [서버 주소]를 확인해 주세요", 8000)
            }
        }
    }

    func login(_ pw: String) {   // 비밀번호는 저장·출력하지 않는다
        loginError = ""
        Task {
            do {
                _ = try await API.post("/api/login", LoginReq(password: pw), as: Me.self)
                self.needLogin = false
                self.pollAll()
            } catch {
                self.loginError = (error as? API.Fail)?.message ?? "인터넷이 끊겼어요. 연결을 확인하고 다시 눌러 주세요."
            }
        }
    }

    // ---------- 동작 (작업 중이면 막음) ----------
    func draft() {
        coachNext("draft")
        if busy() { show("지금 작업이 끝난 뒤 눌러 주세요"); return }
        guard let id = curID, !preparing.contains(id) else { return }
        askNotify()   // 처음 한 번만 알림 권한을 묻는다
        Task { await self.makeDraft(id) }
    }

    func redraft() {   // 다시 쓰기 전 초안은 finish 에서 prevDraft 로 남는다
        if busy() { show("지금 작업이 끝난 뒤 눌러 주세요"); return }
        guard let id = curID, !preparing.contains(id) else { return }
        Task { await self.makeDraft(id) }
    }

    func ask(_ q: String) {
        if busy() { show("지금 작업이 끝난 뒤 눌러 주세요"); return }
        let t = Rules.jsTrim(q)
        guard !t.isEmpty, let p = cur, let d = p.draft else { return }
        learnStyle(p, t)
        askText = ""
        let id = p.id
        let body = ReviseReq(info: infoFor(p), draft: d, request: t)
        Task { await self.startJob(id, "revise", "/api/revise", body) }
    }

    /// [바뀐 내용 반영하기] (웹 feelFix): 바뀐 줄만 알려 그 사실이 들어간 곳만 고치게 한다. 말투 배우기는 안 함
    func feelFix() {
        if busy() { show("지금 작업이 끝난 뒤 눌러 주세요"); return }
        guard let p = cur, let d = p.draft else { return }
        func lines(_ t: String?) -> [String] { (t ?? "").components(separatedBy: "\n").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty } }
        let was = lines(p.draftFeel), now = lines(Rules.feeling(p))
        let add = now.filter { !was.contains($0) }, gone = was.filter { !now.contains($0) }
        func say(_ k: String, _ xs: [String]) -> String { xs.isEmpty ? "" : "\n[\(k)]\n" + xs.joined(separator: "\n") }
        let req = "작성자가 질문 답·느낀 점을 바꿨어. 바뀐 사실이 들어가야 할 \(d.isReels ? "장면 자막·캡션" : "문단")만 고치고 나머지는 그대로 둬. "
            + "예전 내용은 이제 맞지 않으니 글에서 지금 내용으로 바꾸거나 빼 줘." + say("지금 내용", add) + say("예전 내용", gone)
        let id = p.id
        Task { await self.startJob(id, "revise", "/api/revise", ReviseReq(info: infoFor(p), draft: d, request: req)) }
    }

    func guide(_ text: String) {
        if busy() { show("지금 작업이 끝난 뒤 눌러 주세요"); return }
        guard let id = curID else { return }
        guard Rules.jsTrim(text).utf16.count >= 10 else { show("가이드 글을 먼저 복사해 주세요", 4000); return }
        Task { await self.startJob(id, "guide", "/api/guide", GuideReq(text: text)) }   // 보내는 건 trim 전 원문
    }

    // ---------- 작업 시작·폴링 ----------
    func startJob<B: Encodable>(_ id: String, _ kind: String, _ path: String, _ body: B) async {
        let enc = JSONEncoder()
        enc.outputFormatting = .withoutEscapingSlashes
        await startData(id, kind, path, (try? enc.encode(body)) ?? Data())
    }

    /// 인코딩한 본문으로 작업 시작. 실패하면 같은 본문으로 [다시 시도]할 수 있게 again 에 남긴다
    func startData(_ id: String, _ kind: String, _ path: String, _ data: Data) async {
        again[id] = nil
        edit(id) { $0.error = "" }
        do {
            let r = try await API.postData(path, data, as: JobStart.self)
            let info = ((try? JSONSerialization.jsonObject(with: data)) as? [String: Any])?["info"] as? [String: Any]
            let job = Job(id: r.job, kind: kind, at: nowMs, msg: "", feel: info?["한줄평"] as? String)
            edit(id) { $0.job = job }
            reqs[id] = (path: path, body: data, tried: false)
        } catch {
            let m = failMsg(error)
            again[id] = { await self.startData(id, kind, path, data) }
            edit(id) { $0.error = m }
        }
        poll(id)
    }

    func poll(_ id: String) {   // 글마다 하나만
        guard post(id)?.job != nil, !polling.contains(id) else { return }
        polling.insert(id)
        Task {
            await self.pollLoop(id)
            self.polling.remove(id)
            if !self.posts.contains(where: { $0.job != nil }) { self.bgEnd("poll") }   // 뒤에서 기다리던 작업이 다 끝남
        }
    }

    private func pollLoop(_ id: String) async {
        while post(id)?.job != nil {
            try? await Task.sleep(nanoseconds: 1_500_000_000)
            guard let job = post(id)?.job else { return }
            var out: JobOut
            do {
                out = try await fetchJob(job)
            } catch {
                let f = error as? API.Fail
                let status = f?.status ?? 0
                if status == 401 { if !shooting { needLogin = true }; return }   // 로그인 뒤 다시 poll
                if status == 200 {   // 응답은 왔는데 모양이 다름 → 15분 기다리지 않고 바로 알림 (웹과 같음)
                    out = .fail(f?.message ?? API.statusMessage(200))
                } else if status == 404, let rq = reqs[id], !rq.tried {   // 서버가 다시 켜져 작업이 사라짐 → 한 번만 다시 요청
                    reqs[id] = (path: rq.path, body: rq.body, tried: true)
                    do {
                        let r = try await API.postData(rq.path, rq.body, as: JobStart.self)
                        edit(id) { q in
                            q.job?.id = r.job
                            q.job?.msg = "서버가 다시 켜져서 처음부터 다시 요청했어요"
                        }
                        continue
                    } catch {
                        out = .fail(failMsg(error))
                    }
                } else if status == 404 || nowMs - job.at > 15 * 60_000 {
                    out = .fail(f?.message ?? "인터넷이 끊겼어요. 연결을 확인하고 다시 눌러 주세요.")
                } else {
                    continue   // 잠깐 끊김·서버 깨는 중 → 계속 기다림
                }
            }
            if case .run(let m) = out {
                if m != job.msg { edit(id) { $0.job?.msg = m } }
                continue
            }
            let last = reqs[id]
            reqs[id] = nil
            switch out {
            case .fail(let e):
                if let rq = last { again[id] = { await self.startData(id, job.kind, rq.path, rq.body) } }
                edit(id) { q in q.job = nil; q.error = e }
            case .guide(let r):
                var n = 0
                edit(id) { q in q.job = nil; n = Rules.applyGuide(&q, r) }
                show(n > 0 ? "가이드에서 \(n)칸을 채웠어요" : "새로 채울 칸이 없었어요", 4000)
            case .draft(let r):
                finish(id, job, r)
            case .run:
                break
            }
        }
    }

    private func fetchJob(_ job: Job) async throws -> JobOut {
        let path = "/api/job/" + job.id
        let bad = API.statusMessage(200)
        if job.kind == "guide" {   // 결과는 16개 문자열 키 (Info 가 문자열만 골라 읽음)
            let r = try await API.get(path, as: JobResp<Info>.self)
            if r.status == "run" { return .run(r.msg ?? "") }
            if r.status == "error" { return .fail((r.error ?? "").isEmpty ? bad : r.error ?? bad) }
            guard let g = r.result else { return .fail(bad) }
            return .guide(g.s)
        }
        let r = try await API.get(path, as: JobResp<DraftResult>.self)
        if r.status == "run" { return .run(r.msg ?? "") }
        if r.status == "error" { return .fail((r.error ?? "").isEmpty ? bad : r.error ?? bad) }
        guard let d = r.result else { return .fail(bad) }
        return .draft(d)
    }

    // 화면명세 4장 finish (초안·고치기)
    private func finish(_ id: String, _ job: Job, _ res: DraftResult) {
        let made = Rules.madeNow()
        let filled: String? = (res.filled ?? "").isEmpty ? nil : res.filled   // 주소 칸이 비어 서버가 네이버에서 찾아 넣은 주소
        edit(id) { p in
            if let a = filled, Rules.jsTrim(p.info["지도"] ?? "").isEmpty { p.info["지도"] = a }
            if let f = res.first {
                var x = f
                x.made = made
                x.revision = 0
                p.prevDraft = x
            } else {
                p.prevDraft = p.draft
            }
            p.undone = false
            var d = res.draft
            d.made = made
            d.revision = job.kind == "revise" ? (p.draft?.revision ?? 0) + 1 : 0
            d.auto = res.auto ?? 0
            p.draft = d
            p.warns = res.warns ?? []
            p.copied = false; p.copiedText = false; p.savedPhotos = false; p.titleCopied = false
            p.dirty = false
            if job.kind == "draft" {
                p.mediaChanged = false
                if p.voice != nil { p.voice = VoicePick(who: p.voice?.who, say: [], of: []) }   // 새 초안에 예전 문장(바뀌기 전 가격 등)·예전 녹음을 쓰지 않게
                p.voiceMade = nil
            }
            if let f = job.feel { p.draftFeel = f }   // 이 초안이 본 질문 답·느낀 점 (바뀌면 초안 위 안내)
        }
        sel = nil
        if job.kind == "draft" && curID == id { tab = .draft }
        UINotificationFeedbackGenerator().notificationOccurred(.success)
        if job.kind == "draft" && UIApplication.shared.applicationState != .active, let p = post(id) {   // 다른 앱을 보는 중이면 폰 알림
            Notify.now("draft-\(id)", title: "초안이 다 됐어요", body: "「\(nameOf(p))」 · 눌러서 확인해 보세요", post: id)
        }
        let auto = res.auto ?? 0
        show((job.kind == "revise" ? "고쳤어요 · 마음에 안 들면 되돌리기"
             : auto > 0 ? "초안이 나왔어요 · 고칠 것 \(auto)건은 자동으로 고쳤어요 (처음 초안은 되돌리기)" : "초안이 나왔어요")
             + (filled.map { " · 주소는 네이버에서 찾아 넣었어요 (\($0)) — 다르면 정보 칸에서 고쳐 주세요" } ?? ""),
             filled == nil ? 5000 : 8000)
    }

    // 다시 검사 (AI 안 씀). 응답 초안에 보낸 made·revision 을 붙이고 auto 는 버림
    @discardableResult
    func recheck(_ id: String, with draft: Draft? = nil) async -> Bool {
        guard let p = post(id), let d = draft ?? p.draft else { return false }
        do {
            let r = try await API.post("/api/check", CheckReq(info: infoFor(p), draft: d), as: CheckResult.self)
            edit(id) { q in
                var nd = r.draft
                nd.made = d.made
                nd.revision = d.revision
                nd.auto = 0
                q.draft = nd
                // 점검을 못 했다·예비 AI 로 썼다는 안내는 AI 로 고칠 때까지 남긴다 (웹 recheck)
                let keep: [String] = q.warns.filter { $0.hasPrefix("AI 한도나 시간이") || $0.hasPrefix("지금 글 잘 쓰는") }
                q.warns = (r.warns ?? []) + keep
                q.dirty = false
            }
            return true
        } catch {
            let m = failMsg(error)
            again[id] = { _ = await self.recheck(id) }
            edit(id) { $0.error = m }
            return false
        }
    }

    // ---------- 사진 줄여 보내기 (서버명세 3.3) ----------
    func makeDraft(_ id: String) async {
        guard let p = post(id), !preparing.contains(id) else { return }
        edit(id) { $0.error = "" }
        preparing.insert(id)
        let side: CGFloat = p.media.count > 30 ? 640 : 768
        var media: [SendMedia] = []
        var total = 0
        pauseVid()   // 뒤에서 줄이던 영상 사본은 멈추고 이 일이 먼저
        await Heavy.run {   // 무거운 영상 작업은 앱 전체에서 하나씩 (평가V03 P0-2)
        for m in p.media {   // 한 장씩 줄여 base64 글자만 모음
            var b64: String? = nil
            if let data = try? await MediaTools.jpeg(m.local ?? m, side: side, q: 0.8) { b64 = data.base64EncodedString() }   // 기기에 없는 사진은 썸네일로
            total += b64?.utf8.count ?? 0
            var sm = SendMedia(name: m.id, kind: m.kind, b64: b64)
            if m.kind == "영상", !m.file.isEmpty, Rules.isReels(p) || Rules.both(p), let s = await MediaTools.sheet(Disk.url(m.file), off: m.clipOff) {
                sm.sheet = s.b64; sm.dur = s.dur; sm.lo = s.lo   // AI 가 좋은 구간을 골라 여러 컷으로 자른다 (웹 sheet, 릴스영상고도화_V01)
                total += s.b64.utf8.count
            }
            media.append(sm)
        }
        }
        preparing.remove(id)
        if total > Rules.MAX_B64 {
            edit(id) { $0.error = "사진이 너무 많아요. 30장 정도로 줄여 주세요." }
            return
        }
        guard let now = post(id) else { return }
        if Rules.both(now) {   // 둘 다: 같은 사진으로 인스타 글을 하나 더 (사진 줄이기는 한 번만)
            edit(id) { $0.info["채널"] = "블로그" }
            var r = makePost()
            r.media = now.media
            var info = post(id)?.info ?? now.info
            info["채널"] = "인스타"
            r.info = info
            posts.insert(r, at: 0)
            saveNow(r.id)
            let rid = r.id, rbody = DraftReq(info: infoFor(r), media: media)
            Task { await self.startJob(rid, "draft", "/api/draft", rbody) }
            show("블로그 글과 인스타 릴스를 함께 만들어요 · 목록에 글이 2개 생겨요", 5000)
        }
        guard let q = post(id) else { return }
        await startJob(id, "draft", "/api/draft", DraftReq(info: infoFor(q), media: media))
    }

    // ---------- 사진 넣기 (화면명세 16-1, §5.9) ----------
    func addPicked(_ items: [PhotosPickerItem]) {
        guard let id = pickFor ?? curID, !items.isEmpty else { pickItems = []; return }
        pickItems = []   // 고르기 창을 다시 열 때 이전 선택이 남지 않게 먼저 비움
        Task { await self.ingest(items, into: id) }
    }

    private func ingest(_ items: [PhotosPickerItem], into id: String) async {
        let n = items.count
        var added: [MediaItem] = []
        var failed = 0
        for (i, item) in items.enumerated() {
            show("사진 \(i + 1)/\(n) 넣는 중…", 20000)
            guard let f = try? await item.loadTransferable(type: PickedFile.self) else { failed += 1; continue }
            if let m = await MediaTools.ingest(f) {
                added.append(m)
            } else {
                failed += 1
                try? FileManager.default.removeItem(at: Disk.url(f.rel))   // 못 읽은 원본은 남기지 않음
            }
        }
        added.sort { $0.t != $1.t ? $0.t < $1.t : $0.name < $1.name }   // 이번에 넣은 것끼리 촬영 순서
        guard post(id) != nil else {   // 그사이 글이 지워졌으면 복사한 파일 정리
            Disk.removeMedia(added, keepingFor: posts, loadFailed: loadFailed)
            return
        }
        edit(id) { q in
            q.media.append(contentsOf: added)
            if q.draft != nil && !added.isEmpty { q.mediaChanged = true }
        }
        show(failed > 0 ? "\(failed)개는 읽지 못했어요" : "\(added.count)개 넣었어요 · 촬영 순서로 정렬", 4000)
    }
}
