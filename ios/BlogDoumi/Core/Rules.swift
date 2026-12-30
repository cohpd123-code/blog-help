// 웹(static/index.html) 규칙을 그대로 옮긴 것. 설계 문서 §5.7·§5.8, 화면명세 1·5·14·15·19장.
// Foundation 만 쓴다 (Actions 1단계에서 swiftc 로 따로 컴파일·실행됨).
import Foundation

enum WarnBtn: Equatable {
    case ask(label: String, q: String)
    case prefill(label: String, text: String)
    case pickMore
    case goInfo
    case goQa     // 짧다는 경고: 정보 탭의 인터뷰 질문으로
}

struct WarnRow: Equatable {
    let text: String
    let buttons: [WarnBtn]
}

// 따라하기 한 단계. 조건(when)은 화면 묶음이 상태로 판정한다. textReels 는 릴스 초안일 때 문구(없으면 text 와 같음).
struct Tip: Equatable {
    let id: String
    let go: Bool
    let text: String
    let textReels: String
}

enum Rules {
    // ---------- 상수 (화면명세 1장·19장 원문 그대로) ----------
    static let TYPES: [(name: String, code: String, desc: String)] = [
        ("체험단", "exp", "가게·서비스 방문 후기"), ("제품리뷰", "prod", "받은 제품 사용 후기"),
        ("쿠팡", "cp", "쿠팡파트너스 링크 글"), ("내돈내산", "own", "내 돈으로 간 곳·산 것")]
    static let CHANNELS: [(value: String, code: String, band: String, desc: String)] = [
        ("블로그", "blog", "네이버 블로그", "블로그 글"), ("인스타", "ig", "인스타 릴스", "릴스·캡션"),
        ("둘다", "both", "둘 다", "블로그 + 릴스 한 번에")]
    static let GUIDE: Set<String> = ["체험단", "제품리뷰"]
    static let FIELDS: [(key: String, label: String, hint: String)] = [
        ("대상", "가게·제품 이름", "예) 판교 OO파스타"),
        ("소개", "가게·제품 소개", "업체 소개·대표 메뉴·꼭 강조할 점. 가이드를 붙여넣으면 채워져요"),
        ("제공받은것", "제공받은 것", "예) 2인 식사권 / 원고료도 받았으면 식사권 및 원고료"),
        ("쿠팡링크", "쿠팡 링크", "쿠팡파트너스에서 만든 링크"),
        ("필수키워드", "필수 키워드", "쉼표로 구분"),
        ("필수해시태그", "필수 해시태그", "예) #판교맛집 #파스타"),
        ("최소사진수", "최소 사진 수", "숫자만"),
        ("최소글자수", "최소 글자 수", "숫자만"),
        ("지도", "주소", "글 끝에 위치·네이버 지도 링크로 들어가요"),
        ("마감일", "리뷰 마감일", ""),
        ("키워드횟수", "키워드 최소 횟수", "본문에 몇 번 이상 (숫자만)"),
        ("제목키워드", "제목에 꼭 넣을 키워드", "쉼표로 구분"),
        ("영상필수", "영상 필수", "필수면 예"),
        ("금지사항", "가이드 금지 사항", "예) 다른 업체 언급 금지"),
        ("계정태그", "인스타 계정 태그", "가게·브랜드 계정 예) @pangyo_pasta (가이드에 있으면 채워져요. 내 계정은 넣지 않아도 돼요)"),
        ("필수첨부", "가이드 필수 첨부", "예) 지도, 배너 (올리기 창에서 넣었는지 체크해요)"),
        ("사용기간", "써 본 기간", "예) 3개월 (알면 제목·소제목에 들어가요)")]
    static let BLOG_ONLY = ["최소글자수", "키워드횟수", "제목키워드"]
    static let SHOW: [(type: String, keys: [String])] = [
        ("체험단", ["소개", "마감일", "제공받은것", "필수키워드", "키워드횟수", "제목키워드", "필수해시태그", "최소사진수", "최소글자수", "영상필수", "필수첨부", "지도", "금지사항"]),
        ("제품리뷰", ["소개", "마감일", "제공받은것", "필수키워드", "키워드횟수", "제목키워드", "필수해시태그", "최소사진수", "최소글자수", "영상필수", "필수첨부", "금지사항"]),
        ("쿠팡", ["쿠팡링크", "사용기간", "제공받은것"]),
        ("내돈내산", ["지도", "필수키워드", "필수해시태그", "제공받은것"])]
    /// 분야 = 블로그 카테고리 (웹 AREAS·ALIAS·FOOD·PLACES, 카테고리안_V01.md)
    static let AREAS = ["맛집", "카페·디저트", "아기랑 맛집", "아이랑 갈 곳", "육아템", "육아 일상", "제품", "뷰티", "다이빙", "골프"]
    static let ALIAS: [String: String] = ["가전": "제품", "육아": "육아템"]
    static let FOOD = ["맛집", "카페·디저트", "아기랑 맛집"]
    static let PLACES = FOOD + ["아이랑 갈 곳", "다이빙", "골프"]
    static let PLATFORMS = ["리뷰노트", "레뷰", "디너의여왕", "리뷰플레이스", "서울오빠", "강남맛집", "미블", "링블", "태그바이", "투잡커넥트"]
    /// 인터뷰 질문 (웹 QA · QA_MORE): (질문, 예시). 답한 만큼 글이 길어진다
    static let QA: [String: [(q: String, ex: String)]] = [
        "맛집": [("주문한 메뉴와 가격", "예) 크림파스타 18,000원, 마르게리타 피자"), ("가장 맛있던 메뉴와 맛", "예) 크림이 꾸덕하고 면이 쫄깃했어요"), ("누구와, 어떤 날", "예) 남편과 금요일 저녁 데이트"), ("웨이팅·예약·주차", "예) 7시에 10분 기다림, 건물 주차 2시간 무료"), ("아쉬웠던 점 하나", "예) 피자가 조금 짰어요"), ("다시 갈지, 누구에게 추천할지", "예) 데이트로 또 갈래요")],
        "방문": [("받은 서비스·프로그램", "예) 60분 전신 관리"), ("가장 좋았던 순간", "예) 어깨 뭉친 곳을 오래 풀어 주셨어요"), ("누구와, 언제", "예) 혼자 토요일 오전"), ("예약·대기·주차", "예) 네이버 예약, 대기 없음"), ("아쉬웠던 점 하나", "예) 샤워실이 좁았어요"), ("다시 갈지, 누구에게 추천할지", "예) 거북목 직장인에게 추천")],
        "제품": [("쓰게 된 계기·쓰는 상황", "예) 아침마다 바빠서 / 원룸 주방에서"), ("써 본 기간", "예) 2주 동안 매일"), ("가장 좋았던 점 (구체적으로)", "예) 5분이면 세척 끝"), ("아쉬웠던 점 하나", "예) 생각보다 무거워요"), ("누구에게 추천할지", "예) 1~2인 가구")],
        "아이랑 갈 곳": [("아이 나이와 같이 간 사람", "예) 30개월 아들, 남편과"), ("입장료·예약", "예) 어른 1만 원, 36개월 미만 무료, 네이버 예약"), ("아이가 가장 좋아한 것", "예) 모래 놀이터에서 1시간"), ("편의시설 (수유실·유모차·주차·식당)", "예) 수유실 깨끗, 유모차 대여 무료"), ("머문 시간·붐빔", "예) 2시간, 주말 오전이라 한산"), ("아쉬웠던 점 하나", "예) 그늘이 부족해요"), ("몇 살에게 추천할지", "예) 3~6세")],
        "육아 일상": [("오늘 있었던 일", "예) 처음으로 혼자 다섯 걸음 걸었어요"), ("아이 나이(개월)", "예) 13개월"), ("기억하고 싶은 순간·말", "예) 넘어지고도 웃으며 다시 일어났어요"), ("내 마음·느낀 점", "예) 뭉클하고 대견했어요"), ("다른 부모에게 나누고 싶은 팁", "예) 걸음마 신발은 바닥이 얇은 게 좋았어요")],
        "다이빙": [("간 곳·포인트", "예) 가평 다이빙풀 / 세부 모알보알"), ("함께한 사람·업체·강사", "예) 동호회 4명, OO다이브"), ("비용 (입장·장비 대여·강습)", "예) 입장 4만 원, 장비 대여 2만 원"), ("수심·시야·수온", "예) 최대 15m, 시야 좋음, 26도"), ("가장 좋았던 순간", "예) 거북이를 만났어요"), ("아쉬웠던 점·다음 목표", "예) 이퀄라이징이 어려웠어요")],
        "골프": [("간 곳 (골프장·연습장·스크린)", "예) OO CC 레이크 코스"), ("함께한 사람·날씨", "예) 회사 동료 4명, 맑고 바람 약간"), ("비용 (그린피·카트·캐디)", "예) 주말 그린피 22만 원, 카트 2.5만 원"), ("코스·그린 상태", "예) 페어웨이 넓고 그린 빠른 편"), ("내 스코어·잘된 샷 (원할 때만)", "예) 98타, 첫 파"), ("아쉬웠던 점·다음 목표", "예) 100타 깨기")],
    ]
    static let QA_MORE: [String: [(q: String, ex: String)]] = [
        "카페·디저트": [("자리·분위기 (뷰·콘센트·좌석)", "예) 창가 통창 뷰, 콘센트 자리 많음")],
        "아기랑 맛집": [("아기 의자·수유실·기저귀 갈 곳", "예) 아기 의자 2개, 화장실에 기저귀 갈이대"), ("아이가 먹은 메뉴·반응", "예) 맵지 않은 돈가스를 잘 먹었어요"), ("유모차·좌석 (턱·좌식·룸)", "예) 입구 턱 없음, 좌식 룸 있음")],
        "육아템": [("아이 나이(개월)·반응", "예) 18개월, 혼자서도 잘 써요"), ("세척·소재·크기", "예) 실리콘이라 열탕 소독 가능, 기저귀 가방에 쏙")],
        "제품": [("놓은 곳·크기 느낌", "예) 원룸 주방 선반에 딱 맞아요")],
        "뷰티": [("내 피부 타입·고민", "예) 수부지, 볼에 붉은기")],
    ]

