// 화면 A — 목록 (확정_V01 2-5, 아이폰 V01 A1~A16). 큰 제목 「먹놀키」, 오른쪽 위 [?]·[⋯] 메뉴,
// 인셋 그룹 List: 서버 실패 줄 → 진행 중 → 발행 완료(접기) → 백업 묶음. 아래 고정 [새 글] (따라하기 new, List 밖)
import SwiftUI
import UniformTypeIdentifiers

@MainActor struct ListScreen: View {
    @EnvironmentObject var store: Store
    @State private var importing = false
    @State private var serverAsk = false
    @State private var serverText = ""
    @State private var igSetup = false

    var body: some View {
        content
            .navigationTitle("먹놀키")
            .navigationBarTitleDisplayMode(.large)
            .toolbar { bar }
            .safeAreaInset(edge: .bottom, spacing: 0) { newButton }
            .overlayPreferenceValue(CoachKey.self) { CoachOverlay(anchors: $0, inSheet: false) }
            .transformPreference(CoachKey.self) { $0 = [:] }   // 위(루트)에서 한 번 더 그리지 않게
            .fileImporter(isPresented: $importing, allowedContentTypes: [.json, .plainText, .data]) { result in
                guard case .success(let url) = result else { return }
                let ok = url.startAccessingSecurityScopedResource()   // Store.restore 가 그 자리에서 바로 읽는다
                store.restore(url)
                if ok { url.stopAccessingSecurityScopedResource() }
            }
            .sheet(isPresented: $igSetup) { IgSetupView().environmentObject(store) }
            .alert("서버 주소", isPresented: $serverAsk) {
                TextField("https://", text: $serverText)
                    .keyboardType(.URL)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                Button("저장") { store.setServer(serverText) }
                Button("취소", role: .cancel) {}
            } message: {
                Text("https:// 로 시작해야 해요. 주소를 그대로 두고 [저장]만 눌러도 다시 연결해 봐요.")
            }
    }

    @ViewBuilder private var content: some View {
        if store.posts.isEmpty {
            VStack(spacing: 0) {
                if store.serverDown {
                    ServerDownBox { askServer() }.padding(16)
                }
                ContentUnavailableView {
                    Label("아직 글이 없어요", systemImage: "square.and.pencil")
                } description: {
                    Text("사진 고르기 → 느낀 점 체크 → 초안 만들기. 글은 이 폰에만 보관돼요.")
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Theme.bg.ignoresSafeArea())
        } else {
            PostList { askServer() }
        }
    }

    @ToolbarContentBuilder private var bar: some ToolbarContent {
        ToolbarItemGroup(placement: .topBarTrailing) {
            Menu {
                Button { store.tour() } label: { Label("따라하기 처음부터", systemImage: "hand.point.up.left") }
                Button { store.openGuide() } label: { Label("사용법 보기", systemImage: "book") }
            } label: {
                Image(systemName: "questionmark.circle")
            }
            .accessibilityLabel("도움말")
            Menu {
                Button { store.backup() } label: { Label("백업 받기", systemImage: "square.and.arrow.up") }
                    .disabled(store.posts.isEmpty)
                Button { importing = true } label: { Label("불러오기", systemImage: "square.and.arrow.down") }
                Button { askServer() } label: { Label("서버 주소", systemImage: "server.rack") }
                Button { igSetup = true } label: {
                    Label(store.igOn ? "인스타 @\(store.igUser)" : "인스타 연결", systemImage: "play.rectangle")
                }
            } label: {
                Image(systemName: "ellipsis.circle")
            }
            .accessibilityLabel("메뉴")
        }
    }

    private var newButton: some View {
        Button { store.newPost() } label: {
            Label("새 글 — 사진부터 고르기", systemImage: "plus")
                .font(.headline)
                .frame(maxWidth: .infinity)
        }
        .buttonStyle(.borderedProminent)
        .buttonBorderShape(.capsule)
        .controlSize(.large)
        .coach("new")
        .padding(.horizontal, 16)
        .padding(.top, 10)
        .padding(.bottom, 8)
        .frame(maxWidth: .infinity)
        .background(.bar)
    }

    private func askServer() {
        serverText = store.server.isEmpty ? API.base.absoluteString : store.server
        serverAsk = true
    }
}

// 서버 연결 실패 안내 (확정_V01 2-2 문구). 글 0개 화면에서 쓰는 카드 모양
private struct ServerDownBox: View {
    let check: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            ServerDownText()
            Button("서버 주소 확인", action: check).buttonStyle(.bordered)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.card))
    }
}

