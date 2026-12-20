// 먹놀키(블로그도우미) 아이폰 앱 (순수 네이티브). 글·사진은 이 폰에만, 서버는 AI 심부름만.
// 서버 주소는 앱 안 목록 오른쪽 위 ⋯ 메뉴의 [서버 주소]에서 바꾼다 (기본값은 Services/API.swift 의 defaultBase).
import SwiftUI
import UserNotifications

@main struct BlogDoumiApp: App {
    @StateObject private var store = Store()
    @Environment(\.scenePhase) private var phase

    init() {
        UNUserNotificationCenter.current().delegate = Notify.shared   // 알림을 누르면 그 글을 연다 (앱이 꺼져 있었어도)
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(store)
                .preferredColorScheme(store.dark ? .dark : .light)   // 폰 설정과 상관없이 기본 밝게
                .task { store.boot(); takeShortcut() }   // boot 는 동기 함수 (await 를 붙이면 경고)
                .onReceive(NotificationCenter.default.publisher(for: Shortcut.note)) { _ in takeShortcut() }   // 단축어 [새 글 쓰기]
                .onChange(of: phase) { _, p in
                    if p == .active {
                        store.onActive()   // 앱이 다시 앞으로 오면 진행 중 작업 확인
                    } else {
                        store.flushPendingSaves()   // 뒤로 가면 0.4초 지연 저장분을 바로 씀 (밀어 닫아도 안 잃게)
                        if p == .background { store.onBackground() }   // 지운 글 마무리 · 초안 기다리기 30초쯤 더
                    }
                }
        }
    }

    @MainActor private func takeShortcut() {
        guard Shortcut.newPost else { return }
        Shortcut.newPost = false
        store.boot()   // 콜드 스타트에서 알림이 .task 보다 먼저 오면 boot 가 새 글을 덮어씀 → 먼저 (두 번째부터는 그냥 넘어감)
        store.newPost()
    }
}
