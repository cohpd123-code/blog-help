// 화면 C — 정보·사진 탭 (화면명세 8장). 종이 카드 순서: 올릴 곳 → 글 종류 → 세부 정보 → 사진·영상 → 느낀 점 → 이 글 지우기
import SwiftUI
import CoreTransferable

@MainActor struct InfoPane: View {
    @EnvironmentObject var store: Store
    let post: Post

    var body: some View {
        VStack(spacing: 16) {
            ChannelCard(post: post)
            TypeCard(post: post)
            if !Rules.showOf(post).isEmpty { DetailCard(post: post) }
            PhotoCard(post: post)
            FeelCard(post: post).id("feel")
            Button("이 글 지우기") { store.delete() }
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(Theme.kraftInk)
                .padding(.vertical, 8)
        }
    }
}

private func fieldInfo(_ k: String) -> (label: String, hint: String) {
    for f in Rules.FIELDS where f.key == k { return (f.label, f.hint) }
    return (k, "")
}

// 라디오 카드 (띠 + 설명). 선택되면 색 바탕 흰 글씨 + 점선 테두리
private struct RadioCard: View {
    let band: String
    let desc: String
    let color: Color
    let on: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(spacing: 0) {
                Text(band)
                    .font(.system(size: 13, weight: .bold))
                    .foregroundStyle(on ? Color.white : color)
                    .lineLimit(1)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 7)
                    .background(on ? color : color.opacity(0.12))
                Text(desc)
                    .font(.system(size: 12))
                    .foregroundStyle(Theme.ink2)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 6)
                    .frame(maxWidth: .infinity, minHeight: 42)
            }
            .background(Theme.paper)
            .clipShape(RoundedRectangle(cornerRadius: 4))
            .overlay(RoundedRectangle(cornerRadius: 4)
                .stroke(on ? Theme.ink : Theme.line, style: StrokeStyle(lineWidth: on ? 2 : 1.5, dash: on ? [5, 3] : [])))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

// ① 어디에 올릴까요
@MainActor private struct ChannelCard: View {
    @EnvironmentObject var store: Store
    let post: Post

    var body: some View {
        let chan: String = post.info["채널"].isEmpty ? "블로그" : post.info["채널"]
        PaperCard("어디에 올릴까요") {
            HStack(spacing: 8) {
                ForEach(Rules.CHANNELS.indices, id: \.self) { i in
                    let c = Rules.CHANNELS[i]
                    RadioCard(band: c.band, desc: c.desc, color: Theme.chanColor(c.value), on: chan == c.value) {
                        store.setRadio("채널", c.value)
                    }
                }
            }
            .coach("chan")
            if Rules.both(post) {
                Hint("[초안 만들기]를 한 번 누르면 **블로그 글과 인스타 릴스가 각각** 만들어져요. 목록에 글이 2개 생겨요.")
            } else if Rules.isReels(post) {
                Hint("사진·영상으로 **15~30초 세로 릴스**(장면·자막)와 캡션·해시태그 5개를 만들어요. 영상 파일도 이 앱에서 바로 만들 수 있어요.")
            }
        }
    }
}

// ② 글 종류 · 가게·제품 이름 · 분야 · 체험단 사이트
@MainActor private struct TypeCard: View {
    @EnvironmentObject var store: Store
    let post: Post

    var body: some View {
        let t: String = post.info["유형"]
        PaperCard("글 종류") {
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)], spacing: 8) {
                ForEach(Rules.TYPES.indices, id: \.self) { i in
                    let ty = Rules.TYPES[i]
                    RadioCard(band: ty.name, desc: ty.desc, color: Theme.typeColor(ty.name), on: t == ty.name) {
                        store.setRadio("유형", ty.name)
                    }
                }
            }
            .coach("type")
            FieldBox(key: "대상", label: fieldInfo("대상").label,
                     hint: t != "쿠팡" ? "가이드를 붙여넣으면 저절로 채워져요" : fieldInfo("대상").hint)
            chips("분야", Rules.AREAS + [""])
            if t == "체험단" {
                chips("체험단 사이트", Rules.PLATFORMS, key: "플랫폼")
                FieldBox(key: "플랫폼", label: "", hint: "다른 곳이면 적어 주세요", hidden: Rules.PLATFORMS, a11y: "다른 체험단 사이트")
            }
        }
    }

    private func chips(_ title: String, _ values: [String], key: String = "분야") -> some View {
        let cur: String = post.info[key]
        return VStack(alignment: .leading, spacing: 6) {
            Text(title).font(.system(size: 14, weight: .semibold)).foregroundStyle(Theme.ink2)
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 100), spacing: 8)], alignment: .leading, spacing: 8) {
                ForEach(values, id: \.self) { v in
                    Chip(text: v.isEmpty ? "기타" : v, on: cur == v) { store.setRadio(key, v) }
                }
            }
        }
    }
}

