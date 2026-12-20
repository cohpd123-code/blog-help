// App Intents 시험 (평가 V02 3단계): 무료 애플 ID 로 설치한 앱에서도 단축어 앱·Siri 에 '먹놀키 새 글 쓰기'가 뜨는지 본다.
// 누르면 앱이 열리고 새 글이 생긴다. 되면 4단계에 [공유]로 사진 넘기기로 넓힌다.
import AppIntents
import Foundation

struct NewPostIntent: AppIntent {
    static let title: LocalizedStringResource = "새 글 쓰기"
    static let description = IntentDescription("먹놀키를 열고 새 글을 만들어요")
    static let openAppWhenRun = true

    @MainActor func perform() async throws -> some IntentResult {
        Shortcut.newPost = true   // 앱이 꺼져 있었으면 켜진 뒤(boot) 처리
        NotificationCenter.default.post(name: Shortcut.note, object: nil)
        return .result()
    }
}

struct BlogDoumiShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: NewPostIntent(), phrases: ["\(.applicationName) 새 글 쓰기", "\(.applicationName)에서 새 글"],
                    shortTitle: "새 글 쓰기", systemImageName: "square.and.pencil")
    }
}

@MainActor enum Shortcut {
    static var newPost = false
    static let note = Notification.Name("shortcutNewPost")
}
