// 화면 C — 정보·사진 탭 (3.5, 웹 infoPane 순서, 사용자 결정 2026-12-19).
// 올릴 곳·글 종류·세부 칸(맨 위, 기본 펼침 — 접으면 그 글은 접힌 채로 기억, 웹 openFields ?? true)
// → 사진 카드[사진(0장이면 큰 [사진·영상 고르기] 상자) · 촬영 팁 · 가게·제품(이름·가이드 붙여넣기·'채운 칸' 한 줄·내돈내산·달력)]
// → 느낀 점(칩·직접 적기) → 질문 카드(안내 · 질문 · 배운 말투 · 기억한 말투) → 이 글 휴지통으로
import SwiftUI
import CoreTransferable

@MainActor struct InfoPane: View {
    @EnvironmentObject var store: Store
    let post: Post

    var body: some View {
        VStack(alignment: .leading, spacing: 24) {
            SettingsSection(post: post).id("settings")
            PhotoSection(post: post)
            FeelSection(post: post).id("feel")
            QaSection(post: post).id("qa")
            Button(role: .destructive) { store.delete() } label: {
                Text("이 글 휴지통으로").frame(maxWidth: .infinity, minHeight: 44).contentShape(Rectangle())
            }
            .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.card))
        }
    }
}

private func fieldInfo(_ k: String) -> (label: String, hint: String) {
    for f in Rules.FIELDS where f.key == k { return (f.label, f.hint) }
    return (k, "")
}

// ① 사진·영상 격자 (누르면 고르기 → 넣을 자리 누르면 옮기기, 마지막 칸 [추가])
@MainActor private struct PhotoSection: View {
    @EnvironmentObject var store: Store
    @Environment(\.dynamicTypeSize) private var dts
    let post: Post

