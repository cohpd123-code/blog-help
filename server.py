"""블로그도우미 웹 버전. 화면은 static/index.html, 글쓰기 규칙·검사는 blog_draft.py 를 그대로 쓴다.

이 서버는 글·사진을 저장하지 않고 제미나이(다 차면 Mistral·Groq·OpenRouter) 심부름만 한다. 글은 쓰는 기기에 보관되고, 로그인하면 기기가
사용자의 수파베이스(글 + 줄인 사진, 동기화설계안_V01.md)와 직접 주고받는다 — 이 서버를 거치지 않는다.
이 서버는 수파베이스 주소·공개 키를 화면에 알려 주고, AI 요청 때 수파베이스 로그인(승인된 회원)을 확인할 뿐이다.
내 PC 에서:  py server.py  → http://localhost:8000
Render 에서: render.yaml 참고 (환경변수 GEMINI_API_KEY, APP_PASSWORD, 선택: NAVER_CLIENT_ID·NAVER_CLIENT_SECRET,
             SUPABASE_URL·SUPABASE_PUBLISHABLE_KEY — 없으면 동기화·회원 기능만 꺼진다)
"""
import base64
import glob
import hashlib
import hmac
import io
import os
import re
import json
import math
import secrets
import subprocess
import sys
import tempfile
import threading
import time
import traceback
import urllib.error
import urllib.parse
import urllib.request
import uuid
import wave
from concurrent.futures import FIRST_COMPLETED, ThreadPoolExecutor, wait
from datetime import timedelta

from flask import abort, redirect, Flask, jsonify, request, send_from_directory, session

import blog_draft as bd

_key, _model = bd.read_settings()  # 내 PC 에서는 설정.txt 를 그대로 쓴다
KEY = os.environ.get("GEMINI_API_KEY") or _key
# 네이버 검색 API(지역) — 주소 칸이 비면 가게 이름으로 주소를 찾아 채운다. 무료 하루 25,000번. 없으면 이 기능만 꺼진다.
NAVER_ID = os.environ.get("NAVER_CLIENT_ID") or bd.settings().get("NAVER_CLIENT_ID", "")
NAVER_SECRET = os.environ.get("NAVER_CLIENT_SECRET") or bd.settings().get("NAVER_CLIENT_SECRET", "")
MODEL = os.environ.get("GEMINI_MODEL") or _model
# 기기 간 동기화 (수파베이스). 공개 키(sb_publishable_)만 둔다 — 비밀 키는 GitHub 비밀값(봇)에만.
SB_URL = (os.environ.get("SUPABASE_URL") or bd.settings().get("SUPABASE_URL", "")).rstrip("/")
SB_KEY = os.environ.get("SUPABASE_PUBLISHABLE_KEY") or bd.settings().get("SUPABASE_PUBLISHABLE_KEY", "")
SYNC = {"url": SB_URL, "key": SB_KEY} if SB_URL.startswith("https://") and SB_KEY.startswith("sb_publishable_") else None
# ---------- AI 라우터 ----------
# 무료 한도는 '프로젝트(키) × 모델'마다 따로라(모델당 하루 약 20번), 한 키로 여러 모델을 차례로 쓴다.
# 빠르고 글이 좋은 순서 (2026-12-18 측정: 3-flash-preview 생각 낮게 13.6초. 3.6·3.7-flash 는 240초 넘게 무응답이라 2026-12-19 목록에서 뺌).
# 바꾸려면 Render 환경변수 GEMINI_MODELS 에 쉼표로 적는다.
MODELS = [m.strip() for m in os.environ.get("GEMINI_MODELS", "gemini-3-flash-preview,gemini-3.5-flash,gemini-flash-latest,"
          "gemini-3.8-flash,gemini-3.1-flash-lite,gemini-3.5-flash-lite,gemini-flash-lite-latest").split(",") if m.strip()]
MODELS += [MODEL] if MODEL not in MODELS else []
LITE = [m for m in MODELS if "lite" in m]
TEXT_MODELS = LITE + [m for m in MODELS if m not in LITE]   # 가이드 읽기·릴스는 가벼운 모델로 충분(3~7초)하고 블로그 초안용 한도를 아낀다
# 릴스(장면 자막·짧은 캡션)는 가벼운 모델 먼저: 2026-12-19 이치란 4장 실측 3~7초, 경고 0 (블로그 모델은 15~40초+자동 고치기로 폰에서 1분 넘음)
# 제미나이가 다 찼을 때 넘어갈 무료 AI (2026-12-20 사용자 결정, `무료AI추가_가입안내_V01.md`). 키가 있는 곳만 켜진다.
# 이름은 "곳:모델". 사진을 읽는 모델만 초안(MODELS)에, 나머지는 글만 쓰는 작업(TEXT_MODELS)에. 한국어는 제미나이가 나아서 늘 뒤에 둔다.
# 딥시크·그록(xAI)은 미리 충전해야 해서(0원 원칙) 넣지 않음. 모델을 바꾸려면 환경변수 MISTRAL_MODELS 등에 쉼표로.
def _key(name):
    return os.environ.get(name) or bd.settings().get(name, "")
EXTRA = {   # 곳 → (주소, 키)
    "groq": ("https://api.groq.com/openai/v1", _key("GROQ_API_KEY")),            # 하루 약 1,000번, 사진 못 읽음
    "mistral": ("https://api.mistral.ai/v1", _key("MISTRAL_API_KEY")),           # 사진 읽음, 전화번호 인증
    "openrouter": ("https://openrouter.ai/api/v1", _key("OPENROUTER_API_KEY")),  # 무료 모델 모두 합쳐 하루 50번
}
def _names(p, default):
    mine = os.environ.get(p.upper() + "_MODELS")
    return [f"{p}:{m.strip()}" for m in (mine.split(",") if mine else default) if m.strip()] if EXTRA[p][1] else []
OR_FREE = ["google/gemma-4-31b-it:free", "openrouter/free"]   # 사진 읽는 무료 모델 (2026-12-20 /api/v1/models 확인)
MODELS += _names("mistral", ["mistral-medium-latest"]) + _names("openrouter", OR_FREE)
TEXT_MODELS += _names("groq", ["openai/gpt-oss-120b"]) + _names("mistral", ["mistral-small-latest", "mistral-medium-latest"]) + _names("openrouter", OR_FREE)
BLOG = [m for m in MODELS if m not in LITE]   # 블로그는 글 잘 쓰는 모델만 (가벼운 모델은 짧게 써서, 평가 V02 1단계). 예비 AI 는 뒤에 그대로
models_for = lambda kind: TEXT_MODELS if kind == "reels" else BLOG
SAY_MODELS = sorted(TEXT_MODELS, key=lambda m: m != "gemini-3.8-flash")   # 음성 대본: 이 모델이 4초에 한 번에 통과했고 가벼운 모델은 지어낸 말·짧은 말이 많아 다시 써야 했다 (실측 2026-12-30). 블로그는 이 모델을 맨 뒤에 써서 한도가 안 겹친다
SEES = [m for m in TEXT_MODELS if not m.startswith("groq:")]   # 사진을 보내는 릴스 초안: 사진 못 읽는 Groq 로는 사진을 보내지 않는다 (평가 V03 P0-7)
parked = {}   # 모델 → 다시 써 볼 시각. 한도가 찬 모델은 풀릴 때까지 건너뛴다 (메모리라 서버가 깨면 초기화, 그래도 1초 만에 다시 걸러짐)
MIN_APP = {"android": 20, "ios": 13}   # 서버 /api/* 모양을 바꿔 예전 앱이 깨질 때만 올린다 (4.5 = 안드로이드 20·아이폰 13: 예전 앱이 영상 사본 표시 vr 을 지움)
PASSWORD = os.environ.get("APP_PASSWORD", "")
ON_RENDER = bool(os.environ.get("RENDER"))
if ON_RENDER and len(PASSWORD) < 8:  # 공개 주소에 잠금 없이(또는 쉬운 비밀번호로) 뜨는 일은 막는다
    sys.exit("APP_PASSWORD 환경변수에 8자 이상 비밀번호를 넣어 주세요 (Render → Environment).")
if ON_RENDER and not os.environ.get("SECRET_KEY"):  # 없으면 서버가 깰 때마다 로그인이 풀린다
    sys.exit("SECRET_KEY 환경변수가 없어요. Render → Environment 에서 Generate 로 만들어 주세요.")
