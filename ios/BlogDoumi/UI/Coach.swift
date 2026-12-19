// 따라하기 (설계 §5.11 단순판, 화면명세 19장). 대상 뷰에 .coach("id") 를 달면 위치가 모이고,
// CoachOverlay 가 아직 안 본 단계 중 조건이 맞고 화면 안에 보이는 첫 단계를 강조색 테두리 + 고정 말풍선으로 띄운다.
import SwiftUI

struct CoachKey: PreferenceKey {
    static let defaultValue: [String: Anchor<CGRect>] = [:]
    static func reduce(value: inout [String: Anchor<CGRect>], nextValue: () -> [String: Anchor<CGRect>]) {
        value.merge(nextValue()) { _, new in new }
    }
}

extension View {
    func coach(_ id: String) -> some View {
        anchorPreference(key: CoachKey.self, value: .bounds) { [id: $0] }
    }
}

@MainActor struct CoachOverlay: View {
    @EnvironmentObject var store: Store
    let anchors: [String: Anchor<CGRect>]
    let inSheet: Bool

    init(anchors: [String: Anchor<CGRect>], inSheet: Bool) {
        self.anchors = anchors
        self.inSheet = inSheet
    }

    private struct Pick {
        let n: Int          // 1부터
        let tip: Tip
        let rect: CGRect
    }

    var body: some View {
        GeometryReader { g in
            if let c = pick(g) {
                ZStack {
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .stroke(Theme.brand, lineWidth: 3)
                        .frame(width: c.rect.width + 8, height: c.rect.height + 8)
                        .position(x: c.rect.midX, y: c.rect.midY)
                        .allowsHitTesting(false)
                    VStack(spacing: 0) {
                        if c.rect.midY > g.size.height / 2 {   // 대상이 아래쪽 절반 → 말풍선은 위 바 바로 아래
                            bubble(c)
                            Spacer(minLength: 0)
                        } else {
                            Spacer(minLength: 0)
                            bubble(c)
                        }
                    }
                    .padding(12)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            }
        }
    }

    // 띄울 단계: coachDone 에 없고, 조건이 맞고, 화면과 겹치는 높이가 대상 높이의 절반 이상(또는 40 이상)인 첫 단계
    private func pick(_ g: GeometryProxy) -> Pick? {
        if store.needLogin || store.coachOff { return nil }
        if !inSheet && store.shipOpen { return nil }
        for (i, tip) in Rules.TIPS.enumerated() {
            if inSheet != (tip.id == "shipSteps") { continue }
            if store.coachDone.contains(tip.id) || !when(tip.id) { continue }
            guard let a = anchors[tip.id] else { continue }
            let r: CGRect = g[a]
            let overlap: CGFloat = min(r.maxY, g.size.height) - max(r.minY, 0)
            if overlap > 0 && (overlap >= r.height / 2 || overlap >= 40) { return Pick(n: i + 1, tip: tip, rect: r) }
        }
        return nil
    }

    // 화면명세 19장 when 을 Store 상태로
    private func when(_ id: String) -> Bool {
        guard let p = store.cur else { return id == "new" || id == "shipSteps" }
        let info = store.tab == .info
        let hasDraft = p.draft != nil
        switch id {
        case "new": return false
        case "chan", "cal", "type", "guide": return info
        case "photos": return !p.media.isEmpty && info
        case "drop": return p.media.isEmpty && info
        case "feel": return info && Rules.feeling(p).isEmpty
        case "draft": return !hasDraft
        case "warns", "blk", "ask": return hasDraft && !info
        case "ship": return hasDraft
        default: return true
        }
    }

    private func bubble(_ c: Pick) -> some View {
        let reels: Bool = store.cur?.draft?.kind == "reels"
        let last: Bool = c.n == Rules.TIPS.count
        return VStack(alignment: .leading, spacing: 10) {
            Text("따라하기 \(c.n) / \(Rules.TIPS.count)").font(.caption.weight(.semibold)).monospacedDigit().foregroundStyle(.secondary)
            Text(reels ? c.tip.textReels : c.tip.text)
                .font(.body)
                .fixedSize(horizontal: false, vertical: true)
            HStack {
                Button("따라하기 끄기") { store.coachOffNow() }
                    .buttonStyle(.borderless)
                    .foregroundStyle(.secondary)
                Spacer()
                nextButton(c.tip, last: last)
            }
        }
        .padding(16)
        .frame(maxWidth: 360)
        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Theme.card))
        .shadow(color: Color.black.opacity(0.25), radius: 12, y: 4)
        .tint(Theme.brand)
    }

    @ViewBuilder private func nextButton(_ tip: Tip, last: Bool) -> some View {
        if last {
            Button("끝") { store.coachNext(tip.id) }.buttonStyle(.borderedProminent)
        } else if tip.go {
            Button("건너뛰기") { store.coachNext(tip.id) }.buttonStyle(.bordered)
        } else {
            Button("다음") { store.coachNext(tip.id) }.buttonStyle(.borderedProminent)
        }
    }
}