    var body: some View {
        let need: Int = Rules.needPhotos(post)
        let note: String = need > 0 ? "가이드 기준 \(Rules.num(post.info["최소사진수"]))장 · \(need)장 더 필요"
            : post.media.isEmpty ? "글 순서대로 들어가요" : "\(post.media.count)개 · 촬영 순서"
        FormSection("사진·영상", note: note, noteColor: need > 0 ? Theme.warn : Color.secondary) {
            if post.media.isEmpty {
                dropBox.coach("drop")   // 3.5: [새 글 쓰기]는 글만 열고, 사진은 여기서 고른다 (웹 .drop)
            } else {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: dts.isAccessibilitySize ? 120 : 96), spacing: 8)], spacing: 8) {
                    ForEach(post.media.indices, id: \.self) { i in cell(i) }
                    addCell
                }
                .coach("photos")
                .sensoryFeedback(.selection, trigger: store.mSel)
                tools
            }
            ShotTips(post: post)
            TargetPart(post: post)   // 웹 photoSec 안 .subhead 가게·제품 (따로 있던 카드는 없앰)
        }
    }

    private func cell(_ i: Int) -> some View {
        let m: MediaItem = post.media[i]
        let on: Bool = store.mSel == i
        let selText: String = on ? " 선택됨" : ""
        let thumb: String? = m.thumb ?? (m.kind == "사진" ? m.file : nil)
        return Button { store.msel(i) } label: {
            Theme.fill
                .aspectRatio(1, contentMode: .fit)
                .overlay {
                    if m.file.isEmpty { GoneBox(m: m, small: true) } else { FileImage(rel: thumb, maxSide: 360) }   // 다른 기기에서 넣은 사진 (동기화)
                }
                .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                .opacity(on ? 0.6 : 1)
                .overlay(alignment: .topLeading) { NumberBadge(n: i + 1) }
                .overlay(alignment: .bottomLeading) { if i == 0 { RepBadge(text: "대표") } }   // 첫 사진 = 목록·네이버 대표 사진
                .overlay(alignment: .bottomTrailing) {
                    if m.kind == "영상" {
                        Image(systemName: "play.fill").font(.caption2).foregroundStyle(Color.white)
                            .padding(6).background(Circle().fill(Color.black.opacity(0.55))).padding(4)
                    }
                }
                .overlay(alignment: .topTrailing) {
                    if on {
                        Image(systemName: "checkmark.circle.fill").font(.title3)
                            .symbolRenderingMode(.palette)
                            .foregroundStyle(Color.white, Theme.brand).padding(4)
                    }
                }
                .overlay(RoundedRectangle(cornerRadius: 8, style: .continuous).stroke(on ? Theme.brand : Color.clear, lineWidth: 3))
                .contentShape(Rectangle())   // 칸 밖으로 넘친 사진(scaledToFill)이 옆 칸 누르기를 가로채지 않게
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text(verbatim: "\(m.kind) \(i + 1)\(i == 0 ? ", 대표 사진" : "")\(selText)"))
        .draggable(m.id)   // 끌어 옮기기 (사진 id 글자). 탭 두 번 방식도 그대로
        .dropDestination(for: String.self) { items, _ in
            guard let from = items.first, from != m.id else { return false }
            store.moveMedia(from, to: i)
            return true
        }
        .contextMenu {
            if m.kind == "사진" {
                Button { store.blurFaces(m.id) } label: { Label("얼굴 흐리게", systemImage: "eye.slash") }
            }
        }
        .accessibilityAction(named: Text("앞으로 옮기기")) { if i > 0 { store.moveMedia(m.id, to: i - 1) } }
        .accessibilityAction(named: Text("뒤로 옮기기")) { if i + 1 < post.media.count { store.moveMedia(m.id, to: i + 1) } }
    }

    // 사진 0장: 큰 점선 상자 버튼 → 사진 고르기 창 (PhotosPicker)
    private var dropBox: some View {
        Button { store.pick() } label: {
            VStack(spacing: 6) {
                Image(systemName: "photo.on.rectangle.angled").font(.title)
                Text("사진·영상 고르기").font(.headline)
                Text("여러 장을 한 번에 골라도 돼요").font(.footnote).foregroundStyle(.secondary)
            }
            .foregroundStyle(Theme.ink)
            .multilineTextAlignment(.center)
            .padding(.vertical, 28)
            .padding(.horizontal, 16)
            .frame(maxWidth: .infinity, minHeight: 140)
            .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.card))
            .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous)
                .strokeBorder(Color.secondary, style: StrokeStyle(lineWidth: 1.5, dash: [6, 5])))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
        .accessibilityLabel("사진·영상 고르기")
        .accessibilityHint("여러 장을 한 번에 골라도 돼요")
    }

    private var addCell: some View {
        Button { store.pick() } label: {
            // 사진 칸과 같은 방식(색 + aspectRatio)으로 그려야 칸 너비만큼 정사각형이 된다 (글자 크기로 줄어들지 않게)
            Theme.card
                .aspectRatio(1, contentMode: .fit)
                .overlay {
                    VStack(spacing: 4) {
                        Image(systemName: "plus").font(.title3)
                        Text("추가").font(.footnote.weight(.semibold))
                    }
                    .foregroundStyle(Theme.ink)
                }
                .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: 8, style: .continuous)
                    .strokeBorder(Color.secondary, style: StrokeStyle(lineWidth: 1.5, dash: [5, 4])))
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("사진·영상 추가")
    }

    @ViewBuilder private var tools: some View {
        if let i = store.mSel, i >= 0, i < post.media.count {
            Hint("**\(i + 1)번**을 옮기려면 넣을 자리의 사진을 누르세요.")
            Button(role: .destructive) { store.mdel() } label: {
                Label("이 \(post.media[i].kind) 빼기", systemImage: "xmark.circle")
            }
            .buttonStyle(.bordered)
        } else if post.media.count > 1 {
            Hint("순서를 바꾸려면 옮길 사진을 누르고 넣을 자리의 사진을 누르거나, 꾹 눌러 끌어다 놓으세요. 꾹 누르면 [얼굴 흐리게]도 있어요.")
        }
    }
}

// 사진 칸 왼쪽 위 번호 (흰 92% 바탕 + 잉크 숫자, 두 모드 고정. 네 귀퉁이: 번호·고름·대표·영상)
private struct NumberBadge: View {
    let n: Int

