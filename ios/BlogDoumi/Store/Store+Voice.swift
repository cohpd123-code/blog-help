// 릴스 음성 동작 (웹 app.js voicePick·voiceMake·makeReel 과 같게): 고르기 · 문장 고치기 · 서버에서 만들기 · 아이폰 음성으로 대신 · 녹음 저장.
// 규칙은 Core/Voice.swift, 소리 파일은 Services/VoiceSound.swift, 화면은 UI/VoiceViews.swift.
import UIKit

private struct VoiceReq: Encodable { let info: Info; let draft: Draft; let who: String; let say: [String?] }

extension Store {
    /// 지금 글에 맞는 음성 파일 (없음을 골랐거나 아직 없거나 바뀌었으면 nil)
    func voiceURL(_ p: Post) -> URL? {
        guard let v = Rules.voiceMade(p) else { return nil }
        let u = Disk.url(v.file)
        return FileManager.default.fileExists(atPath: u.path) ? u : nil
    }

    func voicePick(_ who: String) {
        guard let p = cur, voiceBusy == nil else { return }
        Music.say(nil)
        Music.play("")
        edit(p.id) { q in q.voice = q.voice ?? VoicePick(); q.voice?.who = who }
    }

    /// 읽을 문장 고치기. 고치지 않은 nil 은 nil 그대로 (만들 때 새로 써 준다)
    func voiceSay(_ i: Int, _ text: String) {
        guard let p = cur, let d = p.draft else { return }
        var say = Rules.sayOf(p)
        let t = Rules.sayClean(text)
        guard say.indices.contains(i), (say[i] ?? "") != t else { return }
        say[i] = t
        Music.say(nil)
        edit(p.id, soon: true) { q in
            q.voice = q.voice ?? VoicePick()
            q.voice?.say = say
            q.voice?.of = Rules.voiceSpots(d).map { $0.k }
        }
    }

    /// [음성 만들기]: 끝나면 바로 들려 준다
    func voiceRun() {
        guard let p = cur else { return }
        let id = p.id, who = Rules.voiceWho(p)
        Task {
            do {
                try await self.voiceMake(id, who)
                if self.curID == id, let q = self.post(id) { Music.say(self.voiceURL(q)) }
            } catch { self.show(self.voiceMsg(error), 8000) }
        }
    }

    func voicePlay() {
        guard let p = cur else { return }
        Music.play("")
        Music.say(Music.saying ? nil : voiceURL(p))
    }

    func voiceMsg(_ e: Error) -> String { (e as? VoiceErr)?.text ?? failMsg(e) }

    /// 읽을 문장(빈 것만 서버가 씀) + 음성. who 가 '' 면 문장만
    func voiceMake(_ id: String, _ who: String) async throws {
        guard voiceBusy == nil else { throw VoiceErr(text: "음성을 만드는 중이에요 · 끝난 뒤 눌러 주세요") }
        guard let p = post(id), let d = p.draft else { throw VoiceErr(text: "초안이 없어요. 다시 눌러 주세요") }
        voiceBusy = id
        defer { voiceBusy = nil }
        let spots = Rules.voiceSpots(d), from = Date()
        let start = try await API.post("/api/voice", VoiceReq(info: infoFor(p), draft: d, who: who, say: Rules.sayOf(p)), as: VoiceJob.self)
        var got: VoiceResult? = nil
        while got == nil {
            try await Task.sleep(nanoseconds: 1_000_000_000)
            let late = Date().timeIntervalSince(from) > 240
            do {
                let r = try await API.get("/api/job/\(start.job)", as: VoicePoll.self)
                if r.status == "error" { throw VoiceErr(text: r.error ?? "음성을 만들지 못했어요. 다시 눌러 주세요") }
                if r.status != "run" { got = r.result ?? VoiceResult(say: nil, audio: nil, limit: nil, fail: nil, long: nil) }
            } catch let f as API.Fail where f.status == 0 && !late { continue }   // 잠깐 끊긴 것은 기다린다
            if got == nil && late { throw VoiceErr(text: "음성이 너무 늦어요. 잠시 뒤 다시 눌러 주세요") }
        }
        guard let r = got, let say = r.say else { throw VoiceErr(text: "음성을 만들지 못했어요. 다시 눌러 주세요") }
        let moved = VoiceErr(text: "그사이 장면이 바뀌었어요. 다시 눌러 주세요")
        func fits() -> Bool { post(id)?.draft.map { Rules.voiceSpots($0) == spots } == true }   // 장면 표시와 초가 모두 그대로인가
        guard fits() else { throw moved }
        edit(id) { q in
            q.voice = q.voice ?? VoicePick()
            q.voice?.say = say
            q.voice?.of = spots.map { $0.k }
        }
        if who.isEmpty { return }
        guard say.contains(where: { !($0 ?? "").isEmpty }) else { throw VoiceErr(text: "읽을 문장이 모두 비어 있어요 · 문장을 적거나 [없음]을 골라 주세요") }
        guard let q = post(id) else { throw moved }
        let key = Rules.voiceKey(q, who)   // 이 문장·길이로 만든 소리. 기다리는 동안 고치면 달라져 다시 만들게 된다
        let cut = "문장이 길어 끝까지 못 읽어요 · 조금 줄여 주세요"
        if let a = r.audio {
            let tmp = Disk.tempURL("voice.m4a")
            let ok: Bool = try await Task.detached {   // 화면이 멈칫하지 않게
                guard let data = Data(base64Encoded: a) else { return false }
                do { try data.write(to: tmp) } catch { throw VoiceErr(text: "기기 저장 공간이 부족해요. 끝난 글을 지워 주세요") }
                return true
            }.value
            guard ok else { throw VoiceErr(text: "음성을 받지 못했어요. 다시 눌러 주세요") }
            guard fits() else { throw moved }
            try voiceKeep(id, who, tmp, key: key)
            if r.long == true { show(cut, 8000) }
            return
        }
        // 무료 음성을 다 썼거나 AI 가 응답하지 않음 → 아이폰에 든 한국어 음성으로
        let limit = r.limit == true
        guard limit || r.fail == true else { throw VoiceErr(text: "음성을 만들지 못했어요. 다시 눌러 주세요") }
        guard let u = await VoiceSound.phone(say, secs: spots.map { $0.sec }, who: who) else {
            throw VoiceErr(text: !limit ? "AI 음성이 응답하지 않아요. 잠시 뒤 다시 눌러 주세요" : "오늘 무료 음성을 다 썼어요 (오후 5시쯤 다시 채워져요). 지금은 [내 목소리]로 녹음하거나 [없음]을 골라 주세요")
        }
        guard fits() else { throw moved }
        try voiceKeep(id, who, u.url, key: key, phone: true)
        show((limit ? "오늘 무료 음성을 다 써서" : "AI 음성이 응답하지 않아서") + " 아이폰에 들어 있는 음성으로 읽었어요" + (u.long ? " · " + cut : ""), u.long ? 8000 : 7000)
    }

