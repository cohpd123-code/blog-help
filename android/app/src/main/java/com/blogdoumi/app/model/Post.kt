package com.blogdoumi.app.model

// 글·사진·초안 모델 (필드 이름 = JSON 키 = 웹 키, 설계 5.1). 모두 바꿀 수 없는 값이고 바꿀 때는 copy.

/** 글의 사진·영상 한 칸. file·thumb 는 filesDir 기준 상대 경로. */
/** 동기화(웹 sync.js): remote = 줄인 사진을 내 계정 보관함에 올림, th = 썸네일을 올림, w·h = 웹·아이폰이 줄 수 있는 크기(그대로 보존).
 *  gone·noUp 은 이 기기 표시 (gone = 보관함에서 지워져 썸네일만, noUp = 못 읽어 올리지 못함). file 이 "" 면 이 기기에 파일이 없는 다른 기기 사진 */
data class Media(
    val id: String, val name: String, val kind: String, val t: String, val file: String, val thumb: String?,
    val remote: Boolean = false, val th: Boolean = false, val w: Int? = null, val h: Int? = null,
    val gone: Boolean = false, val noUp: Boolean = false,
    /** 영상 720p 사본 (영상공유설계안_V01): vr = 사본이 내 계정에 있음, vo = 사본이 원본에서 잘라 낸 앞부분 초 (둘은 동기화).
     *  기기에만: cp = 이 기기 파일이 받은 사본, cpo = 받을 때의 vo, noUpV = 올릴 수 없는 영상(다시 시도 안 함), vdur = 원본 길이 초 */
    val vr: Boolean = false, val vo: Double? = null,
    val cp: Boolean = false, val cpo: Double? = null, val noUpV: Boolean = false, val vdur: Double? = null,
) {
    /** 받은 사본(cp)은 원본에서 vo 초 뒤부터라, 장면 시작점(원본 기준)에서 이만큼 뺀다 (웹 clipStart) */
    val off: Double get() = if (cp) vo ?: 0.0 else 0.0
    /** 화면·AI·릴스에 쓸 파일: 기기 파일이 없으면 썸네일로 대신 (웹 still/bitmap 의 thumb 대체) */
    val src: String get() = file.ifEmpty { thumb ?: "" }
}

/** 초안 한 덩어리. media = draft.media 의 1부터 세는 번호(없으면 글만), sec = 릴스 장면 초(없으면 2 로 봄). */
/** cap = 블로그 사진 설명 (사진 있는 블록만, 블로그디벨롭안_V01) */
/** start = 영상 장면을 원본 몇 초부터 쓸지 (R-03, 없으면 0) */
/** extra = 앱이 모르는 키들의 JSON 글자 (웹이 새로 더한 키를 백업 왕복에서 지우지 않게) */
/** whole = 메뉴판처럼 전체가 보여야 하는 사진 → 릴스에서 액자로 (서버가 줌, 없으면 null = 키 없음) */
data class Block(val media: Int?, val text: String = "", val sec: Double? = null, val cap: String? = null, val start: Double? = null, val extra: String? = null, val whole: Boolean? = null)

/** 초안이 쓰는 사진. file = 초안 만들 때 보낸 사진 id. */
data class DMedia(val file: String, val kind: String)

data class Draft(
    val kind: String? = null, val title: String = "", val notice: List<String> = emptyList(),
    val ad: String? = null, val blocks: List<Block> = emptyList(), val caption: String? = null,
    val account: String? = null, val link: String? = null, val place: String? = null, val map: String? = null, val mapName: String? = null,
    val hashtags: List<String> = emptyList(), val media: List<DMedia> = emptyList(),
    val made: String? = null, val revision: Int = 0, val auto: Int = 0,
    /** 릴스 둘째 장면 📍 위치 칩 · 마지막 정보 카드 [이름, 값] 줄 (릴스디벨롭안_V01) */
    val pin: String? = null, val card: List<List<String>>? = null,
    /** 릴스 첫 장면 훅 후보 (R-01, 최대 3개). 고르면 첫 블록 text 가 된다 */
    val hooks: List<String>? = null,
    /** 앱이 모르는 키들의 JSON 글자 (Block.extra 와 같음) */
    val extra: String? = null,
) { val reels: Boolean get() = kind == "reels" }

