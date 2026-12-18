"""블로그도우미 웹 버전. 화면은 static/index.html, 글쓰기 규칙·검사는 blog_draft.py 를 그대로 쓴다.

글·사진은 서버에 저장하지 않는다 (쓰는 기기의 브라우저에 보관). 서버는 제미나이 심부름만 한다.
내 PC 에서:  py server.py  → http://localhost:8000
Render 에서: render.yaml 참고 (환경변수 GEMINI_API_KEY, APP_PASSWORD)
"""
import hashlib
import hmac
import os
import re
import secrets
import sys
import threading
import time
import traceback
import uuid
from datetime import timedelta

from flask import redirect, Flask, jsonify, request, send_from_directory, session

import blog_draft as bd

_key, _model = bd.read_settings()  # 내 PC 에서는 설정.txt 를 그대로 쓴다
KEY = os.environ.get("GEMINI_API_KEY") or _key
MODEL = os.environ.get("GEMINI_MODEL") or _model
# ---------- AI 라우터 ----------
# 무료 한도는 '프로젝트(키) × 모델'마다 따로라(모델당 하루 약 20번), 한 키로 여러 모델을 차례로 쓴다.
# 빠르고 글이 좋은 순서 (2026-12-18 측정: 3-flash-preview 생각 낮게 13.6초, 3.6·3.7-flash 는 240초 넘게 무응답).
# 바꾸려면 Render 환경변수 GEMINI_MODELS 에 쉼표로 적는다.
MODELS = [m.strip() for m in os.environ.get("GEMINI_MODELS", "gemini-3-flash-preview,gemini-3.5-flash,gemini-flash-latest,"
          "gemini-3.8-flash,gemini-3.7-flash,gemini-3.6-flash,gemini-3.1-flash-lite,gemini-3.5-flash-lite,gemini-flash-lite-latest").split(",") if m.strip()]
MODELS += [MODEL] if MODEL not in MODELS else []
LITE = [m for m in MODELS if "lite" in m]
TEXT_MODELS = LITE + [m for m in MODELS if m not in LITE]   # 가이드 읽기는 가벼운 모델로 충분(3~5초)하고 초안용 한도를 아낀다
parked = {}   # 모델 → 다시 써 볼 시각. 한도가 찬 모델은 풀릴 때까지 건너뛴다 (메모리라 서버가 깨면 초기화, 그래도 1초 만에 다시 걸러짐)
PASSWORD = os.environ.get("APP_PASSWORD", "")
ON_RENDER = bool(os.environ.get("RENDER"))
if ON_RENDER and len(PASSWORD) < 8:  # 공개 주소에 잠금 없이(또는 쉬운 비밀번호로) 뜨는 일은 막는다
    sys.exit("APP_PASSWORD 환경변수에 8자 이상 비밀번호를 넣어 주세요 (Render → Environment).")
if ON_RENDER and not os.environ.get("SECRET_KEY"):  # 없으면 서버가 깰 때마다 로그인이 풀린다
    sys.exit("SECRET_KEY 환경변수가 없어요. Render → Environment 에서 Generate 로 만들어 주세요.")
TAG = hashlib.sha256(PASSWORD.encode()).hexdigest()[:16]  # 비밀번호를 바꾸면 모든 기기가 다시 로그인

app = Flask(__name__, static_folder="static", static_url_path="/static")
app.secret_key = os.environ.get("SECRET_KEY") or secrets.token_hex(32)
app.config.update(
    MAX_CONTENT_LENGTH=25_000_000,
    PERMANENT_SESSION_LIFETIME=timedelta(days=365),  # 한 번 들어오면 그 기기는 1년 기억
    SESSION_COOKIE_SAMESITE="Lax",
    SESSION_COOKIE_SECURE=ON_RENDER,
)

# ---------- 오래 걸리는 작업 (제미나이 보통 15~40초) ----------
# ponytail: 작업 목록은 메모리. 사람 1명·서버 1대(workers 1)라 충분. 여러 대로 늘리면 Redis 등으로.
jobs = {}
_local = threading.local()


class JobOut:
    """call_gemini 의 print("붐벼서 기다려요…")를 그 작업의 진행 메시지로 돌린다."""
    def __init__(self, real):
        self.real = real

    def write(self, s):
        job = getattr(_local, "job", None)
        if job is not None and s.strip():
            job["msg"] = s.strip()
        return self.real.write(s) if self.real else len(s)

    def flush(self):
        if self.real:
            self.real.flush()

    def __getattr__(self, name):  # encoding·isatty 같은 나머지는 원래 출력에 맡긴다
        return getattr(self.real, name)