    var body: some View {
        Text("\(n)")
            .font(.caption2.weight(.bold))
            .monospacedDigit()
            .foregroundStyle(Theme.tapeInk)
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .background(Capsule().fill(Color.white.opacity(0.92)))
            .padding(4)
            .dynamicTypeSize(...DynamicTypeSize.accessibility1)   // 아주 큰 글씨에서 「대표」와 겹치지 않게
    }
}

// ② 분야별 촬영 팁 (웹 SHOTS, 사진 카드 안). 사진이 없으면 펼친 채 시작
@MainActor private struct ShotTips: View {
    let post: Post
    @State private var open: Bool? = nil

    var body: some View {
        let area: String = Rules.areaOf(post.info)
        if let shots = Rules.SHOTS[area] {
            DisclosureGroup(isExpanded: Binding(get: { open ?? post.media.isEmpty }, set: { open = $0 })) {
                VStack(alignment: .leading, spacing: 6) {
                    ForEach(shots, id: \.self) { s in
                        Text(verbatim: "· " + s).font(.subheadline).fixedSize(horizontal: false, vertical: true)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.top, 10)
            } label: {
                Label("\(area) 촬영 팁 — 이렇게 찍어 두면 글이 쉬워져요", systemImage: "camera")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(Color.primary)
            }
        }
    }
}

// ③ 가게·제품 (사진 카드 안, 웹 .subhead): 구분선 + 작은 제목 → 이름 · 가이드 붙여넣기 · '칸이름 ✓ · …' + [고치기] · 내돈내산 안내 · 달력 넣기
@MainActor private struct TargetPart: View {
    let post: Post

    var body: some View {
        let t: String = post.info["유형"]
        let guide: Bool = Rules.GUIDE.contains(t)
        let got: [String] = Rules.showOf(post).filter { !post.info[$0].isEmpty }
        let title: String = guide ? "가이드" : t == "쿠팡" ? "제품" : "가게·제품"
        let note: String = !got.isEmpty ? "자동으로 채운 칸 \(got.count)개" : guide ? "붙여넣으면 칸이 저절로 채워져요" : "이름만 적어도 돼요"
        Divider().padding(.top, 4)
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Text(title).font(.subheadline.weight(.semibold))
                .accessibilityAddTraits(.isHeader)
            Spacer(minLength: 8)
            Text(note).font(.footnote).foregroundStyle(.secondary)
                .multilineTextAlignment(.trailing)
                .fixedSize(horizontal: false, vertical: true)
        }
        FieldBox(key: "대상", label: fieldInfo("대상").label,
                 hint: guide ? "가이드를 붙여넣으면 저절로 채워져요" : fieldInfo("대상").hint)
        if guide { GuidePaste() }
        if !got.isEmpty { FilledLine(names: got.map { fieldInfo($0).label }) }
        if t == "내돈내산" {
            HStack(alignment: .top, spacing: 10) {
                Image(systemName: "info.circle").foregroundStyle(.secondary)
                Hint("내 돈으로 간 곳이라 [협찬] 표시는 넣지 않아요. **할인·서비스를 받았다면 아래 세부 칸 '제공받은 것'에 적어 주세요.**")
            }
        }
        CalRow(value: post.info["마감일"])
    }
}

// '가게 소개 ✓ · 마감일 ✓ …' + [고치기] (웹 .filled → openSet). 아주 큰 글씨면 버튼을 아래로
@MainActor private struct FilledLine: View {
    @EnvironmentObject var store: Store
    let names: [String]

    var body: some View {
        let text: String = names.map { $0 + " ✓" }.joined(separator: " · ")
        ViewThatFits(in: .horizontal) {
            HStack(alignment: .center, spacing: 8) { label(text); Spacer(minLength: 4); fix }
            VStack(alignment: .leading, spacing: 4) { label(text); fix }
        }
    }

    private func label(_ t: String) -> some View {
        Text(verbatim: t).font(.footnote).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
    }

    private var fix: some View {
        Button("고치기") { store.openSet() }
            .font(.footnote.weight(.semibold))
            .frame(minHeight: 44)
            .accessibilityHint("올릴 곳·글 종류·세부 칸을 펼쳐요")
    }
}

// ⑧ 올릴 곳·글 종류·세부 칸 (웹 #settings details, 기본 펼침). 머리 줄 = 요약 '블로그 · 체험단(레뷰) · 맛집 · 3칸 채움'
@MainActor private struct SettingsSection: View {
    @EnvironmentObject var store: Store
    let post: Post

