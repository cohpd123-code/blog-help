// 여러 화면이 같이 쓰는 작은 부품. 설계 §5.10, 화면명세 5·21·22장.
import SwiftUI
import UIKit

// 송장 카드 위 색 띠: 왼쪽 글자 + 오른쪽 번호
struct Band: View {
    let text: String
    let color: Color
    let right: String

    init(_ text: String, color: Color, right: String = "") {
        self.text = text
        self.color = color
        self.right = right
    }

    var body: some View {
        HStack(spacing: 8) {
            Text(text).font(.system(size: 13, weight: .bold)).lineLimit(1)
            Spacer(minLength: 4)
            if !right.isEmpty { Text(right).font(Theme.mono(13, .bold)) }
        }
        .foregroundStyle(Color.white)
        .padding(.horizontal, 12)
        .padding(.vertical, 7)
        .frame(maxWidth: .infinity)
        .background(color)
    }
}

private struct HLine: Shape {
    func path(in r: CGRect) -> Path {
        var p = Path()
        p.move(to: CGPoint(x: r.minX, y: r.midY))
        p.addLine(to: CGPoint(x: r.maxX, y: r.midY))
        return p
    }
}

// 흐르는 점선. 동작 줄이기 설정이면 멈춘 점선
struct FlowDash: View {
    let color: Color
    @Environment(\.accessibilityReduceMotion) private var reduce: Bool
    @State private var phase: CGFloat = 0

    init(color: Color = Theme.ink) { self.color = color }

    var body: some View {
        HLine()
            .stroke(color, style: StrokeStyle(lineWidth: 2, lineCap: .round, dash: [5, 5], dashPhase: phase))
            .frame(height: 4)
            .frame(maxWidth: .infinity)
            .onAppear {
                guard !reduce else { return }
                withAnimation(.linear(duration: 0.6).repeatForever(autoreverses: false)) { phase = -10 }
            }
    }
}

// 진행 표시 6칸 (접수·사진·초안·검사·복사·발행). 접근성 라벨 '진행 상황'
struct Track: View {
    let post: Post

    var body: some View {
        let s = Rules.steps(post)
        TrackRow(done: s.done, now: s.now, flowing: post.job != nil, color: Theme.typeColor(post.info["유형"]))
    }
}

// 견본 카드처럼 글 없이 그릴 때도 쓴다 (now = -1 이면 '지금' 없음)
struct TrackRow: View {
    let done: [Bool]
    let now: Int
    let flowing: Bool
    let color: Color

    var body: some View {
        HStack(alignment: .top, spacing: 0) {
            ForEach(Rules.STEPS.indices, id: \.self) { i in step(i) }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("진행 상황")
        .accessibilityValue(now >= 0 && now < Rules.STEPS.count ? Rules.STEPS[now] : "")
    }

    private func step(_ i: Int) -> some View {
        let isNow = i == now
        let isDone = i < done.count && done[i]
        let dot: Color = isNow ? color : (isDone ? Theme.ink : Theme.line)
        return VStack(spacing: 4) {
            HStack(spacing: 0) {
                lineBefore(i, isNow: isNow)
                ZStack {
                    if isNow { Circle().stroke(color.opacity(0.35), lineWidth: 3).frame(width: 16, height: 16) }
                    Circle().fill(dot).frame(width: 10, height: 10)
                }
                .frame(width: 18, height: 18)
                lineAfter(i)
            }
            Text(Rules.STEPS[i])
                .font(.system(size: 11, weight: isNow ? .heavy : .regular))
                .foregroundStyle(isNow ? Theme.ink : (isDone ? Theme.ink2 : Theme.ink3))
        }
        .frame(maxWidth: .infinity)
    }

    @ViewBuilder private func lineBefore(_ i: Int, isNow: Bool) -> some View {
        if i == 0 {
            Color.clear.frame(height: 2)
        } else if isNow && flowing {
            FlowDash(color: color)
        } else {
            Rectangle().fill(i < done.count && done[i] ? Theme.ink : Theme.line).frame(height: 2)
        }
    }

    @ViewBuilder private func lineAfter(_ i: Int) -> some View {
        if i == Rules.STEPS.count - 1 {
            Color.clear.frame(height: 2)
        } else {
            Rectangle().fill(i + 1 < done.count && done[i + 1] ? Theme.ink : Theme.line).frame(height: 2)
        }
    }
}

// 입력칸 (설계 §5.10): 화면 글자는 칸 자체 상태, 바뀔 때마다 jsTrim 값을 저장.
// 저장값이 밖에서 바뀌면(가이드 채우기 등) 저장값 != jsTrim(화면 글자) 일 때만 화면 글자를 바꾼다.
// hidden: 이 값들이면 칸을 비워 보여 줌(플랫폼 직접 입력 칸). a11y: 이름표가 없을 때 읽어 줄 이름.
@MainActor struct FieldBox: View {
    @EnvironmentObject var store: Store
    let key: String
    let label: String
    let hint: String
    let keyboard: UIKeyboardType
    let multiline: Bool
    let hidden: [String]
    let a11y: String
    @State private var text = ""

