// 3.7 웹 규칙 공유 (웹규칙공유_설계_V01.md 4장): 웹과 같은 static/rules.js 를 JavaScriptCore 로 그대로 실행한다.
// 입구는 rules.js 끝의 rulesCall(이름, 인자 JSON 배열) 하나. 인자는 JSON 글자로만 넘겨 스크립트 끼워넣기가 없다.
// 실패하거나(rules.js 없음·옛 엔진·예외) 결과 모양이 다르면 nil → Rules.swift 가 예전 Swift 본문으로 대신한다.
// 메인 액터(화면·버튼)와 Checks 에서만 부른다. 영상 스레드는 네이티브 함수만 쓴다 (JSC 다중 스레드는 확인 안 함).
import Foundation
import JavaScriptCore

enum RulesJS {
    /// rules.js 내용. 앱은 번들의 Resources/rules.js, Checks 는 첫 호출 전에 파일에서 읽어 넣는다
    static var source: String? = Bundle.main.url(forResource: "rules", withExtension: "js")
        .flatMap { try? String(contentsOf: $0, encoding: .utf8) }
    /// 대신 쓴(예전 Swift 본문) 횟수와 마지막 이유 — 촬영 모드·Checks 가 본다
    private(set) static var fallbacks = 0
    private(set) static var lastError = ""

    private static let lock = NSLock()
    private static var made = false
    private static var context: JSContext? = nil
    private static var memo: [String: (key: String, out: String)] = [:]   // 이름별 마지막 입력 → 출력 (body 가 같은 값을 여러 번 부름)

    /// 규칙 엔진이 켜졌는가 (처음 물을 때 만든다)
    static var ready: Bool {
        lock.lock(); defer { lock.unlock() }
        return ctx() != nil
    }

    static func resetCounts() {
        lock.lock(); defer { lock.unlock() }
        fallbacks = 0
        lastError = ""
    }

    // 잠금 안에서만 부른다
    private static func ctx() -> JSContext? {
        if made { return context }
        made = true
        guard let src = source, !src.isEmpty, let c = JSContext() else { lastError = "rules.js 없음"; return nil }
        c.exceptionHandler = { cx, e in   // 기본 처리(exception 에 담기)를 그대로 하고 이유를 남긴다
            cx?.exception = e
            lastError = e?.toString() ?? "예외"
        }
        c.evaluateScript(src, withSourceURL: URL(string: "rules.js"))
        // 기능 확인: rules.js 가 쓰는 .at()·그림 글자 정규식이 되고 입구가 있어야 켠다
        let ok = c.evaluateScript("typeof rulesCall === 'function' && typeof [].at === 'function' && /\\p{Extended_Pictographic}/u.test('📍')")
        guard c.exception == nil, ok?.toBool() == true else {
            if lastError.isEmpty { lastError = "기능 확인 실패" }
            return nil
        }
        context = c
        return c
    }

    private struct Box: Encodable {
        let v: any Encodable
        func encode(to encoder: Encoder) throws { try v.encode(to: encoder) }
    }

    /// rulesCall 결과 JSON 글자 (실패면 nil)
    static func raw(_ name: String, _ args: [any Encodable]) -> String? {
        let enc = JSONEncoder()
        enc.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]   // 같은 값이면 같은 글자 → 기억이 맞는다
        guard let d = try? enc.encode(args.map { Box(v: $0) }) else { return miss("인자 JSON 실패") }
        let key = String(decoding: d, as: UTF8.self)
        lock.lock(); defer { lock.unlock() }
        if let m = memo[name], m.key == key { return m.out }
        guard let c = ctx(), let fn = c.objectForKeyedSubscript("rulesCall") else { return missLocked("엔진 꺼짐") }
        c.exception = nil
        let r = fn.call(withArguments: [name, key])
        guard c.exception == nil, let r = r, r.isString, let out = r.toString() else { return missLocked("\(name) 실행 실패: \(lastError)") }
        memo[name] = (key, out)
        return out
    }

    /// 인자를 이미 만든 JSON 배열 글자로 넘긴다 (동기화: 서버에서 받은 모양이 자유로운 글). 결과 JSON 글자, 실패면 nil.
    /// 기억(memo)은 쓰지 않는다 (글 전체가 들어가 크고, 같은 입력이 거의 없음)
    static func rawJSON(_ name: String, _ argsJSON: String) -> String? {
        lock.lock(); defer { lock.unlock() }
        guard let c = ctx(), let fn = c.objectForKeyedSubscript("rulesCall") else { return missLocked("엔진 꺼짐") }
        c.exception = nil
        let r = fn.call(withArguments: [name, argsJSON])
        guard c.exception == nil, let r = r, r.isString, let out = r.toString() else { return missLocked("\(name) 실행 실패: \(lastError)") }
        return out
    }

    /// 결과를 형 T 로 (글자 하나도 JSON 글자라 그대로 decode)
    static func call<T: Decodable>(_ name: String, _ args: [any Encodable]) -> T? {
        guard let s = raw(name, args) else { return nil }
        guard let v = try? JSONDecoder().decode(T.self, from: Data(s.utf8)) else { return miss("\(name) 결과 모양이 달라요") }
        return v
    }

    /// JSON 객체 json 의 field 키 순서 (Swift 사전은 순서를 잃어서, 웹 Object.entries 순서를 JS 에 묻는다)
    static func keys(_ json: String, _ field: String) -> [String]? {
        lock.lock(); defer { lock.unlock() }
        guard let c = ctx(), let f = c.evaluateScript("(s, k) => JSON.stringify(Object.keys(JSON.parse(s)[k] || {}))") else { return nil }
        guard let s = f.call(withArguments: [json, field])?.toString(), c.exception == nil else { c.exception = nil; return nil }
        return try? JSONDecoder().decode([String].self, from: Data(s.utf8))
    }

    private static func miss<T>(_ why: String) -> T? {
        lock.lock(); defer { lock.unlock() }
        return missLocked(why)
    }

    private static func missLocked<T>(_ why: String) -> T? {
        fallbacks += 1
        lastError = why
        return nil
    }
}
