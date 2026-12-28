// 앱 전용 기능 (모바일앱_진단_고도화안_V01): 앱 안 업데이트(SideStore)·서명 만료 안내·서버 다시 연결·
// 배경 시간·폰 알림·오류 다시 시도·AI 글 신고·표지 이미지·얼굴 흐리기·사진 끌어 옮기기.
import SwiftUI
import UIKit
import Network

extension Store {
    /// 자동 촬영 중인지 (Debug 빌드 + 환경값 SHOT). 촬영 땐 서버·업데이트·알림을 건드리지 않는다
    var shooting: Bool {
        #if DEBUG
        return ProcessInfo.processInfo.environment["SHOT"] != nil
        #else
        return false
        #endif
    }

    /// 알림·표지 파일에 쓰는 글 이름 (가게·제품 이름, 없으면 '이름 없는 글')
    func nameOf(_ p: Post) -> String {
        let n = Rules.jsTrim(p.info["대상"])
        return n.isEmpty ? "이름 없는 글" : n
    }

    /// 옮기기 창 단계 카드에 남길 실패 글 + 토스트
    func failStep(_ key: String, _ msg: String, _ ms: Int = 5000) {
        stepFail[key] = msg
        show(msg, ms)
    }

    // ---------- 서명 만료 (SideStore 무료 애플 ID 는 7일) ----------
    func refreshExpire() {
        guard !shooting else { return }
        let n = AppInfo.daysLeft()
        expireDays = (n ?? 99) <= 2 ? n : nil
        Task { await Notify.expire(AppInfo.expiration) }   // 앱을 안 열어도 72·24시간 전에 알림
    }

    // ---------- 앱 안 업데이트 ----------
    /// manual: ⋯ 메뉴 [업데이트 확인]. 자동 확인은 6시간에 한 번, 실패해도 말하지 않는다
    func checkUpdate(manual: Bool) {
        guard !shooting else { return }
        guard AppInfo.sideloaded else {
            if manual { show("앱스토어에서 업데이트돼요") }
            return
        }
        if !manual, let t = lastUpdateCheck, Date().timeIntervalSince(t) < 6 * 3600 { return }
        lastUpdateCheck = Date()
        Task {
            guard let u = await AppInfo.fetchLatest() else {
                self.lastUpdateCheck = nil
                if manual { self.show("업데이트를 확인하지 못했어요. 인터넷을 확인하고 다시 눌러 주세요", 4000) }
                return
            }
            if u.build > AppInfo.build {
                self.update = u
            } else {
                self.update = nil
                if manual { self.show("최신 버전이에요 (\(AppInfo.name))") }
            }
        }
    }

    /// 업데이트 카드 [SideStore에서 업데이트] · 만료 카드 [SideStore 열기]
    func openSideStore(_ hint: String = "SideStore 앱을 열어 [My Apps]에서 먹놀키 옆 [업데이트]를 눌러 주세요") {
        guard let u = URL(string: "sidestore://") else { return }
        let s = self
        UIApplication.shared.open(u, options: [:]) { ok in
            if !ok { Task { @MainActor in s.show(hint, 7000) } }
        }
    }

    /// ⋯ 메뉴 [업데이트 받는 곳 추가]: SideStore 에 우리 소스를 더한다. 안 열리면 주소를 복사해 안내
    func addSource() {
        let enc = AppInfo.sourceURL.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? AppInfo.sourceURL
        guard let u = URL(string: "sidestore://source?url=" + enc) else { return }
        let s = self
        UIApplication.shared.open(u, options: [:]) { ok in
            if !ok {
                Task { @MainActor in
                    UIPasteboard.general.string = AppInfo.sourceURL
                    s.show("주소를 복사했어요. SideStore → Sources → + 에 붙여넣어 주세요", 7000)
                }
            }
        }
    }

    func openPrivacy() { openURL(API.base.absoluteString + "/static/privacy.html") }

