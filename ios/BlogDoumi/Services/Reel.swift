// 릴스 영상 그리기·만들기. 설계 문서 §7.6-5·§8, 서버명세 8.4, 화면명세 10-1.
// 미리보기와 저장 영상이 같은 draw 를 쓴다. 광고 배지는 모든 프레임 맨 마지막에(법적 표시).
// MainActor 아님. UIKit 그리기 함수만 쓴다(그리기 대상은 UIGraphicsPushContext 로 정함).
import UIKit
import AVFoundation
import Combine
import CoreImage

/// 무거운 영상 작업(초안 사진·장면 모음, 릴스 만들기, 영상 사본 줄이기)은 앱 전체에서 하나씩 (디코더·메모리가 겹쳐 꺼지지 않게, 평가V03 P0-2)
actor Heavy {
    static let shared = Heavy()
    private var busy = false
    private var waiting: [CheckedContinuation<Void, Never>] = []
    private func lock() async { if busy { await withCheckedContinuation { waiting.append($0) } } else { busy = true } }
    private func unlock() { if waiting.isEmpty { busy = false } else { waiting.removeFirst().resume() } }
    static func run<T>(_ body: () async throws -> T) async rethrows -> T {
        await shared.lock()
        do { let v = try await body(); await shared.unlock(); return v } catch { await shared.unlock(); throw error }
    }
}

enum Reel {
    struct ReelFail: Error {}

    static let W: CGFloat = 720, H: CGFloat = 1280, u: CGFloat = 2
    private static let dark = UIColor(red: 17.0 / 255.0, green: 17.0 / 255.0, blue: 17.0 / 255.0, alpha: 1)

    // 장면 길이 (웹 b.sec || 2)
    static func secOf(_ b: Block) -> Double {
        let s = b.sec ?? 0
        return (s == 0 || !s.isFinite) ? 2 : s
    }

    // 장면마다 소스 사진 (웹 p.media.find(x => x.id === d.media[b.media - 1]?.file)). 없으면 nil = 검은 배경
    static func sceneSources(_ p: Post) -> [MediaItem?] {
        guard let d = p.draft else { return [] }
        return d.blocks.map { (b: Block) -> MediaItem? in
            guard let n = b.media, n >= 1, n <= d.media.count else { return nil }
            let f = d.media[n - 1].file
            return p.media.first(where: { $0.id == f })?.local   // 기기에 없는 사진·영상은 썸네일로
        }
    }

    // 지금 UIKit 그리기 대상에 720×1280 좌표로 한 프레임. i == d.blocks.count 면 마지막 정보 카드 (웹 reelFrame)
    static func draw(_ d: Draft, scene i: Int, src: CGImage?, isVideo: Bool, t: Double, sec: Double, cx: Double? = nil, tone: [Double]? = nil) {
        dark.setFill()
        UIRectFill(CGRect(x: 0, y: 0, width: W, height: H))
        if i == d.blocks.count { card(d, src: src, t: t, cx: cx ?? 0.5, tone: tone); return }
        // 릴스첫게시_점검보고_V01 (웹 reelFrame): 가로·정사각(가로÷세로 > 0.8)과 메뉴판(whole)은 화면을 꽉 채우고 끝에서 끝까지 천천히 훑는다.
        // 아주 긴 파노라마(가로 2.2배 넘게)만 예전처럼 전체 보기 + 같은 사진을 흐리게 깐 배경
        let b0: Block? = (i >= 0 && i < d.blocks.count) ? d.blocks[i] : nil
        let fit: Bool = src.map { Rules.panoOf(sw: Double($0.width), sh: Double($0.height)) } ?? false
        let pan: Bool = !fit && ((src.map { Rules.wideOf(sw: Double($0.width), sh: Double($0.height)) } ?? false) || b0?.whole == true)
        if let src = src, src.width > 0, src.height > 0 {
            let sw = CGFloat(src.width), sh = CGFloat(src.height)
            let k = CGFloat(t / max(sec, 0.001))
            let q: CGFloat = 1 - CGFloat(min(1, t / 0.4))
            let punch: CGFloat = i == 0 ? 1 + 0.12 * q * q : 1                                  // 첫 장면 0.4초 살짝 다가오며 시작 (1.12배 → 1배)
            let move: CGFloat = (isVideo || pan || sec <= 0 || i == 0) ? 1 : (i % 2 == 1 ? 1.06 - 0.06 * k : 1 + 0.06 * k)   // 사진은 다가가기·물러나기를 번갈아 (6%)
            let aim: Double? = (fit || b0?.whole == true) ? nil : cx
            if let aim = aim {   // 주인공(사람·물고기)을 화면 가운데에 (웹 reelFrame 2026-12-20): 영상은 따라가고, 사진은 화면 폭 6%만 천천히 흐름
                let s: CGFloat = max(W / sw, H / sh) * punch * move
                let dw = sw * s, dh = sh * s
                let drift: CGFloat = isVideo ? 0 : (i % 2 == 1 ? -1 : 1) * (k - 0.5) * 0.06 * W
                let x: CGFloat = min(0, max(W - dw, W / 2 - CGFloat(aim) * dw + drift))
                UIImage(cgImage: src).draw(in: CGRect(x: x, y: (H - dh) / 2, width: dw, height: dh))
            } else if pan && !isVideo {   // 주인공이 없는 가로 사진(풍경)·메뉴판만 끝에서 끝까지 훑음 (처음·끝은 천천히, 장면마다 방향 번갈아). 가로 영상은 가운데 고정
                let s: CGFloat = max(W / sw, H / sh) * punch
                let kk: CGFloat = min(1, max(0, k))
                let e: CGFloat = kk * kk * (3 - 2 * kk)
                let p: CGFloat = i % 2 == 1 ? 1 - e : e                                           // 웹 q
                UIImage(cgImage: src).draw(in: CGRect(x: -(sw * s - W) * p, y: -(sh * s - H) * p, width: sw * s, height: sh * s))
            } else if fit {
                let c: CGFloat = max(W / sw, H / sh) * 1.1
                if let bg = blurred(src) {
                    UIImage(cgImage: bg).draw(in: CGRect(x: (W - sw * c) / 2, y: (H - sh * c) / 2, width: sw * c, height: sh * c))
                }
                UIColor(white: 0, alpha: 0.45).setFill()                                       // 웹 brightness(.55) = 검정 45% 덮기
                UIBezierPath(rect: CGRect(x: 0, y: 0, width: W, height: H)).fill()
                UIColor(white: 0, alpha: 0.25).setFill()
                UIBezierPath(rect: CGRect(x: 0, y: 0, width: W, height: H)).fill()
                let s: CGFloat = W / sw * CGFloat(Rules.FIT_ZOOM) * punch * move
                UIImage(cgImage: src).draw(in: CGRect(x: (W - sw * s) / 2, y: H * CGFloat(Rules.FIT_Y) - sh * s / 2, width: sw * s, height: sh * s))
            } else {
                let s: CGFloat = max(W / sw, H / sh) * punch * move
                UIImage(cgImage: src).draw(in: CGRect(x: (W - sw * s) / 2, y: (H - sh * s) / 2, width: sw * s, height: sh * s))
            }
            toneOn(tone)   // 글자를 얹기 전에
        }
        // 인스타가 위 14%·아래 35%를 가리므로 그 사이에 (웹과 같음: 커버 24%, 자막 26% 또는 60%, 광고 93u)
        let b: Block? = b0
        let sub = b?.text ?? ""
        let cover = i == 0 && !d.title.isEmpty && sub.isEmpty   // 첫 장면은 훅 하나만 크게 (R-01). 훅 자막이 없을 때만 커버 문구
        if cover {
            box(d.title, y: H * 0.24, size: 26, bg: .white, fg: dark)
        }
        let a: CGFloat = i == 0 ? 1 : min(1, CGFloat(t / 0.25))                             // 둘째 장면부터 0.25초 동안 떠오름
        let key = "\(i)|\(sub)|\(d.title)|\(b?.media ?? 0)"
        let at: CGFloat = fit && src != nil
            ? CGFloat(Rules.fitSub(sw: Double(src?.width ?? 1), sh: Double(src?.height ?? 1)))   // 파노라마(전체 보기)만 사진 바로 위 흐린 띠, 훑기는 subY
            : subY(src, cover: cover, key: key)
        let y: CGFloat = H * at + (1 - a) * 12 * u
        let tall: CGFloat = sub.isEmpty ? 0 : say(sub, y: y, a: a, big: i == 0)               // 자막 (첫 장면 훅은 33u 부터)
        if i == 1, let pin = d.pin, !pin.isEmpty {                                            // 둘째 장면 위치 칩: 자막이 위면 아래, 아래면 위
            let up = at > 0.5
            pill("📍 " + pin, y: y + (up ? -1 : 1) * (tall / 2 + 24 * u), a: a)
        }
        if let ad = d.ad, !ad.isEmpty { badge() }                                          // 광고 배지 (맨 위)
    }

