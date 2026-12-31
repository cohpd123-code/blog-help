// 앱 상태 전부. 설계 문서 §7.4 (이름·인자 그대로), 동작은 화면명세 2·3·8·12·13·14·15·17·18·19장.
// 글은 struct 배열, 늘 id 로 찾는다. 서버 작업·시작·사진 줄이기는 Store+Jobs.swift.
import SwiftUI
import PhotosUI
import UIKit
import Network

enum PostTab { case info, draft }
struct ToastMsg: Equatable { let id = UUID(); let text: String; let ms: Int }
struct ConfirmMsg: Identifiable { let id = UUID(); let text: String; let yes: String; let danger: Bool; let action: () -> Void }
struct ShareItem: Identifiable { let id = UUID(); let urls: [URL] }
struct DeadlineItem: Identifiable { let id = UUID(); let title: String; let day: Date }

@MainActor final class Store: ObservableObject {
    @Published var posts: [Post] = []
    @Published var curID: String? = nil {
        didSet {   // 어떤 길로든(누름·알림·동기화·지움) 글이 바뀌면 녹음 창을 닫고 들어 보던 음성도 끈다
            guard curID != oldValue else { return }
            voiceOpen = false
            Music.say(nil)
            Music.play("")
        }
    }
    // 목록 나눠 보기 (웹 lTab·lChan·lArea·lMonths). 앱을 새로 켜면 진행 중 + 전체
    @Published private(set) var listDone = false
    @Published private var chanSet = ""
    @Published private var areaSet = ""
    @Published var listJump = false   // 글에서 돌아올 때 탭이 바뀌었으면 목록을 고르기 줄부터 보여 준다 (예전 탭의 스크롤 위치가 남지 않게)
    @Published var listMonths: [String: Bool] = [:]   // 'YYYY-MM' → 펼침 (직접 누른 달만)
    /// 고른 채널·분야. 그 글이 모두 없어지면 저절로 전체
    var listChan: String { chanSet.isEmpty || !posts.contains { Rules.inChan($0, chanSet) } ? "" : chanSet }
    var listArea: String {
        let c = listChan
        return areaSet.isEmpty || !posts.contains { Rules.inChan($0, c) && Rules.listArea($0) == areaSet } ? "" : areaSet
    }
    func shownPosts() -> [Post] { Rules.listOfTab(posts, done: listDone, chan: listChan, area: listArea, today: Date()) }
    func showList(done: Bool? = nil, chan: String? = nil, area: String? = nil) {
        let d = done ?? listDone, c = chan ?? listChan, a = area ?? listArea
        listDone = d; chanSet = c; areaSet = a
    }
    /// 방금 보던 글이 목록에 보이게: 발행했거나 채널·분야를 바꿨으면 그 탭으로, 안 맞는 고르기는 전체로 (웹 followCur)
    private func follow(_ p: Post) {
        let was: String = "\(listDone)|\(listChan)|\(listArea)"
        defer { if was != "\(listDone)|\(listChan)|\(listArea)" { listJump = true } }
        listDone = !p.url.isEmpty
        if !Rules.inChan(p, listChan) { chanSet = "" }
        if !listArea.isEmpty, listArea != Rules.listArea(p) { areaSet = "" }
    }
    @Published var tab: PostTab = .info
    @Published var sel: Int? = nil
    @Published var mSel: Int? = nil
    @Published var shipOpen = false
    @Published var needLogin = false
    @Published var loginError = ""
    @Published var toast: ToastMsg? = nil
    @Published var confirm: ConfirmMsg? = nil          // 글 지우기 (RootView 의 confirmationDialog)
    @Published var naverFill = false                   // /api/me naver: 주소 칸이 비면 서버가 네이버에서 찾아 넣음
    @Published var serverDown = false
    /// 다크모드: 기본은 웹처럼 밝은 화면. ⋯ 메뉴 [다크모드] 로만 켠다 (폰 설정을 따르지 않음, 사용자 요청 2026-12-19)
    @Published var dark = UserDefaults.standard.bool(forKey: "dark") {
        didSet { UserDefaults.standard.set(dark, forKey: "dark") }
    }                  // /api/me 연결 실패(401 아님) → 목록 맨 위 안내 줄
    @Published var copyConfirm = false                 // 표시 문구 없이 복사 (ShipSheet 안의 .alert)
    @Published var askText = ""
    @Published var askFocus = 0
    @Published var preparing: Set<String> = []         // 사진을 줄이는 중인 글
    @Published var reelProgress: Double? = nil
    @Published var playKey = 0
    @Published var musicFocus = 0   // 바뀌면 릴스 초안이 '배경 음악' 카드로 스크롤 (촬영용)
    @Published var stillKey = 0     // 바뀌면 릴스 미리보기가 멈추고 첫 장면으로 (녹음 창)
    @Published var voiceFocus = 0   // 바뀌면 릴스 초안이 '음성' 카드로 스크롤 (촬영용)
    @Published var voiceBusy: String? = nil   // 릴스 음성을 만드는 중인 글 (한 번에 하나)
    @Published var voiceOpen = false          // 내 목소리 녹음 창
    @Published var hookFocus = 0    // 바뀌면 릴스 초안이 '훅 고르기' 카드로 스크롤 (촬영용)
    @Published var shipFocus = 0    // 바뀌면 올리기 창이 '필수 첨부' 단계로 스크롤 (촬영용)
    @Published var feelFocus = 0
    @Published var qaFocus = 0   // 바뀌면 정보 탭이 인터뷰 질문으로 스크롤
    @Published var settingsFocus = 0   // 바뀌면 정보 탭이 '올릴 곳·글 종류·세부 칸'으로 스크롤 (P1-1 [고치기])
    @Published var pieceOpen = false   // 올리기 창 안 [한 조각씩 붙이기] 화면 (P1-4)
    @Published var igClipAsk = false
    @Published var myStyle = UserDefaults.standard.string(forKey: "myStyle") ?? ""   // 내 예전 글에서 배운 말투 (백업에 넣지 않음)
    @Published var myStyleOpen = false   // '내 말투 배우기' 창   // 인스타 토큰을 붙여넣어 연결한 뒤 '클립보드 지울까요?'
    @Published var tick = 0                            // Store 는 올리지 않음 (§7.6-4: Dock 이 Timer.publish 로 직접)
    @Published var picking = false
    @Published var pickItems: [PhotosPickerItem] = []
    @Published var share: ShareItem? = nil
    @Published var deadline: DeadlineItem? = nil
    @Published var coachDone: Set<String> = []
    @Published var coachOff = false
    @Published var server = ""
    @Published var lastBackup: Int? = nil
    @Published var myInsta = UserDefaults.standard.string(forKey: "myInsta") ?? ""   // G-04 블로그 글 끝 인스타 안내 계정 ('@id', 빈칸 = 끔)
    @Published var myInstaOpen = false
    @Published var perfKind = UserDefaults.standard.string(forKey: "perfKind") ?? "all"   // 성과 보기 채널: all · blog · reels
    var perfBack: String? = nil                         // 성과 보기에서 연 글을 닫으면 돌아갈 달
    @Published var monthOpen: String? = nil            // 성과 보기 창 ('YYYY-MM')
    @Published var minIOS: Int? = nil                  // F-02 /api/me minApp.ios (이 앱 빌드가 더 낮으면 재서명·업데이트 카드)
    @Published var lastAutoBackup: Int? = UserDefaults.standard.string(forKey: "lastAutoBackup").flatMap { Int($0) }   // 3.6 S-02 주 1회 자동 백업
    // 인스타 바로 올리기 (Store+Ig.swift)
    @Published var igUser = UserDefaults.standard.string(forKey: "igUser") ?? ""
    @Published var igReviewOpen = false
    @Published var igSetupOpen = false   // 목록 ⋯ [인스타 연결] 창 (촬영 모드에서도 열 수 있게 Store 에)
    @Published var igMsg: String? = nil
    var igVideo: URL? = nil        // 확인 창에 띄울 영상 (초안이 그대로면 다시 열 때 재사용)
    var igDraft: Draft? = nil
    var igAsked = ""               // 팔로워를 오늘 이미 물어봤으면 그날 (화면을 켤 때마다 묻지 않게)
    var igFor: String? = nil       // igVideo 를 만든 글 id. 다른 글을 보고 있으면 확인 창을 열지도, 올리지도 않는다 (평가 V04 P0-1)
    var igFiles: [String] = []     // 그 영상에 넣은 사진·영상 파일 (얼굴 흐리게를 하면 파일이 바뀐다 → 흐리기 전 영상을 다시 쓰지 않게)
    var igMusic: String? = nil     // 그 영상에 넣은 배경 음악 파일 (다른 기기에서 곡을 바꿔도 옛 영상을 다시 쓰지 않게, 웹 reelKey)
    var igVoice = ""               // 그 영상에 넣은 음성 파일 (다시 만들거나 녹음하면 이름이 바뀐다)
    var pendingOpen: String? = nil                     // twin 이 만든 글, 시트가 닫힌 뒤 openPending() 이 연다
    // 앱 업데이트·서명 만료·연결·알림 (Store+App.swift)
    @Published var update: AppUpdate? = nil            // 목록 맨 위 '새 버전' 카드 (SideStore 설치본만)
    @Published var expireDays: Int? = nil              // 서명 만료 2일 이내면 남은 날 → 노란 카드
    @Published var reconnecting = false                // [다시 연결] 누른 뒤 확인 중
    @Published var bin: [Post] = []                    // 휴지통 (최근에 넣은 순, 2일 뒤 자동 삭제)
    @Published var binned: [String] = []               // 방금 휴지통으로 옮긴 글 id ('휴지통으로 옮겼어요 [되돌리기]' 띠, 8초)
    static let binMs = 2 * 86_400_000                  // 휴지통 보관 2일 (웹 TRASH_MS)
    @Published var stepFail: [String: String] = [:]    // 옮기기 창 단계 카드의 빨간 상태 글 (photo·reel·ig·cover)
    var again: [String: () async -> Void] = [:]        // 글마다 마지막으로 실패한 일 (오류 상자의 [다시 시도], 메모리에만)
    var bgTasks: [String: UIBackgroundTaskIdentifier] = [:]
    var lastUpdateCheck: Date? = nil
    var netMonitor: NWPathMonitor? = nil
    var binTask: Task<Void, Never>? = nil
    // 기기 간 동기화·회원 (Store+Sync.swift, 웹 sync.js)
    @Published var cloud = Cloud()
    var syncTask: Task<Void, Never>? = nil     // 맞추기는 한 번에 하나
    var syncAgain = false                      // 도는 중에 또 부르면 끝난 뒤 한 번 더
    var syncFull = false                       // 도는 중에 full 로 불렀으면 다음 회차는 처음부터 받기
    var pushTask: Task<Void, Never>? = nil     // 저장 3초 뒤 맞추기 (연속 저장은 묶음)
    var tokTask: Task<String, Never>? = nil    // 로그인 표 새로 받기 (한 번에 하나)
    var vidTask: Task<Void, Never>? = nil      // 영상 720p 사본 올리기 (맞추기와 따로, 한 번에 하나)
    var vidFails: [String: Int] = [:]          // 사본 줄이기 실패 횟수 (앱을 다시 켜면 처음부터)