/** 진행 중 작업. kind = draft | revise | guide, at = 시작 ms. */
/** feel = 요청 때의 질문 답·느낀 점 (웹 job.feel, 끝나면 Post.draftFeel 로) */
data class Job(val id: String, val kind: String, val at: Long, val msg: String = "", val feel: String? = null)

data class Post(
    val id: String, val created: Long, val updated: Long,
    val info: Map<String, String> = emptyMap(), val chips: List<String> = emptyList(),
    val media: List<Media> = emptyList(), val draft: Draft? = null, val prevDraft: Draft? = null,
    val undone: Boolean = false, val warns: List<String> = emptyList(), val job: Job? = null,
    val error: String = "", val url: String = "", val doneAt: Long? = null,
    val copied: Boolean = false, val copiedText: Boolean = false, val savedPhotos: Boolean = false,
    val titleCopied: Boolean = false, val dirty: Boolean = false, val mediaChanged: Boolean = false,
    val openFields: Boolean? = null,   // 설정 접는 칸: null = 기본(펼침), 사용자가 접고 펼치면 기억 (웹 openFields ?? true)
    /** 인터뷰 질문의 답 (JSON info.답, 질문 → 답). null = 키 없음 */
    val answers: Map<String, String>? = null,
    /** 한 조각씩 붙이기 진행 (다음에 복사할 조각 번호, 0부터. 웹 p.piece) */
    val piece: Int = 0,
    /** 발행 뒤 성과 (G-01, 웹 p.stats). 조회수는 직접 적거나 인스타 성과 불러오기 */
    val stats: Stats? = null,
    /** 가이드 필수 첨부 중 넣었다고 체크한 것 (B-04, 웹 p.attached) */
    val attached: List<String> = emptyList(),
    /** 게시 뒤 체크 (웹 p.after, 예: label = 유료 파트너십 레이블을 켰어요) */
    val after: Map<String, Boolean> = emptyMap(),
    /** 광고 릴스의 '유료 파트너십 레이블을 켰어요' 체크 시각 (웹 p.labelOk, 평가 V02 3단계. 동기화·백업에 들어감) */
    val labelOk: Long? = null,
    /** 인스타에 올린 게시물 id (웹 p.igPosted, 성과 불러오기에 씀) */
    val igPosted: String? = null,
    /** 배경 음악 id (웹 p.music, "" = 없음, null = 고른 적 없음 → 마지막에 고른 곡) */
    val music: String? = null,
    /** 릴스 음성 (웹 p.voice). null = 고른 적 없음. 만든 소리는 기기의 voice/ 에만 */
    val voice: PostVoice? = null,
    /** 이 초안이 본 질문 답·느낀 점 (웹 p.draftFeel). 지금 feeling 과 다르면 초안 위 [바뀐 내용 반영하기] */
    val draftFeel: String? = null,
    /** [맞아요]를 누른 메뉴판 가격 줄 (웹 p.cardOk). 초안의 cardRead 와 같으면 안내를 숨긴다 */
    val cardOk: String? = null,
    /** 인스타에 올리는 작업 (웹 p.igJob = {id, at}). 있는 동안 뒤에서 /api/job 확인, 끝나면 null */
    val igJob: IgJob? = null,
    /** 휴지통에 넣은 시각 (웹 p.trashed). 있으면 목록에서 빠지고 2일 뒤 앱을 열 때 지워진다 */
    val trashed: Long? = null,
    /** 기기 간 동기화 (웹 p.syncRev·syncDirty·syncSig, 기기 전용 칸): 서버 판 번호 · 안 보낸 수정 · 마지막으로 맞춘 내용 서명 */
    val syncRev: Long = 0L, val syncDirty: Boolean = false, val syncSig: String = "",
    /** 앱이 모르는 글 칸들의 JSON 글자 (웹이 새로 더한 칸을 저장·동기화 왕복에서 지우지 않게, Draft.extra 와 같음) */
    val extra: String? = null,
) { fun i(k: String): String = info[k] ?: "" }

