// 로그인 화면 (화면명세 20장): 크라프트색 전체 덮개 + 카드. 비밀번호는 저장하지 않는다.
import SwiftUI

@MainActor struct LoginScreen: View {
    @EnvironmentObject var store: Store
    @State private var pw = ""
    @FocusState private var focused: Bool

    var body: some View {
        ZStack {
            Theme.kraft.ignoresSafeArea()
            VStack(spacing: 0) {
                Band("블로그도우미", color: Theme.typeColor("체험단"))
                VStack(alignment: .leading, spacing: 12) {
                    Text("비밀번호").font(.system(size: 14, weight: .semibold)).foregroundStyle(Theme.ink2)
                    SecureField("비밀번호", text: $pw)
                        .focused($focused)
                        .textContentType(.password)
                        .submitLabel(.go)
                        .onSubmit { enter() }
                        .padding(.horizontal, 12)
                        .frame(height: 48)
                        .background(RoundedRectangle(cornerRadius: 4).fill(Theme.paper))
                        .overlay(RoundedRectangle(cornerRadius: 4).stroke(Theme.line, lineWidth: 1.5))
                    Text("처음 한 번만 넣으면 이 기기는 계속 기억해요.").font(.system(size: 14)).foregroundStyle(Theme.ink2)
                    if !store.loginError.isEmpty {
                        Text(store.loginError).font(.system(size: 14, weight: .semibold)).foregroundStyle(Theme.warn)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    Button { enter() } label: { Text("들어가기").frame(maxWidth: .infinity) }
                        .buttonStyle(InkButton())
                        .disabled(pw.isEmpty)
                }
                .padding(18)
            }
            .paper()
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
