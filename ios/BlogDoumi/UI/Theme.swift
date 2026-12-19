// 색. 네이티브앱_웹반영_확정_V01 2-1: 앱 강조색 = 잉크(채운 버튼·체크·고른 칩). 주황(brand)은 '지금' 표시 4곳만
// (로고·지금 고른 사진·따라하기 테두리·작업 중 빙글이). 바탕·칸은 시스템 색. 테이프·[확인 필요]는 두 모드 고정색.
import SwiftUI
import UIKit

private func uhex(_ v: UInt32) -> UIColor {
    UIColor(red: CGFloat((v >> 16) & 0xff) / 255, green: CGFloat((v >> 8) & 0xff) / 255, blue: CGFloat(v & 0xff) / 255, alpha: 1)
}

private func hex(_ v: UInt32) -> Color { Color(uiColor: uhex(v)) }

private func dyn(_ light: UInt32, _ dark: UInt32) -> Color {
    Color(uiColor: UIColor { t in t.userInterfaceStyle == .dark ? uhex(dark) : uhex(light) })
}

enum Theme {
    // 잉크: 채운 버튼 바탕·끝난 단계·마감 막대 보통·고른 칩. 어두운 모드는 밝게 뒤집는다 (웹 --ink)
    static let ink = dyn(0x16181B, 0xE4E6E1)
    // 잉크 위 글자 (어두운 모드 밝은 버튼 위 흰 글자가 안 보여서 따로 정함)
    static let onInk = dyn(0xFFFFFF, 0x16181B)
    // 흰 글자가 고정인 시스템 붙여넣기 버튼(PasteButton) 바탕: 주 버튼(잉크)보다 한 단계 약한 회색
    static let pasteFill = dyn(0x575D64, 0x636366)
    // 주황 '지금' 표시: 밝은 #B8441F / 어두운 #E8673F
    static let brand = dyn(0xB8441F, 0xE8673F)
    // 달력(DatePicker) 강조색: 밝은 = 잉크, 어두운 = 진회색 (오늘을 고르면 흰 숫자가 이 색 원 위에 그려짐, 흰 글자 5.9:1)
    static let dateTint = dyn(0x16181B, 0x636366)
    // 로고 바탕: 앱 아이콘처럼 두 모드 고정
    static let logo = hex(0xB8441F)
    // 빨간 글자 (고칠 것·마감 임박·오류). 시스템 빨강(#FF3B30)은 흰 바탕 작은 글자 대비가 모자라 밝은 모드만 바꿈
    static let warn = Color(uiColor: UIColor { t in t.userInterfaceStyle == .dark ? UIColor.systemRed : uhex(0xC2321F) })

    // 시스템 색 (어두운 모드 자동)
    static let bg = Color(uiColor: .systemGroupedBackground)              // 화면 바탕
    static let card = Color(uiColor: .secondarySystemGroupedBackground)   // 흰(어두우면 진회색) 묶음
    static let fill = Color(uiColor: .secondarySystemFill)                // 회색 칩·입력칸
    static let link = Color(uiColor: .link)                               // 해시태그·지도 링크

    // [확인 필요]: 연빨강 바탕 + 진빨강 글자 + 빨간 밑줄, 두 모드 고정 (웹 .blk mark)
    static let mark = hex(0xFDECE8)
    static let markInk = hex(0x8E2213)
    static let markLine = hex(0xC2321F)

    // 테이프: 글 종류 색 (웹 theme.css .t-exp 등 그대로, 두 모드 고정). 모르거나 비었으면 회색 #E2E4DF
    static func tape(_ t: String) -> Color {
        switch t {
        case "체험단", "exp": return hex(0xF4A587)
        case "제품리뷰", "prod": return hex(0xA9C8F2)
        case "쿠팡", "cp": return hex(0xF2DA6E)
        case "내돈내산", "own": return hex(0xA6DBC3)
        default: return hex(0xE2E4DF)
        }
    }
    static let tapeInk = hex(0x16181B)   // 모든 테이프·「대표」 위 글자 (두 모드 고정)
    static let rep = hex(0xF4A587)       // 「대표」 라벨 바탕
}