/** who: ""·f·m·me, say = 장면별 읽을 문장(null = 아직), of = 그 문장을 쓴 장면 표시 (media.Voice) */
data class PostVoice(val who: String = "", val say: List<String?> = emptyList(), val of: List<String> = emptyList())

/** 인스타 올리기 작업 id · 시작 ms (웹 p.igJob) */
data class IgJob(val id: String, val at: Long)

/** 성과 (웹 p.stats). at = 적은 때 ms, watch = 평균 시청 초 */
data class Stats(val views: Long? = null, val at: Long? = null, val reach: Long? = null, val saved: Long? = null, val shares: Long? = null, val watch: Double? = null)

/** 따라하기 한 단계. go = 안내한 버튼을 실제로 누르면 자동 완료. textReels = 릴스 초안일 때 쓰는 문구(없으면 text). */
data class Tip(val id: String, val go: Boolean, val text: String, val textReels: String? = null)

/** 웹 상수 원문 그대로 (화면명세 1장·19장). 순서가 있는 것은 순서 그대로. */
object K {
    /** [저장값, 색코드, 설명] */
    val TYPES: List<List<String>> = listOf(
        listOf("체험단", "exp", "가게·서비스 방문 후기"), listOf("제품리뷰", "prod", "받은 제품 사용 후기"),
        listOf("쿠팡", "cp", "쿠팡파트너스 링크 글"), listOf("내돈내산", "own", "내 돈으로 간 곳·산 것"),
    )

    /** [저장값, 색코드, 띠 문구, 설명 문구] */
    val CHANNELS: List<List<String>> = listOf(
        listOf("블로그", "blog", "네이버 블로그", "블로그 글"), listOf("인스타", "ig", "인스타 릴스", "릴스·캡션"),
        listOf("둘다", "both", "둘 다", "블로그 + 릴스 한 번에"),
    )

    /** 가이드가 있는 글 종류 */
    val GUIDE: Set<String> = setOf("체험단", "제품리뷰")

    /** 칸 키 → [이름표, 안내(placeholder)] */
    val FIELDS: LinkedHashMap<String, List<String>> = linkedMapOf(
        "대상" to listOf("가게·제품 이름", "예) 판교 OO파스타"),
        "소개" to listOf("가게·제품 소개", "업체 소개·대표 메뉴·꼭 강조할 점. 가이드를 붙여넣으면 채워져요"),
        "제공받은것" to listOf("제공받은 것", "예) 2인 식사권 / 원고료도 받았으면 식사권 및 원고료"),
        "쿠팡링크" to listOf("쿠팡 링크", "쿠팡파트너스에서 만든 링크"),
        "필수키워드" to listOf("필수 키워드", "쉼표로 구분"),
        "필수해시태그" to listOf("필수 해시태그", "예) #판교맛집 #파스타"),
        "최소사진수" to listOf("최소 사진 수", "숫자만"),
        "최소글자수" to listOf("최소 글자 수", "숫자만"),
        "지도" to listOf("주소", "글 끝에 위치·네이버 지도 링크로 들어가요"),
        "마감일" to listOf("리뷰 마감일", ""),
        "키워드횟수" to listOf("키워드 최소 횟수", "본문에 몇 번 이상 (숫자만)"),
        "제목키워드" to listOf("제목에 꼭 넣을 키워드", "쉼표로 구분"),
        "영상필수" to listOf("영상 필수", "필수면 예"),
        "금지사항" to listOf("가이드 금지 사항", "예) 다른 업체 언급 금지"),
        "계정태그" to listOf("인스타 계정 태그", "가게·브랜드 계정 예) @pangyo_pasta (가이드에 있으면 채워져요. 내 계정은 넣지 않아도 돼요)"),
        "필수첨부" to listOf("가이드 필수 첨부", "예) 지도, 배너 (올리기 창에서 넣었는지 체크해요)"),
        "사용기간" to listOf("써 본 기간", "예) 3개월 (알면 제목·소제목에 들어가요)"),
    )

