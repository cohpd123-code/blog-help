// 기기 간 동기화·회원 화면 (웹 sync.js acctView·syncLineHtml·goneBox 와 같은 문구, iOS 기본 Form 시트).
// 로그인 / 가입 / 승인 대기 / 내 계정. 관리 화면은 웹에만. 비밀번호는 저장·출력하지 않는다.
import SwiftUI

/// ⋯ → [로그인·가입]·[내 계정] 창. forced = 서버가 로그인을 요구하는 전체 화면(LoginScreen) 안 (닫기 없음, 서버 비밀번호 비상용)
@MainActor struct AccountSheet: View {
    @EnvironmentObject var store: Store
    var forced = false
    @State private var email = ""
    @State private var pw = ""
    @State private var pw2 = ""
    @State private var name = ""
    @State private var code = ""
    @State private var serverPw = ""
    @State private var logoutAsk = false

    init(forced: Bool = false) { self.forced = forced }   // @State private 가 있어 자동 init 이 파일 밖에서 안 보여서

    private var mode: String { store.cloud.mode }

    private var title: String {
        switch mode {
        case "up": return "가입하기"
        case "wait": return "승인 기다리는 중"
        case "me": return "내 계정"
        default: return "먹놀키 로그인"
        }
    }

    var body: some View {
        NavigationStack {
            Form {
                switch mode {
                case "up": signUpForm
                case "wait": waitForm
                case "me": meForm
                default: signInForm
                }
                if !store.cloud.formErr.isEmpty {
                    Section {
                        Label(store.cloud.formErr, systemImage: "exclamationmark.triangle.fill")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(Theme.warn)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
            .disabled(store.cloud.working)
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if !forced {
                    ToolbarItem(placement: .cancellationAction) { Button("닫기") { store.cloud.open = false } }
                }
                if store.cloud.working {
                    ToolbarItem(placement: .confirmationAction) { ProgressView() }
                }
            }
            .overlay(alignment: .top) { ToastView() }
            .alert("로그아웃할까요?", isPresented: $logoutAsk) {
                Button("로그아웃", role: .destructive) {
                    Task {
                        await store.signOut()
                        if !forced { store.cloud.open = false }
                    }
                }
                Button("취소", role: .cancel) {}
            } message: {
                Text("이 기기의 글은 그대로 남아요.")
            }
        }
        .tint(Theme.ink)   // 시트라 강조색을 직접 건다
        .interactiveDismissDisabled(store.cloud.ask != nil || store.cloud.working)
        .alert(Text(verbatim: store.cloud.ask?.title ?? ""), isPresented: askShown, presenting: store.cloud.ask) { a in
            Button(a.yes) { store.answer(true) }
            Button("취소", role: .cancel) { store.answer(false) }
        } message: { a in
            Text(verbatim: a.text)
        }
        .onDisappear { store.answer(false) }   // 창이 닫히면 묻던 것은 [취소]로 (맞추기가 멈춰 있지 않게)
    }

    // 버튼으로만 닫는다 (답은 answer 가 정함)
    private var askShown: Binding<Bool> {
        Binding(get: { store.cloud.ask != nil }, set: { _ in })
    }

    private func go(_ m: String) {
        store.cloud.formErr = ""
        store.cloud.mode = m
    }

    // ---------- 로그인 ----------
    @ViewBuilder private var signInForm: some View {
        Section {
            TextField("이메일", text: $email)
                .keyboardType(.emailAddress)
                .textContentType(.username)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
            SecureField("비밀번호", text: $pw)
                .textContentType(.password)
        }
        Section {
            Button { Task { await store.signIn(email, pw) } } label: { Text("로그인").fontWeight(.semibold) }
                .disabled(Rules.jsTrim(email).isEmpty || pw.isEmpty)
        } footer: {
            Text("처음이면 아래 [가입하기]를 눌러 주세요. 비밀번호를 잊었으면 관리자에게 임시 비밀번호를 받으세요.")
        }
        Section {
            Button("가입하기") { go("up") }
        }
        if forced {
            Section {
                DisclosureGroup("서버 비밀번호로 들어가기 (관리자 비상용)") {
                    SecureField("서버 비밀번호", text: $serverPw)
                        .textContentType(.password)
                    Button("들어가기") { store.login(serverPw) }
                        .disabled(serverPw.isEmpty)
                    if !store.loginError.isEmpty {
                        Text(store.loginError).font(.subheadline).foregroundStyle(Theme.warn)
                    }
                }
            }
        }
    }

    // ---------- 가입 ----------
    @ViewBuilder private var signUpForm: some View {
        Section {
            TextField("이메일 (로그인 아이디)", text: $email)
                .keyboardType(.emailAddress)
                .textContentType(.username)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
            SecureField("비밀번호 (8자 이상)", text: $pw)
                .textContentType(.newPassword)
            SecureField("비밀번호 확인", text: $pw2)
                .textContentType(.newPassword)
            TextField("이름 (관리자에게 보일 이름)", text: $name)
                .onChange(of: name) { if name.count > 30 { name = String(name.prefix(30)) } }
            TextField("초대 코드 (있으면) 예) K7M2-QX9P", text: $code)
                .textInputAutocapitalization(.characters)
                .autocorrectionDisabled()
        } footer: {
            Text("초대 코드가 있으면 바로 쓸 수 있어요. 없으면 관리자가 승인한 뒤 쓸 수 있어요.\n메일은 보내지 않아요 — 이메일은 아이디로만 써요. 비밀번호를 잊으면 관리자에게 임시 비밀번호를 받아요.\n글과 줄인 사진은 운영자의 수파베이스에 보관되고, **관리자는 관리 화면에서 모든 회원의 글을 볼 수 있어요.**")
        }
        Section {
            Button {
                Task { await store.signUp(email: email, pw: pw, pw2: pw2, name: name, code: code) }
            } label: { Text("가입하기").fontWeight(.semibold) }
                .disabled(Rules.jsTrim(email).isEmpty || pw.isEmpty)
        }
        Section {
            Button("이미 가입했으면 로그인") { go("in") }
        }
    }

    // ---------- 승인 대기 ----------
    @ViewBuilder private var waitForm: some View {
        Section {
            Text("**가입 요청을 보냈어요.** 관리자가 승인하면 쓸 수 있어요.")
            if let s = store.cloud.me?.status, s != "pending", s != "approved" {
                Text("**이 계정은 지금 쓸 수 없어요.** 관리자에게 물어봐 주세요.").foregroundStyle(Theme.warn)
            }
            Text(verbatim: store.cloud.auth?.user.email ?? "").font(.subheadline).foregroundStyle(.secondary)
        }
        Section("초대 코드가 있으면") {
            TextField("예) K7M2-QX9P", text: $code)
                .textInputAutocapitalization(.characters)
                .autocorrectionDisabled()
            Button("코드 넣기") { Task { await store.redeem(code) } }
                .disabled(Rules.jsTrim(code).isEmpty)
        }
        Section {
            Button { Task { await store.recheckApproval() } } label: { Text("승인됐는지 다시 확인").fontWeight(.semibold) }
            Button("로그아웃", role: .destructive) { logoutAsk = true }
        }
    }

    // ---------- 내 계정 ----------
    @ViewBuilder private var meForm: some View {
        Section {
            Text(verbatim: (store.cloud.me?.name ?? "") + " · " + (store.cloud.auth?.user.email ?? "")
                 + (store.cloud.me?.role == "admin" ? " · 관리자" : ""))
                .fontWeight(.semibold)
            Text(verbatim: "☁️ " + (store.syncLine(now: Date())?.text ?? ""))
                .font(.subheadline)
                .foregroundStyle(.secondary)
        }
        Section {
            Button("지금 맞추기") { Task { await store.syncButton() } }
            Button("로그아웃", role: .destructive) { logoutAsk = true }
        } footer: {
            Text("로그아웃해도 이 기기의 글은 그대로 남아요 (서버와 주고받기만 멈춰요).")
        }
        Section {
            DisclosureGroup("비밀번호 바꾸기") {
                SecureField("새 비밀번호 (8자 이상)", text: $pw)
                    .textContentType(.newPassword)
                SecureField("새 비밀번호 확인", text: $pw2)
                    .textContentType(.newPassword)
                Button("비밀번호 바꾸기") { Task { await store.changePw(pw, pw2) } }
                    .disabled(pw.isEmpty)
            }
        }
    }
}

/// 목록 맨 위 '☁️ 동기화됨 · 방금' 줄. 누르면 계정 창 (1분마다 '방금 → n분 전' 갱신)
@MainActor struct SyncLineRow: View {
    @EnvironmentObject var store: Store

    var body: some View {
        TimelineView(.periodic(from: .now, by: 60)) { tl in
            Group {
            if let l = store.syncLine(now: tl.date) {
                Button { store.openAccount() } label: {
                    HStack(spacing: 6) {
                        Text(verbatim: "☁️ " + l.text)
                            .font(.footnote)
                            .foregroundStyle(l.warn ? Theme.warn : Color.secondary)
                            .fixedSize(horizontal: false, vertical: true)
                        Spacer(minLength: 0)
                        if l.wait { Text("자세히").font(.footnote.weight(.semibold)) }
                    }
                }
                .accessibilityHint("내 계정 창을 열어요")
            }
            }
        }
    }
}

/// 이 기기에 원본이 없는 사진·영상 자리 (웹 goneBox): 썸네일을 흐리게 + '처음 넣은 기기에 있어요'
@MainActor struct GoneBox: View {
    @EnvironmentObject var store: Store
    let m: MediaItem
    var small = false

    var body: some View {
        ZStack {
            Theme.fill
            if let t = m.thumb, !t.isEmpty {
                FileImage(rel: t, maxSide: small ? 360 : 720).opacity(0.6)
            }
            Text(store.goneMsg(m))
                .font(small ? .caption2 : .subheadline)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 6)
                .padding(.vertical, 4)
                .background(RoundedRectangle(cornerRadius: 6, style: .continuous).fill(.regularMaterial))
                .padding(4)
        }
        .clipped()
    }
}
