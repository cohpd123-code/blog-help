// 기기 간 동기화·회원 (동기화_앱반영_명세_V01.md, 기준 구현 = 웹 static/sync.js).
// 규칙(무엇을 보내고, 받은 글을 어떻게 합치고, 충돌 때 사본)은 rules.js 의 syncData·syncSig·syncMerge·syncConflict 를 그대로 실행 (이식 안 함).
// 관리 화면은 웹에만. 로그인 표는 키체인 "sbAuth", 계정 id·받은 시각·지운 글은 UserDefaults syncUser·syncSince·syncTomb.
// 토큰·이메일·비밀번호는 출력하지 않는다.
import SwiftUI
import UIKit

/// 회원 정보 (profiles: status pending/approved/suspended/rejected)
struct CloudMe: Equatable {
    var status: String
    var role: String
    var name: String
}

/// 계정 창 안에서 묻는 확인 (처음 로그인·계정 바뀜). 답할 때까지 맞추기를 기다린다
struct CloudAsk {
    let title: String
    let text: String
    let yes: String
    let done: (Bool) -> Void
}

/// 목록 맨 위 상태 줄
struct SyncLineInfo: Equatable {
    let text: String
    let warn: Bool    // 빨간 글자 (오류·승인 대기)
    let wait: Bool    // [자세히]
}

/// 동기화·회원 화면 상태 (Store.cloud 하나로)
struct Cloud {
    var conf: SupaConf? = nil      // /api/me 의 sync (없으면 기능 전부 숨김)
    var auth: SupaAuth? = nil
    var me: CloudMe? = nil
    var adopted = false            // 이 기기 글이 이 계정 것으로 정해짐 (syncUser == 계정 id)
    var busy = false
    var at = 0                     // 마지막으로 맞춘 시각 ms
    var off = false
    var err = ""
    var open = false               // 계정 창 (목록 ⋯ 메뉴)
    var mode = "in"                // in 로그인 | up 가입 | wait 승인 대기 | me 내 계정
    var formErr = ""
    var working = false
    var ask: CloudAsk? = nil
    var fetching: Set<String> = [] // 사진을 받는 중인 글
}

extension Store {
    // ---------- 상태 ----------
    /// 계정 정보가 있고 승인·연결됨 (화면 표시용)
    var cloudOn: Bool { cloud.conf != nil && cloud.auth != nil && cloud.me?.status == "approved" && cloud.adopted }
    /// 실제로 맞추기를 돌려도 되는가 (촬영 모드는 네트워크를 쓰지 않음)
    var canSync: Bool { cloudOn && !shooting }
    var syncShown: Bool { cloud.conf != nil && cloud.auth != nil }

    func syncLine(now: Date) -> SyncLineInfo? {
        guard syncShown else { return nil }
        if cloud.me?.status != "approved" {
            if cloud.me == nil && cloud.off { return SyncLineInfo(text: "오프라인 — 연결되면 맞춰요", warn: false, wait: true) }
            let t = cloud.me?.status == "pending" ? "가입 승인을 기다리는 중이에요" : cloud.me != nil ? "쓸 수 없는 계정이에요" : "계정 확인 중…"
            return SyncLineInfo(text: t, warn: true, wait: true)
        }
        let t: String = cloud.busy ? "맞추는 중…" : cloud.off ? "오프라인 — 연결되면 맞춰요"
            : !cloud.err.isEmpty ? "맞추지 못했어요 — " + cloud.err : cloud.at > 0 ? "동기화됨 · " + Store.ago(cloud.at, now: now) : "맞추기 전"
        return SyncLineInfo(text: t, warn: !cloud.err.isEmpty && !cloud.busy, wait: false)
    }

    static func ago(_ ms: Int, now: Date) -> String {
        let s = now.timeIntervalSince1970 - Double(ms) / 1000
        if s < 60 { return "방금" }
        if s < 3600 { return "\(Int(s / 60))분 전" }
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = TimeZone(identifier: "Asia/Seoul")
        f.dateFormat = "HH:mm"
        return f.string(from: Date(timeIntervalSince1970: Double(ms) / 1000))
    }

    /// 사진 자리 글 (웹 goneMsg)
    func goneMsg(_ m: MediaItem) -> String {
        if m.kind == "영상" { return m.vr == true && m.gone != true && canSync ? "영상을 받는 중…" : "영상은 처음 넣은 기기에 있어요" }
        return m.remote == true && m.gone != true && canSync ? "사진을 받는 중…" : "사진은 처음 넣은 기기에 있어요"
    }

    /// 백업 묶음 안내 (웹 storeHint)
    var storeHint: String {
        if cloudOn { return "글과 줄인 사진·720p 영상 사본은 내 계정에도 보관돼 다른 기기(웹·폰 앱)에서도 릴스를 만들 수 있어요. 원본은 이 기기에만 있어요." }
        return "글은 이 폰에만 있어요. 일주일마다 '파일' 앱(나의 iPhone › 먹놀키)에도 자동으로 저장하지만, 앱을 지우면 함께 지워져요."
            + (cloud.conf != nil ? " ☁️ 로그인하면 다른 기기와 글·사진이 맞춰져요." : "")
            + " 가끔 [백업 받기]로 파일을 받아 카톡 '나에게 보내기'로 보관하세요. 사진은 백업에 들어가지 않아요."
    }

    // ---------- 시작 ----------
    /// 앱을 켤 때 (네트워크 안 씀): 서버 요청에 로그인 표를 붙이게 하고, 저장해 둔 표·주소를 읽는다
    func syncBoot() {
        let s: Store = self
        API.bearer = { await s.sbTok() }
        let d = UserDefaults.standard
        if let j = d.string(forKey: "sbConf"), let c = try? JSONDecoder().decode(SupaConf.self, from: Data(j.utf8)) {
            cloud.conf = SupaConf.valid(c.url, c.key)
        }
        if let j = Keychain.read("sbAuth"), let a = try? JSONDecoder().decode(SupaAuth.self, from: Data(j.utf8)),
           SupaConf.valid(a.conf.url, a.conf.key) != nil {
            cloud.auth = a
        }
        cloud.adopted = cloud.auth != nil && d.string(forKey: "syncUser") == cloud.auth?.user.id
    }

    /// /api/me 가 알려 준 수파베이스. 로그인 표를 받은 곳과 다르면 그 표는 보내지 않고 지운다 (보안)
    func setConf(_ c: SupaConf?) {
        cloud.conf = c
        let d = UserDefaults.standard
        if let c = c, let j = try? JSONEncoder().encode(c) {
            d.set(String(decoding: j, as: UTF8.self), forKey: "sbConf")
        } else {
            d.removeObject(forKey: "sbConf")
        }
        if let c = c, let a = cloud.auth, a.conf != c { clearAuth() }
    }

