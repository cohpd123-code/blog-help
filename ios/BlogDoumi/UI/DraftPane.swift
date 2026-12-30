// 화면 D — 초안 탭: 블로그 (확정_V01 2-5, 아이폰 V01 D1~E6) + 검사 경고 카드(릴스와 공용) + 안내 카드.
// 초안 탭에는 복사 버튼을 만들지 않는다 (옮기기 창에서만 복사해야 표시 문구 확인·단계 완료 표시가 지켜짐)
import SwiftUI

// 블록의 사진 찾기: p.media 에서 id == d.media[b.media - 1].file (없으면 nil = 지워진 사진)
func sourceOf(_ p: Post, _ d: Draft, _ b: Block) -> MediaItem? {
    guard let n = b.media, n >= 1, n <= d.media.count else { return nil }
    let id = d.media[n - 1].file
    return p.media.first { $0.id == id }
}

// 블록의 종류 이름('사진'·'영상', 번호가 틀리면 '')
func kindOf(_ d: Draft, _ b: Block) -> String {
    guard let n = b.media, n >= 1, n <= d.media.count else { return "" }
    return d.media[n - 1].kind
}

// 초안 위 공통 안내: 채널 바뀜(swap) · 사진 바뀜
@MainActor struct DraftNotes: View {
    @EnvironmentObject var store: Store
    let post: Post
    let draft: Draft

    /// 아직 [맞아요]를 누르지 않은 메뉴판 가격 줄
    private var unread: String? {
        guard draft.isReels, let r = draft.cardRead, !r.isEmpty, r != post.cardOk else { return nil }
        return r
    }

    var body: some View {
        let ig: Bool = Rules.isReels(post)
        if draft.isReels != ig {
            NoteCard(icon: "arrow.triangle.2.circlepath",
                     text: "올릴 곳을 \(ig ? "인스타" : "블로그")로 바꾸셨어요. 지금 초안은 \(draft.isReels ? "인스타 릴스예요" : "블로그 글이에요").",
                     button: ig ? "릴스로 다시 만들기" : "블로그 글로 다시 만들기") { store.redraft() }
        }
        if let won = unread {   // 웹 readBox: 메뉴판에서 읽은 가격은 올리기 전에 눈으로. [맞아요]를 누르면 표가 바뀔 때까지 숨긴다
            NoteCard(icon: "wonsign.circle", text: "메뉴판 사진에서 읽은 가격이에요. 사진과 같은지 봐 주세요: \(won)", button: "맞아요",
                     other: ("고치기", { store.prefill("마지막 표 가격을 ") })) { store.edit(post.id) { $0.cardOk = won } }
        }
        if post.mediaChanged {
            if draft.isReels {
                NoteCard(icon: "photo.badge.exclamationmark", text: "사진이 바뀌었어요.", button: "바뀐 사진으로 다시 만들기") { store.redraft() }
            } else {
                NoteCard(icon: "photo.badge.exclamationmark", text: "사진이 바뀌었어요. 초안에는 아직 반영되지 않았어요.",
                         button: "바뀐 사진으로 다시 쓰기") { store.redraft() }
            }
        } else if let was = post.draftFeel, Rules.feeling(post) != was {   // 웹 feelBox (사진도 바뀌었으면 위 안내 하나만)
            NoteCard(icon: "text.bubble", text: "질문 답·느낀 점이 바뀌었어요. 초안에는 아직 반영되지 않았어요.",
                     button: "바뀐 내용 반영하기") { store.feelFix() }
        } else if draft.isReels, unread == nil, (draft.card ?? []).count < 4,
                  Rules.answers(post).count < Rules.questions(post).count {
            // 웹 cardBox: 끝 표가 4줄이 안 되면 질문에 더 답하면 채워진다고 (사용자 2026-12-20 세부 스노쿨링 릴스). 가격 확인 안내가 있으면 그것만
            NoteCard(icon: "rectangle.and.text.magnifyingglass", text: "주차·쉬는 시간·가격을 질문에 적고 다시 만들면 마지막 표에 들어가요.",
                     button: "질문에 답하러 가기") { store.goQa() }
        }
    }
}

// 검사 결과 카드: 통과면 초록, 아니면 빨간 머리 + 줄마다 문구와 버튼(줄바꿈 배치). Rules.warnRows 결과만 그린다
@MainActor struct WarnBox: View {
    @EnvironmentObject var store: Store
    let post: Post
    let draft: Draft

