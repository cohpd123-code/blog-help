"""네이버 블로그 리뷰 초안 엔진. 화면은 app.py.

글 1편 = 작업함/ 아래 폴더 1개 (사진·영상 + info.json).
제미나이로 초안을 쓰고 그 폴더에 초안.json 과 미리보기.html 을 만든다.
"""
import base64
import difflib
import io
import json
import re
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime
from html import escape
from pathlib import Path

from PIL import Image, ImageOps

try:  # 회사망 SSL 검사 장비 대응. 없어도 개인 PC 에서는 문제없음
    import truststore
    truststore.inject_into_ssl()
except ImportError:
    pass

ROOT = Path(sys.executable).parent if getattr(sys, "frozen", False) else Path(__file__).parent  # exe 면 exe 옆
INBOX = ROOT / "작업함"
PHOTO_EXT = {".jpg", ".jpeg", ".png", ".webp"}
VIDEO_EXT = {".mp4", ".mov", ".avi", ".mkv"}
API = "https://generativelanguage.googleapis.com/v1beta/models"
MAX_REQUEST = 15_000_000  # 제미나이 한 번 요청 한도(약 20MB)보다 여유 있게

BUY = "👉 가격 확인하기: "   # 쿠팡 링크 문구 (W-05: '구매 링크'보다 누름이 많다는 마케팅 의견)
COUPANG_NOTICE = "이 포스팅은 쿠팡 파트너스 활동의 일환으로, 이에 따른 일정액의 수수료를 제공받습니다."
# 표시 문구와 모순되거나 과장 광고로 문제 될 수 있는 표현 (공정위 심사지침, 화장품·식품 표시광고법)
# 띄어쓰기를 지우고 비교한다 ("내 돈 내 산"도 걸리게)
# 대가를 부정하는 말: 받은 게 있으면 거짓 표시라 금지. 정말 내 돈으로 간 '내돈내산' 글에서는 사실이라 허용
DENY = ["내돈내산", "직접구매", "직접샀", "제돈으로", "사비로", "자비로", "광고아님", "협찬아님", "노협찬"]
BANNED = DENY + ["최저가", "업계1위", "유일한", "치료", "완치", "무독성", "부작용없"]
# 분야별로만 보는 효능·안전 단정 표현 (맛집 글의 "안전하게 주차" 같은 오탐을 피하려고 분야를 나눔)
CAUTION = {
    "뷰티": ["저자극", "자극없", "민감성피부도", "무해", "무첨가", "효과", "개선", "예방", "아토피", "재생"],
    "육아템": ["안전", "무해", "무첨가", "아토피", "예방", "효과"],
}

# 분야 = 작성자 블로그(blog.naver.com/cohpd) 카테고리 (카테고리안_V01.md). 웹 AREAS·categoryOf 와 같게
AREAS = ("맛집", "카페·디저트", "아기랑 맛집", "아이랑 갈 곳", "육아템", "육아 일상", "제품", "뷰티", "다이빙", "골프")
ALIAS = {"가전": "제품", "육아": "육아템"}   # 예전 글의 분야
FOOD = ("맛집", "카페·디저트", "아기랑 맛집")
PLACES = FOOD + ("아이랑 갈 곳", "다이빙", "골프")


def area(info):
    f = (info.get("분야") or "").strip()
    return ALIAS.get(f, f)


# 분야별 본문 소제목 (앞부분). 뒤는 모두 🤔 아쉬운 점 → ✅ 한눈에 정리 → 📝 솔직 한줄평
HEADS = {
    "맛집": ["📍 위치·분위기", "🍽️ 메뉴 이야기"],
    "카페·디저트": ["📍 위치·분위기", "☕ 메뉴 이야기"],
    "아기랑 맛집": ["📍 위치·분위기", "👶 아기랑 가 보니", "🍽️ 메뉴 이야기"],
    "아이랑 갈 곳": ["📍 위치·이용 정보", "🧸 놀아 보니"],
    "육아템": ["📦 구성·첫인상", "👶 아이랑 써 보니"],
    "다이빙": ["📍 장소·이용 정보", "🤿 다녀 보니"],
    "골프": ["📍 골프장·이용 정보", "⛳ 쳐 보니"],
}
TAIL = ["🤔 아쉬운 점", "✅ 한눈에 정리", "📝 솔직 한줄평"]
TITLES = {
    "맛집": "지역(시·구·동 또는 역) + 메뉴 맛집 + (상황 키워드: 데이트·가족외식 등, 알 때만) + 상호 + 솔직후기",
    "카페·디저트": "지역(동·역) + 카페 또는 디저트 종류 + (상황: 작업하기 좋은·뷰 맛집 등, 알 때만) + 상호 + 솔직후기",
    "아기랑 맛집": "지역 + 아기랑 가기 좋은 + 메뉴 맛집 + (아기의자·수유실 등 핵심 편의, 알 때만) + 상호 + 솔직후기",
    "아이랑 갈 곳": "지역 + 아이랑 갈 만한 곳 종류(실내 놀이터·체험·공원 등) + 장소명 + (추천 나이, 알 때만) + 솔직후기",
    "육아템": "제품명 + 아이 개월 수(알 때만) + 핵심 특징 + 솔직후기",
    "다이빙": "지역 + 장소·포인트 이름 + 다이빙 종류(펀다이빙·프리다이빙·강습 등, 알 때만) + 후기",
    "골프": "지역 + 골프장(연습장·스크린) 이름 + (코스 이름, 알 때만) + 라운딩 후기",
}
SENSE = {
    "아기랑 맛집": "맛·식감 감각 표현과 아이 반응 묘사",
    "아이랑 갈 곳": "아이 반응을 그린 묘사(신나서 뛰어다닌, 집중한 등)",
    "다이빙": "물빛·물속 느낌 같은 감각 표현",
    "골프": "손맛·경치·잔디 느낌 같은 감각 표현",
}
DIARY_FLOW = "오늘이 어떤 날이었는지 한두 문장 → 📅 오늘 있었던 일 → 💭 내 마음 → 💡 나누고 싶은 팁(작성자가 말한 팁이 있을 때만) → 📝 오늘의 한 줄"

TEMPLATES = {   # 모두 '결론 먼저'로 시작해 '한눈에 정리 → 솔직 한줄평'으로 끝난다 (글스타일안_V01 「솔직 단골노트」)
    "제품리뷰": "결론 한두 문장 → 받게 된 계기(짧게) → 📦 구성·첫인상 → 🧪 써 보니 → 🤔 아쉬운 점 → ✅ 한눈에 정리 → 📝 솔직 한줄평",
    "쿠팡": "결론 한두 문장 → 사용하게 된 계기(작성자가 알려 준 경우만) → 📦 구성·첫인상 → 🧪 써 보니 → 🤔 아쉬운 점 → ✅ 한눈에 정리 → 📝 솔직 한줄평",
    "체험단": "결론 한두 문장 → 📍 위치·분위기 → 🍽️ 메뉴 이야기(맛집: 메뉴별 맛) 또는 💁 받아 보니(서비스) → 🤔 아쉬운 점 → ✅ 한눈에 정리 → 📝 솔직 한줄평",
    "내돈내산": "가게·장소라면: 결론 한두 문장 → 가게 된 계기(짧게) → 📍 위치·분위기 → 🍽️ 메뉴 이야기 → 🤔 아쉬운 점 → ✅ 한눈에 정리 → 📝 솔직 한줄평\n"
              "산 물건이라면: 결론 한두 문장 → 사게 된 계기(짧게) → 📦 구성·첫인상 → 🧪 써 보니 → 🤔 아쉬운 점 → ✅ 한눈에 정리 → 📝 솔직 한줄평",
}
EMOJI = re.compile("[\U0001F300-\U0001FAFF\u2600-\u27BF\u2B50\u2B06\u2934\u2935\u3030\u303D\u3297\u3299]")
POINTS = {
    "맛집": "위치·주차·웨이팅, 메뉴 가격, 양, 구체적인 맛 표현, 좌석·분위기, 재방문 의사",
    "카페·디저트": "위치·주차, 음료·디저트 가격, 맛 표현(산미·단맛·식감), 좌석·콘센트·창가 뷰, 오래 머물기 좋은지",
    "아기랑 맛집": "아기 의자·수유실·기저귀 갈 곳, 유모차 진입(턱·경사로), 좌석(좌식·룸), 아이가 먹을 수 있는 메뉴(맵기·간), 주차, 메뉴 가격과 맛, 아이 동반 분위기",
    "아이랑 갈 곳": "추천 나이, 입장료·예약, 놀거리 구성, 아이가 좋아한 것, 수유실·화장실·유모차·주차·식당, 머문 시간·붐비는 때, 준비물",
    "육아템": "아이 개월 수와 실제 반응, 작성자가 확인한 인증 표시(있으면), 세척·소재·관리, 크기·무게, 실제 쓰는 장면, 가격 대비 만족도",
    "육아 일상": "아이 개월 수, 그날 있었던 일과 기억하고 싶은 순간, 작성자의 마음, 다른 부모와 나눌 작은 팁(작성자가 말한 것만)",
    "제품": "구성품, 크기·무게, 실제 사용 장면, 소음·전력·관리 방법, 가격 대비 만족도",
    "뷰티": "피부 타입·체형(작성자 기준), 발림성·착용감, 지속력, 색상 실물 차이, 사이즈 팁",
    "다이빙": "장소·포인트, 업체·강사·동행, 비용(입장·장비 대여·강습), 수심·시야·수온, 기억에 남는 순간, 준비물·안전 수칙(작성자가 말한 것만), 다음 목표",
    "골프": "골프장·연습장·스크린 종류, 코스·그린·페어웨이 상태, 비용(그린피·카트·캐디), 동반자·날씨, 스코어(작성자가 알려 줄 때만), 클럽하우스·식당, 다음 목표",
}


# ---------- 입력 읽기 ----------

def parse_info(text):
    """예전 방식 info.txt 의 '항목: 값' 줄. ' # 설명' 은 지우고 '#해시태그' 는 살린다."""
    info = {}
    for line in text.splitlines():
        line = re.sub(r"\s#\s.*$", "", line).strip()
        if ":" in line:
            k, v = line.split(":", 1)
            info[k.strip()] = v.strip()
    return info


def num(v):
    """'15장', '1,500자' 같은 값에서 숫자만."""
    d = re.sub(r"\D", "", v or "")
    return int(d) if d else 0


def split_list(v):
    return [x for x in re.split(r"[,\s]+", v or "") if x]


def hashtag_list(*vals):
    """'#a#b, #c' 처럼 붙여 쓴 것도 하나씩 떼어 '#a', '#b', '#c' (중복 제거)."""
    tags = []
    for t in re.split(r"[,\s#]+", " ".join(str(v or "") for v in vals)):
        if t and "#" + t not in tags:
            tags.append("#" + t)
    return tags


def josa(word, has_final="을", no_final="를"):
    """받침에 맞는 조사. 한글이 아니면 '을(를)'."""
    c = (re.sub(r"[\s)\]}.\"'”’]+$", "", word or "") or " ")[-1]  # '코스 (5만원 상당)' → '당' 기준
    if "가" <= c <= "힣":
        return has_final if (ord(c) - 0xAC00) % 28 else no_final
    return f"{has_final}({no_final})"


def taken_at(path):
    """촬영 시각 (사진 EXIF → 없으면 파일 수정 시각). 정렬용 문자열."""
    if path.suffix.lower() in PHOTO_EXT:
        try:
            exif = Image.open(path).getexif()
            dt = exif.get_ifd(0x8769).get(36867) or exif.get(306)
            if dt:
                return str(dt)
        except Exception:
            pass
    return datetime.fromtimestamp(path.stat().st_mtime).strftime("%Y:%m:%d %H:%M:%S")


def list_media(folder):
    """사진·영상을 촬영 순으로. 못 읽는 파일 이름은 따로 돌려준다."""
    media, skipped = [], []
    for p in folder.iterdir():
        ext = p.suffix.lower()
        if ext in PHOTO_EXT:
            media.append({"file": p.name, "kind": "사진"})
        elif ext in VIDEO_EXT:
            media.append({"file": p.name, "kind": "영상"})
        elif ext in {".heic", ".heif"}:
            skipped.append(p.name)
    media.sort(key=lambda m: (taken_at(folder / m["file"]), m["file"]))
    return media, skipped


def jpeg_b64(img, max_side=1024):
    """AI 에 보낼 용도로 작게 줄인 JPEG (원본 파일은 건드리지 않음). 위치정보(EXIF)는 빠진다."""
    img.draft("RGB", (max_side, max_side))  # 큰 JPEG 를 처음부터 작게 읽어 메모리 절약
    img = ImageOps.exif_transpose(img).convert("RGB")  # 폰 사진 회전 정보 반영
    img.thumbnail((max_side, max_side))
    buf = io.BytesIO()
    img.save(buf, "JPEG", quality=80)
    return base64.b64encode(buf.getvalue()).decode()