private struct ServerDownText: View {
    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: "wifi.exclamationmark").foregroundStyle(Color.red)
            VStack(alignment: .leading, spacing: 4) {
                Text("서버에 연결하지 못했어요").font(.headline)
                Text("인터넷이 켜져 있는지, 서버 주소가 맞는지 확인해 주세요. 주소를 그대로 두고 [저장]만 눌러도 다시 연결해 봐요.")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .accessibilityElement(children: .combine)
    }
}

// 진행 중(마감 가까운 순) + 발행 완료 n(접기, 진행 중이 0개면 펼친 채 시작) + 백업 묶음
@MainActor private struct PostList: View {
    @EnvironmentObject var store: Store
    let askServer: () -> Void
    @State private var doneOpen: Bool? = nil

    var body: some View {
        let today = Date()
        let doing: [Post] = store.posts.filter { $0.url.isEmpty }.sorted { Rules.byDeadline($0, $1, today: today) }
        let done: [Post] = store.posts.filter { !$0.url.isEmpty }.sorted { ($0.doneAt ?? 0) > ($1.doneAt ?? 0) }
        let open: Bool = doneOpen ?? doing.isEmpty
        List {
            if store.serverDown {
                Section {
                    ServerDownText()
                    Button("서버 주소 확인", action: askServer)
                }
            }
            if !doing.isEmpty {
                Section {
                    ForEach(doing) { p in row(p) }
                } header: {
                    countHeader("진행 중", doing.count)
                }
            }
            if !done.isEmpty {
                Section {
                    if open { ForEach(done) { p in row(p) } }
                } header: {
                    Button { withAnimation { doneOpen = !open } } label: {
                        HStack(spacing: 6) {
                            Text("발행 완료")
                            Image(systemName: "chevron.right")
                                .font(.footnote.weight(.semibold))
                                .rotationEffect(.degrees(open ? 90 : 0))
                            Spacer()
                            Text("\(done.count)").monospacedDigit()
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("발행 완료 \(done.count)개")
                    .accessibilityValue(open ? "펼침" : "접힘")
                }
            }
            BackupSection()
        }
        .listStyle(.insetGrouped)
    }

    private func countHeader(_ title: String, _ n: Int) -> some View {
        HStack {
            Text(title)
            Spacer()
            Text("\(n)").monospacedDigit()
        }
    }

    // 줄 누르면 열기(오른쪽 꺾쇠는 시스템이 그림), 왼쪽으로 밀면 [지우기] → 루트 확인창
    private func row(_ p: Post) -> some View {
        NavigationLink(value: p.id) { PostRow(post: p) }
            .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                Button { askDelete(p) } label: { Label("지우기", systemImage: "trash") }
                    .tint(Color.red)
            }
    }

    private func askDelete(_ p: Post) {
        let s: Store = store
        let id: String = p.id
        store.confirm = ConfirmMsg(text: "'\(Rules.titleOf(p))' 글을 이 기기에서 지울까요? 되살릴 수 없어요.", yes: "지우기", danger: true) {
            Task { @MainActor in s.removeNow(id) }
        }
    }
}

// 목록 한 줄: 썸네일 48 + 유형 점 · 제목 · 회색 한 줄 · 안내 한 줄(오류면 빨간 줄) · D-day 캡슐
@MainActor private struct PostRow: View {
    let post: Post

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            thumb
            VStack(alignment: .leading, spacing: 3) {
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    Text(Rules.titleOf(post)).font(.headline).lineLimit(1)
                    Spacer(minLength: 4)
                    if let d = Rules.dday(post, today: Date()) { DdayTag(n: d) }
                }
                Text(meta).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                note
            }
        }
        .padding(.vertical, 4)
    }

    private var thumb: some View {
        let m: MediaItem? = post.media.first
        let rel: String? = m.flatMap { $0.thumb ?? ($0.kind == "사진" ? $0.file : nil) }
        return ZStack {
            Theme.fill
            if rel != nil {
                FileImage(rel: rel, maxSide: 144)
            } else {
                Image(systemName: "photo").foregroundStyle(.secondary)
            }
        }
        .frame(width: 48, height: 48)
        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
        .overlay(alignment: .bottomLeading) {
            Circle().fill(Theme.typeColor(post.info["유형"])).frame(width: 8, height: 8)
                .overlay(Circle().stroke(Color.white, lineWidth: 1.5))
                .offset(x: -2, y: 2)
        }
        .accessibilityHidden(true)
    }

    // '인스타 · 체험단 · 리뷰노트 · 사진 8장'
    private var meta: String {
        let t = post.info["유형"], plat = post.info["플랫폼"]
        let head: String = Rules.isReels(post) ? "인스타 · " : ""
        let site: String = t == "체험단" && !plat.isEmpty ? " · \(plat)" : ""
        return "\(head)\(t)\(site) · 사진 \(post.media.count)장"
    }

    @ViewBuilder private var note: some View {
        if !post.error.isEmpty {
            Label("오류가 났어요 — 열어서 확인", systemImage: "exclamationmark.circle.fill")
                .font(.footnote.weight(.semibold))
                .foregroundStyle(Color.red)
                .lineLimit(1)
        } else if post.job != nil {
            HStack(spacing: 6) {
                ProgressView().controlSize(.mini)
                Text(boldText(Rules.trackNote(post))).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
            }
        } else {
            Text(boldText(Rules.trackNote(post))).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
        }
    }
}

