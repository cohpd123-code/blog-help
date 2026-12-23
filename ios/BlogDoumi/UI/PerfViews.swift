// 8.5 묶음 화면: 목록 위 발행 리듬 보드(G-02) · 성과 보기 창(웹 perfPage + G-03 포트폴리오) · 목록 줄의 조회수 배지(G-01).
// 문구는 웹 rhythmHtml·monthDlg·card 와 같게. 숫자 계산은 Rules(Core) 가 하고 golden 으로 검사한다.
import SwiftUI
import Charts

// ---------- 발행 리듬 보드 (발행한 글이 있을 때만) ----------
@MainActor struct RhythmBoard: View {
    @EnvironmentObject var store: Store

    var body: some View {
        let r = Rules.rhythm(store.posts, now: store.nowMs)
        let last: [(String, String)] = r.last.sorted { $0.value > $1.value }.map { ($0.key, $0.value) }
        VStack(alignment: .leading, spacing: 8) {
            VStack(alignment: .leading, spacing: 2) {   // 평가 V02 3단계: 블로그·릴스 나눠서
                Text(weekLine(r)).font(.subheadline).fixedSize(horizontal: false, vertical: true)
                Text(verbatim: "마지막 블로그 \(ago(r.gapBlog)) · 릴스 \(ago(r.gapReels))").font(.footnote).foregroundStyle(.secondary)
            }
            if r.warnBlog {
                Text("블로그를 2주 넘게 쉬었어요. 짧은 글 하나라도 올리면 블로그 지수가 유지돼요")
                    .font(.subheadline.weight(.semibold)).foregroundStyle(Theme.warn)
                    .fixedSize(horizontal: false, vertical: true)
            } else if r.blog < 2 {
                Text("블로그 주 2편이 목표예요").font(.footnote).foregroundStyle(.secondary)
            }
            Button { store.monthOpen = String(Rules.kst(store.nowMs).prefix(7)) } label: {
                Label("성과 보기", systemImage: "chart.bar")
            }
            .buttonStyle(.bordered)
            .buttonBorderShape(.capsule)
            .controlSize(.large)
            DisclosureGroup {
                Text(verbatim: last.map { a, d in "\(a) \(d.dropFirst(5).replacingOccurrences(of: "-", with: "/"))" }.joined(separator: " · "))
                    .font(.footnote)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .fixedSize(horizontal: false, vertical: true)
            } label: {
                Text("분야별 마지막 발행일").font(.footnote.weight(.semibold)).foregroundStyle(Color.primary).frame(minHeight: 44)
            }
        }
        .padding(.vertical, 4)
        .listRowBackground(r.warnBlog ? Theme.warn.opacity(0.10) : nil)
    }

    private func weekLine(_ r: Rules.Rhythm) -> AttributedString {
        var a = AttributedString("이번 주 블로그\u{00A0}")   // 큰 글씨에서 "릴스"와 "N편"이 갈라지지 않게 (디자인 재검토)
        var b = AttributedString("\(r.blog)편")
        b.inlinePresentationIntent = .stronglyEmphasized
        a.append(b)
        a.append(AttributedString(" · 릴스\u{00A0}"))
        var m = AttributedString("\(r.reels)편")
        m.inlinePresentationIntent = .stronglyEmphasized
        a.append(m)
        return a
    }

    private func ago(_ g: Int?) -> String {   // 웹 rhythmHtml ago
        guard let g = g else { return "없음" }
        return g != 0 ? "\(g)일 전" : "오늘"
    }
}

// ---------- 성과 보기 (웹 perfPage 와 같은 내용): 최근 6개월 자동 집계 + 막대 그래프 + 분석. 계산은 rules.js perf ----------
struct Perf: Decodable {
    struct Month: Decodable, Identifiable {
        let ym: String; let n, blog, reels, views, counted, avg, noViews, picked, reach, saved, shares, apply, coupang, adpost, income: Int; let rate: Int?
        var id: String { ym }
    }
    struct Area: Decodable, Identifiable { let area: String; let n: Int; let avg: Int?; var id: String { area } }
    struct Item: Decodable, Identifiable {
        let id, title, area, type, kind, date: String
        let views, reach, saved, shares, rank: Int?; let x: Double?; let hot: Bool
    }
    let kind: String; let months: [Month]; let areas: [Area]; let posts: [Item]; let typical: Double; let tips: [String]

