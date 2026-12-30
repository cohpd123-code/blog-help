// 릴스 영상 그리기·만들기. 설계 문서 §7.6-5·§8, 서버명세 8.4, 화면명세 10-1.
// 미리보기와 저장 영상이 같은 draw 를 쓴다. 광고 배지는 모든 프레임 맨 마지막에(법적 표시).
// MainActor 아님. UIKit 그리기 함수만 쓴다(그리기 대상은 UIGraphicsPushContext 로 정함).
import UIKit
import AVFoundation
import ImageIO
import Combine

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

    // 지금 UIKit 그리기 대상에 720×1280 좌표로 한 프레임. i == d.blocks.count 면 마지막 '한 장 정리' (웹 reelFrame, 화면 모양 V03)
    static func draw(_ d: Draft, scene i: Int, src: CGImage?, isVideo: Bool, t: Double, sec: Double, cx: Double? = nil, tone: [Double]? = nil, back: CGImage? = nil, big full: Double = 1) {   // back = 이 장면의 첫 그림 (흐린 배경을 한 번만), big = 원본이 읽은 그림보다 몇 배 큰지
        guard let g = UIGraphicsGetCurrentContext() else { return }
        g.interpolationQuality = .high
        dark.setFill()
        UIRectFill(Reel.full)
        let pic: CGImage? = src.flatMap { $0.width > 0 && $0.height > 0 ? $0 : nil }
        if i == d.blocks.count { card(g, d, src: pic, t: t); return }
        guard i >= 0, i < d.blocks.count else { return }
        let b: Block = d.blocks[i], ad: Bool = !(d.ad ?? "").isEmpty
        var box = false          // 액자 장면 (메뉴판·간판 사진, 긴 파노라마)
        if let s = pic { box = Rules.framed(b, sw: Double(s.width), sh: Double(s.height), video: isVideo) }
        // 자막은 두 덩어리로 차례로 뜬다. n = 지금 덩어리, now = 그 덩어리가 뜬 뒤 지난 시간
        let txt: String = !b.text.isEmpty ? b.text : (i == 0 ? d.title : "")
        let parts: [String] = i == 0 ? [txt] : Rules.beatsOf(txt, sec, b.hi)
        let cut: Double = Rules.beatCut(parts, txt, sec)
        let n: Int = parts.count > 1 && t >= cut ? 1 : 0
        let now: Double = n == 1 ? t - cut : t
        var low: CGFloat = 0     // 액자 아랫변
        if let s = pic {
            if box {
                low = boxed(g, s, i, t: t, sec: sec, back: back ?? s)
            } else {
                let at: Double = parts.count > 1 ? cut : max(0.6, sec * 0.4)   // 전체를 보여 주다가 다가가기 시작하는 때
                picture(s, t: t, sec: sec, at: at, cx: cx, tone: tone, back: back ?? s, big: CGFloat(full), short: parts.count < 2 && sec <= 1.6)
            }
        }
        if b.stop == true {   // '잠깐!' 장면: 흑백 + 어둡게
            UIColor(white: 0.5, alpha: 1).setFill()
            UIRectFillUsingBlendMode(Reel.full, .saturation)
            veil(ink.withAlphaComponent(0.5))
        }
        if i > 0 && t < 0.066 { swish(g, CGFloat(1 - (t + 1.0 / 30) / 0.1)) }   // 웹 녹화는 컷 뒤 첫 그림이 이미 조금 지난 때라 약하게 찍힌다 → 앱도 그만큼 약하게 (두 칸)
        // 인스타가 위 14%·아래 35%를 가리므로 글자는 그 사이에: 첫 장면 훅은 위(사진의 주인공을 안 가리게), '잠깐!' 은 가운데, 나머지는 아래 60%
        let wait: Bool = b.stop == true && n == 0
        var y: CGFloat = H * (ad ? 0.285 : 0.25)
        if wait { y = H * 0.46 } else if i > 0 || box { y = min(H * 0.62, max(H * 0.6, low > 0 ? low + 42 * u : 0)) }
        var roof: CGFloat = y    // 실제로 놓인 자막의 윗변 (자막이 없으면 y)
        if !txt.isEmpty {
            let part: String = parts[n]
            var big: CGFloat = 46
            if wait && parts.count > 1 { big = 76 } else if i > 0 { big = 50 }
            var base: UIColor = .white
            if wait { base = hot } else if b.stop != true && n == 1 && !parts.contains(where: { q in Rules.hiParts(q, b.hi).contains(where: { $0.1 }) }) { base = lime }   // 뒤 덩어리는 답이라, 앞뒤 어디에도 색 낱말이 없으면 통째로 라임
            roof = caption(g, part, hi: b.hi, y: y, big: big, t: i == 0 ? 9 : now, base: base, mark: b.stop == true ? hot : lime, least: box ? 30 : 38)
        }
        if i == 0, !box, let tag = d.badge, tag.count == 2 { priceTag(g, tag[0], tag[1], ad: ad) }
        let step: String = b.step ?? ""
        if !step.isEmpty {
            var no = 0
            for q in d.blocks[0...i] where !(q.step ?? "").isEmpty { no += 1 }
            stepChip(no, step, t: t)
        }
        let over: CGFloat = box ? H * 0.165 : roof - 22 * u   // 칩은 자막 위 (액자 장면은 액자 위)
        if i == 1, !(box && !step.isEmpty), let pin = d.pin, !pin.isEmpty { chip(g, pin, y: over, bg: ink, fg: .white, a: CGFloat(t / 0.2)) }
        if i == 2, b.stop != true, !(box && !step.isEmpty), let tease = d.tease, !tease.isEmpty {
            chip(g, tease, y: over, bg: lime, fg: ink, a: CGFloat((t - 0.3) / 0.2))
        }
        if ad { badge() }   // 광고 표시 (맨 위)
    }

    // 웹 LIME·RED·HOT·INK
    private static let lime = UIColor(red: 0xC8 / 255.0, green: 1, blue: 0x3D / 255.0, alpha: 1)
    private static let red = UIColor(red: 0xE0 / 255.0, green: 0x39 / 255.0, blue: 0x2B / 255.0, alpha: 1)
    private static let hot = UIColor(red: 1, green: 0x5A / 255.0, blue: 0x45 / 255.0, alpha: 1)
    private static let ink = UIColor(red: 0x0B / 255.0, green: 0x0D / 255.0, blue: 0x12 / 255.0, alpha: 1)
    private static let gray = UIColor(red: 0x66 / 255.0, green: 0x6B / 255.0, blue: 0x73 / 255.0, alpha: 1)
    private static let full = CGRect(x: 0, y: 0, width: W, height: H)

    /// 릴스 글씨: 폰의 굵은 글꼴 그대로 (사용자 결정 2026-12-30, 웹은 검은고딕)
    private static func capFont(_ size: CGFloat) -> UIFont { UIFont.systemFont(ofSize: size, weight: .black) }

    private static func str(_ s: String, _ font: UIFont, _ color: UIColor) -> NSAttributedString {
        NSAttributedString(string: s, attributes: [.font: font, .foregroundColor: color])
    }

    /// 폭에 맞게 글자 크기를 줄인다 (가로로 누르지 않음)
    private static func shrunk(_ s: String, _ size: CGFloat, _ c: UIColor, _ w: CGFloat) -> NSAttributedString {
        str(s, capFont(size * min(1, w / max(1, wide(s, size)))), c)
    }

    /// 화면 전체를 한 색으로 덮기 (알파 그대로 섞음)
    private static func veil(_ c: UIColor) {
        c.setFill()
        UIRectFillUsingBlendMode(full, .normal)
    }

    /// 아래로 dy 내려간 부드러운 그림자. 그림자 offset 의 위아래는 그리기 대상마다 달라서(미리보기와 녹화) 모양을 직접 내려 그린다
    private static func dropped(_ g: CGContext, _ p: UIBezierPath, dy: CGFloat, blur: CGFloat, a: CGFloat) {
        g.saveGState()
        g.translateBy(x: 0, y: dy)
        g.setShadow(offset: .zero, blur: blur, color: UIColor.black.cgColor)
        UIColor(white: 0, alpha: a).setFill()
        p.fill()
        g.restoreGState()
    }

    // ---------- 사진·영상 (웹 reelPic): 전체를 먼저 보여 주고 다가간다 (사용자 2026-12-30). at = 다가가기 시작하는 때, 0.35초 ----------
    // 가로·정사각은 흐린 배경 위에 전체 → 원본 화소의 1.3배·처음의 2.2배까지만 (화면의 85% 넘게 찰 만큼 다가갈 수 있으면 끝까지). 세로는 꽉 찬 화면에서 12% 만, 짧은 장면은 6% 만 느리게
    private static func picture(_ src: CGImage, t: Double, sec: Double, at: Double, cx: Double?, tone: [Double]?, back: CGImage, big: CGFloat, short: Bool) {
        let sw = CGFloat(src.width), sh = CGFloat(src.height)
        let cover: CGFloat = max(W / sw, H / sh)
        let fit: CGFloat = min(W / sw, H / sh)
        let wide: Bool = Rules.wideOf(sw: Double(sw), sh: Double(sh))
        let cap: CGFloat = fit * 2.2 >= cover * 0.85 ? cover : fit * 2.2
        var near: CGFloat = min(cap, 1.3 * W / 1080 * big)
        if near >= cover * 0.88 { near = cover }   // 거의 다 차면 마저 채운다: 얇은 띠는 덜 맞춘 것처럼 보인다
        let calm: Bool = !wide && short
        let from: CGFloat = wide ? fit : cover
        let to: CGFloat = wide ? max(fit, near) : calm ? cover : cover * 1.12
        let r: CGFloat = 1 - CGFloat(min(1, max(0, (t - at) / 0.35)))
        let e: CGFloat = 1 - r * r * r
        let slow: CGFloat = 1 + (calm ? 0.06 : 0.03) * CGFloat(t / max(sec, 0.001))
        let s: CGFloat = (from + (to - from) * e) * slow
        let dw: CGFloat = sw * s, dh: CGFloat = sh * s
        let aim = CGFloat(cx ?? 0.5)   // 주인공(사람·음식) 쪽으로
        let c: CGFloat = wide ? 0.5 + (aim - 0.5) * e : aim
        let x: CGFloat = min(0, max(W - dw, W / 2 - c * dw))
        let up: CGFloat = H * (0.39 + 0.11 * e) - dh / 2   // 전체를 보여 줄 때는 조금 위로 (아래 자막이 덜 가리게)
        let y: CGFloat = dh < H ? min(up, H - dh) : (H - dh) / 2
        if dh < H - 1 { blurBg(back, 0.45) }
        let r2 = CGRect(x: x, y: y, width: dw, height: dh)
        UIImage(cgImage: src).draw(in: r2)
        toneOn(tone, r2.intersection(full))   // 글자를 얹기 전에
    }

    // ---------- 액자 (웹 reelBox): 전체가 보이게 넣고 흰 테두리·살짝 기울임. 돌려주는 값 = 액자 아랫변 ----------
    private static func boxed(_ g: CGContext, _ src: CGImage, _ i: Int, t: Double, sec: Double, back: CGImage) -> CGFloat {
        let sw = CGFloat(src.width), sh = CGFloat(src.height)
        blurBg(back, 0.62)
        let s: CGFloat = min((W - 28 * u) / sw, H * 0.31 / sh)
        let w: CGFloat = sw * s, h: CGFloat = sh * s
        let grow: CGFloat = 0.985 + 0.03 * CGFloat(t / max(sec, 0.001))
        let pop: CGFloat = 0.94 + 0.06 * CGFloat(min(1, t / 0.16))
        let inner = CGRect(x: -w / 2, y: -h / 2, width: w, height: h)
        let edge = UIBezierPath(roundedRect: inner.insetBy(dx: -3 * u, dy: -3 * u), cornerRadius: 9 * u)
        g.saveGState()
        g.translateBy(x: W / 2, y: H * 0.385)
        g.rotate(by: i % 2 == 1 ? 0.022 : -0.022)
        g.scaleBy(x: grow * pop, y: grow * pop)
        dropped(g, edge, dy: 5 * u, blur: 7 * u, a: 0.55)
        UIColor.white.setFill()
        edge.fill()
        UIBezierPath(roundedRect: inner, cornerRadius: 7 * u).addClip()
        UIImage(cgImage: src).draw(in: inner)
        g.restoreGState()
        return H * 0.385 + h / 2
    }

    /// 장면이 바뀌는 0.1초 (웹 reelFrame): 세로를 40줄로 줄였다 늘려 덮어 위아래로 휙 지나가는 느낌. 같은 그림을 밀어 겹치면 그물무늬가 남았다 (릴스회의_V05). k = 1 → 0
    private static func swish(_ g: CGContext, _ k: CGFloat) {
        guard let now = g.makeImage(),
              let c = CGContext(data: nil, width: 180, height: 40, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(),
                                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return }
        c.interpolationQuality = .medium
        c.draw(now, in: CGRect(x: 0, y: 0, width: 180, height: 40))
        guard let b = c.makeImage() else { return }
        let im = UIImage(cgImage: b)
        im.draw(in: full, blendMode: .normal, alpha: 0.8 * k)
        im.draw(in: full, blendMode: .screen, alpha: 0.6 * k)
    }

    // 화면 아래쪽(45% 아래)은 인스타 오른쪽 버튼 줄(좋아요·댓글)이 가려서 그만큼 폭을 뺀다 (R-03, 웹 SIDE)
    private static func side(_ y: CGFloat) -> CGFloat { y > H * 0.45 ? 44 * u : 0 }

    // 글자를 y 가운데에. 폭이 maxW 를 넘으면 가로로 눌러 넣는다 (canvas fillText 의 maxWidth). maxW <= 0 이면 안 그림
    private static func text(_ s: NSAttributedString, x: CGFloat, y: CGFloat, maxW: CGFloat = .greatestFiniteMagnitude, center: Bool) {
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

    // 알파 a 로 묶어 그리기 (canvas globalAlpha: 겹친 글자·그림자까지 함께 옅어짐)
    private static func faded(_ a: CGFloat, _ body: () -> Void) {
        guard a < 1, let g = UIGraphicsGetCurrentContext() else { body(); return }
        g.saveGState(); g.setAlpha(max(0, a)); g.beginTransparencyLayer(auxiliaryInfo: nil)
        body()
        g.endTransparencyLayer(); g.restoreGState()
    }

    // ---------- 자막 (웹 caption): 검은 테두리를 두른 큰 글씨가 톡 튀어나온다 ----------
    private static func wide(_ s: String, _ size: CGFloat) -> CGFloat { str(s, capFont(size), .white).size().width }

    private static func widest(_ ls: [String], _ size: CGFloat) -> CGFloat {
        var m: CGFloat = 0
        for l in ls { m = max(m, wide(l, size)) }
        return m
    }

    /// 한 줄에 안 들어가면 줄이고, 그래도 길면 띄어쓰기에서 두 줄, 그래도 넘으면 글자 단위로 나눈 줄과 글자 크기
    private static func fitLines(_ txt: String, big: CGFloat, maxW: CGFloat, least floor: CGFloat) -> (lines: [String], size: CGFloat) {
        var size: CGFloat = big * u
        let least: CGFloat = (big > 40 ? floor : 31) * u
        while wide(txt, size) > maxW && size > least { size -= u }
        if wide(txt, size) <= maxW { return (lines: [txt], size: size) }
        size = big * u
        let w: [String] = txt.components(separatedBy: " ")
        var lines: [String] = [txt]
        var best: CGFloat = .greatestFiniteMagnitude
        for k in 1..<max(1, w.count) {   // 긴 쪽이 가장 짧아지는 띄어쓰기에서
            let two: [String] = [w[..<k].joined(separator: " "), w[k...].joined(separator: " ")]
            let m: CGFloat = widest(two, size)
            if m < best { best = m; lines = two }
        }
        if lines.count > 1 { while widest(lines, size) > maxW && size > 26 * u { size -= u } }
        if widest(lines, size) <= maxW { return (lines: lines, size: size) }
        let last: CGFloat = 28 * u
        lines = Rules.wrapText(txt, max: Double(maxW)) { (s: String) -> Double in Double(wide(s, last)) }
        return (lines: lines, size: last)
    }

    /// 테두리만 있는 글자 (글자 크기의 24% 굵기. 양수 = 테두리만)
    private static func rim(_ s: String, _ font: UIFont, _ c: UIColor) -> NSAttributedString {
        let at: [NSAttributedString.Key: Any] = [.font: font, .strokeColor: c, .foregroundColor: c, .strokeWidth: 24]
        return NSAttributedString(string: s, attributes: at)
    }

    // 돌려주는 값 = 실제로 놓인 자막의 윗변 (칩 자리)
    @discardableResult private static func caption(_ g: CGContext, _ txt: String, hi: String?, y top: CGFloat, big: CGFloat, t: Double, base: UIColor, mark: UIColor, least: CGFloat = 38) -> CGFloat {
        let fit: (lines: [String], size: CGFloat) = fitLines(txt, big: big, maxW: W - side(top) - 48 * u, least: least)
        let lines: [String] = fit.lines, size: CGFloat = fit.size, font: UIFont = capFont(size), lh: CGFloat = size * 1.22
        let rows = CGFloat(lines.count)
        let ww: CGFloat = widest(lines, size) > 268 * u ? W - side(top) : W   // 오른쪽 버튼 줄에 닿을 만큼 길 때만 왼쪽으로
        let y: CGFloat = big > 45 && lines.count < 2 ? top : min(top, H * 0.64 - rows * size * 0.61)   // 아래 35%는 인스타 글이 가린다
        let k: CGFloat = CGFloat(min(1, max(0, t / 0.16)))
        let bump: CGFloat = sin(CGFloat.pi * k)
        let z: CGFloat = 0.8 + 0.2 * k + 0.07 * bump
        let shade = UIColor(white: 0, alpha: 0.5)
        g.saveGState()
        g.setLineJoin(.round)
        g.translateBy(x: ww / 2, y: y)
        g.scaleBy(x: z, y: z)
        faded(0.75 + k) {
            for (j, l) in lines.enumerated() {   // 그림자·테두리를 먼저 다 그려야 옆 글자를 덮지 않는다
                let yy: CGFloat = (CGFloat(j) - (rows - 1) / 2) * lh
                text(rim(l, font, shade), x: 0, y: yy + 3 * u, center: true)
                text(rim(l, font, ink), x: 0, y: yy, center: true)
            }
            for (j, l) in lines.enumerated() {
                let yy: CGFloat = (CGFloat(j) - (rows - 1) / 2) * lh
                colored(l, hi: hi, font: font, y: yy, base: base, mark: mark)
            }
        }
        g.restoreGState()
        return y - rows * lh / 2
    }

    /// 한 줄을 가운데에, 색 낱말만 mark 색으로
    private static func colored(_ l: String, hi: String?, font: UIFont, y: CGFloat, base: UIColor, mark: UIColor) {
        var x: CGFloat = -str(l, font, base).size().width / 2
        for (part, on) in Rules.hiParts(l, hi) {
            let s: NSAttributedString = str(part, font, on ? mark : base)
            text(s, x: x, y: y, center: false)
            x += s.size().width
        }
    }

    // ---------- 알약 칩 한 줄 (웹 chip). icon 이 있으면 끝 카드의 큰 알약 ----------
    private static let iconSave: [CGPoint] = [CGPoint(x: 1, y: -9), CGPoint(x: 14, y: -9), CGPoint(x: 14, y: 9), CGPoint(x: 7.5, y: 3.5), CGPoint(x: 1, y: 9)]   // 책갈피
    private static let iconSend: [CGPoint] = [CGPoint(x: 0, y: -4), CGPoint(x: 17, y: -9), CGPoint(x: 10, y: 9), CGPoint(x: 6.5, y: 1.5)]   // 종이비행기

    private static func chip(_ g: CGContext, _ txt: String, y: CGFloat, bg: UIColor, fg: UIColor, a: CGFloat, icon: [CGPoint] = []) {
        guard a > 0 else { return }
        let q: CGFloat = min(1, a), big: Bool = !icon.isEmpty
        let ic: CGFloat = big ? 24 * u : 0
        var fs: CGFloat = big ? 19 : 15
        var s = str(txt, capFont(fs * u), fg)
        while s.size().width + ic > 262 * u && fs > 12 {
            fs -= 1
            s = str(txt, capFont(fs * u), fg)
        }
        let tw: CGFloat = s.size().width + ic
        let h: CGFloat = (big ? 34 : 28) * u, w: CGFloat = tw + (big ? 32 : 24) * u
        let z: CGFloat = 0.85 + 0.15 * q + 0.06 * sin(CGFloat.pi * q)
        g.saveGState()
        g.translateBy(x: big ? 176 * u : W / 2, y: y)   // 끝 카드의 알약은 흰 표 한가운데 (표 26~326u)
        g.scaleBy(x: z, y: z)
        faded(q) {
            let p = UIBezierPath(roundedRect: CGRect(x: -w / 2, y: -h / 2, width: w, height: h), cornerRadius: h / 2)
            dropped(g, p, dy: 2 * u, blur: 3 * u, a: 0.35)
            bg.setFill()
            p.fill()
            if let first = icon.first {
                let mark = UIBezierPath()
                mark.move(to: CGPoint(x: -tw / 2 + first.x * u, y: first.y * u))
                for c in icon.dropFirst() { mark.addLine(to: CGPoint(x: -tw / 2 + c.x * u, y: c.y * u)) }
                mark.close()
                fg.setFill()
                mark.fill()
            }
            text(s, x: -tw / 2 + ic, y: u, center: false)
        }
        g.restoreGState()
    }

    // 위 가운데 ① 채소 (웹 stepChip)
    private static func stepChip(_ n: Int, _ name: String, t: Double) {
        let y: CGFloat = H * 0.185
        let label = str(name, capFont(17 * u), .white)
        let w: CGFloat = label.size().width + 52 * u, x: CGFloat = (W - w) / 2
        faded(CGFloat(t / 0.2)) {
            ink.setFill()
            UIBezierPath(roundedRect: CGRect(x: x, y: y - 16 * u, width: w, height: 32 * u), cornerRadius: 16 * u).fill()
            lime.setFill()
            UIBezierPath(ovalIn: CGRect(x: x + 5 * u, y: y - 12 * u, width: 24 * u, height: 24 * u)).fill()
            text(str(String(n), capFont(17 * u), ink), x: x + 17 * u, y: y + u, center: true)
            text(label, x: x + 36 * u, y: y + u, center: false)
        }
    }

    // 첫 장면 가격 스티커: 톱니 원 (웹 priceTag)
    private static func priceTag(_ g: CGContext, _ small: String, _ big: String, ad: Bool) {
        let p = UIBezierPath()
        for k in 0..<40 {
            let r: CGFloat = (k % 2 == 1 ? 47 : 53) * u, a: CGFloat = CGFloat(k) * CGFloat.pi / 20
            let c = CGPoint(x: cos(a) * r, y: sin(a) * r)
            if k == 0 { p.move(to: c) } else { p.addLine(to: c) }
        }
        p.close()
        g.saveGState()
        g.translateBy(x: 288 * u, y: (ad ? 300 : 288) * u)   // 광고 글은 훅이 아래로 내려와 있어 조금 더 아래에
        g.rotate(by: -0.12)
        dropped(g, p, dy: 3 * u, blur: 4 * u, a: 0.4)
        red.setFill()
        p.fill()
        text(str(small, capFont(15 * u), .white), x: 0, y: -15 * u, maxW: 78 * u, center: true)
        text(shrunk(big, 24 * u, lime, 76 * u), x: 0, y: 9 * u, center: true)
        g.restoreGState()
    }

    // ---------- 마지막 '한 장 정리' (웹 reelCard) ----------
    // 흰 표(검은 머리 + [이름표, 값] 줄 + 방문 기준·계정) 아래에 저장 권유 → 보내기 권유가 차례로. 줄이 없으면 이름과 권유만
    private static func card(_ g: CGContext, _ d: Draft, src: CGImage?, t: Double) {
        let ad: Bool = !(d.ad ?? "").isEmpty
        if let s = src { blurBg(s, 0.42) }
        var head: String = d.cardHead ?? "", name: String = d.cardName ?? ""
        if head.isEmpty { head = ad ? "저장해 두고 확인하세요" : "가기 전에 저장해 두세요" }
        if name.isEmpty { name = d.title }
        let share: String = d.cardShare ?? ""
        let turn: Double = share.isEmpty ? 99 : Rules.cardSec(d) * 0.55
        var rows: [CardRow] = []
        for r in (d.card ?? []).prefix(6) { rows.append(cardRow(r, rowFont(min(6, (d.card ?? []).count)))) }
        var bottom: CGFloat = H * 0.44
        if rows.isEmpty {
            caption(g, name, hi: nil, y: H * 0.34, big: 34, t: t, base: .white, mark: lime)
        } else {
            bottom = table(g, rows, name: name, foot: d.cardFoot ?? "", k: CGFloat(min(1, max(0, t / 0.22))), t: t)
        }
        let y: CGFloat = min(bottom + 24 * u, H * 0.62)
        if t >= turn { chip(g, share, y: y, bg: red, fg: .white, a: CGFloat((t - turn) / 0.2), icon: iconSend) }
        else { chip(g, head, y: y, bg: lime, fg: ink, a: CGFloat((t - 0.3 - 0.13 * Double(rows.count)) / 0.2), icon: iconSave) }
        if ad { badge() }   // [광고] 는 카드 장면에도
    }

    private struct CardRow { let name: String; let lines: [String]; let price: Bool }   // 이름표, 값(한두 줄), 가격이 든 줄인가

    private static let tableX: CGFloat = 26 * u, tableW: CGFloat = W - 60 * u   // 흰 표의 왼쪽·폭
    private static let valueX: CGFloat = 96 * u, valueW: CGFloat = W - 142 * u    // 값이 시작하는 곳·폭 (표 + 70u, 표 폭 − 82u)

    /// 값은 두 줄까지. 가격(각 3,000원)은 갈라지지 않게 띄어쓰기에서 나눈다
    private static func cardRow(_ r: [String], _ size: CGFloat) -> CardRow {
        let name: String = r.first ?? "", v: String = r.count > 1 ? r[1] : ""
        let price: Bool = v.range(of: "[0-9]\\s?[만천]?\\s?원", options: .regularExpression) != nil
        let q: [String] = v.components(separatedBy: " ")
        if q.count < 2 || wide(v, size) <= valueW { return CardRow(name: name, lines: [v], price: price) }
        var j: Int = q.count - 1
        while j > 1 && wide(q[..<j].joined(separator: " "), size) > valueW { j -= 1 }
        if j > 1 && q[j - 1] == "각" { j -= 1 }
        return CardRow(name: name, lines: [q[..<j].joined(separator: " "), q[j...].joined(separator: " ")], price: price)
    }

    /// 표 글자 크기: 줄이 적으면 크게
    private static func rowFont(_ n: Int) -> CGFloat { (n < 4 ? 21 : n < 5 ? 19 : 17) * u }

    private static func plate(_ r: CGRect, _ radius: CGFloat, _ c: UIColor) {
        c.setFill()
        UIBezierPath(roundedRect: r, cornerRadius: radius).fill()
    }

    /// 흰 표 (k = 나타나는 정도 0~1). 돌려주는 값 = 표 아랫변
    private static func table(_ g: CGContext, _ rows: [CardRow], name: String, foot: String, k: CGFloat, t: Double) -> CGFloat {
        let x: CGFloat = tableX, w: CGFloat = tableW, mid: CGFloat = tableX + tableW / 2
        let top: CGFloat = 122 * u, headH: CGFloat = 46 * u, footH: CGFloat = foot.isEmpty ? 8 * u : 20 * u
        var units: CGFloat = 0
        for r in rows { units += r.lines.count > 1 ? 1.55 : 1 }
        let room: CGFloat = H * 0.585 - top - headH - footH - 8 * u
        let big: CGFloat = rowFont(rows.count)
        let rowH: CGFloat = min(big * 2.18, room / units), fs: CGFloat = min(big, rowH * 0.5)
        let h: CGFloat = headH + 8 * u + units * rowH + footH
        let priceAt: Int = rows.firstIndex(where: { $0.price }) ?? -1   // 대표 가격 = 첫 가격 줄
        g.saveGState()
        g.translateBy(x: 0, y: (1 - k) * 26 * u)
        faded(k) {
            plate(CGRect(x: x + 4 * u, y: top + 5 * u, width: w, height: h), 16 * u, UIColor(white: 0, alpha: 0.45))
            plate(CGRect(x: x, y: top, width: w, height: h), 16 * u, .white)
            ink.setFill()
            UIBezierPath(roundedRect: CGRect(x: x, y: top, width: w, height: headH), byRoundingCorners: [.topLeft, .topRight], cornerRadii: CGSize(width: 16 * u, height: 16 * u)).fill()
            text(str(name, capFont(14 * u), .white), x: mid, y: top + 14 * u, maxW: w - 30 * u, center: true)
            text(str("한 장 정리", capFont(21 * u), lime), x: mid, y: top + 32 * u, center: true)
            var y: CGFloat = top + headH + 4 * u
            for (j, r) in rows.enumerated() {
                let h1: CGFloat = rowH * (r.lines.count > 1 ? 1.55 : 1)
                let a: CGFloat = CGFloat(min(1, max(0, (t - 0.18 - 0.13 * Double(j)) / 0.18)))   // 한 줄씩 왼쪽에서 (멈춘 그림처럼 보이지 않게)
                g.saveGState()
                g.translateBy(x: -10 * u * (1 - a) * (1 - a), y: 0)
                faded(a) { tableRow(r, mid: y + h1 / 2, fs: fs, price: j == priceAt) }
                g.restoreGState()
                y += h1
                if j < rows.count - 1 { plate(CGRect(x: x + 11 * u, y: y, width: w - 22 * u, height: max(1, u * 0.7)), 0, UIColor(white: 0, alpha: 0.12)) }
            }
            if !foot.isEmpty {
                text(str(foot, UIFont.systemFont(ofSize: 10.5 * u, weight: .semibold), gray), x: mid, y: top + h - 11 * u, maxW: w - 24 * u, center: true)
            }
        }
        g.restoreGState()
        return top + h
    }

    private static func tableRow(_ r: CardRow, mid m: CGFloat, fs: CGFloat, price: Bool) {
        let care: Bool = r.name.hasPrefix("주의") || r.name.hasPrefix("휴무") || r.name.hasPrefix("브레이크")
        plate(CGRect(x: tableX + 11 * u, y: m - fs * 0.75, width: 50 * u, height: fs * 1.5), 6 * u, care ? red : lime)
        text(shrunk(r.name, fs * 0.82, care ? .white : ink, 44 * u), x: tableX + 36 * u, y: m + u * 0.6, center: true)
        let color: UIColor = care || price ? red : ink
        for (q, l) in r.lines.enumerated() {
            let dy: CGFloat = (CGFloat(q) - CGFloat(r.lines.count - 1) / 2) * fs * 1.22
            text(str(l, capFont(fs), color), x: valueX, y: m + dy + u * 0.6, maxW: valueW, center: false)
        }
    }

    static func frameImage(_ d: Draft, scene i: Int, src: CGImage?, isVideo: Bool, t: Double, sec: Double, width: CGFloat, cx: Double? = nil, tone: [Double]? = nil, big: Double = 1) -> UIImage {
        let k: CGFloat = width / W
        let r = UIGraphicsImageRenderer(size: CGSize(width: width, height: width * H / W))
        return r.image { ctx in
            ctx.cgContext.scaleBy(x: k, y: k)
            Reel.draw(d, scene: i, src: src, isVideo: isVideo, t: t, sec: sec, cx: cx, tone: tone, big: big)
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
    private static func toneOn(_ tone: [Double]?, _ r: CGRect) {
        guard let v = tone, v.count == 2 else { return }
        let c: Double = 1 - v[0] / 255
        UIColor(white: CGFloat(c), alpha: 1).setFill()
        UIRectFillUsingBlendMode(r, .colorBurn)
        UIColor(white: CGFloat(max(0, 1 - 1 / (v[1] * c))), alpha: 1).setFill()
        UIRectFillUsingBlendMode(r, .colorDodge)
    }

    /// 원본이 읽은 그림보다 몇 배 큰지 (웹 fitPic 의 _full): 작게 읽는 미리보기도 저장한 영상과 똑같이 다가가게. 저장할 때 읽는 크기까지만
    static func fullOf(_ m: MediaItem?, _ src: CGImage?) async -> Double {
        guard let m = m, let src = src, !m.file.isEmpty else { return 1 }
        let url = Disk.url(m.file)
        var side = 0.0
        if m.kind == "영상" {
            if let t = try? await AVURLAsset(url: url).loadTracks(withMediaType: .video).first, let sz = try? await t.load(.naturalSize) {
                side = min(1920, Double(max(abs(sz.width), abs(sz.height))))
            }
        } else if let s = CGImageSourceCreateWithURL(url as CFURL, nil), let p = CGImageSourceCopyPropertiesAtIndex(s, 0, nil) as? [CFString: Any] {
            side = min(3413, max((p[kCGImagePropertyPixelWidth] as? NSNumber)?.doubleValue ?? 0, (p[kCGImagePropertyPixelHeight] as? NSNumber)?.doubleValue ?? 0))
        }
        return max(1, side / Double(max(src.width, src.height, 1)))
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
    // 첫 사진을 꽉 채우고 가운데에 글자(자막과 같은 글꼴·검은 테두리). 블로그 1080×1080, 릴스 1080×1920.
    // 릴스에 광고 표시가 있으면 영상과 같은 [광고] 배지를 그대로 넣는다.
    static func coverJPEG(_ text: String, src: CGImage?, reels: Bool, ad: Bool) -> Data? {
        let hh: CGFloat = reels ? H : W                       // 720 기준 좌표 (caption 이 W 를 씀) → 1.5배로 1080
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
            if !text.isEmpty { Reel.caption(ctx.cgContext, text, hi: nil, y: hh / 2, big: 45, t: 9, base: .white, mark: Reel.lime) }
            if reels && ad { Reel.badge() }
        }
        return img.jpegData(compressionQuality: 0.92)
    }

    static func same(_ x: String, _ y: String) -> Bool {   // 띄어쓰기 무시, 한쪽이 다른 쪽을 포함
        let a = x.filter { !$0.isWhitespace }, b = y.filter { !$0.isWhitespace }
        return a.contains(b) || b.contains(a)
    }

    // ---------- 흐린 배경 (웹 blurBg): 18×32 로 줄였다가 조금씩 밀어 겹쳐 72×128 로, 그걸 화면만큼 늘린다 ----------
    // 사진 장면·끝 카드는 같은 CGImage 가 계속 오므로 마지막 하나를 재사용 → 장면당 한 번
    private static let blurLock = NSLock()
    private static var blurLast: (src: CGImage, out: CGImage)? = nil

    private static func blurBg(_ src: CGImage, _ shade: CGFloat) {
        if let bg = blurred(src) { UIImage(cgImage: bg).draw(in: full.insetBy(dx: -W * 0.02, dy: -H * 0.02)) }
        veil(ink.withAlphaComponent(shade))
    }

    private static func blurDrop() {
        blurLock.lock(); defer { blurLock.unlock() }
        blurLast = nil
    }

    private static func blurred(_ src: CGImage) -> CGImage? {
        blurLock.lock(); defer { blurLock.unlock() }
        if let b = blurLast, b.src === src { return b.out }
        func pad(_ w: Int, _ h: Int) -> CGContext? {
            let c = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(),
                              bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
            c?.interpolationQuality = .high
            return c
        }
        guard let a = pad(18, 32), let b = pad(72, 128) else { return nil }
        let sw = CGFloat(src.width), sh = CGFloat(src.height), s: CGFloat = max(18 / sw, 32 / sh) * 1.1
        a.draw(src, in: CGRect(x: (18 - sw * s) / 2, y: (32 - sh * s) / 2, width: sw * s, height: sh * s))
        guard let small = a.makeImage() else { return nil }
        let moves: [(CGFloat, CGFloat)] = [(0, 0), (-3, 0), (3, 0), (0, -3), (0, 3), (-2, -2), (2, 2), (-2, 2), (2, -2)]
        for (n, m) in moves.enumerated() {
            b.setAlpha(1 / CGFloat(n + 1))
            b.draw(small, in: CGRect(x: m.0 - 4, y: m.1 - 4, width: 80, height: 136))
        }
        guard let out = b.makeImage() else { return nil }
        blurLast = (src: src, out: out)
        return out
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
        defer { blurDrop() }   // 마지막 장면의 큰 그림을 붙들고 있지 않게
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
        let cardN: Int = !d.hasCard ? 0 : Int((Rules.cardSec(d) * 30).rounded())   // 마지막 '한 장 정리'
        let total: Int = max(1, counts.reduce(0, +) + cardN)
        var frame = 0
        var lastPct = -1
        var back: CGImage? = nil      // 지금 장면의 첫 그림: 흐린 배경은 이것으로 한 번만 (영상 위아래 띠가 움직이지 않게)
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
            if back == nil { back = src }
            autoreleasepool {
                UIGraphicsPushContext(ctx); Reel.draw(d, scene: i, src: src, isVideo: isVideo, t: t, sec: sec, cx: cx, tone: tone, back: back); UIGraphicsPopContext()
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
            var lastSrc: CGImage? = nil   // 마지막 장면 그림 (끝 카드의 흐린 배경, 영상이면 마지막 프레임)
            for (i, b) in d.blocks.enumerated() {
                let sec = secOf(b), n = counts[i]
                back = nil
                var m: MediaItem? = nil
                if let no = b.media, no >= 1, no <= sources.count { m = sources[no - 1] }
                if let m = m, m.kind == "영상" {
                    let at: Double = Double(frame) / 30
                    let r = try await videoScene(m, scene: i, frames: n, sec: sec, start: (b.start ?? 0) - m.clipOff, near: b.x, side: big ? 1920 : 1280, put: put)
                    lastSrc = r.last
                    clips.append(SoundClip(url: Disk.url(m.file), from: r.start, len: Double(n) / 30, at: at))
                } else {
                    var src: CGImage? = nil
                    if let m = m { src = await MediaTools.cgImage(m, maxSide: (big ? 1920 : 1280) * 16 / 9) }   // 사진은 한 번만 읽음. 가로 사진을 세로 화면에 꽉 채울 때도 흐리지 않게 긴 변을 넉넉히 (릴스구도점검_V01)
                    let cx = aimSee(src, near: b.x), tone = toneSee(src, video: false)
                    for k in 0..<n { try await put(i, src, false, Double(k) / 30, sec, cx, tone) }
                    lastSrc = src
                }
            }
            back = nil
            for k in 0..<cardN { try await put(d.blocks.count, lastSrc, false, Double(k) / 30, Rules.cardSec(d), nil, nil) }
        } catch {
            if writer.status == .writing { writer.cancelWriting() }
            throw error
        }
        guard writer.status == .writing else { throw ReelFail() }   // 실패한 뒤 markAsFinished 를 부르면 앱이 꺼진다
        input.markAsFinished()
        await withCheckedContinuation { (c: CheckedContinuation<Void, Never>) in writer.finishWriting { c.resume() } }
        guard writer.status == .completed else { throw ReelFail() }
        var fx: [(url: URL, at: Double)] = []   // 효과음: 음악이나 음성을 고른 릴스에만, 장면이 바뀌는 순간에 (웹 reelFx)
        if music != nil || said != nil {
            var at = 0
            for i in 0..<(counts.count + (cardN > 0 ? 1 : 0)) {
                let name = Rules.fxOf(d, i)   // 빈 이름으로 찾으면 아무 파일이나 돌려주므로 먼저 거른다
                if !name.isEmpty, let f = Bundle.main.url(forResource: name, withExtension: "m4a", subdirectory: "sfx") { fx.append((url: f, at: Double(at) / 30)) }
                if i < counts.count { at += counts[i] }
            }
        }
        if !clips.isEmpty || music != nil || said != nil, let mixed = await addSound(url, clips: clips, music: music, voice: said, fx: fx) {   // 실패하면 소리 없는 영상 그대로
            try? FileManager.default.removeItem(at: url)
            if (try? FileManager.default.moveItem(at: mixed, to: url)) != nil { return url }
            return mixed
        }
        if said != nil { throw VoiceErr(text: "음성을 영상에 넣지 못했어요 · 한 번 더 눌러 주세요") }   // 고른 음성이 빠진 영상은 내지 않는다
        return url
    }

    struct SoundClip { let url: URL; let from: Double; let len: Double; let at: Double }

    // 영상만 있는 MP4 에 각 영상 장면의 소리 [from, from+len] 를 장면 시작 시각(at)에 넣어 새 파일로 (R-02 현장음).
    // music 이 있으면 영상 길이만큼 반복해 깔고 볼륨(현장음 있으면 0.25, 사진만이면 0.8, 처음 0.2초 커짐·마지막 1.2초 작아짐, 웹 recordReel).
    // voice 가 있으면 0초부터 그대로 깔고, 말하는 동안 음악·현장음을 0.22배로 (Rules.duckAt).
    // fx = 효과음(0.5배, 말할 때도 그대로). 없거나 못 읽어도 영상은 만든다.
    // 스피커로 재생하지 않고 파일에만 넣는다. 넣은 소리가 없거나 내보내기가 실패하면 nil
    private static func addSound(_ video: URL, clips: [SoundClip], music: URL?, voice: (url: URL, seg: [[Double]])?, fx: [(url: URL, at: Double)]) async -> URL? {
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
                let len = min(c.len, CMTimeGetSeconds(tr.end) - c.from)
                guard len > 0.05 else { continue }
                let pos = CMTime(seconds: c.at, preferredTimescale: 600)
                if pos > end { ca.insertEmptyTimeRange(CMTimeRange(start: end, end: pos)); end = pos }   // 사진 장면은 무음
                let range = CMTimeRange(start: CMTime(seconds: c.from, preferredTimescale: 600), duration: CMTime(seconds: len, preferredTimescale: 600))
                if (try? ca.insertTimeRange(range, of: at, at: end)) != nil {
                    end = end + range.duration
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
                        vol * min(1, t / 0.2) * (t <= fadeOut ? 1 : max(0, (total - t) / max(0.01, total - fadeOut))) * (clips.isEmpty ? Rules.duckAt(seg, t) : 1)   // 영상이면 음악은 작게(0.25) 끝까지 깔고 현장음만 줄인다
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
        if !fx.isEmpty, let cf = comp.addMutableTrack(withMediaType: .audio, preferredTrackID: kCMPersistentTrackID_Invalid) {
            var last = CMTime.zero, filled = false   // 이 트랙에서 지금까지 채운 끝
            for (j, f) in fx.enumerated() {
                let a = AVURLAsset(url: f.url)
                guard let at = try? await a.loadTracks(withMediaType: .audio).first, let tr = try? await at.load(.timeRange) else { continue }
                let pos = CMTime(seconds: f.at, preferredTimescale: 600)
                let next = j + 1 < fx.count ? CMTime(seconds: fx[j + 1].at, preferredTimescale: 600) : vDur   // 다음 효과음·영상 끝을 넘지 않게
                let len = CMTimeMinimum(tr.duration, next - pos)
                guard len > .zero else { continue }
                if pos > last { cf.insertEmptyTimeRange(CMTimeRange(start: last, end: pos)); last = pos }
                if (try? cf.insertTimeRange(CMTimeRange(start: tr.start, duration: len), of: at, at: pos)) != nil { last = pos + len; filled = true }
            }
            if filled {
                pars.append(level(cf, total, []) { _ in 0.5 })
                end = CMTimeMaximum(end, last)
            } else { comp.removeTrack(cf) }
        }
        var mix: AVMutableAudioMix? = nil
        if !pars.isEmpty { mix = AVMutableAudioMix(); mix?.inputParameters = pars }
        guard end > .zero || mix != nil else { return nil }
        // 음악을 섞거나 소리를 늘릴 때: 소리만 m4a 로 따로 만들고, 영상은 다시 압축하지 않고 그대로 붙인다
        // (평가 V02: 예전엔 HighestQuality 로 영상까지 다시 인코딩해 화질이 한 번 더 떨어졌음)
        if mix != nil || voice != nil, let a = await export(comp, preset: AVAssetExportPresetAppleM4A, type: .m4a, mix: mix, dur: vDur, name: "sound.m4a") {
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
        let presets: [String] = mix == nil && voice == nil ? [AVAssetExportPresetPassthrough, AVAssetExportPresetHighestQuality] : [AVAssetExportPresetHighestQuality]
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
    private static func videoScene(_ m: MediaItem, scene i: Int, frames n: Int, sec: Double, start: Double, near: Double?, side: CGFloat,
                                   put: (Int, CGImage?, Bool, Double, Double, Double?, [Double]?) async throws -> Void) async throws -> (last: CGImage?, start: Double) {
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
            let t = st + Double(j) / 30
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
        while tt <= sec + 0.01 { marks.append(CMTime(seconds: min(st + tt, max(0, dur - 0.01)), preferredTimescale: 600)); tt += Aim.dt }
        var seen: [Double?] = []
        // 세로 영상(폰 기본)은 화면에 다 들어가 따라갈 필요가 없으니 미리 보지 않는다 (웹 aimFind 의 frac < .95)
        var wideVideo = true
        if let vt = try? await asset.loadTracks(withMediaType: .video).first,
           let props = try? await vt.load(.naturalSize, .preferredTransform) {
            let sz = props.0.applying(props.1)
            let fw = abs(sz.width), fh = abs(sz.height)
            if fw > 0 && fh > 0 && min(1, 9.0 / 16 * Double(fh) / Double(fw)) >= 0.95 { wideVideo = false }
        }
        if wideVideo && dur.isFinite && dur > 0 {
            for await r in look.images(for: marks) {
                switch r {
                case .success(requestedTime: _, image: let img, actualTime: _): seen.append(aimSee(img, near: near))
                case .failure: seen.append(nil)
                }
            }
        }
        let path: [Double]? = Aim.path(seen)
        let cxAt = { (k: Int) -> Double? in path.map { Aim.now($0, t: Double(k) / 30) } }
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
        return (last, st)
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
