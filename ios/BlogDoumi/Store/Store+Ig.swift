// 인스타 릴스 바로 올리기 (인스타자동등록안_V01.md, 웹 igSetup·igReview·igPost 와 같게).
// 토큰은 이 폰 키체인(Keychain.swift)에만 둔다. EAA 토큰은 만료되지 않고, IG 토큰(60일)은 7일마다 서버를 거쳐 연장. 사람이 영상·캡션을 보고 켜야 올라간다.
import Foundation
import UIKit

extension Store {
    var igOn: Bool { !igUser.isEmpty }

    func igConnect(_ token: String) {
        let t = Rules.jsTrim(token)
        guard !t.isEmpty else { show("토큰을 붙여넣어 주세요"); return }
        Task {
            do {
                let r = try await API.json("/api/ig/me", ["token": t])
                let type = r["type"] as? String ?? ""
                if !type.isEmpty && type.range(of: "BUSINESS|CREATOR", options: [.regularExpression, .caseInsensitive]) == nil {
                    throw API.Fail(status: 400, message: "개인 계정이에요. 인스타 설정에서 프로페셔널 계정(크리에이터)으로 바꿔 주세요")
                }
                let u = r["username"] as? String ?? ""
                let d = UserDefaults.standard
                Keychain.write("igToken", t); d.set(u, forKey: "igUser"); d.set(Date().timeIntervalSince1970, forKey: "igAt")
                // 붙여넣은 토큰이 클립보드에 남아 있을 수 있어 지울지 묻는다 (hasStrings 는 '붙여넣기 허용' 창을 띄우지 않음). 창을 닫기 전에 켠다
                self.igClipAsk = UIPasteboard.general.hasStrings
                self.igUser = u
                self.keepFollowers(r["followers"])
                self.show("@\(u) 계정을 연결했어요", 4000)
            } catch {
                self.show((error as? API.Fail)?.message ?? "연결하지 못했어요", 6000)
            }
        }
    }

    func igOff() {
        Keychain.write("igToken", nil)
        ["igUser", "igAt"].forEach { UserDefaults.standard.removeObject(forKey: $0) }
        igUser = ""
        show("인스타 연결을 끊었어요")
    }

    /// 앱을 켤 때: 연결한 지 7일 넘었으면 토큰 연장 (실패해도 조용히, 올릴 때 다시 안내). 팔로워 수도 이달 숫자에.
    /// 7일이 안 됐어도 오늘 팔로워 수가 없으면 하루 한 번 받는다 (연장 없이, 웹 igRefresh. 평가 V04 주별 팔로워)
    func igRefresh() {
        let d = UserDefaults.standard
        let old = Date().timeIntervalSince1970 - d.double(forKey: "igAt") > 7 * 86400
        let day = Rules.kst(nowMs)
        let got = !(monthAll[String(day.prefix(7))]?[Rules.followKey(Int(day.suffix(2)) ?? 1)] ?? "").isEmpty
        guard !shooting, igAsked != day, let token = Keychain.read("igToken") else { return }
        guard !got || (old && !token.hasPrefix("EAA")) else { return }   // EAA 토큰은 만료가 없어 연장하지 않는다
        igAsked = day
        Task {
            guard let r = try? await API.json("/api/ig/me", ["token": token, "refresh": old]) else { self.igAsked = ""; return }
            guard Keychain.read("igToken") == token else { return }   // 기다리는 동안 연결을 끊었거나 계정을 바꿈
            if let u = r["username"] as? String { d.set(u, forKey: "igUser") }
            if let t = r["token"] as? String, !t.isEmpty { Keychain.write("igToken", t); d.set(Date().timeIntervalSince1970, forKey: "igAt") }
            self.keepFollowers(r["followers"])
        }
    }