// ③ 세부 정보 (가이드 붙여넣기 · 칸 직접 보기·고치기 · 마감 달력)
@MainActor private struct DetailCard: View {
    @EnvironmentObject var store: Store
    let post: Post
    @State private var open: Bool? = nil
    @State private var pasted = ""
    @State private var dayOpen = false

    init(post: Post) { self.post = post }

    var body: some View {
        let t: String = post.info["유형"]
        let show: [String] = Rules.showOf(post)
        let filled: Int = show.filter { !post.info[$0].isEmpty }.count
        let guide: Bool = Rules.GUIDE.contains(t)
        let title: String = t == "쿠팡" ? "링크·제공받은 것" : guide ? "가이드·세부 정보" : "세부 정보"
        let note: String = filled > 0 ? "\(filled)칸 채움" : guide ? "가이드가 없으면 건너뛰어도 돼요" : "비워 둬도 돼요"
        PaperCard(title, note: note) {
            if t == "내돈내산" {
                Hint("내 돈으로 간 곳이라 [협찬] 표시 문구는 넣지 않아요. 가게에서 **할인·서비스를 받았다면 '제공받은 것'에 적어 주세요**. 그러면 표시 문구가 자동으로 들어가요.")
            }
            if guide { guideArea }
            DisclosureGroup(isExpanded: Binding(get: { open ?? (filled > 0 || !guide || post.openFields) }, set: { open = $0 })) {
                VStack(spacing: 12) {
                    ForEach(show, id: \.self) { k in field(k) }
                    if show.contains("지도") && post.info["분야"] == "맛집" { mapFind }
                }
                .padding(.top, 12)
            } label: {
                Text("칸 직접 보기·고치기").font(.system(size: 15, weight: .semibold)).foregroundStyle(Theme.ink)
            }
            .tint(Theme.ink)
            calButton
            if t != "쿠팡" { Hint(Rules.DATA_NOTE) }
        }
        .sheet(isPresented: $dayOpen) {
            DaySheet(start: Rules.dayDate(post.info["마감일"]) ?? Date()).environmentObject(store)
        }
    }

    // 가이드: 위 안내 줄(§5.9) + 시스템 [붙여넣기] + 원래 안내 + 붙여넣기 칸(저장 안 함)
    private var guideArea: some View {
        let s: Store = store
        return VStack(alignment: .leading, spacing: 10) {
            Hint("체험단 캠페인 화면을 통째로 복사한 뒤 아래 [붙여넣기]를 누르세요")
            PasteButton(payloadType: String.self) { items in
                let text: String = items.first ?? ""
                Task { @MainActor in s.guide(text) }
            }
            .labelStyle(.titleAndIcon)
            .buttonBorderShape(.roundedRectangle)
            .tint(Theme.ink)
            .coach("guide")
            Hint("체험단 캠페인 화면을 **업체 소개부터 가이드까지 통째로** 복사한 뒤 위 버튼을 누르면 가게 소개·키워드·사진 수 같은 칸이 저절로 채워져요. 링크는 AI 가 열어 볼 수 없어서 글을 복사해 와야 해요. 버튼이 안 되면 아래 칸에 길게 눌러 붙여넣으세요.")
            TextField("여기에 붙여넣어도 돼요", text: $pasted, axis: .vertical)
                .lineLimit(2...6)
                .font(.system(size: 15))
                .padding(10)
                .background(RoundedRectangle(cornerRadius: 4).fill(Theme.paper))
                .overlay(RoundedRectangle(cornerRadius: 4).stroke(Theme.line, lineWidth: 1.5))
                .accessibilityLabel("가이드 붙여넣기 칸")
                .onChange(of: pasted) { old, new in
                    // ponytail: 한 번에 10자 이상 늘면 붙여넣기로 본다. 작업 중이면 무시(웹과 같음)
                    if new.count - old.count >= 10 && s.cur?.job == nil { s.guide(new) }
                }
        }
    }

