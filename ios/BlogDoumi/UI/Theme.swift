// 색. 네이티브앱_UI재설계_확정_V01 2-4·아이폰 V01 6-1: 강조색 하나(Theme.brand)만 직접 정하고 나머지는 시스템 색.
import SwiftUI
import UIKit

private func uhex(_ v: UInt32) -> UIColor {
    UIColor(red: CGFloat((v >> 16) & 0xff) / 255, green: CGFloat((v >> 8) & 0xff) / 255, blue: CGFloat(v & 0xff) / 255, alpha: 1)
}

private func hex(_ v: UInt32) -> Color { Color(uiColor: uhex(v)) }

enum Theme {
    // 강조색: 밝은 모드 #B8441F(흰 글자 대비 5.4:1) / 어두운 모드 #E8673F. 앱 아이콘은 #D2552F 그대로
    static let brand = Color(uiColor: UIColor { t in t.userInterfaceStyle == .dark ? uhex(0xE8673F) : uhex(0xB8441F) })

    // 시스템 색 (어두운 모드 자동)
    static let bg = Color(uiColor: .systemGroupedBackground)              // 화면 바탕
    static let card = Color(uiColor: .secondarySystemGroupedBackground)   // 흰(어두우면 진회색) 묶음
    static let fill = Color(uiColor: .secondarySystemFill)                // 회색 칩·입력칸
    static let link = Color(uiColor: .link)                               // 해시태그·지도 링크

    // [확인 필요] 형광펜: 노랑 바탕 + 검은 글자 고정 (어두운 모드에서도)
    static let mark = hex(0xFFE14D)
    static let markInk = hex(0x17140F)

    // 유형 색 (작은 점에만. 없거나 모르는 유형은 체험단 색 = 웹 TC 기본값 'exp')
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
}