    /// 만들어 둔 영상이 이 글의 지금 초안·사진(얼굴 흐리게 포함)·음악·음성으로 만든 것인가. 아니면 다시 쓰지도, 올리지도 않는다 (평가 V04 P0-1)
    func igSame(_ p: Post) -> Bool {
        guard igVideo != nil, igFor == p.id, let d = p.draft, igDraft == d else { return false }
        let files: [String] = d.media.map { dm in p.media.first { $0.id == dm.file }?.local?.file ?? "" }
        let song: String = Music.url(Music.of(p))?.path ?? ""
        let who = Rules.voiceWho(p)   // 음성을 골랐는데 지금 글에 맞는 것이 없으면 다시 만들어야 한다
        return igFiles == files && igMusic == song && (who.isEmpty ? igVoice.isEmpty : igVoice == voiceURL(p)?.path)
    }

    /// [확인하고 바로 올리기]: 영상을 만들어(초안이 그대로면 만든 것 재사용) 확인 창을 연다
    func igReview() {
        guard reelProgress == nil, let p = cur, let d = p.draft else { return }
        if igMsg != nil { show("다른 릴스를 보내는 중이에요 · 잠시 뒤 눌러 주세요", 4000); return }
        if reelMissing(p) { show(missingMsg(p), 8000); return }
        let sources: [MediaItem?] = d.media.map { dm in p.media.first { $0.id == dm.file }?.local }
        let music: URL? = Music.url(Music.of(p))
        if let v = igVideo, igSame(p), FileManager.default.fileExists(atPath: v.path) { igReviewOpen = true; return }
        if let gap = voiceGap(p) { failStep("ig", gap, 8000); return }
        show("올릴 영상을 만드는 중이에요 · 화면을 켜 둔 채 기다려 주세요", 60000)
        pauseVid()
        reelProgress = 0
        stepFail["ig"] = nil
        UIApplication.shared.isIdleTimerDisabled = true
        bgBegin("reel")   // 잠깐 다른 앱을 봐도 이어지게
        let id = p.id
        Task {
            do {
                let voice = try await self.reelVoice(id)
                let url = try await Reel.makeMP4(d, sources: sources, music: music, voice: voice, name: Rules.reelFileName(Rules.titleOf(p)), progress: { v in
                    Task { @MainActor in self.reelProgress = v }
                })
                self.igVideo = url
                self.igDraft = d
                self.igFor = id
                self.igFiles = sources.map { $0?.file ?? "" }
                self.igMusic = music?.path ?? ""
                self.igVoice = voice?.path ?? ""
                if self.shipOpen, let q = self.cur, self.igSame(q) {   // 확인 창은 올리기 창 위에 뜬다
                    self.igReviewOpen = true
                    self.show("영상을 만들었어요 · 확인해 주세요")
                } else {   // 만드는 동안 다른 글로 갔거나 글이 바뀜 → 그 글 캡션·광고 표시와 섞이지 않게 창을 열지 않는다
                    self.show((self.cur.map { $0.id == id && !self.igSame($0) } == true ? "만드는 동안 글이 바뀌었어요" : "'\(self.nameOf(p))' 영상을 만들었어요") + " · 그 글의 올리기 창에서 다시 눌러 주세요", 8000)
                }
            } catch {
                let msg = self.reelMsg(error)
                if self.curID == id { self.failStep("ig", msg, 6000) } else { self.show(msg, 6000) }
            }
            UIApplication.shared.isIdleTimerDisabled = false
            self.reelProgress = nil
            self.bgEnd("reel")
        }
    }

    /// [올라갔는지 확인] (B-05): 올리기가 끊겼을 때 최근 게시물 캡션과 대조
    func igCheck() {
        guard let p = cur, let d = p.draft, let token = Keychain.read("igToken") else { return }
        let id = p.id
        Task {
            do {
                let r = try await API.json("/api/ig/check", ["token": token, "caption": Rules.exportCaption(d, me: self.igUser)])
                guard let f = r["found"] as? [String: Any] else {
                    self.show("최근 게시물에 이 릴스가 없어요. 아직 처리 중이면 1~2분 뒤 다시 확인해 주세요", 6000)
                    return
                }
                let url = f["url"] as? String ?? "", mid = f["id"] as? String ?? "", now = self.nowMs
                self.edit(id) { q in
                    if !url.isEmpty { q.url = url }
                    if !mid.isEmpty { q.igPosted = mid }
                    if q.doneAt == nil { q.doneAt = now }
                }
                self.scheduleDue()
                self.igReviewOpen = false
                self.show("올라가 있어요 · 게시 완료로 표시했어요", 5000)
            } catch {
                self.show((error as? API.Fail)?.message ?? "확인하지 못했어요", 6000)
            }
        }
    }

