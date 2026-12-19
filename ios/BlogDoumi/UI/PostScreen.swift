// 화면 B — 글 화면 (화면명세 7장): 위 바(제목 2줄·[옮기기]) · 진행 표시 · 안내 한 줄 · 탭 2칸 · 오류 상자 · 본문 · 아래 dock
import SwiftUI

@MainActor struct PostScreen: View {
    @EnvironmentObject var store: Store

    var body: some View {
        if let p = store.cur {
            PostBody(post: p)
        } else {
            Theme.kraft.ignoresSafeArea()
        }
    }
}

@MainActor private struct PostBody: View {
    @EnvironmentObject var store: Store
    let post: Post

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(spacing: 0) {
                    PostHead(post: post).id("top")
                        .overlay(alignment: .topTrailing) {
                            // 위 바 [옮기기] 바로 아래 자리. 위 바(toolbar) 안 뷰의 위치는 화면 본문으로 전달되지 않아 여기서 대신 가리킨다
                            if post.draft != nil { Color.clear.frame(width: 96, height: 6).coach("ship") }
                        }
                    pane.padding(16).id(post.id)   // 다른 글이면 입력칸 상태를 새로
                }
                .frame(maxWidth: 720)
                .frame(maxWidth: .infinity)
            }
            .background(Theme.kraft.ignoresSafeArea())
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
        }
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { bar }
        .toolbarBackground(Theme.ink, for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
        .toolbarColorScheme(.dark, for: .navigationBar)
        .alert("", isPresented: confirmShown, presenting: store.confirm) { c in
            Button(c.yes, role: c.danger ? ButtonRole.destructive : nil) { c.action() }
            Button("취소", role: .cancel) {}
        } message: { c in
            Text(c.text)
        }
    }

    private var confirmShown: Binding<Bool> {
        Binding(get: { store.confirm != nil }, set: { if !$0 { store.confirm = nil } })
    }

    @ViewBuilder private var pane: some View {
        VStack(spacing: 16) {
            if !post.error.isEmpty { ErrorBox(text: post.error) }
            if store.tab == .draft, let d = post.draft {
                if d.isReels { ReelPane(post: post, draft: d) } else { DraftPane(post: post, draft: d) }
            } else {
                InfoPane(post: post)
            }
        }
    }

    @ToolbarContentBuilder private var bar: some ToolbarContent {
        ToolbarItem(placement: .principal) {
            VStack(spacing: 1) {
                Text(Rules.titleOf(post)).font(.system(size: 16, weight: .bold)).lineLimit(1)
                Text("\(post.info["유형"]) · No.\(Rules.noOf(post))").font(Theme.mono(11)).opacity(0.75)
            }
            .foregroundStyle(Color.white)
        }
        ToolbarItem(placement: .topBarTrailing) {
            if post.draft != nil {
                Button { store.ship() } label: {
                    Label("옮기기", systemImage: "shippingbox")
                        .labelStyle(.titleAndIcon)
                        .font(.system(size: 14, weight: .bold))
                        .foregroundStyle(Theme.ink)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .background(RoundedRectangle(cornerRadius: 4).fill(Theme.paper))
                }
            }
        }
    }
}

// 머리(흰 바탕): 진행 표시 → 안내 한 줄 → 탭 2개
@MainActor private struct PostHead: View {
    @EnvironmentObject var store: Store
    let post: Post

    var body: some View {
        let rev: Int = post.draft?.revision ?? 0
        VStack(spacing: 10) {
            Track(post: post)
            Text(boldText(Rules.trackNote(post)))
                .font(.system(size: 14))
                .foregroundStyle(Theme.ink2)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
            HStack(spacing: 0) {
                tabButton("정보·사진", .info, enabled: true)
                tabButton(rev > 0 ? "초안 · \(rev)번 고침" : "초안", .draft, enabled: post.draft != nil)
            }
            .overlay(Rectangle().stroke(Theme.ink, lineWidth: 1.5))
        }
        .padding(.horizontal, 16)
        .padding(.top, 14)
        .padding(.bottom, 12)
        .background(Theme.paper)
        .overlay(alignment: .bottom) { Rectangle().fill(Theme.ink).frame(height: 1.5) }
    }

    private func tabButton(_ title: String, _ t: PostTab, enabled: Bool) -> some View {
        let on: Bool = store.tab == t || (t == .info && post.draft == nil)
        return Button { store.setTab(t) } label: {
            Text(title)
                .font(.system(size: 15, weight: .bold))
                .foregroundStyle(on ? Color.white : Theme.ink)
                .frame(maxWidth: .infinity)
                .frame(height: 42)
                .background(on ? Theme.ink : Theme.paper2)
                .opacity(enabled ? 1 : 0.45)
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}