app = Flask(__name__, static_folder="static", static_url_path="/static")
app.secret_key = os.environ.get("SECRET_KEY") or secrets.token_hex(32)
# 로그인 표식. 비밀번호를 바꾸면 모든 기기가 다시 로그인. 쿠키는 서명만 되고 암호화되지 않아서
# 비밀번호 해시를 그대로 넣지 않고 SECRET_KEY 로 감싼다 (쿠키를 훔쳐도 비밀번호를 거꾸로 풀 수 없게)
TAG = hmac.new(app.secret_key.encode(), PASSWORD.encode(), hashlib.sha256).hexdigest()[:32]
app.config.update(
    MAX_CONTENT_LENGTH=80_000_000,   # 릴스 영상(30초 약 25MB)까지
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


def sweep():   # 끝난 작업 결과는 1시간 뒤 지운다 (개인정보 처리방침과 같게). 새 작업이 없어도 지워지게 모든 요청에서 부른다 (tidy_up)
    now = time.time()
    for k in [k for k, j in list(jobs.items()) if now - j["t"] > 3600]:
        jobs.pop(k, None)


def start(fn, *args):
    sweep()
    now = time.time()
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


def call_model(m, parts, timeout):
    p, _, name = m.partition(":")   # 제미나이 이름엔 ':' 가 없다 (OpenRouter 는 'openrouter:google/…:free')
    if p in EXTRA:
        base, key = EXTRA[p]
        ai = bd.call_chat(base, key, name, parts, timeout=timeout, deny_training=p == "openrouter")
    else:
        ai = bd.call_gemini(KEY, m, parts, wait=0, tries=1, timeout=timeout, think="low")
    ai["_m"] = m
    return ai


def tag(draft, ai, warns=None):
    """초안에 쓴 모델 이름을 남긴다 (고른 이름 → 실제로 답한 이름이 다르면 함께). 가벼운·예비 모델이 쓴 블로그 글이면 알린다."""
    m, v = ai.get("_m", ""), ai.get("_v", "")
    draft["model"] = m if not v or v in m else f"{m} → {v}"
    if warns is not None and draft.get("kind") != "reels" and (":" in m or m in LITE):   # 예비 AI(곳:모델)나 가벼운 모델
        warns.append(SPARE + " 예비 AI 로 썼어요. 짧거나 덜 자세할 수 있어요 (무료 한도가 풀리는 오후 5시 뒤 새로 만들면 더 나아요)")
    return draft


def ask_ai(parts, models=MODELS, timeout=60, budget=170, hedge=25):
    """모델을 차례로 써 본다. 한도·붐빔이면 그 모델을 쉬게 두고 다음으로. 전체 budget 초 안에 끝낸다.
    한 모델이 hedge 초 넘게 답이 없으면 다음 모델에도 함께 물어보고 먼저 온 답을 쓴다 (최대 2개 동시).
    느린 모델 하나를 60초 기다렸다가 처음부터 다시 시작하던 낭비를 줄인다."""
    t0, last = time.time(), None
    live = [m for m in models if parked.get(m, 0) <= t0]
    if not live:
        wait_s = min(parked[m] for m in models) - t0
        raise RuntimeError("제미나이가 붐벼요. 1~2분 뒤 다시 눌러 주세요." if wait_s < 300 else
                           "오늘 제미나이 무료 사용량을 모두 썼어요. 한국 시간 오후 5시 이후에 다시 해 주세요.")
    todo, running = iter(live), {}
    pool = ThreadPoolExecutor(max_workers=2)

    def start():
        left = budget - (time.time() - t0)
        m = next(todo, None) if left >= 15 else None
        if m:
            running[pool.submit(call_model, m, parts, min(timeout, left))] = m
        return bool(m)

    start()
    try:
        while running:
            left = budget - (time.time() - t0)
            if left <= 0:
                break
            done, _ = wait(running, timeout=min(hedge, left), return_when=FIRST_COMPLETED)
            if not done:   # 답이 늦다 → 다음 모델에도 함께 물어본다
                if len(running) < 2 and start():
                    print("제미나이 답이 늦어 다른 모델에도 함께 물어보는 중이에요")
                continue
            for f in done:
                m = running.pop(f)
                try:
                    return f.result()
                except bd.Busy as e:
                    parked[m] = time.time() + e.retry
                    last = e
                except RuntimeError as e:
                    if "API 키" in str(e):
                        raise RuntimeError("제미나이 키가 맞지 않아요. Render → Environment 의 GEMINI_API_KEY 를 확인해 주세요.")
                    last = e
            if len(running) < 2 and start():
                print("제미나이가 붐벼서 다른 모델로 바꿔 쓰고 있어요")
    finally:
        pool.shutdown(wait=False, cancel_futures=True)   # 늦게 오는 답은 버린다 (그 스레드는 제 시간 제한에 끝남)
    raise last or RuntimeError("제미나이가 붐벼요. 1~2분 뒤 다시 눌러 주세요.")

def need_key():
    if not KEY:
        raise RuntimeError("서버에 제미나이 키(GEMINI_API_KEY)가 없어요. 배포 안내 3단계를 확인해 주세요.")


def media_meta(media):
    out = []
    for i, m in enumerate(media, 1):
        mm = {"file": m.get("name") or f"{i}.jpg", "kind": "영상" if m.get("kind") == "영상" else "사진"}
        try:   # 영상 길이(초): 릴스가 구간을 자를 때 끝을 넘지 않게 (릴스영상고도화_V01)
            if mm["kind"] == "영상" and 0 < float(m.get("dur") or 0) < 3600:
                mm["dur"] = round(float(m["dur"]), 1)
                if m.get("lo") is True:
                    mm["lo"] = True   # 짧은 변 720 미만: 훅에 쓰지 않게
        except (TypeError, ValueError):
            pass
        if not m.get("b64") and not m.get("sheet"):
            mm["blind"] = True   # 기기가 그림을 한 장도 못 읽음 → 릴스 장면으로 쓰지 않는다 (까만 장면이 됨)
        out.append(mm)
    return out


def naver_local(q):
    """네이버 지역 검색 결과 목록 (최대 5개). 키가 없거나 실패하면 [] — 주소 채우기는 덤이라 초안은 그대로 만든다."""
    if not (NAVER_ID and NAVER_SECRET):
        return []
    # 2026-07-31 부터 새 키는 NAVER API HUB(네이버 클라우드)에서만 발급 → 주소·헤더가 예전 openapi.naver.com 과 다르다
    req = urllib.request.Request("https://naverapihub.apigw.ntruss.com/search/v1/local?display=5&query=" + urllib.parse.quote(q),
                                 headers={"X-NCP-APIGW-API-KEY-ID": NAVER_ID, "X-NCP-APIGW-API-KEY": NAVER_SECRET})
    try:
        with urllib.request.urlopen(req, timeout=5) as r:
            return json.loads(r.read()).get("items", [])
    except Exception as e:
        print("네이버 주소 찾기 실패:", type(e).__name__)
        return []


def fill_address(info):
    """주소 칸이 빈 국내 장소 글이면 가게 이름으로 네이버에서 주소를 찾아 info 에 넣는다. 넣은 주소(없으면 '')."""
    if not bd.needs_address(info):
        return ""
    addr = bd.pick_address(info["대상"], naver_local(info["대상"].strip()))
    if addr:
        info["지도"] = addr
        print("네이버에서 주소를 찾아 넣었어요")
    return addr


def do_draft(info, media):
    if not media:
        raise ValueError("사진을 먼저 골라 주세요")
    need_key()
    filled = fill_address(info)   # 초안의 📍 위치 줄에 들어가고, 화면은 이 값을 주소 칸에 저장한다
    meta = media_meta(media)
    parts = [{"text": bd.build_prompt(info, meta)}]
    reel = bd.reels(info)
    for i, (m, mm) in enumerate(zip(media, meta), 1):
        if reel and m.get("sheet") and mm.get("dur"):   # 릴스는 영상 전체 장면 모음을 보고 좋은 구간을 고른다
            parts.append({"text": f"미디어 {i} (영상 {mm['dur']:g}초) — 장면 모음: 칸 왼쪽 위 노란 숫자가 그 칸의 시각(초), 왼쪽→오른쪽·위→아래 순서"})
            parts.append({"inline_data": {"mime_type": "image/jpeg", "data": m["sheet"]}})
            continue
        parts.append({"text": f"미디어 {i} ({mm['kind']})" + ("" if m.get("b64") else " — 장면 이미지 없음, 앞뒤 사진과 맥락으로 설명")})
        if m.get("b64"):
            parts.append({"inline_data": {"mime_type": "image/jpeg", "data": m["b64"]}})
    print(f"사진·영상 {len(media)}개를 보고 {'릴스를 구성하는' if reel else '글을 쓰는'} 중이에요")
    t0 = time.time()
    vids = reel and any(m.get("dur") for m in meta)   # 영상 장면 모음은 글 잘 쓰는 모델이 더 잘 읽는다 (릴스 회의 2026-12-20)
    ai = ask_ai(parts, MODELS if vids else SEES if reel else BLOG)
    draft = bd.soften(bd.assemble(ai, info, meta), info)
    warns = bd.check(draft, info)
    tag(draft, ai, warns)   # 예비 AI 알림을 먼저 붙여야 자동 고친 글에도 남는다 (평가 V03)
    took = time.time() - t0
    fixed = auto_fix(info, draft, warns, [] if reel else parts[1:]) if took < AUTO_FIX_WITHIN else None
    print(f"걸린 시간: 초안 {took:.0f}초 + 자동 고치기 {time.time() - t0 - took:.0f}초 · 모델 {draft['model']}{' / ' + fixed[0]['model'] if fixed else ''}", file=sys.__stdout__, flush=True)   # 서버 기록에만 (화면 진행 안내는 그대로)
    if fixed is None and draft.get("kind") != "reels":
        warns.append(NOT_CHECKED)
    if fixed:   # 첫 초안은 [되돌리기]로 볼 수 있게 같이 보낸다
        return {"draft": fixed[0], "warns": fixed[1], "first": draft, "firstWarns": warns, "auto": fixed[2], **({"filled": filled} if filled else {})}
    return {"draft": draft, "warns": warns, **({"filled": filled} if filled else {})}


ASK = re.compile(r"'([^']+)'라고 요청")
AUTO_FIX_WITHIN = 60   # 첫 초안이 이보다 오래 걸렸으면 자동 고치기를 건너뛴다 (고칠 것 버튼으로 직접 고치면 됨)
NO_AUTO = ("더 길게",)   # 길이는 작성자가 내용을 더 줘야 한다 (AI 가 채우면 지어내게 됨)


def live_models(models=MODELS):
    now = time.time()
    return [m for m in models if parked.get(m, 0) <= now]


def auto_fix(info, draft, warns, photos=()):
    """photos: 초안 때 보낸 사진. 블로그는 다시 보면서 사진과 글의 짝까지 고친다 (예전엔 사진 없이 고쳐 어긋난 짝을 못 알아봤음).
    경고 중 버튼으로 고칠 수 있는 것(키워드·자막·표현)을 AI 가 한 번 자동으로 고친다. 나아졌을 때만 쓴다."""
    reqs = [m.group(1) for w in warns if (m := ASK.search(w)) and not any(x in m.group(1) for x in NO_AUTO)]
    if not reqs and draft.get("kind") == "reels":   # 블로그는 경고가 없어도 '지어내지 말기'를 한 번 돌린다 (낱말 목록 밖 지어냄, 평가 V02 약속·V03 P0-5)
        return None
    live = live_models(models_for(draft.get("kind")))
    if len([m for m in live if ":" not in m]) <= 2 and not (live and info.get("유형") == "체험단"):   # 제미나이(예비 AI 는 빼고) 한도가 거의 찼으면 다음 초안 몫을 남긴다 (PRD F-03). 대가를 받은 체험단 글은 그래도 점검한다 (평가 V04)
        print("남은 무료 한도가 적어 자동 고치기는 건너뛰었어요")
        return None
    if photos:
        reqs.insert(0, bd.LOOK)
    reqs.append(bd.NO_MADEUP)   # 고치는 김에 근거 없는 문장도 뺀다 (AI 호출은 그대로 1번, 토론 T2)
    print(f"고칠 것 {len(reqs)}건을 자동으로 고치는 중이에요")
    try:
        ai = ask_ai([{"text": bd.build_revise_prompt(info, draft, " / ".join(reqs), look=bool(photos))}, *photos], models_for(draft.get("kind")), budget=60)
        new = tag(bd.soften(bd.assemble(bd.carry(ai, draft, " / ".join(reqs), info), info, draft["media"], fill_missing=False, kind=draft.get("kind") or "blog"), info), ai)
        if new.get("kind") == "reels" and new["blocks"]:   # 고친 마무리가 앞 자막의 되풀이면 작성자가 적은 가격으로
            bd.pot_up(new["blocks"], bd.seen(new))   # 고치면서 장면을 되살리거나 옮겨도 음식 전체는 셋째 안에
            new["outro"] = bd.fresh(new["blocks"], None, {}, info, new["blocks"][-1]["text"]) or new.get("outro", "")
        new_w = bd.check(new, info) + [w for w in warns if w.startswith(SPARE)]   # 예비 AI 가 쓴 글이라는 알림은 고친 뒤에도 남긴다
    except Exception as e:   # 고치기가 안 되거나 답 모양이 틀리면 첫 초안을 그대로 보여 준다 (예전엔 모양이 틀리면 첫 초안까지 잃었음)
        print(f"자동 고치기는 건너뛰었어요 ({e})")
        return None
    blog = draft.get("kind") != "reels"
    off = len(bd.apart(new)) - len(bd.apart(draft)) if blog else 0   # 사진과 어긋난 문단이 늘었나(+) 줄었나(-)
    better = made(new_w) < made(warns) or off < 0   # 지어낸 말이 줄었으면 이모지 같은 작은 경고가 하나 늘어도 받는다
    # 릴스: 영상으로 연 첫 장면을 고치다가 사진으로 되돌리면 받지 않는다
    photo1 = lambda d: d["media"][d["blocks"][0]["media"] - 1]["kind"] == "사진"
    if lost(draft, new) or off > 0 or (not blog and photo1(new) and not photo1(draft)) or (blog and bd.mixed(draft, new)) or made(new_w) > made(warns) or (not better and len(rest(new_w)) > len(rest(warns))) or must(new_w) - must(warns):
        print("고친 글이 처음 글보다 나빠서 처음 글을 그대로 써요")
        return False   # 지어낸 말·다른 경고가 늘거나, 사진·글이 빠지거나, 사진과 설명의 짝이 바뀌거나, 가이드 조건(키워드·최소 글자)이 새로 깨지면 받지 않는다 (평가 V04 P0-3)
    return new, new_w, max(0, len(warns) - len(new_w))


def lost(old, new):
    """고치다가 사진이 빠졌거나 글이 많이 줄었는지. 릴스는 장면·자막을 줄이는 것이 고치기의 일이라 비었는지와 너무 짧아졌는지만 본다."""
    if new.get("kind") == "reels":   # 2026-12-28 실제 AI: 지어낸 말을 빼라니 장면째 지워 16.5초 → 5초 (지어낸 말은 줄어서 받아들였음)
        secs = lambda d: sum(b.get("sec", 2) for b in d["blocks"])
        return not new["blocks"] or not new["title"].strip() or secs(new) < min(bd.REEL_MIN, secs(old) * .8)
    pics = lambda d: {b["media"] for b in d["blocks"] if b["media"]}
    size = lambda d: len(re.sub(r"\s", "", "".join(b["text"] for b in d["blocks"])))
    return bool(pics(old) - pics(new)) or not new["title"].strip() or size(new) < size(old) * .7


NOT_CHECKED = "AI 한도나 시간이 모자라 지어낸 내용 자동 점검을 못 했어요 — '느낀 점에 없는 맛·경험은 빼 줘'라고 요청"
must = lambda ws: {re.sub(r"\d+", "", w) for w in ws if "필수 키워드" in w or "최소" in w or w.startswith("제목에 '")}   # 가이드 조건 경고 (숫자는 빼고 비교)


SPARE = "지금 글 잘 쓰는 제미나이가 쉬고 있어"
made = lambda ws: sum(len(m.group(1).split("·")) for w in ws if (m := re.match(r"'([^']+)' 은 작성자가 말하지 않은", w)))   # 지어낸 낱말 수
rest = lambda ws: [w for w in ws if "작성자가 말하지 않은" not in w and "짧은 편" not in w]


def do_revise(info, draft, req):
    need_key()
    print("고칠 곳을 반영하는 중이에요")
    ai = ask_ai([{"text": bd.build_revise_prompt(info, draft, req)}], models_for(draft.get("kind")), budget=120)
    new = tag(bd.assemble(bd.carry(ai, draft, req), info, draft["media"], fill_missing=False, kind=draft.get("kind") or "blog"), ai)   # 블로그·릴스는 처음 만든 대로
    if draft.get("kind") != "reels" and not re.search(r"사진|짝|맞바|뒤바", req) and bd.mixed(draft, new):   # AI 가 문단 번호를 새로 매겨 사진이 밀린 글 (평가 V05 P0-2). 사진을 바꿔 달라는 요청은 그대로
        raise RuntimeError("AI 가 사진과 글의 짝을 헷갈려서 고치지 않았어요. 다시 눌러 주세요.")
    return {"draft": new, "warns": bd.check(new, info)}


GUIDE_KEYS = ["플랫폼", "분야", "대상", "소개", "제공받은것", "필수키워드", "필수해시태그", "최소사진수", "최소글자수", "지도",
              "마감일", "키워드횟수", "제목키워드", "영상필수", "금지사항", "계정태그", "필수첨부"]


def do_guide(text):
    need_key()
    print("가이드를 읽는 중이에요")
    prompt = f"""아래는 블로그 체험단·리뷰 캠페인 화면(업체 소개·제공 내역·가이드)을 복사한 글이다. 다음 항목을 찾아 JSON 하나로만 답하라.
글에 없는 항목은 빈 문자열로 둔다. 추측해서 채우지 않는다.
{{"플랫폼": "사이트 이름. 리뷰노트·레뷰·디너의여왕·리뷰플레이스·서울오빠·강남맛집·미블·링블·태그바이·투잡커넥트 중 하나면 그 표기 그대로", "분야": "맛집 / 카페·디저트 / 아기랑 맛집 / 아이랑 갈 곳 / 육아템 / 육아 일상 / 제품 / 뷰티 / 다이빙 / 골프 중 하나 (그 표기 그대로, 가전·생활용품은 제품, 아이 용품은 육아템), 애매하면 빈 문자열",
"대상": "가게·제품 이름", "소개": "업체·제품 소개, 대표 메뉴·특징, 꼭 강조해 달라는 점. 글에 적힌 사실만 3~5문장", "제공받은것": "제공 내역 (예: 2인 식사권, 제품 1개)", "필수키워드": "쉼표로 구분",
"필수해시태그": "#을 붙여 공백으로 구분", "최소사진수": "숫자만", "최소글자수": "숫자만", "지도": "가게 주소",
"마감일": "리뷰 등록 마감일, YYYY-MM-DD (연도가 없으면 {time.strftime('%Y')}년, 이미 지난 날이면 다음 해)",
"키워드횟수": "본문에 키워드를 최소 몇 번 넣으라는 조건이 있으면 숫자만", "제목키워드": "제목에 꼭 넣으라는 키워드, 쉼표로 구분",
"영상필수": "동영상 첨부가 필수면 '예', 아니면 빈 문자열", "필수첨부": "글에 꼭 넣으라는 첨부물(지도·배너·업체 링크·동영상·GIF 등)을 짧은 이름으로 쉼표로 구분 (예: 지도, 배너). 없으면 빈 문자열", "금지사항": "쓰지 말라는 표현·내용·주의사항을 한 줄로 요약", "계정태그": "인스타에 태그하라는 업체 계정, @로 시작, 공백으로 구분"}}

[가이드]
{text[:15000]}"""
    ai = ask_ai([{"text": prompt}], TEXT_MODELS, timeout=40, budget=60)
    out = {k: str(ai.get(k) or "").strip() for k in GUIDE_KEYS}
    if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", out["마감일"]):  # 날짜 칸에 못 넣는 값은 버린다
        out["마감일"] = ""
    return out


# ---------- 인스타 릴스 바로 올리기 (공식 API · 'Instagram 로그인' 방식, 페이스북 페이지 없이) ----------
# 근거: 인스타자동등록안_V01.md. 토큰은 서버에 두지 않고 기기가 보관해 요청마다 보낸다 (60일짜리, 기기가 7일마다 연장).
# 인스타가 영상을 '공개 주소'에서 직접 가져가므로 Render 처럼 인터넷 주소가 있는 서버에서만 된다.
IG = "https://graph.instagram.com/v27.0"
# 2026~ 새 앱은 'Instagram 로그인' 대신 '통합 로그인'만 된다: 비즈니스 시스템 사용자 토큰(EAA…, 만료 없음)을 graph.facebook.com 으로
FB = "https://graph.facebook.com/v27.0"


def ig_host(token):
    return FB if token.startswith("EAA") else IG
IG_DIR = os.path.join(tempfile.gettempdir(), "mukno_ig")
IG_POLL, IG_WAIT = 15, 420   # 인스타 처리 상태를 15초마다, 최대 7분 본다
PUBLIC_URL = (os.environ.get("PUBLIC_URL") or os.environ.get("RENDER_EXTERNAL_URL") or "").rstrip("/")
AD_MARK = "[광고]"


def graph(method, url, **params):
    """인스타 그래프 API 한 번 부르기. 오류는 한국어로 바꿔 RuntimeError."""
    data = urllib.parse.urlencode(params).encode()
    req = urllib.request.Request(url if method == "POST" else f"{url}?{data.decode()}",
                                 data=data if method == "POST" else None, method=method)
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return json.loads(r.read() or b"{}")
    except urllib.error.HTTPError as e:
        try:
            err = json.loads(e.read()).get("error") or {}
        except ValueError:
            err = {}
        code, msg = err.get("code"), err.get("error_user_msg") or err.get("message") or f"HTTP {e.code}"
        if code == 190 or e.code == 401:
            raise RuntimeError("인스타 연결이 끊겼어요(토큰 만료). ⋮ 메뉴 → [인스타 연결]에서 새 토큰을 넣어 주세요.")
        if code in (4, 9, 17, 32, 613) or "limit" in msg.lower():
            raise RuntimeError("인스타가 정한 하루 올리기 횟수를 넘었어요. 내일 다시 올리거나 인스타 앱에서 직접 올려 주세요.")
        raise RuntimeError(f"인스타가 거절했어요: {msg}")
    except urllib.error.URLError:
        raise RuntimeError("인스타 서버에 연결하지 못했어요. 잠시 뒤 다시 눌러 주세요.")


def ig_me(token, refresh=False):
    """토큰 확인(+연장). 전문가(크리에이터·비즈니스) 계정만 올릴 수 있다."""
    if token.startswith("EAA"):   # 통합 로그인 토큰: 연장할 필요 없음. /me 는 시스템 사용자라 인스타 계정은 따로 묻는다 (메타 문서 Get started)
        accts = graph("GET", f"{FB}/me/assigned_instagram_accounts", fields="id,username", access_token=token).get("data") or []
        if not accts:
            raise RuntimeError("이 토큰에 인스타 계정이 들어 있지 않아요. 개발자 화면 [토큰 생성]에서 인스타 계정을 골라 다시 만들어 주세요.")
        mid = str(accts[0]["id"])
        return {"username": accts[0].get("username", ""), "id": mid, "type": "", "token": None, "followers": followers(f"{FB}/{mid}", token)}
    new = None
    if refresh:   # 60일 토큰은 만든 지 24시간이 지나야 연장된다. 실패해도 지금 토큰은 그대로 쓸 수 있다.
        try:
            new = graph("GET", "https://graph.instagram.com/refresh_access_token",
                        grant_type="ig_refresh_token", access_token=token).get("access_token")
        except RuntimeError:
            new = None
    me = graph("GET", f"{IG}/me", fields="user_id,username,account_type", access_token=new or token)
    return {"username": me.get("username", ""), "id": str(me.get("user_id") or me.get("id") or ""),
            "type": me.get("account_type", ""), "token": new, "followers": followers(f"{IG}/me", new or token)}


def followers(url, token):
    """팔로워 수 (평가 V02 3단계 채널 숫자 자동). 권한·계정 종류 때문에 안 나오면 None — 연결은 그대로 된다."""
    try:
        n = graph("GET", url, fields="followers_count", access_token=token).get("followers_count")
        return int(n) if isinstance(n, int) or str(n).isdigit() else None
    except Exception:
        return None


def reel_copyable(probe):
    """두 앱이 만든 mp4 가 이미 인스타 규격이면(H.264·8비트 4:2:0·가로 1920 이하·23~60fps) 다시 압축하지 않는다 (릴스화질_회의결과_V01)"""
    m = re.search(r"Video: h264\b[^\n]*?, yuv420p[,(][^\n]*?, (\d+)x(\d+)[^\n]*?, ([\d.]+) fps", probe)
    return bool(m) and int(m.group(1)) <= 1920 and 23 <= float(m.group(3)) <= 60


def to_reel_mp4(src, dst, keep=False):
    """릴스 영상을 인스타 규격으로: H.264·30fps·4:2:0·AAC(소리가 없으면 무음 트랙)·moov 앞쪽·edit list 없음. ffmpeg 가 없으면 그대로 둔다(mp4 일 때만).
    keep(두 앱이 만든 고정 30fps mp4)이고 이미 규격이면 영상은 그대로 복사 — 인스타가 또 압축하니 우리가 한 번 더 깎지 않는다.
    브라우저 녹화(프레임 들쭉날쭉)는 다시 압축하되 crf 18·High (2026-12-20 화질 회의). 약한 서버라 threads 2(메모리)"""
    try:
        import imageio_ffmpeg
        exe = imageio_ffmpeg.get_ffmpeg_exe()
    except Exception:
        if not src.endswith(".mp4"):
            raise RuntimeError("서버에 영상 변환 도구가 없어 이 영상(webm)은 못 올려요. 영상을 저장해 인스타 앱에서 올려 주세요.")
        os.replace(src, dst)
        return
    # 형식을 내용이 아니라 확장자로 못 박고 파일만 읽게 한다 (재생목록 파일로 다른 주소·파일을 읽게 하는 것 막기)
    fmt = ["-protocol_whitelist", "file", "-f", "matroska" if src.endswith(".webm") else "mov", "-i", src]
    probe = subprocess.run([exe, "-hide_banner", *fmt], capture_output=True, timeout=60)
    info = probe.stderr.decode(errors="replace")
    sound = "Audio:" in info   # 현장음(영상 클립 원래 소리)이 있으면 살리고, 없을 때만 무음 트랙 (R-02)
    copy = keep and src.endswith(".mp4") and reel_copyable(info)
    video = ["-c:v", "copy"] if copy else [
        "-r", "30", "-c:v", "libx264", "-preset", "veryfast", "-crf", "18", "-profile:v", "high", "-maxrate", "16M", "-bufsize", "32M", "-threads", "2",
        "-pix_fmt", "yuv420p", "-g", "60", "-vf", "scale='min(1080,iw)':-2:flags=lanczos",
        "-color_primaries", "bt709", "-color_trc", "bt709", "-colorspace", "bt709"]
    cmd = [exe, "-y", "-loglevel", "error", *fmt, *([] if sound else ["-f", "lavfi", "-i", "anullsrc=channel_layout=stereo:sample_rate=48000"]),
           "-map", "0:v:0", "-map", "0:a:0" if sound else "1:a:0", "-shortest", *video, "-c:a", "aac", "-b:a", "128k", "-ar", "48000",
           "-use_editlist", "0", "-movflags", "+faststart", dst]
    print("영상은 그대로 두고 담는 방식만 맞춰요 (화질 유지)" if copy else "영상을 인스타 규격으로 다시 압축해요")
    with FF_LOCK:
        r = subprocess.run(cmd, capture_output=True, timeout=600)
    if r.returncode or not os.path.exists(dst):
        print(r.stderr.decode(errors="replace")[-500:], file=sys.__stderr__)
        raise RuntimeError("영상을 인스타 규격으로 바꾸지 못했어요. 영상을 저장해 인스타 앱에서 올려 주세요.")


def check_caption(caption, ad):
    caption = caption.strip()
    if not caption:
        raise ValueError("캡션이 비어 있어요")
    if len(caption) > 2200:
        raise ValueError(f"캡션이 {len(caption)}자예요. 인스타는 2,200자까지라 줄여 주세요.")
    if len(re.findall(r"#\S+", caption)) > 30:
        raise ValueError("해시태그가 30개를 넘어요. 인스타는 30개까지예요.")
    if ad and AD_MARK not in caption.splitlines()[0]:   # 광고 표시는 끌 수 없다
        raise ValueError(f"대가를 받은 릴스는 캡션 첫 줄에 {AD_MARK} 표시가 있어야 해요.")
    return caption


def ig_state(caption, **v):
    """같은 캡션 릴스의 올리기 상태 파일 (중복 게시 방지, B-05). v 를 주면 쓰고, 안 주면 읽는다.
    ponytail: 무료 서버는 다시 켜지면 임시 폴더가 비어서, 그때는 ig_find(최근 게시물 대조)가 막는다."""
    path = os.path.join(IG_DIR, "state_" + hashlib.sha256(caption.encode()).hexdigest()[:24] + ".json")
    if v:
        os.makedirs(IG_DIR, exist_ok=True)
        with open(path, "w", encoding="utf-8") as f:
            json.dump(v | {"t": time.time()}, f)
        return v
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        return {}


def ig_find(token, caption, uid=None):
    """최근 게시물 10개 중 캡션이 같은 릴스 {id, url}. 없으면 None. (B-05: 서버가 중간에 다시 켜져도 두 번 올리지 않게)"""
    uid = uid or ig_me(token)["id"]
    key = re.sub(r"\s", "", caption)[:300]
    for m in graph("GET", f"{ig_host(token)}/{uid}/media", fields="id,caption,permalink,timestamp", limit="10", access_token=token).get("data", []):
        if re.sub(r"\s", "", m.get("caption") or "")[:300] == key:
            return {"id": m["id"], "url": m.get("permalink", "")}
    return None


def do_ig_reel(token, path, caption, thumb=1000, keep=False):
    os.makedirs(IG_DIR, exist_ok=True)
    name = secrets.token_hex(16) + ".mp4"   # 추측할 수 없는 이름 (인스타가 가져갈 동안만 열림)
    out = os.path.join(IG_DIR, name)
    try:
        me = ig_me(token)
        if me["type"] and me["type"].upper() not in ("BUSINESS", "MEDIA_CREATOR", "CREATOR"):
            raise RuntimeError("개인 계정은 자동으로 올릴 수 없어요. 인스타 설정에서 '프로페셔널 계정(크리에이터)'으로 바꿔 주세요.")
        if dup := ig_find(token, caption, me["id"]):   # 이미 올라가 있으면 다시 올리지 않는다
            ig_state(caption, status="done", result=dup | {"username": me["username"]})
            return dup | {"username": me["username"], "already": True}
        ig_state(caption, status="run")
        print("영상을 인스타 규격으로 바꾸는 중이에요")
        to_reel_mp4(path, out, keep)
        print("인스타로 영상을 보내는 중이에요")
        box = graph("POST", f"{ig_host(token)}/{me['id']}/media", media_type="REELS", video_url=f"{PUBLIC_URL}/ig-video/{name}",
                    caption=caption, share_to_feed="true", thumb_offset=str(thumb), access_token=token)["id"]   # 표지 = 첫 장면 가운데 (B-01)
        t0 = time.time()
        while True:
            st = graph("GET", f"{ig_host(token)}/{box}", fields="status_code,status", access_token=token)
            code = st.get("status_code")
            if code == "FINISHED":
                break
            if code in ("ERROR", "EXPIRED"):
                raise RuntimeError(f"인스타가 영상을 처리하지 못했어요 ({st.get('status') or code}). 영상을 저장해 인스타 앱에서 올려 주세요.")
            if time.time() - t0 > IG_WAIT:
                raise RuntimeError("인스타 처리가 너무 오래 걸려요. 잠시 뒤 인스타 앱에서 올라갔는지 확인해 주세요.")
            print("인스타가 영상을 처리하는 중이에요")
            time.sleep(IG_POLL)
        print("게시하는 중이에요")
        mid = graph("POST", f"{ig_host(token)}/{me['id']}/media_publish", creation_id=box, access_token=token)["id"]
        try:
            link = graph("GET", f"{ig_host(token)}/{mid}", fields="permalink", access_token=token).get("permalink", "")
        except RuntimeError:
            link = ""
        ig_state(caption, status="done", result={"id": mid, "url": link, "username": me["username"]})
        return {"id": mid, "url": link, "username": me["username"]}
    except Exception:
        if ig_state(caption).get("status") == "run":
            ig_state(caption, status="error")   # 다시 누르면 최근 게시물과 대조한 뒤 올린다
        raise
    finally:
        for f in (path, out):
            try:
                os.remove(f)
            except OSError:
                pass


# ---------- 주소 ----------

members = {}   # 로그인 표 해시 → (승인 여부, 기억 끝 시각). 매 요청마다 수파베이스에 묻지 않게 1분 기억


def claims(token):
    p = token.split(".")[1]
    return json.loads(base64.urlsafe_b64decode(p + "=" * (-len(p) % 4)))


# 회원 한 명이 하루에 부를 수 있는 AI 작업 수 (초안·고치기·가이드·말투 배우기, 자동 고치기는 초안에 포함).
# 비밀번호로 들어온 주인은 제한 없음. 바꾸려면 Render 환경변수 AI_PER_MEMBER.
AI_PER_DAY = int(os.environ.get("AI_PER_MEMBER") or 40)
AI_PATHS = {"/api/draft", "/api/revise", "/api/guide", "/api/mystyle", "/api/voice"}
used = {}   # (회원 id, 한국 날짜) → 횟수. ponytail: 메모리라 서버가 깨면 0부터 — 무료 서버 1대라 충분, 여러 대면 DB 로


def spend(token):
    """오늘 한도 안이면 1 쓰고 True."""
    day = time.strftime("%Y-%m-%d", time.gmtime(time.time() + 9 * 3600))
    k = (claims(token).get("sub"), day)
    if used.get(k, 0) >= AI_PER_DAY:
        return False
    for x in [x for x in used if x[1] != day]:
        used.pop(x, None)
    used[k] = used.get(k, 0) + 1
    return True


def member_ok(token):
    """기기가 보낸 수파베이스 로그인 표가 '승인된 회원'이면 True, 대기·정지면 'pending', 아니면 False (동기화설계안 결정 5)."""
    if not (SYNC and token and token.startswith("eyJ") and token.count(".") == 2 and len(token) < 4096):
        return False   # 로그인 표(JWT) 모양이 아니면 수파베이스에 묻지도 않음
    k, now = hashlib.sha256(token.encode()).hexdigest(), time.time()
    try:   # 2026-12-20 보안 점검: 엉터리 표로 수파베이스를 계속 부르게(스레드 묶기) 못 하게, 발급처·만료·역할을 먼저 본다 (서명은 수파베이스가 확인)
        c = claims(token)
        if c.get("iss") != SB_URL + "/auth/v1" or c.get("role") != "authenticated" or not now < float(c.get("exp", 0)) < now + 7200:
            return False
    except Exception:
        return False
    if k in members and members[k][1] > now:
        return members[k][0]
    def get(path):
        r = urllib.request.Request(SB_URL + path, headers={"apikey": SB_KEY, "Authorization": "Bearer " + token})
        with urllib.request.urlopen(r, timeout=8) as f:
            return json.loads(f.read())
    try:
        uid = get("/auth/v1/user")["id"]
        rows = get(f"/rest/v1/profiles?select=status&id=eq.{urllib.parse.quote(uid)}")
        ok = True if rows and rows[0]["status"] == "approved" else "pending" if rows and rows[0]["status"] == "pending" else False
    except urllib.error.HTTPError as e:
        ok = False
        if e.code >= 500 or e.code == 429:
            return False   # 수파베이스가 잠깐 안 되거나 요청 과다일 때는 기억하지 않음 (승인 회원이 1분 막히지 않게)
    except Exception:
        return False
    if len(members) > 500:   # 통째로 비우면 엉터리 표로 승인 회원 기억까지 날릴 수 있어, 끝난 것만 지운다
        for x in [x for x, v in members.items() if v[1] <= now]:
            members.pop(x, None)
        if len(members) > 2000:
            members.clear()
    members[k] = (ok, now + 60)   # 1분: 정지가 곧 먹게
    return ok


_swept = 0.0


@app.before_request
def tidy_up():   # 10분마다 오는 깨우기 요청에서도 지운다 → 아무도 새 초안을 안 만들어도 '1시간 뒤 삭제'가 지켜진다 (평가 V04)
    global _swept
    if time.time() - _swept > 60:
        _swept = time.time()
        sweep()
        shrink_sweep()


@app.before_request
def gate():
    if PASSWORD and request.path.startswith("/api/") and request.path != "/api/login" and session.get("ok") != TAG:
        auth = request.headers.get("Authorization", "")
        ok = member_ok(auth[7:]) if auth.startswith("Bearer ") else False
        if ok is not True:   # 화면이 로그인 창을 띄울 때 수파베이스 주소도 알아야 해서 같이 보낸다
            return jsonify(error="login", sync=SYNC, **({"reason": "pending"} if ok == "pending" else {})), 401
        if request.path in AI_PATHS and not spend(auth[7:]):
            return jsonify(error=f"오늘 AI 사용 {AI_PER_DAY}번을 모두 썼어요. 내일 다시 해 주세요."), 429


# 화면 스크립트는 이 서버의 파일(/static/app.js)만 실행 (S-01: 글·캡션에 끼어든 스크립트가 토큰을 못 읽게). 글꼴만 jsdelivr
CSP = ("default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline' https://cdn.jsdelivr.net; font-src 'self' data: https://cdn.jsdelivr.net; "
       "img-src 'self' data: blob:; media-src 'self' blob:; connect-src 'self' data: blob:" + (" " + SB_URL if SYNC else "") + "; worker-src 'self'; manifest-src 'self'; "
       "object-src 'none'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'")


@app.after_request
def safe_headers(r):   # 다른 사이트 안에 끼워 넣기·형식 바꿔치기 막기, Render(https)에서는 https 만 쓰게
    r.headers.setdefault("X-Content-Type-Options", "nosniff")
    r.headers.setdefault("X-Frame-Options", "DENY")
    r.headers.setdefault("Content-Security-Policy", CSP)
    if ON_RENDER:
        r.headers.setdefault("Strict-Transport-Security", "max-age=31536000")
    return r


def body(*need):
    """요청 JSON 을 dict 로. 모양이 틀리면 400 (예전엔 500 이 났음, 평가 V02 1단계). need 는 꼭 있어야 하는 초안 칸."""
    j = request.get_json(silent=True)
    ok = isinstance(j, dict) and isinstance(j.get("info", {}), dict)
    if ok and "draft" in need:
        d = j.get("draft")
        ok = isinstance(d, dict) and isinstance(d.get("blocks"), list) and isinstance(d.get("media"), list) and all(isinstance(b, dict) for b in d["blocks"])
    if ok and "media" in need:
        ok = isinstance(j.get("media", []), list) and all(isinstance(m, dict) for m in j.get("media", []))
    if not ok:
        abort(400)
    return j


@app.errorhandler(400)
@app.errorhandler(415)
def bad_request(_):
    return jsonify(error="요청 모양이 맞지 않아요. 앱(화면)을 새로고침하거나 최신 버전으로 업데이트해 주세요."), 400


@app.errorhandler(500)
def server_error(_):
    return jsonify(error="서버에서 오류가 났어요. 잠시 뒤 다시 눌러 주세요."), 500


def running():
    return sum(j.get("status") == "run" for j in list(jobs.values()))


@app.get("/health")
def health():   # 배포 직전에 확인: 진행 중 작업이 0일 때만 올린다 (로그인 없이 숫자만)
    return jsonify(ok=True, running=running())


@app.errorhandler(413)
def too_big(_):
    return jsonify(error="보내는 파일이 너무 커요. 사진은 30장 이하, 릴스는 60초 이하로 줄여 주세요."), 413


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


fails = {}  # 접속 주소 → 틀린 시각들. 그 주소만 10분에 10번 틀리면 잠근다 (예전엔 모두가 잠겼음, 평가 V02 2단계)
FAIL_ALL = 100   # 여러 주소에서 한꺼번에 틀리면(무작위 대입) 모두 잠근다


def client_ip():
    # 앞단(클라우드플레어·Render)이 적은 값만 믿는다. X-Forwarded-For 맨 앞은 보내는 쪽이 꾸밀 수 있어 맨 뒤(프록시가 붙인 것)를 쓴다.
    # 꾸며도 FAIL_ALL 이 전체를 막는다. 내 PC 서버는 remote_addr.
    h = request.headers
    return (h.get("CF-Connecting-IP") or (h.get("X-Forwarded-For") or "").split(",")[-1] or request.remote_addr or "").strip()


@app.post("/api/login")
def login():
    now, ip = time.time(), client_ip()
    for k in list(fails):
        fails[k] = [t for t in fails[k] if now - t < 600]
        if not fails[k]:
            del fails[k]
    if len(fails.get(ip, [])) >= 10 or sum(map(len, fails.values())) >= FAIL_ALL:
        return jsonify(error="비밀번호를 여러 번 틀렸어요. 10분 뒤 다시 해 주세요."), 429
    pw = str(body().get("password", ""))
    if not PASSWORD or hmac.compare_digest(pw.encode(), PASSWORD.encode()):
        session.permanent = True
        session["ok"] = TAG
        return jsonify(ok=True)
    fails.setdefault(ip, []).append(now)
    return jsonify(error="비밀번호가 맞지 않아요"), 401


@app.get("/api/me")
def me():
    # minApp: 이 서버와 맞는 가장 낮은 앱 버전 (안드로이드 versionCode·아이폰 build). 낮으면 앱이 업데이트 카드를 띄운다 (PRD F-02)
    # ai: 지금 쓸 수 있는 모델 수 / 전체 (한도가 찬 모델은 풀릴 때까지 빠짐)
    return jsonify(ok=True, key=bool(KEY), naver=bool(NAVER_ID and NAVER_SECRET), minApp=MIN_APP,
                   ai={"live": len(live_models()), "total": len(MODELS)}, sync=SYNC, running=running())


@app.post("/api/draft")
def api_draft():
    j = body("media")
    return start(do_draft, j.get("info") or {}, j.get("media") or [])


@app.post("/api/revise")
def api_revise():
    j = body("draft")
    req = str(j.get("request", "")).strip()
    if not req or not j.get("draft"):
        return jsonify(error="고칠 점을 적어 주세요"), 400
    return start(do_revise, j.get("info") or {}, j["draft"], req)


@app.post("/api/guide")
def api_guide():
    text = str(body().get("text", "")).strip()
    if len(text) < 10:
        return jsonify(error="가이드 글을 붙여넣어 주세요"), 400
    return start(do_guide, text)


def do_mystyle(text):
    """내 예전 블로그 글에서 문장 말투만 뽑는다 (내용·사실은 버림). 결과는 기기에 저장돼 초안 때 '내글말투'로 온다."""
    need_key()
    prompt = f"""아래는 한 블로거가 직접 쓴 예전 블로그 글들이다. 이 사람의 '문장 말투'만 뽑아 JSON 하나로만 답하라.
{{"말투": "아래 항목을 각각 짧게, ' / '로 구분해 300자 안으로: 어미(글에 실제로 쓴 것 3~4개, 철자 그대로. 예: '~하더라구요') / 문장 끝 버릇·글자 웃음·문장부호(실제로 나온 것만 2~4개, 따옴표로. 예: 'ㅎㅎ', '~', '!!') / 독자를 부르는 말(독자만. 가족·지인 호칭은 넣지 않는다) / 글을 끝맺는 버릇"}}
가게·메뉴·가격·장소 같은 내용이나 사실은 넣지 않는다. 글 구조·문단 길이·문장 길이·소제목·이모지(이모티콘)·감정의 세기, 예전 글에 나온 사람·상황은 넣지 않는다 (ㅎㅎ·ㅋㅋ 같은 글자 웃음은 넣어도 된다). 글에 없는 버릇을 지어내지 않는다.

[예전 글]
{text[:12000]}"""
    ai = ask_ai([{"text": prompt}], TEXT_MODELS, timeout=40, budget=60)
    return re.sub(r"\s+", " ", str(ai.get("말투") or "")).strip()[:400]


@app.post("/api/mystyle")
def api_mystyle():
    text = str(body().get("text", "")).strip()
    if len(text) < 300:
        return jsonify(error="예전 글을 300자 넘게 붙여넣어 주세요 (글 2~3개면 더 정확해요)"), 400
    try:
        style = do_mystyle(text)
    except (RuntimeError, ValueError) as e:  # ask_ai 가 고르는 안내 문구(한도·붐빔)를 그대로 보여 준다 (start 와 같게)
        return jsonify(error=str(e)), 503
    return jsonify(style=style) if style else (jsonify(error="말투를 찾지 못했어요. 다른 글로 다시 해 주세요"), 502)


# ---------- 릴스 음성 (릴스음성_조사_V02.md): 제미나이 음성 모델을 차례로. 모델마다 무료 하루 10번, 릴스 1편 = 1번 ----------
TTS_MODELS = [m.strip() for m in os.environ.get("TTS_MODELS", "gemini-3.8-flash-tts,gemini-2.5-flash-preview-tts,gemini-3.8-flash-lite-tts,gemini-3.1-flash-tts-preview").split(",") if m.strip()]
VOICES = {"f": "Zephyr", "m": "Puck"}   # 여성·남성. 여성은 같은 문장으로 재면 Leda 242Hz·Zephyr 279Hz (참고 영상 308Hz, 2026-12-30)
TTS_RATE = 24000


def call_tts(m, lines, who):
    """문장들을 한 번에 읽힌 소리(PCM 16비트 24kHz 한 줄). 문장 사이는 쉬게 해서 뒤에서 장면별로 나눈다."""
    lines = [re.sub(r"요$", "요!", t) for t in lines]   # 부호 없는 '~요'는 말끝이 가라앉는다 (화면 문장은 그대로)
    part = {"text": "\n\n".join(lines)}
    if "3.8" in m:   # 3.8 은 글에 적은 말투 지시까지 소리 내어 읽어서 따로 적는 칸에 (예전엔 지시 없이 보내 차분하게 읽었다, 2026-12-30)
        part["text"] = " <short pause>\n\n".join(lines)   # 이 표시가 없으면 신나서 문장을 붙여 읽어 장면별로 못 나눈다
        part["speech_metadata"] = {"style": "Korean food-reel narrator grabbing a friend's arm to show something unbelievable. High, bright, grinning voice from the very first syllable. Rapid-fire and punchy, no audible breaths. In every line hit one key word (food name or price) clearly higher and louder. Middle lines stay as energetic as the first line. Unfinished lines (-고, -는데, -까지) end high and pull into the next line; never let a line sink. The last line is a warm, urgent call to action."}
    else:
        part["text"] = "친한 친구 팔을 붙잡고 믿기 힘든 걸 보여 주는 인스타 릴스 진행자처럼, 첫 글자부터 높고 밝게 웃는 목소리로 빠르게 몰아친다. 토막마다 이름이나 가격 하나를 확 높여 세게 찍는다. 가운데 토막도 첫 토막만큼 신나게 읽고, '~고, ~는데, ~까지'는 끝을 올려 다음 말로 잇는다. 숨소리를 내지 않는다. 줄이 바뀌는 곳만 0.3초쯤 쉰다.\n\n" + part["text"]
    req = urllib.request.Request(f"https://generativelanguage.googleapis.com/v1beta/models/{m}:generateContent", method="POST",
                                 headers={"x-goog-api-key": KEY, "Content-Type": "application/json"},
                                 data=json.dumps({"contents": [{"parts": [part]}], "generationConfig": {
                                     "responseModalities": ["AUDIO"], "speechConfig": {"voiceConfig": {"prebuiltVoiceConfig": {"voiceName": VOICES[who]}}}}}).encode())
    try:
        with urllib.request.urlopen(req, timeout=50) as r:
            data = json.loads(r.read())
        raw = base64.b64decode(data["candidates"][0]["content"]["parts"][0]["inlineData"]["data"])
    except urllib.error.HTTPError as e:
        msg = e.read().decode(errors="replace")
        d = re.search(r'"retryDelay":\s*"(\d+)', msg)
        if e.code != 429:   # 한도가 아닌 거절 (한도라고 안내하면 헛기다림)
            raise RuntimeError(f"HTTP {e.code}")
        raise bd.Busy(f"음성 {e.code}", int(d.group(1)) if d else 21600 if "PerDay" in msg else 60)
    except (KeyError, IndexError, TypeError, ValueError, OSError) as e:   # 답 모양이 다르거나 시간이 다 됨 → 다음 모델
        raise RuntimeError(type(e).__name__)
    if raw[:4] == b"RIFF":
        with wave.open(io.BytesIO(raw)) as w:
            raw = w.readframes(w.getnframes())
    return raw


def split_say(log, total, lines):
    """silencedetect 기록에서 문장 사이로 볼 쉼 (문장 수 - 1)개를 골라 나눈 [(시작, 끝)]. 문장 길이와 너무 안 맞으면(두 문장을 붙여 읽음) None.
    신나게 빨리 읽으면 문장 안의 쉼("잠깐!" 뒤)이 문장 사이보다 길어서, 쉼 길이와 글자 수에 맞는 자리인지를 함께 본다 (2026-12-30)."""
    st = [float(x) for x in re.findall(r"silence_start: (-?[\d.]+)", log)]
    en = [float(x) for x in re.findall(r"silence_end: ([\d.]+)", log)] + [total]
    gaps = list(zip(st, en))
    head = next((b for a, b in gaps if a < .05), 0)   # 첫 글자 뒤의 짧은 막힘(0.15초~)을 앞의 조용한 곳으로 알고 첫 글자를 버린 적이 있다 (2026-12-30)
    tail = next((a for a, b in gaps if b > total - .05 and a > .2), total)
    mid = sorted(g for g in gaps if g[0] >= head and g[1] <= tail and g[0] > .2)
    n, size = len(lines), [bd.say_len(t) + 2 for t in lines]
    if len(mid) < n - 1:
        return None
    pace = max(.02, (tail - head - sum(b - a for a, b in mid)) / sum(size))
    cost = lambda k, a, b: math.log(max(.01, b - a) / (size[k] * pace)) ** 2
    best = {j: (cost(0, head, g[0]) - min(.8, g[1] - g[0]), [j]) for j, g in enumerate(mid)}   # 지금 문장이 j 번째 쉼에서 끝날 때의 (점수, 고른 쉼들)
    for k in range(1, n - 1):
        best = {j: min((c + cost(k, mid[i][1], g[0]) - min(.8, g[1] - g[0]), p + [j]) for i, (c, p) in best.items() if i < j) for j, g in enumerate(mid) if any(i < j for i in best)}
    pick = [mid[i] for i in min((c + cost(n - 1, mid[j][1], tail), p) for j, (c, p) in best.items())[1]] if n > 1 else []
    seg = list(zip([head] + [b for _, b in pick], [a for a, _ in pick] + [tail]))
    each = [(b - a) / z for (a, b), z in zip(seg, size)]
    mean = sorted(each)[len(each) // 2]
    return seg if all(mean / 1.7 < p < mean * 1.7 for p in each) and all(b - a > .095 for a, b in pick) else None   # 고른 쉼이 0.1초보다 짧으면 두 문장을 붙여 읽은 것


def lay_say(raw, secs, say):
    """읽은 소리를 장면 시작에 맞춰 놓은 영상 길이만큼의 m4a 와 (끝까지 못 읽고 잘렸는지). 보통 1.15배 빠르고 15% 높게(밝게) 읽고, 장면보다 길면 1.45배까지, 그래도 길면 다음 문장을 조금 민다. 앞 문장이 일찍 끝나면 다음 문장을 0.35초까지 당겨 말이 비지 않게 한다. 못 나누면 None."""
    import imageio_ffmpeg
    exe, idx = imageio_ffmpeg.get_ffmpeg_exe(), [i for i, t in enumerate(say) if t]
    pcm = ["-f", "s16le", "-ar", str(TTS_RATE), "-ac", "1", "-i", "pipe:0"]
    with FF_LOCK:
        log = subprocess.run([exe, "-hide_banner", *pcm, "-af", "highpass=f=150,lowpass=f=700,lowpass=f=700,silencedetect=n=-34dB:d=0.06", "-f", "null", "-"], input=raw, capture_output=True, timeout=60).stderr.decode(errors="replace")
    total, end = len(raw) / 2 / TTS_RATE, sum(secs)
    seg = split_say(log, total, [say[i] for i in idx])
    if not seg:
        return None
    at, fl = 0.0, []
    for k, (i, (a, b)) in enumerate(zip(idx, seg)):
        before, after = a - seg[k - 1][1] if k else a, (seg[k + 1][0] if k + 1 < len(seg) else total) - b
        a, b = max(0, a - min(.10, max(0, before) / 2)), min(total, b + min(.05, max(0, after) / 2))   # 이웃한 쉼의 절반까지만 (옆 문장 소리가 묻어 오지 않게)
        t = max(at + .02 if k else .05, sum(secs[:i]) - .35)   # 첫 장면 말을 비웠으면 둘째 말도 제자리에서
        room = (sum(secs[:idx[k + 1]]) if k + 1 < len(idx) else end) - t - .05
        sp = min(1.45, max(1.05, min(1.15, (b - a) / max(.1, room - .37)), (b - a) / max(.1, room)))   # 짧은 말은 빨리 읽고 비워 두기보다 1.05배까지 늦춰 틈을 메운다 (실측 2026-12-30: 틈 합 2.5초)
        at = t + (b - a) / sp
        fl.append(f"[s{k}]atrim={a:.3f}:{b:.3f},asetpts=PTS-STARTPTS,asetrate={TTS_RATE * 1.15:.0f},aresample={TTS_RATE},atempo={sp / 1.15:.3f},adelay={int(t * 1000)}:all=1[v{k}]")
    n = len(idx)
    fc = f"[0:a]asplit={n}" + "".join(f"[s{k}]" for k in range(n)) + ";" + ";".join(fl) + ";" + "".join(f"[v{k}]" for k in range(n)) \
        + f"amix={n}:normalize=0,equalizer=f=2600:t=q:w=0.9:g=4,loudnorm=I=-18:TP=-2.5,aresample=24000,acompressor=threshold=-22dB:ratio=3:attack=5:release=80,treble=g=-5:f=6500,loudnorm=I=-15:TP=-2.5,aresample=48000,apad[o]"
    fd, out = tempfile.mkstemp(suffix=".m4a")
    os.close(fd)
    try:
        with FF_LOCK:
            r = subprocess.run([exe, "-y", "-loglevel", "error", *pcm, "-filter_complex", fc, "-map", "[o]", "-t", f"{end:.2f}", "-c:a", "aac", "-b:a", "96k", "-movflags", "+faststart", out],
                               input=raw, capture_output=True, timeout=90)
        if r.returncode:
            print(r.stderr.decode(errors="replace")[-300:], file=sys.__stderr__)
            return None
        with open(out, "rb") as f:
            return f.read(), at > end + .15
    finally:
        os.remove(out)


def do_voice(info, draft, who, given):
    """읽을 문장(없는 것만 AI 가 씀)과 영상 길이에 맞춘 음성. who 가 비면 문장만(내 목소리 녹음용). 음성 한도가 다 찼으면 limit."""
    need_key()
    scenes = bd.voice_scenes(draft)
    ai = {}
    if len(given) < len(scenes) or any(not isinstance(t, str) for t in given):
        print("읽을 문장을 쓰는 중이에요")
        ask = bd.build_voice_prompt(info, draft)
        ai = ask_ai([{"text": ask}], SAY_MODELS, timeout=40, budget=60, hedge=12)
        if thin := bd.voice_thin(ai, draft, info, given):   # 자막만 따라 읽거나 짧으면 말이 비어 처진다 → 한 번만 다시 (못 받으면 처음 것)
            try:
                again = ask_ai([{"text": ask + "\n\n[방금 쓴 답]\n" + json.dumps(bd.says(ai), ensure_ascii=False) + "\n" + thin}], SAY_MODELS, timeout=30, budget=30, hedge=10)   # 25초를 기다리면 다음 모델에 물어볼 시간이 남지 않는다
                ai = bd.voice_pick(ai, again, draft, info)
            except Exception as e:
                print(f"읽을 문장 다시 쓰기 건너뜀: {type(e).__name__}", file=sys.__stderr__)
    say = bd.voice_lines(ai, info, draft, given)
    out = {"say": say}
    if who not in VOICES:
        return out
    if not any(say):
        raise ValueError("읽을 문장이 모두 비어 있어요 · 문장을 적거나 [없음]을 골라 주세요")
    t0, broke = time.time(), False
    for m in TTS_MODELS:
        if parked.get(m, 0) > time.time():
            continue
        if time.time() - t0 > 80:   # 화면은 240초까지 기다린다 (문장 60초 + 다시 쓰기 30 + 음성 80 + 마지막 모델 50초)
            broke = True
            break
        print("문장을 읽는 중이에요")
        try:
            audio = lay_say(call_tts(m, [t for t in say if t], who), [s for s, _ in scenes], say)
        except bd.Busy as e:
            parked[m] = time.time() + e.retry
            continue
        except (RuntimeError, subprocess.SubprocessError) as e:
            print(f"음성 모델 {m} 건너뜀: {e}", file=sys.__stderr__)
            broke = True
            continue
        if audio:
            return {**out, "audio": base64.b64encode(audio[0]).decode(), "who": who, **({"long": True} if audio[1] else {})}
        broke = True
        print(f"음성 모델 {m}: 문장을 장면별로 나누지 못해 다음 모델로", file=sys.__stderr__)
    return {**out, "fail" if broke else "limit": True}   # limit = 모두 한도, fail = 응답 없음·오류 (잠시 뒤 다시)


@app.post("/api/voice")
def api_voice():
    j = body("draft")
    d, say, who = j["draft"], j.get("say") or [], j.get("who") or ""
    if d.get("kind") != "reels" or not d["blocks"] or not isinstance(say, list) or not isinstance(who, str):
        abort(400)
    return start(do_voice, j.get("info") or {}, d, who, say[:41])


@app.post("/api/check")
def api_check():
    """정보를 고쳤거나 문단·사진을 직접 뺐을 때: 표시 문구·링크·해시태그를 다시 맞추고 다시 검사 (AI 안 씀)."""
    j = body("draft")
    info, d = j.get("info") or {}, j["draft"]
    new = bd.assemble(d, info, d["media"], fill_missing=False, kind=d.get("kind") or "blog")   # 초안을 만든 채널 그대로
    if d.get("model"):
        new["model"] = d["model"]
    return jsonify(draft=new, warns=bd.check(new, info))


@app.post("/api/ig/me")
def api_ig_me():
    j = body()   # 배열 등 엉뚱한 모양이면 400 (평가 V03: 예전엔 500)
    token = str(j.get("token", "")).strip()
    if len(token) < 20:
        return jsonify(error="토큰을 붙여넣어 주세요"), 400
    try:
        return jsonify(ig_me(token, bool(j.get("refresh"))))
    except RuntimeError as e:
        return jsonify(error=str(e)), 400


@app.post("/api/ig/reel")
def api_ig_reel():
    """검수한 릴스 영상 + 캡션을 받아 인스타에 올린다 (오래 걸려 작업으로)."""
    if not PUBLIC_URL.startswith("https://"):
        return jsonify(error="바로 올리기는 인터넷 주소(Render) 서버에서만 돼요. 내 PC 서버에서는 영상을 저장해 직접 올려 주세요."), 400
    f, token = request.files.get("video"), request.form.get("token", "").strip()
    if not f or not token:
        return jsonify(error="영상과 인스타 연결이 필요해요"), 400
    try:
        caption = check_caption(request.form.get("caption", ""), request.form.get("ad") == "1")
    except ValueError as e:
        return jsonify(error=str(e)), 400
    st = ig_state(caption)
    if st.get("status") == "run" and time.time() - st["t"] < IG_WAIT + 300:
        return jsonify(error="이 릴스는 지금 올리는 중이에요. 1~3분 뒤 [올라갔는지 확인]을 눌러 주세요."), 409
    if st.get("status") == "done":   # 두 번 눌러도 한 번만 올라간다
        return start(lambda: st["result"] | {"already": True})
    try:
        thumb = max(0, min(60000, int(request.form.get("thumb") or 1000)))
    except ValueError:
        thumb = 1000
    os.makedirs(IG_DIR, exist_ok=True)
    src = os.path.join(IG_DIR, "in_" + secrets.token_hex(8) + (".webm" if "webm" in (f.mimetype or f.filename or "") else ".mp4"))
    f.save(src)
    return start(do_ig_reel, token, src, caption, thumb, request.form.get("keep") == "1")   # keep: 두 앱이 만든 고정 30fps 영상 (화질 회의)


@app.post("/api/ig/check")
def api_ig_check():
    """[올라갔는지 확인]: 최근 게시물 중 같은 캡션이 있으면 그 주소 (B-05)."""
    j = body()   # 배열 등 엉뚱한 모양이면 400 (평가 V03: 예전엔 500)
    token, caption = str(j.get("token", "")).strip(), str(j.get("caption", "")).strip()
    if len(token) < 20 or not caption:
        return jsonify(error="인스타 연결과 캡션이 필요해요"), 400
    try:
        me = ig_me(token)
        return jsonify(found=ig_find(token, caption, me["id"]), username=me["username"])
    except RuntimeError as e:
        return jsonify(error=str(e)), 400


INSIGHTS = ("views", "reach", "saved", "shares", "ig_reels_avg_watch_time")   # 조회·도달·저장·보내기·평균 시청(ms)


def ig_code(url):
    """인스타 링크의 게시물 글자(shortcode). /p/·/reel/·/reels/·/tv/, 계정 이름이 앞에 있어도 됨. 공유 링크(/share/…)에는 없어서 빈 글자."""
    m = re.search(r"instagram\.com/(?!share/)(?:[\w.]+/)?(?:p|reels?|tv)/([\w-]{5,40})", url)
    return m.group(1) if m else ""


def ig_by_link(token, urls):
    """사용자가 직접 넣은 링크 → 게시물 id (2026-12-28). 연결된 계정의 게시물 목록에서 같은 링크를 찾는다. 못 찾은 링크는 빠진다.
    ponytail: 최근 1,000개까지만 (100개씩 10번)."""
    want = {}
    for u in urls:
        if c := ig_code(u):
            want.setdefault(c, []).append(u)
    out, after = {}, {}
    uid = ig_me(token)["id"] if want else ""
    for _ in range(10):
        if not want:
            break
        r = graph("GET", f"{ig_host(token)}/{uid}/media", fields="id,permalink", limit="100", access_token=token, **after)
        for m in r.get("data", []):
            for u in want.pop(ig_code(m.get("permalink") or ""), []):
                out[u] = str(m["id"])
        page = r.get("paging") or {}
        if not page.get("next"):
            break
        after = {"after": (page.get("cursors") or {}).get("after", "")}
    return out


def ig_stats(token, mid):
    """게시물 하나의 성과. 평균 시청은 릴스에만 있어서, 거절되면 그것만 빼고 한 번 더 (사진 게시물 링크를 넣었을 때)."""
    for names in (INSIGHTS, INSIGHTS[:-1]):
        try:
            data = graph("GET", f"{ig_host(token)}/{mid}/insights", metric=",".join(names), access_token=token).get("data", [])
            return {d["name"]: (d.get("values") or [{}])[0].get("value", d.get("total_value", {}).get("value")) for d in data}
        except RuntimeError as e:
            err = str(e)
    return {"error": err}


@app.post("/api/ig/insights")
def api_ig_insights():
    """올린 릴스 성과 (R-04). 토큰을 만들 때 인사이트 권한(IG 토큰은 instagram_business_manage_insights, EAA 토큰은 구성에 instagram_manage_insights)을 체크해야 나온다.
    ids = 앱이 올린 게시물 번호, urls = 직접 올리고 링크만 넣은 글. 링크로 찾은 번호는 found 로 돌려준다."""
    j = body()   # 배열 등 엉뚱한 모양이면 400 (평가 V03: 예전엔 500)
    some = lambda k: [str(x) for x in (j.get(k) if isinstance(j.get(k), list) else [])][:20]
    token, ids, urls = str(j.get("token", "")).strip(), some("ids"), [u[:500] for u in some("urls")]
    if len(token) < 20 or not all(re.fullmatch(r"\d{1,30}|[A-Za-z0-9_]{1,40}", x) for x in ids):
        return jsonify(error="인스타 연결이 필요해요"), 400
    try:
        found = ig_by_link(token, urls)
    except RuntimeError as e:
        return jsonify(error=str(e)), 400
    return jsonify(insights={mid: ig_stats(token, mid) for mid in dict.fromkeys(ids + list(found.values()))}, found=found)


# ---------- 영상 사본 줄이기 (웹 전용, 영상공유설계안_V01) ----------
# 다른 기기에서 릴스를 만들 수 있게 영상을 720p(긴 변 1280)·약 2.5Mbps·최대 60초로 줄여 돌려준다. 수파베이스에는 브라우저가 자기 로그인으로 올린다
# (서버는 저장소를 만지지 않음). 두 앱은 기기 안에서 같은 규격으로 줄인다.
SHRINK_DIR = os.path.join(tempfile.gettempdir(), "mukno_shrink")   # 공개 /ig-video 와 다른 곳
SHRINK_MAX = 25 * 1024 * 1024   # 보관함 파일 하나 한도 (supabase_setup_v6.sql)
FF_LOCK = threading.Lock()   # ffmpeg 는 인스타 변환과 합쳐 한 번에 하나 (무료 서버 메모리 512MB)


def shrink_sweep():   # 10분 넘게 안 가져간 결과는 지운다. 줄이기 차례를 기다리는 원본(in_)과 인스타용 영상은 1시간 뒤 (올린 기록 .json 은 둠)
    for folder, keep in ((SHRINK_DIR, 600), (IG_DIR, 3600)):
        for q in glob.glob(os.path.join(folder, "*.mp4")) + glob.glob(os.path.join(folder, "*.webm")):
            try:
                if time.time() - os.path.getmtime(q) > (3600 if os.path.basename(q).startswith("in_") else keep):
                    os.remove(q)
            except OSError:
                pass


def do_shrink(src, start):
    out = os.path.join(SHRINK_DIR, secrets.token_hex(16) + ".mp4")
    try:
        import imageio_ffmpeg
        exe = imageio_ffmpeg.get_ffmpeg_exe()
        # 형식을 확장자로 못 박고 파일만 읽게 (to_reel_mp4 와 같은 방어). 위치 등 메타데이터는 지운다
        fmt = ["-ss", f"{start:.2f}", "-protocol_whitelist", "file", "-f", "matroska" if src.endswith(".webm") else "mov", "-i", src]
        cmd = [exe, "-y", "-loglevel", "error", *fmt, "-t", "60", "-map", "0:v:0", "-map", "0:a:0?", "-map_metadata", "-1", "-map_chapters", "-1",
               "-r", "30", "-c:v", "libx264", "-preset", "veryfast", "-crf", "27", "-maxrate", "2500k", "-bufsize", "5000k", "-threads", "1",
               "-pix_fmt", "yuv420p", "-vf", "scale='if(gte(iw,ih),min(1280,iw),-2)':'if(gte(iw,ih),-2,min(1280,ih))'",
               "-c:a", "aac", "-b:a", "96k", "-movflags", "+faststart", out]
        if FF_LOCK.locked():
            print("다른 영상을 바꾸는 중이라 잠시 기다려요")
        with FF_LOCK:
            print("다른 기기에서 쓸 수 있게 영상을 줄이는 중이에요")
            r = subprocess.run(cmd, capture_output=True, timeout=600)
        if r.returncode or not os.path.exists(out):
            print(r.stderr.decode(errors="replace")[-300:], file=sys.__stderr__)
            raise RuntimeError("이 영상은 줄이지 못했어요. 영상은 이 기기에서만 쓸 수 있어요.")
        size = os.path.getsize(out)
        if size > SHRINK_MAX:
            raise RuntimeError("줄여도 영상이 너무 커서 계정에 올리지 못했어요. 영상은 이 기기에서만 쓸 수 있어요.")
        return {"file": os.path.basename(out)[:-4], "size": size}
    except Exception:
        if os.path.exists(out):
            os.remove(out)
        raise
    finally:
        if os.path.exists(src):
            os.remove(src)


@app.post("/api/media/shrink")
def api_media_shrink():
    f = request.files.get("video")
    if not f:
        return jsonify(error="영상이 필요해요"), 400
    try:
        st = max(0.0, min(36000.0, float(request.form.get("start") or 0)))
    except ValueError:
        st = 0.0
    os.makedirs(SHRINK_DIR, exist_ok=True)
    shrink_sweep()
    src = os.path.join(SHRINK_DIR, "in_" + secrets.token_hex(8) + (".webm" if "webm" in (f.mimetype or f.filename or "") else ".mp4"))
    f.save(src)
    return start(do_shrink, src, st)


@app.get("/api/media/shrunk/<name>")
def api_media_shrunk(name):   # 줄인 영상을 한 번 내려주고 지운다
    if not re.fullmatch(r"[0-9a-f]{32}", name):
        return "", 404
    q = os.path.join(SHRINK_DIR, name + ".mp4")
    try:
        with open(q, "rb") as fp:
            data = fp.read()
        os.remove(q)
    except OSError:
        return jsonify(error="줄인 영상을 찾지 못했어요. 다시 맞춰 주세요."), 404
    return app.response_class(data, mimetype="video/mp4")


@app.get("/ig-video/<name>")
def ig_video(name):   # 인스타 서버가 가져가는 주소. 로그인 없이 열리지만 이름이 무작위 32자이고 게시가 끝나면 지운다.
    if not re.fullmatch(r"[0-9a-f]{32}\.mp4", name):
        return "", 404
    return send_from_directory(IG_DIR, name, mimetype="video/mp4", max_age=0)


REPORT_WHY = {"불쾌하거나 위험한 내용", "사실과 다른 내용", "그 밖"}


@app.post("/api/report")
def api_report():   # 앱의 [AI 글 신고] (스토어 'AI 생성 콘텐츠' 정책). 서버 기록에만 남긴다 — 무료 서버는 디스크가 사라져서.
    d = body()
    why, kind = str(d.get("reason", "")), str(d.get("kind", ""))
    if why not in REPORT_WHY or kind not in ("blog", "reels"):
        return jsonify(error="신고 이유를 골라 주세요"), 400
    note, text = str(d.get("note", ""))[:1000], str(d.get("excerpt", ""))[:500]
    print(f"[AI 글 신고] {why} · {kind} · 메모: {note[:200]!r} · 본문 앞: {text[:200]!r}", file=sys.__stdout__, flush=True)
    return jsonify(ok=True)


@app.get("/api/job/<jid>")
def api_job(jid):
    sweep()
    job = jobs.get(jid)
    if not job:
        return jsonify(status="error", error="작업을 찾지 못했어요 (서버가 다시 켜졌을 수 있어요). 다시 눌러 주세요."), 404
    return jsonify({k: v for k, v in job.items() if k != "t"} | {"elapsed": int(time.time() - job["t"])})


if __name__ == "__main__":
    if not PASSWORD:
        print("비밀번호 없이 켜요 (내 PC 전용). 다른 기기에서 쓰려면 Render 에 올려 주세요.")
    app.run(host="127.0.0.1", port=int(os.environ.get("PORT", 8000)), threaded=True)