    // 내부 상태 (Store+Jobs 도 씀)
    var reqs: [String: (path: String, body: Data, tried: Bool)] = [:]   // 마지막 요청, 메모리에만
    var polling: Set<String> = []
    var loadFailed = 0
    var booted = false
    var pickFor: String? = nil
    private var saveTasks: [String: Task<Void, Never>] = [:]
    private var toastTask: Task<Void, Never>? = nil
    private let defaults = UserDefaults.standard

    init() {
        Keychain.migrate(["session", "igToken", "sbAuth"])   // 예전 판이 UserDefaults 에 둔 쿠키·토큰·로그인 표를 키체인으로 (평문은 지움)
        let d = UserDefaults.standard
        coachDone = Set(Store.jsonStrings(d.string(forKey: "coachDone")))
        coachOff = d.string(forKey: "coach") == "off"
        server = API.base.absoluteString
        if let s = d.string(forKey: "lastBackup") { lastBackup = Int(s) } else if let n = d.object(forKey: "lastBackup") as? Int { lastBackup = n }
    }

    // ---------- 찾기·저장 ----------
    var cur: Post? { curID.flatMap { id in posts.first { $0.id == id } } }
    var nowMs: Int { Int(Date().timeIntervalSince1970 * 1000) }
    func post(_ id: String) -> Post? { posts.first { $0.id == id } }

