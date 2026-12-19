// 로그인 화면 (아이폰 V01 G·I1~I5): 회색 바탕 전체 덮개, 가운데 「먹놀키」 + 「리뷰 초안 도우미」. 비밀번호는 저장하지 않는다.
import SwiftUI

@MainActor struct LoginScreen: View {
    @EnvironmentObject var store: Store
    @State private var pw = ""
    @FocusState private var focused: Bool

    var body: some View {
        ZStack {
            Theme.bg.ignoresSafeArea()
            VStack(alignment: .leading, spacing: 14) {
                VStack(spacing: 4) {
                    Text("먹놀키").font(.largeTitle.weight(.bold))
                    Text("리뷰 초안 도우미").font(.subheadline).foregroundStyle(.secondary)
                }
                .frame(maxWidth: .infinity)
                .padding(.bottom, 12)
                SecureField("비밀번호", text: $pw)
                    .focused($focused)
                    .textContentType(.password)
                    .submitLabel(.go)
                    .onSubmit { enter() }
                    .padding(.horizontal, 14)
                    .frame(minHeight: 50)
                    .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.card))
                Text("처음 한 번만 넣으면 이 기기는 계속 기억해요.").font(.footnote).foregroundStyle(.secondary)
                if !store.loginError.isEmpty {
                    Label(store.loginError, systemImage: "exclamationmark.triangle.fill")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Color.red)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Button { enter() } label: { Text("들어가기").font(.headline).frame(maxWidth: .infinity) }
                    .buttonStyle(.borderedProminent)
                    .buttonBorderShape(.capsule)
                    .controlSize(.large)
                    .disabled(pw.isEmpty)
            }
            .frame(maxWidth: 400)
            .padding(24)
        }
        .onAppear { focused = true }
    }

    private func enter() {
        guard !pw.isEmpty else { return }   // 웹 required
        store.login(pw)
    }
}