    var body: some View {
        if post.warns.isEmpty {
            HStack(alignment: .top, spacing: 10) {
                Image(systemName: "checkmark.seal.fill").foregroundStyle(Color.green)
                Text("검사 통과 — 표시 문구·필수 항목이 모두 들어 있어요").font(.subheadline.weight(.semibold))
                Spacer(minLength: 0)
            }
            .padding(16)
            .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Color.green.opacity(0.12)))
        } else {
            list
        }
    }

    private var list: some View {
        let rows: [WarnRow] = Rules.warnRows(post.warns, draft)
        let reqs: [String] = Rules.requests(post.warns)
        // P1-2 고치는 길 하나로: AI 가 고칠 수 있는 경고는 맨 위 [모두 고치기] 하나 (경고마다 요청 버튼 없음)
        return VStack(alignment: .leading, spacing: 14) {
            Label("올리기 전에 고칠 것 \(post.warns.count)건", systemImage: "exclamationmark.triangle.fill")
                .font(.headline)
                .foregroundStyle(Theme.warn)
            if !reqs.isEmpty {
                Button { store.ask(reqs.joined(separator: " / ")) } label: {
                    Label(reqs.count > 1 ? "모두 고치기 (\(reqs.count)건)" : "모두 고치기", systemImage: "checkmark")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.ink)
                .controlSize(.large)
            }
            ForEach(rows.indices, id: \.self) { i in
                Divider()
                WarnRowView(row: rows[i])
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.warn.opacity(0.08)))
    }
}

@MainActor private struct WarnRowView: View {
    @EnvironmentObject var store: Store
    let row: WarnRow

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(row.text).font(.subheadline).fixedSize(horizontal: false, vertical: true)
            if !row.buttons.isEmpty {
                Flow(spacing: 8) {
                    ForEach(row.buttons.indices, id: \.self) { j in button(row.buttons[j]) }
                }
                .buttonStyle(.bordered)
                .controlSize(.regular)
            }
        }
    }

    @ViewBuilder private func button(_ b: WarnBtn) -> some View {
        switch b {
        case .ask(let label, let q):
            Button(label) { store.ask(q) }
        case .prefill(let label, let text):
            Button(label) { store.prefill(text) }
        case .pickMore:
            Button { store.pickMore() } label: { Label("사진 더 고르기", systemImage: "photo") }
        case .goInfo:
            Button("정보 칸 채우러 가기") { store.setTab(.info) }
        case .goQa:
            Button("질문에 답하러 가기") { store.goQa() }
        }
    }
}

// 고친 문구 계산 ('3번 고친 글' / '첫 초안 · 고칠 것 n건 자동으로 고침' / '첫 초안')
func madeNote(_ d: Draft, unit: String) -> String {
    if d.revision > 0 { return "\(d.revision)번 고친 \(unit)" }
    return d.auto > 0 ? "첫 초안 · 고칠 것 \(d.auto)건 자동으로 고침" : "첫 초안"
}

// 고른 블록·장면 모양: 잉크 2 실선 + 아주 옅은 바탕 (주황은 '지금' 표시에만, 확정 2-3)
struct SelectBox: ViewModifier {
    let on: Bool

    func body(content: Content) -> some View {
        content
            .padding(10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(on ? Color.primary.opacity(0.04) : Color.clear))
            .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).stroke(on ? Theme.ink : Color.clear, lineWidth: 2))
            .contentShape(Rectangle())
    }
}

@MainActor struct DraftPane: View {
    @EnvironmentObject var store: Store
    let post: Post
    let draft: Draft

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            DraftNotes(post: post, draft: draft)
            WarnBox(post: post, draft: draft).coach("warns")
            BlogPaper(post: post, draft: draft)
            ReportButton()
        }
        .sensoryFeedback(.selection, trigger: store.sel)
    }
}

// 초안 맨 아래 [AI 글 신고] (블로그·릴스 공용, 앱 심사 '생성형 AI 콘텐츠 신고' 기준). 서버 /api/report 로 보낸다
@MainActor struct ReportButton: View {
    @EnvironmentObject var store: Store
    @State private var open = false

    var body: some View {
        Button { open = true } label: {
            Label("AI 글 신고", systemImage: "flag")
                .font(.footnote.weight(.semibold))
                .frame(maxWidth: .infinity, minHeight: 44)
        }
        .buttonStyle(.borderless)
        .foregroundStyle(.secondary)
        .accessibilityHint("AI 가 쓴 글에 문제가 있으면 알려 주세요")
        .sheet(isPresented: $open) { ReportSheet().environmentObject(store) }
    }
}