// 마감 표시: n<0 '마감 지남'(빨간 바탕 흰 글자), 0 'D-day', 그 밖 'D-n'(연빨강 바탕 빨간 글자)
private struct DdayTag: View {
    let n: Int

    var body: some View {
        let late = n < 0
        Text(late ? "마감 지남" : n == 0 ? "D-day" : "D-\(n)")
            .font(.caption.weight(.bold))
            .monospacedDigit()
            .foregroundStyle(late ? Color.white : Color.red)
            .padding(.horizontal, 8)
            .padding(.vertical, 3)
            .background(Capsule().fill(late ? Color.red : Color.red.opacity(0.12)))
    }
}

// 목록 맨 아래 백업 묶음. 한 번도 안 했거나 30일 넘었으면 노란 바탕 (확정_V01 2-5)
@MainActor private struct BackupSection: View {
    @EnvironmentObject var store: Store

    var body: some View {
        let stale: Bool = days.map { $0 >= 30 } ?? true
        let bg: Color? = stale ? Color.yellow.opacity(0.18) : nil
        Section {
            VStack(alignment: .leading, spacing: 6) {
                Text("글은 이 폰에만 있어요. 가끔 [백업 받기]로 파일을 받아 카톡 '나에게 보내기'로 보관하세요. 사진은 백업에 들어가지 않아요.")
                    .font(.subheadline)
                    .fixedSize(horizontal: false, vertical: true)
                Text(lastLine).font(.footnote).foregroundStyle(stale ? Color.primary : Color.secondary)
            }
            .padding(.vertical, 4)
            .listRowBackground(bg)
            Button { store.backup() } label: { Label("백업 받기", systemImage: "square.and.arrow.up") }
                .disabled(store.posts.isEmpty)
                .listRowBackground(bg)
        } header: {
            Text("백업")
        }
    }

    // 마지막 백업이 며칠 전인지 (없으면 nil)
    private var days: Int? {
        guard let ms = store.lastBackup, ms > 0 else { return nil }
        let cal = Rules.calendar()
        let then = cal.startOfDay(for: Date(timeIntervalSince1970: Double(ms) / 1000))
        return cal.dateComponents([.day], from: then, to: cal.startOfDay(for: Date())).day ?? 0
    }

    private var lastLine: String {
        guard let d = days else { return "아직 백업한 적 없어요" }
        return d <= 0 ? "마지막 백업: 오늘" : "마지막 백업: \(d)일 전"
    }
}