    val BLOG_ONLY: List<String> = listOf("최소글자수", "키워드횟수", "제목키워드")

    /** 글 종류별로 '세부 정보'에 보여 줄 칸 (이 순서대로) */
    val SHOW: LinkedHashMap<String, List<String>> = linkedMapOf(
        "체험단" to listOf("소개", "마감일", "제공받은것", "필수키워드", "키워드횟수", "제목키워드", "필수해시태그", "최소사진수", "최소글자수", "영상필수", "필수첨부", "지도", "금지사항"),
        "제품리뷰" to listOf("소개", "마감일", "제공받은것", "필수키워드", "키워드횟수", "제목키워드", "필수해시태그", "최소사진수", "최소글자수", "영상필수", "필수첨부", "금지사항"),
        "쿠팡" to listOf("쿠팡링크", "사용기간", "제공받은것"),
        "내돈내산" to listOf("지도", "필수키워드", "필수해시태그", "제공받은것"),
    )

    /** 분야 = 블로그 카테고리 (웹 AREAS·ALIAS·FOOD·PLACES, 카테고리안_V01.md) */
    val AREAS: List<String> = listOf("맛집", "카페·디저트", "아기랑 맛집", "아이랑 갈 곳", "육아템", "육아 일상", "제품", "뷰티", "다이빙", "골프")
    val ALIAS: Map<String, String> = mapOf("가전" to "제품", "육아" to "육아템")
    val FOOD: List<String> = listOf("맛집", "카페·디저트", "아기랑 맛집")
    val PLACES: List<String> = FOOD + listOf("아이랑 갈 곳", "다이빙", "골프")
    val PLATFORMS: List<String> = listOf("리뷰노트", "레뷰", "디너의여왕", "리뷰플레이스", "서울오빠", "강남맛집", "미블", "링블", "태그바이", "투잡커넥트")