    // ---------- 서버 다시 연결 ----------
    func reconnect() {
        guard !reconnecting, !shooting else { return }
        reconnecting = true
        Task {
            await self.checkMe(quiet: true)
            self.reconnecting = false
        }
    }

    /// 인터넷이 다시 연결되면 (서버가 끊겨 있었을 때만) 다시 확인
    func startNetWatch() {
        guard netMonitor == nil else { return }
        let m = NWPathMonitor()
        let s = self
        m.pathUpdateHandler = { path in
            guard path.status == .satisfied else { return }
            Task { @MainActor in
                if s.serverDown { s.reconnect() }
                if s.canSync { s.syncNow() }   // 인터넷이 다시 연결되면 맞추기
            }
        }
        m.start(queue: DispatchQueue(label: "blogdoumi.net"))
        netMonitor = m
    }

    // ---------- 배경 시간 (beginBackgroundTask) ----------
    /// 앱이 뒤로 갈 때: 서버 작업이 있으면 30초쯤 더 기다려 본다
    func onBackground() {
        autoBackup()
        if posts.contains(where: { $0.job != nil }) { bgBegin("poll") }
    }

    /// 3.6 S-02: 앱을 나갈 때(그 사이 고친 글까지 담기고, 앱이 뒤에 있어 알림이 실제로 뜸) 지난 자동 백업이 7일 넘었으면
    /// 기존 백업 형식 그대로 '파일' 앱에 저장하고 알림. 실패하면(공간 부족 등) 조용히 다음에 다시
    func autoBackup() {
        let now = nowMs
        guard !posts.isEmpty, Rules.autoBackupDue(last: lastAutoBackup, now: now) else { return }
        do {
            try Disk.autoBackup(try Backup.make(posts, monthly: monthAll), name: Backup.fileName(Date()))
        } catch { return }
        lastAutoBackup = now
        UserDefaults.standard.set(String(now), forKey: "lastAutoBackup")
        Notify.now("autobackup", title: "글 \(posts.count)개를 자동 백업했어요",
                   body: "'파일' 앱 › 나의 iPhone › 먹놀키 › 자동백업 에 있어요. 폰을 바꾸기 전엔 [백업 받기]로 따로 보관하세요.", post: "")
    }

    /// ⋯ 메뉴 한 줄: '마지막 자동 백업: 12월 19일' / '자동 백업: 아직 없음 (주 1회)'
    var autoBackupLine: String {
        guard let ms = lastAutoBackup, ms > 0 else { return "자동 백업: 아직 없음 (주 1회)" }
        let c = Rules.calendar().dateComponents([.month, .day], from: Date(timeIntervalSince1970: Double(ms) / 1000))
        return "마지막 자동 백업: \(c.month ?? 0)월 \(c.day ?? 0)일"
    }

    func bgBegin(_ name: String) {
        guard bgTasks[name] == nil else { return }
        let s = self
        bgTasks[name] = UIApplication.shared.beginBackgroundTask(withName: name) {
            Task { @MainActor in s.bgExpired(name) }
        }
    }

    func bgEnd(_ name: String) {
        guard let t = bgTasks.removeValue(forKey: name) else { return }
        if t != .invalid { UIApplication.shared.endBackgroundTask(t) }
    }

    /// 배경 시간이 다 됨: 초안을 기다리던 중이면 정직하게 '거의 끝났을 것' 알림을 남긴다
    private func bgExpired(_ name: String) {
        if name == "poll", let p = posts.first(where: { $0.job != nil }) {
            Notify.now("draft-\(p.id)", title: "초안 만들기가 거의 끝났을 거예요", body: "「\(nameOf(p))」 · 열어서 확인해 보세요", post: p.id)
        }
        bgEnd(name)
    }

