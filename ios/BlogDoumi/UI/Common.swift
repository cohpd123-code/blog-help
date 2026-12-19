// 여러 화면이 같이 쓰는 작은 부품 (확정_V01 5-2, 아이폰 V01 5장).
// 정보·초안·옮기기 화면은 List 대신 ScrollView + FormSection (따라하기 표식이 List 칸 안에서는 안 잡힐 수 있어서, 아V01 7-3).
import SwiftUI
import UIKit

// 설정 앱 모양 묶음: 머리글(굵게) + 오른쪽 메모 → 흰 둥근 카드 → 꼬리말(회색). coachID 가 있으면 머리글에 따라하기 표식
struct FormSection<Content: View>: View {
    let title: String
    let note: String
    let noteColor: Color
    let footer: String
    let coachID: String
    let content: Content

    init(_ title: String = "", note: String = "", noteColor: Color = .secondary, footer: String = "", coachID: String = "",
         @ViewBuilder content: () -> Content) {
        self.title = title
        self.note = note
        self.noteColor = noteColor
        self.footer = footer
        self.coachID = coachID
        self.content = content()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if !title.isEmpty || !note.isEmpty {
                if coachID.isEmpty { header } else { header.coach(coachID) }
            }
            VStack(alignment: .leading, spacing: 14) { content }
                .padding(16)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.card))
            if !footer.isEmpty {
                Text(boldText(footer))
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, 4)
            }
        }
    }

    private var header: some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Text(title).font(.headline)
            Spacer(minLength: 8)
            Text(note).font(.footnote).foregroundStyle(noteColor).multilineTextAlignment(.trailing)
        }
        .padding(.horizontal, 4)
    }
}

// 줄바꿈 흐름 배치 (칩·버튼). 한 줄에 안 들어가면 다음 줄로
struct Flow: Layout {
    var spacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let maxW: CGFloat = proposal.width ?? .infinity
        var x: CGFloat = 0
        var y: CGFloat = 0
        var rowH: CGFloat = 0
        var widest: CGFloat = 0
        for v in subviews {
            let s: CGSize = v.sizeThatFits(ProposedViewSize(width: proposal.width, height: nil))
            if x > 0 && x + s.width > maxW {
                x = 0
                y += rowH + spacing
                rowH = 0
            }
            x += s.width + spacing
            rowH = max(rowH, s.height)
            widest = max(widest, x - spacing)
        }
        let w: CGFloat = (proposal.width ?? widest).isFinite ? (proposal.width ?? widest) : widest
        return CGSize(width: w, height: y + rowH)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x: CGFloat = bounds.minX
        var y: CGFloat = bounds.minY
        var rowH: CGFloat = 0
        for v in subviews {
            let s: CGSize = v.sizeThatFits(ProposedViewSize(width: bounds.width, height: nil))
            if x > bounds.minX && x + s.width > bounds.maxX {
                x = bounds.minX
                y += rowH + spacing
                rowH = 0
            }
            v.place(at: CGPoint(x: x, y: y), anchor: .topLeading, proposal: ProposedViewSize(s))
            x += s.width + spacing
            rowH = max(rowH, s.height)
        }
    }
}

// 캡슐 칩 (느낀 점). 고르면 잉크 바탕 + 반대색 글자 + 체크 (웹 검은 칩, 어두운 모드는 밝은 칩)
struct ChipToggle: View {
    let text: String
    let on: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 4) {
                if on { Image(systemName: "checkmark").font(.footnote.weight(.bold)) }
                Text(text).font(.subheadline).multilineTextAlignment(.leading)
            }
            .foregroundStyle(on ? Theme.onInk : Color.primary)
            .padding(.horizontal, 14)
            .frame(minHeight: 44)
            .background(Capsule().fill(on ? Theme.ink : Theme.fill))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

// 채운 주 버튼 (화면당 하나, 확정 2-4): 잉크 캡슐 + onInk 글자. 꺼지면 회색. 크기는 controlSize 를 따른다
struct InkButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View { InkButtonBody(configuration: configuration) }
}

struct InkButtonBody: View {
    let configuration: ButtonStyleConfiguration
    @Environment(\.isEnabled) private var enabled
    @Environment(\.controlSize) private var size

