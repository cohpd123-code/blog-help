"""네이버 블로그 리뷰 초안 엔진. 화면은 app.py.

글 1편 = 작업함/ 아래 폴더 1개 (사진·영상 + info.json).
제미나이로 초안을 쓰고 그 폴더에 초안.json 과 미리보기.html 을 만든다.
"""
import base64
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

COUPANG_NOTICE = "이 포스팅은 쿠팡 파트너스 활동의 일환으로, 이에 따른 일정액의 수수료를 제공받습니다."
# 표시 문구와 모순되거나 과장 광고로 문제 될 수 있는 표현 (공정위 심사지침, 화장품·식품 표시광고법)
# 띄어쓰기를 지우고 비교한다 ("내 돈 내 산"도 걸리게)
# 대가를 부정하는 말: 받은 게 있으면 거짓 표시라 금지. 정말 내 돈으로 간 '내돈내산' 글에서는 사실이라 허용
DENY = ["내돈내산", "직접구매", "직접샀", "제돈으로", "사비로", "자비로", "광고아님", "협찬아님", "노협찬"]
BANNED = DENY + ["최저가", "업계1위", "유일한", "치료", "완치", "무독성", "부작용없"]
# 분야별로만 보는 효능·안전 단정 표현 (맛집 글의 "안전하게 주차" 같은 오탐을 피하려고 분야를 나눔)
CAUTION = {
    "뷰티": ["저자극", "자극없", "민감성피부도", "무해", "무첨가", "효과", "개선", "예방", "아토피", "재생"],
    "육아": ["안전", "무해", "무첨가", "아토피", "예방", "효과"],
}

