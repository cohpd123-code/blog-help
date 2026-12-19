// 8.5 묶음 화면: 목록 위 발행 리듬 보드(G-02) · 월간 돌아보기 창(G-05 + G-03 포트폴리오) · 목록 줄의 조회수 배지(G-01).
// 문구는 웹 rhythmHtml·monthDlg·card 와 같게. 숫자 계산은 Rules(Core) 가 하고 golden 으로 검사한다.
import SwiftUI

// ---------- 발행 리듬 보드 (발행한 글이 있을 때만) ----------
@MainActor struct RhythmBoard: View {
    @EnvironmentObject var store: Store

    var body: some View {
        let r = Rules.rhythm(store.posts, now: store.nowMs)
        let last: [(String, String)] = r.last.sorted { $0.value > $1.value }.map { ($0.key, $0.value) }
        VStack(alignment: .leading, spacing: 8) {
            Text(weekLine(r)).font(.subheadline).fixedSize(horizontal: false, vertical: true)
            if r.warn {
                Text("2주 넘게 쉬었어요. 짧은 글 하나라도 올리면 블로그 지수가 유지돼요")
                    .font(.subheadline.weight(.semibold)).foregroundStyle(Theme.warn)
                    .fixedSize(horizontal: false, vertical: true)
            } else if r.week < 2 {
                Text("주 2편이 목표예요").font(.footnote).foregroundStyle(.secondary)
            }
            Button { store.monthOpen = String(Rules.kst(store.nowMs).prefix(7)) } label: {
                Label("월간 돌아보기", systemImage: "calendar")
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
        .listRowBackground(r.warn ? Theme.warn.opacity(0.10) : nil)
    }

    private func weekLine(_ r: Rules.Rhythm) -> AttributedString {
        var a = AttributedString("이번 주 발행 ")
        var n = AttributedString("\(r.week)편")
        n.inlinePresentationIntent = .stronglyEmphasized
        a.append(n)
        a.append(AttributedString(" · 마지막 발행 " + ((r.gap ?? 0) != 0 ? "\(r.gap ?? 0)일 전" : "오늘")))
        return a
    }
}

// ---------- 월간 돌아보기 ----------
@MainActor struct MonthSheet: View {
    @EnvironmentObject var store: Store
    let ym: String
    @State private var coupang = ""
    @State private var apply = ""
    @State private var picked = ""

    var body: some View {
        let m = Rules.monthly(store.posts, extra: store.monthAll[ym], ym: ym)
        NavigationStack {
            Form {
                Section {
                    Picker("달", selection: Binding(get: { ym }, set: { store.monthOpen = $0 })) {
                        ForEach(months, id: \.self) { x in Text(verbatim: "\(Int(x.suffix(2)) ?? 0)월").tag(x) }
                    }
                    .pickerStyle(.segmented)
                }
                Section("분야별") {
                    if m.rows.isEmpty {
                        Text("이달 발행한 글이 없어요").foregroundStyle(.secondary)
                    }
                    ForEach(m.rows, id: \.area) { r in row(r.area, "\(r.n)편", r.views == 0 ? "-" : "\(r.views)") }
                    row("합계", "\(m.n)편", m.views == 0 ? "-" : "\(m.views)").fontWeight(.bold)
                }
                Section {
                    num("쿠팡 수익(원)", $coupang)
                    num("체험단 신청", $apply)
                    num("선정", $picked)
                    Button("저장") { store.saveMonth(ym, coupang: coupang, apply: apply, picked: picked) }
                        .frame(minHeight: 44)
                } footer: {
                    Text(verbatim: "쿠팡 수익은 쿠팡 파트너스 [리포트]의 월 합계, 신청·선정 수는 체험단 사이트 마이페이지에서 옮겨 적어요."
                         + (m.rate.map { " 선정률 \($0)%." } ?? ""))
                }
                Section {
                    Text(verbatim: m.focus).font(.body.weight(.bold)).fixedSize(horizontal: false, vertical: true)
                    Button { store.copyPortfolio() } label: { Label("포트폴리오 복사", systemImage: "doc.on.doc") }
                        .frame(minHeight: 44)
                } footer: {
                    Text("최근 발행한 리뷰 10개를 목록으로 복사해요. 체험단 신청서에 붙여넣으세요.")
                }
            }
            .navigationTitle("월간 돌아보기")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("닫기") { store.monthOpen = nil } }
            }
            .overlay(alignment: .top) { ToastView() }
        }
        .onAppear(perform: load)
        .onChange(of: ym) { _, _ in load() }
    }

    // 이번 달 · 지난달 (한국 날짜)
    private var months: [String] {
        let now = String(Rules.kst(store.nowMs).prefix(7))
        let y = Int(now.prefix(4)) ?? 2026, mo = Int(now.suffix(2)) ?? 1
        let prev = mo == 1 ? String(format: "%04d-12", y - 1) : String(format: "%04d-%02d", y, mo - 1)
        return [now, prev]
    }

    private func load() {
        let e = store.monthAll[ym] ?? [:]
        coupang = e["coupang"] ?? ""
        apply = e["apply"] ?? ""
        picked = e["picked"] ?? ""
    }

    private func row(_ a: String, _ n: String, _ v: String) -> some View {
        HStack {
            Text(verbatim: a)
            Spacer(minLength: 8)
            Text(verbatim: n).monospacedDigit()
            Text(verbatim: "조회 \(v)").monospacedDigit().foregroundStyle(.secondary).frame(minWidth: 80, alignment: .trailing)
        }
        .accessibilityElement(children: .combine)
    }

    private func num(_ label: String, _ v: Binding<String>) -> some View {
        LabeledContent(label) {
            TextField("0", text: v)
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