    private static let ink = UIColor(red: 0x16 / 255.0, green: 0x18 / 255.0, blue: 0x1B / 255.0, alpha: 1)
    private static let yellow = UIColor(red: 1, green: 0xE1 / 255.0, blue: 0x4D / 255.0, alpha: 1)

    // 화면 아래쪽(45% 아래)은 인스타 오른쪽 버튼 줄(좋아요·댓글)이 가려서 그만큼 폭을 뺀다 (R-03, 웹 SIDE)
    private static func side(_ y: CGFloat) -> CGFloat { y > H * 0.45 ? 44 * u : 0 }

    // 글자를 y 가운데에. 폭이 maxW 를 넘으면 가로로 눌러 넣는다 (canvas fillText 의 maxWidth). maxW <= 0 이면 안 그림
    private static func text(_ s: NSAttributedString, x: CGFloat, y: CGFloat, maxW: CGFloat, center: Bool) {
        guard maxW > 0 else { return }
        let ts = s.size()
        let k: CGFloat = ts.width > maxW ? maxW / ts.width : 1
        let x0: CGFloat = center ? x - ts.width * k / 2 : x
        if k < 1, let g = UIGraphicsGetCurrentContext() {
            g.saveGState(); g.translateBy(x: x0, y: 0); g.scaleBy(x: k, y: 1)
            s.draw(at: CGPoint(x: 0, y: y - ts.height / 2))
            g.restoreGState()
        } else {
            s.draw(at: CGPoint(x: x0, y: y - ts.height / 2))
        }
    }

    // 알파 a 로 묶어 그리기 (canvas globalAlpha: 이모지·그림자까지 함께 옅어짐)
    private static func faded(_ a: CGFloat, _ body: () -> Void) {
        guard let g = UIGraphicsGetCurrentContext() else { body(); return }
        g.saveGState(); g.setAlpha(a); g.beginTransparencyLayer(auxiliaryInfo: nil)
        body()
        g.endTransparencyLayer(); g.restoreGState()
    }

    // ---------- 위치 칩 (웹 pill): 흰 알약 하나 ----------
    private static func pill(_ txt: String, y: CGFloat, a: CGFloat) {
        faded(a) {
            let s = NSAttributedString(string: txt, attributes: [.font: UIFont.systemFont(ofSize: 15 * u, weight: .heavy), .foregroundColor: ink])
            let ww: CGFloat = W - side(y)
            let w: CGFloat = min(ww - 48 * u, s.size().width + 26 * u)
            if let g = UIGraphicsGetCurrentContext() {
                g.saveGState()
                g.setShadow(offset: .zero, blur: 4 * u, color: UIColor(white: 0, alpha: 0.25).cgColor)   // 웹 shadowBlur 8u (say 와 같은 절반 환산)
                UIColor(white: 1, alpha: 0.95).setFill()
                UIBezierPath(roundedRect: CGRect(x: (ww - w) / 2, y: y - 16 * u, width: w, height: 32 * u), cornerRadius: 16 * u).fill()
                g.restoreGState()
            }
            text(s, x: ww / 2, y: y + u, maxW: ww - 64 * u, center: true)
        }
    }

    // ---------- 마지막 정보 카드 2.2초 (웹 reelCard): 마지막 장면 사진을 어둡게 + 노란 띠 + [이름, 값] 줄 ----------
    private static func card(_ d: Draft, src: CGImage?, t: Double, cx: Double, tone: [Double]?) {
        let a: CGFloat = min(1, CGFloat(t / 0.25))
        if let src = src, src.width > 0, src.height > 0 {
            let sw = CGFloat(src.width), sh = CGFloat(src.height), s: CGFloat = max(W / sw, H / sh) * 1.05
            let x: CGFloat = min(0, max(W - sw * s, W / 2 - CGFloat(cx) * sw * s))   // 마지막 장면처럼 주인공을 가운데에
            UIImage(cgImage: src).draw(in: CGRect(x: x, y: (H - sh * s) / 2, width: sw * s, height: sh * s))
            toneOn(tone)
        }
        UIColor(red: 12 / 255.0, green: 13 / 255.0, blue: 15 / 255.0, alpha: 0.62 * a).setFill()
        UIBezierPath(rect: CGRect(x: 0, y: 0, width: W, height: H)).fill()                   // UIRectFill 은 덮어쓰기라 안 씀
        let ad = !(d.ad ?? "").isEmpty
        faded(a) {
            // 위 노란 띠 = 저장 권유(서버 card_head), 아래 흰 알약 = 보내기 권유(cardShare). 웹 reelCard 와 같게 (2026-12-20 11명 회의)
            let none = (d.card ?? []).isEmpty   // 줄이 없으면 띠·알약을 가운데로 모은다
            let top: CGFloat = H * (none ? 0.34 : 0.21), rise: CGFloat = (1 - a) * 12 * u
            let head: String = (d.cardHead ?? "").isEmpty ? (ad ? "저장해 두고 확인하세요" : "가기 전에 저장해 두세요") : d.cardHead!
            var fs: CGFloat = 18
            var hs = NSAttributedString(string: head, attributes: [.font: UIFont.systemFont(ofSize: fs * u, weight: .black), .foregroundColor: ink])
            while fs > 15 && hs.size().width + 28 * u > W - 48 * u {
                fs -= 1
                hs = NSAttributedString(string: head, attributes: [.font: UIFont.systemFont(ofSize: fs * u, weight: .black), .foregroundColor: ink])
            }
            let hw: CGFloat = min(W - 48 * u, hs.size().width + 28 * u)
            UIColor(red: 1, green: 0xE3 / 255.0, blue: 0x8A / 255.0, alpha: 1).setFill()
            UIBezierPath(roundedRect: CGRect(x: (W - hw) / 2, y: top - 17 * u + rise, width: hw, height: 34 * u), cornerRadius: 3 * u).fill()
            text(hs, x: W / 2, y: top + u + rise, maxW: hw - 20 * u, center: true)
            let rows: [[String]] = Array((d.card ?? []).prefix(5))
            let y0: CGFloat = H * 0.30
            let gap: CGFloat = min(40 * u, (H * 0.52 - y0) / CGFloat(max(1, rows.count - 1)))
            let nameAttrs: [NSAttributedString.Key: Any] = [.font: UIFont.systemFont(ofSize: 15 * u, weight: .bold), .foregroundColor: UIColor(white: 1, alpha: 0.65)]
            let valFont = UIFont.systemFont(ofSize: 19 * u, weight: .black)
            let widest: CGFloat = rows.map { NSAttributedString(string: $0.first ?? "", attributes: nameAttrs).size().width }.max() ?? 0
            let vx: CGFloat = max(100 * u, 50 * u + widest)   // 이름이 길어도 값과 겹치지 않게 ('수온·시야' 견본)
            for (j, row) in rows.enumerated() {
                let y: CGFloat = y0 + CGFloat(j) * gap
                text(NSAttributedString(string: row.first ?? "", attributes: nameAttrs), x: 36 * u, y: y, maxW: .greatestFiniteMagnitude, center: false)
                var x: CGFloat = vx
                let r: CGFloat = W - 36 * u - side(y)
                for (part, hi) in Rules.numParts(row.count > 1 ? row[1] : "") {
                    let s = NSAttributedString(string: part, attributes: [.font: valFont, .foregroundColor: hi ? yellow : UIColor.white])
                    text(s, x: x, y: y, maxW: r - x, center: false)
                    x += s.size().width
                }
                UIColor(white: 1, alpha: 0.18).setFill()
                UIBezierPath(rect: CGRect(x: 36 * u, y: y + min(22 * u, gap / 2), width: r - 36 * u, height: max(1, u / 2))).fill()
            }
        }
        if let share = d.cardShare, !share.isEmpty, t > 0.6 {   // 0.6초 뒤 떠오르고 1.4초에 한 번 톡
            let k: CGFloat = min(1, CGFloat((t - 0.6) / 0.25))
            let y: CGFloat = H * ((d.card ?? []).isEmpty ? 0.44 : 0.60) + (1 - k) * 10 * u
            let pop: CGFloat = t > 1.4 && t < 1.8 ? 1 + 0.06 * CGFloat(sin(Double.pi * (t - 1.4) / 0.4)) : 1
            let cx: CGFloat = (W - side(y)) / 2   // pill 이 오른쪽 버튼 줄을 피해 그리는 가운데
            if let g = UIGraphicsGetCurrentContext() {
                g.saveGState(); g.translateBy(x: cx, y: y); g.scaleBy(x: pop, y: pop); g.translateBy(x: -cx, y: -y)
                pill(share, y: y, a: k)
                g.restoreGState()
            } else { pill(share, y: y, a: k) }
        }
        if ad { badge() }                                                                     // [광고] 는 카드 장면에도
    }

