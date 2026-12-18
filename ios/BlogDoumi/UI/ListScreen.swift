// 화면 A — 목록 (화면명세 6장, 설계 §5.9·§5.10)
import SwiftUI
import UniformTypeIdentifiers

@MainActor struct ListScreen: View {
    @EnvironmentObject var store: Store
    @State private var importing = false
    @State private var serverAsk = false
    @State private var serverText = ""

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Button { store.newPost() } label: {
                    Label("새 글 — 사진부터 고르기", systemImage: "plus").frame(maxWidth: .infinity)
                }
                .buttonStyle(InkButton())
                .coach("new")
                if store.posts.isEmpty { SampleCard() } else { PostList() }
                backupArea
            }
            .padding(16)
            .frame(maxWidth: 720)
            .frame(maxWidth: .infinity)
        }
        .background(Theme.kraft.ignoresSafeArea())
        .overlayPreferenceValue(CoachKey.self) { CoachOverlay(anchors: $0, inSheet: false) }
        .transformPreference(CoachKey.self) { $0 = [:] }   // 위(루트)에서 한 번 더 그리지 않게
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { bar }
        .toolbarBackground(Theme.ink, for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
        .toolbarColorScheme(.dark, for: .navigationBar)
        .fileImporter(isPresented: $importing, allowedContentTypes: [.json, .plainText, .data]) { result in
            guard case .success(let url) = result else { return }
            let ok = url.startAccessingSecurityScopedResource()   // Store.restore 가 그 자리에서 바로 읽는다
            store.restore(url)
            if ok { url.stopAccessingSecurityScopedResource() }
        }
        .alert("서버 주소", isPresented: $serverAsk) {
            TextField("https://", text: $serverText)
                .keyboardType(.URL)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
            Button("저장") { store.setServer(serverText) }
            Button("취소", role: .cancel) {}
        }
    }

    @ToolbarContentBuilder private var bar: some ToolbarContent {
        ToolbarItem(placement: .principal) {
            HStack(alignment: .firstTextBaseline, spacing: 6) {
                Text("블로그도우미").font(.system(size: 17, weight: .heavy))
                Text("리뷰 초안").font(.system(size: 12)).opacity(0.7)
            }
            .foregroundStyle(Color.white)
        }
        ToolbarItem(placement: .topBarTrailing) {
            HStack(spacing: 14) {
                Button("따라하기") { store.tour() }
                Button("사용법") { store.openGuide() }
            }
            .font(.system(size: 14, weight: .semibold))
            .foregroundStyle(Color.white)
        }
    }

    private var backupArea: some View {
        VStack(alignment: .leading, spacing: 10) {
            Rectangle().fill(Color.clear).frame(height: 1)
                .overlay(Rectangle().stroke(Theme.kraftInk, style: StrokeStyle(lineWidth: 1, dash: [4, 4])))
            HStack(spacing: 8) {
                Button { store.backup() } label: { Label("백업 받기", systemImage: "arrow.down.to.line") }
                    .buttonStyle(LineButton(small: true))
                    .disabled(store.posts.isEmpty)
                Button("불러오기") { importing = true }
                    .buttonStyle(LineButton(small: true))
            }
            Text("글은 이 폰에만 있어요. 가끔 [백업 받기]로 파일을 받아 카톡 '나에게 보내기'로 보관하세요. 사진은 백업에 들어가지 않아요.")
                .font(.system(size: 14))
                .foregroundStyle(Theme.kraftInk)
                .fixedSize(horizontal: false, vertical: true)
            Text(lastBackupLine).font(.system(size: 13)).foregroundStyle(Theme.kraftInk)
            Button("서버 주소") {
                serverText = store.server.isEmpty ? API.base.absoluteString : store.server
                serverAsk = true
            }
            .font(.system(size: 12))
            .foregroundStyle(Theme.kraftInk)
        }
    }

    private var lastBackupLine: String {
        guard let ms = store.lastBackup, ms > 0 else { return "아직 백업한 적 없어요" }
        let cal = Rules.calendar()
        let then = cal.startOfDay(for: Date(timeIntervalSince1970: Double(ms) / 1000))
        let days: Int = cal.dateComponents([.day], from: then, to: cal.startOfDay(for: Date())).day ?? 0
        return days <= 0 ? "마지막 백업: 오늘" : "마지막 백업: \(days)일 전"
    }
}

// 진행 중(마감 가까운 순) + 접는 칸 '발행 완료 n'(진행 중이 0개면 펼친 채 시작)
@MainActor private struct PostList: View {
    @EnvironmentObject var store: Store
    @State private var doneOpen: Bool? = nil

