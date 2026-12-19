// 8.5 묶음: 필수 첨부 체크(B-04)·조회수(G-01)·결과 보고·포트폴리오(G-03)·글 끝 인스타 안내(G-04)·월간 돌아보기(G-05)·
// 첫 장면 훅(R-01)·영상 장면 시작 지점(R-03)·게시 뒤 체크(R-05). 문구와 동작은 웹 app.js 와 같게.
import Foundation
import UIKit

extension Store {
    /// F-02 서버가 요구하는 최소 빌드보다 이 앱이 낮음 (서버 /api/* 모양이 바뀐 경우)
    var tooOld: Bool { (minIOS ?? 0) > AppInfo.build }

    // ---------- 올리기 창 ----------
    func setAttached(_ x: String, _ on: Bool) {
        guard let id = curID else { return }
        edit(id) { q in
            var a = q.attached ?? []
            a.removeAll { $0 == x }
            if on { a.append(x) }
            q.attached = a
        }
    }

    func setAfter(_ k: String, _ on: Bool) {
        guard let id = curID else { return }
        edit(id) { q in
            var a = q.after ?? [:]
            a[k] = on
            q.after = a
        }
    }

    /// 조회수 저장 (숫자만 남김, 비우면 지움)
    func saveViews(_ raw: String) {
        guard let id = curID else { return }
        let v = String(raw.unicodeScalars.filter { CharacterSet.decimalDigits.contains($0) && $0.isASCII })
        let now = nowMs
        edit(id) { q in
            var s = q.stats ?? Stats()
            s.views = v.isEmpty ? nil : Int(v.prefix(15))
            s.at = now
            q.stats = s
        }
        show(v.isEmpty ? "조회수를 지웠어요" : "조회수를 적었어요")
    }

    func copyReport() {
        guard let p = cur else { return }
        UIPasteboard.general.string = Rules.resultReport(p)
        show("결과 보고 문구를 복사했어요 · 업체 문자·카톡에 붙여넣어 보내세요", 5000)
    }

    func copyPortfolio() {
        UIPasteboard.general.string = Rules.portfolio(posts)
        show("최근 리뷰 목록을 복사했어요 · 체험단 신청서에 붙여넣으세요", 5000)
    }

    // ---------- 블로그 글 끝 인스타 안내 (G-04) ----------
    @discardableResult
    func saveMyInsta(_ raw: String) -> Bool {
        var v = Rules.jsTrim(raw)
        if let r = v.range(of: "^https?://(www\\.)?instagram\\.com/", options: .regularExpression) { v.removeSubrange(r) }
        if let r = v.range(of: "[/?].*$", options: .regularExpression) { v.removeSubrange(r) }
        if let r = v.range(of: "^@*", options: .regularExpression) { v.removeSubrange(r) }
        guard v.range(of: "^[A-Za-z0-9._]{1,30}$", options: .regularExpression) != nil else {
            show("인스타 계정 이름을 영문·숫자로 넣어 주세요 (예: @my_food)", 5000)
            return false
        }
        myInsta = "@" + v
        UserDefaults.standard.set(myInsta, forKey: "myInsta")
        show("다음 블로그 초안부터 글 끝에 인스타 안내가 들어가요", 5000)
        return true
    }

    func myInstaOff() {
        myInsta = ""
        UserDefaults.standard.removeObject(forKey: "myInsta")
        show("글 끝 인스타 안내를 껐어요")
    }

    // ---------- 성과 보기 (웹 perfPage): 직접 적는 숫자는 이 폰에만 {ym: {coupang, adpost, apply}} (예전 picked 는 남겨 둠) ----------
    var monthAll: [String: [String: String]] {
        guard let s = UserDefaults.standard.string(forKey: "monthly"), let d = s.data(using: .utf8) else { return [:] }
        return (try? JSONDecoder().decode([String: [String: String]].self, from: d)) ?? [:]
    }

    func choosePerfKind(_ k: String) {
        perfKind = k
        UserDefaults.standard.set(k, forKey: "perfKind")
    }

    /// 성과 보기의 글별 성과 줄 → 시트를 닫고 그 글 열기 (닫으면 성과 보기로 돌아옴)
    func openFromPerf(_ id: String) {
        perfBack = monthOpen
        monthOpen = nil
        Task { try? await Task.sleep(for: .milliseconds(350)); self.open(id) }   // 시트가 내려간 뒤에 밀어 넣기
    }

    func saveMonth(_ ym: String, coupang: String, adpost: String, apply: String) {
        func n(_ s: String) -> String {
            let digits = String(s.unicodeScalars.filter { CharacterSet.decimalDigits.contains($0) && $0.isASCII })
            return String(digits.prefix(15))
        }
        var all = monthAll
        all[ym, default: [:]].merge(["coupang": n(coupang), "adpost": n(adpost), "apply": n(apply)]) { _, new in new }
        if let d = try? JSONEncoder().encode(all) { UserDefaults.standard.set(String(decoding: d, as: UTF8.self), forKey: "monthly") }
        objectWillChange.send()
        show("이달 숫자를 저장했어요")
    }

    // ---------- 릴스: 첫 장면 훅 고르기 (R-01) · 영상 장면 시작 지점 ±1초 (R-03). AI 없이 서버 /api/check 로 다시 검사 ----------
    func pickHook(_ text: String) {
        changeReel { d in if !d.blocks.isEmpty { d.blocks[0].text = text } }
    }

    /// 배경 음악 고르기 (웹 act 'music'): 글에 저장 + 다음 새 글 기본값으로 기억, 그 곡 5초 미리 듣기
    func pickMusic(_ id: String) {
        guard let p = cur else { return }
        UserDefaults.standard.set(id, forKey: "music")
        if p.music != id {
            edit(p.id) { $0.music = id }
            igVideo = nil   // 만들어 둔 영상은 예전 음악 것
            igDraft = nil
        }
        Music.play(id, sec: 5)
    }

    func shiftStart(_ i: Int, by v: Double) {
        changeReel { d in
            guard d.blocks.indices.contains(i) else { return }
            let s = max(0, (d.blocks[i].start ?? 0) + v)
            d.blocks[i].start = s == 0 ? nil : s
        }
    }

    private func changeReel(_ change: (inout Draft) -> Void) {
        guard let p = cur, let old = p.draft, p.job == nil else { return }
        var d = old
        change(&d)
        guard d != old else { return }
        let id = p.id
        Task {
            if await self.recheck(id, with: d) {
                self.edit(id) { q in q.prevDraft = old; q.undone = false }
                self.igVideo = nil   // 만들어 둔 영상은 옛 초안 것 (웹 p._reel = null)
                self.igDraft = nil
            }
        }
    }
}