    static func frameImage(_ d: Draft, scene i: Int, src: CGImage?, isVideo: Bool, t: Double, sec: Double, width: CGFloat, cx: Double? = nil, tone: [Double]? = nil) -> UIImage {
        let k: CGFloat = width / W
        let r = UIGraphicsImageRenderer(size: CGSize(width: width, height: width * H / W))
        return r.image { ctx in
            ctx.cgContext.scaleBy(x: k, y: k)
            Reel.draw(d, scene: i, src: src, isVideo: isVideo, t: t, sec: sec, cx: cx, tone: tone)
        }
    }

    // ---------- 주인공 따라가기: 그림을 가로 64칸으로 줄여 RGBA 를 Aim 에 넘긴다 (웹 aimSee) ----------
    static func aimSee(_ src: CGImage?, near: Double? = nil) -> Double? {
        guard let src = src, src.width > 0, src.height > 0 else { return nil }
        let frac: Double = min(1, 9.0 / 16 * Double(src.height) / Double(src.width))
        if frac >= 0.95 { return nil }
        guard let px = aimPx(src) else { return nil }
        return Aim.at(Aim.cols(px, w: 64, h: px.count / 256), frac: frac, near: near)
    }

    /// 이 장면의 명암 펴기 값 (웹 toneSee)
    static func toneSee(_ src: CGImage?, video: Bool) -> [Double]? {
        guard let src = src, src.width > 0, src.height > 0, let px = aimPx(src) else { return nil }
        return Aim.tone(px, video: video)
    }

    /// 그린 장면 위에 두 번 덧칠해 (x - b) × g 를 만든다 (웹 toneOn): colorBurn = 어두운 쪽, colorDodge = 밝은 쪽
    private static func toneOn(_ tone: [Double]?) {
        guard let v = tone, v.count == 2 else { return }
        let c: Double = 1 - v[0] / 255
        let all = CGRect(x: 0, y: 0, width: W, height: H)
        UIColor(white: CGFloat(c), alpha: 1).setFill()
        UIRectFillUsingBlendMode(all, .colorBurn)
        UIColor(white: CGFloat(max(0, 1 - 1 / (v[1] * c))), alpha: 1).setFill()
        UIRectFillUsingBlendMode(all, .colorDodge)
    }

    /// 가로 64칸으로 줄인 화소 (RGBA)
    private static func aimPx(_ src: CGImage) -> [UInt8]? {
        let w = 64, h = max(8, Int((64.0 * Double(src.height) / Double(src.width)).rounded()))
        var px = [UInt8](repeating: 0, count: w * h * 4)
        let ok: Bool = px.withUnsafeMutableBytes { buf -> Bool in
            guard let c = CGContext(data: buf.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
                                    space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return false }
            c.interpolationQuality = .high
            c.draw(src, in: CGRect(x: 0, y: 0, width: w, height: h))
            return true
        }
        return ok ? px : nil
    }

    // ---------- 표지 이미지 (옮기기 창 [표지 이미지 저장]) ----------
    // 첫 사진을 꽉 채우고 가운데에 글자(자막과 같은 흰 굵은 글씨 + 검은 테두리). 블로그 1080×1080, 릴스 1080×1920.
    // 릴스에 광고 표시가 있으면 영상과 같은 [광고] 배지를 그대로 넣는다.
    static func coverJPEG(_ text: String, src: CGImage?, reels: Bool, ad: Bool) -> Data? {
        let hh: CGFloat = reels ? H : W                       // 720 기준 좌표 (say 가 W 를 씀) → 1.5배로 1080
        let k: CGFloat = 1080 / W
        let fmt = UIGraphicsImageRendererFormat()
        fmt.scale = 1
        fmt.opaque = true
        let w: CGFloat = Reel.W
        let img = UIGraphicsImageRenderer(size: CGSize(width: 1080, height: hh * k), format: fmt).image { ctx in
            ctx.cgContext.scaleBy(x: k, y: k)
            Reel.dark.setFill()
            UIRectFill(CGRect(x: 0, y: 0, width: w, height: hh))
            if let src = src, src.width > 0, src.height > 0 {
                let sw = CGFloat(src.width), sh = CGFloat(src.height), s: CGFloat = max(w / sw, hh / sh)
                UIImage(cgImage: src).draw(in: CGRect(x: (w - sw * s) / 2, y: (hh - sh * s) / 2, width: sw * s, height: sh * s))
            }
            if !text.isEmpty { Reel.say(text, y: hh / 2, a: 1) }
            if reels && ad { Reel.badge() }
        }
        return img.jpegData(compressionQuality: 0.92)
    }

    static func same(_ x: String, _ y: String) -> Bool {   // 띄어쓰기 무시, 한쪽이 다른 쪽을 포함
        let a = x.filter { !$0.isWhitespace }, b = y.filter { !$0.isWhitespace }
        return a.contains(b) || b.contains(a)
    }

    // ---------- 전체 보기 배경 흐림 (웹 blur(18px)) ----------
    // 회의 결정: 프레임마다 720 크기로 흐리면 느려서, 1/8 크기로 줄인 뒤 흐림(σ 18/8)하고 늘려 그린다 (흐린 그림이라 차이가 안 보임).
    // 사진 장면은 같은 CGImage 가 계속 오므로 마지막 하나를 재사용 → 장면당 한 번. 영상은 프레임마다지만 90×160 이라 가볍다.
    private static let ci = CIContext()
    private static let blurLock = NSLock()
    private static var blurLast: (src: CGImage, out: CGImage)? = nil

