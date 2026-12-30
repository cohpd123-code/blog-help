// 릴스 음성의 소리 파일: 읽기·쓰기 · 영상에 넣을 크기로 키우기 · 아이폰에 든 한국어 음성으로 대신 읽기 (무료 음성을 다 쓴 날).
// MainActor 아님. 규칙(말하는 구간·크기)은 Core/Voice.swift.
import AVFoundation

/// 사용자에게 그대로 보여 줄 음성 오류 (웹 sayErr)
struct VoiceErr: Error { let text: String }

enum VoiceSound {
    /// 첫 채널의 소리값 전부
    static func read(_ u: URL) throws -> (x: [Float], rate: Double) {
        let f = try AVAudioFile(forReading: u)
        let fmt = f.processingFormat
        var x: [Float] = []
        x.reserveCapacity(Int(max(0, f.length)))
        while f.framePosition < f.length {
            guard let buf = AVAudioPCMBuffer(pcmFormat: fmt, frameCapacity: 65536) else { throw CocoaError(.fileReadUnknown) }
            try f.read(into: buf)
            guard buf.frameLength > 0, let ch = buf.floatChannelData else { break }
            x.append(contentsOf: UnsafeBufferPointer(start: ch[0], count: Int(buf.frameLength)))
        }
        return (x, fmt.sampleRate)
    }

    /// 소리값을 파일로 (.m4a = 작게 보관, .caf = 섞기 전 임시). 파일은 이 함수가 끝날 때 닫힌다
    static func write(_ x: [Float], rate: Double, to u: URL) throws {
        guard !x.isEmpty, let fmt = AVAudioFormat(standardFormatWithSampleRate: rate, channels: 1),
              let buf = AVAudioPCMBuffer(pcmFormat: fmt, frameCapacity: AVAudioFrameCount(x.count)), let ch = buf.floatChannelData
        else { throw CocoaError(.fileWriteUnknown) }
        x.withUnsafeBufferPointer { ch[0].update(from: $0.baseAddress!, count: x.count) }
        buf.frameLength = AVAudioFrameCount(x.count)
        let aac: [String: Any] = [AVFormatIDKey: Int(kAudioFormatMPEG4AAC), AVSampleRateKey: rate, AVNumberOfChannelsKey: 1]
        let pcm: [String: Any] = [AVFormatIDKey: Int(kAudioFormatLinearPCM), AVSampleRateKey: rate, AVNumberOfChannelsKey: 1,
                                  AVLinearPCMBitDepthKey: 32, AVLinearPCMIsFloatKey: true, AVLinearPCMIsBigEndianKey: false, AVLinearPCMIsNonInterleaved: false]
        let f = try AVAudioFile(forWriting: u, settings: u.pathExtension == "m4a" ? aac : pcm)
        try f.write(from: buf)
    }

    /// 영상에 섞을 파일: 크기를 미리 맞춘다 (AVAudioMix 는 1배보다 크게 못 키운다). seg = 말하는 구간. 쓴 뒤 폴더째 지울 것
    static func loud(_ u: URL) throws -> (url: URL, seg: [[Double]]) {
        let s = try read(u)
        guard !s.x.isEmpty else { throw CocoaError(.fileReadCorruptFile) }
        let t = Rules.voiceTalk(s.x, rate: s.rate), g = Float(t.gain)
        let out = Disk.tempURL("voice.caf")
        // 말+음악+효과음을 더할 때 넘쳐 찌그러지지 않게: 큰 곳은 둥글게 누르고 음악 자리를 남긴다 (릴스회의_V05 4차)
        try write(s.x.map { v in
            let a = abs(v * g), y = a <= 0.8 ? a : 0.8 + 0.19 * tanhf((a - 0.8) / 0.19)
            return (v < 0 ? -y : y) * 0.8
        }, rate: s.rate, to: out)
        return (out, t.seg)
    }

    // ---------- 아이폰에 들어 있는 음성 (AVSpeechSynthesizer.write, 스피커로는 안 나감) ----------
    /// 고른 성별의 한국어 음성, 없으면 있는 한국어 음성. 같은 조건이면 더 좋은 음질
    static func korean(_ who: String) -> AVSpeechSynthesisVoice? {
        let all = AVSpeechSynthesisVoice.speechVoices().filter { $0.language.hasPrefix("ko") }.sorted { $0.quality.rawValue > $1.quality.rawValue }
        return all.first { $0.gender == (who == "m" ? .male : .female) } ?? all.first ?? AVSpeechSynthesisVoice(language: "ko-KR")
    }

