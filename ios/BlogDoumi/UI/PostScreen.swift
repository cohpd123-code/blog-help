// 화면 B — 글 화면 (확정_V01 2-5, 아이폰 V01 B1~B9): 시스템 바(가운데 가게 이름, 오른쪽 [네이버에 올리기]/[인스타에 올리기]) ·
// 위 고정 줄(초안 있을 때 [정보·사진 | 초안] + 진행 6칸 + 안내 한 줄) · 본문 · 아래 고정 영역(Dock)
import SwiftUI
import UIKit

@MainActor struct PostScreen: View {
    @EnvironmentObject var store: Store

    var body: some View {
        if let p = store.cur {
            PostBody(post: p)
        } else {
            Theme.bg.ignoresSafeArea()
        }
    }
}

@MainActor private struct PostBody: View {
    @EnvironmentObject var store: Store
    let post: Post

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    TapeLabel(post.info["유형"])   // 테이프(글 종류). No. 번호는 없앰 (P1-5)
                        .padding(.horizontal, 4)
                        .id("top")
                    if !post.error.isEmpty {
                        let s: Store = store
                        let id: String = post.id
                        ErrorBanner(text: post.error,
                                    retry: s.canRetry(id) ? { s.retry(id) } : nil,
                                    close: { s.dismissError(id) })
                    }
                    pane.id(post.id)   // 다른 글이면 입력칸 상태를 새로
                }
                .padding(16)
            }
            .background(Theme.bg.ignoresSafeArea())
            .scrollDismissesKeyboard(.interactively)
            .safeAreaInset(edge: .top, spacing: 0) { PostHead(post: post) }
            .safeAreaInset(edge: .bottom, spacing: 0) { Dock() }
            .overlayPreferenceValue(CoachKey.self) { CoachOverlay(anchors: $0, inSheet: false) }
            .transformPreference(CoachKey.self) { $0 = [:] }   // 위(루트)에서 한 번 더 그리지 않게
            .onChange(of: store.tab) { proxy.scrollTo("top", anchor: .top) }
            .onChange(of: post.id) { proxy.scrollTo("top", anchor: .top) }
            .onChange(of: store.sel) { _, v in
                if let v { withAnimation { proxy.scrollTo("blk\(v)") } }
            }
            .onChange(of: store.feelFocus) { withAnimation { proxy.scrollTo("feel", anchor: .top) } }
            .onChange(of: store.qaFocus) { withAnimation { proxy.scrollTo("qa", anchor: .top) } }
            .onChange(of: store.settingsFocus) { withAnimation { proxy.scrollTo("settings", anchor: .top) } }
            .onChange(of: store.musicFocus) { withAnimation { proxy.scrollTo("music", anchor: .top) } }
            .onChange(of: store.voiceFocus) { withAnimation { proxy.scrollTo("voice", anchor: .top) } }
            .onChange(of: store.hookFocus) { withAnimation { proxy.scrollTo("hooks", anchor: .top) } }
        }
        .navigationTitle(shortName)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { bar }
        .toolbar {   // 키보드 위 [완료] (고도화안 P1-11)
            ToolbarItemGroup(placement: .keyboard) {
                Spacer()
                Button("완료") {
                    _ = UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                }
                .fontWeight(.semibold)
            }
        }
    }

    @ViewBuilder private var pane: some View {
        if store.tab == .draft, let d = post.draft {
            if d.isReels { ReelPane(post: post, draft: d) } else { DraftPane(post: post, draft: d) }
        } else {
            InfoPane(post: post)
        }
    }

    private var shipButton: some View {
        Button { store.ship() } label: {
            Text("\(Rules.upTo(post))에 올리기").lineLimit(1)   // P1-5: '옮기기' 대신 (바가 좁아 아이콘 없이)
        }
        .controlSize(.small)
        .accessibilityLabel("\(Rules.upTo(post))에 올리기")
    }

    // 가운데는 가게 이름만 (긴 초안 제목은 본문 맨 위에). 길면 한 줄로 줄여 오른쪽 올리기 버튼과 겹치지 않게
    private var shortName: String {
        let n = post.info["대상"].trimmingCharacters(in: .whitespaces)
        return n.isEmpty ? "이름 없는 글" : n
    }

    @ToolbarContentBuilder private var bar: some ToolbarContent {
        ToolbarItem(placement: .principal) {
            Text(shortName)
                .font(.headline)
                .lineLimit(1)
                .truncationMode(.tail)
                .frame(maxWidth: 150)
                .accessibilityAddTraits(.isHeader)
        }
        ToolbarItem(placement: .topBarTrailing) {
            if post.draft != nil {
                // 초안 탭에서 검사를 통과했을 때만 채운 버튼 (확정 2-4: 채운 버튼은 화면당 하나). 글자·아이콘·자리는 그대로
                if store.tab == .draft && Rules.steps(post).now >= 4 {
                    shipButton.buttonStyle(.ink)
                } else {
                    shipButton.buttonStyle(.bordered).buttonBorderShape(.capsule)
                }
            }
        }
    }
}

// 위 고정 줄 (시스템 막대 재질): 탭 고르기(초안 있을 때만) → 진행 6칸 → 안내 한 줄(최대 2줄)
@MainActor private struct PostHead: View {
    @EnvironmentObject var store: Store
    let post: Post

    var body: some View {
        let rev: Int = post.draft?.revision ?? 0
        VStack(alignment: .leading, spacing: 8) {
            if post.draft != nil {
                Picker("보기", selection: tab) {
                    Text("정보·사진").tag(PostTab.info)
                    Text(rev > 0 ? "초안 · \(rev)번 고침" : "초안").tag(PostTab.draft)
                }
                .pickerStyle(.segmented)
                .sensoryFeedback(.selection, trigger: store.tab)
            }
            ProgressLine(post: post)
            Text(boldText(Rules.trackNote(post)))
                .font(.footnote)
                .foregroundStyle(.secondary)
                .lineLimit(2)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.horizontal, 16)
        .padding(.top, 6)
        .padding(.bottom, 10)
        .background(.bar)
        .overlay(alignment: .bottom) { Divider() }
        .dynamicTypeSize(...DynamicTypeSize.accessibility2)   // 아주 큰 글씨에서도 본문이 보이게 (아래 고정 영역처럼 상한)
        .overlay(alignment: .topTrailing) {
            // 바 오른쪽 올리기 버튼 바로 아래 자리. 바(toolbar) 안 뷰의 위치는 본문으로 전달되지 않아 여기서 대신 가리킨다
            if post.draft != nil { Color.clear.frame(width: 96, height: 6).coach("ship") }
        }
    }

    private var tab: Binding<PostTab> {
        Binding(get: { store.tab }, set: { store.setTab($0) })
    }
}