    private static func blurred(_ src: CGImage) -> CGImage? {
        blurLock.lock(); defer { blurLock.unlock() }
        if let b = blurLast, b.src === src { return b.out }
        let sw = CGFloat(src.width), sh = CGFloat(src.height), c: CGFloat = max(W / sw, H / sh) * 1.1 / 8
        let w = max(1, Int((sw * c).rounded())), h = max(1, Int((sh * c).rounded()))
        guard let g = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(),
                                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
        g.interpolationQuality = .high
        g.draw(src, in: CGRect(x: 0, y: 0, width: w, height: h))
        guard let small = g.makeImage() else { return nil }
        let img = CIImage(cgImage: small)
        let out = img.clampedToExtent().applyingGaussianBlur(sigma: 18.0 / 8).cropped(to: img.extent)
        guard let cg = ci.createCGImage(out, from: img.extent) else { return nil }
        blurLast = (src, cg)
        return cg
    }

    // ---------- 자막 자리 (릴스고도화안_V02, 웹 subY) ----------
    // 위(26%)·아래(60%) 띠 중 덜 복잡한 쪽. 커버가 있는 첫 장면은 아래. 사진을 18x32 로 줄여(cover)
    // 이웃 칸 밝기 차이 평균으로 복잡함을 잰다. 아래가 위보다 20% 이상 덜 복잡할 때만 아래. 장면마다 한 번 (영상은 첫 프레임).
    private static let calmLock = NSLock()
    private static var calm: [String: CGFloat] = [:]