    /// 엔진이 꺼져 있으면 nil (대체 계산 없음). kind = all · blog · reels
    static func of(_ list: [Post], extra: [String: [String: String]], ym: String, kind: String) -> Perf? {
        RulesJS.raw("perf", [list, extra, ym, 6, kind]).flatMap { try? JSONDecoder().decode(Perf.self, from: Data($0.utf8)) }
    }
}

@MainActor struct PerfSheet: View {
    @EnvironmentObject var store: Store
    let ym: String
    @State private var typed: [String: String] = [:]   // 이번에 고친 칸만 (안 고친 칸은 다른 기기에서 온 값이 바로 보임)
    @State private var statsBusy = false

    var body: some View {
        let kind = store.perfKind
        let r = Perf.of(store.posts, extra: store.monthAll, ym: ym, kind: kind)
        let today = String(Rules.kst(store.nowMs).prefix(7))
        let name = kind == "reels" ? "릴스" : kind == "blog" ? "블로그 글" : "글"
        NavigationStack {
            Form {
                Section {
                    HStack {
                        Button { store.monthOpen = shift(-1) } label: { Image(systemName: "chevron.left") }.accessibilityLabel("이전 달")
                        Spacer()
                        Text(verbatim: "\(ym.prefix(4))년 \(mo(ym))").font(.headline)
                        Spacer()
                        Button { store.monthOpen = shift(1) } label: { Image(systemName: "chevron.right") }.disabled(ym >= today).accessibilityLabel("다음 달")
                    }
                    .buttonStyle(.borderless)
                    Picker("채널", selection: Binding(get: { kind }, set: { store.choosePerfKind($0) })) {
                        Text("전체").tag("all"); Text("블로그").tag("blog"); Text("릴스").tag("reels")
                    }
                    .pickerStyle(.segmented)
                }
                if let r, let m = r.months.last {
                    Section {
                        LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 12) {
                            tile("발행", "\(m.n)편", kind == "all" ? "블로그 \(m.blog) · 릴스 \(m.reels)" : "지난달 \(r.months[r.months.count - 2].n)편")
                            tile("조회수", won(m.views), m.noViews > 0 ? "안 적은 \(name) \(m.noViews)편" : "발행한 달 기준")
                            tile("체험단 진행", "\(m.picked)건", kind == "all" ? m.rate.map { "선정률 \($0)%" } ?? "자동으로 셈" : "자동으로 셈")
                            if kind == "all" { tile("수익", won(m.income) + "원", "쿠팡 \(won(m.coupang)) · 애드포스트 \(won(m.adpost))") }
                            else if kind == "blog" { tile("글당 조회수", won(m.avg) + "회", "조회수 적은 \(m.counted)편 평균") }
                            else { tile("저장 · 보내기", "\(won(m.saved)) · \(won(m.shares))", "도달 \(won(m.reach))") }
                        }
                    }
                    Section("분석") {
                        if r.tips.isEmpty { Text("글을 발행하면 분석이 나와요.").foregroundStyle(.secondary) }
                        ForEach(r.tips, id: \.self) { Text(verbatim: $0).font(.subheadline).fixedSize(horizontal: false, vertical: true) }
                    }
                    ranking(r, name)
                    bars("발행 편수", r.months, "편") { $0.n }
                    bars("조회수", r.months, "회") { $0.views }
                    bars("글당 조회수", r.months, "회") { $0.avg }
                    if kind == "all" { bars("수익 (원)", r.months, "원") { $0.income } }
                    else if kind == "blog" { bars("체험단 진행", r.months, "건") { $0.picked } }
                    else { bars("저장", r.months, "회") { $0.saved } }
                    Section("분야별 글당 조회수 (6개월)") {
                        if r.areas.isEmpty { Text("발행한 글이 아직 없어요.").foregroundStyle(.secondary) }
                        let max = Swift.max(1, r.areas.map { $0.avg ?? 0 }.max() ?? 0)
                        ForEach(r.areas) { a in
                            HStack {
                                Text(verbatim: "\(a.area) \(a.n)편").font(.subheadline).frame(width: 110, alignment: .leading)
                                GeometryReader { g in
                                    UnevenRoundedRectangle(bottomTrailingRadius: 4, topTrailingRadius: 4).fill(Color.secondary)
                                        .frame(width: g.size.width * CGFloat(Swift.max(0.02, Double(a.avg ?? 0) / Double(max))))
                                        .opacity(a.avg == nil ? 0 : 1)
                                }
                                .frame(height: 14)
                                Text(verbatim: a.avg.map { won($0) + "회" } ?? "미입력").font(.subheadline.bold()).monospacedDigit().frame(width: 72, alignment: .trailing)
                            }
                            .accessibilityElement(children: .combine)
                        }
                    }
                } else {
                    Text("계산하지 못했어요. 앱을 다시 열어 주세요.").foregroundStyle(.secondary)
                }
                let weeks = kind == "blog" ? [] : Rules.followWeeks(store.monthAll, today: Rules.kst(store.nowMs))
                if !weeks.isEmpty { followers(weeks) }
                Section {
                    num("쿠팡 수익(원)", "coupang")
                    num("애드포스트 수익(원)", "adpost")
                    num("체험단 신청 수", "apply")
                    num("블로그 이웃 수", "neighbors")
                    num("하루 방문자", "visitors")
                    if let f = Int(store.monthAll[ym]?["followers"] ?? ""), f != 0 {
                        Text(verbatim: "인스타 팔로워 \(won(f))명 (자동)").font(.footnote).foregroundStyle(.secondary)
                    }
                    Button("저장") { store.saveMonth(ym, typed); typed = [:] }
                        .frame(minHeight: 44)
                } header: {
                    Text(verbatim: "\(mo(ym)) 숫자 적기")
                } footer: {
                    Text("쿠팡 수익: 쿠팡 파트너스 → 위쪽 [리포트] → 그달 합계\n애드포스트 수익: 네이버 애드포스트 → [수입 현황]\n체험단 신청 수: 체험단 사이트 → 오른쪽 위 내 이름 → 마이페이지(내 캠페인) → 신청 내역\n이웃 수·하루 방문자: 네이버 블로그 앱 → 내 블로그 → [통계] → 이웃 수, 일간 방문자(지난 7일 평균쯤). 한 달에 한 번이면 돼요. 포트폴리오에 들어가요\n인스타 팔로워: 인스타를 연결해 두면 하루 한 번 자동으로 적혀요. 위 '인스타 팔로워' 표에서 주별로 볼 수 있어요\n발행·조회수·체험단 진행은 앱이 자동으로 세요. 체험단 진행은 그달에 만든 체험단·제품리뷰 글 수예요 (블로그+릴스 짝 글은 한 번만).")
                }
                Section {
                    Button { store.copyPortfolio() } label: { Label("포트폴리오 복사", systemImage: "doc.on.doc") }
                        .frame(minHeight: 44)
                    // 평가 V02 3단계: 올린 릴스 성과를 한 번에 (인스타를 연결했고 올린 릴스가 있을 때만)
                    if store.igOn && store.posts.contains(where: { (p: Post) -> Bool in !(p.igPosted ?? "").isEmpty && !p.url.isEmpty }) {
                        Button {
                            statsBusy = true
                            Task { await store.igStatsAll(); statsBusy = false }
                        } label: { Label("릴스 성과 모두 불러오기", systemImage: "arrow.down.circle") }
                            .frame(minHeight: 44)
                            .disabled(statsBusy)
                    }
                } footer: {
                    Text("채널 숫자·마감 지킴·주력 분야와 최근 발행한 리뷰 10개를 복사해요. 체험단 신청서에 붙여넣으세요.")
                }
            }
            .navigationTitle("성과 보기")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("닫기") { store.monthOpen = nil } }
            }
            .overlay(alignment: .top) { ToastView() }
        }
        .onAppear { store.igRefresh() }   // 오늘 팔로워 수가 없으면 자동으로
        .onChange(of: ym) { _, _ in typed = [:] }
    }

    private func won(_ n: Int) -> String { n.formatted(.number.grouping(.automatic).locale(Locale(identifier: "ko_KR"))) }
    private func short(_ n: Int) -> String { n >= 10_000 ? String(format: "%.1f", Double(n) / 10_000).replacingOccurrences(of: ".0", with: "") + "만" : won(n) }
    private func mo(_ ym: String) -> String { "\(Int(ym.suffix(2)) ?? 0)월" }
    private func shift(_ k: Int) -> String {
        let y = Int(ym.prefix(4)) ?? 2026, m = (Int(ym.suffix(2)) ?? 1) - 1 + k
        let yy = y + Int((Double(m) / 12).rounded(.down)), mm = ((m % 12) + 12) % 12 + 1
        return String(format: "%04d-%02d", yy, mm)
    }

    /// 글별 성과: 조회수 많은 순 1~5위 + 나머지·안 적은 글 펼치기. 줄을 누르면 그 글이 열린다 (닫으면 성과 보기로)
    private func ranking(_ r: Perf, _ name: String) -> some View {
        let ranked = r.posts.filter { $0.views != nil }, unrated = r.posts.filter { $0.views == nil }
        return Section {
            if ranked.isEmpty { Text("조회수를 적은 글이 아직 없어요. 발행 7일 뒤 글을 열어 올리기 창 아래 조회수 칸에 적어 주세요.").font(.footnote).foregroundStyle(.secondary) }
            ForEach(ranked.prefix(5)) { postRow($0) }
            if ranked.count > 5 {
                DisclosureGroup("나머지 \(ranked.count - 5)편 보기") { ForEach(ranked.dropFirst(5)) { postRow($0) } }
            }
            if !unrated.isEmpty {
                DisclosureGroup("조회수를 안 적은 \(name) \(unrated.count)편") { ForEach(unrated) { postRow($0) } }
            }
        } header: {
            Text(verbatim: "\(name)별 성과 · 조회수 많은 순" + (r.typical > 0 ? " · 평소 \(won(Int(r.typical)))회" : ""))
        } footer: {
            Text("'평소'는 조회수를 적은 글들의 가운뎃값이에요. 평소의 1.5배가 넘으면 주황 표시로 알려 드려요. 줄을 누르면 그 글이 열려요.")
        }
    }

    private func postRow(_ x: Perf.Item) -> some View {
        Button { store.openFromPerf(x.id) } label: {
            HStack(spacing: 10) {
                Text(verbatim: x.rank.map { String($0) } ?? "-").font(.headline).foregroundStyle(.secondary).frame(width: 24)
                VStack(alignment: .leading, spacing: 2) {
                    Text(verbatim: x.title).font(.subheadline.bold()).lineLimit(1).foregroundStyle(Color.primary)
                    Text(verbatim: [x.kind == "reels" ? "릴스" : "블로그", x.area, x.type, String(x.date.dropFirst(5)).replacingOccurrences(of: "-", with: "/")].joined(separator: " · "))
                        .font(.caption).foregroundStyle(.secondary)
                    if x.kind == "reels", let reach = x.reach {
                        Text(verbatim: "도달 \(won(reach)) · 저장 \(won(x.saved ?? 0)) · 보내기 \(won(x.shares ?? 0))").font(.caption).foregroundStyle(.secondary)
                    }
                }
                Spacer(minLength: 8)
                VStack(alignment: .trailing, spacing: 2) {
                    if let v = x.views {
                        Text(verbatim: won(v) + "회").font(.subheadline.bold()).monospacedDigit().foregroundStyle(Color.primary)
                        if let k = x.x {
                            let t = "평소의 \(String(format: "%g", k))배"
                            if x.hot { Text(verbatim: t).font(.caption2.bold()).foregroundStyle(.white).padding(.horizontal, 8).padding(.vertical, 1).background(Capsule().fill(Theme.brand)) }
                            else { Text(verbatim: t).font(.caption2).foregroundStyle(.secondary) }
                        }
                    } else {
                        Text("조회수 적기").font(.caption).foregroundStyle(.secondary)
                    }
                }
            }
            .frame(minHeight: 44)
        }
        .accessibilityElement(children: .combine)
    }

    private func tile(_ k: String, _ v: String, _ sub: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(verbatim: k).font(.footnote).foregroundStyle(.secondary)
            Text(verbatim: v).font(.title2.bold()).monospacedDigit().minimumScaleFactor(0.6).lineLimit(1)
            Text(verbatim: sub).font(.caption).foregroundStyle(.secondary).lineLimit(2)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }

    /// 달별 막대 (이번 달은 주황, 값은 막대 위). 읽어 주기는 '7월 3편, 8월 …' 한 줄로
    private func bars(_ title: String, _ months: [Perf.Month], _ unit: String, _ v: @escaping (Perf.Month) -> Int) -> some View {
        Section(title) {
            Chart(months) { m in
                BarMark(x: .value("달", mo(m.ym)), y: .value(title, v(m)), width: .fixed(26))
                    .foregroundStyle(m.ym == ym ? Theme.brand : Color.secondary)
                    .cornerRadius(4)
                    .annotation(position: .top) { if v(m) > 0 { Text(verbatim: short(v(m))).font(.caption2.bold()) } }
            }
            .chartYAxis(.hidden)
            .frame(height: 150)
            .overlay { if months.allSatisfy({ v($0) == 0 }) { Text("아직 숫자가 없어요").font(.footnote).foregroundStyle(.secondary) } }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(Text(verbatim: "\(title): " + months.map { "\(mo($0.ym)) \(won(v($0)))\(unit)" }.joined(separator: ", ")))
        }
    }

    /// 인스타 팔로워 주별 (토~금, 12주 챌린지 표와 같은 기간). 하루 한 번 자동으로 적힌 것 중 그 주 마지막 값
    private func followers(_ weeks: [Rules.FollowWeek]) -> some View {
        func md(_ s: String) -> String { s.dropFirst(5).split(separator: "-").map { String(Int($0) ?? 0) }.joined(separator: "/") }
        return Section {
            ForEach(weeks) { w in
                HStack {
                    Text(verbatim: "\(md(w.from))~\(md(w.to))")
                    Spacer()
                    Text(verbatim: "\(won(w.followers))명").bold().monospacedDigit()
                    Text(verbatim: w.diff.map { ($0 > 0 ? "+" : "") + won($0) } ?? "첫 기록").foregroundStyle(.secondary).monospacedDigit().frame(minWidth: 64, alignment: .trailing)
                }
                .font(.subheadline)
                .accessibilityElement(children: .combine)
            }
        } header: {
            Text("인스타 팔로워 (주별)")
        } footer: {
            Text("앱을 연 날 하루 한 번 자동으로 적어요. 지난 날짜는 나중에 채울 수 없으니 한 주에 한 번은 열어 주세요.")
        }
    }

    private func num(_ label: String, _ key: String) -> some View {
        LabeledContent(label) {
            TextField("0", text: Binding(get: { typed[key] ?? store.monthAll[ym]?[key] ?? "" }, set: { if $0 != (typed[key] ?? store.monthAll[ym]?[key] ?? "") { typed[key] = $0 } }))   // 누르기만 한 칸은 고친 칸이 아니다
                .keyboardType(.numberPad)
                .multilineTextAlignment(.trailing)
                .accessibilityLabel(Text(verbatim: label))
        }
    }
}

// ---------- 목록 줄: 발행 7일 지났는데 조회수 없음 → '조회수 적기' / 있으면 '조회 N' ----------
struct ViewsBadge: View {
    let post: Post

    var body: some View {
        if Rules.needViews(post, now: Int(Date().timeIntervalSince1970 * 1000)) {
            Text("조회수 적기")
                .font(.caption.weight(.bold))
                .padding(.horizontal, 8).padding(.vertical, 3)
                .background(Capsule().fill(Theme.warn.opacity(0.15)))
                .foregroundStyle(Theme.warn)
        } else if let v = post.stats?.views, v != 0 {
            Text(verbatim: "조회 \(v)").font(.caption).foregroundStyle(.secondary).monospacedDigit()
        }
    }
}