sys.stdout = JobOut(sys.stdout)


def start(fn, *args):
    now = time.time()
    for k in [k for k, j in list(jobs.items()) if now - j["t"] > 3600]:
        jobs.pop(k, None)
    jid = uuid.uuid4().hex
    job = jobs[jid] = {"status": "run", "msg": "", "t": now}

    def run():
        _local.job = job
        try:
            job.update(status="done", result=fn(*args))
        except (RuntimeError, ValueError) as e:
            job.update(status="error", error=str(e))
        except Exception:
            traceback.print_exc(file=sys.__stderr__)
            job.update(status="error", error="알 수 없는 오류가 났어요. 잠시 뒤 다시 눌러 주세요.")

    threading.Thread(target=run, daemon=True).start()
    return jsonify(job=jid)


def ask_ai(parts, models=MODELS, timeout=60, budget=170):
    """모델을 차례로 써 본다. 한도·붐빔·무응답(timeout 초)이면 그 모델을 쉬게 두고 바로 다음으로. 전체 budget 초 안에 끝낸다."""
    t0, last = time.time(), None
    live = [m for m in models if parked.get(m, 0) <= t0]
    if not live:
        wait_s = min(parked[m] for m in models) - t0
        raise RuntimeError("제미나이가 붐벼요. 1~2분 뒤 다시 눌러 주세요." if wait_s < 300 else
                           "오늘 제미나이 무료 사용량을 모두 썼어요. 한국 시간 오후 5시 이후에 다시 해 주세요.")
    for i, m in enumerate(live):
        left = budget - (time.time() - t0)
        if left < 15:
            break
        try:
            return bd.call_gemini(KEY, m, parts, wait=0, tries=1, timeout=min(timeout, left), think="low")
        except bd.Busy as e:
            parked[m] = time.time() + e.retry
            last = e
        except RuntimeError as e:
            if "API 키" in str(e):
                raise RuntimeError("제미나이 키가 맞지 않아요. Render → Environment 의 GEMINI_API_KEY 를 확인해 주세요.")
            last = e
        if i < len(live) - 1:
            print("제미나이가 붐벼서 다른 모델로 바꿔 쓰고 있어요")
    raise last or RuntimeError("제미나이가 붐벼요. 1~2분 뒤 다시 눌러 주세요.")


def need_key():
    if not KEY:
        raise RuntimeError("서버에 제미나이 키(GEMINI_API_KEY)가 없어요. 배포 안내 3단계를 확인해 주세요.")


def media_meta(media):
    return [{"file": m.get("name") or f"{i}.jpg", "kind": "영상" if m.get("kind") == "영상" else "사진"}
            for i, m in enumerate(media, 1)]


def do_draft(info, media):
    if not media:
        raise ValueError("사진을 먼저 골라 주세요")
    need_key()
    meta = media_meta(media)
    parts = [{"text": bd.build_prompt(info, meta)}]
    for i, (m, mm) in enumerate(zip(media, meta), 1):
        parts.append({"text": f"미디어 {i} ({mm['kind']})" + ("" if m.get("b64") else " — 장면 이미지 없음, 앞뒤 사진과 맥락으로 설명")})
        if m.get("b64"):
            parts.append({"inline_data": {"mime_type": "image/jpeg", "data": m["b64"]}})
    print(f"사진·영상 {len(media)}개를 보고 {'릴스를 구성하는' if bd.reels(info) else '글을 쓰는'} 중이에요")
    draft = bd.assemble(ask_ai(parts), info, meta)
    warns = bd.check(draft, info)
    fixed = auto_fix(info, draft, warns)
    if fixed:   # 첫 초안은 [되돌리기]로 볼 수 있게 같이 보낸다
        return {"draft": fixed[0], "warns": fixed[1], "first": draft, "firstWarns": warns, "auto": fixed[2]}
    return {"draft": draft, "warns": warns}


ASK = re.compile(r"'([^']+)'라고 요청")
NO_AUTO = ("더 길게",)   # 길이는 작성자가 내용을 더 줘야 한다 (AI 가 채우면 지어내게 됨)