    private static func subY(_ src: CGImage?, cover: Bool, key: String) -> CGFloat {
        if cover { return 0.60 }
        guard let src = src, src.width > 0, src.height > 0 else { return 0.26 }
        calmLock.lock(); defer { calmLock.unlock() }
        if let y = calm[key] { return y }
        var px = [UInt8](repeating: 0, count: 18 * 32 * 4)
        let y: CGFloat = px.withUnsafeMutableBytes { (raw: UnsafeMutableRawBufferPointer) -> CGFloat in
            guard let g = CGContext(data: raw.baseAddress, width: 18, height: 32, bitsPerComponent: 8, bytesPerRow: 18 * 4,
                                    space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
            else { return 0.26 }
            let sw = CGFloat(src.width), sh = CGFloat(src.height), k = max(18 / sw, 32 / sh)
            g.interpolationQuality = .high
            g.draw(src, in: CGRect(x: (18 - sw * k) / 2, y: (32 - sh * k) / 2, width: sw * k, height: sh * k))
            return calmY(Array(raw.bindMemory(to: UInt8.self)))
        }
        if calm.count > 64 { calm.removeAll() }
        calm[key] = y
        return y
    }

    // 18x32 RGBA 화소(위 줄부터)에서 자막 자리. 위 띠 = 줄 6~10, 아래 띠 = 줄 18~21
    static func calmY(_ px: [UInt8]) -> CGFloat {
        func l(_ j: Int) -> Double { 0.3 * Double(px[j * 4]) + 0.59 * Double(px[j * 4 + 1]) + 0.11 * Double(px[j * 4 + 2]) }
        func busy(_ y0: Int, _ y1: Int) -> Double {
            var sum = 0.0, n = 0
            for y in y0..<y1 { for x in 1..<18 { let j = y * 18 + x; sum += abs(l(j) - l(j - 1)) + abs(l(j) - l(j - 18)); n += 1 } }
            return sum / Double(n)
        }
        return busy(18, 22) < busy(6, 11) * 0.8 ? 0.60 : 0.26
    }

    // ---------- 자막 글씨 (웹 say): 상자 없이 900 굵기 흰 글씨 + 검은 테두리·그림자, 숫자+단위(Rules.numParts)는 노랑 ----------
    // 25u → 21u 까지 줄이고, 그래도 길면 띄어쓰기에서 두 줄(긴 쪽이 가장 짧게), 그래도 넘으면 글자 단위. 자막 높이를 돌려줌 (위치 칩 자리)
    @discardableResult private static func say(_ txt: String, y: CGFloat, a: CGFloat, big: Bool = false) -> CGFloat {
        let ww: CGFloat = W - side(y)
        let maxW: CGFloat = ww - 64 * u
        var size: CGFloat = (big ? 33 : 25) * u
        func font() -> UIFont { UIFont.systemFont(ofSize: size, weight: .black) }
        func wid(_ s: String) -> CGFloat { NSAttributedString(string: s, attributes: [.font: font()]).size().width }
        // 줄 나누기 판단은 한글 한 글자 = 글자 크기 폭으로 (웹 PC 맑은 고딕과 같게). 폰 글꼴은 한글이 좁아 웹은 두 줄인 자막이 한 줄에 작게 들어갔다
        func wide(_ s: String) -> CGFloat {
            var t: CGFloat = 0
            for ch in s {
                let v: UInt32 = ch.unicodeScalars.first?.value ?? 0
                t += (0xAC00...0xD7A3).contains(v) || (0x3131...0x318E).contains(v) ? size : wid(String(ch))
            }
            return t
        }
        while wide(txt) > maxW && size > 21 * u { size -= u }
        var lines = [txt]
        if wide(txt) > maxW {
            let w = txt.components(separatedBy: " ")
            let cut = (1..<max(1, w.count)).map { k in [w[..<k].joined(separator: " "), w[k...].joined(separator: " ")] }
                .min { ($0.map(wide).max() ?? 0) < ($1.map(wide).max() ?? 0) }
            if let cut = cut, (cut.map(wide).max() ?? 0) <= maxW { lines = cut }
            else { lines = Rules.wrapText(txt, max: Double(maxW)) { Double(wide($0)) } }
        }
        let f = font(), lh = size * 1.28
        let shadow = NSShadow()
        shadow.shadowColor = UIColor(white: 0, alpha: 0.55 * a); shadow.shadowBlurRadius = 5 * u; shadow.shadowOffset = .zero
        for (k, line) in lines.enumerated() {
            let yy: CGFloat = y + (CGFloat(k) - CGFloat(lines.count - 1) / 2) * lh
            var x: CGFloat = (ww - wid(line)) / 2
            for (part, hi) in Rules.numParts(line) {
                let stroke = NSAttributedString(string: part, attributes: [.font: f, .strokeColor: UIColor(white: 0, alpha: 0.88 * a),
                                                                           .strokeWidth: 5 * u / size * 100, .shadow: shadow])
                let fill = NSAttributedString(string: part, attributes: [.font: f, .foregroundColor: hi
                    ? UIColor(red: 1, green: 0xE1 / 255.0, blue: 0x4D / 255.0, alpha: a) : UIColor(white: 1, alpha: a)])
                let ts = fill.size()
                stroke.draw(at: CGPoint(x: x, y: yy - ts.height / 2))
                fill.draw(at: CGPoint(x: x, y: yy - ts.height / 2))
                x += ts.width
            }
        }
        return CGFloat(lines.count) * lh
    }

    // ---------- 글자 띠 (서버명세 8.4 수치 그대로) ----------
    private static func box(_ text: String, y: CGFloat, size: CGFloat, bg: UIColor, fg: UIColor) {
        let attrs: [NSAttributedString.Key: Any] = [.font: UIFont.systemFont(ofSize: size * u, weight: .heavy), .foregroundColor: fg]
        let lines: [String] = Rules.wrapText(text, max: Double(W - 56 * u)) { (s: String) -> Double in
            Double(NSAttributedString(string: s, attributes: attrs).size().width)
        }
        let lh: CGFloat = size * 1.35 * u
        for (k, line) in lines.enumerated() {
            let a = NSAttributedString(string: line, attributes: attrs)
            let ts = a.size()
            let w: CGFloat = ts.width + 20 * u
            let yy: CGFloat = y + (CGFloat(k) - CGFloat(lines.count - 1) / 2) * lh
            bg.setFill()
            UIBezierPath(roundedRect: CGRect(x: (W - w) / 2, y: yy - lh / 2, width: w, height: lh), cornerRadius: 6 * u).fill()
            a.draw(at: CGPoint(x: (W - ts.width) / 2, y: yy + u - ts.height / 2))
        }
    }

    private static func badge() {   // 흰 둥근 사각형 (14u, 93u, 44u×24u, 모서리 5u) + '광고' 13u, 중심 (36u, 105.5u)
        UIColor.white.setFill()
        UIBezierPath(roundedRect: CGRect(x: 14 * u, y: 93 * u, width: 44 * u, height: 24 * u), cornerRadius: 5 * u).fill()
        let a = NSAttributedString(string: "광고", attributes: [.font: UIFont.systemFont(ofSize: 13 * u, weight: .heavy), .foregroundColor: dark])
        let ts = a.size()
        a.draw(at: CGPoint(x: 36 * u - ts.width / 2, y: 105.5 * u - ts.height / 2))
    }

    // 녹화 해상도 (웹 recordReel: PC 1080×1920·12Mbps, 폰 720×1280·6Mbps). 아이폰은 메모리 4GB 급 이상(iPhone XS·11 이후, XR·SE2 의 3GB 제외)이고
    // 저전력 모드가 아니면 인스타 권장 1080×1920. 그리기 좌표는 늘 720×1280 이라 1.5배로 늘려 그린다 (글자·도형은 벡터라 선명)
    static var hd: Bool { ProcessInfo.processInfo.physicalMemory >= 3_500_000_000 && !ProcessInfo.processInfo.isLowPowerModeEnabled }

    // ---------- MP4 (H.264, 1080×1920·12Mbps 또는 720×1280·6Mbps, 30fps). 영상 장면은 그 영상의 현장음을 같은 자리에 (R-02) ----------
    // sources 는 d.media 순서(초안 사진 번호 b.media 가 1부터 가리킴, Store.reelSave 와 같음). 못 찾은 사진은 nil.
    // music = 배경 음악 파일(Music.url, 없으면 nil). voice = 영상 처음부터 끝까지에 맞춘 음성 파일(없으면 nil, 있는데 못 넣으면 VoiceErr). progress 는 배경에서 불림(퍼센트가 바뀔 때만).
    static func makeMP4(_ d: Draft, sources: [MediaItem?], music: URL? = nil, voice: URL? = nil, name: String, progress: @escaping @Sendable (Double) -> Void) async throws -> URL {
        try await Heavy.run { try await make(d, sources: sources, music: music, voice: voice, name: name, progress: progress) }
    }

    private static func make(_ d: Draft, sources: [MediaItem?], music: URL?, voice: URL?, name: String, progress: @escaping @Sendable (Double) -> Void) async throws -> URL {
        guard !d.blocks.isEmpty else { throw ReelFail() }
        var said: (url: URL, seg: [[Double]])? = nil
        if let v = voice {   // 그리기 전에 먼저 열어 본다 (1분 그린 뒤에 실패하지 않게)
            do { said = try VoiceSound.loud(v) } catch { throw VoiceErr(text: "음성 파일을 열지 못했어요 · 음성을 다시 만들어 주세요") }
        }
        defer { if let s = said { try? FileManager.default.removeItem(at: s.url.deletingLastPathComponent()) } }
        let url = Disk.tempURL(name)
        let writer = try AVAssetWriter(outputURL: url, fileType: .mp4)
        let big: Bool = hd
        let pw: Int = big ? 1080 : 720, ph: Int = big ? 1920 : 1280
        let zoom: CGFloat = CGFloat(pw) / W
        let settings: [String: Any] = [
            AVVideoCodecKey: AVVideoCodecType.h264, AVVideoWidthKey: pw, AVVideoHeightKey: ph,
            AVVideoCompressionPropertiesKey: [AVVideoAverageBitRateKey: big ? 16_000_000 : 8_000_000, AVVideoExpectedSourceFrameRateKey: 30,   // 릴스화질_회의결과_V01
                                              AVVideoProfileLevelKey: AVVideoProfileLevelH264HighAutoLevel,
                                              AVVideoMaxKeyFrameIntervalKey: 30] as [String: Any]]
        let input = AVAssetWriterInput(mediaType: .video, outputSettings: settings)
        input.expectsMediaDataInRealTime = false
        let attrs: [String: Any] = [
            kCVPixelBufferPixelFormatTypeKey as String: Int(kCVPixelFormatType_32BGRA),
            kCVPixelBufferWidthKey as String: pw, kCVPixelBufferHeightKey as String: ph,
            kCVPixelBufferCGImageCompatibilityKey as String: true,
            kCVPixelBufferCGBitmapContextCompatibilityKey as String: true]
        let adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: input, sourcePixelBufferAttributes: attrs)
        writer.add(input)
        guard writer.startWriting() else { throw ReelFail() }
        writer.startSession(atSourceTime: .zero)
        guard let pool = adaptor.pixelBufferPool else { writer.cancelWriting(); throw ReelFail() }   // startWriting 뒤에만 생김

        let counts: [Int] = d.blocks.map { (b: Block) -> Int in max(0, Int((secOf(b) * 30).rounded())) }
        let cardN: Int = !d.hasCard ? 0 : Int((Rules.CARD_SEC * 30).rounded())   // 마지막 정보 카드 45프레임
        let total: Int = max(1, counts.reduce(0, +) + cardN)
        var frame = 0
        var lastPct = -1
        var clips: [SoundClip] = []   // 영상 장면의 소리 구간 (영상 다 만든 뒤 합침)

        func put(_ i: Int, _ src: CGImage?, _ isVideo: Bool, _ t: Double, _ sec: Double, _ cx: Double?, _ tone: [Double]?) async throws {
            var pb: CVPixelBuffer? = nil
            guard CVPixelBufferPoolCreatePixelBuffer(kCFAllocatorDefault, pool, &pb) == kCVReturnSuccess, let buf = pb else { throw ReelFail() }
            CVPixelBufferLockBaseAddress(buf, [])
            guard let ctx = CGContext(data: CVPixelBufferGetBaseAddress(buf), width: pw, height: ph, bitsPerComponent: 8,
                                      bytesPerRow: CVPixelBufferGetBytesPerRow(buf), space: CGColorSpaceCreateDeviceRGB(),
                                      bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue)
            else { CVPixelBufferUnlockBaseAddress(buf, []); throw ReelFail() }
            ctx.translateBy(x: 0, y: CGFloat(ph)); ctx.scaleBy(x: 1, y: -1)       // UIKit 좌표로
            ctx.scaleBy(x: zoom, y: zoom)                                            // 720×1280 좌표 → 실제 크기
            ctx.interpolationQuality = .high                                         // 사진·영상 늘리고 줄일 때 계단 없이 (화질 회의)
            autoreleasepool {
                UIGraphicsPushContext(ctx); Reel.draw(d, scene: i, src: src, isVideo: isVideo, t: t, sec: sec, cx: cx, tone: tone); UIGraphicsPopContext()
            }
            CVPixelBufferUnlockBaseAddress(buf, [])
            var waited = 0   // 쓰기가 실패하면 준비됨이 영영 안 와서, 상태를 함께 보고 30초까지만 기다린다 (평가 V04: 98% 에서 끝없이 멈춤)
            while !input.isReadyForMoreMediaData {
                guard writer.status == .writing, waited < 6000 else { throw ReelFail() }
                waited += 1
                try await Task.sleep(nanoseconds: 5_000_000)
            }
            guard adaptor.append(buf, withPresentationTime: CMTime(value: CMTimeValue(frame), timescale: 30)) else { throw ReelFail() }
            frame += 1
            let pct = frame * 100 / total
            if pct != lastPct { lastPct = pct; progress(Double(frame) / Double(total)) }
        }

        do {
            var lastSrc: CGImage? = nil   // 마지막 장면 그림 (정보 카드 배경, 영상이면 마지막 프레임)
            var tone: [Double]? = nil     // 장면마다 명암 펴기 값 (정보 카드는 마지막 장면 것)
            var lastCx: Double? = nil     // 그 장면의 주인공 위치 (정보 카드도 같은 곳)
            for (i, b) in d.blocks.enumerated() {
                let sec = secOf(b), n = counts[i]
                var m: MediaItem? = nil
                if let no = b.media, no >= 1, no <= sources.count { m = sources[no - 1] }
                if let m = m, m.kind == "영상" {
                    let at: Double = Double(frame) / 30
                    let r = try await videoScene(m, scene: i, frames: n, sec: sec, start: (b.start ?? 0) - m.clipOff, near: b.x, rate: i == d.blocks.count - 1 ? Rules.SLOW : 1, whole: b.whole == true, side: big ? 1920 : 1280, put: put)
                    lastSrc = r.last
                    lastCx = r.cx
                    tone = r.tone
                    clips.append(SoundClip(url: Disk.url(m.file), from: r.start, len: Double(n) / 30, at: at, rate: i == d.blocks.count - 1 ? Rules.SLOW : 1))
                } else {
                    var src: CGImage? = nil
                    if let m = m { src = await MediaTools.cgImage(m, maxSide: (big ? 1920 : 1280) * 16 / 9) }   // 사진은 한 번만 읽음. 가로 사진을 세로 화면에 꽉 채울 때도 흐리지 않게 긴 변을 넉넉히 (릴스구도점검_V01)
                    let cx = aimSee(src, near: b.x)
                    tone = toneSee(src, video: false)
                    for k in 0..<n { try await put(i, src, false, Double(k) / 30, sec, cx, tone) }
                    lastSrc = src
                    lastCx = cx
                }
            }
            for k in 0..<cardN { try await put(d.blocks.count, lastSrc, false, Double(k) / 30, Rules.CARD_SEC, lastCx, tone) }
        } catch {
            if writer.status == .writing { writer.cancelWriting() }
            throw error
        }
        guard writer.status == .writing else { throw ReelFail() }   // 실패한 뒤 markAsFinished 를 부르면 앱이 꺼진다
        input.markAsFinished()
        await withCheckedContinuation { (c: CheckedContinuation<Void, Never>) in writer.finishWriting { c.resume() } }
        guard writer.status == .completed else { throw ReelFail() }
        if !clips.isEmpty || music != nil || said != nil, let mixed = await addSound(url, clips: clips, music: music, voice: said) {   // 실패하면 소리 없는 영상 그대로
            try? FileManager.default.removeItem(at: url)
            if (try? FileManager.default.moveItem(at: mixed, to: url)) != nil { return url }
            return mixed
        }
        if said != nil { throw VoiceErr(text: "음성을 영상에 넣지 못했어요 · 한 번 더 눌러 주세요") }   // 고른 음성이 빠진 영상은 내지 않는다
        return url
    }