    var body: some View {
        configuration.label
            .foregroundStyle(enabled ? Theme.onInk : Color(uiColor: .tertiaryLabel))
            .padding(.horizontal, small ? 12 : 18)
            .padding(.vertical, large ? 14 : small ? 6 : 9)
            .background(Capsule().fill(enabled ? Theme.ink : Color(uiColor: .tertiarySystemFill)))
            .opacity(configuration.isPressed ? 0.75 : 1)
            .contentShape(Capsule())
    }

    private var small: Bool { size == .small || size == .mini }
    private var large: Bool { size == .large || size == .extraLarge }
}

extension ButtonStyle where Self == InkButtonStyle {
    static var ink: InkButtonStyle { InkButtonStyle() }
}

// 테이프 라벨 = 글 종류 (확정 2-2 1번): 파스텔 띠 + 굵은 잉크 글자 + -1.5° + 양 끝 흐림. 큰 글씨면 기울이지 않음
struct TapeLabel: View {
    @Environment(\.dynamicTypeSize) private var dts
    let text: String

    init(_ text: String) { self.text = text }

    var body: some View {
        Text(verbatim: text.isEmpty ? "종류 없음" : text)
            .font(.caption.weight(.bold))
            .foregroundStyle(Theme.tapeInk)
            .lineLimit(1)
            .padding(.horizontal, 10)
            .padding(.vertical, 3)
            .background(Theme.tape(text))
            .mask {
                HStack(spacing: 0) {
                    LinearGradient(colors: [.clear, .black], startPoint: .leading, endPoint: .trailing).frame(width: 4)
                    Rectangle()
                    LinearGradient(colors: [.black, .clear], startPoint: .leading, endPoint: .trailing).frame(width: 4)
                }
            }
            .rotationEffect(.degrees(dts.isAccessibilitySize ? 0 : -1.5))
            .padding(.vertical, 2)
            .fixedSize()
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(Text(verbatim: "글 종류 \(text.isEmpty ? "정하지 않음" : text)"))
    }
}

// 「대표」 작은 라벨 (첫 사진, 확정 2-2 6번)
struct RepBadge: View {
    let text: String

    var body: some View {
        Text(verbatim: text)
            .font(.caption2.weight(.heavy))
            .foregroundStyle(Theme.tapeInk)
            .padding(.horizontal, 6)
            .padding(.vertical, 1)
            .background(RoundedRectangle(cornerRadius: 6, style: .continuous).fill(Theme.rep))
            .padding(4)
            .dynamicTypeSize(...DynamicTypeSize.accessibility1)   // 사진 위 라벨이라 너무 커지면 번호와 겹침
            .accessibilityHidden(true)
    }
}

// 단계 6칸 (확정 2-2 2번, 움직이지 않음): 끝남 = 잉크 실선 4 / 지금 = 글 종류 테이프색 8 / 남음 = 회색 점선 4.
// 읽어 주기 '진행 상황, 6단계 중 4단계 검사'
struct ProgressLine: View {
    let post: Post

    var body: some View {
        let s = Rules.steps(post)
        let tape: Color = Theme.tape(post.info["유형"])
        HStack(spacing: 4) {
            ForEach(Rules.STEPS.indices, id: \.self) { i in
                if i == s.now {
                    RoundedRectangle(cornerRadius: 3, style: .continuous).fill(tape).frame(height: 8)
                } else if s.now < 0 || (i < s.done.count && s.done[i]) {
                    Capsule().fill(Theme.ink).frame(height: 4)
                } else {
                    Capsule().strokeBorder(Color.secondary, style: StrokeStyle(lineWidth: 1.5, dash: [4, 3])).frame(height: 4)
                }
            }
        }
        .frame(height: 8)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("진행 상황")
        .accessibilityValue(Text(verbatim: spoken(s.now)))
    }

    private func spoken(_ now: Int) -> String {
        guard now >= 0 && now < Rules.STEPS.count else { return "발행 완료" }
        return "\(Rules.STEPS.count)단계 중 \(now + 1)단계 \(Rules.STEPS[now])"
    }
}

// 마감 막대 (확정 D5, 목록 줄에만): 채움 = 1 − D/14 (0~1), 마감 지남 = 꽉 참. D-3 이하·지남 = 빨강, 그 밖 = 잉크.
// 한 줄에 안 들어가면(큰 글씨) 글자 줄 아래 막대 줄. 읽어 주기는 한 덩어리
struct DeadlineBar: View {
    let n: Int          // Rules.dday
    let day: String     // YYYY-MM-DD