    // 배열 안 글을 바꾸고 저장 (soon 이면 0.4초 뒤)
    func edit(_ id: String, soon: Bool = false, _ change: (inout Post) -> Void) {
        guard let i = posts.firstIndex(where: { $0.id == id }) else { return }
        change(&posts[i])
        if soon { saveSoon(id) } else { saveNow(id) }
    }

    func saveNow(_ id: String) {
        saveTasks[id]?.cancel()
        saveTasks[id] = nil
        guard let i = posts.firstIndex(where: { $0.id == id }) else { return }
        posts[i] = reblur(posts[i])   // 늦게 온 초안이 흐리기 전 사진 번호를 되살리지 않게
        posts[i].updated = nowMs
        syncMark(&posts[i])   // 기기 간 동기화: 내용이 바뀌었으면 3초 뒤 내 계정으로 (Store+Sync.swift)
        do { try Disk.write(posts[i]) } catch { show("기기 저장 공간이 부족해요. 끝난 글을 지워 주세요", 5000) }
    }

    func saveSoon(_ id: String) {   // §7.6-3: 글마다 Task 하나
        saveTasks[id]?.cancel()
        saveTasks[id] = Task {
            try? await Task.sleep(nanoseconds: 400_000_000)
            guard !Task.isCancelled else { return }
            self.saveNow(id)
        }
    }

    func flushPendingSaves() {   // 기다리는 지연 저장을 지금 바로
        for id in Array(saveTasks.keys) { saveNow(id) }
    }

    func show(_ text: String, _ ms: Int = 2600) {   // 새 토스트가 오면 바로 교체
        let t = ToastMsg(text: text, ms: ms)
        toast = t
        toastTask?.cancel()
        toastTask = Task {
            try? await Task.sleep(nanoseconds: UInt64(max(ms, 0)) * 1_000_000)
            guard !Task.isCancelled else { return }
            if self.toast?.id == t.id { self.toast = nil }
        }
    }

    func failMsg(_ e: Error) -> String {   // 서버명세 1.1 문구. 401 이면 로그인 화면
        guard let f = e as? API.Fail else { return "인터넷이 끊겼어요. 연결을 확인하고 다시 눌러 주세요." }
        if f.status == 401 && !shooting { needLogin = true; take401(f) }   // 촬영 모드는 서버 없이 찍으니 로그인 화면으로 가지 않게
        return f.message
    }

    func busy() -> Bool { cur?.job != nil }
    private func blocked() -> Bool {   // BUSY_OK 밖 동작의 첫 줄
        if busy() { show("지금 작업이 끝난 뒤 눌러 주세요"); return true }
        return false
    }

    // ---------- 설정값 (§5.5) ----------
    static func jsonStrings(_ s: String?) -> [String] {
        guard let s = s, let v = try? JSONDecoder().decode([String].self, from: Data(s.utf8)) else { return [] }
        return v
    }
    private func setJSON<T: Encodable>(_ v: T, _ key: String) {
        if let d = try? JSONEncoder().encode(v), let s = String(data: d, encoding: .utf8) { defaults.set(s, forKey: key) }
    }
    func styles() -> [String: [String: String]] {
        guard let s = defaults.string(forKey: "style"),
              let v = try? JSONDecoder().decode([String: [String: String]].self, from: Data(s.utf8)) else { return [:] }
        return v
    }
    func styleOf(_ p: Post) -> [String] { Rules.styleOf(styles(), p) }
    func learnStyle(_ p: Post, _ q: String) {
        var all = styles()
        if Rules.learnStyle(&all, key: Rules.styleKey(p), q: q) { setJSON(all, "style") }
    }

    // ---------- 글 열기·만들기·지우기 ----------
    func makePost() -> Post {   // 화면명세 2-1 newPost 의 처음 모양 (배열에는 아직 안 넣음)
        let last = posts.first?.info ?? Info()
        let lc = defaults.string(forKey: "lastChannel") ?? ""
        var info = Info()
        let usual = !lc.isEmpty ? lc : (!last["채널"].isEmpty ? last["채널"] : "블로그")
        info["채널"] = listChan.isEmpty || usual == "둘다" ? usual : listChan   // 늘 '둘 다'로 만들던 사람은 그대로 (한쪽이 조용히 빠지지 않게)
        info["유형"] = last["유형"].isEmpty ? "체험단" : last["유형"]
        info["분야"] = listArea.isEmpty ? last["분야"] : listArea == "기타" ? "" : listArea   // 고른 분야로 시작 (새 글이 숨지 않게)
        info["플랫폼"] = last["플랫폼"]
        let now = nowMs
        return Post(id: Rules.uid(), created: now, updated: now, info: info)
    }

    func newPost() {
        coachNext("new")   // 안내한 버튼을 실제로 누르면 그 단계 완료
        wake()
        let p = makePost()
        posts.insert(p, at: 0)
        saveNow(p.id)
        open(p.id)   // 3.5: 글만 연다. 사진은 정보 탭 [사진·영상 고르기]에서 (웹 new 와 같게)
    }

    func open(_ id: String?) {
        guard id != curID else { return }
        if let c = curID, let p = post(c), Rules.isEmpty(p), p.job == nil { syncDrop(p); removeNow(c) }   // 빈 글은 떠날 때 자동 삭제
        let target = id.flatMap { post($0) }
        if igMsg == nil { igReviewOpen = false }   // 앞 글의 '올리기 전에 확인' 창이 이 글 위에 남지 않게 (평가 V04 P0-1)
        if target == nil, perfBack == nil, let c = curID, let p = post(c) { follow(p) }   // 성과 보기에서 연 글이면 보던 목록 그대로
        curID = target?.id
        if target == nil, let b = perfBack { perfBack = nil; monthOpen = b }   // 성과 보기에서 연 글을 닫으면 성과 보기로
        sel = nil
        mSel = nil
        tab = target?.draft != nil ? .draft : .info
        if let p = target { fetchMedia(p.id) }   // 다른 기기에서 넣은 사진은 글을 열 때 받는다 (Store+Sync.swift)
        if let p = target, p.draft != nil, p.dirty, !shooting {   // 촬영 땐 서버에 묻지 않음 (로그인 오류 카드가 찍히지 않게)
            Task { _ = await self.recheck(p.id); self.saveNow(p.id) }
        }
    }

