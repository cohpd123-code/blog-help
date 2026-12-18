// 색·버튼·종이 카드. 화면명세 22장 값 그대로 (택배 송장 콘셉트).
import SwiftUI

private func hex(_ v: UInt32) -> Color {
    Color(red: Double((v >> 16) & 0xff) / 255, green: Double((v >> 8) & 0xff) / 255, blue: Double(v & 0xff) / 255)
}

enum Theme {
    static let kraft = hex(0xc9a77c)        // 전체 바탕
    static let kraft2 = hex(0xbd9a6f)
    static let kraftInk = hex(0x3b2b19)     // 바탕 위 글씨
    static let paper = hex(0xffffff)
    static let paper2 = hex(0xf7f2ea)
    static let ink = hex(0x17140f)          // 글씨·상단 바·카드 테두리
    static let ink2 = hex(0x4a3f33)
    static let ink3 = hex(0x6f6355)         // 회색 글씨, 견본 띠
    static let line = hex(0xcfc5b6)
    static let hair = hex(0xe3dbcf)
    static let warn = hex(0xb42318)
    static let ok = hex(0x17713a)
    static let mark = hex(0xffe14d)         // 형광펜·따라하기 테두리
    static let link = hex(0x1d4fd8)         // 해시태그 파란 글씨
    static let shadow = Color(red: 59 / 255, green: 43 / 255, blue: 25 / 255).opacity(0.45)

    // 유형 색 (없거나 모르는 유형은 체험단 색 = 웹 TC 기본값 'exp')
    static func typeColor(_ t: String) -> Color {
        switch t {
        case "제품리뷰", "prod": return hex(0x1d4fd8)
        case "쿠팡", "cp": return hex(0xc81e2a)
        case "내돈내산", "own": return hex(0x2f6b3a)
        default: return hex(0xc9480a)
        }
    }

    // 채널 색 (저장값 '블로그'·'인스타'·'둘다' 또는 코드 blog·ig·both)
    static func chanColor(_ c: String) -> Color {
        switch c {
        case "인스타", "ig": return hex(0xc1356b)
        case "둘다", "both": return hex(0x6b4bb4)
        default: return hex(0x03a94d)
        }
    }

    // 숫자 고정폭 글꼴 (tabular-nums)
    static func mono(_ size: CGFloat, _ weight: Font.Weight = .regular) -> Font {
        Font.system(size: size, weight: weight).monospacedDigit()
    }
}

// 검은 강조 버튼. 높이 48(작은 것 38), 눌리면 1pt 내려감
struct InkButton: ButtonStyle {
    var small = false
    @Environment(\.isEnabled) private var enabled: Bool

    init(small: Bool = false) { self.small = small }

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: small ? 14 : 16, weight: .bold))
            .foregroundStyle(Color.white)
            .padding(.horizontal, small ? 12 : 16)
            .frame(minHeight: small ? 38 : 48)
            .background(RoundedRectangle(cornerRadius: 4).fill(Theme.ink))
            .opacity(enabled ? 1 : 0.4)
            .offset(y: configuration.isPressed ? 1 : 0)
    }
}

// 흰 바탕 1.5pt 검은 테두리 버튼
struct LineButton: ButtonStyle {
    var small = false
    @Environment(\.isEnabled) private var enabled: Bool

    init(small: Bool = false) { self.small = small }

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: small ? 14 : 16, weight: .semibold))
            .foregroundStyle(Theme.ink)
            .padding(.horizontal, small ? 12 : 16)
            .frame(minHeight: small ? 38 : 48)
            .background(RoundedRectangle(cornerRadius: 4).fill(Theme.paper))
            .overlay(RoundedRectangle(cornerRadius: 4).stroke(Theme.ink, lineWidth: 1.5))
            .opacity(enabled ? 1 : 0.4)
            .offset(y: configuration.isPressed ? 1 : 0)
    }
}

extension View {
    // 종이 카드: 흰 바탕 + 1.5pt 테두리 + 아래 2pt 번지지 않는 그림자, 모서리 4
    func paper() -> some View {
        self
            .background(Theme.paper)
            .clipShape(RoundedRectangle(cornerRadius: 4))
            .overlay(RoundedRectangle(cornerRadius: 4).stroke(Theme.ink, lineWidth: 1.5))
            .background(RoundedRectangle(cornerRadius: 4).fill(Theme.shadow).offset(y: 2))   // radius 0, y 2 그림자
    }
}