    /** 분야 → 느낌 칩. 분야가 목록에 없으면 FEEL[""] */
    /** 인터뷰 질문 (웹 QA · QA_MORE): 질문 to 예시. 답한 만큼 글이 길어진다 */
    val QA: Map<String, List<Pair<String, String>>> = linkedMapOf(
        "맛집" to listOf("주문한 메뉴와 가격" to "예) 크림파스타 18,000원, 마르게리타 피자", "가장 맛있던 메뉴와 맛" to "예) 크림이 꾸덕하고 면이 쫄깃했어요", "누구와, 어떤 날" to "예) 남편과 금요일 저녁 데이트", "웨이팅·예약·주차" to "예) 7시에 10분 기다림, 건물 주차 2시간 무료", "아쉬웠던 점 하나" to "예) 피자가 조금 짰어요", "다시 갈지, 누구에게 추천할지" to "예) 데이트로 또 갈래요"),
        "방문" to listOf("받은 서비스·프로그램" to "예) 60분 전신 관리", "가장 좋았던 순간" to "예) 어깨 뭉친 곳을 오래 풀어 주셨어요", "누구와, 언제" to "예) 혼자 토요일 오전", "예약·대기·주차" to "예) 네이버 예약, 대기 없음", "아쉬웠던 점 하나" to "예) 샤워실이 좁았어요", "다시 갈지, 누구에게 추천할지" to "예) 거북목 직장인에게 추천"),
        "제품" to listOf("쓰게 된 계기·쓰는 상황" to "예) 아침마다 바빠서 / 원룸 주방에서", "써 본 기간" to "예) 2주 동안 매일", "가장 좋았던 점 (구체적으로)" to "예) 5분이면 세척 끝", "아쉬웠던 점 하나" to "예) 생각보다 무거워요", "누구에게 추천할지" to "예) 1~2인 가구"),
        "아이랑 갈 곳" to listOf("아이 나이와 같이 간 사람" to "예) 30개월 아들, 남편과", "입장료·예약" to "예) 어른 1만 원, 36개월 미만 무료, 네이버 예약", "아이가 가장 좋아한 것" to "예) 모래 놀이터에서 1시간", "편의시설 (수유실·유모차·주차·식당)" to "예) 수유실 깨끗, 유모차 대여 무료", "머문 시간·붐빔" to "예) 2시간, 주말 오전이라 한산", "아쉬웠던 점 하나" to "예) 그늘이 부족해요", "몇 살에게 추천할지" to "예) 3~6세"),
        "육아 일상" to listOf("오늘 있었던 일" to "예) 처음으로 혼자 다섯 걸음 걸었어요", "아이 나이(개월)" to "예) 13개월", "기억하고 싶은 순간·말" to "예) 넘어지고도 웃으며 다시 일어났어요", "내 마음·느낀 점" to "예) 뭉클하고 대견했어요", "다른 부모에게 나누고 싶은 팁" to "예) 걸음마 신발은 바닥이 얇은 게 좋았어요"),
        "다이빙" to listOf("간 곳·포인트" to "예) 가평 다이빙풀 / 세부 모알보알", "함께한 사람·업체·강사" to "예) 동호회 4명, OO다이브", "비용 (입장·장비 대여·강습)" to "예) 입장 4만 원, 장비 대여 2만 원", "수심·시야·수온" to "예) 최대 15m, 시야 좋음, 26도", "가장 좋았던 순간" to "예) 거북이를 만났어요", "아쉬웠던 점·다음 목표" to "예) 이퀄라이징이 어려웠어요"),
        "골프" to listOf("간 곳 (골프장·연습장·스크린)" to "예) OO CC 레이크 코스", "함께한 사람·날씨" to "예) 회사 동료 4명, 맑고 바람 약간", "비용 (그린피·카트·캐디)" to "예) 주말 그린피 22만 원, 카트 2.5만 원", "코스·그린 상태" to "예) 페어웨이 넓고 그린 빠른 편", "내 스코어·잘된 샷 (원할 때만)" to "예) 98타, 첫 파", "아쉬웠던 점·다음 목표" to "예) 100타 깨기"),
    )
    val QA_MORE: Map<String, List<Pair<String, String>>> = linkedMapOf(
        "카페·디저트" to listOf("자리·분위기 (뷰·콘센트·좌석)" to "예) 창가 통창 뷰, 콘센트 자리 많음"),
        "아기랑 맛집" to listOf("아기 의자·수유실·기저귀 갈 곳" to "예) 아기 의자 2개, 화장실에 기저귀 갈이대", "아이가 먹은 메뉴·반응" to "예) 맵지 않은 돈가스를 잘 먹었어요", "유모차·좌석 (턱·좌식·룸)" to "예) 입구 턱 없음, 좌식 룸 있음"),
        "육아템" to listOf("아이 나이(개월)·반응" to "예) 18개월, 혼자서도 잘 써요", "세척·소재·크기" to "예) 실리콘이라 열탕 소독 가능, 기저귀 가방에 쏙"),
        "제품" to listOf("놓은 곳·크기 느낌" to "예) 원룸 주방 선반에 딱 맞아요"),
        "뷰티" to listOf("내 피부 타입·고민" to "예) 수부지, 볼에 붉은기"),
    )

