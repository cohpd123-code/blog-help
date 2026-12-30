// 올리기 창 (확정_V01 2-5·5-1 H0, 아이폰 V01 H0~H14). 문구는 웹 shipDialog·shipReels·shipPieces (P1-3·P1-4·P1-5).
// 단계마다 설명은 2~3줄, 나머지는 [자세히]에 접어 둔다. 블로그 ③은 [한 조각씩 붙이기](주 버튼) + [본문 전체 복사].
// 시트가 루트를 덮으므로 토스트·따라하기·'표시 문구 없이 복사' 확인창은 이 시트 안에 단다.
// 영상을 만드는 동안에는 닫히지 않는다(끌어 내리기·[닫기] 모두).
import SwiftUI
import UIKit

@MainActor struct ShipSheet: View {
    @EnvironmentObject var store: Store

    var body: some View {
        NavigationStack {
            content
                .navigationTitle(title)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("닫기") { store.closeShip() }.disabled(store.reelProgress != nil)
                    }
                }
                .overlay(alignment: .top) { ToastView() }
                .overlayPreferenceValue(CoachKey.self) { CoachOverlay(anchors: $0, inSheet: true) }
        }
        .alert("표시 문구가 빠져 있어요", isPresented: $store.copyConfirm) {
            Button("그래도 복사") { store.copyText(confirmed: true) }
            Button("취소", role: .cancel) {}
        } message: {
            Text("광고 표시 문구나 쿠팡 링크가 빠져 있어요. 대가를 받은 글이면 표시 문구가 꼭 있어야 해요. 그래도 복사할까요?")
        }
        .sensoryFeedback(.warning, trigger: store.copyConfirm) { _, new in new }
        .sensoryFeedback(.success, trigger: doneCount) { old, new in new > old }
        .sheet(isPresented: Binding(get: { store.igReviewOpen && store.igFor == store.curID }, set: { store.igReviewOpen = $0 })) { IgReviewView().environmentObject(store) }   // 인스타 바로 올리기 확인 창
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
        .interactiveDismissDisabled(store.reelProgress != nil)
    }

    private var title: String {
        guard let p = store.cur else { return "" }
        return "\(Rules.upTo(p))에 올리기" + (store.pieceOpen && p.draft?.isReels != true ? " · 한 조각씩" : "")
    }

    // 끝난 단계 수 (늘면 성공 햅틱)
    private var doneCount: Int {
        guard let p = store.cur else { return 0 }
        return [p.savedPhotos, p.titleCopied, p.copiedText, !p.url.isEmpty].filter { $0 }.count
    }

    @ViewBuilder private var content: some View {
        if let p = store.cur, let d = p.draft {
            ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    ShipWarnLines(post: p)
                    if store.pieceOpen && !d.isReels {
                        PieceCard(post: p, draft: d)
                    } else {
                        steps(p, d).coach("shipSteps")
                        ShipFoot(reels: d.isReels)
                    }
                }
                .padding(16)
            }
            .onChange(of: store.shipFocus) { withAnimation { proxy.scrollTo("attach", anchor: .top) } }   // 촬영용: 필수 첨부 단계로
            }
            .background(Theme.bg.ignoresSafeArea())
        } else {
            Theme.bg.ignoresSafeArea()
        }
    }

    @ViewBuilder private func steps(_ p: Post, _ d: Draft) -> some View {
        if d.isReels {
            VStack(alignment: .leading, spacing: 12) {
                ShipReelStep(post: p, draft: d)
                ShipCaptionStep(post: p)
                ShipIgStep(post: p)
                ShipInstaStep(post: p, draft: d)
                ShipAttachStep(post: p, n: 5).id("attach")
                ShipURLStep(post: p, reels: true)
            }
        } else {
            VStack(alignment: .leading, spacing: 12) {
                ShipPhotoStep(post: p, draft: d)
                ShipTitleStep(post: p, draft: d)
                ShipBodyStep(post: p)
                ShipAttachStep(post: p, n: 4).id("attach")
                ShipURLStep(post: p, reels: false)
            }
        }
    }

    // '**굵게**' 를 굵은 글자로 (사용자 글자는 마크다운으로 읽지 않음)
    static func rich(_ s: String) -> Text {
        var out = Text(verbatim: "")
        for (i, part) in s.components(separatedBy: "**").enumerated() {
            out = out + (i % 2 == 1 ? Text(verbatim: part).bold() : Text(verbatim: part))
        }
        return out
    }

    // 버튼 하나 (strong = "다음 할 일" 이라 잉크 채운 버튼, 그 밖은 테두리 버튼. 창 안에 채운 버튼은 하나만)
    // 단계 버튼의 strong 은 앞 단계가 다 끝나고 주소가 없을 때만 → 순서를 건너뛰어 눌러도 채운 버튼은 하나 (확정 6-2 합격 기준)
    @ViewBuilder static func act(_ title: String, icon: String?, strong: Bool, wide: Bool = false,
                                 action: @escaping () -> Void) -> some View {
        let maxW: CGFloat? = wide ? CGFloat.infinity : nil
        let label = HStack(spacing: 6) {
            if let icon = icon { Image(systemName: icon) }
            Text(verbatim: title)
        }
        .frame(maxWidth: maxW)
        if strong {
            Button(action: action) { label }.buttonStyle(.ink).controlSize(.large)
        } else {
            Button(action: action) { label }.buttonStyle(.bordered).buttonBorderShape(.capsule).controlSize(.large)
        }
    }
}