    static let FEEL: [String: [String]] = [
        "맛집": ["맛있었어요", "양이 넉넉해요", "가성비 좋아요", "분위기 좋아요", "직원이 친절해요", "재방문 의사 있어요", "웨이팅이 있었어요", "주차가 편해요", "주차가 불편해요", "간이 조금 셌어요"],
        "카페·디저트": ["커피가 맛있어요", "디저트가 맛있어요", "분위기 좋아요", "사진 찍기 좋아요", "오래 있기 좋아요", "좌석이 편해요", "가격이 조금 있어요", "주차가 편해요"],
        "아기랑 맛집": ["아기 의자 있어요", "아이 메뉴 있어요", "유모차 들어가요", "좌석이 넓어요", "직원이 아이에게 친절해요", "맛있었어요", "아이가 잘 먹었어요", "주차가 편해요"],
        "아이랑 갈 곳": ["아이가 정말 좋아했어요", "수유실·기저귀 갈이대 있어요", "유모차 다니기 편해요", "주차가 편해요", "붐볐어요", "입장료 대비 만족해요", "또 오고 싶어요", "그늘·쉴 곳이 부족해요"],
        "육아 일상": ["뭉클했어요", "웃음이 났어요", "힘들었지만 뿌듯해요", "처음 해 본 날", "기록해 두고 싶어요"],
        "제품": ["성능 만족해요", "사용법이 쉬워요", "디자인이 예뻐요", "관리가 편해요", "소음이 조금 있어요", "생각보다 커요", "가격 대비 만족해요"],
        "뷰티": ["발림성이 좋아요", "촉촉하게 느껴졌어요", "향이 좋아요", "오래 가는 편이에요", "바른 뒤 따갑거나 불편하진 않았어요(제 피부 기준)", "색이 예뻐요", "용량이 조금 적어요"],
        "육아템": ["아이가 좋아해요", "세척이 편해요", "만듦새가 단단해 보여요", "가벼워요", "부피가 커요", "가격 대비 만족해요"],
        "다이빙": ["시야가 좋았어요", "물이 따뜻했어요", "강사님이 친절해요", "장비 상태 좋아요", "무서웠지만 재밌었어요", "또 가고 싶어요"],
        "골프": ["코스 관리가 잘 돼 있어요", "그린이 빨라요", "경치가 좋아요", "캐디님이 친절해요", "가격이 조금 있어요", "또 가고 싶어요"],
        "": ["만족해요", "디자인이 좋아요", "가격 대비 만족해요", "쓰기 편해요", "아쉬운 점도 있어요"],
    ]
    /// 분야별 촬영 팁 (웹 SHOTS)
    static let SHOTS: [String: [String]] = [
        "맛집": ["간판·입구 1장 (상호가 보이게)", "메뉴판 1장 (가격이 보이게)", "자리·분위기 1~2장", "음식마다 위에서 전체 1장 + 가까이 1장", "한 입 들어 올린 장면 (면·단면)", "영상 3초: 면을 젓가락으로 들어 올리기·국물 뜨기 (릴스 첫 장면에 가장 좋아요)", "영상 3~5초: 김·지글지글·치즈 늘어나는 순간", "주차장·웨이팅 줄 (있으면)"],
        "카페·디저트": ["외관·입구", "메뉴판 (가격이 보이게)", "좌석·창가 뷰 (사람 없을 때)", "음료와 디저트를 함께 위에서", "디저트 단면·크림 가까이", "영상: 라떼 붓는 순간, 포크로 자르는 장면"],
        "아기랑 맛집": ["입구 (턱·경사로가 보이게)", "아기 의자·좌석·룸", "수유실·기저귀 갈이대 (있으면)", "아이 메뉴·아이용 식기", "음식 위에서 전체 + 가까이", "아이는 뒷모습·손만 (얼굴은 가리기)"],
        "아이랑 갈 곳": ["입구·안내판 (이름이 보이게)", "요금표·운영 시간표", "놀이 공간 전체 1장", "아이가 노는 뒷모습·손 (얼굴은 가리기)", "수유실·화장실·유모차 보관소", "주차장·식당·매점", "영상 3~5초: 아이가 노는 장면"],
        "육아템": ["상자·구성품을 펼친 모습", "크기 비교 (손·기저귀 가방 옆)", "아이가 쓰는 장면 (얼굴은 가리기)", "분리·세척한 모습", "소재·마감 가까이", "영상: 접고 펴기·조립하는 장면"],
        "육아 일상": ["그날의 장소·풍경", "아이 손·발·뒷모습 (얼굴은 원할 때만)", "함께한 물건 (책·장난감·간식)", "기억하고 싶은 순간 영상 3~5초"],
        "제품": ["상자·구성품", "정면·옆·뒷면", "실제로 쓰는 곳에 둔 모습", "크기 비교 (손·컵 옆)", "버튼·화면 가까이", "영상: 작동하는 장면"],
        "뷰티": ["패키지 앞면·성분표 뒷면", "손등 발림 (자연광)", "바르기 전·후 (같은 빛·같은 각도)", "용량·크기 비교", "영상: 펌핑·발리는 장면"],
        "다이빙": ["장소·포인트 표지판", "장비 (대여·내 장비)", "물속 풍경·만난 생물", "함께한 팀 (얼굴은 동의받고)", "다이브 컴퓨터·로그 화면", "영상 3~5초: 입수·물속 장면"],
        "골프": ["클럽하우스·입구", "티잉 그라운드에서 본 코스 전경", "그린·페어웨이 상태 가까이", "카트·그늘집·식당 메뉴", "스코어카드 (원할 때만)", "영상 3~5초: 내 스윙"],
    ]
    static let STEPS = ["접수", "사진", "초안", "검사", "복사", "발행"]
    static let QUICK_REELS = ["자막을 더 짧게", "첫 장면을 더 강하게", "캡션 다시 써 줘", "커버 문구 다시 지어 줘", "전체를 20초 안으로"]
    static let QUICK = ["더 길게 써 줘", "더 짧게 줄여 줘", "말투를 더 친근하게", "더 담백하게", "제목 다시 지어 줘"]
    static let JOB: [String: String] = ["draft": "초안 쓰는 중", "revise": "고치는 중", "guide": "가이드 읽는 중"]
    static let DATA_NOTE = "무료 제미나이로 보내는 사진과 글(느낀 점, 붙여넣은 가이드)은 구글이 서비스 개선에 쓰고 사람이 볼 수도 있어요. 얼굴·영수증·집 안 사진, 연락처·주소 같은 개인정보는 빼 주세요."
    static let MAX_B64 = 15_000_000
    static let NAVER_URL = "^https?://((m\\.)?blog\\.naver\\.com|naver\\.me)/"
    static let INSTA_URL = "^https?://(www\\.)?instagram\\.com/"
    static let SITES: [(name: String, url: String)] = [
        ("리뷰노트", "https://www.reviewnote.co.kr/"), ("레뷰", "https://www.revu.net/"), ("디너의여왕", "https://dinnerqueen.net/"),
        ("리뷰플레이스", "https://www.reviewplace.co.kr/"), ("서울오빠", "https://www.seoulouba.co.kr/"),
        ("강남맛집", "https://xn--939au0g4vj8sq.net/"), ("미블", "https://www.mrblog.net/"), ("링블", "https://www.ringble.co.kr/"),
        ("태그바이", "https://tagby.io/")]   // '투잡커넥트'는 SITES 에 없다 → 사이트 버튼 안 나옴
    static let STYLE: [(group: String, items: [String])] = [
        ("길이", ["더 길게 써 줘", "더 짧게 줄여 줘"]), ("말투", ["말투를 더 친근하게", "더 담백하게"]),
        ("자막", ["자막을 더 짧게"]), ("첫장면", ["첫 장면을 더 강하게"])]
    // 웹 TIPS 와 같은 순서 (3.5 정보 탭 순서: 올릴 곳·글 종류(접는 칸) → 사진 → 가이드 → 느낀 점)
    static let TIPS: [Tip] = [
        tip("new", true, "여기를 눌러 새 글을 시작하세요. 사진·영상은 다음 화면에서 고르면 돼요."),
        tip("chan", false, "어디에 올릴지 바꾸려면 여기서 고르세요. 네이버 블로그, 인스타 릴스, 또는 [둘 다](한 번에 두 개)예요."),
        tip("type", false, "글 종류를 고르세요. 체험단 · 받은 제품 · 쿠팡 · 내 돈으로 간 곳(내돈내산) 중 하나예요. 그 아래 분야는 내 블로그 카테고리예요 — 고르면 질문·촬영 팁·글 구성이 맞춰져요."),
        tip("drop", true, "[사진·영상 고르기]를 눌러 블로그에 올릴 사진·영상을 고르세요. 여러 장을 한 번에 골라도 돼요."),
        tip("photos", false, "고른 사진이에요. 사진 하나를 누르고 옮길 자리를 누르면 순서가 바뀌어요. [추가]로 더 넣을 수 있어요."),
        tip("guide", false, "체험단 사이트의 가이드 글을 통째로 복사해 왔다면 이 버튼을 누르세요. 키워드·사진 수 칸이 저절로 채워져요. 없으면 [다음]."),
        tip("feel", false, "바로 아래에서 느낀 점을 체크하세요. '질문에 답하면 글이 길어져요' 카드에 짧게 답하면(메뉴·가격·누구와 등) 글이 길고 생생해져요."),
        tip("cal", false, "마감일이 있으면 이 버튼으로 폰 달력에 넣어 두세요. 마감을 놓치지 않아요."),
        tip("draft", true, "준비됐으면 [초안 만들기]를 누르세요 (인스타는 [릴스 초안 만들기]). 보통 20~40초 걸리고, 기다리는 동안 다른 앱을 써도 돼요."),
        tip("warns", false, "올리기 전에 고칠 것이 여기 나와요. 맨 위 [모두 고치기]를 누르면 AI 가 한 번에 고쳐 줘요."),
        tip("blk", false, "문단이나 사진을 누르면 [더 짧게] [더 자세히] [다르게 쓰기] 버튼이 나와요."),
        tip("ask", false, "고칠 점을 말로 적어 보내도 돼요. 예: \"가격 이야기 빼 줘\". 마음에 안 들면 [되돌리기]."),
        tip("ship", true, "다 고쳤으면 오른쪽 위 [네이버에 올리기](릴스는 [인스타에 올리기])를 누르세요. 올리는 순서가 나와요."),
        tip("shipSteps", false, "위에서부터 차례로 하면 끝이에요: 사진 저장 → 제목 복사하고 네이버 열기 → 본문 붙여넣기(폰은 [한 조각씩 붙이기]) → 글 주소 넣기.",
            "위에서부터 차례로 하면 끝이에요: 영상 만들어 저장 → 캡션 복사 → [확인하고 바로 올리기](인스타 연결 시) 또는 인스타에서 직접 올리기 → 릴스 주소 넣기.")]

