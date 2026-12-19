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

// 내 말투 배우기 (웹 myStyle·myStyleSave): 내 예전 블로그 글을 붙여넣으면 말투만 배워 블로그 초안에 '내글말투'로 보낸다.
// 시트가 루트를 덮어서 토스트는 이 창 안에 다시 단다
@MainActor struct MyStyleSheet: View {
    @EnvironmentObject var store: Store
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""
    @State private var busy = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text("내 네이버 블로그 글을 2~3개 붙여넣으면 어미·문장 길이·자주 쓰는 말을 배워, 블로그 초안을 처음부터 내 말투로 써요. 글 내용은 가져오지 않고 말투만 배워요.")
                    step(1, "네이버 블로그 앱에서 내 글을 열고 본문을 길게 눌러 **전체 선택 → 복사**")
                    step(2, "아래 칸에 붙여넣기. 다른 글도 이어서 붙여넣으면 더 정확해요")
                    if !store.myStyle.isEmpty {
                        Text(verbatim: "지금 배운 말투: \(store.myStyle)").font(.subheadline.weight(.semibold))
                    }
                }
                Section {
                    TextEditor(text: $text)
                        .frame(minHeight: 160)
                        .accessibilityLabel("내 예전 글")
                } header: {
                    Text("내 예전 글")
                } footer: {
                    Text("무료 제미나이로 한 번 읽어요 (5~20초). 얼굴·연락처 같은 개인정보가 든 글은 빼 주세요.")
                }
                Section {
                    Button {
                        busy = true
                        Task { await store.myStyleSave(text); busy = false }
                    } label: {
                        Text(busy ? "배우는 중…" : "말투 배우기").font(.headline).frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.ink)
                    .controlSize(.large)
                    .disabled(busy)
                    .listRowBackground(Color.clear)
                    .listRowInsets(EdgeInsets())
                    if !store.myStyle.isEmpty {
                        Button("잊기", role: .destructive) { store.myStyleOff() }
                            .frame(maxWidth: .infinity, minHeight: 44)
                    }
                }
            }
            .navigationTitle("내 말투 배우기")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("닫기") { dismiss() } }
            }
            .overlay(alignment: .top) { ToastView() }
        }
        .interactiveDismissDisabled(busy)
    }

    private func step(_ n: Int, _ s: String) -> some View {
        HStack(alignment: .top, spacing: 6) {
            Text(verbatim: "\(n).").fontWeight(.bold).monospacedDigit()
            ShipSheet.rich(s)
        }
    }
}
