// 화면 A — 목록 (확정_V01 2-5, 아이폰 V01 A1~A16). 큰 제목 「먹놀키」, 오른쪽 위 [?]·[⋯] 메뉴,
// 인셋 그룹 List: 서명 만료·새 버전 카드 → 서버 실패 카드 → 진행 중 → 발행 완료(접기) → 백업 묶음.
// 아래 고정 [새 글] (따라하기 new, List 밖), 휴지통으로 옮긴 뒤 8초는 그 위에 '휴지통으로 옮겼어요 [되돌리기]' 띠.
// 오른쪽 위 [선택] → 시스템 편집 모드로 여러 글 골라 휴지통으로 (2일 뒤 자동 삭제)
import SwiftUI
import UniformTypeIdentifiers

@MainActor struct ListScreen: View {
    @EnvironmentObject var store: Store
    @ScaledMetric private var bottomRoom: CGFloat = 88   // 아래 고정 [새 글] 높이만큼 (글씨가 커지면 같이 커짐)
    @State private var importing = false
    @State private var serverAsk = false
    @State private var serverText = ""
    @State private var instaText = ""
    @State private var editMode: EditMode = ProcessInfo.processInfo.environment["SHOT_PICK"] != nil ? .active : .inactive   // [선택] 으로 여러 글 고르기 (사진·메일 앱과 같은 시스템 편집 모드). SHOT_PICK = 촬영
    @State private var picked: Set<String> = []
    private var editing: Bool { editMode == .active }

    var body: some View {
        content
            .navigationTitle("먹놀키")
            .navigationBarTitleDisplayMode(.large)
            .toolbar { bar }
            .safeAreaInset(edge: .bottom, spacing: 0) { if !editing { newButton } }   // 고르는 중엔 아래 도구 막대(PostList)
            .onChange(of: store.posts.isEmpty) { _, empty in if empty { setEditing(false) } }
            .onAppear { if editing && picked.isEmpty { picked = Set(store.posts.prefix(2).map { $0.id }) } }   // 촬영(SHOT_PICK): 앞 2개 고른 모습
            .overlayPreferenceValue(CoachKey.self) { CoachOverlay(anchors: $0, inSheet: false) }
            .transformPreference(CoachKey.self) { $0 = [:] }   // 위(루트)에서 한 번 더 그리지 않게
            .fileImporter(isPresented: $importing, allowedContentTypes: [.json, .plainText, .data]) { result in
                guard case .success(let url) = result else { return }
                let ok = url.startAccessingSecurityScopedResource()   // Store.restore 가 그 자리에서 바로 읽는다
                store.restore(url)
                if ok { url.stopAccessingSecurityScopedResource() }
            }
            .sheet(isPresented: $store.igSetupOpen) { IgSetupView().environmentObject(store) }
            .sheet(isPresented: Binding(get: { store.monthOpen != nil }, set: { if !$0 { store.monthOpen = nil } })) {
                PerfSheet(ym: store.monthOpen ?? "").environmentObject(store)
            }
            .alert("블로그 글 끝 인스타 안내", isPresented: $store.myInstaOpen) {
                TextField("@내계정", text: $instaText)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                Button("저장") { store.saveMyInsta(instaText) }
                if !store.myInsta.isEmpty { Button("끄기", role: .destructive) { store.myInstaOff() } }
                Button("닫기", role: .cancel) {}
            } message: {
                Text("넣으면 새 블로그 초안 끝에 '🎬 짧은 영상 후기는 인스타에도 올려요 → @내계정' 한 줄이 들어가요. 블로그 독자가 인스타도 팔로우하게 하는 길이에요. 인스타 프로필 링크에는 내 블로그 주소를 넣어 두세요.")
            }
            .alert("서버 주소", isPresented: $serverAsk) {
                TextField("https://", text: $serverText)
                    .keyboardType(.URL)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                Button("저장") { store.setServer(serverText) }
                Button("취소", role: .cancel) {}
            } message: {
                Text("https:// 로 시작해야 해요.")
            }
    }