// ---------- 단계 카드: 번호 원(끝남 = 잉크 원 + 흰 체크 / 나머지 = 회색 점선 원 + 번호, 웹 .ship li) + 굵은 제목 + 내용 ----------
private struct ShipStep<Content: View>: View {
    let n: Int
    let done: Bool
    let title: String
    let content: Content

    init(_ n: Int, done: Bool, title: String, @ViewBuilder content: () -> Content) {
        self.n = n
        self.done = done
        self.title = title
        self.content = content()
    }

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            mark.dynamicTypeSize(...DynamicTypeSize.xxxLarge)   // 28 원 안에 들어가야 해서 글자 크기 상한
            VStack(alignment: .leading, spacing: 10) {
                Text(verbatim: title).font(.headline)
                content
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(16)
        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.card))
        .accessibilityElement(children: .contain)
        .accessibilityLabel(Text(verbatim: "\(n)단계\(done ? ", 끝남" : "")"))
    }

    @ViewBuilder private var mark: some View {
        if done {
            Image(systemName: "checkmark.circle.fill")
                .font(.title2)
                .symbolRenderingMode(.palette)
                .foregroundStyle(Theme.onInk, Theme.ink)
                .frame(width: 28, height: 28)
        } else {
            Text(verbatim: "\(n)")
                .font(.subheadline.weight(.bold))
                .monospacedDigit()
                .foregroundStyle(.secondary)
                .frame(width: 28, height: 28)
                .overlay(Circle().strokeBorder(Color.secondary, style: StrokeStyle(lineWidth: 1.5, dash: [3, 3])))
        }
    }
}

private struct ShipNote: View {   // 설명 문단
    let text: String
    var body: some View {
        ShipSheet.rich(text).font(.subheadline).foregroundColor(.secondary).fixedSize(horizontal: false, vertical: true)
    }
}

// 접는 칸 (웹 <details><summary>자세히</summary>): 단계 설명을 2~3줄로 줄이고 나머지는 여기에
private struct ShipMore<Content: View>: View {
    let title: String
    let content: Content
    @State private var open = false

    init(_ title: String = "자세히", @ViewBuilder content: () -> Content) {
        self.title = title
        self.content = content()
    }

    var body: some View {
        DisclosureGroup(isExpanded: $open) {
            VStack(alignment: .leading, spacing: 8) { content }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.top, 8)
        } label: {
            Text(verbatim: title).font(.subheadline.weight(.semibold)).foregroundStyle(Color.primary).frame(minHeight: 44)
        }
    }
}

// ---------- 맨 위 빨간 경고 카드 · 가이드 금지 사항 ----------
private struct ShipWarnLines: View {
    let post: Post

    var body: some View {
        let rule = Rules.jsTrim(post.info["금지사항"])
        let warn: String = warnText
        if !warn.isEmpty || !rule.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                if !warn.isEmpty {
                    Label(warn, systemImage: "exclamationmark.triangle.fill")
                        .foregroundStyle(Theme.warn)
                }
                if !rule.isEmpty {
                    Label("가이드 금지 사항: \(rule)", systemImage: "hand.raised.fill")
                }
            }
            .font(.subheadline.weight(.semibold))
            .fixedSize(horizontal: false, vertical: true)
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(warn.isEmpty ? Theme.card : Theme.warn.opacity(0.10)))
        }
    }

    // 표시 문구 빠짐 / 고칠 것 n건 (없으면 "")
    private var warnText: String {
        if let h = Rules.hardWarn(post.warns) { return "\(h). 대가를 받은 글이면 표시 문구가 꼭 있어야 해요." }
        if post.warns.isEmpty { return "" }
        return "고칠 것 \(post.warns.count)건이 남아 있어요. 그대로 옮겨도 되지만 먼저 고치는 걸 권해요."
    }
}