    /// 장면마다 읽어 영상 길이만큼의 파일 하나로. 앞 문장이 길면 다음 문장을 민다(겹치지 않게). 한국어 음성이 없거나 못 읽으면 nil, long = 끝까지 못 읽고 잘림
    static func phone(_ say: [String?], secs: [Double], who: String) async -> (url: URL, long: Bool)? {
        guard let voice = korean(who) else { return nil }
        let pitch: Float = who == "m" && voice.gender != .male ? 0.8 : 1.1   // 남성 음성을 안 받아 둔 폰이면 낮은 목소리로
        let usual = AVSpeechUtteranceDefaultSpeechRate + 0.04   // 처음부터 조금 빠르게 (사용자 2026-12-30)
        let on = say.indices.filter { !(say[$0] ?? "").isEmpty && $0 < secs.count }
        let total = secs.reduce(0, +)
        var out: [Float] = [], rate = 0.0, end = 0.0
        for (n, i) in on.enumerated() {
            let t = say[i] ?? "", at = Rules.voiceStart(secs, i, after: end)
            let room = (n + 1 < on.count ? secs[..<on[n + 1]].reduce(0, +) + 0.12 : total) - at - 0.05
            guard var s = await Speaker().say(t, voice: voice, rate: usual, pitch: pitch) else { return nil }
            let long = Double(s.x.count) / s.rate / max(0.1, room)
            if long > 1 {   // ponytail: 빠르기 값은 배속과 정확히 비례하지 않음. 0.5 → 0.6 이 약 1.25배
                let fast = min(0.62, usual + Float(min(0.25, long - 1)) * 0.4)
                if let q = await Speaker().say(t, voice: voice, rate: fast, pitch: pitch) { s = q }
            }
            if rate == 0 { rate = s.rate; out = [Float](repeating: 0, count: Int(total * rate)) }
            guard s.rate == rate else { return nil }
            let from = Int(at * rate)
            for (k, v) in s.x.enumerated() where from + k < out.count { out[from + k] += v }
            end = at + Double(s.x.count) / rate
        }
        guard rate > 0 else { return nil }
        let u = Disk.tempURL("phone.m4a")
        return (try? write(out, rate: rate, to: u)) == nil ? nil : (u, end > total + 0.15)
    }
}

/// 문장 하나를 소리값으로. 끝 신호가 안 오면 20초 뒤 받은 데까지
private final class Speaker: @unchecked Sendable {
    private let synth = AVSpeechSynthesizer()
    private let lock = NSLock()
    private var x: [Float] = []
    private var rate = 0.0
    private var wait: CheckedContinuation<Void, Never>? = nil

    func say(_ text: String, voice: AVSpeechSynthesisVoice, rate speed: Float, pitch: Float) async -> (x: [Float], rate: Double)? {
        let u = AVSpeechUtterance(string: text)
        u.voice = voice
        u.rate = speed
        u.pitchMultiplier = pitch
        await withCheckedContinuation { (c: CheckedContinuation<Void, Never>) in
            wait = c
            synth.write(u) { [self] b in
                guard let p = b as? AVAudioPCMBuffer, p.frameLength > 0 else { finish(); return }
                take(p)
            }
            DispatchQueue.global().asyncAfter(deadline: .now() + 20) { [self] in finish() }
        }
        return lock.withLock {
            guard rate > 0, let a = x.firstIndex(where: { abs($0) > 0.003 }), let z = x.lastIndex(where: { abs($0) > 0.003 }) else { return nil }
            return (Array(x[a...z]), rate)   // 앞뒤 조용한 곳은 잘라 장면 시작에 맞춘다
        }
    }

    private func take(_ p: AVAudioPCMBuffer) {
        let n = Int(p.frameLength), step = p.format.isInterleaved ? Int(p.format.channelCount) : 1
        lock.withLock {
            rate = p.format.sampleRate
            if let f = p.floatChannelData { for i in 0..<n { x.append(f[0][i * step]) } }
            else if let s = p.int16ChannelData { for i in 0..<n { x.append(Float(s[0][i * step]) / 32768) } }
            else if let s = p.int32ChannelData { for i in 0..<n { x.append(Float(s[0][i * step]) / 2147483648) } }
        }
    }

    private func finish() {
        let c: CheckedContinuation<Void, Never>? = lock.withLock { defer { wait = nil }; return wait }
        c?.resume()
    }
}