    struct SoundClip { let url: URL; let from: Double; let len: Double; let at: Double; var rate: Double = 1 }   // rate 0.7 = 마지막 컷처럼 화면을 느리게 하면 소리도 같이 늘림

    // 영상만 있는 MP4 에 각 영상 장면의 소리 [from, from+len] 를 장면 시작 시각(at)에 넣어 새 파일로 (R-02 현장음).
    // music 이 있으면 영상 길이만큼 반복해 깔고 볼륨(현장음 있으면 0.25, 사진만이면 0.8, 처음 0.2초 커짐·마지막 1.2초 작아짐, 웹 recordReel).
    // voice 가 있으면 0초부터 그대로 깔고, 말하는 동안 음악·현장음을 0.22배로 (Rules.duckAt).
    // 스피커로 재생하지 않고 파일에만 넣는다. 넣은 소리가 없거나 내보내기가 실패하면 nil
    private static func addSound(_ video: URL, clips: [SoundClip], music: URL?, voice: (url: URL, seg: [[Double]])?) async -> URL? {
        let comp = AVMutableComposition()
        let base = AVURLAsset(url: video)
        guard let vt = try? await base.loadTracks(withMediaType: .video).first,
              let vDur = try? await base.load(.duration),
              let cv = comp.addMutableTrack(withMediaType: .video, preferredTrackID: kCMPersistentTrackID_Invalid),
              (try? cv.insertTimeRange(CMTimeRange(start: .zero, duration: vDur), of: vt, at: .zero)) != nil
        else { return nil }
        var end = CMTime.zero
        var pars: [AVMutableAudioMixInputParameters] = []   // 트랙마다 소리 크기
        let total: Double = CMTimeGetSeconds(vDur), seg = voice?.seg ?? []
        if !clips.isEmpty, let ca = comp.addMutableTrack(withMediaType: .audio, preferredTrackID: kCMPersistentTrackID_Invalid) {
            for c in clips {
                let a = AVURLAsset(url: c.url)
                guard let at = try? await a.loadTracks(withMediaType: .audio).first,
                      let tr = try? await at.load(.timeRange) else { continue }
                // 소리 트랙 끝까지만 (영상 길이보다 소리가 짧은 파일에서 시작 지점이 끝 근처면 넣기가 실패해 장면이 무음이던 것, 릴스구도점검_V01)
                let len = min(c.len * c.rate, CMTimeGetSeconds(tr.end) - c.from)   // 원본에서 가져올 길이 (느린 장면은 len×0.7)
                guard len > 0.05 else { continue }
                let pos = CMTime(seconds: c.at, preferredTimescale: 600)
                if pos > end { ca.insertEmptyTimeRange(CMTimeRange(start: end, end: pos)); end = pos }   // 사진 장면은 무음
                let range = CMTimeRange(start: CMTime(seconds: c.from, preferredTimescale: 600), duration: CMTime(seconds: len, preferredTimescale: 600))
                if (try? ca.insertTimeRange(range, of: at, at: end)) != nil {
                    if c.rate < 1 {   // 화면과 같이 늘림 (웹은 playbackRate 로 소리도 느려짐)
                        let to = CMTime(seconds: len / c.rate, preferredTimescale: 600)
                        ca.scaleTimeRange(CMTimeRange(start: end, duration: range.duration), toDuration: to)
                        end = end + to
                    } else { end = end + range.duration }
                }
            }
            if end == .zero { comp.removeTrack(ca) }   // 현장음을 하나도 못 넣었으면 빈 트랙은 빼기
            else if !seg.isEmpty { pars.append(level(ca, total, Rules.duckMarks(seg)) { Rules.duckAt(seg, $0) }) }
        }
        if let music = music {   // 배경 음악: 못 불러오면 음악 없이
            let ma = AVURLAsset(url: music)
            if let mt = try? await ma.loadTracks(withMediaType: .audio).first,
               let mDur = try? await ma.load(.duration), CMTimeGetSeconds(mDur) > 0.1,
               let cm = comp.addMutableTrack(withMediaType: .audio, preferredTrackID: kCMPersistentTrackID_Invalid) {
                var pos = CMTime.zero
                while pos < vDur {   // 영상 길이만큼 반복 (웹 loop)
                    let len = CMTimeMinimum(mDur, vDur - pos)
                    guard (try? cm.insertTimeRange(CMTimeRange(start: .zero, duration: len), of: mt, at: pos)) != nil else { break }
                    pos = pos + len
                }
                if pos > .zero {
                    let vol: Double = clips.isEmpty ? 0.8 : 0.25   // 현장음이 있으면 그 아래로 작게
                    let fadeOut: Double = max(0.3, total - 1.2)
                    pars.append(level(cm, total, [0.2, fadeOut] + Rules.duckMarks(seg)) { t in
                        vol * min(1, t / 0.2) * (t <= fadeOut ? 1 : max(0, (total - t) / max(0.01, total - fadeOut))) * Rules.duckAt(seg, t)
                    })
                } else {
                    comp.removeTrack(cm)
                }
            }
        }
        if let v = voice {   // 못 넣으면 nil → 부른 쪽이 오류로 (음성 없는 영상을 내지 않게)
            let va = AVURLAsset(url: v.url)
            guard let at = try? await va.loadTracks(withMediaType: .audio).first, let len = try? await va.load(.duration),
                  let cs = comp.addMutableTrack(withMediaType: .audio, preferredTrackID: kCMPersistentTrackID_Invalid),
                  (try? cs.insertTimeRange(CMTimeRange(start: .zero, duration: CMTimeMinimum(len, vDur)), of: at, at: .zero)) != nil else { return nil }
            end = CMTimeMaximum(end, CMTimeMinimum(len, vDur))
        }
        var mix: AVMutableAudioMix? = nil
        if !pars.isEmpty { mix = AVMutableAudioMix(); mix?.inputParameters = pars }
        guard end > .zero || mix != nil else { return nil }
        let slow = clips.contains { $0.rate < 1 }   // 늘린 소리는 다시 인코딩해야 적용됨
        // 음악을 섞거나 소리를 늘릴 때: 소리만 m4a 로 따로 만들고, 영상은 다시 압축하지 않고 그대로 붙인다
        // (평가 V02: 예전엔 HighestQuality 로 영상까지 다시 인코딩해 화질이 한 번 더 떨어졌음)
        if mix != nil || slow || voice != nil, let a = await export(comp, preset: AVAssetExportPresetAppleM4A, type: .m4a, mix: mix, dur: vDur, name: "sound.m4a") {
            defer { try? FileManager.default.removeItem(at: a.deletingLastPathComponent()) }
            let fin = AVMutableComposition()
            let aa = AVURLAsset(url: a)
            if let at = try? await aa.loadTracks(withMediaType: .audio).first,
               let aDur = try? await aa.load(.duration),
               // 앞쪽 무음(사진 장면)이 사라져 소리가 당겨지면 화면과 어긋남 → 길이가 영상 또는 넣은 소리 끝과 같을 때만
               abs(CMTimeGetSeconds(aDur) - CMTimeGetSeconds(vDur)) < 0.15 || abs(CMTimeGetSeconds(aDur) - CMTimeGetSeconds(end)) < 0.15,
               let fv = fin.addMutableTrack(withMediaType: .video, preferredTrackID: kCMPersistentTrackID_Invalid),
               let fa = fin.addMutableTrack(withMediaType: .audio, preferredTrackID: kCMPersistentTrackID_Invalid),
               (try? fv.insertTimeRange(CMTimeRange(start: .zero, duration: vDur), of: vt, at: .zero)) != nil,
               (try? fa.insertTimeRange(CMTimeRange(start: .zero, duration: CMTimeMinimum(aDur, vDur)), of: at, at: .zero)) != nil,
               let r = await export(fin, preset: AVAssetExportPresetPassthrough, type: .mp4, mix: nil, dur: vDur, name: "sound.mp4") { return r }
        }
        // 현장음만 있으면 통과, 안 되면(또는 위가 실패하면) 예전처럼 다시 인코딩
        let presets: [String] = mix == nil && !slow && voice == nil ? [AVAssetExportPresetPassthrough, AVAssetExportPresetHighestQuality] : [AVAssetExportPresetHighestQuality]
        for preset in presets {
            if let r = await export(comp, preset: preset, type: .mp4, mix: mix, dur: vDur, name: "sound.mp4") { return r }
        }
        return nil
    }