    @ViewBuilder private var content: some View {
        if store.posts.isEmpty && store.bin.isEmpty {
            VStack(spacing: 0) {
                VStack(spacing: 12) {
                    if store.syncShown { SyncLineRow() }
                    TopCards()
                    if store.serverDown { ServerDownCard { askServer() } }
                }
                .padding(.horizontal, 16)
                .padding(.top, 8)
                ContentUnavailableView {
                    Label("아직 글이 없어요", systemImage: "photo.on.rectangle.angled")
                } description: {
                    Text("사진 고르기 → 느낀 점 체크 → 초안 만들기. 글은 이 폰에만 보관돼요.")
                } actions: {
                    ConnectRow()   // 메뉴 밖 [인스타 연결]·☁️ 계정 (웹 .backup 줄)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Theme.bg.ignoresSafeArea())
        } else {
            PostList(editMode: $editMode, picked: $picked, askServer: { askServer() })
                .contentMargins(.bottom, editing ? 0 : bottomRoom, for: .scrollContent)   // 마지막 카드가 [새 글] 버튼에 가려지지 않게
        }
    }

    @ToolbarContentBuilder private var bar: some ToolbarContent {
        if editing {
            ToolbarItem(placement: .topBarTrailing) {
                Button { setEditing(false) } label: { Text("완료").bold() }
            }
        } else {
        ToolbarItemGroup(placement: .topBarTrailing) {
            Menu {
                Button { store.tour() } label: { Label("따라하기 처음부터", systemImage: "hand.point.up.left") }
                Button { store.openGuide() } label: { Label("사용법 보기", systemImage: "book") }
            } label: {
                Image(systemName: "questionmark.circle")
            }
            .accessibilityLabel("도움말")
            Menu {   // ⋯ 더 보기 (웹 [⋯ 더 보기]와 같은 항목·이름, 평가 V02 T6). [인스타 연결](연결 전)·☁️ 계정은 메뉴 밖 ConnectRow
                Section {
                    Button { store.backup() } label: { Label("백업 받기", systemImage: "square.and.arrow.up") }
                        .disabled(store.posts.isEmpty)
                    Button { importing = true } label: { Label("불러오기", systemImage: "square.and.arrow.down") }
                    if store.igOn {
                        Button { store.igSetupOpen = true } label: { Label("인스타 @\(store.igUser)", systemImage: "play.rectangle") }
                    }
                    Button { store.myStyleOpen = true } label: {
                        Label(store.myStyle.isEmpty ? "내 말투 배우기" : "내 말투 ✓", systemImage: "text.quote")
                    }
                    Button {
                        instaText = !store.myInsta.isEmpty ? store.myInsta : (store.igOn ? "@" + store.igUser : "")
                        store.myInstaOpen = true
                    } label: {
                        Label(store.myInsta.isEmpty ? "글 끝 인스타 안내" : "글 끝 \(store.myInsta)", systemImage: "link")
                    }
                }
                Section {
                    Toggle(isOn: $store.dark) { Label("다크모드", systemImage: "moon") }
                    Button { askServer() } label: { Label("서버 주소", systemImage: "server.rack") }
                }
                Section {
                    if AppInfo.sideloaded {   // SideStore 설치본만 (앱스토어·TestFlight 는 스토어가 업데이트)
                        Button { store.checkUpdate(manual: true) } label: { Label("업데이트 확인", systemImage: "arrow.triangle.2.circlepath") }
                        Button { store.addSource() } label: { Label("업데이트 받는 곳 추가", systemImage: "plus.app") }
                    }
                    Button { store.openPrivacy() } label: { Label("개인정보 처리방침", systemImage: "hand.raised") }
                    if !RulesJS.ready { Text("규칙 엔진 꺼짐 · 예전 규칙으로 동작") }   // 3.7 웹 rules.js (켜져 있으면 숨김)
                }
            } label: {
                Image(systemName: "ellipsis.circle")
            }
            .accessibilityLabel("더 보기")
            if !store.posts.isEmpty {   // 맨 오른쪽: 고르는 중엔 같은 자리가 [완료]
                Button("선택") { setEditing(true) }
                    .accessibilityHint("여러 글을 골라 한꺼번에 휴지통으로 옮겨요")
            }
        }
        }
    }

    private func setEditing(_ on: Bool) {
        withAnimation { editMode = on ? .active : .inactive }
        if !on { picked = [] }
    }

    private var newButton: some View {
        VStack(spacing: 0) {
            if !store.binned.isEmpty { UndoBar().padding(.horizontal, 16).padding(.bottom, 8) }
            Button { store.newPost() } label: {
                Label("새 글 쓰기", systemImage: "plus")
                    .font(.headline)
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.ink)
            .controlSize(.large)
            .coach("new")
            .padding(.horizontal, 16)
            .padding(.top, 10)
            .padding(.bottom, 8)
            .frame(maxWidth: .infinity)
            .background(.bar)
        }
        .animation(.easeOut(duration: 0.2), value: store.binned)
    }

    private func askServer() {
        serverText = store.server.isEmpty ? API.base.absoluteString : store.server
        serverAsk = true
    }
}

// 서버 연결 실패 카드 (고도화안 P0-1): 주 버튼 [다시 연결](확인 중엔 '연결하는 중…' 꺼짐) + 글자 버튼 [서버 주소]
@MainActor private struct ServerDownCard: View {
    @EnvironmentObject var store: Store
    let askServer: () -> Void

    var body: some View {
        ListCard(icon: "wifi.exclamationmark", iconColor: Theme.warn, title: "서버에 연결하지 못했어요",
                 lines: ["무료 서버가 잠들어 있으면 깨는 데 1분쯤 걸려요. 인터넷이 켜져 있는지 확인하고 [다시 연결]을 눌러 주세요."]) {
            Button { store.reconnect() } label: {
                HStack(spacing: 6) {
                    if store.reconnecting { ProgressView().controlSize(.small).tint(Theme.onInk) }
                    Text(store.reconnecting ? "연결하는 중…" : "다시 연결")
                }
            }
            .buttonStyle(.ink)
            .disabled(store.reconnecting)
            Button("서버 주소", action: askServer).buttonStyle(.borderless).frame(minHeight: 44)
        }
    }
}

// 진행 중(마감 가까운 순) + 발행 완료 n(접기) + 휴지통 n(접기) + 백업 묶음.
// [선택] 중엔 글 묶음만 남기고 시스템 체크(EditMode, 사진·메일 앱 방식)로 여러 개 골라 아래 [휴지통으로]
@MainActor private struct PostList: View {
    @EnvironmentObject var store: Store
    @Binding var editMode: EditMode
    @Binding var picked: Set<String>
    let askServer: () -> Void
    @State private var doneOpen: Bool? = nil

    var body: some View {
        let today = Date()
        let doing: [Post] = store.posts.filter { $0.url.isEmpty }.sorted { Rules.byDeadline($0, $1, today: today) }
        let done: [Post] = store.posts.filter { !$0.url.isEmpty }.sorted { ($0.doneAt ?? 0) > ($1.doneAt ?? 0) }
        let open: Bool = doneOpen ?? doing.isEmpty
        let editing: Bool = editMode == .active
        let shown: Set<String> = Set((doing + (open ? done : [])).map { $0.id })   // 지금 보이는 글만 (접은 묶음 안 글은 빼고)
        let chosen: Set<String> = picked.intersection(shown)
        let all: Bool = !shown.isEmpty && chosen.count == shown.count
        let sel: Binding<Set<String>>? = editing ? $picked : nil
        List(selection: sel) {
            if !editing {
                if store.syncShown { Section { SyncLineRow() } }   // ☁️ 동기화됨 · 방금 (웹 syncLine)
                if store.update != nil || store.expireDays != nil || store.serverDown || store.tooOld {
                    Section {
                        VStack(spacing: 12) {
                            TopCards()
                            if store.serverDown { ServerDownCard(askServer: askServer) }
                        }
                    }
                    .listRowInsets(EdgeInsets())
                    .listRowBackground(Color.clear)
                }
                if !done.isEmpty { Section { RhythmBoard() } }   // G-02 발행 리듬 (발행한 글이 있을 때만)
            }
            if !doing.isEmpty {
                Section {
                    ForEach(doing) { p in row(p, editing) }
                } header: {
                    HStack {
                        Text("진행 중")
                        Spacer()
                        Text("\(doing.count)").monospacedDigit()
                    }
                }
            }
            if !done.isEmpty {
                Section {
                    if open { ForEach(done) { p in row(p, editing) } }
                } header: {
                    FoldHeader(title: "발행 완료", n: done.count, open: open) { withAnimation { doneOpen = !open } }
                }
            }
            if !editing {
                if !store.bin.isEmpty { BinSection() }
                BackupSection()
            }
        }
        .listStyle(.insetGrouped)
        .environment(\.editMode, $editMode)
        .toolbar {
            if editing {
                ToolbarItem(placement: .topBarLeading) {
                    Button(all ? "선택 해제" : "모두 선택") { picked = all ? [] : shown }
                }
                ToolbarItemGroup(placement: .bottomBar) {
                    Text(chosen.isEmpty ? "글을 골라 주세요" : "\(chosen.count)개 골랐어요")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                    Spacer()
                    Button { trash(Array(chosen)) } label: {
                        Label("휴지통으로", systemImage: "trash").labelStyle(.titleAndIcon)
                    }
                    .tint(Theme.warn)
                    .disabled(chosen.isEmpty)
                    .accessibilityLabel("고른 글 \(chosen.count)개 휴지통으로 옮기기")
                }
            }
        }
    }

    // 평소: 누르면 열기 + 왼쪽으로 밀면 [휴지통으로](확인 없이, 아래 띠로 되돌리기). 고르는 중: 체크만 (화면 이동 없음)
    @ViewBuilder private func row(_ p: Post, _ editing: Bool) -> some View {
        if editing {
            PostRow(post: p)
                .accessibilityElement(children: .combine)
                .tag(p.id)
        } else {
            NavigationLink(value: p.id) { PostRow(post: p) }
                .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                    Button(role: .destructive) { store.toBin([p.id]) } label: { Label("휴지통으로", systemImage: "trash") }
                }
                .tag(p.id)
        }
    }

    // 초안 만드는 중인 글이 섞였을 때만 확인 (웹 pickTrash 와 같게)
    private func trash(_ ids: [String]) {
        let s: Store = store
        let em = $editMode, pk = $picked
        let go: () -> Void = {
            Task { @MainActor in
                withAnimation { em.wrappedValue = .inactive }
                pk.wrappedValue = []
                s.toBin(ids)
            }
        }
        if ids.contains(where: { s.post($0)?.job != nil }) {
            store.confirm = ConfirmMsg(text: "초안을 만드는 중인 글이 있어요. 그래도 휴지통으로 옮길까요?", yes: "휴지통으로", danger: true, action: go)
        } else {
            go()
        }
    }
}

// 접는 묶음 머리 (발행 완료·휴지통 공통): '제목 ›   n'
private struct FoldHeader: View {
    let title: String
    let n: Int
    let open: Bool
    let toggle: () -> Void