    // ---------- 알림 ----------
    func askNotify() {
        let d = UserDefaults.standard
        guard !shooting, !d.bool(forKey: "notifyAsked") else { return }
        d.set(true, forKey: "notifyAsked")
        Task {
            if await Notify.ask() { self.scheduleDue() }
        }
    }

    /// 마감 알림 다시 예약 (앱 시작·마감일 바뀜·발행·삭제 때)
    func scheduleDue() {
        guard !shooting else { return }
        let items: [DueItem] = posts.compactMap { p -> DueItem? in
            guard p.url.isEmpty, let day = Rules.dayDate(p.info["마감일"]) else { return nil }
            return DueItem(id: p.id, name: nameOf(p), day: day, next: Rules.trackNote(p).replacingOccurrences(of: "**", with: ""))
        }
        Task { await Notify.due(items) }
    }

    /// 알림을 눌러 들어옴 → 그 글 열기
    func openFromNotice(_ id: String) {
        guard post(id) != nil else { return }
        shipOpen = false
        open(id)
    }

    // ---------- 오류 상자 [다시 시도]·[닫기] ----------
    func canRetry(_ id: String) -> Bool { again[id] != nil }

    func retry(_ id: String) {
        guard post(id)?.job == nil, let f = again.removeValue(forKey: id) else { return }
        edit(id) { $0.error = "" }
        Task { await f() }
    }

    func dismissError(_ id: String) {
        again[id] = nil
        edit(id) { $0.error = "" }
    }

    // ---------- AI 글 신고 ----------
    /// 초안 화면 [AI 글 신고]. 못 보내면 기기에 모아 두고 다음에 서버와 연결될 때 보낸다
    func report(reason: String, note: String) {
        guard let p = cur, let d = p.draft else { return }
        let text: String = d.isReels ? Rules.exportCaption(d) : Rules.exportText(d)
        let body: [String: String] = ["reason": reason, "note": Rules.jsTrim(note), "kind": d.isReels ? "reels" : "blog",
                                      "excerpt": String(text.prefix(500))]
        Task {
            if await self.sendReport(body) {
                self.show("신고했어요. 고마워요", 4000)
            } else {
                self.saveReports(self.loadReports() + [body])
                self.show("신고를 저장했어요. 연결되면 보낼게요", 4000)
            }
        }
    }

    func flushReports() {
        let q = loadReports()
        guard !q.isEmpty else { return }
        Task {
            var sent: [[String: String]] = []
            for b in q {
                if await self.sendReport(b) { sent.append(b) }
            }
            if !sent.isEmpty { self.saveReports(self.loadReports().filter { !sent.contains($0) }) }
        }
    }

    private func sendReport(_ b: [String: String]) async -> Bool {
        do {
            _ = try await API.json("/api/report", b)
            return true
        } catch {
            return false
        }
    }

    private func loadReports() -> [[String: String]] {
        guard let s = UserDefaults.standard.string(forKey: "reportQueue"),
              let v = try? JSONDecoder().decode([[String: String]].self, from: Data(s.utf8)) else { return [] }
        return v
    }

    private func saveReports(_ v: [[String: String]]) {
        if v.isEmpty { UserDefaults.standard.removeObject(forKey: "reportQueue"); return }
        if let d = try? JSONEncoder().encode(v), let s = String(data: d, encoding: .utf8) {
            UserDefaults.standard.set(s, forKey: "reportQueue")
        }
    }