    private static func tip(_ id: String, _ go: Bool, _ text: String, _ reels: String? = nil) -> Tip {
        Tip(id: id, go: go, text: text, textReels: reels ?? text)
    }

    static func siteURL(_ platform: String) -> String? { SITES.first(where: { $0.name == platform })?.url }

    // ---------- 작은 도구 ----------
    static func pad(_ n: Int) -> String { (n >= 0 && n < 10) ? "0\(n)" : "\(n)" }

    static func uid() -> String {
        let ms = Int(Date().timeIntervalSince1970 * 1000)
        let abc = Array("0123456789abcdefghijklmnopqrstuvwxyz")
        let tail = String((0..<5).map { _ in abc[Int.random(in: 0..<abc.count)] })
        return String(ms, radix: 36) + tail
    }

    static func mmss(_ s: Int) -> String {
        let v = s < 0 ? 0 : s
        return "\(v / 60):\(pad(v % 60))"
    }
    static func mmss(_ s: Double) -> String { mmss(s.isFinite ? Int(s.rounded(.down)) : 0) }

    static func num(_ v: String?) -> Int {   // 숫자만 뽑기, 없으면 0
        let digits = String((v ?? "").unicodeScalars.filter { $0.value >= 48 && $0.value <= 57 }.map { Character($0) })
        return Int(digits) ?? 0
    }

    // JS String.prototype.trim 이 지우는 글자 (설계 §5.7)
    static func isJSSpace(_ u: Unicode.Scalar) -> Bool {
        switch u.value {
        case 0x09...0x0D, 0x20, 0xA0, 0x1680, 0x2000...0x200A, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000, 0xFEFF: return true
        default: return false
        }
    }

    static func jsTrim(_ s: String) -> String {
        let u = s.unicodeScalars
        guard let a = u.firstIndex(where: { !isJSSpace($0) }), let b = u.lastIndex(where: { !isJSSpace($0) }) else { return "" }
        return String(String.UnicodeScalarView(u[a...b]))
    }

    // ---------- 글 상태 ----------
    static func isReels(_ p: Post) -> Bool { p.info["채널"] == "인스타" }
    static func both(_ p: Post) -> Bool { p.info["채널"] == "둘다" }
    /// 3.6 S-02 주 1회 자동 백업 ('파일' 앱 › 나의 iPhone › 먹놀키 › 자동백업). 한 번도 안 했거나 7일 지났으면(시계가 뒤로 갔어도) 할 때
    static let AUTO_BACKUP_DAYS = 7
    static func autoBackupDue(last: Int?, now: Int) -> Bool {
        guard let l = last, l > 0 else { return true }
        return now - l >= AUTO_BACKUP_DAYS * 86_400_000 || now < l
    }
    /// 자동백업 폴더에서 지울 옛 파일 (이름에 날짜가 있어 이름순 = 날짜순). 최근 4개(약 한 달)만 남김. 다른 파일은 건드리지 않음
    static func oldBackups(_ names: [String], keep: Int = 4) -> [String] {
        let mine: [String] = names.filter { $0.hasPrefix("블로그도우미_백업_") && $0.hasSuffix(".json") }.sorted()
        return Array(mine.dropLast(keep))
    }
    /// 세부 칸 기본 펼침으로 바꾸기 (3.5, 한 번만): 예전 앱이 저장한 openFields=false 는 사용자가 고른 값이 아니라서
    /// 기본(nil = 펼침, 웹 openFields ?? true)으로 되돌린다. 바꾼 글 id 를 돌려준다 (updated 는 건드리지 않음)
    static func openFieldsDefault(_ posts: inout [Post]) -> [String] {
        var ids: [String] = []
        for i in posts.indices where posts[i].openFields == false {
            posts[i].openFields = nil
            ids.append(posts[i].id)
        }
        return ids
    }
    /// 올리기 버튼·창 이름 (P1-5: '옮기기' 대신). 초안이 있으면 초안 종류를 따른다 (웹 upTo)
    static func upTo(_ p: Post) -> String {
        let reel: Bool = p.draft.map { $0.isReels } ?? isReels(p)
        return reel ? "인스타" : "네이버"
    }

    static func feeling(_ p: Post) -> String {
        jsTrim((p.info.chips.map { $0 + "." } + [p.info["느낌"]] + answers(p).map { "\n\($0.q): \($0.a)" }).joined(separator: " "))
    }

    /// 인터뷰 질문 묶음 (웹 questions): 맛집 / 방문(체험단이거나 주소 있음) / 제품(+분야별 하나)
    static func questions(_ p: Post) -> [(q: String, ex: String)] {
        let a = areaOf(p.info)
        let kind = FOOD.contains(a) ? "맛집" : QA[a] != nil ? a
            : a != "육아템" && a != "제품" && (p.info["유형"] == "체험단" || !jsTrim(p.info["지도"]).isEmpty) ? "방문" : "제품"
        return (QA[kind] ?? []) + (QA_MORE[a] ?? [])
    }

    /// 답한 질문만, 질문 순서대로 (웹 answers)
    static func answers(_ p: Post) -> [(q: String, a: String)] {
        questions(p).compactMap { x in
            guard let a = p.info.answers?[x.q], !a.isEmpty else { return nil }
            return (q: x.q, a: a)
        }
    }

    static func titleOf(_ p: Post) -> String {
        if let t = p.draft?.title, !t.isEmpty { return t }
        let name = p.info["대상"]
        return name.isEmpty ? "이름 없는 글" : name
    }

    static func needPhotos(_ p: Post) -> Int { Swift.max(0, num(p.info["최소사진수"]) - p.media.count) }

    static func isEmpty(_ p: Post) -> Bool {
        p.media.isEmpty && p.draft == nil && p.info["대상"].isEmpty && feeling(p).isEmpty
    }

    static func usedMedia(_ d: Draft) -> [DraftMedia] {   // 초안에 실제로 들어간 사진 (글 순서)
        d.blocks.compactMap { b in
            guard let m = b.media, m != 0, m >= 1, m <= d.media.count else { return nil }
            return d.media[m - 1]
        }
    }

    static func secs(_ d: Draft) -> Int {   // 릴스 전체 초
        var total = 0.0
        for b in d.blocks {
            let s = b.sec ?? 0
            total += s == 0 ? 2 : s          // JS b.sec || 2
        }
        if d.hasCard { total += cardSec(d) }   // 마지막 '한 장 정리'
        return Int(total.rounded(.toNearestOrAwayFromZero))
    }

    // ---------- 릴스 화면 모양 V03 (웹 app.js 2026-12-30) ----------
    /// 세로 3:4 보다 넓은 사진·영상(가로÷세로 > 0.8). 주인공이 없는 사진이면 끝에서 끝까지 훑는다 (웹 wideOf 가 true 또는 'pano')
    static func wideOf(sw: Double, sh: Double) -> Bool { sw > 0 && sh > 0 && sw / sh > 0.8 }
    /// 전체가 보여야 하는 장면은 액자에: 메뉴판·간판 사진(whole), 가로 2.2배 넘는 파노라마 (웹 framed)
    static func framed(_ b: Block, sw: Double, sh: Double, video: Bool) -> Bool {
        sw > 0 && sh > 0 && (sw / sh > 2.2 || (b.whole == true && !video))
    }

    /// 마지막 '한 장 정리' 길이 초: 서버가 줄 수에 맞춰 정한다. 예전 초안은 2.8초 (웹 cardSec)
    static func cardSec(_ d: Draft) -> Double {
        let s = d.cardSec ?? 0
        return min(8, max(1, s == 0 || !s.isFinite ? 2.8 : s))
    }

    /// 9자가 넘는 자막은 띄어쓰기에서 두 덩어리로 나눠 차례로, 8~9자는 색 낱말이 뒤에 있을 때만. 색 낱말(hi)이 뒤에 있으면 그 앞에서 끊고, '잠깐!' 은 따로 (웹 beatsOf)
    static func beatsOf(_ txt: String, _ sec: Double, _ hi: String?) -> [String] {
        let w: [String] = txt.split(separator: " ").map { String($0) }
        func len(_ a: ArraySlice<String>) -> Int { a.reduce(0) { (n: Int, s: String) -> Int in n + s.utf16.count } }
        let wait: Bool = w.first == "잠깐!"
        let head: String = (hi ?? "").components(separatedBy: " ")[0]
        let at: Int = head.isEmpty ? -1 : (w.firstIndex { $0.hasPrefix(head) } ?? -1)
        if sec < 1.5 || w.count < 2 || (!wait && len(w[...]) <= (at > 0 ? 7 : 9)) { return [txt] }
        var k = 1
        if !wait {
            if at > 0 && len(w[..<at]) <= 9 {
                k = at
            } else {
                for j in 2..<w.count where abs(len(w[..<j]) - len(w[j...])) < abs(len(w[..<k]) - len(w[k...])) { k = j }
            }
        }
        if k > 1 && w[k - 1] == "각" { k -= 1 }   // '각 3,000원'은 붙여서
        return [w[..<k].joined(separator: " "), w[k...].joined(separator: " ")]
    }