    func back() { open(nil) }

    func delete() {   // 글 화면 [이 글 휴지통으로]: 확인 없이 옮기고 8초 되돌리기 띠
        guard let p = cur else { return }
        toBin([p.id])
    }

    // ---------- 휴지통 (웹 toTrash·untrash·purge, 2일 뒤 자동 삭제) ----------
    /// 목록에서 빼고 trashed 를 적어 바로 저장. 파일은 그대로라 2일 안에는 되살릴 수 있다
    func toBin(_ ids: [String]) {
        let t = nowMs
        var moved: [String] = []
        for id in ids {
            guard var p = post(id) else { continue }
            saveTasks[id]?.cancel()
            saveTasks[id] = nil
            p.trashed = t
            p.updated = t
            syncMark(&p)
            do { try Disk.write(p) } catch { show("기기 저장 공간이 부족해요. 끝난 글을 지워 주세요", 5000); continue }
            posts.removeAll { $0.id == id }
            bin.insert(p, at: 0)
            moved.append(id)
        }
        guard !moved.isEmpty else { return }
        if let c = curID, moved.contains(c) { curID = nil; sel = nil; mSel = nil }
        binned = moved
        binTask?.cancel()
        binTask = Task {
            try? await Task.sleep(nanoseconds: 8_000_000_000)
            guard !Task.isCancelled else { return }
            self.binned = []
        }
        UIAccessibility.post(notification: .announcement, argument: "휴지통으로 옮겼어요. 2일 뒤 자동으로 지워져요")
        scheduleDue()
    }

    /// 되돌리기 띠의 [되돌리기]
    func undoBin() { untrash(binned) }

    func untrash(_ ids: [String]) {
        binTask?.cancel()
        binned = []
        for id in ids {
            guard var p = bin.first(where: { $0.id == id }) else { continue }
            p.trashed = nil
            syncMark(&p)
            do { try Disk.write(p) } catch { show("기기 저장 공간이 부족해요. 끝난 글을 지워 주세요", 5000); continue }
            bin.removeAll { $0.id == id }
            let i = posts.firstIndex { $0.created < p.created } ?? posts.count
            posts.insert(p, at: i)
            if p.job != nil { poll(p.id) }   // 휴지통에 있는 동안 멈춘 초안 기다리기를 이어서
        }
        scheduleDue()
        show("글을 되살렸어요")
    }

    /// 휴지통에서 정말 지움: 글 파일 + 다른 글(휴지통 포함)이 안 쓰는 사진만
    func purge(_ ids: Set<String>) {
        let gone = bin.filter { ids.contains($0.id) }
        guard !gone.isEmpty else { return }
        bin.removeAll { ids.contains($0.id) }
        for p in gone {
            syncDrop(p)   // 다른 기기에서도 지워지게
            reqs[p.id] = nil
            again[p.id] = nil
            Disk.removePost(p.id)
        }
        Disk.removeMedia(gone.flatMap { $0.media }, keepingFor: posts + bin, loadFailed: loadFailed)
        sweepVoice()
    }

    /// 2일 지난 휴지통 글 지우기 (boot·onActive)
    func purgeOld() {
        let now = nowMs
        let old = Set(bin.filter { now - ($0.trashed ?? now) > Store.binMs }.map { $0.id })
        purge(old)
    }

    func removeNow(_ id: String) {
        let gone = post(id)?.media ?? []
        saveTasks[id]?.cancel()
        saveTasks[id] = nil
        reqs[id] = nil
        again[id] = nil
        posts.removeAll { $0.id == id }
        Disk.removePost(id)
        Disk.removeMedia(gone, keepingFor: posts + bin, loadFailed: loadFailed)
        sweepVoice()
        if curID == id { curID = nil; sel = nil; mSel = nil }
        scheduleDue()
    }

    // ---------- 탭·사진 격자 ----------
    func setTab(_ t: PostTab) {
        guard let p = cur else { return }
        if t == .draft && p.draft == nil { return }
        tab = t
        sel = nil
        if t == .draft && p.dirty {
            let id = p.id
            Task { _ = await self.recheck(id); self.saveNow(id) }
        }
    }

    func pick() {
        if cur?.media.isEmpty == true { coachNext("drop") }
        wake()
        pickFor = curID
        picking = true
    }

    func pickMore() {
        if blocked() { return }
        wake()
        tab = .info
        pickFor = curID
        picking = true
    }

    func msel(_ i: Int) {
        guard let id = curID else { return }
        if let m = mSel, m != i {   // 두 번째로 누른 자리로 옮기기
            edit(id) { p in
                guard m < p.media.count, i < p.media.count else { return }
                let x = p.media.remove(at: m)
                p.media.insert(x, at: i)
                if p.draft != nil { p.mediaChanged = true }
            }
            mSel = nil
        } else {
            mSel = (mSel == i) ? nil : i
        }
    }

    func mdel() {
        if blocked() { return }
        guard let id = curID, let m = mSel, let p = post(id), m < p.media.count else { return }
        let gone = p.media[m]
        edit(id) { q in
            q.media.remove(at: m)
            if q.draft != nil { q.mediaChanged = true }
        }
        mSel = nil
        Disk.removeMedia([gone], keepingFor: posts + bin, loadFailed: loadFailed)
    }

    func feel() {
        if blocked() { return }
        feelFocus += 1
    }

    // ---------- 입력 (화면명세 18장) ----------
    /// 인터뷰 질문 답 (웹 input data-q): 빈 답은 지운다
    func setAnswer(_ q: String, _ v: String) {
        guard let id = curID, let p = post(id) else { return }
        let t = Rules.jsTrim(v)
        if (p.info.answers?[q] ?? "") == t && p.info.answers != nil { return }
        edit(id, soon: true) { x in
            var a = x.info.answers ?? [:]
            a[q] = t.isEmpty ? nil : t
            x.info.answers = a
            if x.draft != nil { x.dirty = true }
        }
    }