def auto_fix(info, draft, warns):
    """경고 중 버튼으로 고칠 수 있는 것(키워드·자막·표현)을 AI 가 한 번 자동으로 고친다. 나아졌을 때만 쓴다."""
    reqs = [m.group(1) for w in warns if (m := ASK.search(w)) and not any(x in m.group(1) for x in NO_AUTO)]
    if not reqs:
        return None
    print(f"고칠 것 {len(reqs)}건을 자동으로 고치는 중이에요")
    try:
        ai = ask_ai([{"text": bd.build_revise_prompt(info, draft, " / ".join(reqs))}], budget=120)
    except Exception as e:   # 고치기가 안 되면 첫 초안을 그대로 보여 준다
        print(f"자동 고치기는 건너뛰었어요 ({e})")
        return None
    new = bd.assemble(ai, info, draft["media"], fill_missing=False, kind=draft.get("kind") or "blog")
    new_w = bd.check(new, info)
    return (new, new_w, len(warns) - len(new_w)) if len(new_w) < len(warns) else None


def do_revise(info, draft, req):
    need_key()
    print("고칠 곳을 반영하는 중이에요")
    ai = ask_ai([{"text": bd.build_revise_prompt(info, draft, req)}], budget=120)
    new = bd.assemble(ai, info, draft["media"], fill_missing=False, kind=draft.get("kind") or "blog")   # 블로그·릴스는 처음 만든 대로
    return {"draft": new, "warns": bd.check(new, info)}


GUIDE_KEYS = ["플랫폼", "분야", "대상", "소개", "제공받은것", "필수키워드", "필수해시태그", "최소사진수", "최소글자수", "지도",
              "마감일", "키워드횟수", "제목키워드", "영상필수", "금지사항", "계정태그"]


def do_guide(text):
    need_key()
    print("가이드를 읽는 중이에요")
    prompt = f"""아래는 블로그 체험단·리뷰 캠페인 화면(업체 소개·제공 내역·가이드)을 복사한 글이다. 다음 항목을 찾아 JSON 하나로만 답하라.
글에 없는 항목은 빈 문자열로 둔다. 추측해서 채우지 않는다.
{{"플랫폼": "사이트 이름. 리뷰노트·레뷰·디너의여왕·리뷰플레이스·서울오빠·강남맛집·미블·링블·태그바이·투잡커넥트 중 하나면 그 표기 그대로", "분야": "맛집·가전·뷰티·육아 중 하나, 애매하면 빈 문자열",
"대상": "가게·제품 이름", "소개": "업체·제품 소개, 대표 메뉴·특징, 꼭 강조해 달라는 점. 글에 적힌 사실만 3~5문장", "제공받은것": "제공 내역 (예: 2인 식사권, 제품 1개)", "필수키워드": "쉼표로 구분",
"필수해시태그": "#을 붙여 공백으로 구분", "최소사진수": "숫자만", "최소글자수": "숫자만", "지도": "가게 주소",
"마감일": "리뷰 등록 마감일, YYYY-MM-DD (연도가 없으면 {time.strftime('%Y')}년, 이미 지난 날이면 다음 해)",
"키워드횟수": "본문에 키워드를 최소 몇 번 넣으라는 조건이 있으면 숫자만", "제목키워드": "제목에 꼭 넣으라는 키워드, 쉼표로 구분",
"영상필수": "동영상 첨부가 필수면 '예', 아니면 빈 문자열", "금지사항": "쓰지 말라는 표현·내용·주의사항을 한 줄로 요약", "계정태그": "인스타에 태그하라는 업체 계정, @로 시작, 공백으로 구분"}}

[가이드]
{text[:15000]}"""
    ai = ask_ai([{"text": prompt}], TEXT_MODELS, timeout=40, budget=60)
    out = {k: str(ai.get(k) or "").strip() for k in GUIDE_KEYS}
    if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", out["마감일"]):  # 날짜 칸에 못 넣는 값은 버린다
        out["마감일"] = ""
    return out


# ---------- 주소 ----------

@app.before_request
def gate():
    if PASSWORD and request.path.startswith("/api/") and request.path != "/api/login" and session.get("ok") != TAG:
        return jsonify(error="login"), 401


@app.errorhandler(413)
def too_big(_):
    return jsonify(error="사진이 너무 많아요. 30장 이하로 줄여 주세요."), 413


@app.get("/")
def index():
    return send_from_directory(app.static_folder, "index.html")