    /// 빈칸을 뺀 글자 수 (웹 long)
    static func beatLen(_ s: String) -> Int { s.replacingOccurrences(of: " ", with: "").utf16.count }

    /// 앞 덩어리가 떠 있는 초: 글자 수만큼 (35~60%, 0.7초 이상) (웹 reelFrame 의 cut)
    static func beatCut(_ parts: [String], _ txt: String, _ sec: Double) -> Double {
        let share: Double = Double(beatLen(parts.first ?? "")) / Double(max(1, beatLen(txt)))
        return max(0.7, sec * min(0.6, max(0.35, share)))
    }

    /// 자막에서 색을 넣을 조각: 서버가 고른 낱말(hi), 이 줄에 없으면 숫자 (웹 hiParts)
    static func hiParts(_ l: String, _ hi: String?) -> [(String, Bool)] {
        guard let hi = hi, !hi.isEmpty else { return numParts(l) }
        guard let r = l.range(of: hi) else { return [(l, false)] }
        let all: [(String, Bool)] = [(String(l[..<r.lowerBound]), false), (hi, true), (String(l[r.upperBound...]), false)]
        return all.filter { !$0.0.isEmpty }
    }

    /// 장면이 바뀌는 순간의 효과음 이름 = Resources/sfx/<이름>.m4a. 첫 장면은 없음 (웹 fxOf)
    static func fxOf(_ d: Draft, _ i: Int) -> String {
        if i <= 0 { return "" }
        if i >= d.blocks.count { return "ding" }
        let b = d.blocks[i]
        return b.stop == true ? "thud" : (b.step ?? "").isEmpty ? "whoosh" : "pop"
    }

    /// 달별 숫자 보낼 칸 (평가V03 P0-4, 안드로이드 Sync.monthlyDiff 와 같게): base(마지막으로 맞춘 서버 값)와 다른 칸만, 지운 칸은 "" 로.
    /// base 가 없으면(4.7 이전에서 올라왔거나 처음 로그인) 다른 기기 값을 덮지 않게 서버에 비어 있는 칸만 채운다
    static func monthlyDiff(_ mine: [String: Any], base: [String: Any]?, server: [String: Any]) -> [String: [String: String]] {
        var out: [String: [String: String]] = [:]
        for (ym, mv) in mine {
            guard let m = mv as? [String: Any] else { continue }
            for (f, x) in m {
                guard let v = x as? String else { continue }
                let send: Bool
                if let b = base { send = v != ((b[ym] as? [String: Any])?[f] as? String ?? "") }
                else { send = !v.isEmpty && ((server[ym] as? [String: Any])?[f] as? String ?? "").isEmpty }
                if send { out[ym, default: [:]][f] = v }
            }
        }
        return out
    }

    /// 사진 한 장(old)을 새 사진으로 바꿔 끼운다. 초안들도 사진을 id 로 가리키므로 함께 바꾼다 (얼굴 흐리게, 안드로이드 Rules.swapMedia 와 같게)
    static func swapMedia(_ p: inout Post, _ old: String, _ new: MediaItem) {
        if let i = p.media.firstIndex(where: { $0.id == old }) {
            if p.media.contains(where: { $0.id == new.id }) { p.media.remove(at: i) } else { p.media[i] = new }
        }
        p.savedPhotos = false   // 갤러리에 저장한 사진은 예전 것
        func fix(_ d: Draft?) -> Draft? {
            guard var d = d else { return nil }
            for k in d.media.indices where d.media[k].file == old { d.media[k].file = new.id }
            return d
        }
        p.draft = fix(p.draft)
        p.prevDraft = fix(p.prevDraft)
    }

    /// 흐리기 전 사진 번호가 남은 글(늦게 온 초안, 다른 기기의 예전 글)을 흐린 사진으로. blurred = 예전 번호 → 새 번호 (안드로이드 Rules.reblur 와 같게)
    static func reblur(_ p: Post, _ blurred: [String: String], find: (String) -> MediaItem?) -> Post {
        if blurred.isEmpty { return p }
        var q = p
        var ids: [String] = p.media.map { $0.id }
        for d in [p.draft, p.prevDraft] { ids += (d?.media ?? []).map { $0.file } }
        for old in Set(ids) {
            guard var id = blurred[old] else { continue }
            while let next = blurred[id] { id = next }   // 흐린 사진을 또 흐리게 한 것
            guard let nm = q.media.first(where: { $0.id == id }) ?? find(id) else { continue }
            swapMedia(&q, old, nm)
        }
        return q
    }

    static let VID_MAX = 60.0   // 영상 사본 최대 길이 초 (웹 sync.js VID_MAX, 영상공유설계안_V01)

    /// 60초 넘는 영상 사본: 초안 장면들이 이 영상에서 쓰는 시작점 중 가장 이른 것 1초 앞부터 자른다 (없으면 처음부터, 웹 vidFrom)
    static func vidFrom(_ d: Draft?, _ id: String) -> Double {
        guard let d = d else { return 0 }
        let st: [Double] = d.blocks.compactMap { b in
            guard let n = b.media, n >= 1, n <= d.media.count, d.media[n - 1].file == id else { return nil }
            return b.start ?? 0
        }
        guard let lo = st.min() else { return 0 }
        return max(0, lo - 1)
    }

    // 숫자 강조 조각 (웹 numParts): 숫자(5, 18,000, 7:30) + 단위 2글자까지. 끝 두 글자가 한글이고 마지막이 조사면 뺀다
    // → '5단계라' 는 '5단계' 만 노랑. (조각, 노랑?) 목록
    static func numParts(_ l: String) -> [(String, Bool)] {
        guard let re = try? NSRegularExpression(pattern: "[0-9][0-9,.:~]*[가-힣%]{0,2}") else { return [(l, false)] }
        let ns = l as NSString
        var out: [(String, Bool)] = []
        var last = 0
        for m in re.matches(in: l, range: NSRange(location: 0, length: ns.length)) {
            var w = ns.substring(with: m.range)
            let tail = Array(w.unicodeScalars.suffix(2))
            if tail.count == 2, tail.allSatisfy({ (UInt32(0xAC00)...UInt32(0xD7A3)).contains($0.value) }),
               "에은는이가을를도라로의만".unicodeScalars.contains(tail[1]) { w = String(w.dropLast()) }
            if m.range.location > last { out.append((ns.substring(with: NSRange(location: last, length: m.range.location - last)), false)) }
            out.append((w, true))
            last = m.range.location + (w as NSString).length
        }
        if last < ns.length { out.append((ns.substring(from: last), false)) }
        return out
    }

    static func showOf(_ p: Post) -> [String] {
        let base = SHOW.first(where: { $0.type == p.info["유형"] })?.keys ?? []
        let map: [String] = PLACES.contains(areaOf(p.info)) && p.info["유형"] != "쿠팡" && !base.contains("지도") ? ["지도"] : []
        let keys = (base + map).filter { !(isReels(p) && BLOG_ONLY.contains($0)) }
        return keys + ((isReels(p) || both(p)) && p.info["유형"] != "쿠팡" ? ["계정태그"] : [])
    }

    // ---------- 진행 단계 (화면명세 5장) ----------
    static func steps(_ p: Post) -> (done: [Bool], now: Int) {
        let done: [Bool] = !p.url.isEmpty ? Array(repeating: true, count: STEPS.count)
            : [!(p.info["대상"].isEmpty && feeling(p).isEmpty), !p.media.isEmpty, p.draft != nil,
               p.draft != nil && p.warns.isEmpty, p.copied, false]
        var now = done.firstIndex(of: false) ?? -1
        if let j = p.job { now = ["guide": 0, "draft": 2, "revise": 3][j.kind] ?? now }
        return (done, now)
    }

    /// 평가 V02 3단계: 광고 릴스는 '유료 파트너십' 레이블을 켰다고 체크할 때까지 (웹 needLabel)
    static func needLabel(_ p: Post) -> Bool {
        p.draft?.isReels == true && !p.url.isEmpty && (p.labelOk ?? 0) == 0 && p.after?["label"] != true && !(p.draft?.notice.isEmpty ?? true) && p.info["유형"] != "쿠팡"
    }

    static func trackNote(_ p: Post, now ms: Int = Int(Date().timeIntervalSince1970 * 1000)) -> String {   // 굵게 = **…**
        if needLabel(p) { return "인스타 앱에서 이 릴스의 **유료 파트너십 레이블**을 켰나요? 켰으면 [인스타에 올리기] 창 아래에서 체크해 주세요" }
        if needViews(p, now: ms) { return "발행 7일이 지났어요 — [\(upTo(p))에 올리기] 창 맨 아래에 **조회수**를 적어 주세요" }   // G-01
        if let j = p.job {
            return "**\(JOB[j.kind] ?? "")**" + (j.msg.isEmpty ? "" : " — " + cutNote(j.msg))
        }
        let now = steps(p).now
        let w = p.warns.count, r = requests(p.warns).count   // 웹 fixable: 버튼의 (N건)과 같은 계산
        let check = r == w ? "고칠 것 **\(w)건** — [모두 고치기] 한 번이면 돼요"
            : r > 0 ? "고칠 것 **\(w)건** — \(r)건은 [모두 고치기], \(w - r)건은 직접"
            : "고칠 것 **\(w)건** — 항목 옆 버튼으로 직접 해 주세요"
        let notes = ["느낀 점을 체크해 주세요", "사진을 골라 주세요", "초안을 만들 차례예요",
                     check, "오른쪽 위 [\(upTo(p))에 올리기]를 누를 차례예요",
                     p.draft?.isReels == true ? "게시했으면 [인스타에 올리기] → **⑤ 릴스 주소**에 넣어 주세요"
                                              : "발행했으면 [네이버에 올리기] → **④ 글 주소**에 넣어 주세요"]
        if now >= 0 && now < notes.count { return notes[now] }
        return GUIDE.contains(p.info["유형"]) ? "**발행 완료** — 체험단 사이트에 글 주소를 제출하세요" : "**발행 완료**"
    }