@MainActor private struct ReportSheet: View {
    @EnvironmentObject var store: Store
    @Environment(\.dismiss) private var dismiss
    @State private var reason = "불쾌하거나 위험한 내용"
    @State private var note = ""
    private static let reasons = ["불쾌하거나 위험한 내용", "사실과 다른 내용", "그 밖"]

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Picker("이유", selection: $reason) {
                        ForEach(Self.reasons, id: \.self) { r in Text(r).tag(r) }
                    }
                    .pickerStyle(.inline)
                    .labelsHidden()
                } header: {
                    Text("어떤 문제가 있나요?")
                }
                Section {
                    TextField("직접 적기 (안 적어도 돼요)", text: $note, axis: .vertical)
                        .lineLimit(2...6)
                        .accessibilityLabel("직접 적기")
                } footer: {
                    Text("이 초안 앞부분(500자)과 함께 보내요. 사진은 보내지 않아요.")
                }
            }
            .navigationTitle("AI 글 신고")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("취소") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("보내기") {
                        store.report(reason: reason, note: note)
                        dismiss()
                    }
                }
            }
        }
        .tint(Theme.ink)
        .presentationDetents([.medium, .large])
    }
}

// 본문 카드: 제목 → 메타 → 표시 문구 → 블록들 → 가격 확인하기(쿠팡)·위치·지도·해시태그
@MainActor private struct BlogPaper: View {
    let post: Post
    let draft: Draft

    var body: some View {
        let rep: Int? = draft.blocks.firstIndex { $0.media != nil }   // 첫 사진 블록 = [사진 01] = 대표 사진
        VStack(alignment: .leading, spacing: 14) {
            Text(draft.title).font(.title2.weight(.bold)).fixedSize(horizontal: false, vertical: true)
            Text("\(madeNote(draft, unit: "글")) · 문단이나 사진을 누르면 그 부분만 고칠 수 있어요")
                .font(.footnote).foregroundStyle(.secondary)
            if !draft.notice.isEmpty { NoticeBox(caption: "네이버 본문 첫 줄에 들어가는 문구", lines: draft.notice) }
            ForEach(draft.blocks.indices, id: \.self) { i in
                if i == 0 {
                    BlogBlock(post: post, draft: draft, i: i, rep: rep == i).id("blk\(i)").coach("blk")
                } else {
                    BlogBlock(post: post, draft: draft, i: i, rep: rep == i).id("blk\(i)")
                }
            }
            links
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.card))
    }

    @ViewBuilder private var links: some View {
        if let l = draft.link, !l.isEmpty { Text(verbatim: Rules.BUY + l).font(.subheadline).foregroundStyle(.secondary) }   // W-05
        if let pl = draft.place, !pl.isEmpty { Text(verbatim: "📍 위치: \(pl)").font(.subheadline).foregroundStyle(.secondary) }
        if let m = draft.map, !m.isEmpty, let u = URL(string: m) {
            Link(destination: u) { Text(verbatim: "🗺️ \(Rules.mapLabel(draft)): \(m)").multilineTextAlignment(.leading) }
                .font(.subheadline).foregroundStyle(Theme.link)
        }
        Text(verbatim: draft.hashtags.joined(separator: " ")).font(.subheadline).foregroundStyle(Theme.link)
    }
}

// 블록 하나: 사진 칸 + 글 칸. 누르면 선택(버튼들이 줄바꿈으로 펼쳐짐).
// 네이버 글처럼 보이게 「문단 N」「사진 N」 이름표는 고른 블록에만 (확정 D8). 복사되는 본문(exportText)은 그대로
@MainActor private struct BlogBlock: View {
    @EnvironmentObject var store: Store
    let post: Post
    let draft: Draft
    let i: Int
    let rep: Bool