    var body: some View {
        let open: Bool = post.openFields ?? true   // 웹 p.openFields ?? true: 기본 펼침, 접으면 그 글은 접힌 채로 기억
        VStack(alignment: .leading, spacing: 24) {
            Button {
                store.setOpenFields(!open)
            } label: {
                HStack(alignment: .center, spacing: 12) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("올릴 곳·글 종류·세부 칸").font(.headline).foregroundStyle(Color.primary)
                        Text(verbatim: summary).font(.footnote).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
                    }
                    Spacer(minLength: 8)
                    Image(systemName: "chevron.down")
                        .font(.footnote.weight(.semibold))
                        .foregroundStyle(.secondary)
                        .rotationEffect(.degrees(open ? 180 : 0))
                }
                .padding(16)
                .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.card))
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityValue(open ? "펼침" : "접힘")
            .accessibilityHint(open ? "누르면 접어요" : "누르면 펼쳐요")
            if open {
                ChannelSection(post: post)
                TypeSection(post: post)
                DetailSection(post: post)
            }
        }
    }

    private var summary: String {
        let c: String = post.info["채널"]
        let t: String = post.info["유형"], plat: String = post.info["플랫폼"]
        let filled: Int = Rules.showOf(post).filter { !post.info[$0].isEmpty }.count
        let area: String = Rules.areaOf(post.info)
        let parts: [String] = [c == "둘다" ? "블로그+인스타" : c.isEmpty ? "블로그" : c,
                               t + (t == "체험단" && !plat.isEmpty ? "(\(plat))" : ""),
                               area.isEmpty ? "기타" : area]
        return parts.joined(separator: " · ") + (filled > 0 ? " · \(filled)칸 채움" : "")
    }
}

// 어디에 올릴까요 (블로그 | 릴스 | 둘 다 + 설명). 아주 큰 글씨면 체크 줄 3개
@MainActor private struct ChannelSection: View {
    @EnvironmentObject var store: Store
    @Environment(\.dynamicTypeSize) private var dts
    let post: Post

    private static let names: [String: String] = ["블로그": "블로그", "인스타": "릴스", "둘다": "둘 다"]
    private static let descs: [String: String] = ["블로그": "네이버 블로그 글", "인스타": "인스타 릴스·캡션", "둘다": "블로그 + 릴스 한 번에"]

    var body: some View {
        let chan: String = post.info["채널"].isEmpty ? "블로그" : post.info["채널"]
        FormSection("어디에 올릴까요", footer: foot) {
            Group {
                if dts.isAccessibilitySize { rows(chan) } else { segments(chan) }
            }
            .coach("chan")
        }
    }

    private var foot: String {
        if Rules.both(post) {
            return "[초안 만들기]를 한 번 누르면 **블로그 글과 인스타 릴스가 각각** 만들어져요. 목록에 글이 2개 생겨요."
        }
        if Rules.isReels(post) {
            return "사진·영상으로 **20~40초 세로 릴스**(장면·자막)와 캡션·해시태그 5개를 만들어요. 영상 파일도 이 앱에서 바로 만들 수 있어요."
        }
        return ""
    }

    private func segments(_ chan: String) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Picker("어디에 올릴까요", selection: Binding(get: { chan }, set: { store.setRadio("채널", $0) })) {
                ForEach(Rules.CHANNELS.map { $0.value }, id: \.self) { v in
                    Text(Self.names[v] ?? v).tag(v)
                }
            }
            .pickerStyle(.segmented)
            .sensoryFeedback(.selection, trigger: chan)
            Text(Self.descs[chan] ?? "").font(.footnote).foregroundStyle(.secondary)
        }
    }

    private func rows(_ chan: String) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(Rules.CHANNELS.map { $0.value }, id: \.self) { v in
                CheckRow(title: Self.names[v] ?? v, desc: Self.descs[v] ?? "", tape: false, on: chan == v) {
                    store.setRadio("채널", v)
                }
            }
        }
    }
}

