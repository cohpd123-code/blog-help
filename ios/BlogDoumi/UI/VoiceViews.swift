// 릴스 [음성] 칸과 [내 목소리 녹음] 창 (웹 voicePanel·voiceRec 과 같은 문구). 처음엔 없음, 고른 사람에게만 문장·버튼이 보인다.
import SwiftUI
import AVFoundation

@MainActor struct VoiceCard: View {
    @EnvironmentObject var store: Store
    let post: Post
    let draft: Draft

    var body: some View {
        let who = Rules.voiceWho(post), say = Rules.sayOf(post), busy = store.voiceBusy == post.id
        VStack(alignment: .leading, spacing: 10) {
            Text("음성 (넣고 싶을 때만 고르세요)").font(.headline)
            Flow(spacing: 8) {
                ForEach(Rules.VOICE, id: \.id) { v in
                    if v.id == who {
                        Button(v.name) { store.voicePick(v.id) }.buttonStyle(.ink).accessibilityAddTraits(.isSelected)
                    } else {
                        Button(v.name) { store.voicePick(v.id) }.buttonStyle(.bordered).buttonBorderShape(.capsule)
                    }
                }
            }
            .disabled(store.voiceBusy != nil)
            if !who.isEmpty {
                if say.contains(where: { $0 != nil }) {
                    hint("읽을 문장이에요. 고칠 수 있고, 비우면 그 장면은 읽지 않아요.")
                    let spots = Rules.voiceSpots(draft)
                    ForEach(Array(spots.enumerated()), id: \.offset) { i, x in
                        SayRow(i: i, spot: x, value: say[i]).id("\(i)|\(x.k)").disabled(busy)
                    }
                } else {
                    hint(who == "me" ? "읽을 문장을 준비해 드려요. 영상을 보면서 따라 읽으면 돼요." : "장면마다 읽을 문장을 쓰고 바로 들려 드려요. 문장은 고칠 수 있어요.")
                }
                acts(who, say, busy)
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.card))
        .sheet(isPresented: $store.voiceOpen) { VoiceRecView(post: post).environmentObject(store) }
    }

    @ViewBuilder private func acts(_ who: String, _ say: [String?], _ busy: Bool) -> some View {
        let made: Bool = store.voiceURL(post) != nil
        if busy {
            HStack(spacing: 8) {
                ProgressView()
                hint("읽을 문장과 음성을 만드는 중이에요 · 보통 10~30초")
            }
        } else {
            Flow(spacing: 8) {
                if made { Button { store.voicePlay() } label: { Label("들어 보기", systemImage: "play.fill") }.buttonStyle(.ink) }
                if who == "me" {
                    let title = post.voiceMade?["me"] == nil ? "녹음하기" : "다시 녹음"
                    if made { Button(title) { store.voiceRecOpen() }.buttonStyle(.bordered).buttonBorderShape(.capsule) }
                    else { Button(title) { store.voiceRecOpen() }.buttonStyle(.ink) }
                } else if !made {
                    Button(say.contains { $0 != nil } ? "이 문장으로 음성 만들기" : "음성 만들기") { store.voiceRun() }.buttonStyle(.ink)
                } else if Rules.voiceMade(post)?.phone == true {
                    Button("다시 만들기") { store.voiceRun() }.buttonStyle(.bordered).buttonBorderShape(.capsule)
                }
            }
            if !made, post.voiceMade?[who] != nil {
                hint(who == "me" ? "장면 길이가 바뀌어서 다시 녹음해야 해요." : "문장이나 장면이 바뀌었어요. 다시 만들면 바뀐 대로 읽어요.")
            } else if made, Rules.voiceMade(post)?.phone == true {
                hint("아이폰에 들어 있는 음성이에요. 오후 5시쯤 무료 음성이 다시 채워지면 [다시 만들기]로 바꿀 수 있어요.")
            }
        }
    }

    private func hint(_ t: String) -> some View {
        Text(verbatim: t).font(.footnote).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
    }
}

/// 문장 한 줄. 치는 대로 저장한다 (다른 버튼을 바로 눌러도 안 잃게)
@MainActor private struct SayRow: View {
    @EnvironmentObject var store: Store
    let i: Int
    let spot: Rules.VoiceSpot
    let value: String?
    @State private var text = ""
    @FocusState private var on: Bool

