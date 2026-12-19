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

    var body: some View {
        let ig: Bool = Rules.isReels(post)
        if draft.isReels != ig {
            NoteCard(icon: "arrow.triangle.2.circlepath",
                     text: "올릴 곳을 \(ig ? "인스타" : "블로그")로 바꾸셨어요. 지금 초안은 \(draft.isReels ? "인스타 릴스예요" : "블로그 글이에요").",
                     button: ig ? "릴스로 다시 만들기" : "블로그 글로 다시 만들기") { store.redraft() }
        }
        if post.mediaChanged {
            if draft.isReels {
                NoteCard(icon: "photo.badge.exclamationmark", text: "사진이 바뀌었어요.", button: "바뀐 사진으로 다시 만들기") { store.redraft() }
            } else {
                NoteCard(icon: "photo.badge.exclamationmark", text: "사진이 바뀌었어요. 초안에는 아직 반영되지 않았어요.",
                         button: "바뀐 사진으로 다시 쓰기") { store.redraft() }
            }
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
        return VStack(alignment: .leading, spacing: 14) {
            Label("올리기 전에 고칠 것 \(post.warns.count)건", systemImage: "exclamationmark.triangle.fill")
                .font(.headline)
                .foregroundStyle(Color.red)
            ForEach(rows.indices, id: \.self) { i in
                Divider()
                WarnRowView(row: rows[i])
            }
            if reqs.count > 1 {
                Button { store.ask(reqs.joined(separator: " / ")) } label: {
                    Text("요청 \(reqs.count)개 한 번에 고치기").frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .buttonBorderShape(.capsule)
                .controlSize(.large)
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Color.red.opacity(0.08)))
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

// 고른 블록·장면 모양: 연한 강조색 바탕 + 강조색 실선
struct SelectBox: ViewModifier {
    let on: Bool

    func body(content: Content) -> some View {
        content
            .padding(10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(on ? Theme.brand.opacity(0.08) : Color.clear))
            .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).stroke(on ? Theme.brand : Color.clear, lineWidth: 1.5))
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
        }
        .sensoryFeedback(.selection, trigger: store.sel)
    }
}

// 본문 카드: 제목 → 메타 → 표시 문구 → 블록들 → 구매 링크·위치·지도·해시태그
@MainActor private struct BlogPaper: View {
    let post: Post
    let draft: Draft

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(draft.title).font(.title2.weight(.bold)).fixedSize(horizontal: false, vertical: true)
            Text("\(madeNote(draft, unit: "글")) · 문단이나 사진을 누르면 그 부분만 고칠 수 있어요")
                .font(.footnote).foregroundStyle(.secondary)
            if !draft.notice.isEmpty { NoticeBox(caption: "네이버 본문 첫 줄에 들어가는 문구", lines: draft.notice) }
            ForEach(draft.blocks.indices, id: \.self) { i in
                if i == 0 {
                    BlogBlock(post: post, draft: draft, i: i).id("blk\(i)").coach("blk")
                } else {
                    BlogBlock(post: post, draft: draft, i: i).id("blk\(i)")
                }
            }
            links
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.card))
    }

    @ViewBuilder private var links: some View {
        if let l = draft.link, !l.isEmpty { Text(verbatim: "구매 링크: \(l)").font(.subheadline).foregroundStyle(.secondary) }
        if let pl = draft.place, !pl.isEmpty { Text(verbatim: "📍 위치: \(pl)").font(.subheadline).foregroundStyle(.secondary) }
        if let m = draft.map, !m.isEmpty, let u = URL(string: m) {
            Link(destination: u) { Text(verbatim: "🗺️ \(Rules.mapLabel(draft)): \(m)").multilineTextAlignment(.leading) }
                .font(.subheadline).foregroundStyle(Theme.link)
        }
        Text(verbatim: draft.hashtags.joined(separator: " ")).font(.subheadline).foregroundStyle(Theme.link)
    }
}

// 블록 하나: 사진 칸 + 글 칸. 누르면 선택(버튼들이 줄바꿈으로 펼쳐짐)
@MainActor private struct BlogBlock: View {
    @EnvironmentObject var store: Store
    let post: Post
    let draft: Draft
    let i: Int

    var body: some View {
        let b: Block = draft.blocks[i]
        let on: Bool = store.sel == i
        VStack(alignment: .leading, spacing: 8) {
            if let n = b.media { figure(b, n: n) }
            if !b.text.isEmpty {
                Text("문단 \(i + 1)").font(.caption).foregroundStyle(.secondary)
                Text(markText(b.text)).font(.body).lineSpacing(6)
                    .fixedSize(horizontal: false, vertical: true)
            }
            if on { tools(b) }
        }
        .modifier(SelectBox(on: on))
        .onTapGesture { if !on { store.blk(i) } }
        .accessibilityAddTraits(on ? .isSelected : .isButton)
    }

    @ViewBuilder private func figure(_ b: Block, n: Int) -> some View {
        let kind: String = kindOf(draft, b)
        Text("\(kind) \(n)").font(.caption).foregroundStyle(.secondary)
        if let m = sourceOf(post, draft, b) {
            if m.kind == "영상" {
                VideoBox(rel: m.file).aspectRatio(16 / 9, contentMode: .fit).frame(maxWidth: .infinity)
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
            } else {
                FileImage(rel: m.file, maxSide: 1440).frame(maxWidth: .infinity)
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
            }
        } else {
            Label("이 사진은 보관함에서 지워졌어요", systemImage: "photo.slash")
                .font(.subheadline).foregroundStyle(.secondary)
                .frame(maxWidth: .infinity)
                .aspectRatio(4 / 3, contentMode: .fit)
                .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.fill))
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