    func goQa() { setTab(.info); qaFocus += 1 }

    func setField(_ k: String, _ v: String) {
        guard let id = curID, let p = post(id) else { return }
        let t = Rules.jsTrim(v)
        if p.info[k] == t { return }
        edit(id, soon: true) { q in
            q.info[k] = t
            if q.draft != nil { q.dirty = true }
        }
        if k == "마감일" { scheduleDue() }
    }

    func setRadio(_ k: String, _ v: String) {
        guard let id = curID else { return }
        if k == "채널" { defaults.set(v, forKey: "lastChannel") }   // 다음 새 글도 같은 곳으로
        edit(id) { q in
            q.info[k] = v
            if q.draft != nil { q.dirty = true }
        }
    }

    func toggleChip(_ c: String) {
        guard let id = curID else { return }
        edit(id, soon: true) { q in
            if let i = q.info.chips.firstIndex(of: c) { q.info.chips.remove(at: i) } else { q.info.chips.append(c) }
        }
    }

    // ---------- 초안 화면 ----------
    func prefill(_ s: String) {
        if blocked() { return }
        askText = s
        askFocus += 1
    }

    func blk(_ i: Int) { if sel != i { sel = i } }

    func cut(_ i: Int, text: Bool) {
        if blocked() { return }
        guard let id = curID, let old = post(id)?.draft, i >= 0, i < old.blocks.count else { return }
        var d = old
        if text { d.blocks[i].text = "" } else { d.blocks[i].media = nil }
        if d.blocks[i].text.isEmpty && (d.blocks[i].media ?? 0) == 0 { d.blocks.remove(at: i) }
        d.revision += 1
        sel = nil
        let next = d   // Task 안에서는 var 를 잡지 않음
        Task {
            if await self.recheck(id, with: next) {
                self.edit(id) { q in
                    q.prevDraft = old
                    q.undone = false
                    q.copied = false; q.copiedText = false; q.titleCopied = false   // savedPhotos 는 안 지움 (웹 그대로)
                }
                self.show("뺐어요 · 되돌리기로 다시 살릴 수 있어요")
            } else {
                self.saveNow(id)
            }
        }
    }

    func undo() {
        if blocked() { return }
        guard let id = curID, post(id)?.prevDraft != nil else { return }
        edit(id) { q in
            let d = q.draft
            q.draft = q.prevDraft
            q.prevDraft = d
            q.undone.toggle()
        }
        Task {
            _ = await self.recheck(id)
            self.saveNow(id)
            self.show(self.post(id)?.undone == true ? "한 단계 되돌렸어요" : "다시 앞으로 돌렸어요")
        }
    }

    func forgetStyle() {
        if blocked() { return }
        guard let p = cur else { return }
        var all = styles()
        all.removeValue(forKey: Rules.styleKey(p))
        setJSON(all, "style")
        objectWillChange.send()   // 말투는 @Published 가 아니라 직접 알림
        show("기억한 말투를 지웠어요")
    }

    func cal() {
        if blocked() { return }
        guard let p = cur, let day = Rules.dayDate(p.info["마감일"]) else { return }
        deadline = DeadlineItem(title: Rules.calTitle(p.info), day: day)
    }

    func reelPlay() {
        if blocked() { return }
        playKey += 1
        if let p = cur, let d = p.draft {   // 고른 배경 음악을 미리보기 동안 반복 재생, 끝나면 끔 (웹 reelPlay → musicPlay)
            var total: Double = d.blocks.reduce(0.0) { (a: Double, b: Block) -> Double in a + Reel.secOf(b) }
            if d.hasCard { total += Rules.cardSec(d) }
            let said = voiceURL(p)   // 음성이 있으면 음악은 작게 깔고 함께
            Music.play(Music.of(p), sec: total, volume: said == nil ? 0.5 : 0.15)
            Music.say(said)
        }
    }

    // ---------- 올리기 창 (화면명세 12장, P1-3 '옮기기' → '네이버(인스타)에 올리기') ----------
    func ship() {
        coachNext("ship")
        guard let p = cur, p.draft != nil else { return }
        stepFail = [:]
        pieceOpen = false   // 열 때는 늘 전체 단계부터 (조각 진행은 [한 조각씩 붙이기 (k/N부터)]로 이어짐)
        if !p.dirty || shooting { shipOpen = true; return }   // 촬영 땐 서버 검사 없이 바로 (로그인 오류로 창이 안 뜨지 않게)
        let id = p.id
        Task {   // dirty 면 먼저 다시 검사, 실패하면 오류 상자만
            let ok = await self.recheck(id)
            self.saveNow(id)
            if ok && self.curID == id { self.shipOpen = true }
        }
    }

    func closeShip() { shipOpen = false; pieceOpen = false }

    // ---------- 한 조각씩 붙이기 (P1-4, 웹 shipPieces·pieceGo) ----------
    /// [한 조각씩 붙이기]: 올리기 창 안에서 조각 화면으로. 진행(piece)은 글에 저장돼 다른 앱에 다녀와도 이어진다
    func piece() {
        guard cur?.draft != nil else { return }
        pieceOpen = true
    }

    /// [이전](-1) / [복사하고 다음으로](+1). 복사하면 네이버 블로그 앱으로 넘어간다 (아이폰은 화면 나누기가 없어서)
    func pieceGo(_ dir: Int) {
        guard let p = cur, let d = p.draft else { return }
        let all: [Rules.Piece] = Rules.pieces(d)
        let k: Int = Swift.max(0, Swift.min(p.piece ?? 0, all.count - 1))
        if dir < 0 { edit(p.id) { $0.piece = Swift.max(0, k - 1) }; return }
        let c: Rules.Piece = all[k]
        copyRich(c.text)
        if k == all.count - 1 {
            edit(p.id) { q in
                if c.title { q.titleCopied = true }
                q.piece = 0; q.copiedText = true; q.copied = true
            }
            pieceOpen = false
            show("마지막 조각을 복사했어요 · 붙여넣고 발행한 뒤 글 주소를 넣어 주세요", 5000)
        } else {
            edit(p.id) { q in
                if c.title { q.titleCopied = true }
                q.piece = k + 1
            }
            show("\(c.title ? "제목" : "문단")을 복사했어요 · 네이버에 붙여넣으세요", 2500)
        }
        openNaver()
    }