// ---------- 네이버 1: 사진 저장 ----------
@MainActor private struct ShipPhotoStep: View {
    @EnvironmentObject var store: Store
    let post: Post
    let draft: Draft

    var body: some View {
        let used: [MediaItem?] = Rules.usedMedia(draft).map { (mm: DraftMedia) -> MediaItem? in post.media.first(where: { $0.id == mm.file }) }
        let vids = used.contains(where: { $0?.kind == "영상" })
        ShipStep(1, done: post.savedPhotos, title: "사진 \(used.count)개 저장") {
            ShipNote(text: "파일 이름은 '글 제목_01, 02…'(글 순서)예요.")
            strip(used)
            ShipSheet.act("사진 저장", icon: "arrow.down.to.line", strong: !post.savedPhotos && post.url.isEmpty) { store.savePhotos() }
                .disabled(used.isEmpty)
            if let f = store.stepFail["photo"] { StepFailLine(text: f) { store.savePhotos() } }
            ShipMore {
                ShipNote(text: "위치정보는 지워져요\(vids ? " (영상은 남을 수 있어요)" : ""). 사진 앱 '최근 항목' 맨 끝에 순서대로 들어가요.")
                CoverRow()
            }
        }
    }

    private func strip(_ used: [MediaItem?]) -> some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                ForEach(Array(used.enumerated()), id: \.offset) { k, m in
                    FileImage(rel: m?.thumb, maxSide: 168)
                        .frame(width: 56, height: 56)
                        .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
                        .overlay(alignment: .topLeading) {
                            Text(verbatim: Rules.pad(k + 1)).font(.caption2.weight(.bold)).monospacedDigit()
                                .foregroundColor(.white).padding(.horizontal, 4)
                                .background(Capsule().fill(Color.black.opacity(0.55))).padding(3)
                        }
                }
            }
        }
    }
}

// ---------- 네이버 2: 제목 복사 + 네이버 열기 ----------
@MainActor private struct ShipTitleStep: View {
    @EnvironmentObject var store: Store
    let post: Post
    let draft: Draft

    var body: some View {
        ShipStep(2, done: post.titleCopied, title: "제목 복사하고 네이버 열기") {
            Text(verbatim: draft.title).font(.subheadline)
                .frame(maxWidth: .infinity, alignment: .leading).padding(10)
                .background(RoundedRectangle(cornerRadius: 8, style: .continuous).fill(Theme.fill))
            ShipNote(text: "네이버 제목 칸에 붙여넣어요. 카테고리: **\(Rules.categoryOf(post.info))**")
            ShipSheet.act("제목 복사 + 네이버 열기", icon: "arrow.up.right.square",
                          strong: post.savedPhotos && !post.titleCopied && post.url.isEmpty) { store.copyTitle() }
        }
    }
}

// ---------- 네이버 3: 본문 붙여넣기 ([한 조각씩 붙이기] 주 버튼 + [본문 전체 복사]) ----------
@MainActor private struct ShipBodyStep: View {
    @EnvironmentObject var store: Store
    let post: Post

    var body: some View {
        let n: Int = post.draft.map { Rules.pieces($0).count } ?? 0
        let from: String = (post.piece ?? 0) > 0 ? " (\((post.piece ?? 0) + 1)/\(n)부터)" : ""
        let next: Bool = post.savedPhotos && post.titleCopied && !post.copiedText && post.url.isEmpty
        ShipStep(3, done: post.copiedText, title: "본문 붙여넣기") {
            ShipNote(text: "**폰은 [한 조각씩 붙이기]**: 사진 넣기 → 문단 붙여넣기를 차례대로 해요.")
            ShipSheet.act("한 조각씩 붙이기" + from, icon: "square.stack", strong: next, wide: true) { store.piece() }
            ShipSheet.act(post.copiedText ? "본문 다시 복사" : "본문 전체 복사", icon: "doc.on.doc", strong: false, wide: true) { store.copyText() }
            ShipMore {
                ShipNote(text: "[본문 전체 복사]는 표시 문구부터 해시태그까지 한 번에 복사해요. **[사진 03~06]** 자리마다 그 번호 사진을 넣으세요. 맨 앞 [협찬]·쿠팡 문구는 지우지 마세요. 첫 사진이 목록에 보이는 대표 사진이 돼요."
                         + caps + place)
            }
        }
    }