    /// 트랙 크기를 f(t) 대로: 꺾이는 시각(marks) 사이를 곧은 선으로 잇는다. 구간이 겹치면 앱이 꺼지므로 한 줄로 이어 붙인다
    private static func level(_ track: AVCompositionTrack, _ total: Double, _ marks: [Double], _ f: (Double) -> Double) -> AVMutableAudioMixInputParameters {
        let par = AVMutableAudioMixInputParameters(track: track)
        let ts: [Int64] = Set(([0, total] + marks).map { Int64((min(max($0, 0), total) * 600).rounded()) }).sorted()
        for (a, b) in zip(ts, ts.dropFirst()) {
            par.setVolumeRamp(fromStartVolume: Float(f(Double(a) / 600)), toEndVolume: Float(f(Double(b) / 600)),
                              timeRange: CMTimeRange(start: CMTime(value: a, timescale: 600), end: CMTime(value: b, timescale: 600)))
        }
        return par
    }

    private static func export(_ asset: AVAsset, preset: String, type: AVFileType, mix: AVAudioMix?, dur: CMTime, name: String) async -> URL? {
        guard let ex = AVAssetExportSession(asset: asset, presetName: preset) else { return nil }
        let out = Disk.tempURL(name)
        ex.outputURL = out
        ex.outputFileType = type
        ex.audioMix = mix
        ex.audioTimePitchAlgorithm = .spectral   // 늘려도 음높이 그대로
        ex.timeRange = CMTimeRange(start: .zero, duration: dur)
        await withCheckedContinuation { (k: CheckedContinuation<Void, Never>) in ex.exportAsynchronously { k.resume() } }
        if ex.status == .completed { return out }
        try? FileManager.default.removeItem(at: out.deletingLastPathComponent())   // 실패한 반쪽 파일·임시 폴더 정리
        return nil
    }

