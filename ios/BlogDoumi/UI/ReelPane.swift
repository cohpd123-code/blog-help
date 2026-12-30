// 화면 E — 초안 탭: 릴스 (확정_V01 2-5, 아이폰 V01 F1~F9). 미리보기 그림은 MediaViews 의 ReelPreview 가 그린다.
import SwiftUI

@MainActor struct ReelPane: View {
    @EnvironmentObject var store: Store
    let post: Post
    let draft: Draft

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            DraftNotes(post: post, draft: draft)
            WarnBox(post: post, draft: draft).coach("warns")
            ReelStage(post: post, draft: draft)
            if !(draft.hooks ?? []).isEmpty { HookCard(draft: draft).id("hooks") }
            VoiceCard(post: post, draft: draft).id("voice")
            MusicCard(post: post).id("music")
            ScenesCard(post: post, draft: draft)
            if !draft.notice.isEmpty {
                NoticeBox(caption: "캡션 첫 줄에 들어가는 문구 ('더 보기' 전에 보여야 해요)", lines: draft.notice)
            }
            if !(draft.pin ?? "").isEmpty || draft.hasCard { InReelCard(draft: draft) }
            CaptionCard(draft: draft)
            ReportButton()
        }
        .sensoryFeedback(.selection, trigger: store.sel)
    }
}

// 가운데 세로 미리보기(폭 200) + 메타 + 광고 안내 + [미리보기 재생]
@MainActor private struct ReelStage: View {
    @EnvironmentObject var store: Store
    let post: Post
    let draft: Draft

    var body: some View {
        VStack(spacing: 10) {
            Group {   // 옮기기 창·녹음 창(같은 미리보기·영상 만들기)이 열려 있으면 이쪽 그림은 내려놓아 메모리를 아낀다
                if store.shipOpen || store.voiceOpen { Color.clear } else { ReelPreview(post: post, width: 200) }
            }
            .frame(width: 200, height: 200 * 16 / 9)
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            .accessibilityLabel("릴스 미리보기")
            Text("세로 릴스 · \(draft.blocks.count)장면 · 약 \(Rules.secs(draft))초")
                .font(.footnote).monospacedDigit().foregroundStyle(.secondary)
            if !(draft.ad ?? "").isEmpty {   // 웹 d.ad 가 참일 때
                Label("영상 왼쪽 위에 [광고] 표시가 계속 보여요", systemImage: "lock.fill")
                    .font(.footnote).foregroundStyle(.secondary)
            }
            Button { store.reelPlay() } label: { Label("미리보기 재생", systemImage: "play.fill") }
                .buttonStyle(.bordered)
                .buttonBorderShape(.capsule)
        }
        .padding(16)
        .frame(maxWidth: .infinity)
        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.card))
    }
}

// 커버 문구 + 메타 + 장면들
@MainActor private struct ScenesCard: View {
    let post: Post
    let draft: Draft

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            VStack(alignment: .leading, spacing: 4) {
                Text("커버 문구").font(.caption).foregroundStyle(.secondary)
                Text(draft.title).font(.title2.weight(.bold)).fixedSize(horizontal: false, vertical: true)
            }
            Text("\(madeNote(draft, unit: "릴스")) · 장면을 누르면 그 장면만 고칠 수 있어요")
                .font(.footnote).foregroundStyle(.secondary)
            ForEach(draft.blocks.indices, id: \.self) { i in
                if i == 0 {
                    SceneRow(post: post, draft: draft, i: i).id("blk\(i)").coach("blk")
                } else {
                    SceneRow(post: post, draft: draft, i: i).id("blk\(i)")
                }
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.card))
    }
}

// R-01 첫 장면 훅 고르기: 고르면 첫 장면 자막이 되고 서버가 다시 검사 (AI 안 씀)
@MainActor private struct HookCard: View {
    @EnvironmentObject var store: Store
    let draft: Draft