    /// 서버가 401 을 줬을 때 (웹 api() → showLogin): 본문의 sync 로 로그인 화면, reason pending 이면 승인 대기
    func take401(_ f: API.Fail) {
        if let c = SupaConf.valid(f.syncURL, f.syncKey) { setConf(c) }
        cloud.mode = f.reason == "pending" || cloud.auth != nil ? "wait" : "in"
        cloud.formErr = ""
    }

    /// /api/me 다음 (웹 syncStart): 회원 정보 → 처음이면 이 기기 글 정하기 → 맞추기
    func syncStart() async {
        guard !shooting, cloud.conf != nil, cloud.auth != nil else { return }
        do {
            try await loadMe()
        } catch {
            cloud.off = true
            return
        }
        if cloud.me?.status == "approved" && !cloud.adopted {
            guard await adoptUser() else { return }
        }
        if canSync { syncNow() }
    }

    // ---------- 로그인 표 ----------
    func sbTok() async -> String {
        guard let a = cloud.auth else { return "" }
        if a.expires_at - Int(Date().timeIntervalSince1970) > 60 { return a.access_token }   // 만료 1분 전에 새로
        if let t = tokTask { return await t.value }
        let t = Task { await self.refreshTok() }
        tokTask = t
        let v = await t.value
        tokTask = nil
        return v
    }

    private func refreshTok() async -> String {
        guard let a = cloud.auth else { return "" }
        let body = try? JSONSerialization.data(withJSONObject: ["refresh_token": a.refresh_token])
        do {
            let (d, st) = try await Supa.send(a.conf, "/auth/v1/token?grant_type=refresh_token", method: "POST", body: body)
            guard cloud.auth?.refresh_token == a.refresh_token else { return cloud.auth?.access_token ?? "" }   // 그사이 로그아웃·다른 로그인
            if (200..<300).contains(st) {
                _ = setAuth(Supa.parse(d) as? [String: Any], conf: a.conf)
            } else if st == 400 || st == 401 {
                clearAuth()
                show("로그인이 풀렸어요. 목록 아래 [☁️ 로그인·가입]에서 다시 로그인해 주세요", 6000)
            }
        } catch {}   // 인터넷이 끊겼으면 지금 표로 두고 다음에 다시
        return cloud.auth?.access_token ?? ""
    }

    /// 받은 로그인 표를 키체인에 (표가 없으면 false)
    @discardableResult
    func setAuth(_ j: [String: Any]?, conf: SupaConf) -> Bool {
        guard let j = j, let at = j["access_token"] as? String, !at.isEmpty,
              let rt = j["refresh_token"] as? String, !rt.isEmpty else { return false }
        let u = j["user"] as? [String: Any]
        let now = Int(Date().timeIntervalSince1970)
        let exp: Int = (j["expires_at"] as? NSNumber)?.intValue ?? now + ((j["expires_in"] as? NSNumber)?.intValue ?? 3600)
        let id: String = (u?["id"] as? String) ?? cloud.auth?.user.id ?? ""
        let email: String = (u?["email"] as? String) ?? cloud.auth?.user.email ?? ""
        guard !id.isEmpty else { return false }
        let a = SupaAuth(access_token: at, refresh_token: rt, expires_at: exp, user: SupaUser(id: id, email: email), conf: conf)
        if cloud.auth?.user.id != id { stopSync() }   // 계정이 바뀜: 예전 계정으로 돌던 맞추기를 멈춤
        cloud.auth = a
        if let d = try? JSONEncoder().encode(a) { Keychain.write("sbAuth", String(decoding: d, as: UTF8.self)) }
        if let u = u { coachAcct(id, off: (u["user_metadata"] as? [String: Any])?["coach"] as? String == "off") }
        return true
    }

    /// 따라하기를 끈 것을 로그인한 계정에 기억한다 (웹 coachAcct). 로그인·연장 때마다 부른다
    private func coachAcct(_ uid: String, off: Bool) {
        let ud = UserDefaults.standard
        if let was = ud.string(forKey: "coachUid"), was != uid {   // 다른 계정
            coachDone = []
            coachOff = false
            ud.removeObject(forKey: "coachDone")
            ud.removeObject(forKey: "coach")
        }
        ud.set(uid, forKey: "coachUid")
        let mine: Bool = ud.string(forKey: "coach") == "off"
        if off && !mine {
            coachOff = true
            ud.set("off", forKey: "coach")
        } else if mine && !off {
            coachKeep()
        }
    }

    /// 따라하기를 껐다고 계정에 적기 (웹 coachKeep). 못 적으면 다음 로그인 연장 때 다시
    func coachKeep() {
        guard !shooting, cloud.auth != nil else { return }
        Task { _ = try? await sb("/auth/v1/user", method: "PUT", json: ["data": ["coach": "off"]] as [String: Any]) }
    }

    /// 이 기기에서만 로그아웃 상태로 (글은 그대로)
    func clearAuth() {
        cloud.auth = nil
        cloud.me = nil
        cloud.adopted = false
        cloud.busy = false
        cloud.at = 0
        cloud.off = false
        cloud.err = ""
        pushTask?.cancel()
        stopSync()
        Keychain.write("sbAuth", nil)
    }

    /// 돌던 맞추기를 멈춘다 (로그아웃·계정 바뀜: 예전 계정 글·사진이 새 계정으로 올라가지 않게)
    private func stopSync() {
        syncTask?.cancel()
        syncTask = nil
        vidTask?.cancel()   // 영상 사본 올리기도 (live 가 멈춘 것을 본다)
        vidTask = nil
        syncAgain = false
        syncFull = false
        cloud.busy = false
    }

    // ---------- 수파베이스 부르기 ----------
    func sbRaw(_ path: String, method: String = "GET", body: Data? = nil, type: String = "application/json",
               head: [String: String] = [:], noAuth: Bool = false, uid: String? = nil) async throws -> (Data, Int) {
        let conf: SupaConf? = noAuth ? cloud.conf : (cloud.auth?.conf ?? cloud.conf)
        guard let c = conf else { throw Supa.Fail(status: -1, message: "동기화가 꺼져 있어요") }
        var tok: String? = nil
        if !noAuth && cloud.auth != nil { tok = await sbTok() }
        if let u = uid { try live(u) }   // 표를 받는 사이 로그아웃·다른 계정이 됐으면 보내지 않음
        return try await Supa.send(c, path, method: method, body: body, type: type, token: tok, head: head)
    }

    /// JSON 요청 → JSON 응답 (2xx 가 아니면 웹 sbErr 문구로 throw)
    func sb(_ path: String, method: String = "GET", json: Any? = nil, raw: Data? = nil, noAuth: Bool = false, uid: String? = nil) async throws -> Any? {
        var body: Data? = raw
        if let j = json { body = try? JSONSerialization.data(withJSONObject: j) }
        let (d, st) = try await sbRaw(path, method: method, body: body, noAuth: noAuth, uid: uid)
        let j = Supa.parse(d)
        guard (200..<300).contains(st) else { throw Supa.Fail(status: st, message: Supa.errText(j, st)) }
        return j
    }