    val FEEL: LinkedHashMap<String, List<String>> = linkedMapOf(
        "맛집" to listOf("맛있었어요", "양이 넉넉해요", "가성비 좋아요", "분위기 좋아요", "직원이 친절해요", "재방문 의사 있어요", "웨이팅이 있었어요", "주차가 편해요", "주차가 불편해요", "간이 조금 셌어요"),
        "카페·디저트" to listOf("커피가 맛있어요", "디저트가 맛있어요", "분위기 좋아요", "사진 찍기 좋아요", "오래 있기 좋아요", "좌석이 편해요", "가격이 조금 있어요", "주차가 편해요"),
        "아기랑 맛집" to listOf("아기 의자 있어요", "아이 메뉴 있어요", "유모차 들어가요", "좌석이 넓어요", "직원이 아이에게 친절해요", "맛있었어요", "아이가 잘 먹었어요", "주차가 편해요"),
        "아이랑 갈 곳" to listOf("아이가 정말 좋아했어요", "수유실·기저귀 갈이대 있어요", "유모차 다니기 편해요", "주차가 편해요", "붐볐어요", "입장료 대비 만족해요", "또 오고 싶어요", "그늘·쉴 곳이 부족해요"),
        "육아 일상" to listOf("뭉클했어요", "웃음이 났어요", "힘들었지만 뿌듯해요", "처음 해 본 날", "기록해 두고 싶어요"),
        "제품" to listOf("성능 만족해요", "사용법이 쉬워요", "디자인이 예뻐요", "관리가 편해요", "소음이 조금 있어요", "생각보다 커요", "가격 대비 만족해요"),
        "뷰티" to listOf("발림성이 좋아요", "촉촉하게 느껴졌어요", "향이 좋아요", "오래 가는 편이에요", "바른 뒤 따갑거나 불편하진 않았어요(제 피부 기준)", "색이 예뻐요", "용량이 조금 적어요"),
        "육아템" to listOf("아이가 좋아해요", "세척이 편해요", "만듦새가 단단해 보여요", "가벼워요", "부피가 커요", "가격 대비 만족해요"),
        "다이빙" to listOf("시야가 좋았어요", "물이 따뜻했어요", "강사님이 친절해요", "장비 상태 좋아요", "무서웠지만 재밌었어요", "또 가고 싶어요"),
        "골프" to listOf("코스 관리가 잘 돼 있어요", "그린이 빨라요", "경치가 좋아요", "캐디님이 친절해요", "가격이 조금 있어요", "또 가고 싶어요"),
        "" to listOf("만족해요", "디자인이 좋아요", "가격 대비 만족해요", "쓰기 편해요", "아쉬운 점도 있어요"),
    )
    /** 분야별 촬영 팁 (웹 SHOTS) */
    val SHOTS: Map<String, List<String>> = linkedMapOf(
        "맛집" to listOf("간판·입구 1장 (상호가 보이게)", "메뉴판 1장 (가격이 보이게)", "자리·분위기 1~2장", "음식마다 위에서 전체 1장 + 가까이 1장", "한 입 들어 올린 장면 (면·단면)", "영상 3초: 면을 젓가락으로 들어 올리기·국물 뜨기 (릴스 첫 장면에 가장 좋아요)", "영상 3~5초: 김·지글지글·치즈 늘어나는 순간", "주차장·웨이팅 줄 (있으면)"),
        "카페·디저트" to listOf("외관·입구", "메뉴판 (가격이 보이게)", "좌석·창가 뷰 (사람 없을 때)", "음료와 디저트를 함께 위에서", "디저트 단면·크림 가까이", "영상: 라떼 붓는 순간, 포크로 자르는 장면"),
        "아기랑 맛집" to listOf("입구 (턱·경사로가 보이게)", "아기 의자·좌석·룸", "수유실·기저귀 갈이대 (있으면)", "아이 메뉴·아이용 식기", "음식 위에서 전체 + 가까이", "아이는 뒷모습·손만 (얼굴은 가리기)"),
        "아이랑 갈 곳" to listOf("입구·안내판 (이름이 보이게)", "요금표·운영 시간표", "놀이 공간 전체 1장", "아이가 노는 뒷모습·손 (얼굴은 가리기)", "수유실·화장실·유모차 보관소", "주차장·식당·매점", "영상 3~5초: 아이가 노는 장면"),
        "육아템" to listOf("상자·구성품을 펼친 모습", "크기 비교 (손·기저귀 가방 옆)", "아이가 쓰는 장면 (얼굴은 가리기)", "분리·세척한 모습", "소재·마감 가까이", "영상: 접고 펴기·조립하는 장면"),
        "육아 일상" to listOf("그날의 장소·풍경", "아이 손·발·뒷모습 (얼굴은 원할 때만)", "함께한 물건 (책·장난감·간식)", "기억하고 싶은 순간 영상 3~5초"),
        "제품" to listOf("상자·구성품", "정면·옆·뒷면", "실제로 쓰는 곳에 둔 모습", "크기 비교 (손·컵 옆)", "버튼·화면 가까이", "영상: 작동하는 장면"),
        "뷰티" to listOf("패키지 앞면·성분표 뒷면", "손등 발림 (자연광)", "바르기 전·후 (같은 빛·같은 각도)", "용량·크기 비교", "영상: 펌핑·발리는 장면"),
        "다이빙" to listOf("장소·포인트 표지판", "장비 (대여·내 장비)", "물속 풍경·만난 생물", "함께한 팀 (얼굴은 동의받고)", "다이브 컴퓨터·로그 화면", "영상 3~5초: 입수·물속 장면"),
        "골프" to listOf("클럽하우스·입구", "티잉 그라운드에서 본 코스 전경", "그린·페어웨이 상태 가까이", "카트·그늘집·식당 메뉴", "스코어카드 (원할 때만)", "영상 3~5초: 내 스윙"),
    )

