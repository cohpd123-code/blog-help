import Foundation

// 릴스 '주인공 따라가기' 계산 (웹 static/rules.js 의 aimCols·aimAt·aimPath 와 같게, golden expected.json 의 aim 으로 검사. 2026-12-20).
// 가로 사진·영상을 세로 화면에 담을 때, 줄마다 흔한 색(물·하늘·바닥)을 빼고 튀는 것(사람·물고기)의 가로 위치를 가운데에 둔다.
// 그림 클래스를 쓰지 않아 Checks 에서 바로 돈다. 픽셀 읽기는 Reel.aimSee.
enum Aim {
    static let dt: Double = 0.2

    /// px = RGBA (w×h×4) → 열마다 '튀는 정도' 합
    static func cols(_ px: [UInt8], w: Int, h: Int) -> [Double] {
        var cols = [Double](repeating: 0, count: w)
        var r = [Int](repeating: 0, count: w), g = r, b = r
        for y in 0..<h {
            for x in 0..<w { let i = (y * w + x) * 4; r[x] = Int(px[i]); g[x] = Int(px[i + 1]); b[x] = Int(px[i + 2]) }
            let mr: Int = r.sorted()[w >> 1], mg: Int = g.sorted()[w >> 1], mb: Int = b.sorted()[w >> 1]
            for x in 0..<w {
                let dr: Int = abs(r[x] - mr), dg: Int = abs(g[x] - mg), db: Int = abs(b[x] - mb)
                cols[x] += Double(max(0, dr + dg + db - 40))
            }
        }
        return cols
    }

    /// 명암 펴기 (웹 rules.js toneOf 와 같게, golden tone): px = RGBA → [b, g], 화소마다 (x - b) × g. 이미 또렷하면 nil
    static func tone(_ px: [UInt8], video: Bool) -> [Double]? {
        let n: Int = px.count / 4
        if n == 0 { return nil }
        var lo = [Int](repeating: 0, count: 256), hi = lo
        for i in stride(from: 0, to: n * 4, by: 4) {
            let r = Int(px[i]), g = Int(px[i + 1]), b = Int(px[i + 2])
            lo[(r * 77 + g * 150 + b * 29) >> 8] += 1
            hi[max(r, max(g, b))] += 1
        }
        func at(_ h: [Int], _ q: Double) -> Double {
            var s = 0
            for v in 0..<256 { s += h[v]; if Double(s) >= q * Double(n) { return Double(v) } }
            return 255
        }
        let b: Double = min(at(lo, 0.02), 46) * 0.7
        let w: Double = 255 - (255 - max(at(hi, 0.99), 185)) * 0.7
        let g: Double = min(video ? 1.25 : 1.35, 255 / (w - b))
        return g >= 1.08 ? [b, g] : nil
    }

    /// 화면 폭(원본의 frac)만한 창 중 가장 튀는 곳의 무게중심 0~1. 고르게 퍼진 풍경이면 nil
    /// AI 가 본 주인공 위치(near) ± 이만큼만 화면이 보정 (웹 AIM_NEAR)
    static let nearBy: Double = 0.08

    /// JS Math.round 와 같게 (.5 는 위로)
    static func jsRound(_ v: Double) -> Int { Int((v + 0.5).rounded(.down)) }

    /// near(0~1, 장면의 x): 있으면 그 ±0.08 안에서만 찾고 결과도 그 안으로, 못 찾으면 near 그대로
    static func at(_ cols: [Double], frac: Double, near: Double? = nil) -> Double? {
        let n: Int = cols.count
        let win: Int = max(1, jsRound(frac * Double(n)))
        let total: Double = cols.reduce(0, +)
        let hint: Double? = (near ?? -1) >= 0 && (near ?? 2) <= 1 ? near : nil
        if frac >= 0.95 { return nil }
        if total < Double(n * 4) { return hint }
        var lo = 0, hi = n - win
        if let h = hint {
            lo = max(0, jsRound((h - nearBy) * Double(n) - Double(win) / 2))
            hi = max(lo, min(n - win, jsRound((h + nearBy) * Double(n) - Double(win) / 2)))
        }
        var sum = 0.0, best = -1.0, at = lo
        for x in 0..<n {
            sum += cols[x] - (x >= win ? cols[x - win] : 0)
            let a: Int = x - win + 1
            if a >= lo && a <= hi && sum > best { best = sum; at = a }
        }
        if hint == nil && best / total < min(0.9, frac * 1.4) { return nil }
        if let h = hint, best <= 0 { return h }
        var m = 0.0, s = 0.0
        for x in at..<(at + win) { m += (Double(x) + 0.5) * cols[x]; s += cols[x] }
        let c: Double = m / s / Double(n)
        if let h = hint { return min(h + nearBy, max(h - nearBy, c)) }
        return c
    }

    /// 영상: 0.2초마다 잡은 위치를 잇는다 (빈 칸은 가까운 값, 앞뒤 같은 칸 수(최대 r) 평균 두 번)
    static func path(_ xs: [Double?], r: Int = 3) -> [Double]? {
        if !xs.contains(where: { $0 != nil }) { return nil }
        var v: [Double] = xs.indices.map { (i: Int) -> Double in
            if let x = xs[i] { return x }
            var d = 1
            while true {
                if i - d >= 0, let x = xs[i - d] { return x }
                if i + d < xs.count, let x = xs[i + d] { return x }
                d += 1
            }
        }
        for _ in 0..<2 {
            let u = v
            v = u.indices.map { (i: Int) -> Double in
                // 끝은 끝 값을 이어 붙여 같은 폭으로 평균 (웹 aimPath, 릴스구도점검_V01)
                var sum: Double = 0
                for d in -r...r { sum += u[min(u.count - 1, max(0, i + d))] }
                return sum / Double(2 * r + 1)
            }
        }
        return v
    }

    /// 영상 장면 시작 후 t초의 위치 (0.2초 칸 사이는 선형으로)
    static func now(_ xs: [Double], t: Double) -> Double {
        let f: Double = max(0, t / dt)
        let j: Int = min(xs.count - 1, Int(f))
        let a: Double = xs[j]
        return a + ((j + 1 < xs.count ? xs[j + 1] : a) - a) * min(1, f - Double(j))
    }
}