    // 사진 설명 안내 (웹 옮기기 ③: 초안에 cap 이 하나라도 있으면)
    private var caps: String {
        guard let d = post.draft, d.blocks.contains(where: { !($0.cap ?? "").isEmpty }) else { return "" }
        return " **▲ 줄**은 사진 설명이에요. 사진을 누르면 나오는 설명 칸에 넣어도 돼요."
    }

    // 장소 안내 3갈래 (웹 index.html 옮기기 ③과 같음): [장소 넣기] 줄 있음 / 지도 링크만 있음 / 없음
    private var place: String {
        guard let d = post.draft else { return "" }
        if d.blocks.contains(where: { $0.text.hasPrefix("[장소 넣기") }) {
            return " 글 끝 **[장소 넣기]** 줄은 네이버 위쪽 [장소] 버튼으로 지도 카드를 넣은 뒤 지우세요."
        }
        return (d.map ?? "").isEmpty ? "" : " 지도 카드도 넣으려면 네이버 위쪽 **[장소]** 버튼 → 가게 이름 검색 → [추가]."
    }
}

// ---------- 인스타 1: 릴스 영상 만들기 ----------
@MainActor private struct ShipReelStep: View {
    @EnvironmentObject var store: Store
    let post: Post
    let draft: Draft

    var body: some View {
        let ad = !(draft.ad ?? "").isEmpty
        let making = store.reelProgress != nil
        ShipStep(1, done: post.savedPhotos, title: "릴스 영상 만들기 (약 \(Rules.secs(draft))초)") {
            ShipNote(text: "자막\(ad ? "과 [광고] 표시를" : "을") 넣은 세로 영상을 저장해요. \(Rules.voiceWho(post).isEmpty ? "" : "음성(\(Rules.voiceName(post)))도 함께 들어가요. ")**만드는 동안 화면을 켜 두세요.**")
            if let v = store.reelProgress {
                let f: Double = min(max(v, 0), 1)
                VStack(alignment: .leading, spacing: 6) {
                    Text(verbatim: store.voiceBusy != nil ? "읽을 문장과 음성을 만드는 중이에요 · 보통 10~30초, 길면 3분" : "영상 만드는 중 \(Int((f * 100).rounded(.down)))%")
                        .font(.subheadline.weight(.bold)).monospacedDigit()
                    ProgressView(value: f)
                }
            }
            ReelPreview(post: post, width: 132)
            Flow(spacing: 8) {
                ShipSheet.act("영상 만들어 저장", icon: "arrow.down.to.line", strong: !post.savedPhotos && post.url.isEmpty) { store.reelSave() }
                    .disabled(making)
                ShipSheet.act("사진만 저장", icon: nil, strong: false) { store.savePhotos() }
            }
            if let f = store.stepFail["reel"] { StepFailLine(text: f) { store.reelSave() } }
            if let f = store.stepFail["photo"] { StepFailLine(text: f) { store.savePhotos() } }
            ShipMore {
                ShipNote(text: "보통 몇 초~1분 걸려요. 음악은 인스타에서 넣어요. 인스타 편집기에서 직접 만들고 싶으면 [사진만 저장] — 이름은 '글 제목_01, 02…'(장면 순서)예요.")
                CoverRow()
            }
        }
    }
}

// ---------- 인스타 2: 캡션 복사 ----------
@MainActor private struct ShipCaptionStep: View {
    @EnvironmentObject var store: Store
    let post: Post

    var body: some View {
        ShipStep(2, done: post.copiedText, title: "캡션 복사") {
            if post.draft?.notice.isEmpty == false { ShipNote(text: "맨 앞 [광고] 줄은 지우지 마세요.") }
            ShipSheet.act(post.copiedText ? "캡션 다시 복사" : "캡션 복사", icon: "doc.on.doc",
                          strong: post.savedPhotos && !post.copiedText && post.url.isEmpty, wide: true) { store.copyText() }
        }
    }
}

// ---------- 인스타 3: 인스타에 바로 올리기 (Store+Ig.swift) ----------
@MainActor private struct ShipIgStep: View {
    @EnvironmentObject var store: Store
    let post: Post
    @State private var setup = false