    // 웹 index.html '네이버 지도에서 주소 찾기' (검색어 = 가게 이름)
    @ViewBuilder private var mapFind: some View {
        // encodeURIComponent 와 같은 글자만 그대로 둔다 (한글·공백은 %인코딩)
        let keep = CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_.!~*'()")
        let q: String = post.info["대상"].addingPercentEncoding(withAllowedCharacters: keep) ?? ""
        let s: Store = store
        VStack(alignment: .leading, spacing: 6) {
            Button { s.openURL("https://map.naver.com/p/search/" + q) } label: {
                Label("네이버 지도에서 주소 찾기", systemImage: "arrow.up.right.square")
            }
            .buttonStyle(LineButton(small: true))
            Button { s.openURL("https://www.google.com/maps/search/?api=1&query=" + q) } label: {
                Label("해외면 구글 지도에서", systemImage: "arrow.up.right.square")
            }
            .buttonStyle(LineButton(small: true))
            Hint("가게를 눌러 주소를 복사해 '주소' 칸에 붙여넣으세요. 글 끝에 위치와 지도 링크가 들어가요 — 국내는 **네이버 지도**, 해외 주소(영문·현지 주소, 또는 '일본 …'처럼 나라 이름으로 시작)는 **구글 지도**.")
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    @ViewBuilder private func field(_ k: String) -> some View {
        let f = fieldInfo(k)
        if k == "마감일" {
            dayRow(f.label)
        } else {
            FieldBox(key: k, label: f.label, hint: f.hint,
                     keyboard: (k.contains("최소") || k.contains("횟수")) ? .numberPad : .default, multiline: k == "소개")
        }
    }

    private func dayRow(_ label: String) -> some View {
        let v: String = post.info["마감일"]
        return VStack(alignment: .leading, spacing: 6) {
            Text(label).font(.system(size: 14, weight: .semibold)).foregroundStyle(Theme.ink2)
            Button { dayOpen = true } label: {
                HStack {
                    Text(v.isEmpty ? "날짜 고르기" : v).font(Theme.mono(16))
                    Spacer()
                    Image(systemName: "calendar")
                }
                .foregroundStyle(v.isEmpty ? Theme.ink3 : Theme.ink)
                .padding(.horizontal, 12)
                .frame(height: 46)
                .background(RoundedRectangle(cornerRadius: 4).fill(Theme.paper))
                .overlay(RoundedRectangle(cornerRadius: 4).stroke(Theme.line, lineWidth: 1.5))
            }
            .buttonStyle(.plain)
            .accessibilityLabel("\(label) \(v)")
        }
    }

    // 마감일이 YYYY-MM-DD 꼴이면 '마감일 MM/DD 달력에 넣기'
    @ViewBuilder private var calButton: some View {
        let v: String = post.info["마감일"]
        if v.range(of: "^\\d{4}-\\d{2}-\\d{2}$", options: .regularExpression) != nil {
            let md: String = String(v.dropFirst(5)).replacingOccurrences(of: "-", with: "/")
            Button { store.cal() } label: { Label("마감일 \(md) 달력에 넣기", systemImage: "calendar") }
                .buttonStyle(LineButton())
                .coach("cal")
        }
    }
}

// 마감일 고르기 시트: 달력 + [비우기]·[확인]. 저장값은 YYYY-MM-DD (현지 시간대)
@MainActor private struct DaySheet: View {
    @EnvironmentObject var store: Store
    @Environment(\.dismiss) private var dismiss
    @State private var day: Date

    init(start: Date) { _day = State(initialValue: start) }

    var body: some View {
        VStack(spacing: 16) {
            Text("리뷰 마감일").font(.system(size: 18, weight: .heavy)).foregroundStyle(Theme.ink)
            DatePicker("리뷰 마감일", selection: $day, displayedComponents: .date)
                .datePickerStyle(.graphical)
                .labelsHidden()
                .tint(Theme.ink)
                .environment(\.locale, Locale(identifier: "ko_KR"))
            HStack(spacing: 8) {
                Button { store.setField("마감일", ""); dismiss() } label: { Text("비우기").frame(maxWidth: .infinity) }
                    .buttonStyle(LineButton())
                Button { store.setField("마감일", Rules.dayString(day)); dismiss() } label: { Text("확인").frame(maxWidth: .infinity) }
                    .buttonStyle(InkButton())
            }
            Spacer(minLength: 0)
        }
        .padding(20)
        .presentationDetents([.large])
    }
}

// ④ 사진·영상 격자 (누르면 고르기/옮기기, 마지막 칸 [추가])
@MainActor private struct PhotoCard: View {
    @EnvironmentObject var store: Store
    let post: Post

    var body: some View {
        let need: Int = Rules.needPhotos(post)
        let note: String = need > 0 ? "가이드 기준 \(Rules.num(post.info["최소사진수"]))장 · \(need)장 더 필요"
            : post.media.isEmpty ? "글 순서대로 들어가요" : "\(post.media.count)개 · 촬영 순서"
        PaperCard("사진·영상", note: note, noteColor: need > 0 ? Theme.warn : Theme.ink3) {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 96), spacing: 8)], spacing: 8) {
                ForEach(post.media.indices, id: \.self) { i in cell(i) }
                addCell
            }
            .coach("photos")
            tools
            if post.info["유형"] == "쿠팡" { Hint(Rules.DATA_NOTE) }
        }
    }

    private func cell(_ i: Int) -> some View {
        let m: MediaItem = post.media[i]
        let on: Bool = store.mSel == i
        let selText: String = on ? " 선택됨" : ""
        let thumb: String? = m.thumb ?? (m.kind == "사진" ? m.file : nil)
        return Button { store.msel(i) } label: {
            Theme.paper2
                .aspectRatio(1, contentMode: .fit)
                .overlay { FileImage(rel: thumb, maxSide: 360) }
                .clipped()
                .overlay(alignment: .topLeading) {
                    Text("\(i + 1)").font(Theme.mono(12, .bold)).foregroundStyle(Color.white)
                        .padding(.horizontal, 6).padding(.vertical, 2).background(Theme.ink).padding(4)
                }
                .overlay(alignment: .bottomTrailing) {
                    if m.kind == "영상" {
                        Image(systemName: "play.fill").font(.system(size: 11)).foregroundStyle(Color.white)
                            .padding(6).background(Circle().fill(Theme.ink.opacity(0.7))).padding(4)
                    }
                }
                .opacity(on ? 0.5 : 1)
                .overlay(RoundedRectangle(cornerRadius: 4)
                    .stroke(on ? Theme.ink : Theme.line, style: StrokeStyle(lineWidth: on ? 2 : 1, dash: on ? [5, 3] : [])))
        }
        .buttonStyle(.plain)
        .accessibilityLabel("\(m.kind) \(i + 1)\(selText)")
    }

    private var addCell: some View {
        Button { store.pick() } label: {
            VStack(spacing: 4) {
                Image(systemName: "photo").font(.system(size: 20))
                Text("추가").font(.system(size: 13, weight: .semibold))
            }
            .foregroundStyle(Theme.ink2)
            .frame(maxWidth: .infinity)
            .aspectRatio(1, contentMode: .fit)
            .overlay(RoundedRectangle(cornerRadius: 4).stroke(Theme.ink3, style: StrokeStyle(lineWidth: 1.5, dash: [5, 4])))
        }
        .buttonStyle(.plain)
    }

    @ViewBuilder private var tools: some View {
        if let i = store.mSel, i >= 0, i < post.media.count {
            Hint("**\(i + 1)번**을 옮기려면 넣을 자리의 사진을 누르세요.")
            Button { store.mdel() } label: { Label("이 \(post.media[i].kind) 빼기", systemImage: "xmark") }
                .buttonStyle(LineButton(small: true))
        } else if post.media.count > 1 {
            Hint("순서를 바꾸려면 옮길 사진을 누르고, 넣을 자리의 사진을 누르세요.")
        }
    }
}

