// 인스타 릴스 바로 올리기 (인스타자동등록안_V01.md, 웹 igSetup·igReview·igPost 와 같게).
// 토큰은 이 폰 키체인(Keychain.swift)에만 둔다. 60일짜리라 7일마다 서버를 거쳐 연장. 사람이 영상·캡션을 보고 켜야 올라간다.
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

    /// 앱을 켤 때: 연결한 지 7일 넘었으면 토큰 연장 (실패해도 조용히, 올릴 때 다시 안내)
    func igRefresh() {
        let d = UserDefaults.standard
        guard let token = Keychain.read("igToken"), Date().timeIntervalSince1970 - d.double(forKey: "igAt") > 7 * 86400 else { return }
        Task {
            guard let r = try? await API.json("/api/ig/me", ["token": token, "refresh": true]) else { return }
            if let u = r["username"] as? String { d.set(u, forKey: "igUser") }
            if let t = r["token"] as? String, !t.isEmpty { Keychain.write("igToken", t); d.set(Date().timeIntervalSince1970, forKey: "igAt") }
        }
    }

    /// [확인하고 바로 올리기]: 영상을 만들어(초안이 그대로면 만든 것 재사용) 확인 창을 연다
    func igReview() {
        guard reelProgress == nil, igMsg == nil, let p = cur, let d = p.draft else { return }
        if let v = igVideo, igDraft == d, FileManager.default.fileExists(atPath: v.path) { igReviewOpen = true; return }
        let sources: [MediaItem?] = d.media.map { dm in p.media.first { $0.id == dm.file } }
        let music: URL? = Music.url(Music.of(p))
        show("올릴 영상을 만드는 중이에요 · 화면을 켜 둔 채 기다려 주세요", 60000)
        reelProgress = 0
        stepFail["ig"] = nil
        UIApplication.shared.isIdleTimerDisabled = true
        bgBegin("reel")   // 잠깐 다른 앱을 봐도 이어지게
        Task {
            do {
                let url = try await Reel.makeMP4(d, sources: sources, music: music, name: Rules.reelFileName(p.info), progress: { v in
                    Task { @MainActor in self.reelProgress = v }
                })
                self.igVideo = url
                self.igDraft = d
                self.igReviewOpen = true
                self.show("영상을 만들었어요 · 확인해 주세요")
            } catch {
                self.failStep("ig", "영상 만들기가 멈췄어요. 화면을 켜 둔 채 다시 눌러 주세요", 6000)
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
                let r = try await API.json("/api/ig/check", ["token": token, "caption": Rules.exportCaption(d)])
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

    /// [인스타 성과 불러오기] (R-04): 조회·도달·저장·보내기·평균 시청
    func igStats() {
        guard let p = cur, let mid = p.igPosted, let token = Keychain.read("igToken") else { return }
        let id = p.id
        Task {
            do {
                let r = try await API.json("/api/ig/insights", ["token": token, "ids": [mid]])
                let m = (r["insights"] as? [String: Any])?[mid] as? [String: Any] ?? [:]
                if let e = m["error"] as? String { throw API.Fail(status: 400, message: e + " (토큰을 만들 때 인사이트 권한도 체크해야 해요)") }
                func n(_ k: String) -> Int? { (m[k] as? NSNumber)?.intValue }
                let watch: Double? = (m["ig_reels_avg_watch_time"] as? NSNumber).map { ($0.doubleValue / 100).rounded() / 10 }
                let now = self.nowMs
                self.edit(id) { q in
                    var s = q.stats ?? Stats()
                    s.views = n("views") ?? s.views
                    s.reach = n("reach"); s.saved = n("saved"); s.shares = n("shares")
                    s.watch = (watch ?? 0) > 0 ? watch : nil
                    s.at = now
                    q.stats = s
                }
                self.show("인스타 성과를 불러왔어요")
            } catch {
                self.show((error as? API.Fail)?.message ?? "불러오지 못했어요", 7000)
            }
        }
    }

    /// 확인 창의 [인스타에 올리기] (켬 표시를 확인한 뒤에만 불림)
    func igPost() {
        guard let p = cur, let d = p.draft, let f = igVideo, igMsg == nil else { return }
        guard let token = Keychain.read("igToken") else { show("먼저 인스타를 연결해 주세요"); return }
        igMsg = "영상을 서버로 보내는 중이에요…"
        stepFail["ig"] = nil
        let id = p.id
        let paid = !d.notice.isEmpty && p.info["유형"] != "쿠팡"
        Task {
            do {
                let thumb: Int = Int((Reel.secOf(d.blocks.first ?? Block()) * 500).rounded())   // 표지 = 첫 장면 가운데 (ms)
                let fields = ["token": token, "caption": Rules.exportCaption(d),
                              "ad": d.notice.contains { $0.hasPrefix("[광고]") } ? "1" : "0", "thumb": String(thumb)]
                let r = try await API.upload("/api/ig/reel", fields: fields, file: f, field: "video", mime: "video/mp4")
                let jid = r["job"] as? String ?? ""
                let t0 = Date()
                while true {
                    try await Task.sleep(nanoseconds: 2_500_000_000)
                    let s = try await API.json("/api/job/\(jid)")
                    let st = s["status"] as? String ?? ""
                    if st == "run" {
                        let m = (s["msg"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? "올리는 중이에요"
                        self.igMsg = "\(m) · \(Rules.mmss(Date().timeIntervalSince(t0))) (보통 1~3분)"
                        continue
                    }
                    if st == "error" { throw API.Fail(status: 400, message: s["error"] as? String ?? "올리지 못했어요") }
                    let res = s["result"] as? [String: Any] ?? [:]
                    let url = res["url"] as? String ?? ""
                    let mid = res["id"] as? String ?? ""
                    let now = self.nowMs
                    self.edit(id) { q in
                        if !url.isEmpty { q.url = url }
                        if q.doneAt == nil { q.doneAt = now }
                        if !mid.isEmpty { q.igPosted = mid }
                    }
                    self.scheduleDue()
                    self.igMsg = nil
                    self.igReviewOpen = false
                    self.igVideo = nil
                    try? FileManager.default.removeItem(at: f)
                    if res["already"] as? Bool == true {   // 같은 캡션이 이미 올라가 있으면 서버가 다시 올리지 않음
                        self.show("이미 올라가 있어서 다시 올리지 않았어요 · 게시 완료로 표시했어요", 6000)
                        return
                    }
                    let who = res["username"] as? String ?? ""
                    self.show("@\(who)에 릴스를 올렸어요\(paid ? " · 인스타 앱에서 유료 파트너십 레이블을 켜 주세요" : "")", 8000)
                    return
                }
            } catch {
                if let e = error as? API.Fail, e.status == 401 { self.needLogin = true }
                self.failStep("ig", (error as? API.Fail)?.message ?? "올리지 못했어요", 7000)
                self.igMsg = nil
            }
        }
    }
}
