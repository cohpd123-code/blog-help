// 화면 뼈대: 목록 ↔ 글 화면 이동, 토스트·따라하기, 옮기기 창·공유 창·달력 창·로그인·사진 고르기. 설계 문서 §7.4·§7.7.
// 상단 바 색은 각 화면이 정한다. 시트·덮개 안에는 environmentObject 를 다시 건다.
import SwiftUI
import PhotosUI

@MainActor struct RootView: View {
    @EnvironmentObject var store: Store

    var body: some View {
        stack
            .overlay(alignment: .top) { ToastView() }
            .overlayPreferenceValue(CoachKey.self) { anchors in
                CoachOverlay(anchors: anchors, inSheet: false)
            }
            .sheet(isPresented: $store.shipOpen, onDismiss: { store.openPending() }) {
                ShipSheet().environmentObject(store)
            }
            .sheet(item: $store.share) { item in
                ShareSheet(item: item).environmentObject(store)
            }
            .sheet(item: $store.deadline) { item in
                DeadlineSheet(item: item).environmentObject(store)
            }
            .fullScreenCover(isPresented: $store.needLogin) {
                LoginScreen().environmentObject(store)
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
}