// ⑤ 느낀 점 (칩 · 직접 적기 · 기억한 말투)
@MainActor private struct FeelCard: View {
    @EnvironmentObject var store: Store
    let post: Post

    var body: some View {
        let base: [String] = Rules.FEEL[post.info["분야"]] ?? Rules.FEEL[""] ?? []
        let picked: [String] = post.info.chips
        let chips: [String] = base + picked.filter { !base.contains($0) }
        let style: [String] = store.styleOf(post)
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text("느낀 점").font(.system(size: 18, weight: .heavy)).foregroundStyle(Theme.ink)
                Text("체크만 해도 돼요").font(.system(size: 13)).foregroundStyle(Theme.ink3)
            }
            .coach("feel")
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 140), spacing: 8)], alignment: .leading, spacing: 8) {
                ForEach(chips, id: \.self) { c in Chip(text: c, on: picked.contains(c)) { store.toggleChip(c) } }
            }
            FieldBox(key: "느낌", label: "",
                     hint: "더 하고 싶은 말, 가격·메뉴처럼 아는 사실을 적어 주세요. 키보드의 마이크 버튼을 누르면 말로 적을 수 있어요.",
                     multiline: true, a11y: "느낀 점 직접 적기")
            Hint("AI 는 여기 적은 것과 사진에 보이는 것만 써요. 아쉬운 점도 한 가지 적어 주면 글이 더 믿음직해져요.")
            QaBlock(post: post).id("qa")
            if !style.isEmpty {
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    Hint("기억한 내 말투: **\(style.joined(separator: " · "))** — 초안을 처음부터 이렇게 써요.")
                    Button("잊기") { store.forgetStyle() }
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(Theme.ink)
                }
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .paper()
    }
}