    val STEPS: List<String> = listOf("접수", "사진", "초안", "검사", "복사", "발행")
    val QUICK_REELS: List<String> = listOf("자막을 더 짧게", "첫 장면을 더 강하게", "캡션 다시 써 줘", "커버 문구 다시 지어 줘", "전체를 20초 안으로")
    val QUICK: List<String> = listOf("더 길게 써 줘", "더 짧게 줄여 줘", "말투를 더 친근하게", "더 담백하게", "제목 다시 지어 줘")
    val JOB: Map<String, String> = mapOf("draft" to "초안 쓰는 중", "revise" to "고치는 중", "guide" to "가이드 읽는 중")
    const val DATA_NOTE = "무료 제미나이로 보내는 사진과 글(느낀 점, 붙여넣은 가이드)은 구글이 서비스 개선에 쓰고 사람이 볼 수도 있어요. 얼굴·영수증·집 안 사진, 연락처·주소 같은 개인정보는 빼 주세요."
    /** AI 에 보내는 base64 글자 수 합계 상한 (서버 25MB 보다 작게) */
    const val MAX_B64 = 15_000_000

    /** 작업 중에도 되는 동작 (웹 BUSY_OK, 화면명세 17장). 나머지는 '지금 작업이 끝난 뒤 눌러 주세요' */
    val BUSY_OK: Set<String> = setOf(
        "open", "back", "new", "tab", "ship", "copyText", "copyTitle", "piece", "pieceGo", "savePhotos", "blk", "pick", "msel", "delete",
        "pasteUrl", "saveUrl", "copyUrl", "backup", "restore",
    )

    val NAVER_URL = Regex("""^https?://((m\.)?blog\.naver\.com|naver\.me)/""")
    val INSTA_URL = Regex("""^https?://(www\.)?instagram\.com/""")

    /** 체험단 사이트 (투잡커넥트는 없음 → 사이트 버튼 안 나옴) */
    val SITES: LinkedHashMap<String, String> = linkedMapOf(
        "리뷰노트" to "https://www.reviewnote.co.kr/", "레뷰" to "https://www.revu.net/", "디너의여왕" to "https://dinnerqueen.net/",
        "리뷰플레이스" to "https://www.reviewplace.co.kr/", "서울오빠" to "https://www.seoulouba.co.kr/", "강남맛집" to "https://xn--939au0g4vj8sq.net/",
        "미블" to "https://www.mrblog.net/", "링블" to "https://www.ringble.co.kr/", "태그바이" to "https://tagby.io/",
    )