    var body: some View {
        let name = spot.k.hasPrefix("card|") ? "끝 카드" : "장면 \(i + 1)"
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(verbatim: name).font(.caption.weight(.semibold))
                Text(verbatim: "\(secText(spot.sec))초").font(.caption).monospacedDigit().foregroundStyle(.secondary)
            }
            TextField(value == nil ? "음성을 만들 때 새로 써 드려요" : "읽지 않음", text: $text, axis: .vertical)
                .lineLimit(1...4)
                .focused($on)
                .inputBox()
                .accessibilityLabel(Text(verbatim: "\(name) 읽을 문장"))
            if Rules.sayLong(text, spot.sec) { Text("이 장면에는 조금 길어요").font(.caption).foregroundStyle(Theme.warn) }
        }
        .onAppear { text = value ?? "" }
        .onChange(of: text) { _, t in if on { store.voiceSay(i, t) } }
        .onChange(of: value) { _, v in if !on { text = v ?? "" } }
        .onChange(of: on) { _, o in if !o { text = value ?? "" } }
    }
}

private func secText(_ v: Double) -> String { v == v.rounded() ? String(Int(v)) : String(v) }

// ---------- 내 목소리 녹음: 릴스를 소리 없이 틀어 놓고 문장을 보며 처음부터 끝까지 한 번에 읽는다 (그대로 영상과 맞는다) ----------
@MainActor final class VoiceRec: ObservableObject {
    enum Step { case idle, wait, rec, done }
    @Published var step = Step.idle
    @Published var now = ""
    @Published var msg = ""
    let spots: [Rules.VoiceSpot]
    let lines: [String]
    let key: String
    private(set) var file: URL? = nil
    private var rec: AVAudioRecorder? = nil
    private var job: Task<Void, Never>? = nil
    private var turn = 0   // 다시 누르거나 닫으면 앞에 하던 것은 버린다

    init(_ p: Post) {
        let s = p.draft.map { Rules.voiceSpots($0) } ?? []
        let say = Rules.sayOf(p)
        spots = s
        lines = s.indices.map { say[$0] ?? s[$0].t }
        key = Rules.voiceKey(p, "me")
        idle("3초 뒤 영상이 움직이면, 화면에 나오는 문장을 따라 읽으세요. 약 \(p.draft.map { Rules.secs($0) } ?? 0)초예요.")
    }

    private func idle(_ t: String) {
        step = .idle
        now = lines.first.flatMap { $0.isEmpty ? nil : $0 } ?? "(첫 장면은 읽지 않아요)"
        msg = t
    }

    /// play = 미리보기를 처음부터 재생
    func start(play: @escaping () -> Void) {
        quit()
        let me = turn
        step = .wait
        msg = "준비하는 중이에요"
        job = Task {
            let ok = await AVAudioApplication.requestRecordPermission()
            guard me == self.turn else { return }
            guard ok else { self.idle("마이크가 막혀 있어요. 아이폰 설정 → 먹놀키 → 마이크를 켠 뒤 다시 눌러 주세요."); return }
            UIApplication.shared.isIdleTimerDisabled = true
            self.now = self.lines.first ?? ""
            for n in stride(from: 3, to: 0, by: -1) {
                self.msg = "\(n)초 뒤 시작해요"
                try? await Task.sleep(nanoseconds: 1_000_000_000)
                guard me == self.turn else { return }
            }
            let u = Disk.tempURL("rec.m4a"), total = self.spots.reduce(0) { $0 + $1.sec }
            let set: [String: Any] = [AVFormatIDKey: Int(kAudioFormatMPEG4AAC), AVSampleRateKey: 48000, AVNumberOfChannelsKey: 1, AVEncoderBitRateKey: 128_000]
            let s = AVAudioSession.sharedInstance()
            guard (try? s.setCategory(.record, mode: .default)) != nil, (try? s.setActive(true)) != nil,
                  let r = try? AVAudioRecorder(url: u, settings: set), r.record() else {
                self.quit()
                self.idle("마이크를 켜지 못했어요. 통화 중이면 끊고 다시 눌러 주세요.")
                return
            }
            self.rec = r
            self.step = .rec
            play()
            let from = Date()
            while true {
                var t = Date().timeIntervalSince(from), i = 0
                if t >= total { break }
                while i < self.spots.count - 1 && t >= self.spots[i].sec { t -= self.spots[i].sec; i += 1 }
                let line = self.lines[i].isEmpty ? "(쉬어 가요)" : self.lines[i]
                if self.now != line { self.now = line }
                let next = i + 1 < self.lines.count ? (self.lines[i + 1].isEmpty ? "(쉬어 가요)" : self.lines[i + 1]) : "끝"
                if self.msg != "녹음 중 · 다음: \(next)" { self.msg = "녹음 중 · 다음: \(next)" }
                try? await Task.sleep(nanoseconds: 100_000_000)
                guard me == self.turn else { return }
            }
            let whole = r.isRecording && r.currentTime > total - 1   // 중간에 끊겼으면 목소리와 화면이 어긋난다
            r.stop()
            self.rec = nil
            self.free()
            guard whole else { self.cut(); return }
            let talk = await Task.detached { (try? VoiceSound.read(u)).map { Rules.voiceTalk($0.x, rate: $0.rate) } }.value
            guard me == self.turn else { return }
            guard let k = talk, !k.seg.isEmpty else { self.idle("목소리가 들리지 않았어요. 마이크를 확인하고 다시 녹음해 주세요."); return }
            self.file = u
            self.now = "녹음이 끝났어요"
            self.msg = "들어 보고 마음에 들면 [이 녹음 쓰기]를 누르세요."
            self.step = .done
        }
    }