TEMPLATES = {
    "제품리뷰": "받게 된 계기 → 외관·구성품 → 실제 사용기 → 장점 → 아쉬운 점 → 이런 분께 추천",
    "쿠팡": "사용하게 된 계기(작성자가 알려 준 경우만) → 외관·구성품 → 실제 사용기 → 장점 → 아쉬운 점 → 이런 분께 추천",
    "체험단": "위치·찾아가는 길·주차 → 외관·내부 분위기 → 메뉴/서비스 → 맛·만족도 → 아쉬운 점 → 총평",
    "내돈내산": "가게·장소라면: 가게 된 계기 → 위치·주차 → 외관·분위기 → 메뉴/서비스 → 맛·만족도 → 아쉬운 점 → 재방문 의사\n"
              "산 물건이라면: 사게 된 계기 → 외관·구성품 → 실제 사용기 → 장점 → 아쉬운 점 → 이런 분께 추천",
}
POINTS = {
    "맛집": "위치·주차·웨이팅, 메뉴 가격, 양, 구체적인 맛 표현, 좌석·분위기, 재방문 의사",
    "가전": "구성품, 크기·무게, 실제 사용 장면, 소음·전력·관리 방법, 가격 대비 만족도",
    "뷰티": "피부 타입·체형(작성자 기준), 발림성·착용감, 지속력, 색상 실물 차이, 사이즈 팁",
    "육아": "아이 개월 수·반려동물 종류/크기, 작성자가 확인한 인증 표시(있으면), 세척·관리, 아이·동물의 실제 반응",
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

def rules(info):
    """초안·수정 둘 다 지키는 글쓰기 규칙."""
    return f"""[규칙]
- 친근한 존댓말("~했어요", "~더라고요"). 문단은 2~4줄로 짧게.
- 작성자의 느낀 점을 중심으로 쓴다. 작성자가 겪지 않은 경험을 지어내지 않는다.
- 사진·정보로 알 수 없는 것(거리, 주차 요금, 웨이팅, 영업시간, 좌석 수, 재료 등)은 아예 꺼내지 않는다.
  "정확한 ~는 모르지만", "~는 확인이 필요하지만" 같은 문장도 쓰지 않는다.
- "[확인 필요]"는 독자에게 꼭 필요한데(예: 메뉴 가격) 정보에 없는 것에만, 글 전체에서 최대 2번만 쓴다.
- 아쉬운 점 문단을 꼭 넣는다. 느낀 점에 아쉬운 점이 있으면 그것을 쓰고, 없을 때만 "[확인 필요: 아쉬운 점]"이라고 쓴다.
{pay_rule(info)}{style_rule(info)}
- 치료·개선·예방·안전·무독성·저자극·효과 보장 같은 단정 표현, "최고·1위·유일·최저가" 같은 최상급 표현을 쓰지 않는다.
  효과는 "제 경우엔 ~느껴졌어요"처럼 작성자 개인 느낌으로만 쓴다.
- 피부 반응·아이 반응은 "제 경우", "저희 아이는"으로만 쓰고, 다른 사람·모든 아이에게 맞는다거나 안전하다고 일반화하지 않는다.
- 판매가·할인 여부는 쓰지 않는다. 작성자가 알려 준 가격만 "작성일 기준"을 붙여 쓴다.
- 과한 감탄, 이모지, "~해 보았습니다!" 같은 광고 말투를 쓰지 않는다.
- 다음 키워드를 제목과 본문에 자연스럽게 넣는다: {info.get("필수키워드") or "(없음)"}{extra_rules(info)}
- 목표 길이는 공백 제외 {info.get("최소글자수") or 1500}자. 단, 모르는 내용으로 길이를 채우지 않는다. 쓸 내용이 부족하면 짧게 끝낸다.

[출력] 아래 모양의 JSON 하나만 출력한다.
{{"title": "제목", "blocks": [{{"media": 1, "text": "1번 사진 아래 들어갈 문단"}}, {{"media": null, "text": "사진 없는 문단"}}], "hashtags": ["#태그"]}}
- media 는 미디어 번호. 그 사진·영상 바로 아래에 놓일 문단이면 번호, 아니면 null.
- hashtags 는 10개 이내.
- 광고 표시 문구, 쿠팡 고지 문구, 구매 링크, 주소 줄은 프로그램이 따로 넣으니 쓰지 마라."""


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
    return f"\n- 작성자가 지난 글에서 요청했던 방향(처음부터 반영한다. 단, 위 규칙이 우선): {s}" if s else ""


def pay_rule(info):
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


def reels_rules(info):
    """릴스 초안·수정 둘 다 지키는 규칙. 사실 규칙은 블로그와 같다."""
    rule = (info.get("금지사항") or "").strip()
    return f"""[릴스 구성]
- 장면 1개 = 미디어 1개. 모든 사진·영상을 한 번씩, 보기 좋은 순서로 쓴다 (촬영 순서와 달라도 된다).
- 첫 장면(1~2초)은 훅: 가장 눈길 끄는 장면 + 궁금증을 만드는 자막. 인사·자기소개로 시작하지 않는다.
- 흐름: 훅 → 어디·무엇인지 → 핵심 장면들 → 아쉬운 점이나 꿀팁 한 가지 → 마무리(저장·공유 권하기).
- 장면 길이 sec: 사진 1.5~2.5초, 영상 2~5초. 전체 15~30초.
- 자막 text: 장면마다 한 줄, 15자 이내. 화면에 크게 들어갈 짧은 말.
- title: 커버(썸네일) 문구, 12자 이내.

[캡션]
- 첫 줄은 핵심 한 줄(30자 이내). '더 보기' 전에 보이는 부분이다.
- 이어서 3~6줄을 짧은 줄로. 마지막 줄은 저장·공유를 권하는 한 문장.
- 다음 키워드를 캡션에 자연스럽게 1번 이상 넣는다 (인스타 검색은 캡션 글자를 본다): {info.get("필수키워드") or "(없음)"}
- 친근한 존댓말. 이모지는 줄마다 최대 1개.

[사실 규칙]
- 작성자의 느낀 점과 사진에 보이는 것, 가게·제품 소개에 적힌 것만 쓴다. 겪지 않은 경험을 지어내지 않는다.
- 사진·정보로 알 수 없는 것(거리, 주차, 웨이팅, 영업시간, 재료 등)은 꺼내지 않는다. "[확인 필요]"는 꼭 필요할 때 최대 1번.
- 가게·제품 소개에서 강조해 달라는 점은 장면 자막이나 캡션에 넣는다.
{pay_rule(info)}{style_rule(info)}
- 치료·개선·효과 보장 같은 단정 표현, "최고·1위·유일·최저가" 같은 최상급 표현을 쓰지 않는다. 판매가·할인 여부는 쓰지 않는다.{f"{chr(10)}- 가이드 금지 사항(반드시 지킨다): {rule}" if rule else ""}

[출력] 아래 모양의 JSON 하나만 출력한다.
{{"title": "커버 문구", "blocks": [{{"media": 1, "sec": 2, "text": "자막"}}], "caption": "캡션", "hashtags": ["#태그"]}}
- blocks 는 장면 순서. media 는 미디어 번호(모든 장면에 꼭 있음).
- hashtags 는 5개 이내 (인스타는 5개까지만 허용).
- 광고 표시 문구, 쿠팡 고지, 구매 링크, 위치, 계정 태그는 프로그램이 따로 넣으니 쓰지 마라."""


def build_reels_prompt(info, media):
    lines = [f"{i}. {m['kind']}" for i, m in enumerate(media, 1)]
    return f"""너는 인스타그램 릴스(세로 숏폼 영상)를 기획하는 작가다. 아래 정보와 사진·영상을 보고 장면 구성·자막·커버 문구·캡션을 써라.

[글 정보]
유형: {info.get("유형", "제품리뷰")}
분야: {info.get("분야") or "(미지정)"}
대상: {info.get("대상", "(미지정)")}
제공받은 것: {info.get("제공받은것") or "(없음)"}
가게·제품 소개 (가이드에 적힌 사실, 써도 됨): {info.get("소개") or "(없음)"}
작성자의 느낀 점·알고 있는 사실: {info.get("한줄평") or "(없음)"}

{reels_rules(info)}

[미디어 목록] (촬영 순서, 뒤에 번호 순으로 첨부)
""" + "\n".join(lines)


def build_prompt(info, media):
    if reels(info):
        return build_reels_prompt(info, media)
    kind = info.get("유형", "제품리뷰")
    field = info.get("분야", "")
    lines = [f"{i}. {m['kind']}" for i, m in enumerate(media, 1)]
    return f"""너는 네이버 블로그 리뷰 글을 대신 써 주는 작가다. 아래 정보와 사진을 보고 블로그 글 초안을 써라.

[글 정보]
유형: {kind}
분야: {field or "(미지정)"}
대상: {info.get("대상", "(미지정)")}
제공받은 것: {info.get("제공받은것") or "(없음)"}
주소: {info.get("지도") or "(없음)"}
가게·제품 소개 (가이드에 적힌 사실, 써도 됨): {info.get("소개") or "(없음)"}
작성자의 느낀 점·알고 있는 사실: {info.get("한줄평") or "(없음)"}

[글 순서]
{TEMPLATES.get(kind, TEMPLATES["제품리뷰"])}

[이 분야에서 다룰 것 — 사진·정보로 알 수 있는 것만]
{POINTS.get(field, "독자가 구매·방문 전에 궁금해할 것")}

{rules(info)}
- 모든 사진·영상을 한 번씩 쓴다.
- 가게·제품 소개에서 강조해 달라는 점은 본문에 자연스럽게 넣는다. 사진·느낀 점과 어긋나면 그 문장 끝에 [확인 필요]를 붙인다.
- 비슷한 장면의 사진은 2~4장씩 연달아 놓는다: 묶음의 앞 사진들은 text 를 빈 문자열로 두고, 묶음 마지막 사진에 문단을 단다.
  (네이버에서 한 자리에 여러 장을 한 번에 넣을 수 있게 하려는 것)

[미디어 목록] (촬영 순서, 뒤에 번호 순으로 첨부)
""" + "\n".join(lines)


def build_reels_revise_prompt(info, draft, request):
    current = {
        "title": draft["title"],
        "blocks": [{"장면": i, "media": b["media"], "sec": b.get("sec", 2), "text": b["text"]} for i, b in enumerate(draft["blocks"], 1)],
        "caption": draft.get("caption", ""),
        "hashtags": draft["hashtags"],
    }
    media = "\n".join(f"{i}. {m['kind']}" for i, m in enumerate(draft["media"], 1))
    return f"""너는 인스타그램 릴스 편집자다. 아래 [현재 릴스]를 작성자의 [수정 요청]대로 고쳐라.
요청한 부분만 고치고, 요청하지 않은 장면·캡션은 글자 하나 바꾸지 말고 그대로 둔다.
"장면 N" 은 아래 번호를 말한다. 작성자가 요청에서 알려 준 사실은 써도 된다. 장면을 빼 달라고 하면 그 장면을 blocks 에서 없앤다.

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

{reels_rules(info)}
- 출력의 blocks 에는 "장면" 번호를 넣지 않는다."""


def build_revise_prompt(info, draft, request):
    if draft.get("kind") == "reels":
        return build_reels_revise_prompt(info, draft, request)
    current = {
        "title": draft["title"],
        "blocks": [{"문단": i, "media": b["media"], "text": b["text"]} for i, b in enumerate(draft["blocks"], 1)],
        "hashtags": draft["hashtags"],
    }
    media = "\n".join(f"{i}. {m['kind']}" for i, m in enumerate(draft["media"], 1))
    return f"""너는 네이버 블로그 리뷰 글을 고쳐 주는 편집자다. 아래 [현재 글]을 작성자의 [수정 요청]대로 고쳐라.
요청한 부분만 고치고, 요청하지 않은 문단은 글자 하나 바꾸지 말고 그대로 둔다.
"문단 N", "사진 N" 은 아래 번호를 말한다. 작성자가 요청에서 알려 준 사실은 글에 써도 된다.
사진을 빼 달라고 하면 그 사진 번호를 blocks 에서 없앤다.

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

{rules(info)}
- 출력의 blocks 에는 "문단" 번호를 넣지 않는다."""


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
                return ai
        except (KeyError, IndexError, json.JSONDecodeError):
            pass
        if n < tries:
            print("AI 답변 형식이 어긋나 다시 요청하고 있어요")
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
    return info.get("유형") != "쿠팡" and (info.get("유형") in ("체험단", "내돈내산") or info.get("분야") == "맛집")


def place_of(info):
    return (info.get("지도") or "").strip() if has_place(info) else ""


def naver_map(info):
    """네이버 지도 검색 링크. 가게 이름으로 찾아야 가게 정보·리뷰가 나와서 이름을 먼저 쓰고, 없으면 주소."""
    if not has_place(info) or not (place_of(info) or info.get("분야") == "맛집"):
        return ""
    q = (info.get("대상") or "").strip() or place_of(info)
    return "https://map.naver.com/p/search/" + urllib.parse.quote(q) if q else ""


def assemble_reels(ai, info, media, fill_missing):
    n = len(media)
    blocks, used = [], set()
    for b in ai.get("blocks", []):
        m = b.get("media")
        if not (isinstance(m, int) and 1 <= m <= n and m not in used):
            continue   # 릴스 장면은 사진·영상이 꼭 있어야 한다
        used.add(m)
        try:
            sec = min(10.0, max(0.5, float(b.get("sec") or 2)))
        except (TypeError, ValueError):
            sec = 2.0
        blocks.append({"media": m, "sec": round(sec, 1), "text": str(b.get("text", "")).strip()})
    if fill_missing:
        for m in range(1, n + 1):
            if m not in used:
                blocks.append({"media": m, "sec": 3.0 if media[m - 1]["kind"] == "영상" else 1.5, "text": ""})
    tags = hashtag_list(info.get("필수해시태그"), *ai.get("hashtags", []))
    notice = insta_notice(info)
    return {
        "kind": "reels",
        "title": str(ai.get("title", "")).strip(),
        "notice": notice,
        "ad": "광고" if notice else "",   # 영상 처음과 끝에 넣을 자막 (공정위: 동영상은 시작·끝에 표시)
        "blocks": blocks,
        "caption": str(ai.get("caption", "")).strip(),
        "account": (info.get("계정태그") or "").strip(),
        "link": info.get("쿠팡링크", "") if info.get("유형") == "쿠팡" else "",
        "place": place_of(info),
        "hashtags": tags[:5],   # 인스타는 해시태그 5개까지 (2025-12 변경)
        "media": media,
    }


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
        if m:
            used.add(m)
        blocks.append({"media": m, "text": str(b.get("text", "")).strip()})
    if fill_missing:
        for m in range(1, n + 1):
            if m not in used:
                blocks.append({"media": m, "text": ""})
    tags = hashtag_list(info.get("필수해시태그"), *ai.get("hashtags", []))
    return {
        "title": str(ai.get("title", "")).strip(),
        "notice": disclosure(info),
        "blocks": blocks,
        "link": info.get("쿠팡링크", "") if info.get("유형") == "쿠팡" else "",
        "place": place_of(info),
        "map": naver_map(info),
        "hashtags": tags,
        "media": media,
    }


def used_media(draft):
    """글에 실제로 들어간 사진·영상 (글 순서)."""
    return [draft["media"][b["media"] - 1] for b in draft["blocks"] if b["media"]]


def check_reels(d, info):
    warn = []
    subs = " ".join(b["text"] for b in d["blocks"])
    media = used_media(d)
    need = num(info.get("최소사진수"))
    photos = sum(m["kind"] == "사진" for m in media)
    if photos < need:
        warn.append(f"사진이 {photos}장이에요. 최소 {need}장 필요 — 사진을 더 넣어 주세요")
    secs = round(sum(b.get("sec", 2) for b in d["blocks"]), 1)
    if secs < 7:
        warn.append(f"릴스가 {secs:g}초라 너무 짧아요. 사진이 4장 이상이면 좋아요 — 사진을 더 넣어 주세요")   # 장면 길이 규칙상 AI 로는 못 늘림
    elif secs > 90:
        warn.append(f"릴스가 {secs:g}초라 너무 길어요 — '30초 안으로 장면을 줄여 줘'라고 요청")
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
    long = [i for i, b in enumerate(d["blocks"], 1) if len(b["text"]) > 20]
    if long:
        warn.append(f"장면 {long[0]} 자막이 길어요 (화면에서 읽기 어려움) — '자막을 모두 15자 안으로 줄여 줘'라고 요청")
    flat_all = d["title"] + subs + d.get("caption", "")
    marks = flat_all.count("[확인 필요")
    if marks:
        warn.append(f"[확인 필요] {marks}곳 — 내용을 알려 주며 고쳐 달라고 하거나 인스타에서 직접 고치기")
    flat = re.sub(r"\s", "", flat_all + " ".join(d["hashtags"]))
    banned = [w for w in BANNED if not (self_paid(info) and w in DENY)]
    for w in banned + CAUTION.get(info.get("분야", ""), []):
        if w in flat:
            warn.append(f"광고·과장으로 문제 될 수 있는 표현 '{w}' — '{w} 들어간 표현을 빼 줘'라고 요청")
    if info.get("유형") == "체험단" and not re.sub(r"\s", "", info.get("제공받은것") or ""):
        warn.append("'제공받은 것' 칸이 비어 표시 문구에 '서비스'로 들어가요 — 실제로 받은 것을 적어 주세요")
    if info.get("유형") == "쿠팡" and not d["link"]:
        warn.append("쿠팡 링크 칸이 비어 있어요")
    if info.get("유형", "제품리뷰") not in ("쿠팡", "내돈내산") and not d["notice"]:
        warn.append("광고 표시 문구가 없어요 — '제공받은 것' 칸을 채워 주세요")
    return warn


def check(draft, info):
    """체험단 가이드·필수 항목·위험 표현 검사. 빈 목록이면 통과. 문구는 프로그램 화면 이름으로."""
    if draft.get("kind") == "reels":
        return check_reels(draft, info)
    warn = []
    text = " ".join(b["text"] for b in draft["blocks"])
    photos = sum(m["kind"] == "사진" for m in used_media(draft))
    need = num(info.get("최소사진수"))
    if photos < need:
        warn.append(f"사진이 {photos}장이에요. 최소 {need}장 필요 — 사진을 더 넣어 주세요")
    chars = len(re.sub(r"\s", "", text))
    need = num(info.get("최소글자수"))
    if chars < need:
        warn.append(f"본문이 공백 제외 {chars}자예요. 최소 {need}자 필요 — 느낀 점을 더 적거나 '더 길게 써 줘'라고 요청")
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
    flat = re.sub(r"\s", "", draft["title"] + text + " ".join(draft["hashtags"]))
    banned = [w for w in BANNED if not (self_paid(info) and w in DENY)]
    for w in banned + CAUTION.get(info.get("분야", ""), []):
        if w in flat:
            warn.append(f"광고·과장으로 문제 될 수 있는 표현 '{w}' — '{w} 들어간 표현을 빼 줘'라고 요청")
    if info.get("유형") == "체험단" and not re.sub(r"\s", "", info.get("제공받은것") or ""):
        warn.append("'제공받은 것' 칸이 비어 표시 문구에 '서비스'로 들어가요 — 실제로 받은 것을 적어 주세요")
    if info.get("분야") == "맛집" and has_place(info) and not place_of(info):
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
        body += f"<p>위치: {escape(draft['place'])}</p>"
    if draft.get("map"):
        body += f"<p>네이버 지도: <a href='{escape(draft['map'])}'>{escape(draft['map'])}</a></p>"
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
        if b["media"]:
            i += 1
            out.append(f"[{draft['media'][b['media'] - 1]['kind']} {i:02d}]")
        if b["text"]:
            out += [b["text"], ""]
    if draft["link"]:
        out += [f"구매 링크: {draft['link']}", ""]
    if draft.get("place"):
        out += [f"위치: {draft['place']}", ""]
    if draft.get("map"):
        out += [f"네이버 지도: {draft['map']}", ""]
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


def read_settings():
    """(API 키, 모델). 키가 없으면 빈 문자열."""
    f = ROOT / "설정.txt"
    s = parse_settings(f.read_text(encoding="utf-8-sig")) if f.exists() else {}
    return s.get("API_KEY", ""), s.get("MODEL") or "gemini-flash-latest"


def write_settings(key, model):
    (ROOT / "설정.txt").write_text(f"API_KEY={key}\nMODEL={model}\n", encoding="utf-8")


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
    new = assemble(ai, info, draft["media"], fill_missing=False)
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