    /// 성과를 20개씩 불러와 글에 적는다 (웹 igFetch). 링크만 있는 글은 서버가 게시물 번호를 찾아 준다 → (불러온 수, 못 불러온 까닭)
    func igFetch(_ token: String, _ list: [Post]) async throws -> (n: Int, err: String) {
        var n = 0, err = ""
        for i in stride(from: 0, to: list.count, by: 20) {
            let part: [Post] = Array(list[i..<min(i + 20, list.count)])
            let ids: [String] = part.compactMap { ($0.igPosted ?? "").isEmpty ? nil : $0.igPosted }
            let urls: [String] = part.filter { ($0.igPosted ?? "").isEmpty }.map { $0.url }
            let r = try await API.json("/api/ig/insights", ["token": token, "ids": ids, "urls": urls])
            let got = r["insights"] as? [String: Any] ?? [:], found = r["found"] as? [String: Any] ?? [:]
            for x in part {
                let mine: String = x.igPosted ?? ""
                let mid: String = mine.isEmpty ? (found[x.url] as? String ?? "") : mine
                guard !mid.isEmpty, let m = got[mid] as? [String: Any] else {
                    if err.isEmpty { err = "@\(igUser) 계정에서 이 게시물을 못 찾았어요. 릴스의 [⋯] → [링크 복사]로 가져온 주소인지 확인해 주세요" }
                    continue
                }
                guard posts.first(where: { $0.id == x.id })?.url == x.url else { continue }   // 기다리는 동안 주소를 바꿨으면 적지 않는다
                edit(x.id) { q in q.igPosted = mid }
                if let e = m["error"] as? String { err = e + " (토큰을 만들 때 인사이트 권한도 체크해야 해요)"; continue }
                keepInsights(x.id, m)
                n += 1
            }
        }
        return (n, err)
    }

    /// [인스타 성과 불러오기] (R-04): 조회·도달·저장·보내기·평균 시청
    func igStats() {
        guard let p = cur, let token = Keychain.read("igToken") else { return }
        Task {
            do {
                let r = try await self.igFetch(token, [p])
                if r.n > 0 { self.show("인스타 성과를 불러왔어요") } else { self.show(r.err, 7000) }
            } catch {
                self.show((error as? API.Fail)?.message ?? "불러오지 못했어요", 7000)
            }
        }
    }

    /// 인스타 인사이트 한 편(m)을 글 성과에 적고 저장 (igStats·igStatsAll 공통, 웹과 같은 계산)
    private func keepInsights(_ id: String, _ m: [String: Any]) {
        func n(_ k: String) -> Int? { (m[k] as? NSNumber)?.intValue }
        let watch: Double? = (m["ig_reels_avg_watch_time"] as? NSNumber).map { ($0.doubleValue / 100).rounded() / 10 }
        let now = nowMs
        edit(id) { q in
            var s = q.stats ?? Stats()
            s.views = n("views") ?? s.views
            s.reach = n("reach"); s.saved = n("saved"); s.shares = n("shares")
            s.watch = (watch ?? 0) > 0 ? watch : nil
            s.at = now
            q.stats = s
        }
    }