    // ---------- 표지 이미지 저장 ----------
    /// 첫 사진 + 제목(블로그)/커버 문구(릴스) → 1080×1080 / 1080×1920 JPG 를 사진 앱에
    func saveCover() {
        guard let p = cur, let d = p.draft else { return }
        stepFail["cover"] = nil
        let firstID: String? = Rules.usedMedia(d).first?.file
        let first: MediaItem? = (firstID.flatMap { f in p.media.first { $0.id == f } } ?? p.media.first)?.local
        let reels = d.isReels, ad = !(d.ad ?? "").isEmpty, title = d.title
        let name = nameOf(p) + "_표지.jpg"
        Task {
            guard await Saver.canSave() else {
                self.failStep("cover", "사진 앱 저장이 꺼져 있어요. 설정 → 먹놀키 → 사진에서 '사진 추가만'을 켜 주세요")
                return
            }
            var src: CGImage? = nil
            if let m = first { src = await MediaTools.cgImage(m, maxSide: 2048) }
            let url = Disk.tempURL(name)
            guard let data = Reel.coverJPEG(title, src: src, reels: reels, ad: ad),
                  (try? data.write(to: url, options: .atomic)) != nil else {
                self.failStep("cover", "표지 이미지를 만들지 못했어요. 다시 눌러 주세요")
                return
            }
            do {
                try await Saver.toPhotos([url])
                self.show("표지 이미지를 사진 앱에 저장했어요", 4000)
            } catch {
                self.failStep("cover", "사진 저장이 막혔어요. 다시 눌러 주세요")
            }
        }
    }

    // ---------- 얼굴 흐리게 (사진만) ----------
    /// 얼굴 부분만 모자이크한 새 사진으로 바꾼다. 원본 파일은 지우지 않고 남긴다.
    /// 사진 번호(id)도 새로 준다: 같으면 흐리기 전 사진을 이미 받은 다른 기기가 다시 받지 않는다 (평가 V05 P0-3)
    func blurFaces(_ mid: String) {
        guard let id = curID, let m = post(id)?.media.first(where: { $0.id == mid }), m.kind == "사진", !m.file.isEmpty else { return }
        if busy() { show("지금 작업이 끝난 뒤 눌러 주세요"); return }
        show("얼굴을 찾는 중…", 20000)
        let src: URL = Disk.url(m.file)
        Task {
            let data: Data? = await Task.detached(priority: .userInitiated) { FaceBlur.jpeg(src) }.value
            guard let data = data else { self.show("얼굴을 찾지 못했어요", 4000); return }
            let tag = Rules.uid()
            let rel = "media/\(tag).jpg"
            do {
                try data.write(to: Disk.url(rel), options: .atomic)
            } catch {
                self.show("기기 저장 공간이 부족해요. 끝난 글을 지워 주세요", 5000)
                return
            }
            var nm = m
            nm.id = tag
            nm.file = rel
            nm.thumb = nil
            nm.remote = nil   // 흐린 사진을 내 계정에도 새로 올린다
            nm.th = nil
            nm.gone = nil
            nm.noUp = nil
            if let t = try? await MediaTools.jpeg(nm, side: 360, q: 0.72), let tr = try? Disk.writeThumb(t, id: tag) { nm.thumb = tr }
            let saved = self.post(id)?.savedPhotos == true
            if !self.swapPhoto(mid, nm) { self.show("그사이 사진이 바뀌었어요. 다시 눌러 주세요", 5000) }
            else { self.show(saved ? "얼굴을 흐리게 했어요 · 올릴 사진을 다시 저장해 주세요 (사진 앱에 저장해 둔 것은 흐리기 전 사진이에요)" : "얼굴을 흐리게 했어요", 6000) }
        }
    }

    /// 흐리게 한 사진의 예전 번호 → 새 번호. 늦게 온 초안·다른 기기의 예전 글이 흐리기 전 사진을 되살리지 않게 기억한다
    var blurred: [String: String] {
        get { UserDefaults.standard.dictionary(forKey: "blurred") as? [String: String] ?? [:] }
        set { UserDefaults.standard.set(newValue, forKey: "blurred") }
    }

    func reblur(_ p: Post) -> Post {
        Rules.reblur(p, blurred) { id in
            for q in self.posts + self.bin { if let m = q.media.first(where: { $0.id == id }) { return m } }
            return nil
        }
    }

