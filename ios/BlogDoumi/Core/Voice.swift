// 릴스 음성의 순수 규칙 (2026-12-29 사용자 요청, 웹 app.js '릴스 음성' 절과 같게): 읽을 문장 짝 맞추기 · 다시 만들어야 하는지 · 말하는 구간.
// 기기 소리 기능(AVFoundation)은 Services/VoiceSound.swift, 화면 동작은 Store/Store+Voice.swift. ios/Checks 가 여기를 점검한다.
import Foundation

/// 글에 저장·공유하는 음성 고르기 (웹 p.voice). of = 그 문장을 쓴 장면 표시, say 의 null = 아직 안 씀, "" = 읽지 않음
struct VoicePick: Codable, Equatable {
    var who: String? = nil        // '' 없음 · f 여성 · m 남성 · me 내 목소리
    var say: [String?]? = nil
    var of: [String]? = nil

    init(who: String? = nil, say: [String?]? = nil, of: [String]? = nil) { self.who = who; self.say = say; self.of = of }
    init(from decoder: Decoder) throws {   // 형이 다르면 그 칸만 버린다
        let c = try decoder.container(keyedBy: CodingKeys.self)
        who = (try? c.decodeIfPresent(String.self, forKey: .who)) ?? nil
        say = (try? c.decodeIfPresent([String?].self, forKey: .say)) ?? nil
        of = (try? c.decodeIfPresent([String].self, forKey: .of)) ?? nil
    }
    enum CodingKeys: String, CodingKey { case who, say, of }
}

/// 만들어 둔 소리 (웹 p._voice 의 한 칸). 이 기기에만: 동기화·백업에 넣지 않는다
struct VoiceMade: Codable, Equatable {
    var key: String               // Rules.voiceKey — 문장이나 장면 길이가 바뀌면 달라진다
    var file: String              // "voice/<id>.m4a"
    var phone: Bool? = nil        // 무료 음성을 다 써서 아이폰 음성으로 읽은 것
}

extension Rules {
    static let VOICE: [(id: String, name: String)] = [("", "없음"), ("f", "여성"), ("m", "남성"), ("me", "내 목소리")]
    static func voiceWho(_ p: Post) -> String { VOICE.contains { $0.id == p.voice?.who } ? p.voice!.who! : "" }
    static func voiceName(_ p: Post) -> String { VOICE.first { $0.id == voiceWho(p) }!.name }

    struct VoiceSpot: Equatable { let k: String; let sec: Double; let t: String }
    /// 읽을 자리: 장면마다 하나 + 끝 카드. k 는 다른 기기의 문장과 짝을 맞추는 표시라 웹과 글자까지 같아야 한다
    static func voiceSpots(_ d: Draft) -> [VoiceSpot] {
        var out: [VoiceSpot] = d.blocks.map { b in
            let s = b.sec ?? 0
            return VoiceSpot(k: "\(b.media.map { String($0) } ?? "null")|\(b.text)", sec: s == 0 || !s.isFinite ? 2 : s, t: b.text)
        }
        if d.hasCard {
            let h = d.cardHead ?? ""
            out.append(VoiceSpot(k: "card|\(h)", sec: cardSec(d), t: h.isEmpty ? "가기 전에 저장해 두세요" : h))
        }
        return out
    }

    /// 지금 장면에 맞는 읽을 문장. 초안을 고쳐 달라진 장면은 nil (서버가 그 장면만 새로 쓴다)
    static func sayOf(_ p: Post) -> [String?] {
        guard let d = p.draft else { return [] }
        let say = p.voice?.say ?? []
        var old: [(k: String, t: String?)] = (p.voice?.of ?? []).enumerated().map { (k: $1, t: $0 < say.count ? say[$0] : nil) }
        return voiceSpots(d).map { (x: VoiceSpot) -> String? in
            guard let i = old.firstIndex(where: { $0.k == x.k }) else { return nil }
            return old.remove(at: i).t
        }
    }