    var body: some View {
        let hot: Bool = n <= 3
        let color: Color = hot ? Theme.warn : Theme.ink
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 10) {
                left(color)
                bar(color)
                right(hot)
            }
            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 8) {
                    left(color)
                    right(hot)
                }
                bar(color)
            }
            VStack(alignment: .leading, spacing: 6) {   // 아주 큰 글씨: D-n / 날짜 / 막대
                left(color)
                right(hot)
                bar(color)
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(verbatim: spoken))
    }

    static func fill(_ n: Int) -> Double { n < 0 ? 1 : min(max(1 - Double(n) / 14, 0), 1) }

    private var md: (m: Int, d: Int)? {
        guard let date = Rules.dayDate(day) else { return nil }
        let c = Rules.calendar().dateComponents([.month, .day], from: date)
        guard let m = c.month, let d = c.day else { return nil }
        return (m, d)
    }

    private var spoken: String {
        let when: String = md.map { "\($0.m)월 \($0.d)일" } ?? day
        if n < 0 { return "마감이 지났어요, \(when)" }
        return n == 0 ? "오늘 마감, \(when)" : "마감까지 \(n)일, \(when)"
    }

    private func left(_ color: Color) -> some View {
        Text(verbatim: n < 0 ? "마감 지남" : n == 0 ? "D-day" : "D-\(n)")
            .font(.footnote.weight(.bold))
            .monospacedDigit()
            .foregroundStyle(color)
            .fixedSize()
    }

    @ViewBuilder private func right(_ hot: Bool) -> some View {
        if let v = md {
            Text(verbatim: "\(v.m)/\(v.d) 마감")
                .font(.caption.weight(hot ? .bold : .regular))
                .monospacedDigit()
                .foregroundStyle(hot ? Theme.warn : Color.secondary)
                .fixedSize()
        }
    }

    private func bar(_ color: Color) -> some View {
        Capsule()
            .fill(Color(uiColor: .systemFill))
            .overlay(alignment: .leading) {
                GeometryReader { g in
                    Capsule().fill(color).frame(width: g.size.width * Self.fill(n))
                }
            }
            .frame(minWidth: 32, maxWidth: .infinity)
            .frame(height: 6)
    }
}

// 빨간 오류 안내 (줄바꿈 유지). retry 가 있으면 [다시 시도], close 가 있으면 [닫기]
struct ErrorBanner: View {
    let text: String
    var retry: (() -> Void)? = nil
    var close: (() -> Void)? = nil

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .top, spacing: 10) {
                Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(Theme.warn)
                Text(text).font(.subheadline).foregroundStyle(Color.primary).fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 0)
            }
            .accessibilityElement(children: .combine)
            if retry != nil || close != nil {
                HStack(spacing: 12) {
                    if let r = retry {
                        Button(action: r) { Label("다시 시도", systemImage: "arrow.clockwise") }
                            .buttonStyle(.bordered)
                            .buttonBorderShape(.capsule)
                            .controlSize(.large)
                    }
                    if let c = close {
                        Button("닫기", action: c).buttonStyle(.borderless).frame(minHeight: 44)
                    }
                }
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.warn.opacity(0.12)))
        .accessibilityElement(children: .contain)
    }
}

// 옮기기 창 단계 카드 안 빨간 상태 글 + [다시 시도] (사진·영상 저장 실패, 영상 실패, 인스타 실패)
struct StepFailLine: View {
    let text: String
    let retry: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Label(text, systemImage: "exclamationmark.circle.fill")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(Theme.warn)
                .fixedSize(horizontal: false, vertical: true)
            Button(action: retry) { Label("다시 시도", systemImage: "arrow.clockwise") }
                .buttonStyle(.bordered)
                .buttonBorderShape(.capsule)
                .controlSize(.large)
        }
        .accessibilityElement(children: .contain)
    }
}