    /// 만든 소리(임시 파일)를 이 글 것으로 옮기고, 이제 안 쓰는 파일은 지운다
    func voiceKeep(_ id: String, _ who: String, _ tmp: URL, key: String, phone: Bool = false) throws {
        guard post(id) != nil else { throw VoiceErr(text: "글이 지워졌어요") }
        let rel = "voice/\(Rules.uid()).m4a"   // 새로 만들 때마다 이름이 달라 예전 목소리 영상을 다시 쓰지 않는다 (igSame)
        do { try FileManager.default.moveItem(at: tmp, to: Disk.url(rel)) } catch { throw VoiceErr(text: "기기 저장 공간이 부족해요. 끝난 글을 지워 주세요") }
        try? FileManager.default.removeItem(at: tmp.deletingLastPathComponent())
        edit(id) { q in
            var m = q.voiceMade ?? [:]
            m[who] = VoiceMade(key: key, file: rel, phone: phone ? true : nil)
            q.voiceMade = m
        }
        sweepVoice()
    }

    func sweepVoice() { Disk.sweepVoice(keepingFor: posts + bin, loadFailed: loadFailed) }

    /// 영상을 만들기 전에 막을 것: 내 목소리를 골랐는데 녹음이 없음 (여성·남성은 reelVoice 가 먼저 만든다)
    func voiceGap(_ p: Post) -> String? {
        Rules.voiceWho(p) == "me" && voiceURL(p) == nil ? "내 목소리를 아직 녹음하지 않았어요 · 초안의 [음성]에서 녹음하거나 [없음]을 골라 주세요" : nil
    }

    /// 영상에 넣을 음성. 없음이면 nil, 골랐는데 없거나 바뀌었으면 먼저 만든다 (웹 makeReel)
    func reelVoice(_ id: String) async throws -> URL? {
        guard let p = post(id), !Rules.voiceWho(p).isEmpty else { return nil }
        if let u = voiceURL(p) { return u }
        if let gap = voiceGap(p) { throw VoiceErr(text: gap) }
        try await voiceMake(id, Rules.voiceWho(p))
        guard let q = post(id), let u = voiceURL(q) else { throw VoiceErr(text: "그사이 글이 바뀌었어요. 다시 눌러 주세요") }
        return u
    }

    /// [읽을 문장 만들기] (내 목소리): 소리 없이 문장만
    func voiceLines() {
        guard let id = curID else { return }
        Task { do { try await self.voiceMake(id, "") } catch { self.show(self.voiceMsg(error), 8000) } }
    }

    /// [녹음하기]: 읽을 문장이 없는 장면은 자막을 보여 준다
    func voiceRecOpen() {
        guard let p = cur, voiceBusy == nil else { return }
        if reelMissing(p) { show(missingMsg(p), 8000); return }
        Music.say(nil)
        Music.play("")
        voiceOpen = true
    }
}

private struct VoiceJob: Decodable { let job: String }
private struct VoiceResult: Decodable { let say: [String?]?; let audio: String?; let limit: Bool?; let fail: Bool?; let long: Bool? }
private struct VoicePoll: Decodable { let status: String?; let error: String?; let result: VoiceResult? }