// 설정 앱 방식 선택 줄: 이름(글 종류면 테이프) + 회색 설명 + 고르면 오른쪽 잉크 체크
private struct CheckRow: View {
    let title: String
    let desc: String
    let tape: Bool
    let on: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 4) {
                    if tape { TapeLabel(title) } else { Text(title).font(.body).foregroundStyle(Color.primary) }
                    Text(desc).font(.footnote).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 8)
                if on { Image(systemName: "checkmark").font(.body.weight(.semibold)).foregroundStyle(Theme.ink) }
            }
            .frame(minHeight: 44)
            .padding(.vertical, 4)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

// 글 종류(체크 줄 4개) · 분야 · 체험단 사이트 (가게·제품 이름은 사진 카드 안 TargetPart)
@MainActor private struct TypeSection: View {
    @EnvironmentObject var store: Store
    let post: Post

    var body: some View {
        let t: String = post.info["유형"]
        FormSection("글 종류") {
            VStack(alignment: .leading, spacing: 0) {
                ForEach(Rules.TYPES.map { $0.name }, id: \.self) { name in
                    CheckRow(title: name, desc: Rules.TYPES.first(where: { $0.name == name })?.desc ?? "",
                             tape: true, on: t == name) {
                        store.setRadio("유형", name)
                    }
                    if name != Rules.TYPES.last?.name { Divider() }
                }
            }
            .coach("type")
            .sensoryFeedback(.selection, trigger: t)
            Divider()
            MenuRow(title: "분야", value: Rules.areaOf(post.info), options: Rules.AREAS + [""], empty: "기타") {
                store.setRadio("분야", $0)
            }
            Hint("블로그 카테고리에 맞춰 골라 주세요. 질문·촬영 팁·글 구성이 분야에 맞게 바뀌어요.")
            if t == "체험단" { SiteRow(post: post) }
        }
    }
}

// 이름 + 오른쪽 메뉴 (분야)
private struct MenuRow: View {
    let title: String
    let value: String
    let options: [String]
    let empty: String
    let pick: (String) -> Void

    var body: some View {
        HStack {
            Text(title).font(.body)
            Spacer()
            Picker(title, selection: Binding(get: { value }, set: { pick($0) })) {
                ForEach(options, id: \.self) { v in
                    Text(v.isEmpty ? empty : v).tag(v)
                }
            }
            .pickerStyle(.menu)
            .labelsHidden()
        }
    }
}

// 체험단 사이트 메뉴 + '다른 곳이면 적어 주세요'. 직접 적은 이름은 메뉴에서 「직접 적음」으로 보이고, 고르기 전엔 지우지 않는다
@MainActor private struct SiteRow: View {
    @EnvironmentObject var store: Store
    let post: Post

    var body: some View {
        let cur: String = post.info["플랫폼"]
        let custom: Bool = !cur.isEmpty && !Rules.PLATFORMS.contains(cur)
        VStack(alignment: .leading, spacing: 10) {
            MenuRow(title: "체험단 사이트", value: custom ? "" : cur, options: [""] + Rules.PLATFORMS,
                    empty: custom ? "직접 적음" : "고르지 않음") { v in
                if !(v.isEmpty && custom) { store.setRadio("플랫폼", v) }
            }
            FieldBox(key: "플랫폼", label: "", hint: "다른 곳이면 적어 주세요", hidden: Rules.PLATFORMS, a11y: "다른 체험단 사이트")
        }
    }
}

// ⑤ 느낀 점 (머리글에 따라하기 feel · 캡슐 칩 · 직접 적기 · 안내. 질문은 아래 질문 카드로 뗌)
@MainActor private struct FeelSection: View {
    @EnvironmentObject var store: Store
    let post: Post