    var body: some View {
        let today = Date()
        let doing: [Post] = store.posts.filter { $0.url.isEmpty }.sorted { Rules.byDeadline($0, $1, today: today) }
        let done: [Post] = store.posts.filter { !$0.url.isEmpty }.sorted { ($0.doneAt ?? 0) > ($1.doneAt ?? 0) }
        VStack(alignment: .leading, spacing: 12) {
            if !doing.isEmpty {
                HStack {
                    Text("진행 중")
                    Spacer()
                    Text("\(doing.count)").font(Theme.mono(15, .bold))
                }
                .font(.system(size: 15, weight: .bold))
                .foregroundStyle(Theme.kraftInk)
                ForEach(doing) { WaybillCard(post: $0) }
            }
            if !done.isEmpty {
                DisclosureGroup(isExpanded: Binding(get: { doneOpen ?? doing.isEmpty }, set: { doneOpen = $0 })) {
                    VStack(spacing: 12) { ForEach(done) { WaybillCard(post: $0) } }.padding(.top, 10)
                } label: {
                    Text("발행 완료 \(done.count)").font(.system(size: 15, weight: .bold)).foregroundStyle(Theme.kraftInk)
                }
                .tint(Theme.kraftInk)
            }
        }
    }
}

// 송장 카드 (누르면 그 글 열기)
@MainActor private struct WaybillCard: View {
    @EnvironmentObject var store: Store
    let post: Post

    var body: some View {
        let t = post.info["유형"]
        let d: Int? = Rules.dday(post, today: Date())
        Button { store.open(post.id) } label: {
            VStack(spacing: 0) {
                Band(bandText, color: Theme.typeColor(t), right: d == nil ? Rules.noOf(post) : "")
                    .overlay(alignment: .trailing) { if let d { DdayTag(n: d).padding(.trailing, 8) } }
                HStack(spacing: 0) {
                    Cell(k: "가게·제품", v: Rules.titleOf(post))
                    Rectangle().fill(Theme.hair).frame(width: 1)
                    Cell(k: "사진", v: "\(post.media.count)장").frame(width: 76)
                }
                .fixedSize(horizontal: false, vertical: true)
                Rectangle().fill(Theme.hair).frame(height: 1)
                Track(post: post).padding(.horizontal, 8).padding(.vertical, 10)
            }
            .paper()
        }
        .buttonStyle(.plain)
    }

    private var bandText: String {
        let t = post.info["유형"], plat = post.info["플랫폼"]
        let head: String = Rules.isReels(post) ? "인스타 · " : ""
        let site: String = t == "체험단" && !plat.isEmpty ? " · \(plat)" : ""
        let tail: String = post.url.isEmpty ? "" : " · 발행 완료"
        return "\(head)\(t)\(site)\(tail)"
    }
}

// 마감 표시: n<0 '마감 지남'(빨간 바탕 흰 글씨), 0 'D-day', 그 밖 'D-n'(흰 바탕 빨간 글씨)
private struct DdayTag: View {
    let n: Int

    var body: some View {
        let late = n < 0
        Text(late ? "마감 지남" : n == 0 ? "D-day" : "D-\(n)")
            .font(Theme.mono(12, .heavy))
            .foregroundStyle(late ? Color.white : Theme.warn)
            .padding(.horizontal, 7)
            .padding(.vertical, 2)
            .background(RoundedRectangle(cornerRadius: 3).fill(late ? Theme.warn : Theme.paper))
    }
}

private struct Cell: View {
    let k: String
    let v: String

    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(k).font(.system(size: 11)).foregroundStyle(Theme.ink3)
            Text(v).font(.system(size: 16, weight: .bold)).foregroundStyle(Theme.ink).lineLimit(1)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 9)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

// 글이 없을 때 견본 카드 (누를 수 없음)
private struct SampleCard: View {
    var body: some View {
        VStack(spacing: 0) {
            Band("견본", color: Theme.ink3, right: "0000-0000")
            HStack(spacing: 0) {
                Cell(k: "가게·제품", v: "사진을 고르면 시작돼요")
                Rectangle().fill(Theme.hair).frame(width: 1)
                Cell(k: "사진", v: "0장").frame(width: 76)
            }
            .fixedSize(horizontal: false, vertical: true)
            Rectangle().fill(Theme.hair).frame(height: 1)
            TrackRow(done: Array(repeating: false, count: Rules.STEPS.count), now: -1, flowing: false, color: Theme.ink3)
                .padding(.horizontal, 8)
                .padding(.vertical, 10)
                .accessibilityHidden(true)
            Text("사진 고르기 → 느낀 점 체크 → 초안 만들기. 글은 이 기기에만 보관돼요.")
                .font(.system(size: 13))
                .foregroundStyle(Theme.ink3)
                .padding(.horizontal, 12)
                .padding(.bottom, 12)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .paper()
        .opacity(0.85)
        .accessibilityLabel("견본")
    }
}