    var body: some View {
        let first: String = draft.blocks.first?.text ?? ""
        VStack(alignment: .leading, spacing: 8) {
            Text("첫 장면 훅 고르기 (영상 첫 1~2초에 크게)").font(.headline)
            Flow(spacing: 8) {
                ForEach(draft.hooks ?? [], id: \.self) { x in
                    if x == first {
                        Button(x) { store.pickHook(x) }.buttonStyle(.ink).accessibilityAddTraits(.isSelected)
                    } else {
                        Button(x) { store.pickHook(x) }.buttonStyle(.bordered).buttonBorderShape(.capsule)
                    }
                }
            }
            .disabled(store.cur?.job != nil)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.card))
    }
}

// 배경 음악 고르기 (웹 reelPaper 의 MUSIC 칩): 누르면 글에 저장하고 그 곡 5초 미리 듣기
@MainActor private struct MusicCard: View {
    @EnvironmentObject var store: Store
    let post: Post

    var body: some View {
        let now: String = Music.of(post)
        VStack(alignment: .leading, spacing: 8) {
            Text("배경 음악 · 누르면 5초 미리 듣기").font(.headline)
            Flow(spacing: 8) {
                ForEach(Music.list.indices, id: \.self) { i in
                    let m: (id: String, name: String) = Music.list[i]
                    if m.id == now {
                        Button(m.name) { store.pickMusic(m.id) }.buttonStyle(.ink).accessibilityAddTraits(.isSelected)
                    } else {
                        Button(m.name) { store.pickMusic(m.id) }.buttonStyle(.bordered).buttonBorderShape(.capsule)
                    }
                }
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.card))
    }
}

/// 초 글자: 2.0 → "2", 2.8 → "2.8"
private func sec2(_ v: Double) -> String { v == v.rounded() ? String(Int(v)) : String(v) }

// 영상에 들어가는 정보: 📍 위치 칩 · 마지막 카드 · 가격 스티커 · 예고 (웹 reelPaper 와 같은 문구)
private struct InReelCard: View {
    let draft: Draft

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("영상에 들어가는 정보").font(.headline)
            if let pin = draft.pin, !pin.isEmpty {
                Text(verbatim: "📍 위치 칩 (둘째 장면): \(pin)").font(.body).fixedSize(horizontal: false, vertical: true)
            }
            if draft.hasCard {
                Text(verbatim: "마지막 카드 (\(sec2(Rules.cardSec(draft)))초): 「\((draft.cardHead ?? "").isEmpty ? "가기 전에 저장해 두세요" : draft.cardHead!)」"
                     + (draft.card ?? []).map { (r: [String]) -> String in " · " + r.prefix(2).joined(separator: " ") }.joined()
                     + ((draft.cardShare ?? "").isEmpty ? "" : " · 「\(draft.cardShare!)」"))
                    .font(.body).fixedSize(horizontal: false, vertical: true)
            }
            if let b = draft.badge, !b.isEmpty {
                Text(verbatim: "가격 스티커 (첫 장면): \(b.joined(separator: " "))").font(.body).fixedSize(horizontal: false, vertical: true)
            }
            if let t = draft.tease, !t.isEmpty {
                Text(verbatim: "예고 (셋째 장면): \(t)").font(.body).fixedSize(horizontal: false, vertical: true)
            }
            if draft.cardRead == true {
                Text("메뉴판 사진에서 읽은 가격이 있어요. 올리기 전에 숫자가 맞는지 봐 주세요")
                    .font(.body).foregroundStyle(Theme.markInk).fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, 8).padding(.vertical, 4)
                    .background(RoundedRectangle(cornerRadius: 6, style: .continuous).fill(Theme.mark))
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.card))
    }
}

