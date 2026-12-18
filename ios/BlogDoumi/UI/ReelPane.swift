// 화면 E — 초안 탭: 릴스 (화면명세 10장). 미리보기 그림은 I4 의 ReelPreview 가 그린다.
import SwiftUI

@MainActor struct ReelPane: View {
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
            stage
            VStack(alignment: .leading, spacing: 4) {
                Text("커버 문구").font(.system(size: 12)).foregroundStyle(Theme.ink3)
                Text(draft.title).font(.system(size: 24, weight: .heavy)).foregroundStyle(Theme.ink)
            }
            Text("\(madeNote(draft, unit: "릴스")) · 장면을 누르면 그 장면만 고칠 수 있어요")
                .font(.system(size: 13)).foregroundStyle(Theme.ink3)
            ForEach(draft.blocks.indices, id: \.self) { i in
                if i == 0 {
                    SceneRow(post: post, draft: draft, i: i).id("blk\(i)").coach("blk")
                } else {
                    SceneRow(post: post, draft: draft, i: i).id("blk\(i)")
                }
            }
            if !draft.notice.isEmpty {
                NoticeBox(caption: "캡션 첫 줄에 들어가는 문구 ('더 보기' 전에 보여야 해요)", lines: draft.notice)
            }
            captionView
        }
        .padding(18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .paper()
    }

    // 위쪽 무대: 세로 미리보기(폭 180) + 메타 + [미리보기 재생]
    private var stage: some View {
        HStack(alignment: .top, spacing: 14) {
            Group {   // 옮기기 창(같은 미리보기·영상 만들기)이 열려 있으면 이쪽 그림은 내려놓아 메모리를 아낀다
                if store.shipOpen { Color.clear } else { ReelPreview(post: post, width: 180) }
            }
                .frame(width: 180, height: 320)
                .clipShape(RoundedRectangle(cornerRadius: 14))
                .accessibilityLabel("릴스 미리보기")
            VStack(alignment: .leading, spacing: 8) {
                Text("세로 릴스 · \(draft.blocks.count)장면 · 약 \(Rules.secs(draft))초")
                    .font(Theme.mono(13)).foregroundStyle(Theme.ink3)
                if !(draft.ad ?? "").isEmpty {   // 웹 d.ad 가 참일 때
                    Text("영상 왼쪽 위에 [광고] 표시가 계속 보여요").font(.system(size: 13)).foregroundStyle(Theme.ink3)
                }
                Button { store.reelPlay() } label: { Label("미리보기 재생", systemImage: "play.fill") }
                    .buttonStyle(LineButton(small: true))
            }
        }
    }

    // 캡션(점선 위) · 계정 태그 · 구매 링크 · 위치 · 해시태그
    private var captionView: some View {
        VStack(alignment: .leading, spacing: 8) {
            Rectangle().fill(Color.clear).frame(height: 1)
                .overlay(Rectangle().stroke(Theme.line, style: StrokeStyle(lineWidth: 1, dash: [4, 4])))
            Text("캡션").font(.system(size: 12)).foregroundStyle(Theme.ink3)
            Text(markText(draft.caption ?? "")).font(.system(size: 16)).foregroundStyle(Theme.ink)
                .fixedSize(horizontal: false, vertical: true)
            if let a = draft.account, !a.isEmpty { extra("계정 태그: \(a)") }
            if let l = draft.link, !l.isEmpty { extra("구매 링크: \(l)") }
            if let pl = draft.place, !pl.isEmpty { extra("📍 위치: \(pl)") }
            (Text(draft.hashtags.joined(separator: " ")).foregroundColor(Theme.link)
                + Text(" (인스타는 5개까지)").font(.system(size: 12)).foregroundColor(Theme.ink3))
                .font(.system(size: 15))
        }
    }

    private func extra(_ s: String) -> some View {
        Text(s).font(.system(size: 15)).foregroundStyle(Theme.ink2)
    }
}

// 장면 하나: 왼쪽 72pt 세로 썸네일 + 이름표·자막. 누르면 선택(버튼줄)
@MainActor private struct SceneRow: View {
    @EnvironmentObject var store: Store
    let post: Post
    let draft: Draft
    let i: Int

    var body: some View {
        let b: Block = draft.blocks[i]
        let on: Bool = store.sel == i
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top, spacing: 12) {
                thumb(b)
                VStack(alignment: .leading, spacing: 4) {
                    Text(label(b)).font(.system(size: 12)).foregroundStyle(Theme.ink3)
                    Text(markText(b.text.isEmpty ? "(자막 없음)" : b.text))
                        .font(.system(size: 16, weight: .bold)).foregroundStyle(Theme.ink)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            if on { tools }
        }
        .padding(8)
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(Rectangle())
        .overlay(RoundedRectangle(cornerRadius: 4).stroke(on ? Theme.ink : Color.clear, style: StrokeStyle(lineWidth: 1.5, dash: [5, 4])))
        .onTapGesture { if !on { store.blk(i) } }
        .accessibilityAddTraits(on ? .isSelected : .isButton)
    }

    // '장면 1 · 사진 1 · 2초' (b.sec 가 없거나 0 이면 2초)
    private func label(_ b: Block) -> String {
        let sec: Double = (b.sec ?? 0) == 0 ? 2 : (b.sec ?? 2)
        let secText: String = sec == sec.rounded() ? String(Int(sec)) : String(sec)
        let media: String = b.media.map { String($0) } ?? ""
        return "장면 \(i + 1) · \(kindOf(draft, b)) \(media) · \(secText)초"
    }

    @ViewBuilder private func thumb(_ b: Block) -> some View {
        if let m = sourceOf(post, draft, b) {
            FileImage(rel: m.thumb ?? m.file, maxSide: 360)
                .frame(width: 72, height: 128)
                .clipped()
                .clipShape(RoundedRectangle(cornerRadius: 4))
        } else {
            Text("지워진 사진")
                .font(.system(size: 11)).foregroundStyle(Theme.ink3)
                .frame(width: 72, height: 128)
                .overlay(RoundedRectangle(cornerRadius: 4).stroke(Theme.line, style: StrokeStyle(lineWidth: 1.5, dash: [4, 3])))
        }
    }

    private var tools: some View {
        let n: Int = i + 1
        return ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                Button("자막 짧게") { store.ask("장면 \(n) 자막 더 짧게") }
                Button("다르게 쓰기") { store.ask("장면 \(n) 자막 다른 표현으로") }
                Button("더 길게 보여 주기") { store.ask("장면 \(n) 1초 더 길게") }
                Button("직접 말하기") { store.prefill("장면 \(n) ") }
                Button { store.cut(i, text: false) } label: { Label("이 장면 빼기", systemImage: "xmark") }
            }
            .buttonStyle(LineButton(small: true))
            .padding(.vertical, 2)
        }
    }
}
