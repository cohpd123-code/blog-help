// 폰 알림 (라이브러리 없음): 초안 완료·초안 거의 끝남(배경 시간 만료)·마감 이틀 전/당일 오전 9시.
// 알림을 누르면 그 글을 연다 (userInfo "post" = 글 id). MainActor 아님.
import Foundation
import UserNotifications

/// 마감 알림 한 건을 만들 재료 (Store 가 글에서 뽑아 넘김)
struct DueItem: Sendable {
    let id: String
    let name: String
    let day: Date        // 마감일 0시 (현지)
    let next: String     // 그 글의 다음 할 일 한 줄
}

final class Notify: NSObject, UNUserNotificationCenterDelegate {
    static let shared = Notify()

    /// 알림을 눌렀을 때 글을 여는 함수 (Store.boot 가 넣음). 그 전에 눌렸으면 pending 에 둔다
    @MainActor static var onOpen: (@MainActor (String) -> Void)? = nil
    @MainActor static var pending: String? = nil

    // 앱이 앞에 있을 때는 띄우지 않는다 (화면 토스트가 같은 말을 함)
    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        completionHandler([])
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
                                withCompletionHandler completionHandler: @escaping () -> Void) {
        let id = response.notification.request.content.userInfo["post"] as? String ?? ""
        completionHandler()
        guard !id.isEmpty else { return }
        Task { @MainActor in
            if let f = Notify.onOpen { f(id) } else { Notify.pending = id }
        }
    }

    // ---------- 보내기 ----------
    /// 권한 묻기 (처음 [초안 만들기] 때 한 번). 허락하면 true
    static func ask() async -> Bool {
        (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])) ?? false
    }

    private static func allowed() async -> Bool {
        let s = await UNUserNotificationCenter.current().notificationSettings()
        return s.authorizationStatus == .authorized || s.authorizationStatus == .provisional
    }

    /// 바로 알림 (초안 완료 등). 같은 ident 면 앞의 것을 바꾼다
    static func now(_ ident: String, title: String, body: String, post: String) {
        let c = UNMutableNotificationContent()
        c.title = title
        c.body = body
        c.sound = .default
        c.userInfo = ["post": post]
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: ident, content: c, trigger: nil)) { _ in }
    }

    /// 서명 만료 72시간·24시간 전 알림 "expire-72"·"expire-24" (평가보고서 V02 2단계, SideStore 무료 애플 ID 7일).
    /// 앱을 열 때마다 새 만료 시각으로 다시 건다. SideStore 가 뒤에서 갱신했는데 앱을 안 열었으면 옛 알림이 울릴 수 있어 문구에 적어 둔다
    static func expire(_ at: Date?) async {
        let center = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: ["expire-72", "expire-24"])
        guard let at, await allowed() else { return }
        for h in [72, 24] {
            let wait = at.timeIntervalSinceNow - Double(h) * 3600
            guard wait > 60 else { continue }
            let c = UNMutableNotificationContent()
            c.title = h == 72 ? "먹놀키 사용 기간이 3일 남았어요" : "먹놀키 사용 기간이 내일 끝나요"
            c.body = "와이파이에서 LocalDevVPN 을 [Connect] 한 뒤, SideStore → My Apps 에서 먹놀키 옆 남은 날 단추(예: 3 DAYS)를 눌러 주세요. 끝나면 앱이 열리지 않아요(지우지 마세요). 이미 했으면 넘겨도 돼요"
            c.sound = .default
            try? await center.add(UNNotificationRequest(identifier: "expire-\(h)", content: c, trigger: UNTimeIntervalNotificationTrigger(timeInterval: wait, repeats: false)))
        }
    }

    /// 마감 알림 전체 지우고 다시: 글마다 D-2 09:00 "due-{id}-2", 당일 09:00 "due-{id}-0" (지난 시각은 건너뜀)
    static func due(_ items: [DueItem]) async {
        let center = UNUserNotificationCenter.current()
        let old = await center.pendingNotificationRequests().map { $0.identifier }.filter { $0.hasPrefix("due-") }
        center.removePendingNotificationRequests(withIdentifiers: old)
        guard await allowed() else { return }
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone.current
        let now = Date()
        for it in items {
            for before in [2, 0] {
                guard let d = cal.date(byAdding: .day, value: -before, to: it.day),
                      let at = cal.date(bySettingHour: 9, minute: 0, second: 0, of: d), at > now else { continue }
                let c = UNMutableNotificationContent()
                c.title = before == 2 ? "마감 이틀 전 · 「\(it.name)」" : "오늘 마감 · 「\(it.name)」"
                c.body = it.next
                c.sound = .default
                c.userInfo = ["post": it.id]
                let parts = cal.dateComponents([.year, .month, .day, .hour, .minute], from: at)
                let trigger = UNCalendarNotificationTrigger(dateMatching: parts, repeats: false)
                try? await center.add(UNNotificationRequest(identifier: "due-\(it.id)-\(before)", content: c, trigger: trigger))
            }
        }
    }
}