    init(key: String, label: String, hint: String, keyboard: UIKeyboardType = .default, multiline: Bool = false,
         hidden: [String] = [], a11y: String = "") {
        self.key = key
        self.label = label
        self.hint = hint
        self.keyboard = keyboard
        self.multiline = multiline
        self.hidden = hidden
        self.a11y = a11y
    }

    private var raw: String { store.cur?.info[key] ?? "" }
    private var shown: String { hidden.contains(raw) ? "" : raw }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            if !label.isEmpty {
                Text(label).font(.system(size: 14, weight: .semibold)).foregroundStyle(Theme.ink2)
            }
            input
                .font(.system(size: 16))
                .keyboardType(keyboard)
                .padding(.horizontal, 12)
                .padding(.vertical, 11)
                .background(RoundedRectangle(cornerRadius: 4).fill(Theme.paper))
                .overlay(RoundedRectangle(cornerRadius: 4).stroke(Theme.line, lineWidth: 1.5))
                .accessibilityLabel(a11y.isEmpty ? label : a11y)
        }
        .onAppear { text = shown }
        .onChange(of: text) { _, new in
            let v = Rules.jsTrim(new)
            if v != raw && !(v.isEmpty && hidden.contains(raw)) { store.setField(key, v) }
        }
        .onChange(of: shown) { _, new in
            let typed = Rules.jsTrim(text)
            // 직접 친 글자가 목록 이름과 같아 저장값이 숨김 값이 된 경우는 그대로 둔다 (라디오만 선택 표시)
            if new != typed && !(new.isEmpty && hidden.contains(raw) && raw == typed) { text = new }
        }
    }

    @ViewBuilder private var input: some View {
        if multiline {
            TextField(hint, text: $text, axis: .vertical).lineLimit(3...12)
        } else {
            TextField(hint, text: $text)
        }
    }
}

// 토스트: 위 바 아래 66pt, 검은 바탕 흰 글씨. ms 뒤 사라지고 새 토스트가 오면 바로 교체
@MainActor struct ToastView: View {
    @EnvironmentObject var store: Store

    var body: some View {
        VStack {
            if let t = store.toast {
                Text(t.text)
                    .font(.system(size: 15, weight: .semibold))
                    .multilineTextAlignment(.center)
                    .foregroundStyle(Color.white)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 11)
                    .background(RoundedRectangle(cornerRadius: 4).fill(Theme.ink))
                    .frame(maxWidth: 340)
                    .padding(.top, 66)
                    .padding(.horizontal, 16)
                    .transition(.opacity)
            }
        }
        .allowsHitTesting(false)
        .animation(.easeOut(duration: 0.2), value: store.toast)
        .task(id: store.toast?.id) { await hideLater() }
    }

    private func hideLater() async {
        guard let t = store.toast else { return }
        do {
            try await Task.sleep(nanoseconds: UInt64(max(t.ms, 0)) * 1_000_000)
        } catch {
            return   // 새 토스트로 바뀌어 취소됨
        }
        if store.toast?.id == t.id { store.toast = nil }
    }
}