// 캡션 · 계정 태그 · 구매 링크 · 위치 · 해시태그
private struct CaptionCard: View {
    let draft: Draft

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("캡션").font(.headline)
            Text(markText(draft.caption ?? "")).font(.body).fixedSize(horizontal: false, vertical: true)
            if let a = draft.account, !a.isEmpty { extra("계정 태그: \(a)") }
            if let l = draft.link, !l.isEmpty { extra("구매 링크: \(l)") }
            if let pl = draft.place, !pl.isEmpty { extra("📍 위치: \(pl)") }
            (Text(verbatim: draft.hashtags.joined(separator: " ")).foregroundColor(Theme.link)
                + Text(" (인스타는 5개까지)").font(.caption).foregroundColor(.secondary))
                .font(.subheadline)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.card))
    }

    private func extra(_ s: String) -> some View {
        Text(verbatim: s).font(.subheadline).foregroundStyle(.secondary)
    }
}

// 장면 하나: 왼쪽 54×96 세로 썸네일 + 이름표·자막. 누르면 선택(버튼들이 줄바꿈으로 펼쳐짐)
@MainActor private struct SceneRow: View {
    @EnvironmentObject var store: Store
    let post: Post
    let draft: Draft
    let i: Int

    var body: some View {
        let b: Block = draft.blocks[i]
        let on: Bool = store.sel == i
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .top, spacing: 12) {
                thumb(b)
                VStack(alignment: .leading, spacing: 4) {
                    Text(label(b)).font(.caption).foregroundStyle(.secondary)
                    Text(markText(b.text.isEmpty ? "(자막 없음)" : b.text))
                        .font(.headline)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            if on { tools }
        }
        .modifier(SelectBox(on: on))
        .onTapGesture { if !on { store.blk(i) } }
        .accessibilityAddTraits(on ? .isSelected : .isButton)
    }

    // '장면 1 · 사진 1 · 2초' (b.sec 가 없거나 0 이면 2초)
    private func label(_ b: Block) -> String {
        let sec: Double = (b.sec ?? 0) == 0 ? 2 : (b.sec ?? 2)
        let media: String = b.media.map { String($0) } ?? ""
        var out: String = "장면 \(i + 1) · \(kindOf(draft, b)) \(media) · \(sec2(sec))초"
        if let s = b.start, s != 0 { out += " · \(sec2(s))초부터" }
        if let s = b.step, !s.isEmpty { out += " · 번호 「\(s)」" }
        if b.stop == true { out += " · 흑백 잠깐" }
        if b.whole == true { out += " · 액자" }
        return out
    }

    @ViewBuilder private func thumb(_ b: Block) -> some View {
        if let m = sourceOf(post, draft, b) {
            FileImage(rel: m.thumb ?? m.file, maxSide: 360)
                .frame(width: 54, height: 96)
                .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
        } else {
            Image(systemName: "photo.slash")
                .foregroundStyle(.secondary)
                .frame(width: 54, height: 96)
                .background(RoundedRectangle(cornerRadius: 8, style: .continuous).fill(Theme.fill))
                .accessibilityLabel("지워진 사진")
        }
    }

    private var tools: some View {
        let n: Int = i + 1
        let video: Bool = sourceOf(post, draft, draft.blocks[i])?.kind == "영상"
        return Flow(spacing: 8) {
            Button("자막 짧게") { store.ask("장면 \(n) 자막 더 짧게") }
            Button("다르게 쓰기") { store.ask("장면 \(n) 자막 다른 표현으로") }
            Button("더 길게 보여 주기") { store.ask("장면 \(n) 1초 더 길게") }
            if video {   // R-03 영상 장면을 몇 초부터 쓸지
                Text(verbatim: "시작 \(sec2(draft.blocks[i].start ?? 0))초").font(.subheadline).monospacedDigit().frame(minHeight: 44)
                Button("−1초") { store.shiftStart(i, by: -1) }.accessibilityLabel(Text("시작 1초 앞으로"))
                Button("+1초") { store.shiftStart(i, by: 1) }.accessibilityLabel(Text("시작 1초 뒤로"))
            }
            Button("직접 말하기") { store.prefill("장면 \(n) ") }
            Button(role: .destructive) { store.cut(i, text: false) } label: { Label("이 장면 빼기", systemImage: "xmark") }
        }
        .buttonStyle(.bordered)
        .controlSize(.regular)
    }
}