    /// 서식 포함 복사 (웹 copyRich): 소제목(첫 줄이 30자 이하이고 뒤에 빈 줄)은 굵게. 글자만 받는 앱은 plain 을 쓴다
    func copyRich(_ text: String) {
        func esc(_ x: String) -> String {
            x.replacingOccurrences(of: "&", with: "&amp;").replacingOccurrences(of: "<", with: "&lt;")
                .replacingOccurrences(of: ">", with: "&gt;").replacingOccurrences(of: "\"", with: "&quot;")
        }
        let parts: [String] = text.components(separatedBy: "\n\n")
        let html: String = parts.enumerated().map { pair -> String in
            let i: Int = pair.offset, x: String = pair.element
            let bold: Bool = i == 0 && parts.count > 1 && x.count <= 30 && !x.contains("\n")
            return "<p>" + (bold ? "<b>" + esc(x) + "</b>" : esc(x).replacingOccurrences(of: "\n", with: "<br>")) + "</p>"
        }.joined()
        let item: [String: Any] = ["public.utf8-plain-text": text, "public.html": html]
        UIPasteboard.general.setItems([item], options: [:])
    }

    /// 네이버 블로그 앱 열기 (없으면 웹 글쓰기). 앱 스킴은 열어 보고 안 열리면 웹으로 (Info.plist 등록 불필요)
    func openNaver() {
        let s: Store = self
        guard let app = URL(string: "naverblog://") else { openURL("https://blog.naver.com/GoBlogWrite.naver"); return }
        UIApplication.shared.open(app, options: [:]) { ok in
            if !ok { Task { @MainActor in s.openURL("https://blog.naver.com/GoBlogWrite.naver") } }
        }
    }

    /// 정보 탭 [고치기]: 세부 칸을 펼치고 그리로 (웹 openSet)
    func openSet() {
        guard let p = cur else { return }
        edit(p.id) { $0.openFields = true }
        settingsFocus += 1
    }

    /// 세부 칸 펼침·접힘 기억 (웹 toggle → openFields)
    func setOpenFields(_ v: Bool) {
        guard let p = cur, (p.openFields ?? true) != v else { return }
        edit(p.id) { $0.openFields = v }
    }

    func copyTitle() {
        guard let p = cur, let d = p.draft else { return }
        UIPasteboard.general.string = d.title
        edit(p.id) { $0.titleCopied = true }
        show("제목을 복사했어요 · 네이버 제목 칸에 붙여넣으세요", 4000)
        openNaver()   // 네이버 블로그 앱이 있으면 앱으로, 없으면 웹 글쓰기
    }

    func copyText(confirmed: Bool = false) {
        guard let p = cur, let d = p.draft else { return }
        if Rules.needsCopyConfirm(p.warns) && !confirmed { copyConfirm = true; return }
        let reel = d.isReels, what = reel ? "캡션" : "본문", again = p.copiedText
        UIPasteboard.general.string = reel ? Rules.exportCaption(d, me: igUser) : Rules.exportText(d)
        edit(p.id) { q in q.copiedText = true; q.copied = true }
        show(again ? "\(what)을 다시 복사했어요"
             : reel ? "캡션을 복사했어요 · 인스타 캡션 칸에 붙여넣으세요" : "본문을 복사했어요 · 네이버 본문 칸에 붙여넣으세요", 4000)
    }

    func saveUrl(_ v: String) {
        guard let p = cur else { return }
        let t = Rules.jsTrim(v), reel = p.draft?.isReels == true
        if reel ? !Rules.isInstaURL(t) : !Rules.isNaverURL(t) {
            show(reel ? "인스타 릴스 주소를 넣어 주세요 (instagram.com/…)" : "네이버 블로그 글 주소를 넣어 주세요 (blog.naver.com/…)", 5000)
            return
        }
        let now = nowMs
        // 다른 게시물로 바꿨으면 번호도 새로 찾는다 (성과가 예전 게시물 것이 되지 않게)
        let other = !p.url.isEmpty && Rules.igCode(p.url) != Rules.igCode(t)
        edit(p.id) { q in q.url = t; q.doneAt = now; if other { q.igPosted = nil } }
        scheduleDue()
        let miss = Rules.attachList(p.info).filter { !(p.attached ?? []).contains($0) }   // B-04 가이드 필수 첨부 빠짐
        let msg: String = miss.isEmpty ? "발행 완료로 표시했어요 · 목록의 [발행 완료]에 모여요"
                                       : "발행 완료로 표시했어요 · 가이드 필수 첨부(\(miss.joined(separator: ", ")))를 넣었는지 확인해 주세요"
        let ms = miss.isEmpty ? 4000 : 7000
        show(msg, ms)
        guard igOn, let q = posts.first(where: { $0.id == p.id }), Rules.igHas(q), let token = Keychain.read("igToken") else { return }
        Task {   // 링크를 넣으면 성과도 바로 (2026-12-28 사용자 요청, 웹 saveUrl)
            do {
                let r = try await self.igFetch(token, [q])
                if r.n > 0 { self.show("성과도 불러왔어요 · " + msg, ms) } else { self.show("주소는 저장했어요 · " + r.err, 8000) }
            } catch {
                self.show("주소는 저장했어요 · 성과는 못 불러왔어요: " + ((error as? API.Fail)?.message ?? "잠시 뒤 다시 눌러 주세요"), 8000)
            }
        }
    }

    func copyUrl() {
        guard let p = cur, !p.url.isEmpty else { return }
        UIPasteboard.general.string = p.url
        show("글 주소를 복사했어요", 4000)
    }

    func submit() {
        if blocked() { return }
        guard let p = cur, !p.url.isEmpty, let site = Rules.siteURL(p.info["플랫폼"]) else { return }
        UIPasteboard.general.string = p.url
        show("글 주소를 복사했어요 · 체험단 사이트에서 [리뷰 등록]에 붙여넣으세요", 6000)
        openURL(site)
    }