// 인터뷰 질문 (웹 #qa): 답한 만큼 글이 길어진다. 빈칸은 글에 안 들어감
@MainActor struct QaBlock: View {
    let post: Post

    var body: some View {
        let qs = Rules.questions(post)
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .firstTextBaseline) {
                Text("질문에 답하면 글이 길어져요").font(.system(size: 16, weight: .bold)).foregroundStyle(Theme.ink)
                Spacer()
                Text("\(Rules.answers(post).count)/\(qs.count) 답함").font(.system(size: 13)).foregroundStyle(Theme.ink3)
            }
            Hint("아는 것만 짧게 적으세요. 빈칸은 글에 안 들어가요. 키보드 마이크로 말해도 돼요.")
            ForEach(qs.map { $0.q }, id: \.self) { q in QaField(q: q, ex: qs.first(where: { $0.q == q })?.ex ?? "") }
        }
        .padding(.top, 8)
    }
}

@MainActor struct QaField: View {
    @EnvironmentObject var store: Store
    let q: String
    let ex: String
    @State private var text = ""
    private var saved: String { store.cur?.info.answers?[q] ?? "" }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(q).font(.system(size: 14, weight: .semibold)).foregroundStyle(Theme.ink2)
            TextField(ex, text: $text)
                .font(.system(size: 16))
                .padding(.horizontal, 12)
                .padding(.vertical, 11)
                .background(RoundedRectangle(cornerRadius: 4).fill(Theme.paper))
                .overlay(RoundedRectangle(cornerRadius: 4).stroke(Theme.line, lineWidth: 1.5))
                .accessibilityLabel(q)
        }
        .onAppear { text = saved }
        .onChange(of: text) { _, new in if Rules.jsTrim(new) != saved { store.setAnswer(q, new) } }
        .onChange(of: saved) { _, new in if new != Rules.jsTrim(text) { text = new } }
    }
}