@app.get("/guide")
def guide():
    return send_from_directory(app.static_folder, "guide.html")


# 폰 갤러리 [공유] → 블로그도우미: 보통은 서비스워커(sw.js)가 받는다. 서비스워커가 아직 없을 때(처음)만 여기로 온다.
@app.get("/sw.js")
def service_worker():
    return send_from_directory(app.static_folder, "sw.js", mimetype="text/javascript", max_age=0)


@app.post("/share-target")
def share_fallback():
    return redirect("/?share=nosw", 303)


@app.get("/manifest.webmanifest")
def manifest():
    return send_from_directory(app.static_folder, "manifest.webmanifest", mimetype="application/manifest+json")


# 안드로이드 앱(TWA)이 주소창 없이 열리려면 이 사이트가 그 앱을 믿는다고 알려야 한다.
# 지문은 앱에 서명한 열쇠(이 PC의 debug.keystore)의 SHA256. 다른 PC에서 앱을 다시 만들면 여기도 바꿔야 한다.
ANDROID_APP = "com.blogdoumi.app"
ANDROID_SHA256 = "A4:98:4E:F6:8E:7F:87:F1:CA:F8:97:B1:E4:55:2D:9C:4A:0E:EF:F7:63:61:DC:E3:F5:38:AA:94:2F:C4:3A:82"


@app.get("/.well-known/assetlinks.json")
def assetlinks():
    return jsonify([{"relation": ["delegate_permission/common.handle_all_urls"],
                     "target": {"namespace": "android_app", "package_name": ANDROID_APP,
                                "sha256_cert_fingerprints": [ANDROID_SHA256]}}])


fails = []  # 틀린 시각. 10분에 10번 틀리면 모두 잠근다 (이미 들어온 기기는 쿠키로 계속 쓸 수 있음)


@app.post("/api/login")
def login():
    now = time.time()
    fails[:] = [t for t in fails if now - t < 600]
    if len(fails) >= 10:
        return jsonify(error="비밀번호를 여러 번 틀렸어요. 10분 뒤 다시 해 주세요."), 429
    pw = str((request.get_json(silent=True) or {}).get("password", ""))
    if not PASSWORD or hmac.compare_digest(pw.encode(), PASSWORD.encode()):
        session.permanent = True
        session["ok"] = TAG
        return jsonify(ok=True)
    fails.append(now)
    return jsonify(error="비밀번호가 맞지 않아요"), 401


@app.get("/api/me")
def me():
    return jsonify(ok=True, key=bool(KEY))


@app.post("/api/draft")
def api_draft():
    j = request.get_json()
    return start(do_draft, j.get("info") or {}, j.get("media") or [])


@app.post("/api/revise")
def api_revise():
    j = request.get_json()
    req = str(j.get("request", "")).strip()
    if not req or not j.get("draft"):
        return jsonify(error="고칠 점을 적어 주세요"), 400
    return start(do_revise, j.get("info") or {}, j["draft"], req)


@app.post("/api/guide")
def api_guide():
    text = str((request.get_json() or {}).get("text", "")).strip()
    if len(text) < 10:
        return jsonify(error="가이드 글을 붙여넣어 주세요"), 400
    return start(do_guide, text)


@app.post("/api/check")
def api_check():
    """정보를 고쳤거나 문단·사진을 직접 뺐을 때: 표시 문구·링크·해시태그를 다시 맞추고 다시 검사 (AI 안 씀)."""
    j = request.get_json()
    info, d = j.get("info") or {}, j["draft"]
    new = bd.assemble(d, info, d["media"], fill_missing=False, kind=d.get("kind") or "blog")   # 초안을 만든 채널 그대로
    return jsonify(draft=new, warns=bd.check(new, info))


@app.get("/api/job/<jid>")
def api_job(jid):
    job = jobs.get(jid)
    if not job:
        return jsonify(status="error", error="작업을 찾지 못했어요 (서버가 다시 켜졌을 수 있어요). 다시 눌러 주세요."), 404
    return jsonify({k: v for k, v in job.items() if k != "t"} | {"elapsed": int(time.time() - job["t"])})


if __name__ == "__main__":
    if not PASSWORD:
        print("비밀번호 없이 켜요 (내 PC 전용). 다른 기기에서 쓰려면 Render 에 올려 주세요.")
    app.run(host="127.0.0.1", port=int(os.environ.get("PORT", 8000)), threaded=True)