    var body: some View {
        ShipStep(3, done: !post.url.isEmpty, title: "인스타에 바로 올리기") {
            ShipNote(text: store.igOn ? "**@\(store.igUser)** 계정에 영상과 캡션을 한 번에 올려요. 올리기 전에 영상·캡션을 한 번 더 보여 드려요."
                                     : "인스타를 한 번 연결해 두면 확인 뒤 버튼 한 번으로 올라가요.")
            if store.igOn {
                // 차례대로 하나만 채움 (확정 D7): ① 영상 → ② 캡션 → ③ 바로 올리기
                ShipSheet.act("확인하고 바로 올리기", icon: "play.rectangle",
                              strong: post.savedPhotos && post.copiedText && post.url.isEmpty) { store.igReview() }
                    .disabled(store.reelProgress != nil)
            } else {
                ShipSheet.act("인스타 연결", icon: nil, strong: false) { setup = true }
            }
            if store.igOn, let f = store.stepFail["ig"] { StepFailLine(text: f) { store.igReview() } }
            ShipNote(text: "음악을 넣으려면 아래 [인스타에서 직접 올리기]로 (올린 뒤에는 못 넣어요).")
        }
        .sheet(isPresented: $setup) { IgSetupView().environmentObject(store) }
    }
}

// ---------- 인스타 4: 또는 인스타에서 직접 올리기 (완료 표시 없음) ----------
@MainActor private struct ShipInstaStep: View {
    @EnvironmentObject var store: Store
    let post: Post
    let draft: Draft

    var body: some View {
        ShipStep(4, done: false, title: "또는 인스타에서 직접 올리기") {
            ShipMore("순서 보기") {
                ForEach(Array(lines.enumerated()), id: \.offset) { k, s in
                    HStack(alignment: .top, spacing: 6) {
                        Text(verbatim: "\(k + 1))").font(.subheadline.weight(.bold)).monospacedDigit().foregroundColor(.secondary)
                        ShipNote(text: s)
                    }
                }
            }
            ShipSheet.act("인스타 열기", icon: "arrow.up.right.square", strong: false) { store.openURL("https://www.instagram.com/") }
        }
    }

    private var lines: [String] {
        let account = draft.account ?? "", place = draft.place ?? "", link = draft.link ?? ""
        let paid = !draft.notice.isEmpty && post.info["유형"] != "쿠팡"
        var out: [String] = ["아래 [인스타 열기] → 아래쪽 **[+]** → **릴스** → 저장한 영상 고르기",
                             "음악 넣기 (원하면) → **다음**",
                             "커버 수정에서 **첫 장면**(커버 문구가 보이는 장면) 고르기",
                             "캡션 칸에 **붙여넣기**"]
        if !account.isEmpty { out.append("**사람 태그**에 \(account) 넣기") }
        if !place.isEmpty { out.append("**위치 추가**에서 가게 이름 검색") }
        if paid { out.append("**고급 설정 → 유료 파트너십 레이블 추가** 켜기 (업체 계정이 있으면 함께 고르기)") }
        if !link.isEmpty { out.append("캡션 링크는 눌러지지 않아요. 쿠팡 링크는 **프로필 링크**나 스토리 링크 스티커에도 넣어 두세요") }
        out.append("**공유**")
        return out
    }
}

// ---------- 4: 발행한 글 / 게시한 릴스 주소 ----------
@MainActor private struct ShipURLStep: View {
    @EnvironmentObject var store: Store
    let post: Post
    let reels: Bool
    @State private var text = ""

    var body: some View {
        let done = !post.url.isEmpty
        let title = reels ? (done ? "게시 완료" : "릴스 주소 넣기") : (done ? "발행 완료" : "글 주소 넣기")
        let keep = Rules.GUIDE.contains(post.info["유형"]) ? " 체험단 사이트에 낼 주소로 보관돼요." : ""
        let n: Int = (reels ? 5 : 4) + (Rules.attachList(post.info).isEmpty ? 0 : 1)   // 필수 첨부 단계가 있으면 한 칸 뒤로
        ShipStep(n, done: done, title: title) {
            ShipNote(text: (reels ? "릴스의 [⋯] → 링크 복사로 주소를 가져오세요." : "발행한 뒤 글 주소를 복사해 와요.") + keep)
            field
            Flow(spacing: 8) {
                // 앞 단계가 다 끝났으면 지금 할 일 = 주소 저장 (릴스는 인스타를 연결했으면 ③ [확인하고 바로 올리기]가 주 버튼)
                let now: Bool = post.url.isEmpty && post.savedPhotos && post.copiedText && (reels ? !store.igOn : post.titleCopied)
                ShipSheet.act("주소 저장", icon: nil, strong: now) { store.saveUrl(Rules.jsTrim(text)) }
                if let label = siteLabel {
                    ShipSheet.act(label, icon: "arrow.up.right.square", strong: true) { store.submit() }
                }
                if reels && !done && store.igOn {   // B-05 올리기가 끊겼을 때 정말 올라갔는지
                    ShipSheet.act("올라갔는지 확인", icon: nil, strong: false) { store.igCheck() }
                }
            }
            if siteLabel != nil {
                ShipNote(text: "\(post.info["플랫폼"])에서 로그인 → 내 캠페인(마이페이지) → 리뷰 등록 칸에 붙여넣으세요.")
            }
            if done { ShipStats(post: post, reels: reels) }
        }
        .onAppear { text = post.url }
    }