    var body: some View {
        let base: [String] = Rules.FEEL[Rules.areaOf(post.info)] ?? Rules.FEEL[""] ?? []
        let picked: [String] = post.info.chips
        let chips: [String] = base + picked.filter { !base.contains($0) }
        FormSection("느낀 점", note: "체크만 해도 돼요", coachID: "feel") {
            Flow(spacing: 8) {
                ForEach(chips, id: \.self) { c in
                    ChipToggle(text: c, on: picked.contains(c)) { store.toggleChip(c) }
                }
            }
            .sensoryFeedback(.selection, trigger: picked)
            FieldBox(key: "느낌", label: "",
                     hint: "더 하고 싶은 말, 가격·메뉴처럼 아는 사실을 적어 주세요. 키보드의 마이크 버튼을 누르면 말로 적을 수 있어요.",
                     multiline: true, a11y: "느낀 점 직접 적기")
            Hint("AI 는 여기 적은 것과 사진에 보이는 것만 써요. 아쉬운 점도 한 가지 적어 주면 글이 더 믿음직해져요.")   // 웹 feelSec: 카드 안 맨 아래
        }
    }
}

// ⑥ 인터뷰 질문 카드 (웹 qaSec): 안내 줄 → 질문 칸 → 배운 말투·기억한 말투. 빈칸은 글에 안 들어감.
// [질문에 답하러 가기](store.qaFocus)로 오면 첫 빈칸에 커서
@MainActor private struct QaSection: View {
    @EnvironmentObject var store: Store
    let post: Post
    @FocusState private var focus: String?
    private static var handled = 0   // 이미 처리한 qaFocus 값 (탭을 다시 열 때마다 커서가 가지 않게)

    var body: some View {
        let qs = Rules.questions(post)
        FormSection(Rules.isReels(post) ? "질문에 답하면 마지막 표가 채워져요" : "질문에 답하면 글이 길어져요", note: "\(Rules.answers(post).count)/\(qs.count) 답함") {
            Hint("아는 것만 짧게 적으세요. 빈칸은 글에 안 들어가요. 키보드 마이크로 말해도 돼요.")
            let names: [String] = qs.map { $0.q }
            ForEach(Array(names.enumerated()), id: \.element) { i, q in
                QaField(q: q, ex: qs[i].ex, next: i + 1 < names.count ? names[i + 1] : nil, focus: $focus)
            }
            StyleLines(post: post)
        }
        .task(id: store.qaFocus) { await focusFirstEmpty(qs.map { $0.q }) }
    }

    private func focusFirstEmpty(_ qs: [String]) async {
        let n = store.qaFocus
        guard n != Self.handled else { return }
        Self.handled = n
        try? await Task.sleep(nanoseconds: 450_000_000)   // 탭이 바뀌고 스크롤이 끝난 뒤
        let answers: [String: String] = store.cur?.info.answers ?? [:]
        focus = qs.first { (answers[$0] ?? "").isEmpty }
    }
}

@MainActor struct QaField: View {
    @EnvironmentObject var store: Store
    let q: String
    let ex: String
    let next: String?   // [다음]으로 갈 질문 (마지막이면 nil → [완료])
    let focus: FocusState<String?>.Binding
    @State private var text = ""
    private var saved: String { store.cur?.info.answers?[q] ?? "" }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(q).font(.subheadline.weight(.semibold)).foregroundStyle(.secondary)
            TextField(ex, text: $text)
                .focused(focus, equals: q)
                .submitLabel(next == nil ? .done : .next)
                .onSubmit { focus.wrappedValue = next }
                .inputBox()
                .accessibilityLabel(q)
        }
        .onAppear { text = saved }
        .onChange(of: text) { _, new in if Rules.jsTrim(new) != saved { store.setAnswer(q, new) } }
        .onChange(of: saved) { _, new in if new != Rules.jsTrim(text) { text = new } }
    }
}

// ⑦ 질문 카드 맨 아래 말투 두 줄 (있을 때만): 배운 말투 [보기·바꾸기](블로그만) · 기억한 말투 [잊기]
@MainActor private struct StyleLines: View {
    @EnvironmentObject var store: Store
    let post: Post

    var body: some View {
        let style: [String] = store.styleOf(post)
        if !store.myStyle.isEmpty && !Rules.isReels(post) {
            StyleLine(text: "내 예전 글에서 배운 말투로 써요.", button: "보기·바꾸기") { store.myStyleOpen = true }
        }
        if !style.isEmpty {
            StyleLine(text: "기억한 내 말투: **\(style.joined(separator: " · "))** — 초안을 처음부터 이렇게 써요.", button: "잊기") { store.forgetStyle() }
        }
    }
}