    private func rpc(_ fn: String, _ body: Data, uid: String? = nil) async throws -> [String: Any] {
        (try await sb("/rest/v1/rpc/" + fn, method: "POST", raw: body, uid: uid) as? [String: Any]) ?? [:]
    }

    /// 달별 숫자 (웹 syncMonthly, tools/supabase_setup_v5.sql). 고친 게 있으면 서버 값을 먼저 받아, 마지막으로 맞춘 값(monthlyBase)과
    /// 달라진 칸만 push_kv 로 보낸다 — 예전엔 기기 사본 전체(빈 칸 포함)를 보내 다른 기기가 고친 값을 지웠다 (평가V03 P0-4).
    /// 고친 게 없으면 받아서 합친다(서버 칸이 이김). 표가 없거나 실패해도 글 동기화는 그대로 (조용히 다음 번에). 계정이 바뀌면 멈춤
    private func syncMonthly(_ uid: String) async throws {
        let ud = UserDefaults.standard
        func obj(_ s: String?) -> [String: Any] { s.flatMap { try? JSONSerialization.jsonObject(with: Data($0.utf8)) as? [String: Any] } ?? [:] }
        func text(_ o: Any) -> String {
            guard JSONSerialization.isValidJSONObject(o), let d = try? JSONSerialization.data(withJSONObject: o) else { return "{}" }
            return String(decoding: d, as: UTF8.self)
        }
        func clean(_ o: Any) -> [String: Any]? { RulesJS.rawJSON("monthlyClean", "[" + text(o) + "]").map { obj($0) } }
        do {
            let was: String? = ud.string(forKey: "monthlyUid")
            if let w = was, w != uid { ud.removeObject(forKey: "monthlyDirty"); ud.removeObject(forKey: "monthlyBase"); ud.set("{}", forKey: "monthly") }   // 다른 계정 숫자는 올리지 않음
            guard let mine = clean(obj(ud.string(forKey: "monthly"))) else { return }
            let stamp: String? = ud.string(forKey: "monthlyDirty")
            let rows = try await sb("/rest/v1/user_kv?select=data&key=eq.monthly&user_id=eq." + Store.qv(uid), uid: uid) as? [[String: Any]]
            try live(uid)
            guard let server = clean(rows?.first?["data"] ?? [String: Any]()) else { return }
            var now: [String: Any] = server
            if stamp != nil || (was == nil && !mine.isEmpty) {   // 로그인 전에 적은 숫자는 처음 한 번 (빈 서버 칸만 채움)
                let diff = Rules.monthlyDiff(mine, base: ud.string(forKey: "monthlyBase").map { obj($0) }, server: server)
                if !diff.isEmpty {
                    let body = try JSONSerialization.data(withJSONObject: ["p_key": "monthly", "p_data": diff])
                    let out = try await rpc("push_kv", body, uid: uid)
                    now = clean(out) ?? server
                    try live(uid)
                }
            }
            if ud.string(forKey: "monthlyDirty") == stamp,   // 보내는 사이 또 고쳤으면 그 칸은 다음 번에
               let m = RulesJS.rawJSON("monthlyMerge", "[" + text(obj(ud.string(forKey: "monthly"))) + "," + text(now) + "]") {
                ud.set(m, forKey: "monthly")
                ud.set(text(now), forKey: "monthlyBase")
                ud.removeObject(forKey: "monthlyDirty")
            }
            ud.set(uid, forKey: "monthlyUid")
            objectWillChange.send()
        } catch {
            if error is CancellationError || Task.isCancelled { throw error }   // 계정이 바뀜·멈춤만 위로
        }
    }

    /// 맞추기를 시작한 계정 그대로이고 멈추지 않았는지 (아니면 CancellationError)
    private func live(_ uid: String) throws {
        guard cloud.auth?.user.id == uid, !Task.isCancelled else { throw CancellationError() }
    }