    private var field: some View {
        let hint: String = reels ? "https://www.instagram.com/reel/…" : "https://blog.naver.com/…"
        let name: String = reels ? "게시한 릴스 주소" : "발행한 글 주소"
        return VStack(alignment: .leading, spacing: 8) {
            TextField(hint, text: $text)
                .keyboardType(.URL)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .accessibilityLabel(Text(verbatim: name))
                .inputBox()
            if post.url.isEmpty {
                PasteButton(payloadType: String.self) { items in
                    Task { @MainActor in
                        let v = Rules.jsTrim(items.first ?? "")
                        text = v
                        store.saveUrl(v)
                    }
                }
                .labelStyle(.titleAndIcon)
                .buttonBorderShape(.capsule)
                .tint(Theme.pasteFill)
            } else {
                ShipSheet.act("주소 복사", icon: "doc.on.doc", strong: false) { store.copyUrl() }
            }
        }
    }

    // 체험단 사이트 버튼 (화면명세 14장 submitBtn)
    private var siteLabel: String? {
        let platform = post.info["플랫폼"]
        guard !post.url.isEmpty, Rules.GUIDE.contains(post.info["유형"]), Rules.siteURL(platform) != nil else { return nil }
        return "주소 복사 + \(platform) 열기"
    }
}

// ---------- 체크 한 줄 (44pt, VoiceOver 는 체크 상태로 읽음) ----------
private struct ShipCheck: View {
    let text: String
    let on: Bool
    let change: (Bool) -> Void

    var body: some View {
        Button { change(!on) } label: {
            HStack(alignment: .firstTextBaseline, spacing: 10) {
                Image(systemName: on ? "checkmark.square.fill" : "square")
                    .foregroundStyle(on ? Theme.ink : Color.secondary)
                    .accessibilityHidden(true)
                Text(verbatim: text).foregroundStyle(Color.primary).fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text(verbatim: text))
        .accessibilityValue(Text(on ? "체크함" : "체크 안 함"))
        .accessibilityAddTraits(on ? [.isSelected] : [])
    }
}

// ---------- B-04: 가이드 필수 첨부 확인 (가이드에 있을 때만, 주소 넣기 앞) ----------
@MainActor private struct ShipAttachStep: View {
    @EnvironmentObject var store: Store
    let post: Post
    let n: Int

    var body: some View {
        let a = Rules.attachList(post.info), on = post.attached ?? []
        if !a.isEmpty {
            ShipStep(n, done: a.allSatisfy { on.contains($0) }, title: "가이드 필수 첨부 확인") {
                ShipNote(text: "체험단 가이드가 꼭 넣으라고 한 것이에요. 넣었으면 체크하세요."
                         + (a.contains("지도") ? " 지도는 네이버 위쪽 **[장소]** 버튼으로 넣어요." : ""))
                ForEach(a, id: \.self) { x in
                    ShipCheck(text: "\(x) 넣었어요", on: on.contains(x)) { store.setAttached(x, $0) }
                }
            }
        }
    }
}

// ---------- G-01 조회수 · R-04 인스타 성과 · G-03 업체 결과 보고 (발행한 뒤) ----------
@MainActor private struct ShipStats: View {
    @EnvironmentObject var store: Store
    let post: Post
    let reels: Bool
    @State private var views = ""