// 회색 안내(**굵게** 지원) + 글자 버튼. 아주 큰 글씨면 버튼을 아래로
private struct StyleLine: View {
    let text: String
    let button: String
    let act: () -> Void

    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(alignment: .center, spacing: 8) { label; Spacer(minLength: 4); btn }
            VStack(alignment: .leading, spacing: 4) { label; btn }
        }
    }

    private var label: some View {
        Text(boldText(text)).font(.subheadline).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
    }

    private var btn: some View {
        Button(button, action: act).font(.subheadline.weight(.semibold)).frame(minHeight: 44)
    }
}

// 세부 칸 (웹 #settings 안 '세부 정보'): 칸을 바로 보여 준다. 가이드 붙여넣기는 사진 카드 안 TargetPart
@MainActor private struct DetailSection: View {
    @EnvironmentObject var store: Store
    let post: Post
    @State private var dayOpen = false

    var body: some View {
        let t: String = post.info["유형"]
        let show: [String] = Rules.showOf(post)
        let title: String = t == "쿠팡" ? "링크·제공받은 것" : "세부 정보"
        let note: String = Rules.GUIDE.contains(t) ? "가이드에서 채워져요" : "비워 둬도 돼요"
        FormSection(title, note: note, footer: Rules.DATA_NOTE) {
            ForEach(show, id: \.self) { k in field(k) }
        }
        .sheet(isPresented: $dayOpen) {
            DaySheet(start: Rules.dayDate(post.info["마감일"]) ?? Date()).environmentObject(store).tint(Theme.ink)
        }
    }

    @ViewBuilder private func field(_ k: String) -> some View {
        let f = fieldInfo(k)
        if k == "마감일" {
            DayRow(label: f.label, value: post.info["마감일"]) { dayOpen = true }   // [달력에 넣기]는 위 가게·제품 칸에
        } else {
            FieldBox(key: k, label: f.label,
                     hint: k == "지도" && store.naverFill ? f.hint + ". 비워 두면 초안 만들 때 가게 이름으로 네이버에서 찾아 넣어요" : f.hint,
                     keyboard: (k.contains("최소") || k.contains("횟수")) ? .numberPad : .default, multiline: k == "소개")
            if k == "지도" && Rules.PLACES.contains(Rules.areaOf(post.info)) { MapFind(name: post.info["대상"]) }
        }
    }
}

// 가이드: 위 안내 + 시스템 [붙여넣기](따라하기 guide) + 붙여넣기 칸(저장 안 함)
@MainActor private struct GuidePaste: View {
    @EnvironmentObject var store: Store
    @State private var pasted = ""

    var body: some View {
        let s: Store = store
        VStack(alignment: .leading, spacing: 10) {
            Hint("체험단 캠페인 화면을 **업체 소개부터 가이드까지 통째로** 복사한 뒤 아래 [붙여넣기]를 누르세요. 버튼이 안 되면 그 아래 칸에 길게 눌러 붙여넣으세요.")
            PasteButton(payloadType: String.self) { items in
                let text: String = items.first ?? ""
                Task { @MainActor in s.guide(text) }
            }
            .labelStyle(.titleAndIcon)
            .buttonBorderShape(.capsule)
            .tint(Theme.pasteFill)   // 시스템 붙여넣기 버튼은 글자가 흰색 고정이라 잉크 대신 한 단계 약한 회색 (주 버튼과 구별)
            .coach("guide")
            TextField("여기에 붙여넣어도 돼요", text: $pasted, axis: .vertical)
                .lineLimit(2...6)
                .inputBox()
                .accessibilityLabel("가이드 붙여넣기 칸")
                .onChange(of: pasted) { old, new in
                    // ponytail: 한 번에 10자 이상 늘면 붙여넣기로 본다. 작업 중이면 무시(웹과 같음)
                    if new.count - old.count >= 10 && s.cur?.job == nil { s.guide(new) }
                }
        }
    }
}

