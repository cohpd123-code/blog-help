// 아래 고정 영역 (확정_V01 2-6, 아이폰 V01 G1~G11) — 위에서부터 처음 맞는 상태 하나. 바탕은 시스템 막대 재질
import SwiftUI
import Combine

@MainActor struct Dock: View {
    @EnvironmentObject var store: Store
    @FocusState private var askFocused: Bool
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var now = Date()
    @State private var askRedraft = false
    private let timer = Timer.publish(every: 1, on: .main, in: .common).autoconnect()

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if let p = store.cur { content(p) }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
        .frame(maxWidth: .infinity)
        .background(.bar)
        .overlay(alignment: .top) { Divider() }
        .dynamicTypeSize(...DynamicTypeSize.accessibility3)   // 아주 큰 글씨에서도 화면을 다 덮지 않게
        .onReceive(timer) { t in if store.cur?.job != nil { now = t } }
        .onChange(of: store.askFocus) { askFocused = true }
    }

    @ViewBuilder private func content(_ p: Post) -> some View {
        if let j = p.job {
            busy(j)
        } else if store.preparing.contains(p.id) {
            HStack(spacing: 10) {
                ProgressView().tint(Theme.brand)   // 작업 중 표시 = 주황 '지금' (확정 2-2 4번)
                Text("사진을 줄이는 중…").font(.headline)
            }
            .padding(.vertical, 6)
        } else if store.tab == .draft && p.draft != nil {
            askArea(p)
        } else if p.media.isEmpty {
            wide("사진·영상 고르기", icon: "photo.on.rectangle") { store.pick() }
        } else if Rules.feeling(p).isEmpty {
            wide("느낀 점 체크하기", icon: "checklist") { store.feel() }
        } else {
            ready(p)
        }
    }

    // 1. 작업 중: 빙글이 + 이름 + 경과 m:ss / 회색 안내
    private func busy(_ j: Job) -> some View {
        let secs: Double = (now.timeIntervalSince1970 * 1000 - Double(j.at)) / 1000
        let usual: String = j.kind == "guide" ? "보통 5~20초" : "보통 20~40초"
        return VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 10) {
                ProgressView().tint(Theme.brand)
                Text(Rules.JOB[j.kind] ?? "").font(.headline)
                Spacer()
                Text(Rules.mmss(secs)).font(.headline).monospacedDigit()
            }
            Text("\(usual) 걸려요. 다른 글을 봐도 계속 진행돼요.").font(.footnote).foregroundStyle(.secondary)
        }
        .padding(.vertical, 4)
        .onAppear { now = Date() }
    }

    // 2. 초안 탭: 빠른 버튼줄(가로로 밀기, 입력칸에 포커스가 있거나 고칠 것이 남아 있으면 숨김) + 고치기 입력줄
    // P1-2: 고칠 것이 있으면 위 [모두 고치기] 하나로만 (웹 dock 과 같게)
    private func askArea(_ p: Post) -> some View {
        let quick: [String] = p.draft?.isReels == true ? Rules.QUICK_REELS : Rules.QUICK
        return VStack(alignment: .leading, spacing: 10) {
            if !askFocused && p.warns.isEmpty {
                if typeSize.isAccessibilitySize {   // 아주 큰 글씨: 가로 줄 대신 메뉴 하나 (고도화안 P1-7)
                    Menu {
                        ForEach(quick, id: \.self) { q in
                            Button(q) { store.ask(q) }
                        }
                    } label: {
                        Label("빠른 고치기", systemImage: "wand.and.stars").frame(minHeight: 44)
                    }
                    .buttonStyle(.bordered)
                    .buttonBorderShape(.capsule)
                } else {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(quick, id: \.self) { q in
                                Button(q) { store.ask(q) }
                                    .buttonStyle(.bordered)
                                    .buttonBorderShape(.capsule)
                            }
                        }
                        .padding(.vertical, 2)
                        .padding(.trailing, 20)   // 마지막 버튼이 흐린 끝에 묻히지 않게
                    }
                    .mask {   // 오른쪽 끝을 흐리게 → 옆으로 더 있다는 표시
                        HStack(spacing: 0) {
                            Rectangle()
                            LinearGradient(colors: [.black, .clear], startPoint: .leading, endPoint: .trailing).frame(width: 28)
                        }
                    }
                }
            }
            askRow(p).coach("ask")
        }
    }

    private func askRow(_ p: Post) -> some View {
        let empty: Bool = Rules.jsTrim(store.askText).isEmpty
        let undoTitle: String = p.undone ? "다시 앞으로" : "되돌리기"   // 따라하기 문구가 [되돌리기] 를 부름
        let undoIcon: String = p.undone ? "arrow.uturn.forward" : "arrow.uturn.backward"
        return HStack(spacing: 8) {
            Button { store.undo() } label: {
                if typeSize.isAccessibilitySize {   // 아주 큰 글씨: 글자가 두 줄로 깨지지 않게 아이콘만 (읽어 주기는 이름 그대로)
                    Label(undoTitle, systemImage: undoIcon).labelStyle(.iconOnly).font(.subheadline)
                } else {
                    Label(undoTitle, systemImage: undoIcon).labelStyle(.titleAndIcon).font(.subheadline).lineLimit(1)
                }
            }
            .buttonStyle(.bordered)
            .buttonBorderShape(.capsule)
            .disabled(p.prevDraft == nil)
            TextField("고칠 점을 말해 주세요", text: $store.askText)
                .font(.body)
                .focused($askFocused)
                .submitLabel(.send)
                .onSubmit { store.ask(store.askText) }
                .padding(.horizontal, 14)
                .frame(minHeight: 44)
                .background(Capsule().fill(Theme.fill))
                .accessibilityLabel("고칠 점")
            Button { store.ask(store.askText) } label: {
                Image(systemName: "arrow.up.circle.fill").font(.largeTitle)
            }
            .disabled(empty)
            .accessibilityLabel("보내기")
        }
    }

    // 5. 정보 탭 (사진·느낌 있음)
    private func ready(_ p: Post) -> some View {
        let need: Int = Rules.needPhotos(p)
        let label: String = Rules.both(p) ? "블로그 + 릴스 초안 만들기" : Rules.isReels(p) ? "릴스 초안 만들기" : "초안 만들기"
        return VStack(alignment: .leading, spacing: 8) {
            if need > 0 {
                HStack(alignment: .firstTextBaseline) {
                    Text("가이드 기준보다 사진이 \(need)장 적어요").font(.footnote.weight(.semibold)).foregroundStyle(Theme.warn)
                    Spacer()
                    Button("사진 더 고르기") { store.pick() }.font(.footnote.weight(.semibold))
                }
            }
            if p.draft == nil {
                wide(label, icon: "sparkles") { store.draft() }.coach("draft")
            } else {
                // [초안 보기]가 주 버튼, [처음부터 다시 쓰기]는 한 번 더 묻는 글자 버튼 (고도화안 P0-2)
                let row: AnyLayout = typeSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 4))
                    : AnyLayout(HStackLayout(spacing: 12))   // 아주 큰 글씨면 위아래로 (잘리지 않게)
                row {
                    Button { askRedraft = true } label: {
                        Text("처음부터 다시 쓰기").font(.subheadline.weight(.semibold)).frame(minHeight: 44)
                    }
                    .buttonStyle(.borderless)
                    .fixedSize(horizontal: !typeSize.isAccessibilitySize, vertical: false)
                    Button { store.setTab(.draft) } label: { Text("초안 보기").frame(maxWidth: .infinity) }
                        .buttonStyle(.ink)
                        .buttonBorderShape(.capsule)
                        .controlSize(.large)
                }
                .confirmationDialog("지금 초안을 버리고 다시 쓸까요?", isPresented: $askRedraft, titleVisibility: .visible) {
                    Button("다시 쓰기", role: .destructive) { store.redraft() }
                    Button("그만두기", role: .cancel) {}
                } message: {
                    Text("AI 를 한 번 더 써서 20~40초 걸려요. 지금 초안은 [되돌리기]로 다시 볼 수 있어요.")
                }
            }
        }
    }

    private func wide(_ title: String, icon: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Label(title, systemImage: icon)
                .font(.headline)
                .frame(maxWidth: .infinity)
        }
        .buttonStyle(.ink)
        .controlSize(.large)
    }
}
