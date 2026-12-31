// 인스타 바로 올리기 창 두 개 (웹 igSetup·igReview 와 같은 내용). 인스타자동등록안_V01.md
import AVKit
import SwiftUI
import UIKit

/// ⋯ → [인스타 연결] / 옮기기 ③ [인스타 연결]: 처음 한 번 토큰 붙여넣기
@MainActor struct IgSetupView: View {
    @EnvironmentObject var store: Store
    @Environment(\.dismiss) private var dismiss
    @State private var token = ""

    private let steps = [
        "인스타 앱 → 설정 → 계정 유형 → **프로페셔널 계정(크리에이터)**으로 바꾸기 (무료)",
        "**developers.facebook.com** → 앱 만들기 → 이용 사례 **Instagram에서 메시지 및 콘텐츠 관리** → 비즈니스 포트폴리오 연결(없으면 새로 만들기)",
        "이용 사례 맞춤 설정 → **API setup with Unified login** → ① [새로운 구성 만들기] → 앱 역할에서 내 인스타를 **Instagram 테스터**로 추가(인스타 설정 → 웹사이트 권한에서 수락)",
        "② [계정 추가] → 내 계정 옆 **토큰 생성** → 토큰 복사 → 아래 칸에 붙여넣고 [연결 확인]",
    ]   // 웹 igSetup 과 같은 단계 (서버가 EAA·IG 토큰 둘 다 받음)

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text("검수한 릴스를 버튼 한 번으로 내 인스타에 올리려면 처음 한 번만 연결하면 돼요. 자세한 화면은 [?] → 사용법 보기 → '인스타 바로 올리기'.")
                    ForEach(Array(steps.enumerated()), id: \.offset) { k, s in
                        HStack(alignment: .top, spacing: 6) {
                            Text(verbatim: "\(k + 1).").fontWeight(.bold).monospacedDigit()
                            ShipSheet.rich(s)
                        }
                    }
                }
                Section {
                    SecureField(store.igOn ? "연결됨 · 새 토큰으로 바꿀 때만 넣기" : "EAA 또는 IG로 시작하는 긴 글자", text: $token)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                } footer: {
                    Text("토큰은 이 폰에만 저장돼요. EAA 토큰은 만료되지 않고, IG 토큰은 쓸 때마다 자동으로 연장돼요.")
                }
                if store.igOn {
                    Section { Button("연결 끊기", role: .destructive) { store.igOff() } }
                }
            }
            .navigationTitle(store.igOn ? "인스타 @\(store.igUser)" : "인스타 연결")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("닫기") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("연결 확인") { store.igConnect(token) }.disabled(Rules.jsTrim(token).isEmpty)
                }
            }
            .overlay(alignment: .top) { ToastView() }
        }
        .tint(Theme.ink)   // 겹친 시트라 강조색을 직접 건다
        .onChange(of: store.igUser) { if !store.igClipAsk { dismiss() } }   // 연결·끊기가 되면 닫힌다 (클립보드 질문이 있으면 답한 뒤)
        .alert("클립보드에 토큰이 남아 있어요. 지울까요?", isPresented: $store.igClipAsk) {
            Button("지우기", role: .destructive) {
                UIPasteboard.general.items = []
                store.show("클립보드를 비웠어요")
                dismiss()
            }
            Button("그대로 두기", role: .cancel) { dismiss() }
        } message: {
            Text("토큰은 인스타 계정 열쇠와 같아요. 다른 앱이 클립보드를 읽을 수 있어요.")
        }
    }
}

/// [확인하고 바로 올리기] → 영상 재생 · 캡션 전체 · 켬 표시를 해야 [인스타에 올리기]
@MainActor struct IgReviewView: View {
    @EnvironmentObject var store: Store
    @State private var ok = false
    @State private var player: AVPlayer? = nil

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    if let pl = player {
                        VideoPlayer(player: pl)
                            .frame(width: 180, height: 320)
                            .clipShape(RoundedRectangle(cornerRadius: 14))
                            .frame(maxWidth: .infinity)
                    }
                    if let p = store.cur, let d = p.draft {
                        Text(verbatim: "@\(store.igUser) · 약 \(Rules.secs(d))초\(Rules.voiceWho(p).isEmpty ? "" : " · 음성 \(Rules.voiceName(p))") · 음악 \(Music.list.first { $0.id == Music.of(p) }?.name ?? "없음") · 피드에도 보임")
                            .font(.subheadline.weight(.semibold)).frame(maxWidth: .infinity)
                        Text("캡션").font(.headline)
                        Text(verbatim: Rules.exportCaption(d, me: store.igUser)).font(.body).textSelection(.enabled)
                        if !d.notice.isEmpty && p.info["유형"] != "쿠팡" {
                            ShipSheet.rich("올린 뒤 인스타 앱에서 릴스 [⋯] → 수정 → **유료 파트너십 레이블 추가**를 켜 주세요. 이 표시는 자동으로 못 켜요.")
                                .foregroundColor(Theme.warn).font(.subheadline.weight(.semibold))
                        }
                        if let tags = tagWord(d) {   // 웹과 같게: 위치는 / 사람 태그는 / 위치·사람 태그는
                            Text(verbatim: "\(tags)는 올린 뒤 수정에서 넣어 주세요.").font(.subheadline).foregroundColor(.secondary)
                        }
                        Text("고칠 곳이 있으면 닫고 초안에서 고친 뒤 다시 누르세요. 한 번 올리면 여기서 지울 수 없어요(인스타 앱에서 삭제).")
                            .font(.subheadline).foregroundColor(.secondary)
                        Toggle(isOn: $ok) { Text("영상과 캡션을 끝까지 확인했어요").fontWeight(.bold) }
                            .tint(.green)   // 잉크(어두운 모드 밝은색)면 흰 스위치 손잡이가 안 보여서 시스템 초록
                            .disabled(store.igMsg != nil)
                        if let m = store.igMsg {
                            ProgressView().frame(maxWidth: .infinity)
                            Text(verbatim: m).font(.subheadline)
                        } else {   // B-05 올리기가 끊겼으면 다시 올리기 전에 확인 (두 번 올라가지 않게)
                            Button("올라갔는지 확인") { store.igCheck() }
                                .buttonStyle(.bordered).buttonBorderShape(.capsule).controlSize(.large)
                        }
                    }
                }
                .padding(16)
            }
            .navigationTitle("올리기 전에 확인")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("닫기") { store.igReviewOpen = false }.disabled(store.igMsg != nil)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("인스타에 올리기") {
                        if ok { store.igPost() } else { store.show("영상과 캡션을 확인했으면 켜 주세요", 4000) }
                    }
                    .tint(ok ? Theme.ink : Color.secondary)   // 켜기 전에는 흐리게 (누르면 안내만)
                    .disabled(store.igMsg != nil)
                }
            }
            .overlay(alignment: .top) { ToastView() }
        }
        .tint(Theme.ink)   // 겹친 시트라 강조색을 직접 건다 (스위치·버튼은 각자 tint 가 우선)
        .interactiveDismissDisabled(store.igMsg != nil)
        .onAppear {
            guard let u = store.igVideo else { return }
            let pl = AVPlayer(url: u)   // 소리 켠 채로 (음악·현장음을 확인할 수 있게, 웹 확인 창과 같게)
            pl.play()
            player = pl
        }
        .onDisappear { player?.pause() }
    }

    private func tagWord(_ d: Draft) -> String? {
        let place = !(d.place ?? "").isEmpty, person = !(d.account ?? "").isEmpty
        if place && person { return "위치·사람 태그" }
        return place ? "위치" : person ? "사람 태그" : nil
    }
}