// 「리뷰 마감일」 줄: 오른쪽에 「12월 24일」 또는 회색 「없음」 + 꺾쇠 → 누르면 달력 창(DaySheet)
private struct DayRow: View {
    let label: String
    let value: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack {
                Text(label).font(.body).foregroundStyle(Color.primary)
                Spacer()
                Text(shown).font(.body).monospacedDigit().foregroundStyle(value.isEmpty ? Color.secondary : Color.primary)
                Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
            }
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("\(label) \(value.isEmpty ? "없음" : shown)")
    }

    // 'YYYY-MM-DD' → '12월 24일' (꼴이 다르면 그대로)
    private var shown: String {
        if value.isEmpty { return "없음" }
        let p = value.split(separator: "-")
        guard p.count == 3, let m = Int(p[1]), let d = Int(p[2]) else { return value }
        return "\(m)월 \(d)일"
    }
}

// 마감일이 YYYY-MM-DD 꼴이면 '마감일 MM/DD 달력에 넣기' (가게·제품 칸 아래, 따라하기 cal)
@MainActor private struct CalRow: View {
    @EnvironmentObject var store: Store
    let value: String

    var body: some View {
        if value.range(of: "^\\d{4}-\\d{2}-\\d{2}$", options: .regularExpression) != nil {
            let md: String = String(value.dropFirst(5)).replacingOccurrences(of: "-", with: "/")
            Button { store.cal() } label: {
                Label("마감일 \(md) 달력에 넣기", systemImage: "calendar.badge.plus").font(.body.weight(.semibold))
            }
            .buttonStyle(.bordered)
            .coach("cal")
        }
    }
}

// 웹 index.html '네이버 지도에서 주소 찾기' (검색어 = 가게 이름). 주소 칸 바로 아래
@MainActor private struct MapFind: View {
    @EnvironmentObject var store: Store
    let name: String

    var body: some View {
        // encodeURIComponent 와 같은 글자만 그대로 둔다 (한글·공백은 %인코딩)
        let keep = CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_.!~*'()")
        let q: String = name.addingPercentEncoding(withAllowedCharacters: keep) ?? ""
        let s: Store = store
        VStack(alignment: .leading, spacing: 6) {
            Button { s.openURL("https://map.naver.com/p/search/" + q) } label: { linkLabel("네이버 지도에서 주소 찾기") }
            Divider()
            Button { s.openURL("https://www.google.com/maps/search/?api=1&query=" + q) } label: { linkLabel("해외면 구글 지도에서") }
            Hint("가게를 눌러 주소를 복사해 '주소' 칸에 붙여넣으세요. 글 끝에 위치와 지도 링크가 들어가요 — 국내는 **네이버 지도**, 해외 주소(영문·현지 주소, 또는 '일본 …'처럼 나라 이름으로 시작)는 **구글 지도**.")
        }
    }

    private func linkLabel(_ t: String) -> some View {
        HStack {
            Text(t).font(.body)
            Spacer()
            Image(systemName: "arrow.up.right").font(.footnote.weight(.semibold))
        }
        .frame(minHeight: 44)
        .contentShape(Rectangle())
    }
}

// 마감일 고르기 창: 달력 + [비우기]·[확인]. 저장값은 YYYY-MM-DD (현지 시간대)
@MainActor private struct DaySheet: View {
    @EnvironmentObject var store: Store
    @Environment(\.dismiss) private var dismiss
    @State private var day: Date

    init(start: Date) { _day = State(initialValue: start) }

    var body: some View {
        VStack(spacing: 16) {
            Text("리뷰 마감일").font(.headline)
            DatePicker("리뷰 마감일", selection: $day, displayedComponents: .date)
                .datePickerStyle(.graphical)
                .labelsHidden()
                .tint(Theme.dateTint)   // 오늘을 고르면 강조색 원 + 흰 숫자 → 어두운 모드 잉크(밝은색)면 안 보여서
                .environment(\.locale, Locale(identifier: "ko_KR"))
            HStack(spacing: 8) {
                Button { store.setField("마감일", ""); dismiss() } label: { Text("비우기").frame(maxWidth: .infinity) }
                    .buttonStyle(.bordered)
                Button { store.setField("마감일", Rules.dayString(day)); dismiss() } label: { Text("확인").frame(maxWidth: .infinity) }
                    .buttonStyle(.ink)
            }
            .buttonBorderShape(.capsule)
            .controlSize(.large)
            Spacer(minLength: 0)
        }
        .padding(20)
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
    }
}