    var body: some View {
        let s = post.stats ?? Stats()
        VStack(alignment: .leading, spacing: 8) {
            Divider().padding(.vertical, 4)
            Text("조회수").font(.subheadline.weight(.semibold))
            TextField(reels ? "인스타 인사이트" : "블로그 앱 [통계]", text: $views)
                .keyboardType(.numberPad)
                .accessibilityLabel(Text("조회수"))
                .inputBox()
            Flow(spacing: 8) {
                ShipSheet.act("저장", icon: nil, strong: false) { store.saveViews(views) }
                if store.igOn && Rules.igHas(post) {
                    ShipSheet.act("인스타 성과 불러오기", icon: nil, strong: false) { store.igStats() }
                }
                if Rules.GUIDE.contains(post.info["유형"]) {
                    ShipSheet.act("업체 결과 보고 문구", icon: "doc.on.doc", strong: false) { store.copyReport() }
                }
            }
            // 평가 V02 3단계: 광고 릴스는 유료 파트너십 레이블을 켰는지 체크 (체크 전엔 글 안내 줄이 먼저 알림, 웹 statsBox labelOk)
            if reels && !post.url.isEmpty && !(post.draft?.notice.isEmpty ?? true) && post.info["유형"] != "쿠팡" {
                ShipCheck(text: "인스타 앱에서 유료 파트너십 레이블을 켰어요 (릴스 [⋯] → 수정)", on: (post.labelOk ?? 0) != 0 || post.after?["label"] == true) { store.setLabelOk($0) }   // 예전 체크(R-05 after.label)와 하나로
            }
            if s.reach != nil {
                let watch: String = s.watch.map { (w: Double) -> String in " · 평균 시청 " + (w == w.rounded() ? String(Int(w)) : String(w)) + "초" } ?? ""
                let at: String = s.at.map { (t: Int) -> String in " (" + Rules.kst(t) + " 기준)" } ?? ""
                let reach: String = s.reach.map { (v: Int) -> String in String(v) } ?? "-"
                let saved: String = s.saved.map { (v: Int) -> String in String(v) } ?? "-"
                let shares: String = s.shares.map { (v: Int) -> String in String(v) } ?? "-"
                ShipNote(text: "도달 " + reach + " · 저장 " + saved + " · 보내기 " + shares + watch + at)
            }
            ShipNote(text: "발행 7일 뒤 " + (store.igOn && Rules.igHas(post) ? "[인스타 성과 불러오기]를 한 번 더 누르면" : "조회수를 적어 두면") + " [성과 보기]가 잘 되는 분야를 알려 줘요.")
        }
        .onAppear { views = post.stats?.views.map { (v: Int) -> String in String(v) } ?? "" }
        .onChange(of: post.stats?.views) { _, v in views = v.map { (n: Int) -> String in String(n) } ?? "" }
    }
}

// ---------- 아래: 쌍둥이 글 · 닫기 ----------
@MainActor private struct ShipFoot: View {
    @EnvironmentObject var store: Store
    let reels: Bool

    var body: some View {
        VStack(spacing: 10) {
            ShipSheet.act(reels ? "같은 사진으로 블로그 글도 만들기" : "같은 사진으로 인스타 릴스도 만들기", icon: nil, strong: false, wide: true) {
                store.twin()
            }
            Button { store.closeShip() } label: {
                Text("닫기").frame(maxWidth: .infinity, minHeight: 44)
            }
            .disabled(store.reelProgress != nil)
        }
        .padding(.top, 4)
    }
}

// ---------- 한 조각씩 붙이기 (P1-4, 웹 shipPieces) ----------
// 제목 → (사진 번호 + ▲설명) + 문단 … → 위치·해시태그. [복사하고 다음으로]를 누르면 복사 후 네이버 블로그 앱으로 넘어간다.
// 진행(post.piece)은 글에 저장돼 네이버에 다녀와도, 창을 닫았다 열어도 이어진다.
/// 네이버 영상 올리기 창 칸 채우기 (웹 shipPieces 의 pc-vid): 제목·정보·태그 줄마다 [복사]
@MainActor private struct VideoMetaBox: View {
    @EnvironmentObject var store: Store
    let vm: Rules.VideoMeta

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(verbatim: "영상 올리기 창 칸 채우기").font(.subheadline.weight(.bold))
            ForEach([("제목", vm.title), ("정보", vm.info), ("태그", vm.tags)].filter { !$0.1.isEmpty }, id: \.0) { row in
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    Text(verbatim: row.0).font(.caption.weight(.semibold)).foregroundStyle(.secondary).frame(width: 30, alignment: .leading)
                    Text(verbatim: row.1).font(.subheadline).lineLimit(3).frame(maxWidth: .infinity, alignment: .leading)
                    Button("복사") { store.copyMeta(row.1) }.buttonStyle(.bordered).controlSize(.small)
                }
            }
            Text(verbatim: "태그는 # 없이 쉼표로 넣어요 (최대 10개). 내가 찍은 영상이면 'AI 활용'은 꺼 두면 돼요.").font(.caption).foregroundStyle(.secondary)
        }
        .padding(10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 8, style: .continuous).fill(Theme.fill))
    }
}

@MainActor private struct PieceCard: View {
    @EnvironmentObject var store: Store
    let post: Post
    let draft: Draft