    /// 사진 앱에 저장하는 사이 얼굴을 흐리게 했으면 '저장 끝'으로 하지 않고 알린다 (ids = 저장을 시작할 때의 사진)
    func blurredSince(_ ids: [String]) -> Bool {
        let b = blurred
        guard ids.contains(where: { b[$0] != nil }) else { return false }
        show("저장하는 동안 얼굴을 흐리게 해서, 저장된 것은 흐리기 전 모습이에요. 지우고 다시 저장해 주세요", 8000)
        return true
    }

    /// 4.10 까지는 흐린 사진이 예전 번호를 그대로 썼다(파일 이름 media/<번호>_b<새 번호>.jpg) → 켤 때 새 번호로 옮겨 다른 기기도 받게
    func oldBlurs() {
        for m in (posts + bin).flatMap({ $0.media }) where m.file.hasPrefix("media/\(m.id)_b") && m.file.hasSuffix(".jpg") {
            var nm = m
            nm.id = String(m.file.dropFirst("media/\(m.id)_b".count).dropLast(4))
            nm.remote = nil; nm.th = nil; nm.gone = nil; nm.noUp = nil
            swapPhoto(m.id, nm)
        }
    }

    /// 그 사진을 쓰는 모든 글(블로그·릴스 짝, 휴지통도)에서 새 사진으로 바꾼다. 그 사진이 없으면 false
    @discardableResult
    func swapPhoto(_ old: String, _ nm: MediaItem) -> Bool {
        let uses: [Post] = (posts + bin).filter { p in p.media.contains { $0.id == old } }
        if uses.isEmpty { return false }
        blurred[old] = nm.id
        for p in uses { again[p.id] = nil }   // [다시 시도]가 흐리기 전 사진을 다시 보내지 않게
        for p in uses where p.trashed == nil { edit(p.id) { Rules.swapMedia(&$0, old, nm) } }
        for i in bin.indices where bin[i].media.contains(where: { $0.id == old }) {
            Rules.swapMedia(&bin[i], old, nm)
            syncMark(&bin[i])
            try? Disk.write(bin[i])
        }
        return true
    }

    // ---------- 사진 끌어 옮기기 · 읽어 주기 '앞으로/뒤로 옮기기' ----------
    func moveMedia(_ mid: String, to j: Int) {
        guard let id = curID else { return }
        edit(id) { p in
            guard let i = p.media.firstIndex(where: { $0.id == mid }), j >= 0, j < p.media.count, i != j else { return }
            let x = p.media.remove(at: i)
            p.media.insert(x, at: j)
            if p.draft != nil { p.mediaChanged = true }
        }
        mSel = nil
    }

    // ---------- 내 말투 배우기 (웹 myStyle·myStyleSave) ----------
    /// 붙여넣은 내 예전 블로그 글을 서버가 읽고 말투(어미·문장 길이·말버릇)만 돌려준다. 이 폰 UserDefaults "myStyle" 에만 저장
    func myStyleSave(_ text: String) async {
        let t = Rules.jsTrim(text)
        if t.utf16.count < 300 {   // 웹 text.length 와 같은 셈
            show("글을 300자 넘게 붙여넣어 주세요 (글 2~3개면 더 정확해요)", 4000)
            return
        }
        do {
            let r = try await API.json("/api/mystyle", ["text": t])
            guard let s = r["style"] as? String, !s.isEmpty else { show(API.statusMessage(200), 6000); return }
            myStyle = s
            UserDefaults.standard.set(s, forKey: "myStyle")
            myStyleOpen = false
            show("내 말투를 배웠어요 · 다음 블로그 초안부터 이렇게 써요", 5000)
        } catch {
            show(failMsg(error), 6000)   // 400·502·503 은 서버 error 문구 그대로
        }
    }

    func myStyleOff() {
        myStyle = ""
        UserDefaults.standard.removeObject(forKey: "myStyle")
        myStyleOpen = false
        show("배운 말투를 지웠어요")
    }

}