    var body: some View {
        Button(action: toggle) {
            HStack(spacing: 6) {
                Text(title)
                Image(systemName: "chevron.right")
                    .font(.footnote.weight(.semibold))
                    .rotationEffect(.degrees(open ? 90 : 0))
                Spacer()
                Text("\(n)").monospacedDigit()
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("\(title) \(n)개")
        .accessibilityValue(open ? "펼침" : "접힘")
    }
}

// 휴지통 (접힌 채 시작): 제목 + '체험단 · 2일 뒤 삭제'. 줄을 누르면 [되살리기]/[지금 지우기] 메뉴,
// 밀기 지름길(오른쪽 = 되살리기, 왼쪽 = 지금 지우기). 맨 아래 [휴지통 비우기]. 영구 삭제만 확인창
@MainActor private struct BinSection: View {
    @EnvironmentObject var store: Store
    @State private var open = ProcessInfo.processInfo.environment["SHOT_BIN"] != nil   // 처음엔 접힘 (촬영만 펼침)

    var body: some View {
        let now: Int = store.nowMs
        Section {
            if open {
                ForEach(store.bin) { p in row(p, now) }
                Button(role: .destructive) { askEmpty() } label: { Text("휴지통 비우기") }
            }
        } header: {
            FoldHeader(title: "휴지통", n: store.bin.count, open: open) { withAnimation { open.toggle() } }
        } footer: {
            if open { Text("지운 글은 2일 뒤 저절로 사라져요. 그 전엔 되살릴 수 있어요.") }
        }
    }

    private func row(_ p: Post, _ now: Int) -> some View {
        let kind: String = p.info["유형"]
        let sub: String = (kind.isEmpty ? "" : kind + " · ") + BinSection.left(p.trashed ?? now, now: now) + " 자동 삭제"
        return Menu {
            Button { store.untrash([p.id]) } label: { Label("되살리기", systemImage: "arrow.uturn.backward") }
            Button(role: .destructive) { askPurge(p) } label: { Label("지금 지우기", systemImage: "trash") }
        } label: {
            VStack(alignment: .leading, spacing: 3) {
                Text(Rules.titleOf(p)).font(.body).foregroundStyle(.secondary).lineLimit(2)
                Text(verbatim: sub).font(.footnote).foregroundStyle(.secondary)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
        }
        .swipeActions(edge: .leading) {
            Button { store.untrash([p.id]) } label: { Label("되살리기", systemImage: "arrow.uturn.backward") }
                .tint(Theme.ink)
        }
        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
            // role: .destructive 를 쓰면 확인창에서 [취소]해도 줄이 먼저 사라졌다 돌아와서, 색만 빨강
            Button { askPurge(p) } label: { Label("지금 지우기", systemImage: "trash") }
                .tint(Theme.warn)
        }
        .accessibilityHint("두 번 눌러 되살리거나 지금 지울 수 있어요")
    }

    // 웹 trashHtml left(): 남은 시간을 올림, 24시간 넘으면 일 단위
    static func left(_ trashed: Int, now: Int) -> String {
        let ms = Double(trashed + Store.binMs - now)
        let hr = max(1, Int((ms / 3_600_000).rounded(.up)))
        return hr > 24 ? "\(Int((Double(hr) / 24).rounded(.up)))일 뒤" : "\(hr)시간 뒤"
    }

    private func askPurge(_ p: Post) {
        let s: Store = store
        let id: String = p.id
        store.confirm = ConfirmMsg(text: "'\(Rules.titleOf(p))' 글을 지금 지울까요? 되살릴 수 없어요.", yes: "지금 지우기", danger: true) {
            Task { @MainActor in s.purge([id]) }
        }
    }

    private func askEmpty() {
        let s: Store = store
        let ids = Set(store.bin.map { $0.id })
        store.confirm = ConfirmMsg(text: "휴지통의 글 \(ids.count)개를 모두 지울까요? 되살릴 수 없어요.", yes: "모두 지우기", danger: true) {
            Task { @MainActor in s.purge(ids) }
        }
    }
}

// 목록 한 줄 (P1-6, 웹 card): 테이프(글 종류) + 회색 채널·사이트 · 오른쪽 D-day 배지만 / 썸네일 56 + 제목 2줄 + 「분야 · 사진 N장」 /
// '4/6 검사' + 막대 하나 (6단계 칸은 글 화면 머리에만). 아주 큰 글씨면 썸네일 위·글자 아래
@MainActor private struct PostRow: View {
    @Environment(\.dynamicTypeSize) private var dts
    let post: Post

    var body: some View {
        let layout: AnyLayout = dts.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8))
            : AnyLayout(HStackLayout(alignment: .top, spacing: 12))
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .center, spacing: 8) {
                TapeLabel(post.info["유형"])
                Text(verbatim: chan).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
                Spacer(minLength: 8)
                if let d = Rules.dday(post, today: Date()) { DdayBadge(n: d) }
                ViewsBadge(post: post)
            }
            layout {
                thumb
                VStack(alignment: .leading, spacing: 3) {
                    Text(Rules.titleOf(post)).font(.headline).lineLimit(2)
                    note
                }
            }
            ProgressMini(post: post)
        }
        .padding(.vertical, 6)
    }

    private var thumb: some View {
        let m: MediaItem? = post.media.first
        let rel: String? = m.flatMap { $0.thumb ?? ($0.kind == "사진" ? $0.file : nil) }
        return ZStack {
            Theme.fill
            if rel != nil {
                FileImage(rel: rel, maxSide: 168)
            } else {
                Image(systemName: "photo").foregroundStyle(.secondary)
            }
        }
        .frame(width: 56, height: 56)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        .accessibilityHidden(true)
    }

    // '인스타 · 리뷰노트 · 발행 완료' (채널은 테이프가 아니라 회색 글자, 확정 D3)
    private var chan: String {
        let plat = post.info["플랫폼"]
        let site: String = post.info["유형"] == "체험단" && !plat.isEmpty ? " · \(plat)" : ""
        return (Rules.isReels(post) ? "인스타" : "블로그") + site + (post.url.isEmpty ? "" : " · 발행 완료")
    }

    // 「분야 · 사진 N장」 (분야가 없으면 사진 수만). 할 일 안내는 글 화면 머리에서
    private var line: AttributedString {
        let area = Rules.areaOf(post.info)
        return AttributedString((area.isEmpty ? "" : area + " · ") + "사진 \(post.media.count)장")
    }

    @ViewBuilder private var note: some View {
        if !post.error.isEmpty {
            Label("오류가 났어요 — 열어서 확인", systemImage: "exclamationmark.circle.fill")
                .font(.footnote.weight(.semibold))
                .foregroundStyle(Theme.warn)
                .lineLimit(2)
        } else if post.job != nil {
            HStack(spacing: 6) {
                ProgressView().controlSize(.mini).tint(Theme.brand)
                Text(line).font(.footnote).foregroundStyle(.secondary).lineLimit(2)
            }
        } else {
            Text(line).font(.footnote).foregroundStyle(.secondary).lineLimit(2)
        }
    }
}