    /** 내 말투 묶음 (길이 → 말투 → 자막 → 첫장면 순서, 웹 STYLE) */
    val STYLE: LinkedHashMap<String, List<String>> = linkedMapOf(
        "길이" to listOf("더 길게 써 줘", "더 짧게 줄여 줘"), "말투" to listOf("말투를 더 친근하게", "더 담백하게"),
        "자막" to listOf("자막을 더 짧게"), "첫장면" to listOf("첫 장면을 더 강하게"),
    )

    /** 따라하기 14단계 (웹 TIPS 순서·문구 그대로, 3.5. 조건 판정은 Coach.kt) */
    val TIPS: List<Tip> = listOf(
        Tip("new", true, "여기를 눌러 새 글을 시작하세요. 사진·영상은 다음 화면에서 고르면 돼요."),
        Tip("chan", false, "어디에 올릴지 바꾸려면 여기서 고르세요. 네이버 블로그, 인스타 릴스, 또는 [둘 다](한 번에 두 개)예요."),
        Tip("type", false, "글 종류를 고르세요. 체험단 · 받은 제품 · 쿠팡 · 내 돈으로 간 곳(내돈내산) 중 하나예요. 그 아래 분야는 내 블로그 카테고리예요 — 고르면 질문·촬영 팁·글 구성이 맞춰져요."),
        Tip("drop", true, "[사진·영상 고르기]를 눌러 블로그에 올릴 사진·영상을 고르세요. 여러 장을 한 번에 골라도 돼요."),
        Tip("photos", false, "고른 사진이에요. 사진 하나를 누르고 옮길 자리를 누르면 순서가 바뀌어요. [추가]로 더 넣을 수 있어요."),
        Tip("guide", false, "체험단 사이트의 가이드 글을 통째로 복사해 왔다면 이 버튼을 누르세요. 키워드·사진 수 칸이 저절로 채워져요. 없으면 [다음]."),
        Tip("feel", false, "바로 아래에서 느낀 점을 체크하세요. '질문에 답하면 글이 길어져요' 카드에 짧게 답하면(메뉴·가격·누구와 등) 글이 길고 생생해져요."),
        Tip("cal", false, "마감일이 있으면 이 버튼으로 폰 달력에 넣어 두세요. 마감을 놓치지 않아요."),
        Tip("draft", true, "준비됐으면 [초안 만들기]를 누르세요 (인스타는 [릴스 초안 만들기]). 보통 20~40초 걸리고, 기다리는 동안 다른 앱을 써도 돼요."),
        Tip("warns", false, "올리기 전에 고칠 것이 여기 나와요. 맨 위 [모두 고치기]를 누르면 AI 가 한 번에 고쳐 줘요."),
        Tip("blk", false, "문단이나 사진을 누르면 [더 짧게] [더 자세히] [다르게 쓰기] 버튼이 나와요."),
        Tip("ask", false, "고칠 점을 말로 적어 보내도 돼요. 예: \"가격 이야기 빼 줘\". 마음에 안 들면 [되돌리기]."),
        Tip("ship", true, "다 고쳤으면 오른쪽 위 [네이버에 올리기](릴스는 [인스타에 올리기])를 누르세요. 올리는 순서가 나와요."),
        Tip(
            "shipSteps", false,
            "위에서부터 차례로 하면 끝이에요: 사진 저장 → 제목 복사하고 네이버 열기 → 본문 붙여넣기(폰은 [한 조각씩 붙이기]) → 글 주소 넣기.",
            "위에서부터 차례로 하면 끝이에요: 영상 만들어 저장 → 캡션 복사 → [확인하고 바로 올리기](인스타 연결 시) 또는 인스타에서 직접 올리기 → 릴스 주소 넣기.",
        ),
    )
}