    /// 전화·앱 전환으로 끊김: 녹음하던 것은 버린다
    func cut() {
        guard step == .wait || step == .rec else { return }
        quit()
        idle("화면이 가려져서 멈췄어요. 이 창을 띄워 둔 채 다시 녹음해 주세요.")
    }

    func quit() {
        turn += 1
        job?.cancel()
        job = nil
        let on = rec != nil
        rec?.stop()
        rec = nil
        file = nil
        Music.say(nil)
        if on { free() }
        UIApplication.shared.isIdleTimerDisabled = false
    }

    /// 소리 장치를 재생용으로 되돌리고 놓는다 (다른 앱 음악이 다시 나오게)
    private func free() {
        let s = AVAudioSession.sharedInstance()
        try? s.setActive(false, options: .notifyOthersOnDeactivation)
        try? s.setCategory(.playback, mode: .default)
        UIApplication.shared.isIdleTimerDisabled = false
    }
}

@MainActor struct VoiceRecView: View {
    @EnvironmentObject var store: Store
    let post: Post
    @StateObject private var r: VoiceRec

    init(post: Post) {
        self.post = post
        _r = StateObject(wrappedValue: VoiceRec(post))
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 14) {
                    ReelPreview(post: post, width: 200)
                        .accessibilityHidden(true)
                    Text(verbatim: r.now)
                        .font(.title2.weight(.bold))
                        .multilineTextAlignment(.center)
                        .frame(maxWidth: .infinity, minHeight: 64)
                    Text(verbatim: r.msg)
                        .font(.subheadline).monospacedDigit()
                        .foregroundStyle(r.step == .rec ? Theme.warn : Color.secondary)
                        .multilineTextAlignment(.center)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .padding(16)
            }
            .safeAreaInset(edge: .bottom, spacing: 0) {
                VStack(spacing: 10) {
                    if r.step == .done {
                        HStack(spacing: 10) {
                            Button("들어 보기") { Music.say(r.file) }.buttonStyle(.bordered).buttonBorderShape(.capsule)
                            Button("다시 녹음") { begin() }.buttonStyle(.bordered).buttonBorderShape(.capsule)
                        }
                    }
                    Button { r.step == .done ? keep() : begin() } label: {
                        Text(r.step == .done ? "이 녹음 쓰기" : r.step == .idle ? "녹음 시작" : "녹음 중").frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.ink)
                    .disabled(r.step == .wait || r.step == .rec)
                }
                .controlSize(.large)
                .padding(16)
                .background(.bar)
            }
            .navigationTitle("내 목소리 녹음")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("닫기") { store.voiceOpen = false } } }
            .overlay(alignment: .top) { ToastView() }
        }
        .tint(Theme.ink)
        .interactiveDismissDisabled(r.step != .idle)   // 녹음 중이거나 아직 안 쓴 녹음이 있을 때 쓸어내려 잃지 않게
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.didEnterBackgroundNotification)) { _ in r.cut() }
        .onReceive(NotificationCenter.default.publisher(for: AVAudioSession.interruptionNotification).receive(on: RunLoop.main)) { _ in r.cut() }
        .onDisappear { r.quit(); store.voiceOpen = false }
    }

    private func begin() { r.start { store.playKey += 1 } }

    private func keep() {
        guard let u = r.file else { return }
        Music.say(nil)
        do {
            try store.voiceKeep(post.id, "me", u, key: r.key)
            store.show("녹음을 넣었어요 · 영상을 만들면 함께 들어가요", 5000)
            store.voiceOpen = false
        } catch { store.show(store.voiceMsg(error), 6000) }
    }
}