    /// 목록 카드: "4/6 검사" 글자 + 막대 하나 (P1-6, 웹 progress). bar = 0~1
    static func progress(_ p: Post) -> (text: String, bar: Double) {
        let now = steps(p).now, n = STEPS.count, end = now < 0
        let k = end ? n : now + 1
        let label: String = end ? "발행 완료" : (now < n ? STEPS[now] : "")
        let text: String = p.igJob != nil ? "인스타에 올리는 중…" : "\(k)/\(n) \(label)" + (p.job != nil ? " 중" : "")
        return (text, Double(end ? n : now) / Double(n))
    }

    // ---------- 날짜 ----------
    static func calendar() -> Calendar {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone.current
        return c
    }

    private static func dayFormatter() -> DateFormatter {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = TimeZone.current
        f.dateFormat = "yyyy-MM-dd"
        return f
    }

    static func dayString(_ d: Date) -> String { dayFormatter().string(from: d) }
    static func dayDate(_ s: String) -> Date? { dayFormatter().date(from: s) }

    static func dday(_ p: Post, today: Date) -> Int? {   // 마감까지 남은 날 (마감일이 없거나 발행했으면 nil)
        let day = p.info["마감일"]
        guard !day.isEmpty, p.url.isEmpty, let d = dayDate(day) else { return nil }
        let cal = calendar()
        return cal.dateComponents([.day], from: cal.startOfDay(for: today), to: cal.startOfDay(for: d)).day
    }

    static func byDeadline(_ a: Post, _ b: Post, today: Date) -> Bool {   // 마감 가까운 순, 없으면 뒤에 (최근 것 먼저)
        let x = dday(a, today: today) ?? 1_000_000_000, y = dday(b, today: today) ?? 1_000_000_000
        if x != y { return x < y }
        return a.created > b.created
    }

