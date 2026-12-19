// 화면 D — 초안 탭: 블로그 (화면명세 9장) + 검사 경고 상자(9-1, 릴스와 공용) + 안내 상자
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

// 점선 안내 상자 + 버튼 (채널 바뀜·사진 바뀜)
struct NoteBox: View {
    let text: String
    let button: String
    let action: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(text).font(.system(size: 15)).foregroundStyle(Theme.ink).fixedSize(horizontal: false, vertical: true)
            Button(button, action: action).buttonStyle(LineButton(small: true))
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 4).fill(Theme.paper2))
        .overlay(RoundedRectangle(cornerRadius: 4).stroke(Theme.ink, style: StrokeStyle(lineWidth: 1.5, dash: [5, 4])))
    }
}

// 초안 위 공통 안내: 채널 바뀜(swap) · 사진 바뀜
@MainActor struct DraftNotes: View {
    @EnvironmentObject var store: Store
    let post: Post
    let draft: Draft

    var body: some View {
        let ig: Bool = Rules.isReels(post)
        if draft.isReels != ig {
            NoteBox(text: "올릴 곳을 \(ig ? "인스타" : "블로그")로 바꾸셨어요. 지금 초안은 \(draft.isReels ? "인스타 릴스예요" : "블로그 글이에요").",
                    button: ig ? "릴스로 다시 만들기" : "블로그 글로 다시 만들기") { store.redraft() }
        }
        if post.mediaChanged {
            if draft.isReels {
                NoteBox(text: "사진이 바뀌었어요.", button: "바뀐 사진으로 다시 만들기") { store.redraft() }
            } else {
                NoteBox(text: "사진이 바뀌었어요. 초안에는 아직 반영되지 않았어요.", button: "바뀐 사진으로 다시 쓰기") { store.redraft() }
            }
        }
    }
}

// 9-1 검사 경고 상자: Rules.warnRows 결과만 그린다 (앱은 경고 문구를 만들지 않음)
@MainActor struct WarnBox: View {
    @EnvironmentObject var store: Store
    let post: Post
    let draft: Draft

    var body: some View {
        if post.warns.isEmpty {
            Label("검사 통과 — 표시 문구·필수 항목이 모두 들어 있어요", systemImage: "checkmark")
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(Theme.ok)
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: 4).fill(Theme.ok.opacity(0.08)))
                .overlay(RoundedRectangle(cornerRadius: 4).stroke(Theme.ok, lineWidth: 1.5))
        } else {
            list
        }
    }

    private var list: some View {
        let rows: [WarnRow] = Rules.warnRows(post.warns, draft)
        let reqs: [String] = Rules.requests(post.warns)
        return VStack(alignment: .leading, spacing: 0) {
            Band("올리기 전에 고칠 것 \(post.warns.count)건", color: Theme.warn)
            ForEach(rows.indices, id: \.self) { i in row(rows[i]) }
            if reqs.count > 1 {
                Button { store.ask(reqs.joined(separator: " / ")) } label: {
                    Text("요청 \(reqs.count)개 한 번에 고치기").frame(maxWidth: .infinity)
                }
                .buttonStyle(InkButton())
                .padding(12)
            }
        }
        .paper()
    }

    private func row(_ r: WarnRow) -> some View {
        HStack(alignment: .top, spacing: 10) {
            RoundedRectangle(cornerRadius: 2).stroke(Theme.ink, lineWidth: 1.5).frame(width: 16, height: 16).padding(.top, 2)
            VStack(alignment: .leading, spacing: 8) {
                Text(r.text).font(.system(size: 15)).foregroundStyle(Theme.ink).fixedSize(horizontal: false, vertical: true)
                if !r.buttons.isEmpty {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) { ForEach(r.buttons.indices, id: \.self) { j in warnButton(r.buttons[j]) } }
                    }
                }
            }
        }
        .padding(12)
        .overlay(alignment: .bottom) { Rectangle().fill(Theme.hair).frame(height: 1) }
    }

    @ViewBuilder private func warnButton(_ b: WarnBtn) -> some View {
        switch b {
        case .ask(let label, let q):
            Button(label) { store.ask(q) }.buttonStyle(LineButton(small: true))
        case .prefill(let label, let text):
            Button(label) { store.prefill(text) }.buttonStyle(LineButton(small: true))
        case .pickMore:
            Button { store.pickMore() } label: { Label("사진 더 고르기", systemImage: "photo") }.buttonStyle(LineButton(small: true))
        case .goInfo:
            Button("정보 칸 채우러 가기") { store.setTab(.info) }.buttonStyle(LineButton(small: true))
        case .goQa:
            Button("질문에 답하러 가기") { store.goQa() }.buttonStyle(LineButton(small: true))
        }
    }
}

// 표시 문구 상자 (notice 가 있을 때)
struct NoticeBox: View {
    let caption: String
    let lines: [String]

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(caption).font(.system(size: 12)).foregroundStyle(Theme.ink3)
            ForEach(lines.indices, id: \.self) { i in
                Text(lines[i]).font(.system(size: 16, weight: .bold)).foregroundStyle(Theme.ink)
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 4).fill(Theme.paper2))
        .overlay(RoundedRectangle(cornerRadius: 4).stroke(Theme.line, lineWidth: 1))
    }
}