    // 영상 장면: 30fps 로 한 장씩 뽑아 그대로 쓴다 (3.6 B-06: 예전엔 15fps 로 뽑아 두 번씩 써서 끊겨 보였음).
    // start 초부터 (R-03, 웹 currentTime = max(0, min(start, duration - sec))). 영상이 장면보다 짧으면 마지막 프레임 유지 (설계 §8).
    // 마지막으로 쓴 그림과 실제 시작 초를 돌려줌 (현장음을 같은 구간에서 가져오게)
    private static func videoScene(_ m: MediaItem, scene i: Int, frames n: Int, sec: Double, start: Double, near: Double?, rate: Double, whole: Bool, side: CGFloat,
                                   put: (Int, CGImage?, Bool, Double, Double, Double?, [Double]?) async throws -> Void) async throws -> (last: CGImage?, start: Double, cx: Double?, tone: [Double]?) {
        let asset = AVURLAsset(url: Disk.url(m.file))
        let gen = AVAssetImageGenerator(asset: asset)
        gen.appliesPreferredTrackTransform = true
        gen.maximumSize = CGSize(width: side * 16 / 9, height: side)   // 세로 길이 side 까지: 가로 영상을 세로 화면에 채워도 흐리지 않게 (릴스구도점검_V01)
        gen.requestedTimeToleranceBefore = CMTime(value: 1, timescale: 60)   // 반 프레임: 이웃 프레임과 겹치지 않게
        gen.requestedTimeToleranceAfter = CMTime(value: 1, timescale: 60)
        let dur: Double = (try? await asset.load(.duration)).map { CMTimeGetSeconds($0) } ?? 0
        let st: Double = dur.isFinite ? max(0, min(start.isFinite ? start : 0, dur - sec)) : 0
        var times: [CMTime] = []
        for j in 0..<n {
            let t = st + Double(j) / 30 * rate   // 마지막 영상 컷은 0.7배 느리게: 원본 시각 = 시작 + 출력 시각×0.7
            if dur.isFinite && t < dur { times.append(CMTime(seconds: t, preferredTimescale: 600)) }
        }
        // 녹화 전에 시작~끝을 0.2초마다 미리 보고 주인공 위치 목록을 만든다 (웹 aimFind)
        let look = AVAssetImageGenerator(asset: asset)
        look.appliesPreferredTrackTransform = true
        look.maximumSize = CGSize(width: 160, height: 160)
        look.requestedTimeToleranceBefore = CMTime(value: 1, timescale: 20)
        look.requestedTimeToleranceAfter = CMTime(value: 1, timescale: 20)
        var marks: [CMTime] = []
        var tt: Double = 0
        while tt <= sec * rate + 0.01 { marks.append(CMTime(seconds: min(st + tt, max(0, dur - 0.01)), preferredTimescale: 600)); tt += Aim.dt }
        var seen: [Double?] = []
        // 세로 영상(폰 기본)·메뉴판 장면은 화면에 다 들어가 따라갈 필요가 없으니 미리 보지 않는다 (웹 aimFind 의 frac < .95)
        var wideVideo = true
        if let vt = try? await asset.loadTracks(withMediaType: .video).first,
           let props = try? await vt.load(.naturalSize, .preferredTransform) {
            let sz = props.0.applying(props.1)
            let fw = abs(sz.width), fh = abs(sz.height)
            if fw > 0 && fh > 0 && min(1, 9.0 / 16 * Double(fh) / Double(fw)) >= 0.95 { wideVideo = false }
        }
        if wideVideo && !whole && dur.isFinite && dur > 0 {
            for await r in look.images(for: marks) {
                switch r {
                case .success(requestedTime: _, image: let img, actualTime: _): seen.append(aimSee(img, near: near))
                case .failure: seen.append(nil)
                }
            }
        }
        let path: [Double]? = Aim.path(seen)
        let cxAt = { (k: Int) -> Double? in path.map { Aim.now($0, t: Double(k) / 30 * rate) } }
        var last: CGImage? = nil
        var tone: [Double]? = nil   // 첫 그림으로 정해 끝까지 같게 (깜빡이지 않게)
        var k = 0
        // 12장씩 나눠 받는다 (평가V03 P0-3): 한 번에 다 맡기면 그리는 동안 뽑기가 앞서 달려 그림이 쌓여 메모리가 찰 수 있음
        for c in stride(from: 0, to: times.count, by: 12) {
            for await r in gen.images(for: Array(times[c..<min(c + 12, times.count)])) {   // 순서대로 하나씩 받는다
                switch r {
                case .success(requestedTime: _, image: let img, actualTime: _): last = img
                case .failure: break
                }
                if k < n {
                    if tone == nil && k == 0 { tone = toneSee(last, video: true) }
                    try await put(i, last, true, Double(k) / 30, sec, cxAt(k), tone)
                    k += 1
                }
            }
        }
        while k < n {
            try await put(i, last, true, Double(k) / 30, sec, cxAt(k), tone)
            k += 1
        }
        return (last, st, cxAt(n - 1), tone)   // 마지막으로 보인 그림의 위치 (느린 장면은 원본 0.7×sec 시점)
    }
}

// ---------- 배경 음악 (웹 MUSIC·musicOf·musicPlay). 곡은 Resources/music/*.m4a (tools/make_music.py 로 직접 만든 곡 → 저작권 걱정 없음) ----------
// 글마다 Post.music, 새 글은 마지막에 고른 곡 (UserDefaults "music"), 처음은 분야 기본곡
@MainActor final class Saying: ObservableObject { @Published var on = false }

@MainActor enum Music {
    static let list: [(id: String, name: String)] = [("", "없음"), ("lofi", "잔잔한 로파이"), ("acoustic", "경쾌한 기타"), ("beat", "신나는 비트"), ("piano", "따뜻한 피아노"),
                                                        ("cafe", "카페 보사노바"), ("kids", "귀여운 우쿨렐레"), ("summer", "여름 트로피컬"), ("cinema", "감성 시네마틱")]

    /// '없음'을 직접 고르면 그대로 없음. 한 번도 안 골랐으면 분야 기본곡 (2026-12-20 사용자 결정, 사진 장면이 무음으로 끊기지 않게)
    static func of(_ p: Post) -> String { p.music ?? UserDefaults.standard.string(forKey: "music") ?? defaultFor(Rules.areaOf(p.info)) }

    /// 분야별 기본곡 (안드로이드 Sound.defaultFor·웹과 같게)
    nonisolated static func defaultFor(_ area: String) -> String {
        switch area {
        case "다이빙", "골프": return "summer"
        case "카페·디저트": return "cafe"
        case "아기랑 맛집", "아이랑 갈 곳", "육아템", "육아 일상": return "kids"
        case "맛집": return "acoustic"
        case "제품", "뷰티": return "beat"
        default: return "lofi"
        }
    }

    static func url(_ id: String) -> URL? {
        guard !id.isEmpty, list.contains(where: { $0.id == id }) else { return nil }   // 정해진 곡만 (글에 저장된 값은 믿지 않음)
        return Bundle.main.url(forResource: id, withExtension: "m4a", subdirectory: "music")
    }

    private static var player: AVAudioPlayer? = nil
    private static var turn = 0
    private static var said: AVAudioPlayer? = nil   // 릴스 음성 들어 보기·미리보기

    /// 미리 듣기·미리보기 재생 (스피커로, 볼륨 0.5, 반복). id 가 '' 면 끄기. sec 가 있으면 그만큼 뒤에 끔 (그사이 다른 곡을 틀었으면 그대로)
    static func play(_ id: String, sec: Double? = nil, volume: Float = 0.5) {
        turn += 1
        if let old = player {
            old.stop()
            player = nil
            rest()
        }
        guard let u = url(id), let pl = try? AVAudioPlayer(contentsOf: u) else { return }
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .default, options: [])   // 무음 모드여도 들리게 (미리 듣기는 누른 사람이 들으려는 것)
        pl.volume = volume
        pl.numberOfLoops = -1
        pl.play()
        player = pl
        guard let sec = sec else { return }
        let me = turn
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: UInt64(max(0, sec) * 1_000_000_000))
            if me == Music.turn { Music.play("") }
        }
    }

    static let state = Saying()   // 들려 주는 동안 버튼을 [멈추기]로
    static var saying: Bool { state.on }

    /// 릴스 음성 재생 (배경 음악과 함께 틀 수 있다). nil 이면 끄기. 끝나면 소리 장치를 놓는다
    static func say(_ u: URL?) {
        if let old = said {
            old.stop()
            said = nil
            state.on = false
            rest()
        }
        guard let u = u, let pl = try? AVAudioPlayer(contentsOf: u) else { return }
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .default, options: [])
        guard pl.play() else { return }
        said = pl
        state.on = true
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: UInt64((pl.duration + 0.2) * 1_000_000_000))
            if Music.said === pl { Music.say(nil) }
        }
    }

    /// 다른 앱 음악이 다시 나오게 (음악·음성이 둘 다 꺼졌을 때만)
    private static func rest() {
        if player == nil && !saying { try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation) }
    }
}