def video_frame(path, max_side=1024):
    """영상 중간쯤 한 장면. ffmpeg 가 없으면 None (영상은 그대로 글에 들어감)."""
    if not shutil.which("ffmpeg"):
        return None
    with tempfile.TemporaryDirectory() as d:
        out = Path(d) / "f.jpg"
        subprocess.run(["ffmpeg", "-loglevel", "error", "-ss", "2", "-i", str(path), "-frames:v", "1", str(out)],
                       check=False, creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
        return jpeg_b64(Image.open(out), max_side) if out.exists() else None


# ---------- 프롬프트 ----------

OUT_DRAFT = """{"see": ["1: 주인공 | 실제로 보이는 것 한 줄", "2: 주인공 | …"], "title": "제목", "best": 1, "blocks": [{"media": 1, "cap": "사진 설명", "text": "1번 사진 아래 들어갈 문단"}, {"media": null, "text": "사진 없는 문단"}], "hashtags": ["#태그"]}
- see 를 가장 먼저 쓴다: 미디어 번호마다 한 줄씩 빠짐없이, 그 사진의 주인공 이름(짧게) | 눈에 실제로 보이는 것. 글 정보에 맞춰 짐작하지 말고 보이는 대로 적는다. 장면 이미지가 없으면 "모름".
- 문단을 쓸 때마다 see 의 그 번호 줄을 다시 보고, 그 사진의 주인공 이야기를 쓴다. see 의 문장을 그대로 옮기지 말고 손님에게 들려주듯 새로 쓴다.
- best 는 가장 먹음직한 대표 메뉴(제품이면 제품 전체) 사진 번호 하나. 글에 처음 나오는 사진도 이 사진으로 한다 (네이버 목록 썸네일).
- media 는 미디어 번호. 그 사진·영상 바로 아래에 놓일 문단이면 번호, 아니면 null."""
# 고칠 때 AI 는 사진을 못 본다 → 문단 번호와 글만 받고 사진은 pair() 가 원래 글에서 가져온다 (평가 V05 P0-2: 사진 번호까지 다시 쓰게 해서 메뉴판에 계란찜 설명이 붙었음)
OUT_REVISE = """{"title": "제목", "blocks": [{"문단": 1, "cap": "사진 설명", "text": "고친 문단"}, {"문단": 2, "text": "그대로 둔 문단"}], "hashtags": ["#태그"]}
- "문단" 은 [현재 글]에 있는 그 문단의 번호를 그대로 적는다. 사진은 프로그램이 이 번호를 보고 원래 사진을 넣으니 사진 번호는 쓰지 않는다.
- 너는 사진을 볼 수 없다. 어느 사진에 어떤 설명이 붙는지는 [현재 글]이 맞으니, 한 문단의 글을 다른 번호로 옮기지 않는다.
- 글이 빈 문단(사진만 있는 자리)도 번호와 빈 글로 남긴다 ([수정 요청]이 글을 써 달라고 한 사진은 채운다). [수정 요청]에서 빼 달라고 한 것만 없앤다. 새로 더하는 문단은 "문단" 을 null 로 한다.
- 문단을 빼거나 순서를 바꿔도 번호를 새로 매기지 않는다 (2번을 빼면 1, 3, 4).
- 사진만 빼 달라고 하면 그 문단의 글은 "문단" 을 null 로 해서 남긴다. 사진 설명을 없애 달라고 하면 "cap" 을 "" 로 적는다.
- [수정 요청]이 두 사진이 서로 바뀌었다고 할 때만 두 문단의 cap·text 를 맞바꾼다."""


# 첫 초안 바로 뒤 자동 고치기에는 사진을 함께 보낸다 → 짝이 맞는지 눈으로 다시 본다
OUT_LOOK = OUT_REVISE.replace("- 너는 사진을 볼 수 없다. 어느 사진에 어떤 설명이 붙는지는 [현재 글]이 맞으니, 한 문단의 글을 다른 번호로 옮기지 않는다.",
    "- 사진을 번호 순으로 뒤에 붙였다. 문단마다 그 \"사진\" 번호의 사진을 직접 보고 cap·text 가 그 사진 이야기인지 확인한다. 다르면 문단 번호는 그대로 두고 그 자리에서 글을 사진에 맞게 고친다.")


def rules(info, out=OUT_DRAFT):
    """초안·수정 둘 다 지키는 글쓰기 규칙."""
    return f"""[규칙]
{signature(info)}
- 문단은 2~4줄로 짧게.
- 모든 사진·영상을 한 번씩 쓴다. 사진마다 그 사진 바로 아래 문단(media 번호)을 하나씩 두고 4~6문장으로 쓴다: 그 사진에 보이는 것 2~3문장 + 그 사진과 이어지는 작성자의 사실·느낌.
  사진 문단에는 그 사진의 주인공 이야기만 쓴다. 다른 사진에 찍힌 것이나 그 사진과 상관없는 사실은 한 문장도 넣지 않는다 (예: 충전기 사진에 소음, 영수증 사진에 좌석 간격, 의자 사진에 주차 → 넣지 않음).
  어울리는 사진이 없는 사실·답은 버리지 말고 알맞은 소제목을 단 사진 없는 문단(media null)으로 따로 쓴다.
  보이는 것은 하나하나 이름을 들어 구체적으로 (음식: 재료·토핑·국물이나 소스 색·면·그릇·곁들임 / 자리: 좌석 모양·칸막이·테이블 위 물건·벨 / 안내판·메뉴판: 읽을 수 있는 글자 내용). 사진만 두고 문단을 비우지 않는다.
  사진이 8장보다 적으면 사진 문단을 특히 자세히 쓴다 (사진이 적어도 글이 짧아지지 않게).
  사진이 12장보다 많으면 대표 사진 5~6장 문단만 4~6문장으로 자세히 쓰고, 나머지는 사진마다 1~2문장으로 짧게 쓴다 (같은 사실을 되풀이하지 않게).
- 사진에 보이는 것과 사진 속 안내문·메뉴판 글자는 사실로 써도 된다 (외국어는 아는 만큼 우리말로 옮긴다). 사진 묘사는 보이는 모습(색·모양·양·놓인 자리)으로만 쓴다.
- 맛·식감·느낌·경험은 작성자 말만 쓴다. 작성자가 말하지 않은 맛 평가("부드럽다", "느끼함이 없다", "속이 풀린다", "입맛에 맞다", "○○ 성지")와 가게 규칙·추가 요금은 만들지 않는다.
- 작성자의 느낀 점을 중심으로 쓴다. 작성자가 겪지 않은 경험을 지어내지 않는다.
- 느낀 점에 '질문: 답' 줄(예: "주문한 메뉴와 가격: ○○ ○○원")이 있으면 작성자가 직접 답한 사실이다. 답 하나하나를 빠짐없이 알맞은 문단(맞는 사진이 없으면 사진 없는 문단)에 살려 자세히 쓴다.
- 사진·정보로 알 수 없는 것(거리, 주차 요금, 웨이팅, 영업시간, 좌석 수, 재료 등)은 아예 꺼내지 않는다.
  "정확한 ~는 모르지만", "~는 확인이 필요하지만" 같은 문장도 쓰지 않는다.
- "[확인 필요]"는 독자에게 꼭 필요한데(예: 메뉴 가격) 정보에 없는 것에만, 글 전체에서 최대 2번만 쓴다.
{lack_rule(info)}{pay_rule(info)}{style_rule(info)}
- 치료·개선·예방·안전·무독성·저자극·효과 보장 같은 단정 표현, "최고·1위·유일·최저가" 같은 최상급 표현을 쓰지 않는다.
  효과는 "제 경우엔 ~느껴졌어요"처럼 작성자 개인 느낌으로만 쓴다.
- 피부 반응·아이 반응은 "제 경우", "저희 아이는"으로만 쓰고, 다른 사람·모든 아이에게 맞는다거나 안전하다고 일반화하지 않는다.
- 판매가·할인 여부는 쓰지 않는다. 작성자가 알려 준 가격만 "{when(info)}"을 붙여 쓴다.
- "미쳤다·역대급·인생○○" 같은 과한 감탄, "~해 보았습니다!" 같은 광고 말투, 숫자 점수(별점·10점 만점)를 쓰지 않는다.
- 다음 키워드를 제목과 본문에 자연스럽게 넣는다: {info.get("필수키워드") or "(없음)"}. 키워드를 넣으려고 따로 문장을 만들지 않고("○○ 맛집을 찾는다면" 같은 문장 금지) 원래 쓸 문장 안에 넣는다.{extra_rules(info)}
- 목표 길이는 공백 제외 {info.get("최소글자수") or SHORT}자. 사진마다 보이는 것을 자세히 쓰고 작성자의 답을 하나하나 풀어 쓰면 닿는다. 모르는 내용(지어낸 경험·맛)으로 길이를 채우지는 않는다.

[출력] 아래 모양의 JSON 하나만 출력한다.
{out}
- cap 은 사진 바로 아래 붙는 설명 한 줄(15자 이내, 이모지 없이). 그 사진에 보이는 것만 쓴다 (예: "○○ 정식 한 상", "○○ 좌석"). 문단이 붙은 사진에만 쓰고, 나머지는 뺀다.
- hashtags 는 10개 이내. 지역+맛집(또는 제품 종류) → 상호·제품명 → 메뉴·특징 → 상황 순서. 글에 나온 지역·가게·메뉴·상황만 쓴다 (글과 상관없는 다른 음식·방송·유행어 태그 금지).
- 광고 표시 문구, 쿠팡 고지 문구, 구매 링크, 주소·지도 줄은 프로그램이 따로 넣으니 쓰지 마라."""


def signature(info):
    """작성자의 고정 글 스타일 「솔직 단골노트」 (글스타일안_V01.md 팀 회의 결과). 블로그용."""
    a = area(info)
    if diary_of(info):
        return diary()
    food = a in FOOD
    visit = food or a in PLACES or info.get("유형") == "체험단" or bool(place_of(info))   # 가게·서비스에 간 글
    mid = "🍽️ 메뉴 이야기" if food else "💁 받아 보니" if visit else "📦 구성·첫인상 / 🧪 써 보니"
    heads = " / ".join(HEADS[a] + TAIL) if a in HEADS else f"{'📍 위치·분위기 / ' if visit else ''}{mid} / 🤔 아쉬운 점 / ✅ 한눈에 정리 / 📝 솔직 한줄평"
    n = len(HEADS.get(a, [])) + 3 if a in HEADS else 5
    feel = SENSE.get(a) or ("작성자가 말한 맛·식감을 살린 표현 (작성자가 말하지 않은 맛·냄새·식감은 쓰지 않는다)" if food else "작성자가 말한 느낌을 살린 표현")
    title = TITLES.get(a) or ("지역 + 서비스 종류 + 상호 + 솔직후기" if visit else "제품명 + 핵심 특징 + 솔직후기")
    if info.get("유형") == "쿠팡":   # 쿠팡 글은 검색하는 사람이 '써 본 기간·누구에게'를 본다 (W-05)
        title = "제품명 + (사용 기간: 작성자가 알려 줄 때만, 예 '3개월 사용') + 추천 대상(알 때만) + 솔직후기"
    title = title.replace("솔직후기", ending(info, visit))
    return f"""[글 스타일] 단골 친구가 결론부터 알려 주는 솔직한 노트 (이 스타일 설명·이름은 글에 쓰지 않는다)
- 제목: {title}. 30자 이내, 같은 낱말을 두 번 쓰지 않는다 (예: "○○ … ○○점" 처럼 동네 이름이 겹치면 하나만). 제목에는 이모지·특수문자를 넣지 않는다.
- 첫 문단(표시 문구 바로 다음)은 결론 한두 문장: 어땠는지 + 누구에게 맞는지. 첫 문장은 {opener(info)}. 표현은 이 글의 내용으로 새로 쓴다 ("결론부터 말하면", "한마디로" 같은 정해진 첫마디로 시작하지 않는다).
- 내용이 바뀌는 문단의 첫 줄에 소제목 한 줄을 단다. 소제목은 이 {n}가지 순서와 앞 이모지를 그대로 쓴다: {heads}
  📍·🍽️ 처럼 내용을 소개하는 소제목은 이모지 뒤 이름 대신, 그 문단의 핵심 사실을 손님이 검색할 말로 쓴다 (20자 이내, 작성자가 말한 사실만).
  모양) "📍 위치·분위기" → "📍 ○○역 도보 ○분 · ○○석", "🍽️ 메뉴 이야기" → "🍽️ ○○ 가격·양" (○○ 자리에는 이 글의 사실만). 쓸 사실이 없으면 원래 이름 그대로.
  '🤔 아쉬운 점', '✅ 한눈에 정리', '📝 솔직 한줄평' 은 이름을 바꾸지 않는다. 알 수 없는 내용의 소제목은 만들지 않는다.
  '🤔 아쉬운 점'·'✅ 한눈에 정리'·'📝 솔직 한줄평'은 사진 없는 문단(media null)으로 따로 쓴다 (사진 문단에는 이 소제목을 달지 않는다). 사진 문단에는 나머지 소제목 중 그 문단 내용과 맞는 것만, 내용이 바뀌는 첫 문단에 단다 (위 순서대로, 같은 내용이 이어지는 사진 문단은 소제목 없이).
  소제목은 화면에서 그 문단의 사진 바로 위에 보인다. 그 사진과 맞는 소제목만 단다 (메뉴판·음식 사진에 위치·주차 소제목을 달지 않는다). 맞는 사진이 없으면 그 이야기와 소제목은 사진 없는 문단에 쓴다.
- 이모지는 소제목 맨 앞과 '✅ 한눈에 정리'의 ✔ 줄에만 쓴다. 본문 문장에는 이모지를 넣지 않는다.
- 친근한 존댓말("~했어요", "~더라고요"). {feel}을 글 전체에서 2~3번, 사진·느낀 점에 근거가 있을 때만 쓴다.
- 글에 처음 나오는 사진(결론 문단에 붙는 사진)은 가장 먹음직한 대표 메뉴(제품이면 제품 전체) 사진으로 고른다. 네이버 목록에 썸네일로 보인다. 외관·간판·메뉴판 사진은 그 내용 문단에 둔다.
- '✅ 한눈에 정리' 문단은 줄마다 ✔ 로 시작: "✔ 좋았던 점: …" "✔ 아쉬운 점: …" "✔ 이런 분께: …" (작성자가 알려 준 것만 더한다: "✔ 메뉴·가격: …" "✔ 주차·웨이팅: …" "✔ 재방문: …"). '✔ 재방문' 줄은 작성자가 재방문·또 가겠다는 말을 했을 때만 쓰고, 말하지 않았으면 줄을 뺀다.
- 한 문장 안에서 같은 말을 되풀이하지 않는다 (예: "아쉬운 점은 ○○만 나와서 아쉬웠어요" → "아쉬운 점은 ○○뿐이라는 거였어요").
- 같은 숫자 사실(가격·개월 수·걸린 시간 등)은 첫 결론 문단, 그 이야기가 나오는 사진 문단, '✅ 한눈에 정리' 세 곳까지만 쓴다. 다른 문단에서는 숫자 없이 "이 가격에"처럼 받는다.
- 마지막 문단은 "📝 솔직 한줄평" 소제목 + 한 문장으로 끝낸다.
- 재방문 의사·추천 강도는 작성자가 말한 만큼만 쓴다. 작성자가 알려 주지 않은 요령·팁(주문 요령, 간 조절 부탁, 추천 메뉴 등)을 지어내지 않는다."""


def seed(info):
    """같은 글은 다시 만들어도 같은 값 (가게·제품 이름으로 정함)."""
    return sum(map(ord, (info.get("대상") or "").strip()))


def ending(info, visit):
    """제목 끝말. 모든 글이 '솔직후기'로 끝나면 목록이 틀로 찍은 듯 보여 글마다 돌려 쓴다 (토론 T3, W-04)."""
    ends = ["솔직후기", "방문 후기", "다녀온 후기"] if visit else ["솔직후기", "사용 후기", "써 본 후기"]
    if self_paid(info):
        ends.append("내돈내산 후기")
    return ends[seed(info) % len(ends)]


def short_title(t):
    """30자가 넘는 제목은 끝맺음만 짧게 ('방문 후기'·'다녀온 후기' → '후기'). 앞의 검색어는 건드리지 않는다 (실측 2026-12-19)."""
    for e in ("다녀온 후기", "방문 후기", "써 본 후기", "사용 후기", "내돈내산 후기"):
        if len(t) > 30 and t.endswith(e):
            return t[:-len(e)] + "후기"
    return t


OPENERS = ("그곳(그 물건)이 어땠는지 한마디로 시작한다", "누구에게 맞는지부터 말하며 시작한다", "가장 좋았던 한 가지를 콕 집어 시작한다")


def opener(info):
    return OPENERS[seed(info) // 3 % len(OPENERS)]


def diary():
    """육아 일상 카테고리: 리뷰가 아니라 아이와의 하루 기록."""
    return """[글 스타일] 아이와의 하루를 솔직하게 남기는 육아 일기 (이 스타일 설명·이름은 글에 쓰지 않는다)
- 제목: 아이 개월 수(알 때만) + 그날의 순간 + 육아 일기. 제목에는 이모지·특수문자를 넣지 않는다. 예) "○○개월 아기 ○○한 날 육아 일기" (모양만 참고)
- 첫 문단은 오늘이 어떤 날이었는지 한두 문장.
- 내용이 바뀌는 문단의 첫 줄에 소제목 한 줄을 단다. 소제목은 이 네 가지만, 이모지까지 그대로 쓴다: 📅 오늘 있었던 일 / 💭 내 마음 / 💡 나누고 싶은 팁 / 📝 오늘의 한 줄
  '💡 나누고 싶은 팁'은 작성자가 팁을 말했을 때만 쓴다.
- 이모지는 소제목 맨 앞에만 쓴다. 본문 문장에는 이모지를 넣지 않는다.
- 친근한 존댓말("~했어요", "~더라고요"). 작성자가 말한 순간·감정만 쓰고, 아이의 말·행동·성장 단계를 지어내지 않는다.
- 아이 이름·얼굴·다니는 어린이집처럼 아이를 알아볼 수 있는 정보는 쓰지 않는다 (작성자가 이름을 적어도 '우리 아이'로 쓴다).
- 마지막 문단은 "📝 오늘의 한 줄" 소제목 + 한 문장으로 끝낸다."""


def flow(info):
    """글 순서. 분야별 소제목이 있으면 그 순서로 (쿠팡은 제품 순서 그대로)."""
    kind, a = info.get("유형", "제품리뷰"), area(info)
    if kind != "쿠팡" and a == "육아 일상":
        return DIARY_FLOW
    if kind != "쿠팡" and a in HEADS:
        why = "사게 된 계기" if a == "육아템" else "가게 된 계기"
        return f"결론 한두 문장 → {why}(짧게, 알 때만) → " + " → ".join(HEADS[a] + TAIL)
    t = TEMPLATES.get(kind, TEMPLATES["제품리뷰"])
    if kind == "쿠팡" and (n := (info.get("사용기간") or "").strip()):   # 'N개월 써 보니' 업데이트 글 (W-05)
        t = t.replace("🧪 써 보니", f"⏳ {n} 써 보니")
    return t


def given(info):
    """'제공받은 것' 칸. 가이드 자동 채움이 넣은 '없음' 같은 값은 빈 값으로."""
    got = (info.get("제공받은것") or "").strip()
    return "" if re.fullmatch(r"\(?(없음|해당\s*없음|미정|-)\)?", got) else got


def self_paid(info):
    """내 돈으로 가거나 산 글 (받은 것이 하나도 없음)."""
    return info.get("유형") == "내돈내산" and not given(info)


def style_rule(info):
    """작성자가 지난 글들에서 자주 요청한 방향 (앱이 기억해 보냄). 처음부터 반영해 고치기 횟수를 줄인다."""
    s = (info.get("말투") or "").strip()
    mine = (info.get("내글말투") or "").strip()[:600] if not reels(info) else ""   # 내 예전 블로그 글에서 뽑은 문장 말투 (블로그만)
    return ((f"\n- 작성자가 지난 글에서 요청했던 방향(처음부터 반영한다. [글 스타일]보다 우선하고, 사실·표시 규칙보다는 뒤): {s}"
             if s else "")
            + (f"\n- 작성자의 평소 말투(예전 글에서 뽑음): {mine}"
               "\n  어미는 이 말투로, 예전 글의 철자 그대로 쓴다 (예: '~더라구요'를 '~더라고요'로 고치지 않는다). 같은 어미를 글 전체에서 4번 넘게 쓰지 않고 섞어 쓴다. 말버릇(ㅎㅎ·~·!! 등)은 글 전체에서 2~3번 꼭, 문장 끝에만 쓴다. 아쉬운 점·'✅ 한눈에 정리'·'📝 솔직 한줄평'에는 웃음(ㅎㅎ·ㅋㅋ)을 넣지 않는다. 독자를 부르는 말은 첫 문단이나 마지막 사진 문단에서 한 번만 쓴다."
               "\n  말투는 표현만 바꾼다. 문단 수·사진마다 4~6문장·목표 길이·소제목 순서는 [글 스타일]대로 지키고, 작성자가 말하지 않은 맛·느낌·사람·예전 글 내용은 더하지 않는다."
               if mine else ""))


def lack_rule(info):
    """리뷰는 아쉬운 점을 꼭 넣는다. 육아 일기는 리뷰가 아니라 넣지 않는다."""
    return "" if diary_of(info) else '- 아쉬운 점 문단을 꼭 넣는다. 느낀 점에 아쉬운 점이 있으면 그것을 쓰고, 없을 때만 "[확인 필요: 아쉬운 점]"이라고 쓴다.\n'


def diary_of(info):
    return area(info) == "육아 일상" and info.get("유형") != "쿠팡"


def pay_rule(info):
    if diary_of(info) and self_paid(info):
        return "- 리뷰가 아니라 일기다. '내돈내산' 같은 구매·방문 표현은 쓰지 않는다."
    if self_paid(info):
        return ("- 작성자가 자기 돈으로 방문·구매한 후기다. 자연스러우면 '내돈내산'이라고 밝혀도 된다.\n"
                "  광고처럼 과하게 칭찬하지 말고, 좋았던 점과 아쉬운 점을 솔직하게 쓴다.")
    return '- "내돈내산", "직접 구매", "광고 아님", "협찬 아님"처럼 대가를 부정하는 말은 쓰지 않는다.'


def extra_rules(info):
    """가이드에서 읽은 추가 조건 (있을 때만 한 줄씩)."""
    out = []
    if split_list(info.get("제목키워드")):
        out.append(f"- 제목에는 다음 키워드를 꼭 넣는다: {info['제목키워드']}")
    n = num(info.get("키워드횟수"))
    if n and split_list(info.get("필수키워드")):
        out.append(f"- 필수 키워드는 본문에 각각 {n}번 이상, 8번 이하로 넣는다. 억지로 반복한 티가 나지 않게 문장마다 자연스럽게.")
    if (info.get("금지사항") or "").strip():
        out.append(f"- 가이드 금지 사항(반드시 지킨다): {info['금지사항'].strip()}")
    return "".join("\n" + x for x in out)


def yes(v):
    """가이드의 '필수 여부' 칸: 비어 있거나 아니오·없음이면 False."""
    v = (v or "").strip()
    return bool(v) and not re.match(r"(아니|없|해당\s*없|-|x$|X$)", v)


def reels(info):
    """이 글을 인스타 릴스로 만드는지 (글 정보의 '채널')."""
    return info.get("채널") == "인스타"


CARD_SEC = 2.8   # 끝 정보 카드 길이: 웹 app.js·안드로이드 Rules.kt·아이폰 Rules.swift 와 같게


def reels_rules(info):
    """릴스 초안·수정 둘 다 지키는 규칙. 사실 규칙은 블로그와 같다."""
    rule = (info.get("금지사항") or "").strip()
    return f"""[릴스 구성]
- 사진은 장면 1개 = 사진 1장, 모든 사진을 한 번씩. 보기 좋은 순서로 쓴다 (촬영 순서와 달라도 된다).
- 영상은 장면 모음(칸마다 노란 숫자 = 시각 초)을 보고 잘 나온 구간만 잘라 쓴다. 장면마다 "start"(그 영상의 몇 초부터)를 꼭 적는다.
  한 영상에서 겹치지 않는 구간을 최대 4컷까지 써도 된다 (구간 사이 0.5초 이상). 흔들리거나 하얗게 날아가거나 어둡거나 아무것도 없는 구간, 영상 맨 앞 0.3초·맨 끝 0.5초는 쓰지 않는다.
  '저화질' 영상은 멀리 찍힌 장면·실루엣에만 쓰고 첫 장면(훅)에는 쓰지 않는다. 컷 전환 효과는 없으니 움직이는 방향이 이어지게 순서를 짠다.
- 모든 장면에 "x": 그 장면 주인공(사람·동물·음식)의 가로 위치 0~1 을 적는다 (왼쪽 끝 0, 가운데 0.5, 오른쪽 끝 1. 영상은 그 구간 칸들 기준, 사진은 사진 전체 기준). 가로 사진·영상을 세로로 자를 때 그 자리를 가운데에 둔다.
- 스타일: 단골 친구가 결론부터 알려 주는 솔직한 릴스 (이 설명은 자막·캡션에 쓰지 않는다). 아래 예시 문구는 모양만 참고하고 그대로 베끼지 않는다.
- 첫 장면(1~2초)은 훅: 눈길 끄는 장면 + 아래 셋 중 하나의 자막. 인사·자기소개·가게 외관으로 시작하지 않는다.
  영상이 있으면 꼭 영상으로 연다. 먼저 open 에 '넘기던 손을 멈추게 할 영상 구간'을 센 순서로 1~3개 고르고, 첫 장면 = open 첫째(1.2~1.8초), 셋째 장면 안에 open 둘째를 놓는다. 센 영상을 뒤에 아껴 두지 않는다.
  open 고르는 기준: ① 첫 1초 안에 눈에 띄는 움직임·변화 (지글지글·김·치즈 늘어남·붓기·자르기·입수·달려옴·놀란 표정) ② 주인공(음식·제품·사람)이 크게 보임 ③ 준비·걷기·입장·풍경보다 결과·절정의 순간 ④ 또렷함.
  start 는 그 일이 시작되기 전이 아니라 이미 일어나고 있는 초로 적는다. 완벽하지 않아도 멈춘 사진보다 낫다.
  영상이 모두 '저화질'이거나, 흔들림·어두움으로 무엇인지 알아볼 수 없는 구간뿐일 때만 open 을 [] 로 하고 best 사진으로 연다.
  사진은 첫 장면에 몰지 말고 영상 컷 사이에 끼운다 (메뉴판·가격·전체 모습 같은 정보 장면). 마지막 장면은 잔잔한 영상 구간이 있으면 그것.
  음식·제품이 주인공인 글에서 영상으로 열었으면 둘째 장면은 best 사진으로 (3초 안에 대표 메뉴가 보이게).
  질문형("이 ○○ 진짜일까?") / 결론형("○○에서 ○○ 정착") / 숫자형("○○원에 이 양?" — 숫자는 작성자가 알려 준 것만)
  hooks 에 세 유형 후보를 하나씩(각 15자 이내) 쓰고, 그중 가장 센 것을 첫 장면 자막으로 쓴다 (작성자가 화면에서 바꿔 고를 수 있다).
  첫 장면에는 훅 하나만 크게 들어간다 (커버 문구는 첫 장면에 따로 그리지 않는다).
- 흐름: 훅 → 어디·무엇인지 → 핵심 장면들 → (작성자가 아쉬운 점을 말했을 때만) 아쉬운 점 한 가지 → 마지막 장면 = 마무리 한마디.
  작성자가 아쉬운 점을 말하지 않았으면 아쉬운 점 장면·캡션 줄을 만들지 않는다 (작성자 말에 없는 단점·사정을 짐작해서 지어내지 않는다).
- outro: 마무리 한마디 14자 이내. 작성자의 느낀 점에 있는 말로만 (작성자가 말하지 않은 재방문 의사·추천·감탄은 쓰지 않는다). 마지막 장면 자막으로 크게 들어간다.
  릴스 편집 전문가처럼 쓴다: 작성자 문장을 그대로 옮기지 말고, 영상 전체를 한 줄로 정리하는 여운 있는 말로 다듬는다.
  ① 첫 장면 훅에 답하듯 끝낸다 (질문 훅이면 그 답, 결론 훅이면 그 이유) ② 작성자 말 중 가장 구체적인 사실 하나(누가·무엇이·어땠는지)를 담는다
  ③ '~했던 ○○'·'○○, 이 맛'처럼 명사로 끝내거나 짧게 끊어 말끝을 남긴다 ④ 앞 장면 자막에 나온 말을 되풀이하지 않는다 ⑤ 상투어(최고·강추·꼭 가세요·인생○○·여기 어때요)·이모지·팔로우/저장 권유는 쓰지 않는다 (권유는 끝 카드가 한다).
  예) 작성자 '국물이 진해서 해장이 됐어요' + 훅 '이 국물 실화?' → '해장까지 끝낸 진한 국물' (모양만 참고, 그대로 쓰지 않는다)
  마지막 장면은 여운 있는 장면(영상이면 2.5~3.5초의 잔잔한 구간 — 조금 느리게 재생된다).
- 장면 길이 sec: 사진 2~3초(사진이 8장보다 적으면 3~3.5초). 영상 컷은 훅 1.2~1.8초, 중간 1.5~2.5초, 마무리 2.5~3.5초. 같은 길이를 세 장면 넘게 잇지 말고 짧은 장면과 긴 장면을 섞는다 (리듬).
  릴스는 기본 20초 이상 (사용자 기준). 영상 길이 합이 20초 이상이면 전체 20~28초·컷 9~13개로 좋은 구간을 빠짐없이 쓴다. 영상이 적으면 한 영상의 서로 다른 구간을 여러 컷으로 나눠 20초를 채운다. 사진만이면 전체 20~30초 (첫 장면 훅만 1.5~2초로 짧게).
  사진·영상이 많으면(합쳐서 8개 이상, 또는 영상 길이 합 40초 이상) 20초 안에서 끊지 말고 좋은 장면을 더 넣어 최대 40초·컷 16개까지 쓴다 (40초는 넘기지 않는다).
  같은 미디어(사진·영상 구간)를 장면 두 번에 쓰지 않는다 — 장면마다 다른 사진이나 영상의 다른 구간. 자막도 장면마다 다른 말로 (같은 말·같은 정보를 두 번 쓰지 않는다).
- 자막 text: 장면마다 한 줄, 15자 이내. 화면에 크게 들어갈 짧은 말. 이모지는 자막 전체에서 2개까지. 그 장면 사진에 보이는 것과 맞는 말만.
- 둘째 장면 자막에는 가게(제품) 이름이나 동네를 넣는다 (보는 사람이 '어디야?'를 가장 먼저 궁금해한다). 커버(title)에 있는 말을 되풀이하지 말고 커버에 없는 정보(지점·메뉴·숫자)를 붙인다. '솔직 후기' 같은 말은 커버에만.
- 자막은 감탄보다 정보: 메뉴 이름·맵기·양처럼 화면과 작성자 말에 있는 구체적인 것을 쓴다.
- title: 커버(썸네일) 문구, 12자 이내, 이모지 없이. 첫 장면 자막과 같은 말을 되풀이하지 않는다 (커버 = 가게·메뉴 이름, 첫 자막 = 훅).
- best: 가장 먹음직한 대표 메뉴(제품이면 제품 전체) 사진 번호 하나. 외관·입구·간판·메뉴판·자리 사진은 고르지 않는다. 썸네일(커버)이 된다. 첫 장면은 위 '영상 우선'을 따른다.
- 메뉴판·영수증·안내문처럼 글씨를 끝까지 읽어야 하는 사진 장면에는 "whole": true 를 붙인다 (화면이 잘리지 않게 훑어 보여 준다).
- pin: 둘째 장면에 붙는 위치 칩. 동네·역 이름 12자 이내 (모양: "○○역 근처", "○○동"). 가게 이름은 넣지 않는다 (자막에 이미 있다). 둘째 장면 자막에 같은 말이 있으면 "". 주소·가게 소개·작성자 말에 있는 것만, 모르면 "".
- card: 영상 마지막 {CARD_SEC:g}초 '저장해 두세요' 정보 카드 (저장·보내기 권유는 서버가 넣는다). [이름, 값] 줄 0~4개. 이름 4자 이내(메뉴·가격·맵기·웨이팅·주차·자리·위치·꿀팁·용량·장점 등 그 글에 맞게), 값 14자 이내. 자막에서 이미 말한 것(같은 숫자·같은 낱말)은 카드에 다시 쓰지 말고, 자막에 없는 정보만 (자막을 그대로 되풀이하면 촌스러워요).
  작성자의 느낀 점·질문 답·가게 소개·주소에 있는 사실만 쓴다 (가격·웨이팅·주차는 작성자가 말한 것만). 값에 '추천·강추' 같은 평가를 붙이지 않는다. 아는 것만 0~4줄 (모르면 []).
  작성자가 '누구에게 추천할지' 질문에 답했으면 맨 앞에 ["이런 분께", 그 답의 대상을 줄인 말] 한 줄 (예: 답 '데이트로 또 갈래요' → "데이트할 때"). 답에 없는 대상은 쓰지 않는다.

[캡션]
- 첫 줄은 핵심 한 줄(30자 이내). '더 보기' 전에 보이는 부분이다. 영상은 감각, 캡션은 정보.
- 이어서 정보 목록을 줄마다 이모지 하나로 시작해 한 줄 한 문장(40자 이내)으로 쓴다 (아는 것만, 없는 줄은 뺀다):
  "🍽️ 메뉴: …" "💰 가격: …(작성자가 알려 준 가격만)" "👍 좋았던 점: …" "🤔 아쉬운 점: …" "✔ 꿀팁: …(작성자·가이드가 알려 준 사실만. 없으면 이 줄을 뺀다)"
- 그다음 "📝 솔직 한줄평: …" 한 줄, 마지막 줄은 저장하거나 같이 갈 사람에게 보내 두라는 한 문장 하나만 (예: "○○ 갈 때 꺼내 보게 저장해 두세요" / "같이 갈 사람에게 보내 두세요"). 친구 태그·댓글 요청은 넣지 않는다.
- 다음 키워드를 캡션에 자연스럽게 1번 이상 넣는다 (인스타 검색은 캡션 글자를 본다): {info.get("필수키워드") or "(없음)"}
- 친근한 존댓말. 이모지는 줄마다 최대 1개, 줄 맨 앞에. "미쳤다·역대급" 같은 과한 감탄과 숫자 점수는 쓰지 않는다.

[사실 규칙]
- 작성자의 느낀 점과 사진에 보이는 것, 가게·제품 소개에 적힌 것만 쓴다. 겪지 않은 경험을 지어내지 않는다.
- 느낀 점의 '질문: 답' 줄은 작성자가 직접 답한 사실이다. 자막·캡션 정보 목록에 우선 쓴다.
- 사진·정보로 알 수 없는 것(거리, 주차, 웨이팅, 영업시간, 재료 등)은 꺼내지 않는다. "[확인 필요]"는 꼭 필요할 때 최대 1번.
- 가게·제품 소개에서 강조해 달라는 점은 장면 자막이나 캡션에 넣는다.
{pay_rule(info)}{style_rule(info)}
- 치료·개선·효과 보장 같은 단정 표현, "최고·1위·유일·최저가" 같은 최상급 표현을 쓰지 않는다. 판매가·할인 여부는 쓰지 않는다.{f"{chr(10)}- 가이드 금지 사항(반드시 지킨다): {rule}" if rule else ""}

[출력] 아래 모양의 JSON 하나만 출력한다.
{{"see": ["1: 사진 1에 보이는 것 한 줄", "2: 0~4초 …, 6~11초 …"], "title": "커버 문구", "hooks": ["질문형 훅", "결론형 훅", "숫자형 훅"], "best": 1, "open": [{{"media": 2, "start": 6.5, "sec": 1.5, "x": 0.45, "why": "물에 뛰어드는 순간"}}], "blocks": [{{"media": 2, "start": 6.5, "sec": 1.5, "x": 0.45, "text": "훅 자막"}}, {{"media": 1, "sec": 2, "x": 0.5, "text": "자막"}}, {{"media": 3, "sec": 3, "text": "메뉴판 자막", "whole": true}}], "outro": "마무리 한마디", "pin": "위치 칩", "card": [["메뉴", "값"]], "caption": "캡션", "hashtags": ["#태그"]}}
- see 를 먼저 쓴다: 미디어마다 번호와 화면에 실제로 보이는 것을 한 줄씩 (예: "3: 가게 입구와 간판"). 영상은 구간마다 (예: "2: 0~4초 입수, 6~11초 산호 위 유영, 18~20초 수면 실루엣"). 장면 자막·best·whole 은 이 see 와 맞게 고른다 (입구 사진에 좌석 이야기를 붙이는 식으로 섞지 않는다).
- 첫 장면을 바꿔 달라는 요청이 있으면 그대로 따른다.
- blocks 는 장면 순서. media 는 미디어 번호(모든 장면에 꼭 있음). 영상 장면은 start 도 꼭 있음.
- hashtags 는 3~5개 (인스타는 5개까지만 허용). 지역+맛집 → 상호 → 메뉴 → 상황 순서.
- 광고 표시 문구, 쿠팡 고지, 구매 링크, 위치, 계정 태그는 프로그램이 따로 넣으니 쓰지 마라."""


def media_line(i, m):
    """미디어 목록 한 줄. 영상은 길이(초)와 저화질 여부를 붙인다 (구간을 고를 때 끝을 넘지 않게)."""
    return f"{i}. {m['kind']}" + (f" {m['dur']:g}초" if m.get("dur") else "") + (" (저화질)" if m.get("lo") else "") + (" (열리지 않음, 장면으로 쓰지 않는다)" if m.get("blind") else "")


def used_for(info):
    """쿠팡 글의 써 본 기간: 검색하는 사람이 가장 먼저 보는 사실이라 제목·본문에 꼭 (평가 V02 1단계)."""
    n = (info.get("사용기간") or "").strip()
    return f"\n써 본 기간: {n} (제목과 ✅ 한눈에 정리에 넣는다)" if info.get("유형") == "쿠팡" and n else ""


def build_reels_prompt(info, media):
    lines = [media_line(i, m) for i, m in enumerate(media, 1)]
    return f"""너는 인스타그램 릴스(세로 숏폼 영상)를 기획하는 작가다. 아래 정보와 사진·영상을 보고 장면 구성·자막·커버 문구·캡션을 써라.

[글 정보]
유형: {info.get("유형", "제품리뷰")}
분야: {info.get("분야") or "(미지정)"}
대상: {info.get("대상", "(미지정)")}
제공받은 것: {info.get("제공받은것") or "(없음)"}{used_for(info)}
가게·제품 소개 (가이드에 적힌 사실, 써도 됨): {info.get("소개") or "(없음)"}
작성자의 느낀 점·알고 있는 사실: {info.get("한줄평") or "(없음)"}

{reels_rules(info)}

[미디어 목록] (촬영 순서, 뒤에 번호 순으로 첨부)
""" + "\n".join(lines)


def build_prompt(info, media):
    if reels(info):
        return build_reels_prompt(info, media)
    kind = info.get("유형", "제품리뷰")
    field = area(info)
    lines = [f"{i}. {m['kind']}" for i, m in enumerate(media, 1)]
    return f"""너는 네이버 블로그 리뷰 글을 대신 써 주는 작가다. 아래 정보와 사진을 보고 블로그 글 초안을 써라.

[글 정보]
유형: {kind}
분야: {field or "(미지정)"}
대상: {info.get("대상", "(미지정)")}
제공받은 것: {info.get("제공받은것") or "(없음)"}
주소: {info.get("지도") or "(없음)"}{used_for(info)}
가게·제품 소개 (가이드에 적힌 사실, 써도 됨): {info.get("소개") or "(없음)"}
작성자의 느낀 점·알고 있는 사실: {info.get("한줄평") or "(없음)"}

[글 순서]
{flow(info)}

[이 분야에서 다룰 것 — 사진·정보로 알 수 있는 것만]
{POINTS.get(field, "독자가 구매·방문 전에 궁금해할 것")}

{rules(info)}
- 모든 사진·영상을 한 번씩 쓴다.
- 가게·제품 소개에서 강조해 달라는 점은 본문에 자연스럽게 넣는다. 사진·느낀 점과 어긋나면 그 문장 끝에 [확인 필요]를 붙인다.
- 주인공이 같은 사진(같은 음식·같은 자리를 여러 번 찍은 것)만 2~3장 연달아 놓고, 앞 사진들은 text 를 빈 문자열로, 묶음 마지막 사진에 문단을 단다.
  주인공이 다른 사진은 묶지 않는다 (빵·샐러드·파스타는 따로따로). 사진마다 바로 아래에 그 사진 문단이 있어야 한다.

[미디어 목록] (촬영 순서, 뒤에 번호 순으로 첨부)
""" + "\n".join(lines)


def build_reels_revise_prompt(info, draft, request):
    current = {
        "title": draft["title"],
        "blocks": [{"장면": i, "media": b["media"], **{k: b[k] for k in ("start", "x") if k in b}, "sec": b.get("sec", 2), "text": b["text"]} for i, b in enumerate(draft["blocks"], 1)],
        "outro": draft.get("outro", ""),
        "pin": draft.get("pin", ""),
        "card": draft.get("card", []),
        "caption": draft.get("caption", ""),
        "hashtags": draft["hashtags"],
    }
    media = "\n".join(media_line(i, m) for i, m in enumerate(draft["media"], 1))
    return f"""너는 인스타그램 릴스 편집자다. 아래 [현재 릴스]를 작성자의 [수정 요청]대로 고쳐라.
요청한 부분만 고치고, 요청하지 않은 장면·캡션은 글자 하나 바꾸지 말고 그대로 둔다.
"장면 N" 은 아래 번호를 말한다. 작성자가 요청에서 알려 준 사실은 써도 된다. 장면을 빼 달라고 하면 그 장면을 blocks 에서 없앤다.
자막의 말이 문제면(근거 없는 말, 긴 자막, 표현) 그 자막만 고치거나 비우고 장면(media·sec·start)은 그대로 둔다. 장면을 없애는 것은 장면을 빼 달라거나 길이를 줄여 달라고 했을 때뿐이다.

[수정 요청]
{request}

[작성자의 느낀 점·알고 있는 사실]
{info.get("한줄평") or "(없음)"}

[가게·제품 소개 (가이드에 적힌 사실)]
{info.get("소개") or "(없음)"}

[현재 릴스]
{json.dumps(current, ensure_ascii=False, indent=1)}

[미디어 목록]
{media}
{("[미디어에 보이는 것 (처음 볼 때 적어 둔 것, 영상 구간을 고를 때 쓴다)]" + chr(10) + chr(10).join(draft["see"]) + chr(10)) if draft.get("see") else ""}
{reels_rules(info)}
- 출력의 blocks 에는 "장면" 번호를 넣지 않는다."""


def build_revise_prompt(info, draft, request, look=False):
    if draft.get("kind") == "reels":
        return build_reels_revise_prompt(info, draft, request)
    current = {
        "title": draft["title"],
        "blocks": [{"문단": i, "사진": b["media"], **({"cap": b["cap"]} if b.get("cap") else {}), "text": b["text"]} for i, b in enumerate(draft["blocks"], 1)],
        "hashtags": draft["hashtags"],
    }
    media = "\n".join(f"{i}. {m['kind']}" for i, m in enumerate(draft["media"], 1))
    return f"""너는 네이버 블로그 리뷰 글을 고쳐 주는 편집자다. 아래 [현재 글]을 작성자의 [수정 요청]대로 고쳐라.
요청한 부분만 고치고, 요청하지 않은 문단은 글자 하나 바꾸지 말고 그대로 둔다.
"문단 N", "사진 N" 은 아래 번호를 말한다. 작성자가 요청에서 알려 준 사실은 글에 써도 된다.
사진을 빼 달라고 하면 그 사진이 있는 문단을 blocks 에서 없앤다.

[수정 요청]
{request}

[작성자의 느낀 점·알고 있는 사실]
{info.get("한줄평") or "(없음)"}

[가게·제품 소개 (가이드에 적힌 사실)]
{info.get("소개") or "(없음)"}

[현재 글]
{json.dumps(current, ensure_ascii=False, indent=1)}

[미디어 목록]
{media}
{("[사진에 보이는 것 (번호: 주인공 | 보이는 것)]" + chr(10) + chr(10).join(draft["see"]) + chr(10)) if draft.get("see") else ""}
{rules(info, OUT_LOOK if look else OUT_REVISE)}"""


# ---------- 제미나이 호출 ----------

class Busy(RuntimeError):
    """한도·붐빔·무응답처럼 '다른 모델로 넘어가면 되는' 오류. retry = 이 모델을 쉬게 둘 초."""
    def __init__(self, msg, retry=60):
        super().__init__(msg)
        self.retry = retry


def call_gemini(key, model, parts, wait=60, tries=5, timeout=300, think=None):
    gen = {"responseMimeType": "application/json"}
    if think:  # 글 쓰기 전 '생각' 양. low 로 두면 시간이 절반 가까이 준다 (2026-12 측정)
        gen["thinkingConfig"] = {"thinkingLevel": think}
    body = json.dumps({"contents": [{"parts": parts}], "generationConfig": gen}).encode()
    req = urllib.request.Request(f"{API}/{model}:generateContent", data=body, method="POST",
                                 headers={"Content-Type": "application/json", "x-goog-api-key": key})
    for n in range(1, tries + 1):
        try:
            with urllib.request.urlopen(req, timeout=timeout) as r:
                data = json.load(r)
        except TimeoutError:  # 답이 너무 늦음 → 붐빌 때처럼 다시 시도
            if n < tries:
                print(f"제미나이 답이 늦어 다시 요청하고 있어요 ({n}/{tries - 1})")
                continue
            raise Busy("제미나이 서버가 붐벼요. 잠시 뒤 다시 눌러 주세요.", 300)
        except urllib.error.HTTPError as e:
            msg = e.read().decode(errors="replace")
            if e.code in (429, 500, 503) and n < tries:  # 무료 한도·서버 붐빔 → 기다렸다 재시도
                print(f"제미나이가 붐벼서 {wait}초 기다렸다가 다시 시도해요 ({n}/{tries - 1}) — 창을 닫지 마세요")
                time.sleep(wait)
                continue
            if e.code == 404:
                try:
                    names = "\n".join(flash_models(key))
                except Exception:
                    names = "(목록을 불러오지 못했어요)"
                raise RuntimeError(f"제미나이 모델 '{model}' 을 찾을 수 없어요. 설정.txt 의 MODEL 을 아래 중 하나로 바꿔 주세요:\n" + names)
            if e.code in (401, 403) or "API key" in msg or "API_KEY" in msg:
                raise RuntimeError("API 키가 맞지 않아요. 왼쪽 아래 [API 키 설정]을 눌러 다시 붙여넣어 주세요.")
            if e.code == 429:  # 하루 한도면 retryDelay 가 몇 시간, 분당 한도면 몇십 초
                m = re.search(r'"retryDelay":\s*"(\d+)', msg)
                raise Busy("제미나이 무료 사용량이 찼어요. 몇 분 뒤(많이 썼다면 내일) 다시 눌러 주세요.",
                           int(m.group(1)) if m else 21600 if "PerDay" in msg else 60)
            if e.code in (500, 503):
                raise Busy("제미나이 서버가 붐벼요. 잠시 뒤 다시 눌러 주세요.")
            raise RuntimeError(f"제미나이가 요청을 거절했어요({e.code}). 사진 수를 줄여 다시 해 보세요.\n{msg[:200]}")
        except urllib.error.URLError as e:
            if isinstance(e.reason, TimeoutError):
                if n < tries:
                    continue
                raise Busy("제미나이 서버가 붐벼요. 잠시 뒤 다시 눌러 주세요.", 300)
            raise RuntimeError("인터넷에 연결할 수 없어요. 인터넷 연결을 확인해 주세요.")
        reason = data.get("promptFeedback", {}).get("blockReason")
        if reason:
            raise RuntimeError(f"AI 가 이 사진·내용은 처리할 수 없다고 했어요({reason}). 문제가 될 만한 사진을 빼고 다시 해 보세요.")
        try:
            ai = json.loads(data["candidates"][0]["content"]["parts"][0]["text"])
            if isinstance(ai, dict):
                ai["_v"] = data.get("modelVersion") or ""   # 실제로 답한 모델 (별칭 -latest 가 무엇으로 갔는지 기록용)
                return ai
        except (KeyError, IndexError, json.JSONDecodeError):
            pass
        if n < tries:
            print("AI 답변 형식이 어긋나 다시 요청하고 있어요")
    raise RuntimeError("AI 답변을 읽지 못했어요. 잠시 뒤 다시 눌러 주세요.")


def call_chat(base, key, model, parts, timeout=60, deny_training=False):
    """제미나이가 다 찼을 때 쓰는 무료 AI(Mistral·Groq·OpenRouter, OpenAI 방식) 한 번 부르기.
    제미나이 parts(text·inline_data)를 그대로 받아 바꾼다. 실패는 Busy(그 모델 쉬게) 또는 RuntimeError(다음 모델로)."""
    content = [{"type": "text", "text": p["text"]} if "text" in p else
               {"type": "image_url", "image_url": {"url": f"data:{p['inline_data']['mime_type']};base64,{p['inline_data']['data']}"}}
               for p in parts]
    if all(c["type"] == "text" for c in content):
        content = "\n\n".join(c["text"] for c in content)
    body = {"model": model, "messages": [{"role": "user", "content": content}], "response_format": {"type": "json_object"}}
    if deny_training:   # OpenRouter: 받은 글로 학습하는 곳에는 보내지 말라고
        body["provider"] = {"data_collection": "deny"}
    req = urllib.request.Request(base + "/chat/completions", data=json.dumps(body).encode(), method="POST",
                                 headers={"Content-Type": "application/json", "Authorization": "Bearer " + key})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            data = json.load(r)
    except TimeoutError:
        raise Busy(f"{model} 답이 늦어요", 300)
    except urllib.error.HTTPError as e:
        if e.code == 429:   # 무료 한도: 알려 준 만큼, 모르면 1시간 쉬게
            try:
                retry = int(float(e.headers.get("retry-after") or 0))
            except ValueError:
                retry = 0
            raise Busy(f"{model} 무료 사용량이 찼어요", retry if 0 < retry < 86400 else 3600)
        if e.code in (401, 402, 403):   # 키가 틀렸거나 막힘·충전 필요 → 하루 쉬게 (제미나이 키 오류와 헷갈리지 않게 Busy)
            raise Busy(f"{model} 을 쓸 수 없어요({e.code})", 86400)
        if e.code == 404 or e.code >= 500:
            raise Busy(f"{model} 이 지금 안 돼요({e.code})", 3600 if e.code == 404 else 300)
        raise RuntimeError(f"{model} 이 요청을 거절했어요({e.code})")   # 사진이 너무 많음 등 → 이번만 다음 모델로
    except urllib.error.URLError as e:
        if isinstance(e.reason, TimeoutError):
            raise Busy(f"{model} 답이 늦어요", 300)
        raise RuntimeError("인터넷에 연결할 수 없어요. 인터넷 연결을 확인해 주세요.")
    try:
        text = data["choices"][0]["message"]["content"]
        ai = json.loads(text[text.index("{"):text.rindex("}") + 1])   # ```json 같은 껍데기가 붙어 와도 읽는다
        if isinstance(ai, dict):
            ai["_v"] = data.get("model") or ""
            return ai
    except (KeyError, IndexError, TypeError, ValueError):
        pass
    raise RuntimeError("AI 답변을 읽지 못했어요. 잠시 뒤 다시 눌러 주세요.")


def flash_models(key):
    req = urllib.request.Request(f"{API}?pageSize=200", headers={"x-goog-api-key": key})
    with urllib.request.urlopen(req, timeout=60) as r:
        names = [m["name"].removeprefix("models/") for m in json.load(r).get("models", [])]
    return [n for n in names if "flash" in n] or names


# ---------- 글 조립·검사 (AI 와 무관, 프로그램이 직접 처리) ----------

def disclosure(info):
    """본문 맨 앞 고정 문구. 공정위 지침: 대가를 받았으면 첫 부분에 '협찬' 등 명확한 말로 표시."""
    kind = info.get("유형", "제품리뷰")
    got = given(info)
    # 원고료·포인트처럼 돈을 받은 경우 '무상으로 제공받아'는 사실과 다르다
    how = "받고" if re.search(r"원고료|포인트|현금|수수료|적립금", got) else "무상으로 제공받아"
    out = []
    if kind == "체험단":
        got = got or "서비스"
        plat = info.get("플랫폼")
        via = f"{plat} 체험단을 통해 " if plat else "체험단을 통해 "
        out.append(f"[협찬] 본 포스팅은 {via}{got}{josa(got)} {how} 작성한 후기입니다.")
    elif got:
        out.append(f"[협찬] 본 포스팅은 {got}{josa(got)} {how} 작성한 후기입니다.")
    if kind == "쿠팡":
        out.append(COUPANG_NOTICE)  # 수수료도 경제적 이해관계라 첫 부분에 둔다
    return out


def insta_notice(info):
    """캡션 첫 줄 표시 문구. 공정위: '더 보기' 전 첫 부분에 '광고'·'협찬'처럼 명확한 말로."""
    kind, got = info.get("유형", "제품리뷰"), given(info)
    how = "받았어요" if re.search(r"원고료|포인트|현금|수수료|적립금", got) else "무상으로 제공받았어요"
    if kind == "체험단":
        got = got or "서비스"
        plat = info.get("플랫폼")
        return [f"[광고] {plat + ' ' if plat else ''}체험단으로 {got}{josa(got)} {how}"]
    if kind == "쿠팡":
        return ["[광고] 쿠팡 파트너스 활동으로 수수료를 받을 수 있어요"]
    return [f"[광고] {got}{josa(got)} {how}"] if got else []


def has_place(info):
    """주소·지도가 들어가는 글: 가게에 간 글(체험단·내돈내산) 또는 분야가 맛집인 글 (쿠팡 제외)."""
    return info.get("유형") != "쿠팡" and (info.get("유형") in ("체험단", "내돈내산") or area(info) in PLACES)


def place_of(info):
    return (info.get("지도") or "").strip() if has_place(info) else ""


def map_url(info):
    """주소 칸에 지도 링크(https://…)를 붙여넣은 경우 그 링크."""
    a = place_of(info)
    return a if re.match(r"https?://", a) else ""


def address(info):
    """글의 📍 위치 줄에 쓸 주소 (지도 링크는 주소가 아니라 뺀다)."""
    return "" if map_url(info) else place_of(info)


# 구글 지도 한국어 화면에서 해외 주소를 복사하면 "일본 도쿄도 …" 처럼 나라 이름이 앞에 붙는다
COUNTRIES = ("일본", "중국", "대만", "홍콩", "마카오", "태국", "베트남", "필리핀", "싱가포르", "말레이시아", "인도네시아", "발리",
             "괌", "사이판", "하와이", "미국", "캐나다", "멕시코", "호주", "뉴질랜드", "영국", "프랑스", "이탈리아", "스페인",
             "포르투갈", "독일", "스위스", "오스트리아", "체코", "네덜란드", "튀르키예", "터키", "몽골", "라오스", "캄보디아")


def abroad(info):
    """해외 주소인지: 한글이 하나도 없거나(현지 주소 그대로) 나라 이름으로 시작하면 해외. 네이버 지도는 해외 가게를 못 찾는다."""
    a = place_of(info)
    return bool(a) and not map_url(info) and (not re.search("[가-힣]", a) or a.startswith(COUNTRIES))


def map_link(info):
    """(지도 이름, 주소). 국내는 네이버 지도, 해외는 구글 지도. 지도를 넣지 않는 글이면 ("", "")."""
    if url := map_url(info):   # 지도 앱에서 복사한 링크는 그대로 쓴다
        return ("구글 지도" if re.search(r"google\.|goo\.gl", url) else "네이버 지도" if "naver" in url else "지도"), url
    if abroad(info):   # 구글은 이름만으로는 세계 곳곳의 같은 이름이 나와서 이름 + 주소로 찾는다
        q = " ".join(x for x in ((info.get("대상") or "").strip(), place_of(info)) if x)
        return "구글 지도", "https://www.google.com/maps/search/?api=1&query=" + urllib.parse.quote(q)
    url = naver_map(info)
    return ("네이버 지도", url) if url else ("", "")


PLACE_MARK = "[장소 넣기"


def needs_address(info):
    """가게 이름은 있는데 주소 칸이 빈 국내 장소 글 → 네이버 지역 검색으로 주소를 채울 대상."""
    return bool((info.get("대상") or "").strip()) and area(info) in PLACES and has_place(info) and not place_of(info)


def pick_address(name, items):
    """네이버 지역 검색 결과에서 가게 이름의 낱말(2글자 이상)이 모두 이름·주소에 들어 있는 첫 가게의 도로명 주소.
    '정자동 OO국밥' → 이름 'OO국밥 정자점' + 주소 '…정자동…' 도 맞음. 확신이 없으면 '' (엉뚱한 주소를 넣느니 비워 둔다)."""
    words = [w for w in re.findall(r"[가-힣A-Za-z0-9]+", name) if len(w) >= 2]
    for it in items or []:
        hay = re.sub(r"<[^>]+>|\s", "", f"{it.get('title', '')}{it.get('roadAddress', '')}{it.get('address', '')}")
        if words and all(w in hay for w in words):
            return (it.get("roadAddress") or it.get("address") or "").strip()
    return ""


def when(info):
    """가격 기준 날짜: 가장 이른 사진의 촬영 달(화면이 '방문일'로 보냄, 없으면 글을 만드는 달). 가게·서비스에 간 글은 '방문 기준'.
    1년 뒤 읽는 사람도 언제 가격인지 안다. 지난달 다녀온 곳을 오늘 써도 다녀온 달로 (B-03)."""
    m = re.match(r"(\d{4})\D(\d{1,2})", str(info.get("방문일") or ""))
    y, mo = (int(m[1]), int(m[2])) if m and 1 <= int(m[2]) <= 12 else (datetime.now().year, datetime.now().month)
    visit = area(info) in FOOD or area(info) in PLACES or info.get("유형") == "체험단" or bool(place_of(info))
    return f"{y}년 {mo}월 {'방문 ' if visit else ''}기준"


def tidy(text, info=None):
    """가격 뒤 조사 띄어쓰기 (14,000원 이며 → 14,000원이며). info 가 있으면 AI 가 틀리게 쓴 'YYYY년 (M월) (방문) 기준'을 방문일로 바꾼다
    (평가 V03 P0-6: 국밥 글에 '2024년 방문 기준 가격'). '방문 기준'이거나 가격 바로 옆일 때만, 작성자·가이드가 적은 말이면 그대로
    (평가 V04 P0-2: '2023년 기준 누적 판매 100만 대' 같은 맞는 연도를 바꾸던 것)."""
    if info is not None:
        flat = lambda s: re.sub(r"\s", "", s)
        said = flat(f"{info.get('소개') or ''} {info.get('한줄평') or ''}")

        def fix(m):
            cut = r"[!?\n]|\.(?!\d)"   # 3.5만원의 점에서는 끊지 않는다
            after = re.split(cut, text[m.end():])[0][:25]
            near = re.split(cut, text[:m.start()])[-1][-15:] + "|" + after
            return when(info) if flat(m[0]) not in said and ("방문" in m[0] or PRICE.search(near) and not STAT.search(after)) else m[0]
        text = WHEN_RE.sub(fix, text)
    return re.sub(r"(\d원) (이며|이고|이에요|이었어요|이었고|이라|이니|인데|으로|입니다)", r"\1\2", text)


PRICE = re.compile(r"\d\s?[만천]?\s?원|가격|요금|입장료")
STAT = re.compile(r"누적|판매량|매장\s?수|\d\s?개\s?매장|1위|만족도|순위|점유율|수상")   # 가격이 아니라 그 해의 통계
WHEN_RE = re.compile(r"(?:19|20)\d\d년\s?(?:\d{1,2}월\s?)?(?:방문\s?)?기준")


def naver_map(info):
    """네이버 지도 검색 링크. 가게 이름으로 찾아야 가게 정보·리뷰가 나와서 이름을 먼저 쓰고, 없으면 주소."""
    if not has_place(info) or not (place_of(info) or area(info) in PLACES):
        return ""
    q = (info.get("대상") or "").strip() or place_of(info)
    return "https://map.naver.com/p/search/" + urllib.parse.quote(q) if q else ""


REEL_MIN = 20   # 릴스는 기본 20초 이상, 재료가 많으면 40초까지 (사용자 2026-12-20. 예전 15초는 릴스분석_V01.md)
REEL_MAX = 40
CUT_HEAD, CUT_TAIL, CUT_MAX = .3, .5, 4   # 영상 컷: 맨 앞 0.3초·맨 끝 0.5초는 흔들림·하얗게 날아감이 잦아 피하고, 한 영상 최대 4컷


def cut_fit(dur, start, sec):
    """영상 컷 (시작, 길이)를 영상 길이 안으로. 길이를 모르면(예전 초안) 그대로."""
    if not dur:
        return start, sec
    sec = min(sec, max(.5, dur - CUT_HEAD - CUT_TAIL))
    start = max(min(CUT_HEAD, dur / 10), min(start, dur - CUT_TAIL - sec))
    return round(max(0, start), 1), round(sec, 1)


# 끝 카드 권유 (2026-12-20 사용자 "본 사람들이 저장이나 공유 꼭 하게" → 11명 회의): 위 노란 띠 = 저장(언제 꺼내 볼지),
# 아래 흰 알약 = 보내기(누구에게). 인스타 순위 신호에서 저장·보내기는 서로 다른 동작이라 둘 다, 압박·참여 미끼 말은 쓰지 않는다.
CARD_SAVE = {"맛집": "주문할 때 꺼내 보게 저장", "카페·디저트": "카페 가기 전에 저장", "아기랑 맛집": "아기랑 외식 전에 저장",
             "아이랑 갈 곳": "주말 나들이 전에 저장", "육아템": "살 때 비교하게 저장", "육아 일상": "공감되면 저장해 두세요",
             "제품": "살 때 비교하게 저장", "뷰티": "살 때 비교하게 저장", "다이빙": "다이빙 가기 전에 저장", "골프": "부킹 전에 저장해 두세요"}
# (내돈내산, 체험단). 체험단은 '같이 가자'는 말을 빼고 정보가 필요한 사람으로 (광고 표시는 [광고]가 영상 내내)
CARD_SHARE = {"맛집": ("같이 갈 사람에게 보내기", "맛집 찾는 친구에게 보내기"), "카페·디저트": ("카페 메이트에게 보내기",) * 2,
              "아기랑 맛집": ("육아 동지에게 보내기",) * 2, "아이랑 갈 곳": ("육아 동지에게 보내기",) * 2, "육아템": ("육아 동지에게 보내기",) * 2,
              "육아 일상": ("육아 동지에게 보내기",) * 2, "제품": ("고민하던 친구에게 보내기", "고민 중인 분께 보내기"),
              "뷰티": ("피부 고민 친구에게 보내기", "고민 중인 분께 보내기"), "다이빙": ("같이 갈 버디에게 보내기", "다이빙 친구에게 보내기"),
              "골프": ("같이 칠 동반자에게 보내기", "골프 친구에게 보내기")}


def card_head(info, pin=""):
    """끝 카드 노란 띠 = 저장 권유. 장소 글에 짧은 위치 칩이 있으면 '세부 가기 전에 저장'처럼 그곳 이름으로."""
    p = re.sub(r"\s*근처$", "", str(pin or "")).strip()
    if area(info) in PLACES and p and len(p) <= 6:
        return f"{p} 가기 전에 저장"
    return CARD_SAVE.get(area(info), "나중에 꺼내 보게 저장")


def card_share(info):
    """끝 카드 흰 알약 = 보내기 권유 (내돈내산이면 같이 갈 사람, 체험단이면 정보가 필요한 사람)."""
    two = CARD_SHARE.get(area(info), ("필요한 친구에게 보내기",) * 2)
    return two[0] if self_paid(info) else two[1]


def card_cta(caption, info):
    """캡션 마지막 줄에 저장·보내기 권유가 없으면 한 줄 붙인다 (AI 가 빠뜨려도 권유가 남게, 이미 있으면 그대로)."""
    c = str(caption or "").rstrip()
    if not c or re.search(r"저장|보내|꺼내", "\n".join(c.splitlines()[-2:])):
        return c
    return c + "\n" + ("같이 갈 사람에게 보내 두세요" if self_paid(info) and area(info) in PLACES else "나중에 꺼내 보게 저장해 두세요")


def stretch(blocks, media):
    """20초(REEL_MIN)가 안 되면 영상 컷을 먼저 재료 안에서(다음 컷·영상 끝 전까지, 컷당 4초까지) 늘리고, 그래도 모자라면 사진 장면을 3.5초까지 고르게 늘린다 (첫 장면 훅은 그대로).
    4초짜리 정지 사진은 지루해 넘겨 버린다 (이치란 릴스 분석 2026-12-19): 사진이 적으면 20초보다 짧아도 빠른 쪽이 낫다 (짧다는 안내만)."""
    short = REEL_MIN - sum(b["sec"] for b in blocks)
    for k, b in enumerate(blocks):
        m = media[b["media"] - 1]
        if short <= 0 or not k or m["kind"] != "영상" or not m.get("dur"):
            continue
        st = b.get("start", 0)
        nxt = min([c.get("start", 0) - .5 for c in blocks if c is not b and c["media"] == b["media"] and c.get("start", 0) > st] + [m["dur"] - CUT_TAIL])
        add = min(short, 4.0 - b["sec"], nxt - st - b["sec"])
        if add > 0:
            b["sec"] = round(b["sec"] + add, 1); short -= add
    # 그래도 모자라면 영상의 아직 안 쓴 구간을 자막 없는 컷(3초)으로 마지막 장면 앞에 더한다 (영상당 CUT_MAX 컷까지, 사용자 2026-12-20 '기본 20초')
    for n, m in enumerate(media, 1):
        if m["kind"] != "영상" or not m.get("dur"):
            continue
        while short > 0.5 and sum(c["media"] == n for c in blocks) < CUT_MAX:
            used = sorted((c.get("start", 0), c.get("start", 0) + c["sec"]) for c in blocks if c["media"] == n)
            at, gap = CUT_HEAD, None
            for st, en in used + [(m["dur"] - CUT_TAIL, 0)]:
                if st - at >= 2.1:   # 앞뒤 컷과 0.3초씩 띄운다 (덜 띄우면 고치기에서 겹친 컷으로 보고 빠졌다)
                    gap = (round(at + .3, 1), round(min(3.0, st - at - .6, short), 1))
                    break
                at = max(at, en)
            if not gap or gap[1] < 1.5:
                break
            blocks.insert(max(1, len(blocks) - 1), {"media": n, "start": gap[0], "sec": gap[1], "text": ""})
            short -= gap[1]
    photo = [b for k, b in enumerate(blocks) if k and media[b["media"] - 1]["kind"] == "사진"]
    for i, b in enumerate(sorted(photo, key=lambda b: b["sec"])):
        add = min(3.5 - b["sec"], short / (len(photo) - i))   # 남은 모자람을 남은 사진에 고르게
        if add > 0:
            b["sec"] = round(b["sec"] + add, 1); short -= add


def vary(blocks, media):
    """같은 길이 사진 장면이 이어지면 짧게·길게 번갈아(합은 그대로) — 똑같은 박자는 지루하다 (평가 V02 3단계 장면 길이 변화). 첫 장면 훅·영상 컷은 그대로."""
    run = []
    for k, b in enumerate(blocks + [None]):
        if b and k and media[b["media"] - 1]["kind"] == "사진" and (not run or run[-1]["sec"] == b["sec"]):
            run.append(b)
            continue
        for a, c in zip(run[0::2], run[1::2]):   # 둘씩 짝지어 -0.4 / +0.4
            d = min(.4, a["sec"] - 1.5, 3.4 - c["sec"])
            if d > 0:
                a["sec"], c["sec"] = round(a["sec"] - d, 1), round(c["sec"] + d, 1)
        run = [b] if b and k and media[b["media"] - 1]["kind"] == "사진" else []


CARD_PLAIN = {"좋음", "최대", "상태", "정말", "아주", "보통", "있음", "없음"}


def said(row, subs):
    """카드 줄이 자막에서 이미 한 말인지 (사용자 2026-12-20 '자막 중복은 밤티'): 이름이 자막에 있거나, 값의 숫자나 낱말 앞 두 글자(따뜻함→따뜻)가 자막에 있으면."""
    if not subs:
        return False
    name, val = row
    if name in subs:
        return True
    words = re.findall(r"[0-9][0-9.,]*[^\s()]*|[가-힣A-Za-z]{2,}", re.sub(r"\(.*?\)", " ", val))
    return any((w if w[0].isdigit() else w[:2]) in subs for w in words if w not in CARD_PLAIN)


WHO = "이런 분께"


def who_row(rows, info):
    """'추천하는 것처럼' 줄 (11명 회의, 공정위 추천·보증 지침): 작성자가 '누구에게 추천할지' 질문에 답했을 때만, 그 답에 있는 낱말로만.
    이름은 광고 글에서도 안전한 '이런 분께' 하나. 값에 '추천·강추'가 있거나 답에 없는 낱말이면 버린다."""
    ans = re.search(r"추천할지\s*:\s*(.+)", str((info or {}).get("한줄평") or ""))
    if not ans:
        return None
    for name, val in rows:
        if name.replace(" ", "") in ("이런분께", "추천", "추천대상") and not re.search(r"추천|강추", val):
            words = re.findall(r"[0-9][0-9~·\-]*[^\s]*|[가-힣A-Za-z]{2,}", val)
            if words and all((w if w[0].isdigit() else w[:2]) in ans[1] for w in words):
                return [WHO, val]
    return None


def fill_rows(info, pin):
    """카드 줄이 2개보다 적을 때 서버가 아는 사실로: 위치(장소 글만, 동네까지·번지 없음) → 이름. 저장의 목적이 '어디·무엇'을 보관하는 것이라 자막과 겹쳐도 넣는다."""
    out, a = [], area(info)
    if a in PLACES:
        p = str(pin or "").strip()
        if not p:
            p = next((t for t in reversed(address(info).split()) if re.fullmatch(r"[가-힣]+(동|구|읍|면|역)", t)), "")
        if p:
            out.append(["위치", p[:18]])
    name = (info.get("대상") or "").strip()
    if name and a != "육아 일상":   # 육아 일상의 '대상'은 아이·가족일 수 있어 넣지 않는다
        out.append(["이름" if a in PLACES else "제품", name[:18]])
    return out


def card_rows(v, subs="", info=None, pin=""):
    """정보 카드 줄: [이름, 값] 최대 5줄, 이름 5자·값 18자까지 (화면 한 줄에 들어가게). 자막에서 이미 한 말은 뺀다.
    맨 앞은 근거 있는 '이런 분께' 줄, 2줄보다 적으면 info 의 위치·이름으로 채운다 (2026-12-20: 카드가 빠져 권유 없이 끝나던 것 고침)."""
    rows = [[str(r[0]).strip()[:5], str(r[1]).strip()[:18]] for r in (v if isinstance(v, list) else [])
            if isinstance(r, (list, tuple)) and len(r) == 2 and str(r[0]).strip() and str(r[1]).strip()]
    who = who_row(rows, info) if info is not None else None
    rows = [r for r in rows if r[0].replace(" ", "") not in ("이런분께", "추천", "추천대상") and not said(r, subs)]
    if info is not None and len(rows) < 2:
        names = {r[0] for r in rows}
        rows += [r for r in fill_rows(info, pin) if r[0] not in names][:2 - len(rows)]
    return ([who] if who else []) + rows[:5 - bool(who)]


def pair(ai, draft):
    """블로그 고치기 답(문단 번호 + 글)에 원래 글의 사진을 붙인다. 사진 번호·대표 사진은 AI 가 적어 보내도 쓰지 않는다 (평가 V05 P0-2)."""
    old, blocks = draft.get("blocks", []), ai.get("blocks")
    if not isinstance(blocks, list) or not all(isinstance(b, dict) for b in blocks):
        raise RuntimeError("AI 답변 형식이 어긋났어요. 다시 눌러 주세요.")
    if not any(b.get("문단") for b in blocks):   # 번호를 하나도 안 적었으면: 문단 수가 같을 때만 순서대로 본다
        if len(blocks) != len(old):
            raise RuntimeError("AI 가 어느 문단인지 알려 주지 않아 고치지 못했어요. 다시 눌러 주세요.")
        blocks = [{**b, "문단": i} for i, b in enumerate(blocks, 1)]
    out, used = [], set()
    for b in blocks:
        n = int((re.findall(r"\d+", str(b.get("문단") or "")) or [0])[0])   # "1번"·"문단 1"·1.0 으로 적어도 읽는다
        src = old[n - 1] if 1 <= n <= len(old) and n not in used else {}   # 한 문단을 둘로 나누면 사진은 앞쪽에만
        used.add(n)
        out.append({"media": src.get("media"), "cap": b.get("cap", src.get("cap")), "text": b.get("text")})
    return {**{k: v for k, v in ai.items() if k != "best"}, "blocks": out}


def mixed(old, new):
    """고친 글의 사진 설명이 원래 '다른 사진'의 설명과 더 닮았으면 그 사진 번호들 (짝이 바뀐 글을 자동 고치기가 받지 않게)."""
    like = lambda a, b: difflib.SequenceMatcher(None, a, b, autojunk=False).ratio()
    say = lambda d: [(b["media"], f"{b.get('cap', '')} {b['text']}".strip()) for b in d["blocks"] if b["media"] and b["text"]]
    was, bad, see = say(old), [], seen(old)
    for m, t in say(new):
        own, other = (max((like(x, t) for k, x in was if (k == m) == same), default=0) for same in (True, False))
        if other > max(own, .5) and not (m in see and fit(see[m][1], t) > fit(see[m][1], dict(was).get(m, ""))):   # 사진에 더 맞아졌으면 짝을 바로잡은 것
            bad.append(m)
    return bad


def seen(draft):
    """AI 가 글을 쓰기 전에 사진마다 적어 둔 것 (블로그 초안의 see) → {사진 번호: (주인공, 줄 전체)}. 예전 초안은 {}."""
    rows = (re.match(r"\s*(\d+)\s*[:.)]\s*([^|]+)\|?(.*)", str(x), re.S) for x in draft.get("see") or [])
    return {int(m[1]): (m[2].strip()[:20], f"{m[2]} {m[3]}") for m in rows if m and m[2].strip() != "모름"}


def fit(see, text):
    """사진에 보이는 것(see)의 낱말 가운데 글에 나온 비율 0~1. 조사가 붙어도 찾게 낱말 끝 한 글자는 뗀다."""
    ws = {w[:max(2, len(w) - 1)] for w in re.findall(r"[가-힣A-Za-z0-9]{2,}", see) if w not in ("사진", "모습", "가게", "매장", "식당", "제품")}
    flat = re.sub(r"\s", "", text)
    return sum(w in flat for w in ws) / len(ws) if ws else 1


def apart(draft):
    """바로 아래에 그 사진 이야기가 없는 사진들 [(번호, 주인공)] (사용자 신고 2026-12-28: 문단과 사진이 서로 다름).
    글이 있으면 그 사진에 보이는 것이 한 낱말도 안 나올 때, 글이 비었으면 묶음 끝 사진과 주인공이 다를 때."""
    see, out, blocks = seen(draft), [], draft["blocks"]
    for i, b in enumerate(blocks):
        s = see.get(b["media"])
        if not s:
            continue
        if b["text"]:
            say = f"{b.get('cap', '')} {b['text']}"
            bad = not fit(s[1], say) and s[0] not in say   # 빵·면·회처럼 한 글자 주인공은 fit 이 못 센다
        else:
            end = next((x for x in blocks[i + 1:] if x["text"] or not x["media"]), {"media": None})   # 이 묶음의 글이 달린 사진
            bad = not end["media"] or not fit(s[0], see.get(end["media"], ("", s[0]))[0])
        if bad:
            out.append((b["media"], re.sub(r"['()·]", " ", s[0]).strip()))
    return out


def carry(ai, draft, req=None):
    """고치기 답에 위치 칩·정보 카드·훅 후보가 빠지면 고치기 전 초안 것을 그대로 둔다. 영상 장면의 시작 지점(start)도 같은 미디어면 이어 간다.
    블로그는 사진 번호를 원래 글에서 가져온다 (pair)."""
    if draft.get("kind") != "reels":
        ai = {k: v for k, v in pair(ai, draft).items() if k != "see"}   # 사진에 보이는 것은 처음 본 그대로
    out = {**{k: draft[k] for k in ("pin", "card", "hooks", "best") if k in draft}, **ai}
    out["blocks"] = [dict(b) if isinstance(b, dict) else b for b in out.get("blocks", [])]
    old = [b for b in draft.get("blocks", []) if b.get("start") or "x" in b]
    for b in out.get("blocks", []):   # 한 영상을 여러 컷 쓰므로 같은 미디어의 n번째 컷 ← 예전 n번째 컷 (릴스영상고도화_V01)
        if isinstance(b, dict) and ("start" not in b or "x" not in b):
            t = bool(b.get("text"))   # 20초 채우기로 더한 자막 없는 컷은 자막 없는 컷끼리 짝 (자막 컷 순서가 밀리지 않게)
            same = [c for c in old if c["media"] == b.get("media") and bool(c.get("text")) == t]
            k = sum(1 for c in out["blocks"][:out["blocks"].index(b)] if isinstance(c, dict) and c.get("media") == b.get("media") and bool(c.get("text")) == t)
            if k < len(same):
                b.update({f: same[k][f] for f in ("start", "x") if f in same[k] and f not in b})
    if draft.get("kind") == "reels" and req and not re.search(r"장면|사진|영상|컷|\d\s*초|짧게|길이", req.replace(NO_MADEUP, "")):
        # 말을 고쳐 달랬는데 AI 가 장면째 지운 것은 자막 없이 제자리에 되살린다 (2026-12-28 실제 AI: 5장면 16.5초 → 2장면 5초)
        have = {b.get("media") for b in out["blocks"] if isinstance(b, dict)}
        for k, b in enumerate(draft["blocks"]):
            if have and b["media"] not in have:
                have.add(b["media"])
                out["blocks"].insert(min(k, len(out["blocks"])), {**b, "text": ""})
    for k in ("outro", "see"):
        if k not in ai and draft.get(k):
            out[k] = draft[k]
    return out


def lead(blocks, opens, media):
    """첫 장면을 AI 가 고른 가장 센 영상 구간(open)으로, 둘째로 센 구간은 셋째 장면 안으로 (사용자 2026-12-28 '후킹하기 좋은 영상을 앞으로').
    예전엔 부탁만 해서 쓸 만한 영상이 있어도 네 편 중 두 편이 멈춘 사진으로 시작했다."""
    good = []
    for o in opens if isinstance(opens, list) else []:
        m = o.get("media") if isinstance(o, dict) else None
        if not (isinstance(m, int) and 1 <= m <= len(media) and media[m - 1]["kind"] == "영상" and not media[m - 1].get("lo") and not media[m - 1].get("blind")):
            continue
        try:
            st, sec = cut_fit(media[m - 1].get("dur"), max(0.0, float(o.get("start") or 0)), min(2.0, max(1.2, float(o.get("sec") or 1.5))))
            x = {"x": round(min(1.0, max(0.0, float(o["x"]))), 2)} if o.get("x") is not None else {}
        except (TypeError, ValueError):
            continue
        good.append({"media": m, "sec": sec, "start": st, **x})
    if not good or not blocks:
        return
    end = lambda b: b.get("start", 0) + b["sec"]
    hit = lambda o, b, g=0: b["media"] == o["media"] and b.get("start", 0) < end(o) + g and o["start"] < end(b) + g
    if not any(hit(o, blocks[0]) for o in good):
        o, old = good[0], blocks[0]
        hook, old["text"], old["sec"] = old["text"], "", max(old["sec"], 2.0) if media[old["media"] - 1]["kind"] == "사진" else old["sec"]   # 훅 자막은 새 첫 장면으로
        lost = []
        for b in [b for b in blocks if hit(o, b, .25)]:   # 컷 사이는 0.3초 띄운다 (붙여 두면 고치기에서 겹친 컷으로 보고 뺀다). 뒤에서 이미 쓰던 구간이면 겹치는 만큼 빼고, 1.5초가 안 남으면 그 장면은 앞으로 옮긴 셈
            after, before = round(end(b) - end(o) - .3, 1), round(o["start"] - b.get("start", 0) - .3, 1)
            if after >= 1.5:
                b["start"], b["sec"] = round(end(o) + .3, 1), after
            elif before >= 1.5:
                b["sec"] = before
            else:
                blocks.remove(b); lost.append(b["text"])
        if sum(b["media"] == o["media"] for b in blocks) >= CUT_MAX:   # 한 영상은 4컷까지: 자막 없는 컷부터, 없으면 맨 뒤 컷을 뺀다
            b = min((b for b in blocks if b["media"] == o["media"]), key=lambda b: (bool(b["text"]), -blocks.index(b)))
            blocks.remove(b); lost.append(b["text"])
        blocks.insert(0, {**o, "text": hook})
        for t in filter(None, lost):   # 뺀 장면의 자막은 자막이 빈 장면(보통 둘째로 밀린 원래 첫 장면)으로
            if b := next((b for b in blocks if not b["text"]), None):
                b["text"] = t
    for o in good:
        k = next((k for k, b in enumerate(blocks) if hit(o, b)), 0)
        if any(hit(o, b) for b in blocks[:3]):
            continue
        if 2 < k < len(blocks) - 1:   # 자막과 함께 셋째로. 마지막 장면(마무리)은 그대로
            blocks.insert(2, blocks.pop(k))
        break


def assemble_reels(ai, info, media, fill_missing):
    n = len(media)
    # 기기가 그림을 한 장도 못 읽은 영상·사진은 넣어도 까만 장면이 된다 (2026-12-28: AI 가 본 적 없는 영상을 지어내 첫 장면으로 세웠음). 모두 그러면 그대로 둔다
    blind = {i for i, m in enumerate(media, 1) if m.get("blind")}
    blind = blind if len(blind) < n else set()
    ai = {**ai, "blocks": [b for b in ai.get("blocks", []) if not (isinstance(b, dict) and b.get("media") in blind)]} if blind else ai
    blocks, used, cuts = [], set(), {}
    for b in ai.get("blocks", []):
        m = b.get("media") if isinstance(b, dict) else None
        if not (isinstance(m, int) and 1 <= m <= n and m not in used):
            continue   # 릴스 장면은 사진·영상이 꼭 있어야 한다
        try:
            sec = min(10.0, max(0.5, float(b.get("sec") or 2)))
        except (TypeError, ValueError):
            sec = 2.0
        try:   # 영상 장면을 몇 초부터 쓸지 (AI 가 장면 모음을 보고 고름, 화면에서 ±1초)
            start = round(max(0.0, min(600.0, float(b.get("start") or 0))), 1)
        except (TypeError, ValueError):
            start = 0
        if media[m - 1]["kind"] == "영상":   # 한 영상에서 겹치지 않는 구간 최대 4컷 (릴스영상고도화_V01)
            start, sec = cut_fit(media[m - 1].get("dur"), start, sec)
            if len(cuts.get(m, [])) >= CUT_MAX or any(start < e + .25 and s < start + sec - .01 for s, e in cuts.get(m, [])):
                continue
            cuts.setdefault(m, []).append((start, start + sec))
        elif blocks:
            used.add(m)   # 첫 장면(훅)은 대표 사진을 미리 보여 주는 장면이라 뒤에서 그 사진을 한 번 더 써도 된다
        try:   # 주인공 가로 위치 (AI 가 장면 모음에서 봄, 화면이 그 근처를 따라감)
            x = round(min(1.0, max(0.0, float(b["x"]))), 2) if b.get("x") is not None else None
        except (TypeError, ValueError):
            x = None
        blocks.append({"media": m, "sec": round(sec, 1), "text": str(b.get("text") or "").strip(), **({"start": start} if start else {}), **({"x": x} if x is not None else {}),
                       **({"whole": True} if b.get("whole") is True else {})})
    if fill_missing:   # 첫 초안만. 고치기는 '첫 장면을 사진으로' 같은 요청을 따른다
        lead(blocks, ai.get("open"), media)
    best = ai.get("best")
    if isinstance(best, int) and 1 <= best <= n and media[best - 1]["kind"] == "사진" and blocks and blocks[0]["media"] != best \
            and (media[blocks[0]["media"] - 1]["kind"] == "사진" or media[blocks[0]["media"] - 1].get("lo")):
        # 움직이는 영상 구간으로 연 훅은 그대로 (릴스영상고도화_V01, 첫 장면 영상 우선). 단 저화질 영상으로 열었으면 대표 사진으로
        # 첫 장면·썸네일은 대표 메뉴 사진 (릴스첫게시_점검보고_V01: 입구 사진이 첫 장면이라 썸네일에 음식이 없었음).
        # 원래 첫 장면(입구 등)은 자막 없이 둘째 장면으로 → 위치 칩이 붙는다
        old = blocks[0]
        # AI 가 그 사진에 적은 주인공 위치(x)도 함께 (릴스구도점검_V01: 빠지면 가로 음식 사진을 풍경처럼 끝에서 끝까지 훑었음)
        x = next((c["x"] for c in ai.get("blocks", []) if isinstance(c, dict) and c.get("media") == best and isinstance(c.get("x"), (int, float))), None)
        blocks.insert(0, {"media": best, "sec": min(2.0, old["sec"]), "text": old["text"], **({"x": round(min(1.0, max(0.0, float(x))), 2)} if x is not None else {})})
        old["text"], old["sec"] = "", max(old["sec"], 2.0)
        if len(blocks) > 2 and blocks[2]["media"] == best:   # 대표 사진이 바로 다음 '어디·무엇' 장면이었으면 같은 그릇이 연달아 나오지 않게
            old["text"] = blocks.pop(2)["text"]                 # 그 자막(가게 이름·동네)은 원래 첫 장면(입구 등)으로
    for b in blocks[1:]:   # 첫 장면을 바꾸면서 같은 사진이 뒤에 두 번 남으면 자막 없는 쪽을 뺀다 (남겨 두면 고치기에서 자막 있는 쪽이 빠질 수 있다)
        if not b["text"] and media[b["media"] - 1]["kind"] == "사진" and sum(c["media"] == b["media"] for c in blocks[1:]) > 1:
            blocks[:] = [c for c in blocks if c is not b]
    if len(blocks) > 1 and (pin := re.sub(r"\s", "", str(ai.get("pin") or ""))) and pin in re.sub(r"\s", "", blocks[1]["text"]):
        ai = {**ai, "pin": ""}   # 둘째 장면 자막에 같은 위치가 있으면 칩은 겹쳐서 뺀다
    outro = str(ai.get("outro") or "").strip()[:20]
    if fill_missing:
        seen = {b["media"] for b in blocks} | blind
        for m in range(1, n + 1):
            if m not in seen:
                at = len(blocks) - 1 if outro and len(blocks) > 1 else len(blocks)   # 마무리 한마디가 있으면 그 장면 앞에
                if media[m - 1]["kind"] == "영상":   # AI 가 빠뜨린 영상은 흔들리기 쉬운 첫 부분 대신 가운데 구간 (릴스구도점검_V01)
                    dur = media[m - 1].get("dur")
                    st, sec = cut_fit(dur, (dur - 3.0) / 2 if dur else 0, 3.0)
                    blocks.insert(at, {"media": m, "sec": sec, "text": "", **({"start": st} if st else {})})
                else:
                    blocks.insert(at, {"media": m, "sec": 2.5, "text": ""})
    if outro and len(blocks) > 1:
        blocks[-1]["text"] = outro   # 마무리 한마디는 마지막 장면 자막으로
    stretch(blocks, media)
    vary(blocks, media)
    tags = hashtag_list(info.get("필수해시태그"), *(ai.get("hashtags") or []))
    notice = insta_notice(info)
    return {
        "kind": "reels",
        "title": str(ai.get("title", "")).strip(),
        "notice": notice,
        "ad": "광고" if notice else "",   # 영상 처음과 끝에 넣을 자막 (공정위: 동영상은 시작·끝에 표시)
        "blocks": blocks,
        "pin": str(ai.get("pin") or "").strip()[:16],
        **({"best": ai["best"]} if isinstance(ai.get("best"), int) else {}),
        "hooks": [str(x).strip()[:20] for x in (ai.get("hooks") or []) if str(x).strip()][:3] if isinstance(ai.get("hooks"), list) else [],
        "card": card_rows(ai.get("card"), " ".join(str(b.get("text", "")) for b in blocks), info, ai.get("pin")),
        **({"outro": outro} if outro else {}),
        **({"see": [str(x)[:120] for x in ai["see"][:30]]} if isinstance(ai.get("see"), list) else {}),   # 고치기 때 AI 가 사진을 다시 못 보니 영상 구간 설명을 남겨 둔다
        "cardHead": card_head(info, ai.get("pin")),
        "cardShare": card_share(info),
        "caption": card_cta(ai.get("caption", ""), info),
        "account": (info.get("계정태그") or "").strip(),
        "link": info.get("쿠팡링크", "") if info.get("유형") == "쿠팡" else "",
        "place": address(info),
        "hashtags": tags[:5],   # 인스타는 해시태그 5개까지 (2025-12 변경)
        "media": media,
    }


INSTA_LINE = "🎬 짧은 영상 후기는 인스타에도 올려요 → "   # 블로그 끝 한 줄 (토론 T5·G-04, 마케팅: 계정 단위 안내라 릴스가 아직 없어도 사실)


def insta_of(info):
    """설정의 내 인스타 계정 ('@이름'). 없으면 ''."""
    v = re.sub(r"\s|^@+|^https?://(www\.)?instagram\.com/|/.*$", "", str(info.get("내인스타") or ""))
    return "@" + v if re.fullmatch(r"[A-Za-z0-9._]{1,30}", v) else ""


LEAK = re.compile(r"^\s*\[?(나만의 스타일|글 스타일|솔직 단골노트)[^\n]*$", re.M)


HEAD_MAX = 45   # 소제목 한 줄 길이 한도


def split_head(text):
    """AI 가 소제목과 본문을 한 줄로 붙여 주면 나눈다. 안 나누면 화면·두 앱이 문단 전체를 소제목으로 보고 사진 위로 올린다 (평가 V04).
    '☕ 소금빵 가격. 소금빵은 3,500원이고…' → 소제목 줄 + 본문. 나눌 곳이 없으면 앞 이모지를 떼어 본문으로 둔다."""
    first, nl, rest = text.partition("\n")
    if len(first) <= HEAD_MAX or not EMOJI.match(first) or first.startswith(("✔", INSTA_LINE)):
        return text
    m = re.match(r"((?:✅ 한눈에 정리|📝 솔직 한줄평))\s*[-–—:·.]?\s*(\S.*)$", first)   # 우리 틀의 소제목 (쿠팡 링크 자리를 ✅ 로 찾는다)
    m = m or re.match(r"([^가-힣]*[가-힣].{0,%d}?(?<=[가-힣0-9)\]]))[.!?:]\s+(\S.*)$" % HEAD_MAX, first)   # '1.'·'vs.' 에서는 나누지 않는다
    if m and len(m[1]) <= HEAD_MAX and not re.search(r"[요다]$", m[1]):
        return f"{m[1]}\n{m[2]}{nl}{rest}"
    return re.sub(r"^(?:%s|[\uFE0F\u200D\s])+" % EMOJI.pattern, "", first) + nl + rest   # 이모지만 뗀다 ('[확인 필요' 괄호·따옴표는 그대로)


def assemble(ai, info, media, fill_missing=True, kind=None):
    if (kind or ai.get("kind") or ("reels" if reels(info) else "blog")) == "reels":
        return assemble_reels(ai, info, media, fill_missing)
    """AI 답변 + 고정 문구 + 필수 해시태그 → 최종 초안.
    fill_missing: 첫 초안은 AI 가 빠뜨린 사진을 끝에 붙인다. 수정 때는 뺀 사진을 그대로 뺀다."""
    n = len(media)
    blocks, used = [], set()
    for b in ai.get("blocks", []):
        m = b.get("media")
        m = m if isinstance(m, int) and 1 <= m <= n and m not in used else None
        text = split_head(LEAK.sub("", str(b.get("text") or "")).strip())
        if not (m or text):
            continue
        if m:
            used.add(m)
        cap = re.sub(r"^[▲\s]+", "", str(b.get("cap") or "")).strip()[:20] if m else ""
        blocks.append({"media": m, "text": text, **({"cap": cap} if cap else {})})
    if fill_missing:   # AI 가 빠뜨린 사진은 마지막 사진 다음에 (한줄평 뒤로 밀리지 않게)
        at = max((i + 1 for i, b in enumerate(blocks) if b["media"]), default=len(blocks))
        blocks[at:at] = [{"media": m, "text": ""} for m in range(1, n + 1) if m not in used]
    tags = hashtag_list(info.get("필수해시태그"), *(ai.get("hashtags") or []))
    for b in blocks:
        b["text"] = tidy(b["text"], info)
    blocks = [b for b in blocks if not (b["media"] is None and b["text"].startswith(INSTA_LINE))]   # 다시 조립할 때 겹치지 않게
    if (mine := insta_of(info)) and not diary_of(info):
        blocks.append({"media": None, "text": f"{INSTA_LINE}{mine}"})
    blocks = [b for b in blocks if not b["text"].startswith(PLACE_MARK)]   # 예전 초안의 [장소 넣기] 자리 표시는 지도 링크 줄로 바뀐다
    name, url = map_link(info)   # 국내는 가게 이름으로 찾은 네이버 지도, 해외는 구글 지도 (사용자 결정 2026-12-19)
    return {
        "title": short_title(str(ai.get("title", "")).strip()),
        "notice": disclosure(info),
        "blocks": blocks,
        "link": info.get("쿠팡링크", "") if info.get("유형") == "쿠팡" else "",
        "place": address(info),
        "map": url,
        "mapName": name,
        "hashtags": tags,
        "media": media,
        **({"see": see} if (see := [str(x)[:120] for x in ai["see"][:80]] if isinstance(ai.get("see"), list) else []) else {}),   # 고칠 때와 짝 검사에 쓴다 (seen·apart)
        **({"best": best} if isinstance(best := ai.get("best"), int) and 1 <= best <= n and media[best - 1]["kind"] == "사진" else {}),
    }


def used_media(draft):
    """글에 실제로 들어간 사진·영상 (글 순서)."""
    return [draft["media"][b["media"] - 1] for b in draft["blocks"] if b["media"]]


WAIT = r"웨이팅|줄\s?(?:을\s?서|서|섰|이\s?길)|대기|기다"
AGAIN = r"재방문|또\s?(?:가|갈|올|오|와|방문|먹|들|생각)|다시"
UNTOLD = {"웨이팅": WAIT, "재방문": AGAIN, "또 갈": AGAIN, "또 올": AGAIN, "다음번에": AGAIN + "|다음", "다시 들러": AGAIN, "다시 들르": AGAIN, "다시 방문": AGAIN, "다시 가고": AGAIN,
          "속이 풀": "속이|해장|풀리", "속이 확": "속이|해장|풀리", "입맛에": "입맛"}   # 지어낸 맛 평가 (내 말투를 넣으면 잘 생겨서 2026-12-19 추가)
# 지어낸 감각(맛·냄새·식감)과 단정(주차·친절·가성비 등): 작성자 말에 그 낱말 줄기가 없으면 걸린다 (평가 V02 1단계, 실제 초안의 '고소한 냄새'·'주차 공간 넉넉' 등)
UNTOLD.update({w: w for w in ("고소", "바삭", "쫄깃", "촉촉", "담백", "짭짤", "달달", "매콤", "얼큰", "꾸덕", "탱글", "육즙", "냄새",
                              "주차", "넉넉", "친절", "깨끗", "가성비", "기대 이상", "평소보다",
                              "아삭", "깊은 맛", "훌륭", "든든", "적당한 양", "챙겨주", "눈치", "개방감", "그립감", "서비스")})   # 둘째 줄: 평가 V04 (체험단 글에서 못 잡던 말)
UNTOLD.update({"신선": "신선|싱싱", "풍미": "풍미|향", "매콤": "매콤|맵|매운|매웠", "평일": "평일|[월화수목금]요일"})
LABEL = re.compile(r"^\s*✔[^:：\n]{1,14}[:：]", re.M)   # '✔ 주차·웨이팅:' 줄 이름은 우리 틀이 쓰라고 한 말


def untold(text, info):
    """작성자가 말하지 않았는데 글에 들어간 경험(웨이팅·재방문 의사·지어낸 맛 평가). 모두 모아 '·'로 (자동 고치기가 한 번에 빼게)."""
    said = " ".join(str(info.get(k) or "") for k in ("한줄평", "소개", "대상", "제공받은것", "필수키워드", "제목키워드"))   # 가이드가 넣으라는 말도 지어낸 말이 아니다
    text = re.sub(r"제\s?입맛에는|\d\s?주\s?차", "", LABEL.sub("", text))   # '생후 3주차'는 주차장이 아니다
    return "·".join(w for w, ok in UNTOLD.items() if re.search(w.replace(" ", r"\s?"), text) and not re.search(ok.replace(" ", r"\s?"), said))   # 띄어쓰기를 다 지우면 '주신 선물'이 '신선'이 된다


LOOK = "사진마다 바로 위 소제목과 아래 글·설명이 그 사진 이야기인지 하나씩 보고, 다르면 그 사진에 보이는 것으로 고쳐 줘. 그 사진과 상관없는 문장은 한 문장이라도 사진 없는 문단으로 옮겨 줘"   # 사진을 함께 보내는 첫 자동 고치기에만
NO_MADEUP = "작성자의 느낀 점·질문 답·소개·사진에 근거가 없는 문장(지어낸 맛·경험·팁)은 빼 줘"   # 자동 고치기에 늘 붙임 (토론 T2)
FACT = re.compile(r"\d[\d,.]*\s?(?:원|엔|달러|분|시간|개월|살|층|인|명|장|단계|g|kg|ml|cm|km|번째)")


def repeats(text):
    """같은 숫자 사실(가격·시간·개월 수 등)이 4번 이상 나오면 [(사실, 횟수)] (W-01).
    결론 먼저 + 본문 + ✅ 한눈에 정리 = 3번은 글 틀이 원래 요구하는 구조라 괜찮다 (실측 2026-12-19 뒤 역할 회의)."""
    c = {}
    for m in FACT.finditer(text):
        k = re.sub(r"\s", "", m.group())
        c[k] = c.get(k, 0) + 1
    return [(k, n) for k, n in c.items() if n >= 4]


def head_of(text):
    """문단 첫 줄이 소제목(이모지로 시작, ✔ 줄 제외)이면 (소제목, 나머지), 아니면 ('', 문단)."""
    first, _, rest = text.partition("\n")
    f = first.strip()
    return (f, rest.strip()) if EMOJI.match(f) and not f.startswith("✔") else ("", text)


def head_off(blocks):
    """소제목에 있는 숫자 사실이 그 문단 본문에 없는 첫 문단 번호 (소제목·본문 불일치, W-01). 없으면 0."""
    for i, b in enumerate(blocks, 1):
        hd, rest = head_of(b["text"])
        if hd and any(re.sub(r"\s", "", m.group()) not in re.sub(r"\s", "", rest) for m in FACT.finditer(hd)):
            return i
    return 0


def check_reels(d, info):
    warn = []
    subs = " ".join(b["text"] for b in d["blocks"])
    media = [m for i, m in enumerate(d["media"], 1) if any(b["media"] == i for b in d["blocks"])]   # 한 번씩만 센다: 8초 영상을 3컷 쓰면 24초, 같은 사진을 두 번 쓰면 2장으로 셌음
    need = num(info.get("최소사진수"))
    photos = sum(m["kind"] == "사진" for m in media)
    if photos < need:
        warn.append(f"사진이 {photos}장이에요. 최소 {need}장 필요 — 사진을 더 넣어 주세요")
    secs = round(sum(b.get("sec", 2) for b in d["blocks"]), 1)
    vid = sum(m.get("dur") or 0 for m in media if m["kind"] == "영상")
    if area(info) in FOOD and not any(m["kind"] == "영상" for m in d["media"]):   # 강제하지 않는 안내 (평가 V02 1단계)
        warn.append("영상이 없어요. 김이 오르는 모습·젓가락으로 드는 모습 같은 3초 영상 하나만 있어도 첫 장면이 살아나요")
    low = [str(i) for i, m in enumerate(d["media"], 1) if m.get("lo")]
    if low:
        warn.append(f"{'·'.join(low)}번 영상이 저화질이라 릴스에서 흐리게 보여요. 카톡으로 받은 영상이면 폰 갤러리의 원본으로 바꿔 넣으면 또렷해져요")
    if blind := [str(i) for i, m in enumerate(d["media"], 1) if m.get("blind")]:
        warn.append(f"{'·'.join(blind)}번은 이 기기에서 열리지 않는 형식이라 릴스에서 뺐어요. 그 영상을 찍은 폰의 앱에서 만들면 들어가요")
    if d["blocks"] and d["media"][d["blocks"][0]["media"] - 1]["kind"] == "사진" and any(m["kind"] == "영상" and not m.get("lo") and not m.get("blind") for m in d["media"]):
        warn.append("영상에서 첫 장면으로 쓸 또렷한 구간을 못 찾아 사진으로 시작해요. 아래 칸에 '영상으로 시작해 줘'라고 적으면 바꿔 줘요")
    if vid >= REEL_MIN and secs < REEL_MIN:
        warn.append(f"릴스가 {secs:g}초라 짧아요. 영상이 {vid:g}초 있으니 — '영상에서 잘 나온 구간을 더 잘라 20~28초로 만들어 줘'라고 요청")
    elif secs < REEL_MIN - 4:
        warn.append(f"릴스가 {secs:g}초라 짧아요. 릴스는 20~40초가 좋아서 사진·영상이 6개 이상이면 좋아요 — 사진을 더 넣어 주세요")   # 장면 길이 규칙상 AI 로는 못 늘림
    elif secs > REEL_MAX + 5:
        warn.append(f"릴스가 {secs:g}초라 너무 길어요 — '{REEL_MAX}초 안으로 장면을 줄여 줘'라고 요청")
    if yes(info.get("영상필수")) and not any(m["kind"] == "영상" for m in media):
        warn.append("가이드에 영상이 필수예요 — 영상을 넣어 주세요")
    if not d.get("caption"):
        warn.append("캡션이 비어 있어요 — '캡션 써 줘'라고 요청")
    for kw in split_list(info.get("필수키워드")):
        if kw not in d.get("caption", "") + d["title"] + subs:
            warn.append(f"필수 키워드 '{kw}' 가 캡션에 없어요 — '{kw} 캡션에 넣어 줘'라고 요청")
    req = hashtag_list(info.get("필수해시태그"))
    if len(req) > 5:
        warn.append(f"인스타는 해시태그가 5개까지라 필수 해시태그 {len(req)}개 중 앞 5개만 넣었어요 — 체험단 사이트에 어떤 걸 쓸지 물어보세요")
    if len(EMOJI.findall(subs + d["title"])) > 2:
        warn.append("자막·커버에 이모지가 많아요 — '자막 이모지를 2개 이하로 줄여 줘'라고 요청")
    long = [i for i, b in enumerate(d["blocks"], 1) if len(b["text"]) > 15]   # 규칙(15자)과 같게 (전문가 검수 2026-12-20: 실제 17~20자가 그냥 나갔음)
    if long:
        warn.append(f"장면 {long[0]} 자막이 길어요 (화면에서 읽기 어려움) — '자막을 모두 15자 안으로 줄여 줘'라고 요청")
    flat_all = d["title"] + subs + d.get("caption", "") + d.get("pin", "") + " ".join(v for _, v in d.get("card", []))
    if w := untold(flat_all, info):
        warn.append(f"'{w}' 은 작성자가 말하지 않은 내용이에요 — '{w} 이야기는 빼 줘'라고 요청")
    marks = flat_all.count("[확인 필요")
    if marks:
        warn.append(f"[확인 필요] {marks}곳 — 내용을 알려 주며 고쳐 달라고 하거나 인스타에서 직접 고치기")
    flat = re.sub(r"\s", "", flat_all + " ".join(d["hashtags"]))
    banned = [w for w in BANNED if not (self_paid(info) and w in DENY)]
    for w in banned + CAUTION.get(area(info), []):
        if w in flat:
            warn.append(f"광고·과장으로 문제 될 수 있는 표현 '{w}' — '{w} 들어간 표현을 빼 줘'라고 요청")
    if info.get("유형") == "체험단" and not re.sub(r"\s", "", info.get("제공받은것") or ""):
        warn.append("'제공받은 것' 칸이 비어 표시 문구에 '서비스'로 들어가요 — 실제로 받은 것을 적어 주세요")
    if info.get("유형") == "쿠팡" and not d["link"]:
        warn.append("쿠팡 링크 칸이 비어 있어요")
    if info.get("유형", "제품리뷰") not in ("쿠팡", "내돈내산") and not d["notice"]:
        warn.append("광고 표시 문구가 없어요 — '제공받은 것' 칸을 채워 주세요")
    return warn


SHORT = 1300   # 목표·짧음 안내 기준 (가이드 기준이 없을 때만). 평가 V02 1단계: 목표 1500·안내 800 으로 어긋나던 것을 하나로


def twice(title):
    """제목에 두 번 들어간 낱말 ('신바시 … 신바시점' 처럼 '점·역' 만 붙은 것도). 없으면 ''."""
    ws = [w for w in re.findall(r"[가-힣A-Za-z0-9]+", title) if len(w) >= 2]
    for i, a in enumerate(ws):
        if any(b == a or b in (a + "점", a + "역") or a in (b + "점", b + "역") for b in ws[i + 1:]):
            return a
    return ""


POLITE = re.compile(r"(?:습니다|습니까|입니다)[.!?]?(?=\s|$)")
YO = re.compile(r"요[.!?~]*(?=\s|$)")


def blog_style(draft, info):
    """평가 V02 2단계: 대표 사진이 첫 사진인지 · ✅/📝 문단 나눔 · '~습니다'와 '~요' 섞임 · 제목에 가게·제품 이름."""
    out, blocks = [], draft["blocks"]
    first = next((b["media"] for b in blocks if b["media"]), None)
    if (best := draft.get("best")) and first and first != best:
        out.append(f"첫 사진(네이버 목록 썸네일)이 대표 사진이 아니에요 — '{best}번 사진을 첫 사진으로 옮겨 줘'라고 요청")
    if any(("✅" in b["text"] and "📝" in b["text"]) or (b["media"] and b["text"].lstrip().startswith("✅")) for b in blocks):
        out.append("한눈에 정리가 다른 문단과 붙어 있어요 — '✅ 한눈에 정리와 📝 솔직 한줄평을 사진 없는 문단으로 따로 나눠 줘'라고 요청")
    body = " ".join(b["text"] for b in blocks)
    a, y = len(POLITE.findall(body)), len(YO.findall(body))
    if not (info.get("내글말투") or info.get("말투")) and min(a, y) >= 2 and min(a, y) / (a + y) >= .2:
        out.append(f"'~{'습니다' if a < y else '요'}' 말끝이 섞여 있어요 — '말끝을 모두 ~{'요' if a < y else '습니다'}로 맞춰 줘'라고 요청")
    name = max((w for w in re.split(r"\s+", info.get("대상") or "") if len(w) >= 2), key=len, default="")
    if name and not diary_of(info) and name.replace(" ", "") not in draft["title"].replace(" ", ""):
        out.append(f"제목에 '{name}' 이 없어요 (검색할 때 가게·제품 이름으로 찾아요) — '제목에 {name} 넣어 줘'라고 요청")
    return out


def check(draft, info):
    """체험단 가이드·필수 항목·위험 표현 검사. 빈 목록이면 통과. 문구는 프로그램 화면 이름으로."""
    if draft.get("kind") == "reels":
        return check_reels(draft, info)
    warn = []
    text = " ".join(b["text"] for b in draft["blocks"] if not b["text"].startswith(PLACE_MARK))
    photos = sum(m["kind"] == "사진" for m in used_media(draft))
    need = num(info.get("최소사진수"))
    if photos < need:
        warn.append(f"사진이 {photos}장이에요. 최소 {need}장 필요 — 사진을 더 넣어 주세요")
    chars = len(re.sub(r"\s", "", text))
    need = num(info.get("최소글자수"))
    if chars < need:
        warn.append(f"본문이 공백 제외 {chars}자예요. 최소 {need}자 필요 — 느낀 점 아래 질문에 더 답하거나 '더 길게 써 줘'라고 요청")
    if bad := apart(draft):
        ns = "·".join(str(n) for n, _ in bad)
        warn.append(f"사진 {ns} 바로 아래에 그 사진 이야기가 없어요 — '사진 {', '.join(f'{n}번({s})' for n, s in bad)} 바로 아래 문단을 그 사진에 보이는 것으로 써 줘'라고 요청")
    for w in blog_style(draft, info):
        warn.append(w)
    times = num(info.get("키워드횟수"))
    for kw in split_list(info.get("필수키워드")):
        c = text.count(kw)
        if kw not in draft["title"] + text:
            warn.append(f"필수 키워드 '{kw}' 가 제목·본문에 없어요 — '{kw} 넣어 줘'라고 요청")
        elif c < times:
            warn.append(f"필수 키워드 '{kw}' 가 본문에 {c}번이에요. 최소 {times}번 필요 — '{kw} 본문에 {times}번 이상 넣어 줘'라고 요청")
        elif c > max(8, times * 2):  # 억지 반복은 저품질 글로 보일 수 있다
            warn.append(f"키워드 '{kw}' 가 본문에 {c}번이라 너무 많아요 — '{kw} 반복 줄여 줘'라고 요청")
    for kw in split_list(info.get("제목키워드")):
        if kw not in draft["title"]:
            warn.append(f"제목에 '{kw}' 가 없어요 — '제목에 {kw} 넣어 줘'라고 요청")
    if yes(info.get("영상필수")) and not any(m["kind"] == "영상" for m in used_media(draft)):
        warn.append("가이드에 영상이 필수예요 — 영상을 넣어 주세요")
    marks = (draft["title"] + text).count("[확인 필요")
    if marks:
        warn.append(f"[확인 필요] {marks}곳 — 내용을 알려 주며 고쳐 달라고 하거나 네이버에서 직접 고치기")
    if len(draft["title"]) > 30:
        warn.append(f"제목이 {len(draft['title'])}자라 길어요 (검색 결과에서 잘림) — '제목을 30자 안으로 줄여 줘'라고 요청")
    if w := twice(draft["title"]):
        warn.append(f"제목에 '{w}' 가 두 번 들어가요 — '제목에서 {w} 하나만 남겨 줘'라고 요청")
    if w := untold(draft["title"] + text, info):
        warn.append(f"'{w}' 은 작성자가 말하지 않은 내용이에요 — '{w} 이야기는 빼 줘'라고 요청")
    for x, n in repeats(text):
        warn.append(f"같은 말 반복: '{x}' {n}번 — '{x} 언급은 본문 한 곳과 한눈에 정리에만 남겨 줘'라고 요청")
    if i := head_off(draft["blocks"]):
        warn.append(f"문단 {i} 소제목이 본문 내용과 맞지 않아요 — '문단 {i} 소제목을 그 문단 내용에 맞게 고쳐 줘'라고 요청")
    if not need and area(info) != "육아 일상" and chars < SHORT:   # 일기는 짧아도 됨
        warn.append(f"글이 공백 제외 {chars}자로 짧은 편이에요 (보통 {SHORT}자 이상). 지어내지 않고 늘리려면 느낀 점 아래 질문에 더 답해 주세요")
    if (n := (info.get("사용기간") or "").strip()) and info.get("유형") == "쿠팡" and re.sub(r"\s", "", n) not in re.sub(r"\s", "", draft["title"] + text):
        warn.append(f"써 본 기간 '{n}' 이 글에 없어요 — '제목과 한눈에 정리에 {n} 사용을 넣어 줘'라고 요청")
    if EMOJI.search(draft["title"]):
        warn.append("제목에 이모지가 있어요 (검색 제목은 깔끔하게) — '제목에서 이모지를 빼 줘'라고 요청")
    body = sum(len(EMOJI.findall(line)) for b in draft["blocks"] for line in b["text"].split("\n")
               if not EMOJI.match(line.strip()))   # 소제목·✔ 줄은 줄 맨 앞 이모지라 뺀다
    if body >= 3:
        warn.append(f"본문 문장 속 이모지가 {body}개예요 (광고처럼 보임) — '본문 문장 속 이모지를 빼 줘'라고 요청")
    flat = re.sub(r"\s", "", draft["title"] + text + " ".join(draft["hashtags"]))
    banned = [w for w in BANNED if not (self_paid(info) and w in DENY)]
    for w in banned + CAUTION.get(area(info), []):
        if w in flat:
            warn.append(f"광고·과장으로 문제 될 수 있는 표현 '{w}' — '{w} 들어간 표현을 빼 줘'라고 요청")
    if info.get("유형") == "체험단" and not re.sub(r"\s", "", info.get("제공받은것") or ""):
        warn.append("'제공받은 것' 칸이 비어 표시 문구에 '서비스'로 들어가요 — 실제로 받은 것을 적어 주세요")
    if area(info) in PLACES and has_place(info) and not place_of(info):
        warn.append("주소 칸이 비어 있어요. 넣으면 글 끝에 위치와 네이버 지도 링크가 들어가요 — 정보 칸에서 주소를 넣어 주세요")
    if info.get("유형") == "쿠팡" and not draft["link"]:
        warn.append("쿠팡 링크 칸이 비어 있어요")
    if info.get("유형", "제품리뷰") not in ("쿠팡", "내돈내산") and not draft["notice"]:
        warn.append("광고 표시 문구가 없어요 — '제공받은 것' 칸을 채워 주세요")
    return warn


def preview_html(draft, warns, skipped):
    def media_tag(m):
        item = draft["media"][m - 1]
        f = escape(urllib.parse.quote(item["file"]))
        tag = f'<video src="{f}" controls></video>' if item["kind"] == "영상" else f'<img src="{f}">'
        return f"<div class='num'>{item['kind']} {m}</div>{tag}"

    stamp = f"{draft.get('made', '')}" + (f" · {draft['revision']}번째 수정본" if draft.get("revision") else " · 첫 초안")
    status = f"<div class='stamp'>{escape(stamp)}</div>"
    status += ("<div class='bad'><b>올리기 전에 고칠 것</b><ul>" + "".join(f"<li>{escape(w)}</li>" for w in warns) + "</ul></div>"
               if warns else "<div class='ok'>검사 통과 — 필수 항목이 모두 들어 있어요</div>")
    if skipped:
        status += f"<div class='bad'>읽지 못한 파일(아이폰 HEIC): {escape(', '.join(skipped))} — JPG 로 바꿔서 넣어 주세요</div>"
    status += ("<div class='how'>고칠 곳은 프로그램 <b>④ 칸</b>에 \"문단 3 더 짧게\", \"사진 2 빼 줘\"처럼 적고 [AI 로 고치기].<br>"
               "다 됐으면 프로그램의 <b>[네이버용 복사]</b> 를 눌러 네이버 글쓰기에 붙여넣으세요.</div>")
    body = ""
    if draft["notice"]:
        body += "<div class='num'>↓ 이 문구를 네이버 본문 첫 줄에 꼭 넣으세요</div>"
        body += "".join(f"<p class='notice'>{escape(t)}</p>" for t in draft["notice"])
    for i, b in enumerate(draft["blocks"], 1):
        if b["media"]:
            body += media_tag(b["media"])
        if b["text"]:
            t = escape(b["text"]).replace("\n", "<br>")
            t = re.sub(r"\[확인 필요[^\]]*\]", lambda x: f"<mark>{x.group()}</mark>", t)
            body += f"<div class='num'>문단 {i}</div><p>{t}</p>"
    if draft["link"]:
        body += f"<p>구매 링크: <a href='{escape(draft['link'])}'>{escape(draft['link'])}</a></p>"
    if draft.get("place"):
        body += f"<p>📍 위치: {escape(draft['place'])}</p>"
    if draft.get("map"):
        body += f"<p>🗺️ {draft.get('mapName') or '네이버 지도'}: <a href='{escape(draft['map'])}'>{escape(draft['map'])}</a></p>"
    body += f"<p class='tags'>{escape(' '.join(draft['hashtags']))}</p>"
    return f"""<!DOCTYPE html><html lang="ko"><meta charset="utf-8"><title>{escape(draft['title'])}</title>
<style>body{{max-width:720px;margin:24px auto;padding:0 16px;font:16px/1.8 'Malgun Gothic',sans-serif;color:#222}}
img,video{{width:100%;border-radius:6px;margin:0 0 4px}}h1{{font-size:26px}}p{{margin:0 0 14px}}
.num{{font-size:12px;color:#999;margin-top:10px}}.stamp{{font-size:13px;color:#666}}
.notice{{border:2px solid #222;padding:10px 14px;font-weight:bold}}.tags{{color:#2a7ae2}}mark{{background:#ffe066}}
.bad{{border:2px solid #d33;background:#fff4f4;padding:8px 16px;margin:8px 0}}.ok{{border:2px solid #2a2;background:#f3fff3;padding:8px 16px;margin:8px 0}}
.how{{border:1px solid #ccc;background:#fafafa;padding:8px 16px;margin:8px 0;font-size:14px}}</style>
{status}<h1>{escape(draft['title'])}</h1>{body}</html>"""


def export_text(draft):
    """네이버에 붙여넣을 순수 글. 사진 자리는 [사진 01] 처럼 올리기용 폴더 파일 번호로 표시."""
    out, i = [draft["title"], ""], 0
    out += draft["notice"] + ([""] if draft["notice"] else [])
    for b in draft["blocks"]:
        hd, rest = head_of(b["text"]) if b["media"] else ("", b["text"])
        if hd:   # 소제목은 사진 위 (네이버 글 읽는 순서, W-03)
            out += [hd, ""]
        if b["media"]:
            i += 1
            out.append(f"[{draft['media'][b['media'] - 1]['kind']} {i:02d}]")
        if rest:
            out += [rest, ""]
        if draft["link"] and b["text"].startswith("✅"):
            out += [BUY + draft["link"], ""]
    if draft["link"]:
        out += [BUY + draft["link"], ""]
    if draft.get("place"):
        out += [f"📍 위치: {draft['place']}", ""]
    if draft.get("map"):
        out += [f"🗺️ {draft.get('mapName') or '네이버 지도'}: {draft['map']}", ""]
    out.append(" ".join(draft["hashtags"]))
    return "\n".join(out)


def export_media(folder, draft):
    """올리기용/ 에 글 순서대로 01_, 02_ 이름을 붙여 복사. 폴더 경로를 돌려준다."""
    out = folder / "올리기용"
    shutil.rmtree(out, ignore_errors=True)
    out.mkdir()
    for i, m in enumerate(used_media(draft), 1):
        shutil.copy2(folder / m["file"], out / f"{i:02d}_{m['file']}")
    return out


# ---------- 저장·실행 ----------

def parse_settings(text):
    """설정.txt 의 '이름=값' 줄."""
    return {k.strip(): v.strip() for k, _, v in (l.partition("=") for l in text.splitlines()) if v.strip()}


def settings():
    """설정.txt 의 모든 '이름=값' (API_KEY, MODEL, NAVER_CLIENT_ID, NAVER_CLIENT_SECRET)."""
    f = ROOT / "설정.txt"
    return parse_settings(f.read_text(encoding="utf-8-sig")) if f.exists() else {}


def read_settings():
    """(API 키, 모델). 키가 없으면 빈 문자열."""
    s = settings()
    return s.get("API_KEY") or s.get("제미나이API_KEY", ""), s.get("MODEL") or "gemini-flash-latest"   # 줄 이름을 '제미나이API_KEY' 로 바꿔 적어도 읽는다 (2026-12-20)


def write_settings(key, model):
    s = {**settings(), "API_KEY": key, "MODEL": model}   # 네이버 키 같은 다른 줄은 그대로 둔다
    (ROOT / "설정.txt").write_text("".join(f"{k}={v}\n" for k, v in s.items()), encoding="utf-8")


def read_info(folder):
    """글 정보. 프로그램이 저장한 info.json, 없으면 예전 방식 info.txt."""
    j, t = folder / "info.json", folder / "info.txt"
    if j.exists():
        return json.loads(j.read_text(encoding="utf-8"))
    return parse_info(t.read_text(encoding="utf-8-sig")) if t.exists() else {}


def write_info(folder, info):
    (folder / "info.json").write_text(json.dumps(info, ensure_ascii=False, indent=1), encoding="utf-8")


def read_draft(folder):
    return json.loads((folder / "초안.json").read_text(encoding="utf-8"))


def save(folder, draft, info, done="초안 완성"):
    """초안.json·미리보기.html 저장. (미리보기 경로, 경고 목록)."""
    draft.setdefault("made", f"{datetime.now():%Y-%m-%d %H:%M} 작성")
    warns = check(draft, info)
    (folder / "초안.json").write_text(json.dumps(draft, ensure_ascii=False, indent=1), encoding="utf-8")
    out = folder / "미리보기.html"
    out.write_text(preview_html(draft, warns, list_media(folder)[1]), encoding="utf-8")
    print(f"{done}! 크롬 미리보기를 확인하고, 고칠 곳은 ④ 에 적어 주세요" if not warns
          else f"{done} — 고칠 것 {len(warns)}건. 크롬 미리보기 맨 위를 확인해 주세요")
    return out, warns


def make_draft(folder, key, model):
    info = read_info(folder)
    media, _ = list_media(folder)
    if not media:
        raise ValueError("사진·영상을 먼저 ② 에서 추가해 주세요")
    side = 1024 if len(media) <= 30 else 640  # 사진이 많으면 더 작게 보내 요청 한도를 지킨다
    parts, total = [{"text": build_prompt(info, media)}], 0
    for i, m in enumerate(media, 1):
        path = folder / m["file"]
        b64 = jpeg_b64(Image.open(path), side) if m["kind"] == "사진" else video_frame(path, side)
        total += len(b64 or "")
        if total > MAX_REQUEST:
            raise ValueError("사진이 너무 많아요. 40장 이하로 줄여 주세요 (② [사진 폴더 열기] 에서 지우기)")
        label = f"미디어 {i} ({m['kind']})" + ("" if b64 else " — 장면 이미지 없음, 앞뒤 사진과 맥락으로 설명")
        parts.append({"text": label})
        if b64:
            parts.append({"inline_data": {"mime_type": "image/jpeg", "data": b64}})
    print(f"사진·영상 {len(media)}개를 제미나이에 보내 글을 쓰는 중이에요 (보통 1~2분)")
    return save(folder, assemble(call_gemini(key, model, parts), info, media), info)


def revise(folder, key, model, request):
    """요청대로 고친다. 고치기 전 초안은 초안_이전.json, 요청은 수정기록.txt 에 남긴다."""
    info = read_info(folder)
    draft = read_draft(folder)
    print("수정 요청을 제미나이에 보내는 중이에요")
    ai = call_gemini(key, model, [{"text": build_revise_prompt(info, draft, request)}])
    shutil.copy(folder / "초안.json", folder / "초안_이전.json")
    with open(folder / "수정기록.txt", "a", encoding="utf-8") as log:
        log.write(f"[{datetime.now():%Y-%m-%d %H:%M}]\n{request}\n\n")
    new = assemble(carry(ai, draft), info, draft["media"], fill_missing=False)
    new["revision"] = draft.get("revision", 0) + 1
    new["made"] = f"{datetime.now():%Y-%m-%d %H:%M} 수정"
    return save(folder, new, info, "수정 완료")


def undo(folder):
    """초안.json 과 초안_이전.json 을 맞바꾼다 (한 번 더 누르면 다시 원래대로)."""
    cur, prev = folder / "초안.json", folder / "초안_이전.json"
    if not prev.exists():
        raise ValueError("되돌릴 이전 초안이 없어요")
    tmp = folder / "초안_임시.json"
    cur.replace(tmp)
    prev.replace(cur)
    tmp.replace(prev)
    return save(folder, read_draft(folder), read_info(folder), "되돌리기 완료")