    /// 성과 보기 [릴스 성과 모두 불러오기] (평가 V02 3단계, 웹 igStatsAll): 올린 릴스 성과를 20개씩 한 번에
    func igStatsAll() async {
        guard let token = Keychain.read("igToken") else { show("먼저 인스타를 연결해 주세요"); return }
        do {
            let r = try await igFetch(token, posts.filter { Rules.igHas($0) })
            show(r.n > 0 ? "릴스 \(r.n)편의 성과를 불러왔어요" + (r.err.isEmpty ? "" : " (일부는 못 불러왔어요)") : r.err, 6000)
        } catch {
            show((error as? API.Fail)?.message ?? "불러오지 못했어요", 7000)
        }
    }

    /// 올리기 창 조회수 아래 체크: 인스타 앱에서 유료 파트너십 레이블을 켰음 (켜면 시각 ms, 끄면 0 — 웹 labelOk)
    func setLabelOk(_ on: Bool) {
        guard let id = curID else { return }
        let now = nowMs
        edit(id) {
            $0.labelOk = on ? now : 0
            if !on { $0.after?["label"] = nil }   // 예전 체크(after.label)도 함께 끔
        }
    }

    /// 확인 창의 [인스타에 올리기] (켬 표시를 확인한 뒤에만 불림). 영상을 서버에 보내면 창을 닫고 나머지(1~3분)는 igWatch 가 뒤에서 기다린다 (웹 igPost)
    func igPost() {
        guard let p = cur, let d = p.draft, let f = igVideo, igMsg == nil else { return }
        guard igSame(p) else {
            igReviewOpen = false
            show("글이 바뀌어서 올리지 않았어요 · [확인하고 바로 올리기]를 다시 눌러 주세요", 7000)
            return
        }
        if p.igJob != nil { show("이 릴스는 지금 올리는 중이에요 · 끝나면 알려 드릴게요", 5000); return }
        guard let token = Keychain.read("igToken") else { show("먼저 인스타를 연결해 주세요"); return }
        igMsg = "영상을 서버로 보내는 중이에요…"
        stepFail["ig"] = nil
        let id = p.id
        Task {
            do {
                let bi: Int = max(0, d.blocks.firstIndex { $0.media != nil && $0.media == d.best } ?? 0)   // 표지 = 대표 사진(best) 장면 가운데, 없으면 첫 장면 (웹과 같게)
                let before: Double = d.blocks.prefix(bi).map { Reel.secOf($0) }.reduce(0, +)
                let thumb: Int = Int(((before + Reel.secOf(bi < d.blocks.count ? d.blocks[bi] : Block()) / 2) * 1000).rounded())
                let fields = ["token": token, "caption": Rules.exportCaption(d, me: self.igUser),
                              "ad": d.notice.contains { $0.hasPrefix("[광고]") } ? "1" : "0", "thumb": String(thumb), "keep": "1"]   // keep: 앱이 만든 H.264 는 서버가 다시 압축하지 않음 (화질 회의)
                // 보내는 중 다른 앱으로 바꿔도 끊기지 않게 iOS 에 시간을 더 달라고 한다 (보통 30초 안팎, 평가보고서 V02 1단계)
                let r = try await self.keepAlive("igUpload") {
                    try await API.upload("/api/ig/reel", fields: fields, file: f, field: "video", mime: "video/mp4")
                }
                let jid = r["job"] as? String ?? ""
                if jid.isEmpty { throw API.Fail(status: 200, message: API.statusMessage(200)) }
                let now = self.nowMs
                self.edit(id) { $0.igJob = IgJob(id: jid, at: now) }
                self.igMsg = nil
                self.igReviewOpen = false
                self.show("인스타에 올리는 중이에요 (보통 1~3분) · 다른 글을 써도 돼요. 끝나면 알려 드릴게요", 7000)
                self.igWatch(id)
            } catch {
                if let e = error as? API.Fail, e.status == 401 { self.needLogin = true }
                let msg = (error as? API.Fail)?.message ?? "올리지 못했어요"
                if self.curID == id { self.failStep("ig", msg, 7000) } else { self.igReviewOpen = false; self.show("'\(self.nameOf(p))' 릴스: " + msg, 7000) }
                self.igMsg = nil
            }
        }
    }