// 안내 카드: 아이콘 + 문구 + 테두리 버튼 (채널 바뀜·사진 바뀜)
struct NoteCard: View {
    let icon: String
    let text: String
    let button: String
    let action: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .top, spacing: 10) {
                Image(systemName: icon).foregroundStyle(.secondary)
                Text(text).font(.subheadline).fixedSize(horizontal: false, vertical: true)
            }
            Button(button, action: action).buttonStyle(.bordered).controlSize(.regular)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.card))
    }
}

// 표시 문구 상자 (숨기기·끄기 없음, 확정_V01 2-3): 자물쇠 + 어디에 들어가는지 + '지울 수 없어요' + 문구 굵게
struct NoticeBox: View {
    let caption: String
    let lines: [String]

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Label(caption, systemImage: "lock.fill").font(.footnote.weight(.semibold)).foregroundStyle(.secondary)
            Text("꼭 들어가야 하는 표시라 지울 수 없어요").font(.caption).foregroundStyle(.secondary)
            ForEach(lines.indices, id: \.self) { i in
                Text(lines[i]).font(.body.weight(.bold)).fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.fill))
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
                Text(label).font(.subheadline.weight(.semibold)).foregroundStyle(.secondary)
            }
            input
                .keyboardType(keyboard)
                .inputBox()
                .accessibilityLabel(a11y.isEmpty ? label : a11y)
        }
        .onAppear { text = shown }
        .onChange(of: text) { _, new in
            let v = Rules.jsTrim(new)
            if v != raw && !(v.isEmpty && hidden.contains(raw)) { store.setField(key, v) }
        }
        .onChange(of: shown) { _, new in
            let typed = Rules.jsTrim(text)
            // 직접 친 글자가 목록 이름과 같아 저장값이 숨김 값이 된 경우는 그대로 둔다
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

extension View {
    // 테두리 없는 회색 입력칸 바탕
    func inputBox() -> some View {
        self
            .padding(.horizontal, 12)
            .padding(.vertical, 11)
            .background(RoundedRectangle(cornerRadius: 8, style: .continuous).fill(Color(uiColor: .tertiarySystemFill)))
    }
}

// 토스트: 위쪽 가운데 캡슐(시스템 반투명 재질). 뜰 때 화면 읽기로 읽어 준다. ms 뒤 사라지고 새 토스트가 오면 바로 교체
@MainActor struct ToastView: View {
    @EnvironmentObject var store: Store

    var body: some View {
        VStack {
            if let t = store.toast {
                Text(t.text)
                    .font(.subheadline.weight(.semibold))
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 18)
                    .padding(.vertical, 12)
                    .background(Capsule().fill(.regularMaterial))
                    .shadow(color: Color.black.opacity(0.15), radius: 8, y: 2)
                    .frame(maxWidth: 360)
                    .padding(.top, 8)
                    .padding(.horizontal, 16)
                    .transition(.move(edge: .top).combined(with: .opacity))
            }
        }
        .allowsHitTesting(false)
        .animation(.easeOut(duration: 0.2), value: store.toast)
        .task(id: store.toast?.id) { await hideLater() }
    }

    private func hideLater() async {
        guard let t = store.toast else { return }
        UIAccessibility.post(notification: .announcement, argument: t.text)
        do {
            try await Task.sleep(nanoseconds: UInt64(max(t.ms, 0)) * 1_000_000)
        } catch {
            return   // 새 토스트로 바뀌어 취소됨
        }
        if store.toast?.id == t.id { store.toast = nil }
    }
}

// 작은 회색 안내 문단 (** 로 감싼 곳은 굵게)
struct Hint: View {
    let text: String

    init(_ text: String) { self.text = text }

    var body: some View {
        Text(boldText(text))
            .font(.footnote)
            .foregroundStyle(.secondary)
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

// '[확인 필요…]' 부분을 연빨강 바탕 + 진빨강 글자 + 빨간 밑줄로 (웹 /\[확인 필요[^\]]*\]/g, .blk mark). 두 모드 고정색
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
        hit[AttributeScopes.SwiftUIAttributes.ForegroundColorAttribute.self] = Theme.markInk
        hit[AttributeScopes.SwiftUIAttributes.UnderlineStyleAttribute.self] = Text.LineStyle(pattern: .solid, color: Theme.markLine)
        out.append(hit)
        at = m.range.location + m.range.length
    }
    if at < ns.length { out.append(AttributedString(ns.substring(from: at))) }
    return out
}