// 빨간 오류 상자 (줄바꿈 유지)
struct ErrorBox: View {
    let text: String

    var body: some View {
        Text(text)
            .font(.system(size: 15, weight: .semibold))
            .foregroundStyle(Theme.warn)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(14)
            .background(RoundedRectangle(cornerRadius: 4).fill(Theme.warn.opacity(0.08)))
            .overlay(RoundedRectangle(cornerRadius: 4).stroke(Theme.warn, lineWidth: 1.5))
            .accessibilityAddTraits(.isStaticText)
    }
}

// 종이 카드 한 장: 제목 + 옆 작은 글씨 + 내용 (웹 section.sheet)
struct PaperCard<Content: View>: View {
    let title: String
    let note: String
    let noteColor: Color
    let content: Content

    init(_ title: String, note: String = "", noteColor: Color = Theme.ink3, @ViewBuilder content: () -> Content) {
        self.title = title
        self.note = note
        self.noteColor = noteColor
        self.content = content()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text(title).font(.system(size: 18, weight: .heavy)).foregroundStyle(Theme.ink)
                if !note.isEmpty { Text(note).font(.system(size: 13)).foregroundStyle(noteColor) }
            }
            content
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .paper()
    }
}

// 체크 모양 칩 (라디오·체크박스 공통)
struct Chip: View {
    let text: String
    let on: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Image(systemName: on ? "checkmark.square.fill" : "square").font(.system(size: 16))
                Text(text).font(.system(size: 14)).multilineTextAlignment(.leading)
            }
            .foregroundStyle(Theme.ink)
            .padding(.horizontal, 10)
            .padding(.vertical, 8)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 4).fill(on ? Theme.paper2 : Theme.paper))
            .overlay(RoundedRectangle(cornerRadius: 4).stroke(on ? Theme.ink : Theme.line, lineWidth: 1.5))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

// 작은 회색 안내 문단 (** 로 감싼 곳은 굵게)
struct Hint: View {
    let text: String

    init(_ text: String) { self.text = text }

    var body: some View {
        Text(boldText(text))
            .font(.system(size: 14))
            .foregroundStyle(Theme.ink2)
            .frame(maxWidth: .infinity, alignment: .leading)
            .fixedSize(horizontal: false, vertical: true)
    }
}

// '**굵게**' 표시를 굵은 글자로 (trackNote 등)
func boldText(_ s: String) -> AttributedString {
    var out = AttributedString()
    for (i, part) in s.components(separatedBy: "**").enumerated() {
        var a = AttributedString(part)
        if i % 2 == 1 {
            a[AttributeScopes.FoundationAttributes.InlinePresentationIntentAttribute.self] = .stronglyEmphasized
        }
        out.append(a)
    }
    return out
}

// '[확인 필요…]' 부분을 노란 형광펜으로 (웹 /\[확인 필요[^\]]*\]/g)
func markText(_ s: String) -> AttributedString {
    guard let re = try? NSRegularExpression(pattern: "\\[확인 필요[^\\]]*\\]") else { return AttributedString(s) }
    let ns = s as NSString
    var out = AttributedString()
    var at = 0
    for m in re.matches(in: s, range: NSRange(location: 0, length: ns.length)) {
        if m.range.location > at {
            out.append(AttributedString(ns.substring(with: NSRange(location: at, length: m.range.location - at))))
        }
        var hit = AttributedString(ns.substring(with: m.range))
        hit[AttributeScopes.SwiftUIAttributes.BackgroundColorAttribute.self] = Theme.mark
        out.append(hit)
        at = m.range.location + m.range.length
    }
    if at < ns.length { out.append(AttributedString(ns.substring(from: at))) }
    return out
}