    var body: some View {
        let all: [Rules.Piece] = Rules.pieces(draft)
        let k: Int = max(0, min(post.piece ?? 0, all.count - 1))
        let c: Rules.Piece = all[k]
        let used: [MediaItem?] = Rules.usedMedia(draft).map { (mm: DraftMedia) -> MediaItem? in post.media.first(where: { $0.id == mm.file }) }
        let nums: String = c.photos.map { Rules.pad($0) }.joined(separator: ", ")
        let last: Bool = k == all.count - 1
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .firstTextBaseline) {
                Text(verbatim: "\(k + 1) / \(all.count) · \(Rules.pieceName(c))").font(.subheadline.weight(.bold)).monospacedDigit()
                Spacer(minLength: 8)
                if k > 0 { Text(verbatim: "✓ \(k)조각 붙임").font(.footnote.weight(.semibold)).foregroundStyle(.secondary) }
            }
            ProgressView(value: Double(k), total: Double(max(all.count, 1)))
                .tint(Theme.ink)
                .accessibilityLabel(Text(verbatim: "\(all.count)조각 중 \(k)조각 붙임"))
            if !c.photos.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 6) {
                        ForEach(c.photos, id: \.self) { n in
                            FileImage(rel: (n >= 1 && n <= used.count) ? used[n - 1]?.thumb : nil, maxSide: 168)
                                .frame(width: 56, height: 56)
                                .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
                                .overlay(alignment: .topLeading) {
                                    Text(verbatim: Rules.pad(n)).font(.caption2.weight(.bold)).monospacedDigit()
                                        .foregroundColor(.white).padding(.horizontal, 4)
                                        .background(Capsule().fill(Color.black.opacity(0.55))).padding(3)
                                }
                                .accessibilityLabel(Text(verbatim: "사진 \(Rules.pad(n))"))
                        }
                    }
                }
                ShipNote(text: "**① 사진 \(nums)번 넣기** — 네이버 사진 버튼 → 저장한 사진 \(nums)번" + (c.cap.isEmpty ? "" : "\n사진 설명 칸: ▲ \(c.cap)"))
                let dm: [DraftMedia] = Rules.usedMedia(draft)
                if c.photos.contains(where: { $0 >= 1 && $0 <= dm.count && dm[$0 - 1].kind == "영상" }) {
                    VideoMetaBox(vm: Rules.videoMeta(draft, cap: c.cap))
                }
            }
            ShipNote(text: (c.photos.isEmpty ? "" : "② ") + (c.title ? "네이버 **제목 칸**에 붙여넣기" : "이 문단 붙여넣기"))
            Text(verbatim: c.text)
                .font(.subheadline)
                .textSelection(.enabled)   // 복사가 막히면 길게 눌러 복사
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(10)
                .background(RoundedRectangle(cornerRadius: 8, style: .continuous).fill(Theme.fill))
            HStack(spacing: 8) {
                ShipSheet.act("이전", icon: nil, strong: false) { store.pieceGo(-1) }
                    .disabled(k == 0)
                ShipSheet.act(last ? "복사하고 끝내기" : "복사하고 다음으로", icon: "doc.on.doc", strong: true, wide: true) { store.pieceGo(1) }
            }
            ShipNote(text: k + 1 < all.count ? "다음 \(k + 2)/\(all.count): \(Rules.pieceName(all[k + 1]))"
                                             : "마지막 조각이에요. 붙여넣고 발행하면 글 주소를 넣어 주세요.")
            ShipNote(text: "복사하면 네이버 블로그 앱으로 넘어가요. 붙여넣은 뒤 왼쪽 위 ◀ 로 돌아오면 이어서 할 수 있어요.")
        }
        .padding(16)
        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.card))
        VStack(spacing: 10) {
            ShipSheet.act("전체 단계로", icon: nil, strong: false, wide: true) { store.pieceOpen = false }
            Button { store.closeShip() } label: {
                Text("닫기").frame(maxWidth: .infinity, minHeight: 44)
            }
        }
        .padding(.top, 4)
    }
}

// ---------- 사진 단계 아래: [표지 이미지 저장] (고도화안 P1-10) ----------
// 첫 사진 위에 제목(블로그)·커버 문구(릴스)를 흰 굵은 글씨로 얹어 사진 앱에 저장
@MainActor private struct CoverRow: View {
    @EnvironmentObject var store: Store

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            ShipNote(text: store.cur?.draft?.isReels == true ? "인스타 커버로 쓸 표지 이미지(세로)도 만들 수 있어요."
                                                              : "블로그 대표 사진으로 쓸 표지 이미지(정사각형)도 만들 수 있어요.")
            ShipSheet.act("표지 이미지 저장", icon: "photo.badge.plus", strong: false) { store.saveCover() }
                .disabled(store.reelProgress != nil)
            if let f = store.stepFail["cover"] { StepFailLine(text: f) { store.saveCover() } }
        }
    }
}
