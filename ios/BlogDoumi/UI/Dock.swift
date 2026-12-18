// 아래 고정 바 (화면명세 11장) — 위에서부터 처음 맞는 상태 하나
import SwiftUI
import Combine

@MainActor struct Dock: View {
    @EnvironmentObject var store: Store
    @FocusState private var askFocused: Bool
    @State private var now = Date()
    private let timer = Timer.publish(every: 1, on: .main, in: .common).autoconnect()

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if let p = store.cur { content(p) }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        .frame(maxWidth: 720)
        .frame(maxWidth: .infinity)
        .background(Theme.paper.ignoresSafeArea(edges: .bottom))
        .overlay(alignment: .top) { Rectangle().fill(Theme.ink).frame(height: 1.5) }
        .onReceive(timer) { t in if store.cur?.job != nil { now = t } }
        .onChange(of: store.askFocus) { askFocused = true }
    }

    @ViewBuilder private func content(_ p: Post) -> some View {
        if let j = p.job {
            busy(j)
        } else if store.preparing.contains(p.id) {
            Text("사진을 줄이는 중…").font(.system(size: 15, weight: .bold)).foregroundStyle(Theme.ink)
            FlowDash(color: Theme.typeColor(p.info["유형"]))
        } else if store.tab == .draft && p.draft != nil {
            askArea(p)
        } else if p.media.isEmpty {
            wide("사진·영상 고르기", icon: "photo") { store.pick() }
        } else if Rules.feeling(p).isEmpty {
            wide("느낀 점 체크하기", icon: nil) { store.feel() }
        } else {
            ready(p)
        }
    }

    // 1. 작업 중: 굵은 줄 + 경과 m:ss / 흐르는 점선 / 회색 안내
    private func busy(_ j: Job) -> some View {
        let secs: Double = (now.timeIntervalSince1970 * 1000 - Double(j.at)) / 1000
        let usual: String = j.kind == "guide" ? "보통 5~20초" : "보통 20~40초"
        return VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(Rules.JOB[j.kind] ?? "").font(.system(size: 16, weight: .heavy))
                Spacer()
                Text(Rules.mmss(secs)).font(Theme.mono(16, .heavy))
            }
            .foregroundStyle(Theme.ink)
            FlowDash()
            Text("\(usual) 걸려요. 다른 글을 봐도 계속 진행돼요.").font(.system(size: 13)).foregroundStyle(Theme.ink3)
        }
        .onAppear { now = Date() }
    }

    // 2. 초안 탭: 빠른 버튼줄(입력칸에 포커스가 있으면 숨김) + 고치기 입력줄
    private func askArea(_ p: Post) -> some View {
        let quick: [String] = p.draft?.isReels == true ? Rules.QUICK_REELS : Rules.QUICK
        return VStack(alignment: .leading, spacing: 10) {
            if !askFocused {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(quick, id: \.self) { q in
                            Button(q) { store.ask(q) }.buttonStyle(LineButton(small: true))
                        }
                    }
                    .padding(.vertical, 2)
                }
            }
            askRow(p).coach("ask")
        }
    }

    private func askRow(_ p: Post) -> some View {
        HStack(spacing: 8) {
            Button(p.undone ? "다시 앞으로" : "되돌리기") { store.undo() }
                .buttonStyle(LineButton(small: true))
                .disabled(p.prevDraft == nil)
            TextField("고칠 점을 말해 주세요", text: $store.askText)
                .focused($askFocused)
                .submitLabel(.send)
                .onSubmit { send() }
                .padding(.horizontal, 10)
                .frame(height: 38)
                .background(RoundedRectangle(cornerRadius: 4).fill(Theme.paper))
                .overlay(RoundedRectangle(cornerRadius: 4).stroke(Theme.ink, lineWidth: 1.5))
                .accessibilityLabel("고칠 점")
            Button { send() } label: { Image(systemName: "arrow.up").font(.system(size: 16, weight: .bold)) }
                .buttonStyle(InkButton(small: true))
                .accessibilityLabel("보내기")
        }
    }

    private func send() {
        store.ask(store.askText)
    }

    // 5. 정보 탭 (사진·느낌 있음)
    private func ready(_ p: Post) -> some View {
        let need: Int = Rules.needPhotos(p)
        let label: String = Rules.both(p) ? "블로그 + 릴스 초안 만들기" : Rules.isReels(p) ? "릴스 초안 만들기" : "초안 만들기"
        return VStack(alignment: .leading, spacing: 10) {
            if need > 0 {
                HStack {
                    Text("가이드 기준보다 사진이 \(need)장 적어요").font(.system(size: 14, weight: .semibold)).foregroundStyle(Theme.warn)
                    Spacer()
                    Button("사진 더 고르기") { store.pick() }.buttonStyle(LineButton(small: true))
                }
            }
            if p.draft == nil {
                wide(label, icon: nil) { store.draft() }.coach("draft")
            } else {
                HStack(spacing: 8) {
                    Button { store.redraft() } label: { Text("처음부터 다시 쓰기").frame(maxWidth: .infinity) }
                        .buttonStyle(LineButton())
                    Button { store.setTab(.draft) } label: { Text("초안 보기").frame(maxWidth: .infinity) }
                        .buttonStyle(InkButton())
                }
            }
        }
    }

    private func wide(_ title: String, icon: String?, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 8) {
                if let icon { Image(systemName: icon) }
                Text(title)
            }
            .frame(maxWidth: .infinity)
        }
        .buttonStyle(InkButton())
    }
}