    func twin() {   // 사진·정보를 그대로 가져와 다른 채널 글을 하나 더 만든다
        if blocked() { return }
        guard let p = cur, let d = p.draft else { return }
        var r = makePost()
        r.media = p.media
        var info = p.info
        info["채널"] = d.isReels ? "블로그" : "인스타"
        r.info = info
        posts.insert(r, at: 0)
        saveNow(r.id)
        pendingOpen = r.id
        shipOpen = false   // 시트가 닫힌 뒤 onDismiss → openPending()
        let ig = info["채널"] == "인스타"
        show("\(ig ? "인스타 릴스" : "블로그 글")용 새 글을 만들었어요 · 아래 [\(ig ? "릴스 초안" : "초안") 만들기]를 누르세요", 5000)
    }

    func openPending() {
        guard let id = pendingOpen else { return }
        pendingOpen = nil
        open(id)
        tab = .info
    }

    func savePhotos() {
        guard let p = cur, p.draft != nil else { return }
        let id = p.id
        stepFail["photo"] = nil
        Task {
            guard await Saver.canSave() else {
                self.failStep("photo", "사진 앱 저장이 꺼져 있어요. 설정 → 먹놀키 → 사진에서 '사진 추가만'을 켜 주세요")
                return
            }
            self.show("사진 위치정보를 지우는 중…", 20000)
            let r = await Saver.exportFiles(p)
            self.show(r.kept > 0 ? "\(r.kept)장은 원본 그대로 저장돼요 (위치정보가 남을 수 있어요)" : "위치정보를 지웠어요", 4000)
            do {
                try await Saver.toPhotos(r.urls)
                if !self.blurredSince(p.media.map { $0.id }) { self.edit(id) { $0.savedPhotos = true } }
            } catch {
                self.failStep("photo", "사진 저장이 막혔어요. 다시 눌러 주세요")
            }
        }
    }

    func reelSave() {
        if blocked() { return }
        guard reelProgress == nil, let p = cur, let d = p.draft else { return }
        if reelMissing(p) { show(missingMsg(p), 8000); return }
        if let gap = voiceGap(p) { failStep("reel", gap, 8000); return }
        let id = p.id
        let sources: [MediaItem?] = d.media.map { dm in p.media.first { $0.id == dm.file }?.local }   // d.media 순서 (기기에 없는 사진은 썸네일로)
        let music: URL? = Music.url(Music.of(p))
        show("릴스 영상을 만드는 중이에요 · 화면을 켜 둔 채 기다려 주세요", 60000)
        pauseVid()   // 뒤에서 줄이던 영상 사본은 멈추고(다음 맞추기 때 다시) 이 일이 먼저
        reelProgress = 0
        stepFail["reel"] = nil
        UIApplication.shared.isIdleTimerDisabled = true
        bgBegin("reel")   // 잠깐 다른 앱을 봐도 영상 만들기가 이어지게 (시간이 다 되면 시스템이 멈춤)
        Task {
            await self.makeReel(id, d, sources: sources, music: music, name: Rules.reelFileName(Rules.titleOf(p)))
            UIApplication.shared.isIdleTimerDisabled = false
            self.reelProgress = nil
            self.bgEnd("reel")
        }
    }

    /// 다른 기기에서 고른 사진·영상은 이 폰에 작은 미리보기만 있어 크게 늘리면 깨지고 영상은 멈춘다 → 릴스를 만들지 않고 안내 (안드로이드 Reel.NO_SRC)
    static let noSrc = "이 릴스의 영상·사진 원본이 이 폰에 없어요 (다른 기기에서 고른 것). 원본이 있는 기기에서 만들거나, 정보 탭에서 이 폰의 사진·영상으로 다시 골라 주세요"
    /// 빠진 원본이 다른 기기가 올린 영상 사본(vr)이면 받는 중 안내 (웹 reelErr 'fetching')
    func missingMsg(_ p: Post) -> String {
        p.media.contains { $0.file.isEmpty && $0.vr == true && $0.gone != true } ? "다른 기기에서 올린 영상을 받는 중이에요. 잠시 뒤 다시 눌러 주세요" : Store.noSrc
    }

    func reelMissing(_ p: Post) -> Bool {
        guard let d = p.draft else { return false }
        return d.blocks.contains { b in
            guard let n = b.media, n >= 1, n <= d.media.count, let m = p.media.first(where: { $0.id == d.media[n - 1].file }) else { return false }
            return m.file.isEmpty || !FileManager.default.fileExists(atPath: Disk.url(m.file).path)
        }
    }

    /// 동기화로 받은 글은 사진 정보만 오고 기기 파일(file)이 비어 있다. 같은 사진 id 를 이 폰의 다른 글([인스타 글 하나 더] 등)이
    /// 파일로 갖고 있으면 그 파일을 같이 쓴다 (안드로이드 Store.heal 과 같게). 바뀐 게 없으면 nil
    func heal(_ p: Post, among all: [Post]) -> Post? {
        guard p.media.contains(where: { $0.file.isEmpty }) else { return nil }
        var have: [String: MediaItem] = [:]
        for q in all where q.id != p.id { for m in q.media where !m.file.isEmpty { have[m.id] = m } }
        var out = p, changed = false
        for (i, m) in p.media.enumerated() where m.file.isEmpty {
            guard let h = have[m.id] else { continue }
            out.media[i].file = h.file
            if out.media[i].thumb == nil { out.media[i].thumb = h.thumb }
            if h.cp == true { out.media[i].cp = true; out.media[i].cpo = h.cpo }   // 받은 영상 사본이면 표시도 같이 (웹 heal)
            changed = true
        }
        return changed ? out : nil
    }

    /// 음성에서 난 오류는 그 문구 그대로 (웹 sayErr)
    func reelMsg(_ e: Error) -> String { (e as? VoiceErr)?.text ?? (e as? API.Fail).map { failMsg($0) } ?? "영상 만들기가 멈췄어요. 화면을 켜 둔 채 다시 눌러 주세요" }