    /// 앱이 뒤로 가도 work 가 끝날 때까지 iOS 에 시간을 달라고 한다 (시간이 다 되면 iOS 가 알려 주고 그때 놓아 준다)
    func keepAlive<T>(_ name: String, _ work: () async throws -> T) async rethrows -> T {
        let box = BgTask()
        box.id = UIApplication.shared.beginBackgroundTask(withName: name) { box.end() }
        defer { box.end() }
        return try await work()
    }

    /// 올리기 작업이 끝날 때까지 뒤에서 확인 (앱을 다시 켜도 igJob 이 있으면 pollAll 이 이어서). 웹 igWatch
    func igWatch(_ id: String) {
        let key = "ig:" + id   // 초안 작업 poll 과 같은 표, 키만 다르게
        guard !shooting, post(id)?.igJob != nil, !polling.contains(key) else { return }   // 촬영 모드는 서버에 묻지 않음 ('올리는 중' 글자가 남게)
        polling.insert(key)
        Task {
            await self.igWatchLoop(id)
            self.polling.remove(key)
        }
    }

    private func igWatchLoop(_ id: String) async {
        while let job = post(id)?.igJob {
            try? await Task.sleep(nanoseconds: 3_000_000_000)
            guard post(id)?.igJob == job else { continue }
            let s: [String: Any]
            do {
                s = try await API.json("/api/job/" + job.id)
            } catch {
                let st = (error as? API.Fail)?.status ?? 0
                if st == 401 { needLogin = true }   // 로그인하면 이어서 확인
                if st == 404 || nowMs - job.at > 15 * 60_000 { s = ["status": "lost"] } else { continue }   // 잠깐 끊김 → 계속 기다림
            }
            let st = s["status"] as? String ?? ""
            if st == "run" { continue }
            let res = s["result"] as? [String: Any] ?? [:]
            let done = st == "done", now = nowMs
            edit(id) { q in
                q.igJob = nil
                guard done else { return }
                if let u = res["url"] as? String, !u.isEmpty { q.url = u }
                if q.doneAt == nil { q.doneAt = now }
                if let mid = res["id"] as? String, !mid.isEmpty { q.igPosted = mid }
            }
            guard let p = post(id) else { return }
            let n = Rules.jsTrim(p.info["대상"]), name = n.isEmpty ? "" : "'\(n)' "
            if done {
                scheduleDue()
                if let v = igVideo, igFor == id, igDraft == p.draft { try? FileManager.default.removeItem(at: v); igVideo = nil }   // 올린 영상은 지움
            }
            if st == "error" {
                show("\(name)릴스를 올리지 못했어요: \(s["error"] as? String ?? "")", 9000)
            } else if !done {   // 404·15분 넘음·알 수 없는 답
                show("\(name)릴스 결과를 받지 못했어요 · 올리기 창 ⑤의 [올라갔는지 확인]을 눌러 주세요", 9000)
            } else if res["already"] as? Bool == true {   // 같은 캡션이 이미 올라가 있으면 서버가 다시 올리지 않음
                show("\(name)릴스는 이미 올라가 있어서 다시 올리지 않았어요 · 게시 완료로 표시했어요", 6000)
            } else {
                let who = res["username"] as? String ?? ""
                let paid = !(p.draft?.notice.isEmpty ?? true) && p.info["유형"] != "쿠팡"
                show("@\(who)에 \(name)릴스를 올렸어요\(paid ? " · 인스타 앱에서 유료 파트너십 레이블을 켜 주세요" : "")", 9000)
            }
            return
        }
    }
}

/// 뒤에서 하는 일 표 (keepAlive). 시간이 다 됐을 때와 일이 끝났을 때 두 번 불려도 한 번만 놓는다
@MainActor final class BgTask {
    var id: UIBackgroundTaskIdentifier = .invalid
    func end() {
        guard id != .invalid else { return }
        UIApplication.shared.endBackgroundTask(id)
        id = .invalid
    }
}