    static func madeNow() -> String {   // toLocaleString('ko-KR') 꼴: 2026. 12. 18. 오후 2:30:00
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "ko_KR")
        f.timeZone = TimeZone.current
        f.dateFormat = "yyyy. M. d. a h:mm:ss"
        return f.string(from: Date())
    }

    // ---------- 카테고리 (화면명세 14장) ----------
    /// 예전 분야(가전·육아)는 새 이름으로 (웹 areaOf)
    static func areaOf(_ i: Info) -> String { let f = jsTrim(i["분야"]); return ALIAS[f] ?? f }
    static func categoryOf(_ i: Info) -> String {
        if let v: String = RulesJS.call("categoryOf", [i]) { return v }   // 3.7: 웹 rules.js 그대로 (아래는 얼려 둔 예전 본문, 엔진이 없을 때만)
        if i["유형"] == "쿠팡" { return "추천템" }
        let f = areaOf(i), addr = jsTrim(i["지도"])
        if f == "맛집" {
            let near = addr.range(of: "하남|위례|송파|성남|분당|판교", options: .regularExpression) != nil
            let metro = addr.range(of: "^(서울|경기|인천)", options: .regularExpression) != nil
            return "맛집 기록 → " + (addr.isEmpty || near ? "동네 맛집" : metro ? "수도권 맛집" : "여행 맛집")
        }
        if f == "카페·디저트" || f == "아기랑 맛집" { return "맛집 기록 → " + f }
        if f == "아이랑 갈 곳" || f == "육아 일상" { return "육아 → " + f }
        if f == "육아템" { return "육아 → 육아템 리뷰" }
        if f == "다이빙" || f == "골프" { return "취미생활 → " + f }
        return "제품 리뷰"
    }

    // ---------- 내보내기 (서버명세 8장, 설계 §5.7) ----------
    /// 지도 줄 이름: 서버가 해외 주소면 "구글 지도" 를 준다 (웹 d.mapName || '네이버 지도')
    static func mapLabel(_ d: Draft) -> String {
        if let n = d.mapName, !n.isEmpty { return n }
        return "네이버 지도"
    }

    static let BUY = "👉 가격 확인하기: "   // 쿠팡 링크 문구 (웹 BUY·서버 blog_draft.BUY 와 같게, W-05). 릴스 캡션은 '구매 링크' 그대로

    /// 그림 글자(웹 \p{Extended_Pictographic})로 시작하는 소제목 줄인가. ✔ 로 시작하면 아님 (웹 isHead).
    /// 안드로이드 Rules.kt isHead 와 같은 범위 (golden 으로 검사)
    static func isHead(_ s: String) -> Bool {
        guard let c = s.unicodeScalars.first, !s.hasPrefix("✔") else { return false }
        let cp: UInt32 = c.value
        let ranges: [ClosedRange<UInt32>] = [0x1F000...0x1FAFF, 0x2600...0x27BF, 0x23E9...0x23F3, 0x23F8...0x23FA,
                                             0x2194...0x2199, 0x21A9...0x21AA, 0x2B05...0x2B07, 0x2B1B...0x2B1C, 0x25FB...0x25FE,
                                             0x2934...0x2935, 0x231A...0x231B]
        let singles: Set<UInt32> = [0xA9, 0xAE, 0x203C, 0x2049, 0x2122, 0x2139, 0x2328, 0x2388, 0x23CF, 0x24C2, 0x25AA, 0x25AB,
                                    0x25B6, 0x25C0, 0x2B50, 0x2B55, 0x3030, 0x303D, 0x3297, 0x3299]
        return singles.contains(cp) || ranges.contains { $0.contains(cp) }
    }

    /// 문단 첫 줄이 소제목이면 (소제목, 나머지) — 소제목은 사진 위 (웹 headOf, W-03)
    static func headOf(_ t: String) -> (String, String) {
        let u = t.unicodeScalars   // 글자(Character) 대신 코드포인트로 나눔: "\r\n" 도 웹 split('\n') 과 같게
        let nl: String.UnicodeScalarView.Index? = u.firstIndex(of: "\n")
        let f: String = jsTrim(String(String.UnicodeScalarView(u[..<(nl ?? u.endIndex)])))
        guard isHead(f) else { return ("", t) }
        let r: String = nl.map { String(String.UnicodeScalarView(u[u.index(after: $0)...])) } ?? ""
        return (f, jsTrim(r))
    }

    static func exportText(_ d: Draft) -> String {   // 표시 문구가 본문 첫 줄. 제목은 따로 복사
        if let v: String = RulesJS.call("exportText", [d]) { return v }   // 3.7: 웹 rules.js 그대로 (아래는 얼려 둔 예전 본문, 엔진이 없을 때만)
        var out: [String] = d.notice.isEmpty ? [] : d.notice + [""]
        var run: [(n: Int, kind: String)] = []
        var n = 0
        func flush() {
            guard let first = run.first, let last = run.last else { return }
            var kinds: [String] = []
            for r in run where !kinds.contains(r.kind) { kinds.append(r.kind) }
            let tail: String = run.count > 1 ? "~" + pad(last.n) : ""
            out.append("[" + kinds.joined(separator: "·") + " " + pad(first.n) + tail + "]")
            run.removeAll()
        }
        for b in d.blocks {
            if let m = b.media, m != 0 {
                n += 1
                run.append((n: n, kind: (m >= 1 && m <= d.media.count) ? d.media[m - 1].kind : "사진"))
            }
            if !b.text.isEmpty {
                let has: Bool = (b.media ?? 0) != 0
                let (hd, rest) = has ? headOf(b.text) : ("", b.text)
                if !hd.isEmpty { out.append(hd); out.append("") }   // 소제목은 사진 위 (W-03)
                flush()
                if has, let c = b.cap, !c.isEmpty { out.append("▲ " + c) }   // 사진 설명은 사진 자리 바로 아래
                if !rest.isEmpty { out.append(rest); out.append("") }
                if let l = d.link, !l.isEmpty, b.text.hasPrefix("✅") { out.append(BUY + l); out.append("") }   // 쿠팡 링크: 한눈에 정리 아래 + 글 끝 (W-05)
            }
        }
        flush()
        if let l = d.link, !l.isEmpty { out.append(BUY + l); out.append("") }
        if let p = d.place, !p.isEmpty { out.append("📍 위치: " + p); out.append("") }
        if let m = d.map, !m.isEmpty { out.append("🗺️ " + mapLabel(d) + ": " + m); out.append("") }
        out.append(d.hashtags.joined(separator: " "))
        return out.joined(separator: "\n")
    }

    /// 한 조각씩 붙이기 한 조각 (웹 pieces). photos = 그 문단 앞에 넣을 사진의 글 순서 번호
    struct Piece: Equatable {
        var photos: [Int] = []
        var cap = ""
        var text = ""
        var title = false
        var end = false
        var name = ""   // 3.7: rules.js 가 붙여 준 조각 이름 (비면 pieceName 이 예전 방식으로 만듦)
    }
    private struct JSPhoto: Decodable { let n: Int }
    private struct JSPiece: Decodable { let photos: [JSPhoto]; let cap: String?; let text: String?; let title: Bool?; let end: Bool?; let name: String? }

    /// P1-4 한 조각씩 붙이기: 제목 / (사진 번호 + ▲설명) + 문단 … / 끝 줄(가격 확인하기·위치·지도·해시태그). 내용은 exportText 와 같다
    static func pieces(_ d: Draft) -> [Piece] {
        if let js: [JSPiece] = RulesJS.call("pieces", [d]) {   // 3.7: 웹 rules.js 그대로 (아래는 얼려 둔 예전 본문)
            return js.map { (c: JSPiece) -> Piece in
                Piece(photos: c.photos.map { $0.n }, cap: c.cap ?? "", text: c.text ?? "", title: c.title ?? false, end: c.end ?? false, name: c.name ?? "")
            }
        }
        var out: [Piece] = [Piece(text: d.title, title: true)]
        var run: [Int] = []
        var n = 0
        var head: String = d.notice.isEmpty ? "" : d.notice.joined(separator: "\n") + "\n\n"   // 표시 문구는 첫 문단 조각 맨 앞
        for b in d.blocks {
            let m: Int = b.media ?? 0
            if m != 0 {
                n += 1
                run.append(n)
            }
            if !b.text.isEmpty {
                let (hd, rest) = m != 0 ? headOf(b.text) : ("", b.text)
                if !hd.isEmpty, let li = out.indices.last, !out[li].title {
                    out[li].text += "\n\n" + hd   // 소제목은 사진 위: 앞 조각 끝에 붙여 사진보다 먼저 붙여넣게 (W-03)
                } else if !hd.isEmpty {
                    out.append(Piece(text: head + hd)); head = ""
                }
                out.append(Piece(photos: run, cap: m != 0 ? (b.cap ?? "") : "", text: head + rest))
                run = []; head = ""
                if let l = d.link, !l.isEmpty, b.text.hasPrefix("✅"), let li = out.indices.last { out[li].text += "\n\n" + BUY + l }
            }
        }
        var tail: [String] = []
        if let l = d.link, !l.isEmpty { tail.append(BUY + l) }
        if let pl = d.place, !pl.isEmpty { tail.append("📍 위치: " + pl) }
        if let m = d.map, !m.isEmpty { tail.append("🗺️ " + mapLabel(d) + ": " + m) }
        let tags: String = d.hashtags.joined(separator: " ")
        if !tags.isEmpty { tail.append(tags) }
        out.append(Piece(photos: run, cap: "", text: head + tail.joined(separator: "\n\n"), end: true))
        return out
    }

    /// 네이버 영상 올리기 창 칸 (웹 rules.js videoMeta, 2026-12-20): 제목 40자 · 정보 = 그 영상 사진 설명(없으면 제목) 200자 ·
    /// 태그 = 해시태그에서 #·특수문자를 뺀 것 10개까지 쉼표로 (네이버가 '특수문자는 태그로 등록할 수 없습니다'로 막음)
    struct VideoMeta: Decodable, Equatable { var title: String; var info: String; var tags: String }
    static func videoMeta(_ d: Draft, cap: String) -> VideoMeta {
        if let js: VideoMeta = RulesJS.call("videoMeta", [d, cap]) { return js }
        var seen = Set<String>(), tags: [String] = []
        for t in d.hashtags {
            let s = String(t.unicodeScalars.filter { ($0.value >= 0x30 && $0.value <= 0x39) || ($0.value >= 0x41 && $0.value <= 0x5A) || ($0.value >= 0x61 && $0.value <= 0x7A) || ($0.value >= 0xAC00 && $0.value <= 0xD7A3) }.map(Character.init))
            if !s.isEmpty, seen.insert(s).inserted { tags.append(s) }
        }
        return VideoMeta(title: String(d.title.prefix(40)), info: String((cap.isEmpty ? d.title : cap).prefix(200)), tags: tags.prefix(10).joined(separator: ", "))
    }

    /// '제목' / '사진 03~04 + 문단' / '위치·해시태그' (웹 pieceName)
    static func pieceName(_ c: Piece) -> String {
        if !c.name.isEmpty { return c.name }   // 3.7: rules.js 의 pieceName 결과
        if c.title { return "제목" }
        var s = ""
        if let a = c.photos.first, let z = c.photos.last { s = "사진 " + pad(a) + (c.photos.count > 1 ? "~" + pad(z) : "") + " + " }
        return s + (c.end ? "위치·해시태그" : "문단")
    }

    static func exportCaption(_ d: Draft, me: String = "") -> String {   // 표시 문구가 캡션 첫 줄 ('더 보기' 전). me = 연결한 내 인스타 아이디 (같으면 계정 태그를 뺌)
        if let v: String = RulesJS.call("exportCaption", [d, me]) { return v }   // 3.7: 웹 rules.js 그대로 (아래는 얼려 둔 예전 본문, 엔진이 없을 때만)
        // 표시 문구가 한 줄이고 캡션 첫 줄이 있으면 '[광고] … · 핵심 한 줄' 로 합침 (60자 이하일 때만, 웹 T4·R-01)
        let cu = (d.caption ?? "").unicodeScalars
        let nl: String.UnicodeScalarView.Index? = cu.firstIndex(of: "\n")
        let first: String = jsTrim(String(String.UnicodeScalarView(cu[..<(nl ?? cu.endIndex)])))
        let rest: String = nl.map { String(String.UnicodeScalarView(cu[cu.index(after: $0)...])) } ?? ""
        let lead: String = d.notice.count == 1 && !first.isEmpty ? d.notice[0] + " · " + first : ""
        var lines: [String]
        if !lead.isEmpty && lead.utf16.count <= 60 {
            lines = [lead, rest]
        } else {
            lines = d.notice
            if let c = d.caption { lines.append(c) }
        }
        lines.append("")
        if let a = d.account { lines.append(a) }
        if let p = d.place { lines.append(p.isEmpty ? "" : "📍 위치: " + p) }
        if let l = d.link { lines.append(l.isEmpty ? "" : "구매 링크: " + l) }
        let s = lines.joined(separator: "\n") + "\n\n" + d.hashtags.joined(separator: " ")
        return jsTrim(s.replacingOccurrences(of: "\n{3,}", with: "\n\n", options: .regularExpression))
    }

    // 글자(코드포인트) 단위 줄 나누기. measure 는 글자 폭 재기 (시험 때는 가짜 폭)
    static func wrapText(_ text: String, max: Double, measure: (String) -> Double) -> [String] {
        var lines: [String] = []
        var line = ""
        for u in text.unicodeScalars {
            let c = String(u)
            if measure(line + c) > max && !line.isEmpty {
                lines.append(line)
                line = isJSSpace(u) ? "" : c
            } else {
                line += c
            }
        }
        if !line.isEmpty { lines.append(line) }
        return lines
    }

    /// 저장 파일 이름 앞부분: 글 제목 (웹 fileStem 과 같게)
    static func fileStem(_ title: String) -> String {
        let bad = Set("\\/:*?\"<>|".unicodeScalars)
        let clean = String(String.UnicodeScalarView(title.unicodeScalars.map { bad.contains($0) || isJSSpace($0) || $0.value < 32 ? " " : $0 }))
        let one = clean.split(separator: " ").joined(separator: " ")
        let cut = String(one.prefix(40).drop { $0 == "." }).trimmingCharacters(in: .whitespaces)
        return cut.isEmpty ? "먹놀키" : cut
    }

    static func saveName(_ title: String, _ k: Int, _ name: String, jpeg: Bool) -> String {   // 제목_순서.확장자
        "\(fileStem(title))_\(pad(k))." + (jpeg ? "jpg" : (name as NSString).pathExtension)
    }

    static func reelFileName(_ title: String) -> String { fileStem(title) + "_릴스.mp4" }

    static func calTitle(_ info: Info) -> String {
        let name = info["대상"].isEmpty ? "체험단" : info["대상"]
        return "[리뷰 마감] \(name)" + (info["플랫폼"].isEmpty ? "" : " · " + info["플랫폼"])
    }

    static func isNaverURL(_ s: String) -> Bool { s.range(of: NAVER_URL, options: .regularExpression) != nil }
    static func isInstaURL(_ s: String) -> Bool { s.range(of: INSTA_URL, options: .regularExpression) != nil }
    /// 인스타 링크의 게시물 글자 (웹 igCode, 서버 ig_code). /p/ 와 /reel/ 이 달라도 같은 게시물이면 같다. 공유 링크(/share/…)는 빈 글자
    static func igCode(_ s: String) -> String {
        groups("instagram\\.com/(?!share/)(?:[\\w.]+/)?(?:p|reels?|tv)/([\\w-]{5,40})", s).first ?? ""
    }
    /// 인스타 성과를 불러올 수 있는 글: 앱이 올렸거나, 직접 올리고 링크를 넣은 릴스 (웹 igHas)
    static func igHas(_ p: Post) -> Bool {
        !p.url.isEmpty && (!(p.igPosted ?? "").isEmpty || (p.draft?.isReels == true && isInstaURL(p.url)))
    }
    static func isNaverUrl(_ s: String) -> Bool { isNaverURL(s) }   // 설계 §5.8 표기
    static func isInstaUrl(_ s: String) -> Bool { isInstaURL(s) }

    // ---------- 검사 경고 (서버명세 7.2, 화면명세 9-1) ----------
    private static func groups(_ pattern: String, _ s: String) -> [String] {   // 모든 일치의 1번 그룹
        guard let re = try? NSRegularExpression(pattern: pattern) else { return [] }
        let ns = s as NSString
        return re.matches(in: s, range: NSRange(location: 0, length: ns.length)).map { (m: NSTextCheckingResult) -> String in
            m.range(at: 1).location == NSNotFound ? "" : ns.substring(with: m.range(at: 1))
        }
    }

    private static let REQ = "'([^']+)'라고 요청"

    static func cutNote(_ w: String) -> String {   // ' — ' 부터 끝 자르기
        w.replacingOccurrences(of: "\\s*—.*\\z", with: "", options: .regularExpression)
    }

    static func requests(_ warns: [String]) -> [String] { warns.compactMap { groups(REQ, $0).first } }

    static func warnRows(_ warns: [String], _ d: Draft) -> [WarnRow] {
        let texts: [String] = d.blocks.map { $0.text }
        let all: String = [d.title, d.caption ?? "", texts.joined(separator: " ")].joined(separator: " ")
        var asks: [String] = []
        for a in groups("\\[확인 필요:?\\s*([^\\]]*)\\]", all).map({ jsTrim($0) }) where !asks.contains(a) { asks.append(a) }
        return warns.map { (s: String) -> WarnRow in
            var btns: [WarnBtn] = []
            let f: String? = groups(REQ, s).first
            if f != nil || s.contains("질문에") {
                if s.contains("질문에") { btns.append(.goQa) }   // 요청은 맨 위 [모두 고치기] 하나로 (P1-2)
            } else if s.contains("[확인 필요]") {
                btns = asks.filter { !$0.isEmpty }.map { WarnBtn.prefill(label: "\($0) 알려 주기", text: "\($0): ") }
                btns.append(.ask(label: "모르면 빼기", q: "[확인 필요] 표시된 문장은 빼 줘"))
            } else if s.contains("사진이") || s.contains("영상을") {
                btns = [.pickMore]
            } else if s.contains("칸") {
                btns = [.goInfo]
            }
            return WarnRow(text: cutNote(s), buttons: btns)
        }
    }

    static func hardWarn(_ warns: [String]) -> String? {   // 옮기기 창 맨 위 빨간 줄
        warns.first(where: { $0.contains("표시 문구") || $0.contains("쿠팡 링크") || $0.contains("'제공받은 것'") }).map { cutNote($0) }
    }

    static func needsCopyConfirm(_ warns: [String]) -> Bool {
        warns.contains(where: { $0.contains("표시 문구") || $0.contains("쿠팡 링크") })
    }

    // ---------- 내 말투 (화면명세 15장) ----------
    static func styleKey(_ p: Post) -> String { isReels(p) ? "reels" : "blog" }

    // STYLE 버튼 문구와 정확히 같을 때만 기억. 기억했으면 true
    static func learnStyle(_ all: inout [String: [String: String]], key: String, q: String) -> Bool {
        guard let g = STYLE.first(where: { $0.items.contains(q) })?.group else { return false }
        all[key, default: [:]][g] = q
        return true
    }

    static func styleOf(_ all: [String: [String: String]], _ p: Post) -> [String] {   // STYLE 묶음 순서
        let m = all[styleKey(p)] ?? [:]
        return STYLE.compactMap { m[$0.group] }
    }

    /// 서버로 보내는 info (저장 안 함). mine = 내 예전 글에서 배운 말투 (웹 내글말투, 서버가 블로그에만 씀)
    static func infoFor(_ p: Post, style: [String], mine: String = "", insta: String = "") -> Info {
        var i = p.info
        i["한줄평"] = feeling(p)
        i["말투"] = style.joined(separator: ", ")
        i["내글말투"] = mine
        i["방문일"] = p.media.map { $0.t }.filter { !$0.isEmpty }.sorted().first ?? ""   // 가장 이른 사진 촬영 시각 → '…방문 기준' (B-03)
        i["내인스타"] = insta   // 블로그 글 끝 인스타 안내 줄 (G-04, 꺼 두면 빈칸)
        return i
    }

    // ---------- 8.5 묶음: 필수 첨부·발행 리듬·월간 돌아보기·포트폴리오·결과 보고 (웹 app.js 와 글자까지 같게, golden 으로 검사) ----------
    /// 한국 날짜 'YYYY-MM-DD' (기기 시간대와 상관없이, 웹 kst)
    /// 날(1~31) → 달별 숫자 안의 그날 팔로워 칸 이름 (웹 rules.js followKey: 1일 followersa … 26일 followersz, 27일 followersza …)
    static func followKey(_ d: Int) -> String {
        let n: Int = d > 26 ? d - 27 : d - 1
        let head: String = d > 26 ? "followersz" : "followers"
        return head + String(UnicodeScalar(UInt8(97 + n)))
    }

    struct FollowWeek: Decodable, Equatable, Identifiable {
        let from: String, to: String, followers: Int, diff: Int?
        var id: String { from }
    }
    /// 주별(토~금) 팔로워. 새 주부터, 적힌 주만 (웹 rules.js 그대로, 엔진이 꺼져 있으면 빈 목록)
    static func followWeeks(_ all: [String: [String: String]], today: String) -> [FollowWeek] {
        RulesJS.call("followWeeks", [all, today, 12]) ?? []
    }

    /// 성과 보기에서 고친 칸만 그달 숫자에 넣기. 다 저장하면 창을 열어 둔 사이 다른 기기에서 온 숫자를 예전 값·빈칸으로 덮는다 (평가 V04 P0-4)
    static func monthTyped(_ all: [String: [String: String]], _ ym: String, _ typed: [String: String]) -> [String: [String: String]] {
        var out = all
        for (k, v) in typed { out[ym, default: [:]][k] = String(v.filter { $0.isASCII && $0.isNumber }.prefix(12)) }
        return out
    }

    static func kst(_ ms: Int) -> String {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = TimeZone(identifier: "UTC")
        f.dateFormat = "yyyy-MM-dd"
        return f.string(from: Date(timeIntervalSince1970: Double(ms + 32_400_000) / 1000))
    }

    /// 가이드 칸 값이 '예'인가 (웹 yesOf: 빈칸·아니오·없음·해당 없음·-·x 는 아님)
    static func yesOf(_ v: String) -> Bool {
        let t = jsTrim(v)
        return !t.isEmpty && t.range(of: "^(아니|없|해당\\s*없|-|x$)", options: [.regularExpression, .caseInsensitive]) == nil
    }

    /// 가이드 필수 첨부 (B-04): '필수첨부' 칸을 , ， 、 · / 와 '및' 으로 나누고 영상 필수면 '영상'. 겹치면 하나만
    static func attachList(_ i: Info) -> [String] {
        let src: String = i["필수첨부"]
        var parts: [String] = []
        if let re = try? NSRegularExpression(pattern: "\\s*[,，、·/]\\s*|\\s+및\\s+") {
            let ns = src as NSString
            var last = 0
            for m in re.matches(in: src, range: NSRange(location: 0, length: ns.length)) {
                parts.append(ns.substring(with: NSRange(location: last, length: m.range.location - last)))
                last = m.range.location + m.range.length
            }
            parts.append(ns.substring(from: last))
        }
        var out: [String] = []
        for x in parts.map(jsTrim) + (yesOf(i["영상필수"]) ? ["영상"] : []) where !x.isEmpty && !out.contains(x) { out.append(x) }
        return out
    }

    static func published(_ p: Post) -> Bool { !p.url.isEmpty && (p.doneAt ?? 0) != 0 }
    private static func kstDay(_ ms: Int) -> Int { Int((Double(ms + 32_400_000) / 86_400_000).rounded(.down)) }

    struct Rhythm: Equatable, Decodable {   // JSON 키 = 웹 rhythm 결과 그대로
        var week: Int                 // 이번 주(월요일부터, 한국 날짜) 발행 수
        var last: [String: String]    // 분야 → 마지막 발행일
        var gap: Int?                 // 마지막 발행 뒤 지난 날 (발행 글이 없으면 nil)
        var warn: Bool                // 14일 이상 비었음
        // 평가 V02 3단계: 블로그·릴스 나눠서 (경고는 블로그 14일 공백)
        var blog: Int                 // 이번 주 블로그 발행 수
        var reels: Int                // 이번 주 릴스 발행 수
        var gapBlog: Int?             // 마지막 블로그 뒤 지난 날 (없으면 nil)
        var gapReels: Int?            // 마지막 릴스 뒤 지난 날 (없으면 nil)
        var warnBlog: Bool            // 블로그가 14일 이상 비었음
    }
    /// G-02 발행 리듬 (웹 rhythm)
    static func rhythm(_ list: [Post], now: Int) -> Rhythm {
        if let v: Rhythm = RulesJS.call("rhythm", [list, now]) { return v }   // 3.7: 웹 rules.js 그대로 (아래는 얼려 둔 예전 본문)
        let today = kstDay(now), monday = today - (today + 3) % 7
        let pub = list.filter(published)
        var last: [String: Int] = [:]
        for p in pub {
            let a = areaOf(p.info).isEmpty ? "기타" : areaOf(p.info), t = p.doneAt ?? 0
            if t > (last[a] ?? 0) { last[a] = t }
        }
        let latest: Int = pub.map { $0.doneAt ?? 0 }.max() ?? 0
        let gap: Int? = latest != 0 ? today - kstDay(latest) : nil
        let week = pub.filter { kstDay($0.doneAt ?? 0) >= monday }.count
        // 새 칸은 엔진이 없을 때만 쓰는 대체값 (블로그·릴스를 나누지 않고 전체로)
        return Rhythm(week: week, last: last.mapValues(kst), gap: gap, warn: (gap ?? 0) >= 14,
                      blog: week, reels: 0, gapBlog: gap, gapReels: nil, warnBlog: (gap ?? 0) >= 14)
    }

    struct MonthRow: Equatable { var area: String; var n: Int; var views: Int }
    struct Monthly: Equatable {
        var rows: [MonthRow]          // 그달 처음 나온 분야 순서
        var n: Int, views: Int, coupang: Int, apply: Int, picked: Int
        var rate: Int?                // 선정률 % (신청이 0 이면 nil)
        var focus: String             // 다음 달 집중 분야 한 줄
    }
    private struct JSMonthRow: Decodable { let n: Int; let views: Int }
    private struct JSMonthly: Decodable {
        let rows: [String: JSMonthRow]
        let n: Int, views: Int, coupang: Int, apply: Int, picked: Int
        let rate: Int?
        let focus: String
    }
    private static func jsNum(_ s: String?) -> Int {   // 웹 +v || 0
        guard let s = s, let d = Double(jsTrim(s)), d.isFinite else { return 0 }
        return Int(d)
    }
    /// G-05 월간 돌아보기 (웹 monthly). extra = 직접 적은 {coupang, apply, picked}, ym = 'YYYY-MM'
    static func monthly(_ list: [Post], extra: [String: String]?, ym: String) -> Monthly {
        // 3.7: 웹 rules.js 그대로. rows 는 객체라 Swift 사전이 순서를 잃어서 키 순서를 JS 에 따로 묻는다 (아래는 얼려 둔 예전 본문)
        if let raw = RulesJS.raw("monthly", [list, extra, ym]), let m = try? JSONDecoder().decode(JSMonthly.self, from: Data(raw.utf8)),
           let order = RulesJS.keys(raw, "rows"), order.count == m.rows.count {
            let rows: [MonthRow] = order.compactMap { (a: String) -> MonthRow? in m.rows[a].map { MonthRow(area: a, n: $0.n, views: $0.views) } }
            return Monthly(rows: rows, n: m.n, views: m.views, coupang: m.coupang, apply: m.apply, picked: m.picked, rate: m.rate, focus: m.focus)
        }
        var rows: [MonthRow] = []
        for p in list where published(p) && kst(p.doneAt ?? 0).hasPrefix(ym + "-") {
            let a = areaOf(p.info).isEmpty ? "기타" : areaOf(p.info), v = p.stats?.views ?? 0
            if let k = rows.firstIndex(where: { $0.area == a }) { rows[k].n += 1; rows[k].views += v }
            else { rows.append(MonthRow(area: a, n: 1, views: v)) }
        }
        var best: MonthRow? = nil   // 글당 조회수가 가장 높은 분야 (같으면 먼저 나온 것)
        for r in rows where r.views != 0 {
            if let b = best, Double(r.views) / Double(r.n) <= Double(b.views) / Double(b.n) { continue }
            best = r
        }
        let n = rows.reduce(0) { $0 + $1.n }, views = rows.reduce(0) { $0 + $1.views }
        let apply = jsNum(extra?["apply"]), picked = jsNum(extra?["picked"])
        let focus: String = best.map { "다음 달은 글당 조회수가 가장 높은 '\($0.area)' 분야를 한 편 더 써 보세요" }
            ?? (n > 0 ? "발행 7일 뒤 조회수를 적으면 잘 되는 분야를 골라 드려요" : "이번 달 발행한 글이 아직 없어요")
        return Monthly(rows: rows, n: n, views: views, coupang: jsNum(extra?["coupang"]), apply: apply, picked: picked,
                       rate: apply != 0 ? Int((Double(picked) / Double(apply) * 100).rounded()) : nil, focus: focus)
    }

    /// G-03 체험단 신청서에 붙일 내 리뷰 목록 (최근 발행 10개, 웹 portfolio). ch = 채널 숫자 {neighbors, visitors, followers} (웹 channel())
    static func portfolio(_ list: [Post], ch: [String: String] = [:]) -> String {
        if let v: String = RulesJS.call("portfolio", [list, ch]) { return v }   // 3.7: 웹 rules.js 그대로 (아래는 얼려 둔 예전 본문, 엔진이 없을 때만)
        let pub = list.enumerated().filter { !$0.element.url.isEmpty }
            .sorted { ($0.element.doneAt ?? 0) != ($1.element.doneAt ?? 0) ? ($0.element.doneAt ?? 0) > ($1.element.doneAt ?? 0) : $0.offset < $1.offset }
            .prefix(10).map { $0.element }
        let rows: [String] = pub.map { (p: Post) -> String in
            let a = areaOf(p.info).isEmpty ? "기타" : areaOf(p.info)
            let t: String = !(p.draft?.title ?? "").isEmpty ? (p.draft?.title ?? "") : p.info["대상"]
            let v: String = (p.stats?.views ?? 0) != 0 ? " (조회 \(p.stats?.views ?? 0))" : ""
            return "- \(a) · \(t)\(v)\n  \(p.url)"
        }
        return (["[최근 리뷰]"] + rows).joined(separator: "\n")
    }

    /// G-03 업체에 보내는 결과 보고 문구 (보내기는 직접, 웹 resultReport)
    static func resultReport(_ p: Post) -> String {
        if let v: String = RulesJS.call("resultReport", [p]) { return v }   // 3.7: 웹 rules.js 그대로 (아래는 얼려 둔 예전 본문, 엔진이 없을 때만)
        let plat: String = p.info["플랫폼"]
        var lines: [String] = ["안녕하세요. \(plat.isEmpty ? "" : plat + " ")체험단으로 \(p.info["대상"]) 리뷰를 발행했어요.", "글 주소: \(p.url)"]
        if let t = p.doneAt, t != 0 { lines.append("발행일: " + kst(t)) }
        if let v = p.stats?.views, v != 0 {
            lines.append("조회수: \(v)" + ((p.stats?.at ?? 0) != 0 ? " (\(kst(p.stats?.at ?? 0)) 기준)" : ""))
        }
        lines.append("좋은 기회 주셔서 감사합니다.")
        return lines.joined(separator: "\n")
    }

    /// 발행 7일이 지났는데 조회수를 안 적은 글 (G-01, 웹 needViews)
    static func needViews(_ p: Post, now: Int) -> Bool {
        published(p) && now - (p.doneAt ?? 0) > 7 * 86_400_000 && (p.stats?.views ?? 0) == 0
    }

    // ---------- 목록 나눠 보기 (웹 inChan·listArea·shownPosts, 2026-12-28 요청) ----------
    static func listArea(_ p: Post) -> String { let a = areaOf(p.info); return a.isEmpty ? "기타" : a }
    static func nameOf(_ p: Post) -> String { let n = p.info["대상"]; return n.isEmpty ? titleOf(p) : n }   // 목록에서는 검색용 긴 제목보다 가게 이름을 먼저
    static func chanOf(_ p: Post) -> String {
        if p.draft?.kind == "reels" || isReels(p) { return "인스타" }
        return both(p) ? "블로그+인스타" : "블로그"
    }
    static func doneTime(_ p: Post) -> Int { if let t = p.doneAt, t > 0 { return t }; return p.created }
    /// c = ""(전체) / 블로그 / 인스타. 둘 다 만들 글은 양쪽에
    static func inChan(_ p: Post, _ c: String) -> Bool {
        if c.isEmpty { return true }
        if chanOf(p) == "인스타" { return c == "인스타" }
        return c == "블로그" || both(p)
    }
    /// 진행 중(마감 가까운 순) 또는 발행 완료(최근 발행 순) 가운데 그 채널·분야 글. 골라 지우기는 늘 이 안에서만
    static func listOfTab(_ posts: [Post], done: Bool, chan: String, area: String, today: Date) -> [Post] {
        let l: [Post] = posts.filter { p in !p.url.isEmpty == done && inChan(p, chan) && (area.isEmpty || listArea(p) == area) }
        if done { return l.sorted { doneTime($0) > doneTime($1) } }
        return l.sorted { byDeadline($0, $1, today: today) }
    }
    /// 그 채널에 글이 있는 분야 (순서는 늘 같게: AREAS → 모르는 분야 → 기타)
    static func listAreas(_ posts: [Post], _ chan: String) -> [String] {
        let has: Set<String> = Set(posts.filter { inChan($0, chan) }.map { listArea($0) })
        let more: [String] = has.subtracting(AREAS).subtracting(["기타"]).sorted()
        return (AREAS + more + ["기타"]).filter { has.contains($0) }
    }
    /// 화면 읽어 주기 한 문장 (웹 sayPost): 'D-2'·'4/6'·'12/28' 이 빼기·분수로 읽히지 않게
    static func say(_ p: Post, today: Date, now ms: Int) -> String {
        let t = p.info["유형"], plat = p.info["플랫폼"], now = steps(p).now
        var a: [String] = [nameOf(p)]
        if t != "내돈내산" { a.append(t + (t == "체험단" && !plat.isEmpty ? " " + plat : "")) }
        if let n = dday(p, today: today) { a.append(n < 0 ? "마감 지남" : n == 0 ? "오늘 마감" : "마감까지 \(n)일") }
        a.append(listArea(p))
        a.append(chanOf(p))
        if !p.error.isEmpty { a.append("오류가 났어요, 열어서 확인") }
        else if !p.url.isEmpty { a.append(monthDay(doneTime(p), "월 ") + "일 발행") }
        else if p.igJob != nil { a.append("인스타에 올리는 중") }
        else if now >= 0 && now < STEPS.count { a.append("\(STEPS.count)단계 중 \(now + 1)단계 \(STEPS[now])" + (p.job != nil ? " 중" : "")) }
        if p.url.isEmpty { a.append("사진 \(p.media.count)장") }
        else if needViews(p, now: ms) { a.append("조회수 적기") }
        else if let v = p.stats?.views, v > 0 { a.append("조회 \(v)") }
        return a.filter { !$0.isEmpty }.joined(separator: ", ")
    }
    /// '12/28' (한국 날짜). sep 을 '월 ' 로 주면 '12월 28'
    static func monthDay(_ ms: Int, _ sep: String = "/") -> String {
        let d = kst(ms).split(separator: "-").compactMap { Int($0) }
        return d.count == 3 ? "\(d[1])\(sep)\(d[2])" : ""
    }

    // ---------- 가이드 결과로 칸 채우기 (화면명세 4장 finish guide) ----------
    static func applyGuide(_ p: inout Post, _ r: [String: String]) -> Int {
        var n = 0
        for k in r.keys.sorted() where k != "느낌칩" {
            guard var v = r[k], !v.isEmpty, p.info[k].isEmpty else { continue }
            if k == "분야" && !AREAS.contains(v) { continue }
            if k == "플랫폼" {   // '디너의 여왕' → '디너의여왕'
                let packed = String(String.UnicodeScalarView(v.unicodeScalars.filter { !isJSSpace($0) }))
                v = PLATFORMS.first(where: { $0 == packed }) ?? v
            }
            p.info[k] = v
            n += 1
        }
        if p.draft != nil && n > 0 { p.dirty = true }
        return n
    }
}