    private func makeReel(_ id: String, _ d: Draft, sources: [MediaItem?], music: URL?, name: String) async {
        let url: URL, voice: URL?
        do {
            voice = try await reelVoice(id)   // 여성·남성인데 아직 없거나 문장이 바뀌었으면 먼저 만든다
            url = try await Reel.makeMP4(d, sources: sources, music: music, voice: voice, name: name, progress: { v in
                Task { @MainActor in self.reelProgress = v }
            })
        } catch {
            let msg = reelMsg(error)
            if curID == id { failStep("reel", msg, 6000) } else { show(msg, 6000) }   // 다른 글 창에 표시하지 않게
            return
        }
        // 만든 영상을 [확인하고 바로 올리기]가 다시 쓴다 (웹 p._reel). Saver 는 파일을 복사해 넣어 원본이 남는다
        igVideo = url
        igDraft = d
        igFor = id
        igFiles = sources.map { $0?.file ?? "" }
        igMusic = music?.path ?? ""
        igVoice = voice?.path ?? ""
        guard await Saver.canSave() else {
            let msg = "사진 앱 저장이 꺼져 있어요. 설정 → 먹놀키 → 사진에서 '사진 추가만'을 켜 주세요"
            if curID == id { failStep("reel", msg) } else { show(msg, 6000) }
            return
        }
        do {
            try await Saver.toPhotos([url])
            if blurredSince(d.media.map { $0.file }) { return }
            edit(id) { $0.savedPhotos = true }
            show("릴스 영상을 저장했어요", 6000)
        } catch {
            if curID == id { failStep("reel", "사진 저장이 막혔어요. 다시 눌러 주세요") } else { show("사진 저장이 막혔어요. 다시 눌러 주세요", 6000) }
        }
    }

    // ---------- 백업 (§5.3) ----------
    func backup() {
        guard !posts.isEmpty else { return }
        do {
            let data = try Backup.make(posts, monthly: monthAll)
            let url = Disk.tempURL(Backup.fileName(Date()))
            try data.write(to: url, options: .atomic)
            share = ShareItem(urls: [url])
            let now = nowMs
            lastBackup = now
            defaults.set(String(now), forKey: "lastBackup")
            show("글 \(posts.count)개를 백업 파일로 받았어요", 4000)
        } catch {
            show("기기 저장 공간이 부족해요. 끝난 글을 지워 주세요", 5000)
        }
    }

    func restore(_ url: URL) {
        guard let data = try? Data(contentsOf: url), let r = try? Backup.merge(data, into: posts) else {
            show("블로그도우미 백업 파일이 아니에요", 5000)
            return
        }
        if let m = Backup.mergeMonthly(data, mine: monthAll), let d = try? JSONEncoder().encode(m) {   // 직접 적은 달별 숫자도 (없던 달만)
            UserDefaults.standard.set(String(decoding: d, as: UTF8.self), forKey: "monthly")
            UserDefaults.standard.set(String(nowMs), forKey: "monthlyDirty")   // 불러온 달별 숫자도 내 계정에 (웹 monthlySet)
            pushSoon()
        }
        var failed = false
        for p in r.changed {   // 바뀐 글만 파일로 (updated 는 파일 값 그대로)
            do { try Disk.write(p) } catch { failed = true }
        }
        posts = r.posts
        if r.n > 0 { pushSoon() }   // 불러온 글은 내 계정에도 다시 보낸다
        bin.removeAll { b in r.posts.contains { $0.id == b.id } }   // 백업으로 되살아난 글이 휴지통에도 남아 나중에 지워지지 않게
        scheduleDue()
        if failed { show("기기 저장 공간이 부족해요. 끝난 글을 지워 주세요", 5000); return }
        show(r.n > 0 ? "글 \(r.n)개를 불러왔어요. 사진은 다시 골라 주세요 (사진이 바뀌면 초안을 다시 만들어야 해요)"
             : "새로 불러올 글이 없었어요 (이미 같은 글이 있음)", 5000)
    }

    // ---------- 따라하기 (§5.11) ----------
    func tour() {
        coachDone = []
        coachOff = false   // 끈 기록은 그대로라 앱을 새로 켜면 다시 안 나온다
        defaults.removeObject(forKey: "coachDone")
        if curID != nil { back() }
    }

    func coachNext(_ id: String) {
        guard !coachDone.contains(id) else { return }
        coachDone.insert(id)
        setJSON(Array(coachDone), "coachDone")
    }

    func coachOffNow() {
        coachOff = true
        defaults.set("off", forKey: "coach")
        coachKeep()
        show("따라하기를 껐어요. 목록 오른쪽 위 [?]에서 다시 볼 수 있어요", 4000)
    }

    // ---------- 서버 주소·바깥 열기 ----------
    func setServer(_ v: String) {
        var s = Rules.jsTrim(v)
        while s.hasSuffix("/") { s.removeLast() }
        // 암호화 안 된 http 는 이 폰 시험 서버(localhost·127.0.0.1)만 (안드로이드와 같게)
        guard s.range(of: "^(https://|http://(localhost|127\\.0\\.0\\.1)(:|/|$))", options: [.regularExpression, .caseInsensitive]) != nil,
              let newHost = URL(string: s)?.host?.lowercased() else {
            show("주소는 https:// 로 시작해야 해요", 4000)
            return
        }
        let oldHost: String = API.base.host?.lowercased() ?? ""
        defaults.set(s, forKey: "server")
        server = s
        if newHost != oldHost {   // 보안: 다른 서버로 옮기면 예전 서버의 로그인 쿠키·인스타 토큰을 보내지 않게 지운다 (같은 호스트면 그대로)
            Keychain.write("session", nil)
            Keychain.write("igToken", nil)
            ["igUser", "igAt"].forEach { defaults.removeObject(forKey: $0) }
            igUser = ""
            if let a = cloud.auth {   // 예전 수파베이스에도 이 기기 로그아웃을 알린다 (기다리지 않음, 실패 무시)
                Task { _ = try? await Supa.send(a.conf, "/auth/v1/logout?scope=local", method: "POST", token: a.access_token) }
            }
            clearAuth()   // 동기화 로그인도 이 기기에서만 풀기 (새 서버가 알려 주는 수파베이스로 다시 로그인)
            setConf(nil)
            show("서버가 바뀌어서 다시 로그인해야 해요. 인스타도 다시 연결해 주세요", 6000)
        } else {
            show("서버 주소를 바꿨어요", 4000)
        }
        Task { await self.checkMe() }
    }

    func openGuide() { openURL(API.base.absoluteString + "/guide") }

    func openURL(_ s: String) {
        guard let u = URL(string: s) else { return }
        UIApplication.shared.open(u)
    }
}
