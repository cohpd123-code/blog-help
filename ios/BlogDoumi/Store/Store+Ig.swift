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
        show("올릴 영상을 만드는 중이에요 · 화면을 켜 둔 채 기다려 주세요", 60000)
        reelProgress = 0
        stepFail["ig"] = nil
        UIApplication.shared.isIdleTimerDisabled = true
        bgBegin("reel")   // 잠깐 다른 앱을 봐도 이어지게
        Task {
            do {
                let url = try await Reel.makeMP4(d, sources: sources, name: Rules.reelFileName(p.info), progress: { v in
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
                let fields = ["token": token, "caption": Rules.exportCaption(d),
                              "ad": d.notice.contains { $0.hasPrefix("[광고]") } ? "1" : "0"]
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
                    let now = self.nowMs
                    self.edit(id) { q in if !url.isEmpty { q.url = url }; q.doneAt = now }
                    self.scheduleDue()
                    self.igMsg = nil
                    self.igReviewOpen = false
                    self.igVideo = nil
                    try? FileManager.default.removeItem(at: f)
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
