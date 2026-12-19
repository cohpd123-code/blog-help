// 화면 뼈대: 목록 ↔ 글 화면 이동, 토스트·따라하기, 지우기 확인창, 옮기기 창·공유 창·달력 창·로그인·사진 고르기.
// 강조색(잉크)은 여기서 한 번(.tint). 시트·덮개 안에는 environmentObject·tint 를 다시 건다.
import SwiftUI
import PhotosUI

@MainActor struct RootView: View {
    @EnvironmentObject var store: Store

    var body: some View {
        stack
            .tint(Theme.ink)
            .overlay(alignment: .top) { ToastView() }
            .overlayPreferenceValue(CoachKey.self) { anchors in
                CoachOverlay(anchors: anchors, inSheet: false)
            }
            .confirmationDialog(Text(verbatim: store.confirm?.text ?? ""), isPresented: confirmShown,
                                titleVisibility: .visible, presenting: store.confirm) { c in
                Button(c.yes, role: c.danger ? ButtonRole.destructive : nil) { c.action() }
                Button("취소", role: .cancel) {}
            }
            .sheet(isPresented: shipShown, onDismiss: { store.openPending() }) {
                ShipSheet().environmentObject(store).tint(Theme.ink)
            }
            .sheet(isPresented: myStyleShown) {   // ⋯ [내 말투 배우기] · 정보 탭 [보기·바꾸기]
                MyStyleSheet().environmentObject(store).tint(Theme.ink)
            }
            .sheet(isPresented: accountShown) {   // ⋯ [로그인·가입]·[내 계정] (Store+Sync.swift)
                AccountSheet().environmentObject(store)
            }
            .sheet(item: $store.share) { item in
                ShareSheet(item: item).environmentObject(store)
            }
            .sheet(item: $store.deadline) { item in
                DeadlineSheet(item: item).environmentObject(store)
            }
            .fullScreenCover(isPresented: $store.needLogin) {
                LoginScreen().environmentObject(store).tint(Theme.ink)
            }
            .photosPicker(isPresented: $store.picking, selection: $store.pickItems, maxSelectionCount: nil,
                          selectionBehavior: .ordered, matching: .any(of: [.images, .videos]),
                          preferredItemEncoding: .current)
            .onChange(of: store.pickItems) { _, items in
                if !items.isEmpty { store.addPicked(items) }
            }
    }

    private var stack: some View {
        NavigationStack(path: path) {
            ListScreen()
                .navigationDestination(for: String.self) { _ in PostScreen() }
        }
    }

    // 열린 글 id 하나 ↔ 화면 경로. 스와이프 뒤로도 store.open(nil) 로 (빈 글 자동 삭제 포함)
    private var path: Binding<[String]> {
        Binding(get: { store.curID.map { [$0] } ?? [] },
                set: { store.open($0.last) })
    }

    // 확인창 (휴지통 영구 삭제·휴지통 비우기·초안 만드는 중인 글 옮기기 등 공통)
    private var confirmShown: Binding<Bool> {
        Binding(get: { store.confirm != nil }, set: { if !$0 { store.confirm = nil } })
    }

    private var accountShown: Binding<Bool> {
        Binding(get: { store.cloud.open && !store.needLogin }, set: { store.cloud.open = $0 })
    }

    private var myStyleShown: Binding<Bool> {
        Binding(get: { store.myStyleOpen && !store.needLogin }, set: { store.myStyleOpen = $0 })
    }

    // 로그인이 필요하면 옮기기 창을 그리지 않는다 (로그인 화면이 창 뒤에 깔리지 않게, 확정_V01 F6)
    private var shipShown: Binding<Bool> {
        Binding(get: { store.shipOpen && !store.needLogin }, set: { store.shipOpen = $0 })
    }
}
