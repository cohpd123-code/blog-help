// 로그인 화면 (아이폰 V01 G·I1~I5, 웹반영_확정 D10): 로고 + 「먹놀키」 + 「리뷰 초안 도우미」, 아주 옅은 모눈 바탕.
// 모눈은 이 화면에만(스크롤 화면은 시스템 바탕이 관례). '대비 높이기'면 그리지 않는다. 비밀번호는 저장하지 않는다.
import SwiftUI

@MainActor struct LoginScreen: View {
    @EnvironmentObject var store: Store
    @Environment(\.colorSchemeContrast) private var contrast
    @State private var pw = ""
    @FocusState private var focused: Bool

    var body: some View {
        if store.cloud.conf != nil {   // 동기화 회원제 서버: 이메일 로그인·가입·승인 대기 (서버 비밀번호는 접힌 칸에, 관리자 비상용)
            AccountSheet(forced: true)
        } else {
            legacy
        }
    }

    private var legacy: some View {
        ZStack {
            Theme.bg.ignoresSafeArea()
            if contrast != .increased { Grid16().ignoresSafeArea() }
            VStack(alignment: .leading, spacing: 14) {
                VStack(spacing: 8) {
                    Logo(size: 64)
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
                        .foregroundStyle(Theme.warn)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Button { enter() } label: { Text("들어가기").font(.headline).frame(maxWidth: .infinity) }
                    .buttonStyle(.ink)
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

// 로고: 주황 둥근 사각형(두 모드 고정) + 흰 'M' 선 (웹 .brand::before, 40 칸 기준 경로 M12 27V14l8 8 8-8v13)
private struct Logo: View {
    let size: CGFloat

    var body: some View {
        let k: CGFloat = size / 40
        RoundedRectangle(cornerRadius: size * 0.28, style: .continuous)
            .fill(Theme.logo)
            .frame(width: size, height: size)
            .overlay {
                Path { p in
                    p.move(to: CGPoint(x: 12 * k, y: 27 * k))
                    p.addLine(to: CGPoint(x: 12 * k, y: 14 * k))
                    p.addLine(to: CGPoint(x: 20 * k, y: 22 * k))
                    p.addLine(to: CGPoint(x: 28 * k, y: 14 * k))
                    p.addLine(to: CGPoint(x: 28 * k, y: 27 * k))
                }
                .stroke(Color.white, style: StrokeStyle(lineWidth: 3.4 * k, lineCap: .round, lineJoin: .round))
            }
            .accessibilityHidden(true)
    }
}

// 16 간격 모눈, 선 = 글자색 4.5% (웹과 같은 값). 어두운 모드는 Color.primary 가 흰색이라 같은 옅기로 뒤집힌다
private struct Grid16: View {
    var body: some View {
        Canvas { ctx, size in
            var p = Path()
            var x: CGFloat = 0
            while x <= size.width {
                p.move(to: CGPoint(x: x, y: 0))
                p.addLine(to: CGPoint(x: x, y: size.height))
                x += 16
            }
            var y: CGFloat = 0
            while y <= size.height {
                p.move(to: CGPoint(x: 0, y: y))
                p.addLine(to: CGPoint(x: size.width, y: y))
                y += 16
            }
            ctx.stroke(p, with: .color(Color.primary.opacity(0.045)), lineWidth: 1)
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}