    static func qv(_ s: String) -> String {   // 주소 안 값 (웹 encodeURIComponent)
        s.addingPercentEncoding(withAllowedCharacters: CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_.~")) ?? ""
    }

    // ---------- 가입·로그인 (계정 창 버튼) ----------
    func openAccount() {
        cloud.formErr = ""
        cloud.mode = cloud.auth == nil ? "in" : cloud.me?.status == "approved" ? "me" : "wait"
        cloud.open = true
    }

    /// 계정 창 버튼 하나: 도는 동안 버튼을 막고, 실패하면 창 안에 빨간 글
    private func formRun(_ f: () async throws -> Void) async {
        cloud.formErr = ""
        cloud.working = true
        do {
            try await f()
        } catch {
            cloud.formErr = (error as? Supa.Fail)?.message ?? Supa.offline
        }
        cloud.working = false
    }

    private func bad(_ m: String) -> Supa.Fail { Supa.Fail(status: -1, message: m) }

    func signIn(_ email: String, _ pw: String) async {
        await formRun {
            guard let c = cloud.conf else { throw bad("동기화가 꺼져 있어요") }
            let j = try await sb("/auth/v1/token?grant_type=password", method: "POST", json: ["email": Rules.jsTrim(email), "password": pw], noAuth: true)
            guard setAuth(j as? [String: Any], conf: c) else { throw bad("이메일이나 비밀번호가 맞지 않아요") }
            try await afterLogin()
        }
    }

    func signUp(email: String, pw: String, pw2: String, name: String, code: String) async {
        await formRun {
            if pw.utf16.count < 8 { throw bad("비밀번호를 8자 이상으로 해 주세요") }
            if pw != pw2 { throw bad("비밀번호 확인이 달라요") }
            let nm = Rules.jsTrim(name)
            if nm.isEmpty { throw bad("이름을 적어 주세요") }
            guard let c = cloud.conf else { throw bad("동기화가 꺼져 있어요") }
            let j = try await sb("/auth/v1/signup", method: "POST",
                                 json: ["email": Rules.jsTrim(email), "password": pw, "data": ["name": nm]] as [String: Any], noAuth: true)
            guard setAuth(j as? [String: Any], conf: c) else { throw bad("가입은 됐어요. 로그인해 주세요") }
            var msg = ""
            let cd = Rules.jsTrim(code)
            if !cd.isEmpty { msg = try await redeemText(cd) }
            try await afterLogin()
            if !msg.isEmpty {
                cloud.mode = "wait"
                cloud.formErr = msg
            } else {
                show(cloud.me?.status == "approved" ? "가입됐어요 · 이제 글이 다른 기기와 맞춰져요" : "가입 요청을 보냈어요", 5000)
            }
        }
    }

    /// 초대 코드: 맞으면 바로 승인. 5번 틀리면 막히고 관리자 승인을 기다린다 (맞으면 "")
    private func redeemText(_ code: String) async throws -> String {
        let r = try await rpc("redeem_invite", Data("{\"p_code\":\(Supa.quote(code))}".utf8))
        if r["ok"] as? Bool == true { return "" }
        if r["locked"] as? Bool == true { return "코드를 5번 틀려 코드 넣기가 막혔어요. 관리자 승인을 기다려 주세요" }
        if r["blocked"] as? Bool == true { return "쓸 수 없는 계정이에요. 관리자에게 물어봐 주세요" }
        let left: Int = (r["left"] as? NSNumber)?.intValue ?? 0
        return "초대 코드가 맞지 않아요 (남은 횟수 \(max(0, left))번)"
    }

    func redeem(_ code: String) async {
        await formRun {
            let msg = try await redeemText(Rules.jsTrim(code))
            if !msg.isEmpty { cloud.formErr = msg; return }
            show("코드가 맞아요 · 이제 쓸 수 있어요", 4000)
            try await afterLogin()
        }
    }

    func recheckApproval() async {
        await formRun {
            try await afterLogin()
            if cloud.auth != nil && cloud.me?.status != "approved" { cloud.formErr = "아직 승인 전이에요" }
        }
    }

    func changePw(_ a: String, _ b: String) async {
        await formRun {
            if a.utf16.count < 8 { throw bad("비밀번호를 8자 이상으로 해 주세요") }
            if a != b { throw bad("비밀번호 확인이 달라요") }
            _ = try await sb("/auth/v1/user", method: "PUT", json: ["password": a])
            show("비밀번호를 바꿨어요", 4000)
            cloud.open = false
        }
    }

    /// 로그아웃: 이 기기만 (scope=local, 다른 기기 로그인은 그대로). 실패해도 기기에서 지운다
    func signOut() async {
        if cloud.auth != nil { _ = try? await sbRaw("/auth/v1/logout?scope=local", method: "POST") }
        clearAuth()
        cloud.mode = "in"
    }

    /// 계정 창 [지금 맞추기]
    func syncButton() async {
        cloud.open = false
        if let t = syncNow() { await t.value }
        show(!cloud.err.isEmpty ? cloud.err : cloud.off ? "인터넷이 끊겨 있어요" : "맞췄어요")
    }

    func loadMe() async throws {
        guard let a = cloud.auth else { cloud.me = nil; return }
        let rows = (try await sb("/rest/v1/profiles?select=status,role,name&id=eq.\(Store.qv(a.user.id))") as? [[String: Any]]) ?? []
        guard cloud.auth?.user.id == a.user.id else { return }
        if let r = rows.first {
            cloud.me = CloudMe(status: (r["status"] as? String) ?? "", role: (r["role"] as? String) ?? "", name: (r["name"] as? String) ?? "")
        } else {
            cloud.me = nil
        }
    }

    private func afterLogin() async throws {
        try await loadMe()
        if cloud.me?.status == "approved" {
            guard await adoptUser() else { return }
            cloud.open = false
            needLogin = false
            pollAll()
            syncNow(full: true)
        } else {
            cloud.mode = "wait"
        }
    }

    // ---------- 확인 (계정 창 안의 알림) ----------
    func cloudAsk(_ title: String, _ text: String, yes: String) async -> Bool {
        answer(false)   // 남은 질문이 있으면 먼저 닫음
        if !needLogin && !cloud.open { cloud.mode = "me"; cloud.formErr = ""; cloud.open = true }   // 알림은 계정 창(또는 로그인 화면) 안에 뜬다
        return await withCheckedContinuation { (k: CheckedContinuation<Bool, Never>) in
            cloud.ask = CloudAsk(title: title, text: text, yes: yes, done: { v in k.resume(returning: v) })
        }
    }

    func answer(_ v: Bool) {
        guard let a = cloud.ask else { return }
        cloud.ask = nil
        a.done(v)
    }

    /// 처음 로그인: 이 기기 글을 내 계정에 올릴지 묻는다. 다른 계정 글이 있는 기기면 섞이지 않게 백업하고 비운다 (웹 adoptUser)
    func adoptUser() async -> Bool {
        guard let id = cloud.auth?.user.id else { return false }
        let d = UserDefaults.standard
        let prev = d.string(forKey: "syncUser") ?? ""
        if prev == id { cloud.adopted = true; return true }
        let mine: Int = posts.filter { !Rules.isEmpty($0) }.count
        let all: Int = posts.count + bin.count   // 휴지통 글도 다른 계정에 섞이지 않게
        if !prev.isEmpty && all > 0 {
            let ok = await cloudAsk("다른 계정의 글이 있어요",
                                    "이 기기에는 다른 계정의 글이 \(all)개 있어요 (휴지통 포함).\n\n[확인]: 그 글을 백업 파일로 '파일' 앱(나의 iPhone › 먹놀키 › 자동백업)에 저장한 뒤 이 기기에서 비우고, 이 계정 글을 받아요.\n[취소]: 로그아웃해요.",
                                    yes: "확인")
            guard ok, cloud.auth?.user.id == id else { await signOut(); return false }
            let keep: [Post] = posts + bin.map { (b: Post) -> Post in var q = b; q.trashed = nil; return q }   // 휴지통 글도 백업에 (불러오면 보통 글로)
            do {
                try Disk.autoBackup(try Backup.make(keep, monthly: monthAll), name: Backup.fileName(Date()))
            } catch {
                show("백업 파일을 만들지 못해 글을 비우지 않았어요. 폰 저장 공간을 확인해 주세요", 6000)
                await signOut()
                return false
            }
            wipeAll()
            show("다른 계정 글 \(all)개를 '파일' 앱 › 나의 iPhone › 먹놀키 › 자동백업 에 저장하고 비웠어요", 7000)
        } else if mine > 0 {
            let ok = await cloudAsk("내 계정에 올릴까요?",
                                    "이 기기에 있는 글 \(mine)개를 내 계정에 올릴까요?\n올리면 다른 기기에서도 보여요. (원본은 이 기기에 두고, 줄인 사진과 720p 영상 사본만 올려요)\n\n[취소]하면 로그아웃해요.",
                                    yes: "올리기")
            guard ok, cloud.auth?.user.id == id else { await signOut(); return false }
            for i in posts.indices { posts[i].syncDirty = true; posts[i].syncRev = 0; try? Disk.write(posts[i]) }
            for i in bin.indices { bin[i].syncDirty = true; bin[i].syncRev = 0; try? Disk.write(bin[i]) }
        }
        d.set(id, forKey: "syncUser")
        d.set("", forKey: "syncSince")
        d.removeObject(forKey: "syncTomb")
        cloud.adopted = true
        return true
    }

    /// 계정이 바뀐 기기: 글·휴지통·사진 파일을 비운다 (서버에 지움을 알리지 않음)
    private func wipeAll() {
        for id in posts.map({ $0.id }) { removeNow(id) }
        let gone = bin
        bin = []
        for p in gone { Disk.removePost(p.id) }
        Disk.removeMedia(gone.flatMap { $0.media }, keepingFor: posts, loadFailed: loadFailed)
        sweepVoice()
        curID = nil
        sel = nil
        mSel = nil
    }

    // ---------- 고침 표시·지운 글 ----------
    static func sigOf(_ p: Post) -> String? { RulesJS.call("syncSig", [p]) }

    /// 저장할 때마다: 기기 전용 칸(SYNC_SKIP)이 아닌 내용이 바뀌었으면 '안 보낸 수정' (웹 syncMark)
    func syncMark(_ p: inout Post) {
        if p.syncDirty != true, let s = Store.sigOf(p), s != p.syncSig { p.syncDirty = true }
        if p.syncDirty == true && canSync { pushSoon() }
    }

    func pushSoon() {
        pushTask?.cancel()
        pushTask = Task {
            try? await Task.sleep(nanoseconds: 3_000_000_000)
            guard !Task.isCancelled else { return }
            self.syncNow()
        }
    }

    private static func tombs() -> [String: Int] {
        guard let s = UserDefaults.standard.string(forKey: "syncTomb"),
              let v = try? JSONDecoder().decode([String: Int].self, from: Data(s.utf8)) else { return [:] }
        return v
    }

    private static func saveTombs(_ t: [String: Int]) {
        if t.isEmpty { UserDefaults.standard.removeObject(forKey: "syncTomb"); return }
        if let d = try? JSONEncoder().encode(t) { UserDefaults.standard.set(String(decoding: d, as: UTF8.self), forKey: "syncTomb") }
    }

    /// 글 지우기: 서버에 있던 글(syncRev > 0)이면 다른 기기에도 지우라고 알린다 (웹 syncDrop)
    func syncDrop(_ p: Post) {
        guard let r = p.syncRev, r > 0 else { return }
        var t = Store.tombs()
        t[p.id] = r
        Store.saveTombs(t)
        pushSoon()
    }

    // ---------- 맞추기 (지운 글 알리기 → 받기 → 보내기) ----------
    @discardableResult
    func syncNow(full: Bool = false) -> Task<Void, Never>? {
        guard canSync else { return nil }
        if let t = syncTask { syncAgain = true; if full { syncFull = true }; return t }   // 다음 회차에 full 로
        let t = Task { await self.syncRun(full) }
        syncTask = t
        return t
    }

    private func syncRun(_ first: Bool) async {
        guard let uid = cloud.auth?.user.id else { syncTask = nil; return }   // 이 계정으로만 주고받는다
        var full = first
        cloud.busy = true
        do {
            repeat {
                syncAgain = false
                if syncFull { full = true; syncFull = false }
                flushPendingSaves()   // 고치는 중인 글을 먼저 저장해 '안 보낸 수정'으로 (받은 글이 덮지 않게)
                try await pushTombs(uid)   // 지운 글 알리기를 먼저 (받기가 지운 글을 되살리지 않게)
                try await pull(full, uid)
                full = false
                try await pushAll(uid)
                try await syncMonthly(uid)
            } while syncAgain && canSync
            try live(uid)
            cloud.at = nowMs
            cloud.off = false
            cloud.err = ""
            vidRun()   // 영상 사본은 글 맞추기와 따로, 뒤에서 (큰 영상 때문에 글 맞추기가 멈추지 않게)
        } catch {
            if error is CancellationError || Task.isCancelled { return }   // 멈춘 쪽(stopSync)이 상태를 이미 정리함
            let f = error as? Supa.Fail
            cloud.off = f?.status == 0
            cloud.err = f.map { $0.status == 0 ? "" : $0.message } ?? "잠시 뒤 다시 해 주세요"
            if let f = f, f.status == 401 || f.status == 403 || f.message.contains("승인") {   // 정지·승인 취소면 상태 줄에 바로
                Task { try? await self.loadMe() }
            }
        }
        cloud.busy = false
        syncTask = nil
    }

    private func find(_ id: String) -> Post? { posts.first { $0.id == id } ?? bin.first { $0.id == id } }

    static func encodeJSON<T: Encodable>(_ v: T) -> String? {
        let enc = JSONEncoder()
        enc.outputFormatting = .withoutEscapingSlashes
        guard let d = try? enc.encode(v) else { return nil }
        return String(decoding: d, as: UTF8.self)
    }

    static func jsonText(_ v: Any) -> String? {
        guard let d = try? JSONSerialization.data(withJSONObject: v, options: [.fragmentsAllowed]) else { return nil }
        return String(decoding: d, as: UTF8.self)
    }

    static func decodePost(_ v: Any) -> Post? {
        guard let d = try? JSONSerialization.data(withJSONObject: v, options: []) else { return nil }
        return try? JSONDecoder().decode(Post.self, from: d)
    }

    /// 받은 글을 이 앱 모델 모양으로 (모르는 키는 빠지고 기본값이 채워진다) → 비교할 때 같은 모양끼리
    private static func normalized(_ data: [String: Any]) -> Any? {
        guard let p = decodePost(data), let j = encodeJSON(p) else { return nil }
        return Supa.parse(Data(j.utf8))
    }

    /// 받은 글·동기화 표시만 바뀐 글을 그대로 저장 (updated 를 바꾸지 않음 — 웹 putLocal). 휴지통 글(trashed)은 휴지통으로
    func putLocal(_ q: Post) {
        let b = reblur(q)   // 다른 기기의 예전 글이 흐리기 전 사진을 되살리지 않게
        var p: Post = heal(b, among: posts + bin) ?? b
        if b != q { syncMark(&p) }   // 바로잡은 글을 다른 기기에도 · 원본 없이 받은 글도 이 폰의 같은 사진·영상 파일을 쓰게
        if p.trashed == nil {
            if let i = posts.firstIndex(where: { $0.id == p.id }) {
                posts[i] = p
            } else {
                bin.removeAll { $0.id == p.id }
                let i = posts.firstIndex { $0.created < p.created } ?? posts.count
                posts.insert(p, at: i)
            }
        } else {
            if let i = bin.firstIndex(where: { $0.id == p.id }) {
                bin[i] = p
            } else {
                posts.removeAll { $0.id == p.id }
                bin.insert(p, at: 0)
                bin.sort { ($0.trashed ?? 0) > ($1.trashed ?? 0) }
                if curID == p.id { curID = nil; sel = nil; mSel = nil }
            }
        }
        do { try Disk.write(p) } catch { show("기기 저장 공간이 부족해요. 끝난 글을 지워 주세요", 5000) }
    }

    /// 기기에서만 지움 (다른 기기가 지운 글을 받았을 때)
    private func dropLocal(_ id: String) {
        if posts.contains(where: { $0.id == id }) { removeNow(id); return }
        guard let p = bin.first(where: { $0.id == id }) else { return }
        bin.removeAll { $0.id == id }
        Disk.removePost(id)
        Disk.removeMedia(p.media, keepingFor: posts + bin, loadFailed: loadFailed)
        sweepVoice()
    }

    /// 받은 줄 하나 (rules.js syncMerge 가 정한 대로). 바뀌었으면 true
    @discardableResult
    private func takeRow(_ row: [String: Any]) -> Bool {
        guard let id = row["id"] as? String, MediaItem.safeID(id) else { return false }   // 이상한 id 는 받지 않음 (파일 이름에 씀)
        let local: Post? = find(id)
        let rowOnly: [String: Any] = ["id": id, "data": row["data"] ?? NSNull(), "rev": row["rev"] ?? 0, "deleted": row["deleted"] ?? false]
        guard let rj = Store.jsonText(rowOnly) else { return false }
        let lj: String = local.flatMap { Store.encodeJSON($0) } ?? "null"
        guard let out = RulesJS.rawJSON("syncMerge", "[\(lj),\(rj)]"),
              let r = Supa.parse(Data(out.utf8)) as? [String: Any], let op = r["op"] as? String else { return false }
        if op == "put" {
            guard let pv = r["post"], var p = Store.decodePost(pv) else { return false }
            p.syncDirty = false
            p.syncSig = Store.sigOf(p) ?? p.syncSig   // 이 앱 모양으로 다시 잰 내용 (모르는 키 때문에 '고친 글'이 되지 않게)
            putLocal(p)
            if p.id == curID { fetchMedia(p.id) }   // 열어 둔 글에 영상 사본(vr)이 새로 생겼으면 바로 받기
            return true
        }
        if op == "del", local != nil {
            dropLocal(id)
            return true
        }
        return false
    }

    private static func minus2min(_ since: String) -> String {   // 서버 시각 기준 2분 겹쳐 받기 (경계에서 빠지는 글이 없게)
        guard !since.isEmpty else { return "" }
        let t = since.replacingOccurrences(of: "(\\.[0-9]{3})[0-9]+", with: "$1", options: .regularExpression)
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        var d = f.date(from: t)
        if d == nil {
            f.formatOptions = [.withInternetDateTime]
            d = f.date(from: t)
        }
        guard let date = d else { return "" }   // 못 읽으면 처음부터 받는다
        let o = ISO8601DateFormatter()
        o.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return o.string(from: date.addingTimeInterval(-120))
    }

    private func pull(_ full: Bool, _ uid: String) async throws {
        let d = UserDefaults.standard
        let since: String = full ? "" : (d.string(forKey: "syncSince") ?? "")
        let from = Store.minus2min(since)
        var top = since
        var off = 0
        var changed = false
        while true {
            var q = "/rest/v1/posts?select=id,data,rev,deleted,synced_at&user_id=eq.\(Store.qv(uid))"
            if !from.isEmpty { q += "&synced_at=gte." + Store.qv(from) }
            q += "&order=synced_at.asc,id.asc&limit=100&offset=\(off)"
            let rows = (try await sb(q, uid: uid) as? [[String: Any]]) ?? []
            try live(uid)   // 받는 사이 계정이 바뀌었으면 기기에 넣지 않음
            for row in rows {
                if takeRow(row) { changed = true }
                if let s = row["synced_at"] as? String, s > top { top = s }
            }
            if rows.count < 100 { break }
            off += 100
        }
        try live(uid)
        d.set(top, forKey: "syncSince")
        if changed { scheduleDue() }
    }

    private func pushTombs(_ uid: String) async throws {
        for (id, rev) in Store.tombs().sorted(by: { $0.key < $1.key }) {   // 지운 글: 지움 표시도 판 번호 검사를 받는다
            let body = "{\"p_id\":\(Supa.quote(id)),\"p_data\":{\"id\":\(Supa.quote(id))},\"p_updated\":\(nowMs),\"p_deleted\":true,\"p_base_rev\":\(rev)}"
            let r = try await rpc("push_post", Data(body.utf8), uid: uid)
            try live(uid)   // 응답을 기다리는 사이 계정이 바뀌었으면 기기에 넣지 않음
            if r["conflict"] as? Bool == true && r["deleted"] as? Bool != true {
                let row: [String: Any] = ["id": id, "data": r["data"] ?? [String: Any](), "rev": r["rev"] ?? 0, "deleted": false]
                if takeRow(row) { show("다른 기기에서 고친 글이라 지우지 않고 다시 가져왔어요", 6000) }
            }
            var t = Store.tombs()   // 그사이 새로 지운 글이 더해졌을 수 있어 다시 읽는다
            t[id] = nil
            Store.saveTombs(t)
        }
    }

    private func pushAll(_ uid: String) async throws {
        let ids: [String] = (posts + bin).filter { $0.syncDirty == true && !Rules.isEmpty($0) }.map { $0.id }
        for id in ids { try await pushOne(id, uid) }
    }

    private func pushOne(_ id: String, _ uid: String) async throws {
        while true {   // 사진 먼저: 다른 기기가 글을 받았을 때 사진이 이미 있게. 올리는 사이에 사진이 바뀌면(얼굴 흐리게) 그것까지
            let ids = find(id)?.media.map { $0.id }
            try await upMedia(id, uid)
            if find(id)?.media.map({ $0.id }) == ids { break }
        }
        guard let p = find(id) else { return }
        guard let sig = Store.sigOf(p), let data = RulesJS.raw("syncData", [p]) else { throw bad("규칙 엔진이 꺼져 있어 맞추지 못했어요") }
        let body = "{\"p_id\":\(Supa.quote(id)),\"p_data\":\(data),\"p_updated\":\(p.updated),\"p_deleted\":false,\"p_base_rev\":\(p.syncRev ?? 0)}"
        let r = try await rpc("push_post", Data(body.utf8), uid: uid)
        try live(uid)
        if r["ok"] as? Bool == true {
            guard var q = find(id) else { return }
            if let rev = (r["rev"] as? NSNumber)?.intValue { q.syncRev = rev }
            if Store.sigOf(q) == sig { q.syncDirty = false; q.syncSig = sig }   // 보내는 사이에 또 고쳤으면 다음에 한 번 더
            putLocal(q)
            return
        }
        guard r["conflict"] as? Bool == true else { throw bad("동기화 서버 오류예요. 잠시 뒤 다시 해 주세요") }
        // 그사이 다른 기기가 먼저 고침 → 서버 것이 이기고, 이 기기 것은 '(이 기기 사본)' 새 글로 (아무것도 사라지지 않게)
        guard let local = find(id), let lj = Store.encodeJSON(local) else { return }
        let deleted = r["deleted"] as? Bool == true
        var data2: Any = r["data"] ?? [String: Any]()
        if !deleted, var dd = data2 as? [String: Any] {   // 같은 내용인지 이 앱 모양끼리 비교
            dd["id"] = id
            if let n = Store.normalized(dd) { data2 = n }
        }
        let row: [String: Any] = ["id": id, "data": data2, "rev": r["rev"] ?? 0, "deleted": deleted]
        guard let rj = Store.jsonText(row), let out = RulesJS.rawJSON("syncConflict", "[\(lj),\(rj),\(Supa.quote(Rules.uid()))]"),
              let c = Supa.parse(Data(out.utf8)) as? [String: Any] else { throw bad("규칙 엔진이 꺼져 있어 맞추지 못했어요") }
        var copied = false
        if let cv = c["copy"], !(cv is NSNull), var cp = Store.decodePost(cv) {
            cp.job = nil
            cp.trashed = nil
            posts.insert(cp, at: 0)
            try? Disk.write(cp)
            syncAgain = true
            copied = true
        }
        if let kv = c["keep"], !(kv is NSNull), var k = Store.decodePost(kv) {
            k.syncDirty = false
            k.syncSig = Store.sigOf(k) ?? k.syncSig
            putLocal(k)
        } else {
            posts.removeAll { $0.id == id }
            bin.removeAll { $0.id == id }
            Disk.removePost(id)   // 사진 파일은 사본이 같이 쓰므로 지우지 않는다
            if curID == id { curID = nil; sel = nil; mSel = nil }
        }
        if copied {
            show("다른 기기에서 먼저 고친 글이 있어서, 이 기기에서 고친 내용은 \"(이 기기 사본)\" 새 글로 남겼어요. 필요 없는 쪽을 지워 주세요", 9000)
        }
    }

    // ---------- 사진 (보관함 media, 비공개: <계정 id>/<사진 id>.jpg 와 _t.jpg) ----------
    /// dirty = 동기화 칸이 바뀌어 글을 다시 보내야 함 (영상 사본 vr·vo)
    private func setMedia(_ pid: String, _ mid: String, dirty: Bool = false, _ f: (inout MediaItem) -> Void) {
        if let i = posts.firstIndex(where: { $0.id == pid }), let j = posts[i].media.firstIndex(where: { $0.id == mid }) {
            f(&posts[i].media[j])
            if dirty { posts[i].syncDirty = true }
            try? Disk.write(posts[i])
        } else if let i = bin.firstIndex(where: { $0.id == pid }), let j = bin[i].media.firstIndex(where: { $0.id == mid }) {
            f(&bin[i].media[j])
            if dirty { bin[i].syncDirty = true }
            try? Disk.write(bin[i])
        }
    }

    private func upFile(_ uid: String, _ name: String, _ b: Data, type: String = "image/jpeg") async throws {
        let (d, st) = try await sbRaw("/storage/v1/object/media/\(uid)/\(name)", method: "POST", body: b, type: type, head: ["x-upsert": "true"], uid: uid)
        guard (200..<300).contains(st) else {
            let msg = Supa.errText(Supa.parse(d), st)
            throw Supa.Fail(status: st, message: msg.contains("MB") ? msg : "사진을 올리지 못했어요 (\(st))")
        }
    }

    private func getFile(_ uid: String, _ name: String) async throws -> Data? {   // 없으면 nil (없는 파일은 400 안에 404 가 온다)
        let (d, st) = try await sbRaw("/storage/v1/object/authenticated/media/\(uid)/\(name)", uid: uid)
        if (200..<300).contains(st) { return d }
        if st == 400 || st == 404 { return nil }
        throw Supa.Fail(status: st, message: "사진을 받지 못했어요 (\(st))")
    }

    /// 줄인 사진(긴 변 1600, JPEG 0.8)과 썸네일만 올린다. 원본 사진·영상은 올리지 않는다
    private func upMedia(_ id: String, _ uid: String) async throws {
        guard MediaItem.safeID(uid), let p = find(id) else { return }
        for m in p.media where MediaItem.safeID(m.id) {   // 경로에 쓰는 id 는 한 번 더 검사 (rules.js 와 같은 규칙)
            if m.kind == "사진" && !m.file.isEmpty && m.remote != true && m.noUp != true
                && FileManager.default.fileExists(atPath: Disk.url(m.file).path) {
                if let b = try? await MediaTools.jpeg(m, side: 1600, q: 0.8) {
                    try await upFile(uid, m.id + ".jpg", b)
                    setMedia(id, m.id) { $0.remote = true }
                } else {
                    setMedia(id, m.id) { $0.noUp = true }   // 못 읽는 사진은 이 기기에만
                }
            }
            if let t = m.thumb, !t.isEmpty, m.th != true, let b = try? Data(contentsOf: Disk.url(t)) {   // 영상도 썸네일은 올림
                try await upFile(uid, m.id + "_t.jpg", b)
                setMedia(id, m.id) { $0.th = true }
            }
        }
    }

    /// 글을 열 때만: 이 기기에 없는 사진을 받아 둔다 (목록에서는 안 받아 전송량 절약)
    func fetchMedia(_ id: String) {
        guard canSync, !cloud.fetching.contains(id), let p = post(id), let uid = cloud.auth?.user.id, MediaItem.safeID(uid) else { return }
        let need: [MediaItem] = p.media.filter { $0.needFetch }   // cp 사본은 원래 기기가 구간을 바꿔 다시 올렸으면 새로 받음
        guard !need.isEmpty else { return }
        cloud.fetching.insert(id)
        Task {
            do {
                for m in need {
                    if m.kind == "영상" && m.vr == true {   // 영상 720p 사본 (영상공유설계안_V01). 원본과 다른 이름으로 둔다 (썸네일은 아래에서 따로)
                        if let d = try await self.getFile(uid, m.id + ".mp4") {
                            let rel = "media/\(m.id)_cp.mp4"
                            try d.write(to: Disk.url(rel), options: .atomic)
                            let vo = m.vo ?? 0
                            self.setMedia(id, m.id) { x in
                                x.file = rel
                                x.cp = true
                                x.cpo = vo == 0 ? nil : vo
                            }
                        } else {
                            self.setMedia(id, m.id) { $0.gone = true }   // 30일 지나 지워졌다
                        }
                    }
                    if m.remote == true {
                        if let d = try await self.getFile(uid, m.id + ".jpg") {
                            let rel = "media/\(m.id).jpg"
                            try d.write(to: Disk.url(rel), options: .atomic)
                            var nm = m
                            nm.file = rel
                            var thumbRel: String? = m.thumb
                            if thumbRel == nil, let t = try? await MediaTools.jpeg(nm, side: 360, q: 0.72) { thumbRel = try? Disk.writeThumb(t, id: m.id) }
                            let th = thumbRel
                            self.setMedia(id, m.id) { x in
                                x.file = rel
                                if x.thumb == nil { x.thumb = th }
                            }
                            continue
                        }
                        self.setMedia(id, m.id) { $0.gone = true }   // 30일 지나 보관함에서 지워짐 → 썸네일만
                    }
                    if m.th == true && m.thumb == nil, let d = try await self.getFile(uid, m.id + "_t.jpg"), let rel = try? Disk.writeThumb(d, id: m.id) {
                        self.setMedia(id, m.id) { $0.thumb = rel }
                    }
                }
            } catch {}
            self.cloud.fetching.remove(id)
        }
    }

    // ---------- 영상 사본 (영상공유설계안_V01, 웹 vidRun): 다른 기기에서도 릴스를 만들 수 있게 720p·60초 사본을 <계정>/<영상id>.mp4 에 ----------
    /// 맞추기가 끝난 뒤 따로, 한 번에 하나. 이 기기 원본 영상 중 사본이 없거나 구간이 바뀐 것을 하나씩 올리고 vr 을 켜 글을 다시 보낸다
    /// 초안 준비·릴스 만들기가 먼저: 뒤에서 줄이던 사본은 멈춘다. 사본 표시(vr)가 안 켜졌으니 다음 맞추기 때 처음부터 다시
    func pauseVid() { vidTask?.cancel(); vidTask = nil }

    func vidRun() {
        guard vidTask == nil, canSync, let uid = cloud.auth?.user.id, MediaItem.safeID(uid) else { return }
        vidTask = Task {
            await self.vidLoop(uid)
            if !Task.isCancelled { self.vidTask = nil }   // 멈춘 쪽(stopSync)이 이미 비움
        }
    }

    private func vidLoop(_ uid: String) async {
        // 4.8: 예전엔 한 번 실패(화면 뒤로 가서 줄이기가 끊기는 등)로 '못 보냄'이 굳어 다시 올리지 않았다 → 새 버전에서 한 번 풀어 다시 시도
        let build = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? ""
        if UserDefaults.standard.string(forKey: "noUpVReset") != build {
            for p in posts + bin { for m in p.media where m.noUpV == true { setMedia(p.id, m.id) { $0.noUpV = nil } } }
            UserDefaults.standard.set(build, forKey: "noUpVReset")
        }
        for id in (posts + bin).map({ $0.id }) {
            guard let p = find(id), !Rules.isEmpty(p), (p.syncRev ?? 0) > 0 else { continue }   // 글이 먼저 계정에 있어야 (봇이 글에 없는 파일은 하루 뒤 지움)
            for m in p.media where m.kind == "영상" && !m.file.isEmpty && m.cp != true && m.noUpV != true && MediaItem.safeID(m.id) {
                // 초안 준비·릴스 만들기와 겹치면 디코더·메모리가 모자라 앱이 꺼질 수 있어 기다린다 (2026-12-20 안드로이드 초안 튕김, 같은 위험)
                while !preparing.isEmpty || reelProgress != nil { try? await Task.sleep(nanoseconds: 2_000_000_000); if Task.isCancelled { return } }
                guard (try? live(uid)) != nil else { return }
                let url = Disk.url(m.file)
                guard FileManager.default.fileExists(atPath: url.path) else { continue }
                let dur: Double = m.vr == true ? 0 : await Shrink.duration(url)
                let want: Double = (m.vr == true ? (m.vdur ?? 0) : dur) > Rules.VID_MAX ? Rules.vidFrom(find(id)?.draft, m.id) : 0
                if m.vr == true && (m.vo ?? 0) == want { continue }
                do {
                    let b = try await Heavy.run { try await Shrink.run(url, from: want) }
                    try live(uid)
                    try await upFile(uid, m.id + ".mp4", b, type: "video/mp4")
                    try live(uid)
                } catch is CancellationError {
                    return
                } catch {
                    if Task.isCancelled { return }   // 초안·릴스 만들기가 먼저라 멈춘 것 (pauseVid)
                    let f = error as? Supa.Fail, s = error as? Shrink.Fail, st = f?.status ?? 0
                    // 줄이기 실패는 화면이 켜진 채로 세 번 실패해야 멈춤 (화면 뒤로 가면 시스템이 끊어 실패하므로 세지 않고 다음에 다시, 평가V03 P0-2)
                    var shrinkGaveUp = false
                    if s != nil, UIApplication.shared.applicationState == .active {
                        vidFails[m.id, default: 0] += 1
                        shrinkGaveUp = vidFails[m.id, default: 0] >= 3
                    }
                    if shrinkGaveUp || st == 403 || st == 413 || st == 400 {   // 다시 해도 안 되는 것만 멈춤 (매번 다시 줄이지 않게)
                        setMedia(id, m.id) { $0.noUpV = true }
                        show(st == 403 ? "내 계정 보관함(300MB)이 차서 영상 사본을 올리지 못했어요. 오래된 글을 지우면 비워져요"
                             : s?.message ?? "영상 사본을 올리지 못했어요 (\(st))", 7000)
                    }
                    continue   // 잠깐 끊김 등은 다음 맞추기 때 다시
                }
                setMedia(id, m.id, dirty: true) { x in
                    x.vr = true
                    if dur > 0 { x.vdur = dur }
                    x.vo = want > 0 ? want : nil
                }
                pushSoon()
            }
        }
    }

    // ---------- 촬영 모드 (Debug, 네트워크 없이 화면만) ----------
    #if DEBUG
    /// SHOT_LOGIN=1 로그인 창 (force = 서버가 잠긴 로그인 화면) · SHOT_SIGNUP 가입 · SHOT_WAIT 승인 대기 · SHOT_ACCOUNT 내 계정 ·
    /// SHOT_SYNC 목록 맨 위 '☁️ 동기화됨' 줄 · SHOT_GONE 열린 글의 사진이 다른 기기에만 있을 때 (저장하지 않음)
    func shotSync(_ env: [String: String]) {
        let keys = ["SHOT_LOGIN", "SHOT_SIGNUP", "SHOT_WAIT", "SHOT_ACCOUNT", "SHOT_SYNC"]
        if keys.contains(where: { env[$0] != nil }) {
            let c = SupaConf(url: "https://example.supabase.co", key: "sb_publishable_shot")
            cloud.conf = c
            if env["SHOT_WAIT"] != nil || env["SHOT_ACCOUNT"] != nil || env["SHOT_SYNC"] != nil {   // 견본 계정 (키체인에 저장하지 않음)
                cloud.auth = SupaAuth(access_token: "shot", refresh_token: "shot", expires_at: Int(Date().timeIntervalSince1970) + 86_400 * 365,
                                      user: SupaUser(id: "00000000-0000-0000-0000-000000000000", email: "me@example.com"), conf: c)
                let ok = env["SHOT_WAIT"] == nil
                cloud.me = CloudMe(status: ok ? "approved" : "pending", role: "user", name: "견본 회원")
                cloud.adopted = ok
                cloud.at = nowMs
            }
            if let v = env["SHOT_LOGIN"] {
                cloud.mode = "in"
                if v == "force" { needLogin = true } else { cloud.open = true }
            }
            if env["SHOT_SIGNUP"] != nil { cloud.mode = "up"; cloud.open = true }
            if env["SHOT_WAIT"] != nil { cloud.mode = "wait"; cloud.open = true }
            if env["SHOT_ACCOUNT"] != nil { cloud.mode = "me"; cloud.open = true }
        }
        if env["SHOT_GONE"] != nil, let id = curID, let i = posts.firstIndex(where: { $0.id == id }), let d = posts[i].draft {
            posts[i].media = d.media.map { dm in
                MediaItem(id: dm.file, name: dm.file, kind: dm.kind, t: "2026:12:20 12:00:00", file: "", thumb: nil, remote: true)
            }
        }
    }
    #endif
}
