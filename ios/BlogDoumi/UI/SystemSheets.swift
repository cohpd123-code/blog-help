// 시스템 창: 공유 창(백업 받기·사진 저장 대체), 마감 달력 창. 설계 문서 §7.5·§7.7, 아이폰안 7-3·7-5.
// 콜백은 메인이 아닐 수 있으므로 Store 는 늘 Task { @MainActor in … } 안에서 만진다.
import SwiftUI
import UIKit
import EventKit
import EventKitUI

@MainActor struct ShareSheet: UIViewControllerRepresentable {
    let item: ShareItem
    @EnvironmentObject var store: Store

    func makeUIViewController(context: Context) -> UIActivityViewController {
        let vc = UIActivityViewController(activityItems: item.urls, applicationActivities: nil)
        let s = store
        vc.completionWithItemsHandler = { _, _, _, _ in
            Task { @MainActor in s.share = nil }   // 창이 스스로 닫혀도 시트 상태를 맞춘다
        }
        return vc
    }

    func updateUIViewController(_ vc: UIActivityViewController, context: Context) {}
}

// 하루 종일 일정 + 마감 2일 전 오전 9시 알림. 권한을 묻지 않는다(requestAccess 부르지 않음 — 사용자가 [추가]로 저장)
@MainActor struct DeadlineSheet: UIViewControllerRepresentable {
    let item: DeadlineItem
    @EnvironmentObject var store: Store

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIViewController(context: Context) -> EKEventEditViewController {
        let es = EKEventStore()
        let e = EKEvent(eventStore: es)
        e.title = item.title
        e.isAllDay = true
        e.startDate = item.day
        e.endDate = item.day
        e.notes = "블로그도우미에서 넣은 리뷰 마감일"
        e.addAlarm(EKAlarm(relativeOffset: -(24 + 15) * 3600))
        let vc = EKEventEditViewController()
        vc.eventStore = es
        vc.event = e
        context.coordinator.store = store
        vc.editViewDelegate = context.coordinator
        return vc
    }

    func updateUIViewController(_ vc: EKEventEditViewController, context: Context) {}

    final class Coordinator: NSObject, EKEventEditViewDelegate {
        var store: Store? = nil

        func eventEditViewController(_ controller: EKEventEditViewController, didCompleteWith action: EKEventEditViewAction) {
            let s = store
            Task { @MainActor in s?.deadline = nil }
        }
    }
}