    var body: some View {
        let b: Block = draft.blocks[i]
        let on: Bool = store.sel == i
        let (hd, rest) = (b.media ?? 0) != 0 ? Rules.headOf(b.text) : ("", b.text)   // 소제목은 사진 위 (W-03, 복사도 이 순서)
        VStack(alignment: .leading, spacing: 8) {
            if !hd.isEmpty {
                Text(verbatim: hd).font(.body.weight(.bold)).fixedSize(horizontal: false, vertical: true)
                    .accessibilityAddTraits(.isHeader)
            }
            if let n = b.media { figure(b, n: n, on: on) }
            if !rest.isEmpty {
                if on { Text("문단 \(i + 1)").font(.caption).foregroundStyle(.secondary) }
                if let name = placeName(b) {
                    PlaceSpot(name: name)
                } else {
                    Text(markText(rest)).font(.body).lineSpacing(6)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            if let l = draft.link, !l.isEmpty, b.text.hasPrefix("✅") {   // 쿠팡 링크: 한눈에 정리 아래 (W-05)
                Text(verbatim: Rules.BUY + l).font(.subheadline).foregroundStyle(.secondary)
            }
            if on { tools(b) }
        }
        .modifier(SelectBox(on: on))
        .onTapGesture { if !on { store.blk(i) } }
        .accessibilityAddTraits(on ? .isSelected : .isButton)
        .accessibilityHint(Text(verbatim: on ? "" : "누르면 이 부분만 고칠 수 있어요"))
    }

    // 서버 place_spot 줄 '[장소 넣기: 가게 이름] ← …' 이면 가게 이름 (사진 블록·다른 글이면 nil)
    private func placeName(_ b: Block) -> String? {
        guard b.media == nil, b.text.hasPrefix("[장소 넣기") else { return nil }
        let rest = b.text.dropFirst("[장소 넣기".count)
        let inside = rest.split(separator: "]", maxSplits: 1, omittingEmptySubsequences: false).first ?? ""
        let name = inside.drop(while: { $0 == ":" || $0 == " " })
        return String(name).trimmingCharacters(in: .whitespaces)
    }

    @ViewBuilder private func figure(_ b: Block, n: Int, on: Bool) -> some View {
        let kind: String = kindOf(draft, b)
        if on { Text("\(kind) \(n)").font(.caption).foregroundStyle(.secondary) }
        Group {
            if let m = sourceOf(post, draft, b) {
                if m.file.isEmpty {   // 다른 기기에서 넣은 사진·영상 (동기화): 썸네일을 흐리게 + 안내
                    RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.fill)
                        .aspectRatio(4 / 3, contentMode: .fit)
                        .frame(maxWidth: .infinity)
                        .overlay { GoneBox(m: m) }
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                } else if m.kind == "영상" {
                    VideoBox(rel: m.file).aspectRatio(16 / 9, contentMode: .fit).frame(maxWidth: .infinity)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                } else {
                    FileImage(rel: m.file, maxSide: 1440).frame(maxWidth: .infinity)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                }
            } else {
                RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.fill)   // 사진 자리 크기(4:3)는 지켜 「대표 사진」 표시와 겹치지 않게
                    .aspectRatio(4 / 3, contentMode: .fit)
                    .frame(maxWidth: .infinity)
                    .overlay {
                        Label("이 사진은 보관함에서 지워졌어요", systemImage: "photo.slash")
                            .font(.subheadline).foregroundStyle(.secondary)
                            .multilineTextAlignment(.center).padding(12)
                    }
            }
        }
        .overlay(alignment: .topLeading) { if rep { RepBadge(text: "대표 사진").padding(4) } }
        .accessibilityLabel(rep ? Text("\(kind) \(n), 대표 사진") : Text("\(kind) \(n)"))
        if let c = b.cap, !c.isEmpty {   // 사진 설명 (웹 figcaption '▲ …')
            Text(verbatim: "▲ " + c).font(.footnote).foregroundStyle(.secondary)
                .multilineTextAlignment(.center).frame(maxWidth: .infinity)
        }
    }

    private func tools(_ b: Block) -> some View {
        let n: Int = i + 1
        return Flow(spacing: 8) {
            if !b.text.isEmpty {
                Button("더 짧게") { store.ask("문단 \(n) 더 짧게 줄여 줘") }
                Button("더 자세히") { store.ask("문단 \(n) 더 자세히 써 줘. 모르는 사실은 지어내지 말고") }
                Button("다르게 쓰기") { store.ask("문단 \(n) 다른 표현으로 다시 써 줘") }
                Button("직접 말하기") { store.prefill("문단 \(n) ") }
                Button(role: .destructive) { store.cut(i, text: true) } label: { Label("문단 지우기", systemImage: "xmark") }
            }
            if b.media != nil {
                Button(role: .destructive) { store.cut(i, text: false) } label: {
                    Label("이 \(kindOf(draft, b)) 빼기", systemImage: "xmark")
                }
            }
        }
        .buttonStyle(.bordered)
        .controlSize(.regular)
        .padding(.top, 4)
    }
}

// [장소 넣기: 가게] 줄을 '장소 카드 자리' 상자로 (확정 2-2 7번). 네이버 [장소] 카드가 들어갈 자리를 보여 줌
private struct PlaceSpot: View {
    let name: String

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: "mappin.and.ellipse").font(.title3).foregroundStyle(.secondary)
            VStack(alignment: .leading, spacing: 4) {
                Text("여기에 네이버 [장소] 카드가 들어가요").font(.subheadline)
                if !name.isEmpty { Text(verbatim: name).font(.body.weight(.bold)) }
                Text("네이버에 올리기 ③에서 [장소] 버튼으로 넣고 이 줄은 지워요").font(.footnote).foregroundStyle(.secondary)
            }
            .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
        }
        .padding(14)
        .background(RoundedRectangle(cornerRadius: 12, style: .continuous)
            .strokeBorder(Color.secondary, style: StrokeStyle(lineWidth: 1.5, dash: [5, 4])))
        .accessibilityElement(children: .combine)
    }
}