// 고칠 문구 계산 ('3번 고친 글' / '첫 초안 · 고칠 것 n건 자동으로 고침' / '첫 초안')
func madeNote(_ d: Draft, unit: String) -> String {
    if d.revision > 0 { return "\(d.revision)번 고친 \(unit)" }
    return d.auto > 0 ? "첫 초안 · 고칠 것 \(d.auto)건 자동으로 고침" : "첫 초안"
}

@MainActor struct DraftPane: View {
    @EnvironmentObject var store: Store
    let post: Post
    let draft: Draft

    var body: some View {
        VStack(spacing: 16) {
            DraftNotes(post: post, draft: draft)
            WarnBox(post: post, draft: draft).coach("warns")
            paperView
        }
    }

    private var paperView: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(draft.title).font(.system(size: 24, weight: .heavy)).foregroundStyle(Theme.ink)
            Text("\(madeNote(draft, unit: "글")) · 문단이나 사진을 누르면 그 부분만 고칠 수 있어요")
                .font(.system(size: 13)).foregroundStyle(Theme.ink3)
            if !draft.notice.isEmpty { NoticeBox(caption: "네이버 본문 첫 줄에 들어가는 문구", lines: draft.notice) }
            ForEach(draft.blocks.indices, id: \.self) { i in
                if i == 0 {
                    BlogBlock(post: post, draft: draft, i: i).id("blk\(i)").coach("blk")
                } else {
                    BlogBlock(post: post, draft: draft, i: i).id("blk\(i)")
                }
            }
            if let l = draft.link, !l.isEmpty { Text("구매 링크: \(l)").font(.system(size: 15)).foregroundStyle(Theme.ink2) }
            if let pl = draft.place, !pl.isEmpty { Text("📍 위치: \(pl)").font(.system(size: 15)).foregroundStyle(Theme.ink2) }
            if let m = draft.map, !m.isEmpty, let u = URL(string: m) {
                Link(destination: u) { Text(verbatim: "🗺️ \(Rules.mapLabel(draft)): \(m)").multilineTextAlignment(.leading) }
                    .font(.system(size: 15)).foregroundStyle(Theme.link)
            }
            Text(draft.hashtags.joined(separator: " ")).font(.system(size: 15)).foregroundStyle(Theme.link)
        }
        .padding(18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .paper()
    }
}

// 블록 하나: 사진 칸 + 글 칸. 누르면 선택(점선 테두리 + 버튼줄)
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
                Text("문단 \(i + 1)").font(.system(size: 12)).foregroundStyle(Theme.ink3)
                Text(markText(b.text)).font(.system(size: 17)).lineSpacing(17 * 0.85).foregroundStyle(Theme.ink)
                    .fixedSize(horizontal: false, vertical: true)
            }
            if on { tools(b) }
        }
        .padding(8)
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(Rectangle())
        .overlay(RoundedRectangle(cornerRadius: 4).stroke(on ? Theme.ink : Color.clear, style: StrokeStyle(lineWidth: 1.5, dash: [5, 4])))
        .onTapGesture { if !on { store.blk(i) } }
        .accessibilityAddTraits(on ? .isSelected : .isButton)
    }

    @ViewBuilder private func figure(_ b: Block, n: Int) -> some View {
        let kind: String = kindOf(draft, b)
        Text("\(kind) \(n)").font(.system(size: 12)).foregroundStyle(Theme.ink3)
        if let m = sourceOf(post, draft, b) {
            if m.kind == "영상" {
                VideoBox(rel: m.file).aspectRatio(16 / 9, contentMode: .fit).frame(maxWidth: .infinity)
            } else {
                FileImage(rel: m.file, maxSide: 1440).frame(maxWidth: .infinity)
            }
        } else {
            Text("이 사진은 보관함에서 지워졌어요")
                .font(.system(size: 14)).foregroundStyle(Theme.ink3)
                .frame(maxWidth: .infinity)
                .aspectRatio(4 / 3, contentMode: .fit)
                .overlay(RoundedRectangle(cornerRadius: 4).stroke(Theme.line, style: StrokeStyle(lineWidth: 1.5, dash: [5, 4])))
        }
    }

    private func tools(_ b: Block) -> some View {
        let n: Int = i + 1
        return ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                if !b.text.isEmpty {
                    Button("더 짧게") { store.ask("문단 \(n) 더 짧게 줄여 줘") }
                    Button("더 자세히") { store.ask("문단 \(n) 더 자세히 써 줘. 모르는 사실은 지어내지 말고") }
                    Button("다르게 쓰기") { store.ask("문단 \(n) 다른 표현으로 다시 써 줘") }
                    Button("직접 말하기") { store.prefill("문단 \(n) ") }
                    Button { store.cut(i, text: true) } label: { Label("문단 지우기", systemImage: "xmark") }
                }
                if b.media != nil {
                    Button { store.cut(i, text: false) } label: { Label("이 \(kindOf(draft, b)) 빼기", systemImage: "xmark") }
                }
            }
            .buttonStyle(LineButton(small: true))
            .padding(.vertical, 2)
        }
    }
}