    /// 녹음(me)은 문장을 고쳐도 그대로, 장면 길이가 바뀌면 다시
    static func voiceKey(_ p: Post, _ who: String) -> String {
        guard let d = p.draft else { return "" }
        let secs = voiceSpots(d).map { String($0.sec) }.joined(separator: ",")
        return who + "\n" + secs + (who == "me" ? "" : "\n" + sayOf(p).map { $0.map { "=" + $0 } ?? "-" }.joined(separator: "\n"))
    }

    /// 지금 글에 맞는 소리 (없거나 바뀌었으면 nil)
    static func voiceMade(_ p: Post) -> VoiceMade? {
        let who = voiceWho(p)
        guard !who.isEmpty, let v = p.voiceMade?[who], v.key == voiceKey(p, who) else { return nil }
        return v
    }

    /// 이보다 길면 장면 안에 다 못 읽는다 (서버 voice_max·웹 sayMax 와 같게)
    static func sayLong(_ t: String, _ sec: Double) -> Bool {
        Double(t.filter { !$0.isWhitespace }.count) > max(4, ((sec - 0.2) * 6).rounded(.down) * 1.35)
    }

    /// 고친 문장: 줄바꿈·겹친 빈칸은 하나로, 120자까지
    static func sayClean(_ t: String) -> String {
        String(t.split(whereSeparator: { $0.isWhitespace }).joined(separator: " ").prefix(120))
    }

    struct Talk: Equatable { var seg: [[Double]]; var gain: Double }
    /// 말하는 구간과 소리 크기 (웹 voiceTalk): 0.05초마다 크기를 재고, 0.8초보다 짧은 쉼은 이어진 말로. 작게 녹음된 목소리는 키운다
    static func voiceTalk(_ x: [Float], rate: Double) -> Talk {
        let w = Int((rate / 20).rounded())
        guard w > 0 else { return Talk(seg: [], gain: 1) }
        var r: [Double] = []
        var i = 0
        while i + w <= x.count {
            var e: Float = 0
            for j in i..<(i + w) { e += x[j] * x[j] }
            r.append((Double(e) / Double(w)).squareRoot())
            i += w
        }
        let cut = max(0.004, (r.max() ?? 0) * 0.12)
        var seg: [[Double]] = []
        var sum = 0.0, n = 0.0
        for (k, v) in r.enumerated() where v > cut {
            sum += v * v; n += 1
            let t = Double(k) / 20
            if let l = seg.last, t - l[1] < 0.8 { seg[seg.count - 1][1] = t + 0.05 } else { seg.append([t, t + 0.05]) }
        }
        return Talk(seg: seg, gain: n == 0 ? 1 : min(8, max(0.5, 0.15 / (sum / n).squareRoot())))
    }

    static let DUCK = 0.22
    /// t 초의 음악·현장음 크기 (웹 voiceDuck): 말하기 0.15초 전부터 내려가 0.22배, 끝나고 0.1초 뒤부터 0.3초 동안 올라온다
    static func duckAt(_ seg: [[Double]], _ t: Double) -> Double {
        var v = 1.0
        for s in seg {
            let a = s[0], b = s[1] + 0.1
            if t > a - 0.15 && t < b + 0.3 {
                let q = t < a ? (a - t) / 0.15 : t <= b ? 0 : (t - b) / 0.3
                v = min(v, DUCK + (1 - DUCK) * q)
            }
        }
        return v
    }
    /// 그 크기가 꺾이는 시각들 (사이는 곧은 선)
    static func duckMarks(_ seg: [[Double]]) -> [Double] { seg.flatMap { [$0[0] - 0.15, $0[0], $0[1] + 0.1, $0[1] + 0.4] } }

    /// 아이폰 음성으로 읽을 때 문장마다 놓을 시각 (서버 lay_say 와 같게): 장면 시작 + 0.12초, 앞 문장이 안 끝났으면 그만큼 민다
    static func voiceStart(_ secs: [Double], _ i: Int, after end: Double) -> Double { max(end, secs[..<i].reduce(0, +) + 0.12) }
}