// 목록 맨 아래 백업 묶음. 한 번도 안 했거나 7일 넘었으면 노란 바탕 (고도화안 P0-5, 예전 30일)
@MainActor private struct BackupSection: View {
    @EnvironmentObject var store: Store

    var body: some View {
        let stale: Bool = days.map { $0 >= 7 } ?? true
        let bg: Color? = stale ? Color.yellow.opacity(0.18) : nil
        Section {
            VStack(alignment: .leading, spacing: 6) {
                Text(store.storeHint)   // 동기화 중이면 '내 계정에도 보관돼…' (웹 storeHint)
                    .font(.subheadline)
                    .fixedSize(horizontal: false, vertical: true)
                Text(lastLine).font(.footnote).foregroundStyle(stale ? Color.primary : Color.secondary)
                Text(store.autoBackupLine).font(.footnote).foregroundStyle(.secondary)   // 3.6 S-02 (예전엔 ⋯ 메뉴 안)
                ConnectRow().padding(.top, 4)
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

// 목록 맨 위 카드 묶음: 서명 만료(노랑) → 새 버전. SideStore 설치본에서만 값이 생긴다 (촬영 모드는 견본)
@MainActor private struct TopCards: View {
    @EnvironmentObject var store: Store

    var body: some View {
        if store.tooOld && store.update == nil {   // F-02 (새 버전 카드가 있으면 그 카드에 한 줄로)
            ListCard(icon: "exclamationmark.arrow.triangle.2.circlepath", iconColor: Theme.warn, title: "앱을 업데이트해 주세요",
                     lines: ["지금 앱은 서버와 맞지 않아 일부 기능이 안 될 수 있어요. "
                             + (AppInfo.sideloaded ? "SideStore → My Apps 에서 먹놀키를 업데이트해 주세요." : "앱스토어(또는 TestFlight)에서 업데이트해 주세요.")],
                     bg: Color.yellow.opacity(0.22)) {
                if AppInfo.sideloaded {
                    Button("SideStore 열기") { store.openSideStore("SideStore 앱을 열어 [My Apps]에서 먹놀키를 업데이트해 주세요") }
                        .buttonStyle(.bordered)
                        .buttonBorderShape(.capsule)
                        .controlSize(.large)
                }
            }
        }
        if let n = store.expireDays {
            ListCard(icon: "clock.badge.exclamationmark", iconColor: Color.orange, title: "\(n)일 뒤 앱 서명이 끝나요",
                     lines: ["① 백업 받기 (혹시 몰라서)",
                             "② 와이파이에서 LocalDevVPN 을 열어 [Connect]",
                             "③ SideStore → My Apps → 먹놀키 옆 남은 날 단추(예: 3 DAYS) — 7 DAYS 로 바뀌면 끝",
                             "앱이 안 열려도 지우지 마세요. ②·③ 만 하면 다시 열리고 글도 그대로예요."],
                     bg: Color.yellow.opacity(0.22)) {
                Button { store.backup() } label: { Label("백업 받기", systemImage: "square.and.arrow.up") }
                    .buttonStyle(.bordered)
                    .buttonBorderShape(.capsule)
                    .controlSize(.large)
                    .disabled(store.posts.isEmpty)
                Button("SideStore 열기") { store.openSideStore("LocalDevVPN 을 [Connect] 한 뒤 SideStore → My Apps 에서 먹놀키 옆 남은 날 단추(예: 3 DAYS)를 눌러 주세요") }
                    .buttonStyle(.borderless)
                    .frame(minHeight: 44)
            }
        }
        if let u = store.update {
            ListCard(icon: "arrow.down.app", iconColor: Theme.ink, title: "새 버전 \(u.name)이 나왔어요",
                     lines: (store.tooOld ? ["지금 앱은 서버와 맞지 않아 일부 기능이 안 될 수 있어요. 업데이트해 주세요"] : [])
                        + u.notes.prefix(3).map { "• " + $0 }, foot: "쓰던 글은 그대로 남아요") {
                Button { store.openSideStore() } label: { Text("SideStore에서 업데이트") }
                    .buttonStyle(.bordered)
                    .buttonBorderShape(.capsule)
                    .controlSize(.large)
                Button("나중에") { store.update = nil }
                    .buttonStyle(.borderless)
                    .frame(minHeight: 44)
            }
        }
    }
}

// 목록 카드 하나: 아이콘 + 굵은 제목 + 설명 줄 + 버튼 줄(넘치면 아래로) + 작은 꼬리말. 큰 글씨에서도 잘리지 않게 줄바꿈
struct ListCard<Buttons: View>: View {
    let icon: String
    let iconColor: Color
    let title: String
    let lines: [String]
    let foot: String
    let bg: Color
    let buttons: Buttons

    init(icon: String, iconColor: Color, title: String, lines: [String], foot: String = "", bg: Color = Theme.card,
         @ViewBuilder buttons: () -> Buttons) {
        self.icon = icon
        self.iconColor = iconColor
        self.title = title
        self.lines = lines
        self.foot = foot
        self.bg = bg
        self.buttons = buttons()
    }

    private var tinted: Bool { bg != Theme.card }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .top, spacing: 10) {
                Image(systemName: icon).foregroundStyle(iconColor).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 4) {
                    Text(verbatim: title).font(.headline).fixedSize(horizontal: false, vertical: true)
                    ForEach(lines.indices, id: \.self) { i in
                        // 색 바탕 카드(노란 만료 카드)는 회색 글자가 어두운 화면에서 묻혀서 본문 색으로
                        Text(verbatim: lines[i]).font(.subheadline).foregroundStyle(tinted ? Color.primary : Color.secondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
            .accessibilityElement(children: .combine)
            Flow(spacing: 12) { buttons }
            if !foot.isEmpty {
                Text(verbatim: foot).font(.footnote).foregroundStyle(tinted ? Color.primary : Color.secondary)
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(bg))
    }
}

// 휴지통으로 옮긴 뒤 8초: '휴지통으로 옮겼어요 [되돌리기]'
@MainActor private struct UndoBar: View {
    @EnvironmentObject var store: Store

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: "trash").foregroundStyle(.secondary).accessibilityHidden(true)
            Text(store.binned.count > 1 ? "글 \(store.binned.count)개를 휴지통으로 옮겼어요" : "휴지통으로 옮겼어요").font(.subheadline.weight(.semibold))
            Spacer(minLength: 8)
            Button("되돌리기") { store.undoBin() }
                .font(.subheadline.weight(.bold))
                .buttonStyle(.borderless)
                .frame(minHeight: 44)
        }
        .padding(.horizontal, 16)
        .background(Capsule().fill(.regularMaterial))
        .shadow(color: Color.black.opacity(0.12), radius: 6, y: 2)
        .transition(.move(edge: .bottom).combined(with: .opacity))
    }
}

// 메뉴 밖 버튼 줄 (웹 .backup 줄, 평가 V02 T6): [인스타 연결](연결 전에만) · [☁️ 로그인·가입 / 내 계정](동기화 서버일 때만). 둘 다 없으면 안 그림
@MainActor private struct ConnectRow: View {
    @EnvironmentObject var store: Store

    var body: some View {
        if !store.igOn || store.cloud.conf != nil {
            HStack(spacing: 8) {
                if !store.igOn { Button("인스타 연결") { store.igSetupOpen = true } }
                if store.cloud.conf != nil {
                    Button(store.cloud.auth == nil ? "☁️ 로그인·가입" : "☁️ 내 계정") { store.openAccount() }
                }
            }
            .buttonStyle(.bordered)
            .buttonBorderShape(.capsule)
        }
    }
}
