"""웹 서버 자가 점검: py test_server.py → 마지막 줄 '서버 점검 통과'. 진짜 제미나이는 부르지 않는다."""
import os
import time

os.environ["APP_PASSWORD"] = "pw1234"
os.environ["GEMINI_API_KEY"] = "fake"
import server  # noqa: E402

calls = []
REVISED = [{"media": 1, "text": "크림파스타가 진했어요"}, {"media": 2, "text": ""}, {"media": None, "text": "총평"}]   # 자동 고치기 답 (비우면 사진 빠진 답)


def fake_gemini(key, model, parts, wait=60, tries=5, **_):
    calls.append(parts)
    text = parts[0]["text"]
    if "체험단·리뷰 캠페인 화면" in text:
        return {"플랫폼": "레뷰", "분야": "맛집", "대상": "OO파스타", "필수키워드": "판교맛집", "최소사진수": "10",
                "마감일": "12월 31일까지", "키워드횟수": "3", "영상필수": "예", "소개": "수제 크림파스타가 대표 메뉴"}
    if "[수정 요청]" in text:
        return {"title": "판교맛집 OO파스타 후기", "blocks": REVISED or [{"문단": 1, "text": "고친 문단"}], "hashtags": ["#파스타"]}
    print("제미나이가 붐벼서 60초 기다렸다가 다시 시도해요 (1/4)")
    return {"title": "OO파스타 후기", "blocks": [{"media": 1, "text": "크림파스타가 진했어요"}, {"media": None, "text": "총평"}],
            "hashtags": ["#파스타"]}


server.bd.call_gemini = fake_gemini
c = server.app.test_client()


def wait(jid):
    for _ in range(50):
        r = c.get(f"/api/job/{jid}").get_json()
        if r["status"] != "run":
            return r
        time.sleep(0.05)
    raise AssertionError("작업이 끝나지 않음")


# 잠금
assert c.get("/").status_code == 200, "첫 화면은 누구나 열림 (로그인 창이 그 안에 있음)"
_r = c.get("/")
assert "script-src 'self'" in _r.headers["Content-Security-Policy"] and b"<script>" not in _r.data and c.get("/static/app.js").status_code == 200, "S-01 보안 정책"
assert c.get("/static/rules.js").status_code == 200 and _r.data.index(b"/static/rules.js") < _r.data.index(b"/static/app.js"), "공통 규칙 rules.js 를 app.js 보다 먼저"
assert all(c.get(f"/static/music/{m}.m4a").status_code == 200 for m in ("lofi", "acoustic", "beat", "piano")), "배경 음악 4곡"
assert b"localStorage.igToken" not in c.get("/static/app.js").data.replace(b"localStorage.getItem('igToken')", b""), "토큰은 IndexedDB 에"
assert c.get("/api/me").status_code == 401
assert c.post("/api/login", json={"password": "틀림"}).status_code == 401
server.fails.clear()
assert c.post("/api/login", json={"password": "pw1234"}).get_json()["ok"]
me = c.get("/api/me").get_json()
assert {k: me[k] for k in ("ok", "key", "naver")} == {"ok": True, "key": True, "naver": bool(server.NAVER_ID and server.NAVER_SECRET)}
assert me["minApp"] == server.MIN_APP and me["ai"]["total"] == len(server.MODELS) and "gemini-3.6-flash" not in server.MODELS   # F-02·F-03

info = {"유형": "체험단", "플랫폼": "레뷰", "제공받은것": "2인 식사권", "필수키워드": "판교맛집",
        "필수해시태그": "#판교맛집", "한줄평": "맛있었어요."}
media = [{"name": "id1", "kind": "사진", "b64": "AAAA"}, {"name": "id2", "kind": "영상", "b64": None}]

# 초안
r = wait(c.post("/api/draft", json={"info": info, "media": media}).get_json()["job"])
assert r["status"] == "done", r
d = r["result"]["first"]   # 자동 고치기 전 첫 초안 (화면의 [되돌리기])
assert d["notice"][0].startswith("[협찬] 본 포스팅은 레뷰 체험단을 통해 2인 식사권을"), d["notice"]
assert d["hashtags"][0] == "#판교맛집", "필수 해시태그가 맨 앞"
assert [b["media"] for b in d["blocks"]] == [1, 2, None], "AI 가 빠뜨린 영상은 마지막 사진 다음에 붙음"
assert d["media"][0]["file"] == "id1", "사진 이름 = 기기 보관함 id (순서를 바꿔도 사진을 찾을 수 있게)"
assert any("판교맛집" in w for w in r["result"]["firstWarns"]), "필수 키워드 경고"
assert "'판교맛집 넣어 줘'라고 요청" in " ".join(r["result"]["firstWarns"]), "화면이 한 번에 고치기 버튼을 만들 수 있는 모양"
assert "장면 이미지 없음" in calls[-2][3]["text"], "영상 장면이 없으면 AI 에 알려 줌"
assert "[수정 요청]" in calls[-1][0]["text"] and "판교맛집 넣어 줘" in calls[-1][0]["text"], "버튼으로 고칠 수 있는 경고는 자동으로 한 번 고침"
assert r["result"]["auto"] >= 1 and not any("판교맛집" in w for w in r["result"]["warns"]), "자동 고친 결과가 최종 초안"
# 더 길게는 자동으로 하지 않는다 (작성자가 내용을 더 줘야 함)
bd_made = server.bd.NO_MADEUP; _n = len(calls); server.auto_fix(info, d, ["본문이 짧아요 — 느낀 점을 더 적거나 '더 길게 써 줘'라고 요청"])
assert all("더 길게" not in str(x) for x in calls[_n:]), "더 길게는 자동 고치기 요청에 넣지 않음"
assert not calls[_n:] or bd_made in str(calls[-1]), "경고가 없어도 블로그는 '지어내지 말기'만 한 번 (평가 V03 P0-5)"
assert "지난 글에서 요청했던 방향" in server.bd.build_prompt({**info, "말투": "더 담백하게"}, [{"kind": "사진"}]), "내 말투가 초안 지시에 들어감"
assert c.post("/share-target").headers["Location"].endswith("/?share=nosw"), "서비스워커 없을 때 공유는 안내로"
assert c.get("/sw.js").status_code == 200
assert r["msg"].startswith("고칠 것"), "마지막 진행 안내(자동 고치기)가 화면 진행 메시지로"

# 평가 V04 P0-3: 고친 글이 더 나쁘면 받지 않는다
_i6 = {**info, "최소글자수": "0"}
_d6 = server.bd.assemble({"title": "판교맛집 OO파스타 후기", "blocks": [{"media": i, "text": f"사진 {i} 설명이 있는 문단이에요 고소"} for i in range(1, 7)], "hashtags": []}, _i6, [{"kind": "사진", "file": str(i)} for i in range(6)])
_w6 = server.bd.check(_d6, _i6)
def _try(blocks, title="판교맛집 OO파스타 후기", i=_i6):
    old = server.ask_ai
    server.ask_ai = lambda *a, **k: {"title": title, "blocks": blocks, "hashtags": []}
    try:
        return server.auto_fix(i, _d6, _w6)
    finally:
        server.ask_ai = old
_ok = [{"문단": i, "text": f"사진 {i} 설명이 있는 문단이에요"} for i in range(1, 7)]
assert _try(_ok), "지어낸 말만 빠진 글은 받음"
assert not _try([]), "빈 글"
assert _try(_ok[:3]) is False, "사진이 빠진 글"
assert _try([{**x, "text": "짧아요"} for x in _ok]) is False, "글이 많이 줄어든 글"
assert _try(_ok, title="OO파스타 후기") is False, "필수 키워드가 사라진 글"
assert _try([{**x, "text": x["text"] + (" 🍝 맛" if x["문단"] == 1 else "")} for x in _ok]), "지어낸 말이 줄었으면 이모지 경고 하나 늘어도 받음"
# 평가 V05 P0-2: AI 가 사진 번호를 바꿔 적어도 짝은 그대로, 설명을 다른 문단으로 옮기면 받지 않는다
_food = ["반찬 여섯 가지가 나왔어요 고소", "가게 외관은 갈색 벽이에요", "메뉴판에 가격이 적혀 있어요", "계란찜이 뚝배기에 담겨 나왔어요", "룸 좌석이 네 자리 있어요", "주차장이 건물 뒤에 있어요"]
_d6 = server.bd.assemble({"title": "판교맛집 OO파스타 후기", "blocks": [{"media": i, "text": t} for i, t in enumerate(_food, 1)], "hashtags": []}, _i6, [{"kind": "사진", "file": str(i)} for i in range(6)])
_w6 = server.bd.check(_d6, _i6)
_ok = [{"문단": i, "text": t.replace(" 고소", "")} for i, t in enumerate(_food, 1)]
_r = _try([{**x, "media": 7 - x["문단"]} for x in _ok])
assert _r and [(x["media"], x["text"][:3]) for x in _r[0]["blocks"][:6]] == [(i, t[:3]) for i, t in enumerate(_food, 1)], "사진 번호는 원래 글에서"
assert _try([{**x, "문단": {3: 4, 4: 3}.get(x["문단"], x["문단"])} for x in _ok]) is False, "메뉴판 사진에 계란찜 설명이 붙은 글"
def _ask_fix(req, blocks):   # 직접 고치기 (/api/revise)
    old, server.ask_ai = server.ask_ai, lambda *a, **k: {"title": "판교맛집 OO파스타 후기", "blocks": blocks, "hashtags": []}
    try: return [(x["media"], x["text"][:3]) for x in server.do_revise(_i6, _d6, req)["draft"]["blocks"][:5]]
    except RuntimeError as e: return str(e)
    finally: server.ask_ai = old
_cut2 = [x for x in _ok if x["문단"] != 2]
assert _ask_fix("2번 문단 빼 줘", _cut2) == [(i, _food[i - 1][:3]) for i in (1, 3, 4, 5, 6)], "번호를 지키면 빼도 짝은 그대로"
assert "짝을 헷갈려서" in _ask_fix("2번 문단 빼 줘", [{**x, "문단": i} for i, x in enumerate(_cut2, 1)]), "번호를 새로 매겨 사진이 밀린 글은 보여 주지 않음"
_sw = [{**x, "text": _food[{3: 4, 4: 3}.get(x["문단"], x["문단"]) - 1]} for x in _ok]
assert isinstance(_ask_fix("사진 3번이랑 4번이 서로 바뀌었어", _sw), list), "사진을 바꿔 달라는 요청은 그대로"
# 2026-12-28: 첫 자동 고치기는 사진을 다시 보고 짝까지 고친다. 더 어긋난 글은 받지 않는다
_see = [f"{i}: {s} | {s}" for i, s in enumerate(("반찬", "외관", "메뉴판", "계란찜", "룸 좌석", "주차장"), 1)]
def _look(first, fixed, photos):
    d = server.bd.assemble({"see": _see, "title": "판교맛집 OO파스타 후기", "blocks": [{"media": i, "text": t} for i, t in enumerate(first, 1)], "hashtags": []}, _i6, _d6["media"])
    got, old = [], server.ask_ai
    server.ask_ai = lambda parts, *a, **k: got.append(parts) or {"title": d["title"], "blocks": [{"문단": i, "text": t} for i, t in enumerate(fixed, 1)], "hashtags": []}
    try: return server.auto_fix(_i6, d, server.bd.check(d, _i6), photos), got[0]
    finally: server.ask_ai = old
_f2 = [t.replace(" 고소", "") for t in _food]
_off = _f2[:3] + ["밤에는 소음이 조금 커서 아쉬웠던 곳이에요"] + _f2[4:]
_r, _p = _look(_off, _f2, [{"text": "미디어 1 (사진)"}, {"inline_data": {"data": "AAAA"}}])
assert _r and not server.bd.apart(_r[0]) and len(_p) == 3 and server.bd.LOOK in _p[0]["text"], "사진을 함께 보내 어긋난 문단을 고침"
_r, _p = _look(_f2, _off, ())
assert _r is False and len(_p) == 1 and server.bd.LOOK not in _p[0]["text"], "고치다가 사진과 더 어긋난 글은 받지 않음"
for _bad in (None, "글", [1, "a"]):   # 고치기 답 모양이 틀려도 첫 초안은 남는다
    assert not _try(_bad), _bad
# 릴스는 장면·자막을 줄이는 것이 고치기의 일이라 줄었다고 버리지 않는다
_i7 = {**info, "채널": "인스타"}
_cut = lambda n, t: [{"media": i % 6 + 1, "sec": 4, "text": t} for i in range(n)]
_m7 = [{"kind": "사진", "file": str(i)} for i in range(6)]
_d7 = server.bd.assemble({"title": "커버", "blocks": _cut(6, "자막이 너무 길어서 화면을 다 가려 버리는 긴 줄이에요"), "hashtags": [], "caption": "캡션"}, _i7, _m7)
_w7 = server.bd.check(_d7, _i7)
assert any(server.ASK.search(w) for w in _w7), _w7
_ask, server.ask_ai = server.ask_ai, lambda *a, **k: {"title": "커버", "blocks": _cut(5, "짧은 자막"), "hashtags": [], "caption": "캡션"}
_r7 = server.auto_fix(_i7, _d7, _w7)
server.ask_ai = _ask
assert _r7 and len(_r7[1]) < len(_w7), "릴스 줄이기 고침은 받음 (검수에서 나옴)"
server.ask_ai = lambda *a, **k: {"title": "커버", "blocks": _cut(2, "짧은 자막"), "hashtags": [], "caption": "캡션"}
_r7 = server.auto_fix(_i7, _d7, _w7)
assert len(_r7[0]["blocks"]) == 6, "AI 가 장면째 지워도 되살린다"
assert server.lost(_d7, {**_d7, "blocks": _d7["blocks"][:2]}) and not server.lost(_d7, {**_d7, "blocks": _d7["blocks"][:5]}), "릴스가 아주 짧아진 고침은 받지 않음"
_mix, server.bd.mixed = server.bd.mixed, lambda *a: [1]
server.ask_ai = lambda *a, **k: {"title": "커버", "blocks": _cut(5, "짧은 자막"), "hashtags": [], "caption": "캡션"}
assert server.auto_fix(_i7, _d7, _w7), "릴스는 장면 짝 검사를 하지 않음 (장면을 빼면 마무리 자막이 옮겨 간다)"
server.ask_ai, server.bd.mixed = _ask, _mix
# 한도: 예비 AI 는 세지 않고, 체험단 글은 한도가 적어도 점검한다. 점검을 못 하면 화면에 알린다
_live = server.live_models
server.live_models = lambda models=None: ["gemini-a", "mistral:b", "openrouter:c", "openrouter:d"]
assert _try(_ok, i={**_i6, "유형": "내돈내산"}) is None and _try(_ok), "내돈내산은 건너뛰고 체험단은 점검"
server.live_models = lambda models=None: []
assert _try(_ok) is None
_r6 = server.do_draft(dict(info), [dict(m) for m in media])
assert server.NOT_CHECKED in _r6["warns"] and server.ASK.search(server.NOT_CHECKED), "점검을 못 했다는 안내와 버튼"
server.live_models = _live
# 새 작업이 없어도 요청이 오면 1시간 지난 결과를 지운다 (깨우기 /static/sw.js 포함)
server.jobs["old"] = {"status": "done", "t": time.time() - 3700}
os.makedirs(server.SHRINK_DIR, exist_ok=True)
_f, _wait, _old = (os.path.join(server.SHRINK_DIR, x) for x in ("test.mp4", "in_wait.mp4", "in_old.mp4"))
for _p, _t in ((_f, 700), (_wait, 700), (_old, 3700)):
    open(_p, "wb").close(); os.utime(_p, (time.time() - _t,) * 2)
server._swept = 0
assert server.app.test_client().get("/static/sw.js").status_code == 200 and "old" not in server.jobs and not os.path.exists(_f), "1시간 뒤 삭제"
assert os.path.exists(_wait) and not os.path.exists(_old), "줄이기 차례를 기다리는 원본은 1시간까지 둔다 (검수에서 나옴)"
os.remove(_wait)

# 수정
REVISED = None
r = wait(c.post("/api/revise", json={"info": info, "draft": d, "request": "판교맛집 넣어 줘"}).get_json()["job"])
new = r["result"]["draft"]
assert new["title"] == "판교맛집 OO파스타 후기" and len(new["blocks"]) == 1, "수정 때는 뺀 사진을 다시 붙이지 않음"
assert not any("판교맛집" in w for w in r["result"]["warns"])
assert c.post("/api/revise", json={"info": info, "draft": d, "request": " "}).status_code == 400

# 검사만 (AI 안 씀): 정보를 고치면 표시 문구가 따라 바뀜
n = len(calls)
r = c.post("/api/check", json={"info": {**info, "유형": "쿠팡", "쿠팡링크": "https://link.coupang.com/a/x"}, "draft": new}).get_json()
assert r["draft"]["link"] == "https://link.coupang.com/a/x" and "쿠팡 파트너스" in r["draft"]["notice"][-1]
assert len(calls) == n, "검사는 제미나이를 부르지 않음"

# 사용법 가이드 페이지는 비밀번호 없이 열림 (견본 화면만 있음)
g = server.app.test_client().get("/guide")
assert g.status_code == 200 and "먹놀키 헬퍼 사용법" in g.get_data(as_text=True)

# 안드로이드 앱 연결 파일도 비밀번호 없이 열림
a = server.app.test_client().get("/.well-known/assetlinks.json").get_json()
assert a[0]["target"]["package_name"] == server.ANDROID_APP

# 가이드 자동 채우기
r = wait(c.post("/api/guide", json={"text": "[레뷰] OO파스타 방문 체험 가이드 ... 사진 10장 이상"}).get_json()["job"])
assert r["result"]["대상"] == "OO파스타" and r["result"]["지도"] == "", r
assert r["result"]["마감일"] == "" and r["result"]["키워드횟수"] == "3" and r["result"]["영상필수"] == "예", "날짜 형식이 아니면 버림"
assert "YYYY-MM-DD" in calls[-1][0]["text"] and "금지사항" in calls[-1][0]["text"]
assert r["result"]["소개"] == "수제 크림파스타가 대표 메뉴", "가이드의 업체 소개도 칸으로"
assert c.post("/api/guide", json={"text": "짧음"}).status_code == 400

# 오류 안내
server.bd.call_gemini = lambda *a, **k: (_ for _ in ()).throw(RuntimeError("제미나이 무료 사용량이 찼어요."))
r = wait(c.post("/api/draft", json={"info": info, "media": media}).get_json()["job"])
assert r == {**r, "status": "error", "error": "제미나이 무료 사용량이 찼어요."}
assert c.get("/api/job/없는번호").status_code == 404
assert wait(c.post("/api/draft", json={"info": info, "media": []}).get_json()["job"])["error"] == "사진을 먼저 골라 주세요"

# 붐비면 다음 모델로 (아래 라우터 점검은 모델 호출 수를 세므로 자동 고치기가 끼지 않게 키워드 경고를 없앤다)
server.AUTO_FIX_WITHIN = -1   # 블로그는 경고가 없어도 '지어내지 말기'를 한 번 돌리므로(평가 V03) 라우터 점검에서는 끈다
info = {k: v for k, v in info.items() if k != "필수키워드"}
tried = []
def busy_first(key, model, parts, wait=60, tries=5, **_):
    tried.append(model)
    if len(tried) == 1:
        raise RuntimeError("제미나이 서버가 붐벼요. 잠시 뒤 다시 눌러 주세요.")
    return {"title": "t", "blocks": [], "hashtags": []}
server.bd.call_gemini = busy_first
r = wait(c.post("/api/draft", json={"info": info, "media": media}).get_json()["job"])
assert r["status"] == "done" and tried == server.MODELS[:2] and len(set(tried)) == 2, tried
assert "다른 모델" in r["msg"]
server.bd.call_gemini = lambda *a, **k: (_ for _ in ()).throw(RuntimeError("API 키가 맞지 않아요."))
assert wait(c.post("/api/draft", json={"info": info, "media": media}).get_json()["job"])["error"].startswith("제미나이 키가 맞지 않아요. Render"), "키 오류는 다른 모델로 넘기지 않고 웹용 안내로"

# 라우터: 한도가 찬 모델은 쉬게 두고 다음 모델로, 다음 요청에서는 처음부터 건너뜀
server.parked.clear()
tried = []
def daily_first(key, model, parts, think=None, **_):
    tried.append((model, think))
    if model == server.MODELS[0]:
        raise server.bd.Busy("제미나이 무료 사용량이 찼어요.", 8892)
    return {"title": "t", "blocks": [], "hashtags": []}
server.bd.call_gemini = daily_first
assert wait(c.post("/api/draft", json={"info": info, "media": media}).get_json()["job"])["status"] == "done"
assert [m for m, _ in tried] == server.MODELS[:2] and all(t == "low" for _, t in tried), tried
assert server.parked[server.MODELS[0]] - time.time() > 8000, "하루 한도는 풀릴 때까지 쉼"
tried.clear()
assert wait(c.post("/api/draft", json={"info": info, "media": media}).get_json()["job"])["status"] == "done"
assert [m for m, _ in tried] == [server.MODELS[1]], "쉬는 모델은 아예 부르지 않음 (시간 낭비 없음)"
tried.clear()
wait(c.post("/api/guide", json={"text": "[레뷰] OO파스타 방문 체험 가이드 ... 사진 10장 이상"}).get_json()["job"])
assert "lite" in tried[0][0], "가이드 읽기는 가벼운 모델부터"
# 모두 한도면 기다리지 않고 바로 안내
server.parked.update({m: time.time() + 9000 for m in server.MODELS})
r = wait(c.post("/api/draft", json={"info": info, "media": media}).get_json()["job"])
assert "오늘 제미나이 무료 사용량을 모두 썼어요" in r["error"], r
server.parked.clear()

# 비밀번호를 10번 틀리면 잠김, 이미 들어온 기기는 계속 사용
for _ in range(10):
    server.app.test_client().post("/api/login", json={"password": "x"})
assert server.app.test_client().post("/api/login", json={"password": "pw1234"}).status_code == 429
assert server.app.test_client().post("/api/login", json={"password": "pw1234"}, headers={"X-Forwarded-For": "9.9.9.9"}).status_code == 200, "다른 주소는 안 잠김"
assert c.get("/api/me").status_code == 200
server.fails.clear()
# 비밀번호를 바꾸면 예전 쿠키는 무효
server.TAG = "다른값"
assert c.get("/api/me").status_code == 401

# 기기 간 동기화: 승인 회원은 서버 비밀번호 없이 통과, 대기 회원은 reason=pending, 응답에 수파베이스 주소 (동기화설계안 결정 5)
_sync, _ok = server.SYNC, server.member_ok
server.SYNC = {"url": "https://x.supabase.co", "key": "sb_publishable_x"}
server.member_ok = lambda t: {"good": True, "wait": "pending"}.get(t, False)
_c = server.app.test_client()
_r = _c.get("/api/me")
assert _r.status_code == 401 and _r.get_json()["sync"] == server.SYNC and "reason" not in _r.get_json()
assert _c.get("/api/me", headers={"Authorization": "Bearer wait"}).get_json()["reason"] == "pending"
assert _c.get("/api/me", headers={"Authorization": "Bearer good"}).get_json()["sync"] == server.SYNC
server.member_ok = _ok
import io, json, base64 as _b64
def _jwt(name, iss=None, exp=None, role="authenticated"):
    c = {"iss": iss if iss is not None else "https://x.supabase.co/auth/v1", "exp": exp or time.time() + 3600, "role": role, "n": name}
    return "eyJhbGciOiJIUzI1NiJ9." + _b64.urlsafe_b64encode(json.dumps(c).encode()).decode().rstrip("=") + ".sig"
_T1, _T2, _TD = _jwt("t1"), _jwt("t2"), _jwt("down")
_sburl, server.SB_URL = server.SB_URL, "https://x.supabase.co"
server.SYNC = server.SYNC or {"url": server.SB_URL, "key": "sb_publishable_x"}
_calls = []
def _open(req, timeout=0):
    _calls.append(req.full_url)
    if "/auth/v1/user" in req.full_url:
        if req.headers["Authorization"] == "Bearer " + _TD:
            raise server.urllib.error.HTTPError(req.full_url, 503, "", {}, None)
        body = b'{"id":"u1"}'
    else:
        body = b'[{"status":"approved"}]' if req.headers["Authorization"] == "Bearer " + _T1 else b'[{"status":"pending"}]'
    return io.BytesIO(body)
_uo, server.urllib.request.urlopen = server.urllib.request.urlopen, _open
server.members.clear()
_a = (server.member_ok(_T1), server.member_ok(_T1)); assert _a == (True, True) and len(_calls) == 2, ("1분 기억", _a, len(_calls))
assert server.member_ok(_T2) == "pending"
assert server.member_ok(_TD) is False and server.member_ok(_TD) is False and len(_calls) == 6, "수파베이스 장애는 기억하지 않음"
assert "t1" not in str(server.members), "기억은 해시로만"
assert server.member_ok("아무글자") is False and len(_calls) == 6, "JWT 모양이 아니면 묻지 않음"
for _bad in (_jwt("a", iss="https://evil.supabase.co/auth/v1"), _jwt("b", exp=time.time() - 5), _jwt("c", role="anon"), _jwt("d", exp=time.time() + 99999), "eyJ.bad!!.x"):
    assert server.member_ok(_bad) is False
assert len(_calls) == 6, "발급처·만료·역할이 틀린 표는 수파베이스에 묻지 않음"
def _open429(req, timeout=0):
    _calls.append(req.full_url); raise server.urllib.error.HTTPError(req.full_url, 429, "", {}, None)
server.urllib.request.urlopen = _open429
_T3 = _jwt("t3")
assert server.member_ok(_T3) is False and server.member_ok(_T3) is False and len(_calls) == 8, "429 는 기억하지 않음"
server.urllib.request.urlopen, server.SYNC = _uo, _sync
server.SB_URL = _sburl
server.members.clear()
assert server.SB_URL in server.CSP or not server.SYNC, "CSP 에 수파베이스 주소"
_i = c.get("/").data
assert _i.index(b"/static/rules.js") < _i.index(b"/static/sync.js") < _i.index(b"/static/app.js"), "sync.js 는 rules.js 와 app.js 사이"
_sj = c.get("/static/sync.js").data.decode()
assert "sb_secret" not in _sj and "localStorage" not in _sj, "비밀 키 없음, 로그인 표는 IndexedDB 에"
print("동기화 점검 통과")

# 비밀 파일이 올라가지 않는지
ignore = open(os.path.join(os.path.dirname(__file__), ".gitignore"), encoding="utf-8").read()
assert "설정.txt" in ignore.splitlines(), "API 키 파일은 GitHub 에 올리지 않음"


# 느린 모델이 있으면 다음 모델에도 함께 물어보고 먼저 온 답을 쓴다 (기다림 줄이기)
import time as _t
_real = server.bd.call_gemini
def _fake(key, m, parts, **k):
    if m == "slow":
        _t.sleep(3); return {"who": "slow"}
    if m == "busy":
        raise server.bd.Busy("붐빔", 60)
    return {"who": m}
server.bd.call_gemini, server.KEY = _fake, server.KEY or "x"
server.parked.clear()
t0 = _t.time(); assert server.ask_ai([], models=["slow", "fast"], hedge=0.3) == {"who": "fast", "_m": "fast"} and _t.time() - t0 < 2
assert server.ask_ai([], models=["busy", "fast"], hedge=5) == {"who": "fast", "_m": "fast"} and "busy" in server.parked
server.parked.clear()
assert server.ask_ai([], models=["slow"], hedge=0.3) == {"who": "slow", "_m": "slow"}
server.bd.call_gemini = _real; server.parked.clear()

# 인스타 릴스 바로 올리기 (가짜 인스타로)
import io, subprocess as _sp, imageio_ffmpeg
server.TAG = hashlib_tag = server.hashlib.sha256(server.PASSWORD.encode()).hexdigest()[:16]
c = server.app.test_client(); c.post("/api/login", json={"password": "pw1234"})
assert server.check_caption("[광고] 협찬\n맛있어요 #파스타", True)
for bad in ["맛있어요\n[광고]", "x" * 2201, " ".join(f"#t{i}" for i in range(31))]:
    try: server.check_caption(bad, True); raise AssertionError(bad[:20])
    except ValueError: pass
seen = []
def fake_graph(method, url, **p):
    seen.append((method, url.rsplit("/", 1)[-1], p))
    if p.get("fields") == "followers_count": return {"followers_count": 1234}   # 평가 V02 3단계 팔로워 자동
    if url.endswith("/me"): return {"user_id": "17841", "username": "mukno", "account_type": "MEDIA_CREATOR"}
    if url.endswith("/assigned_instagram_accounts"): assert url.startswith(server.FB); return {"data": [{"id": "17842", "username": "muknol"}]}
    if url.endswith("refresh_access_token"): return {"access_token": "NEWTOKEN" * 4}
    if url.endswith("/media") and method == "GET": return {"data": posted}
    if url.endswith("/media"):
        assert p["thumb_offset"] == "1500", "표지 = 첫 장면 가운데"
        assert p["media_type"] == "REELS" and p["video_url"].startswith("https://x.onrender.com/ig-video/")
        name = p["video_url"].rsplit("/", 1)[-1]
        r = c.get(f"/ig-video/{name}"); assert r.status_code == 200 and r.data[4:8] == b"ftyp", "인스타가 가져갈 영상이 열림"
        return {"id": "C1"}
    if url.endswith("/C1"): return {"status_code": "FINISHED" if len(seen) > 4 else "IN_PROGRESS"}
    if url.endswith("media_publish"): posted.append({"id": "M1", "caption": "[광고] 협찬\n맛있어요", "permalink": "https://www.instagram.com/reel/abc/"}); return {"id": "M1"}
    if url.endswith("/M1"): return {"permalink": "https://www.instagram.com/reel/abc/"}
    if url.endswith("/insights"): return {"data": [{"name": "reach", "values": [{"value": 120}]}, {"name": "saved", "total_value": {"value": 4}}]}
    raise AssertionError(url)
posted = []
server.graph, server.IG_POLL = fake_graph, 0.01
assert c.post("/api/ig/me", json={"token": "T" * 30, "refresh": True}).get_json()["token"] == "NEWTOKEN" * 4
server.PUBLIC_URL = ""
assert c.post("/api/ig/reel", data={"token": "T" * 30, "caption": "a"}).status_code == 400, "내 PC 서버에선 안내만"
server.PUBLIC_URL = "https://x.onrender.com"
webm = os.path.join(server.tempfile.gettempdir(), "t_reel.webm")   # 브라우저 녹화처럼 소리 없는 webm
_sp.run([imageio_ffmpeg.get_ffmpeg_exe(), "-y", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc=size=720x1280:rate=25:duration=3",
         "-c:v", "libvpx-vp9", "-b:v", "1M", webm], check=True)
for f in os.listdir(server.IG_DIR) if os.path.isdir(server.IG_DIR) else []:
    os.remove(os.path.join(server.IG_DIR, f))   # 지난 점검의 상태 파일
r = c.post("/api/ig/reel", data={"token": "T" * 30, "caption": "[광고] 협찬\n맛있어요", "ad": "1", "thumb": "1500",
                                 "video": (open(webm, "rb"), "reel.webm", "video/webm")}, content_type="multipart/form-data")
res = wait(r.get_json()["job"]) if r.status_code == 200 else r.get_json()
for _ in range(400):
    if res.get("status") != "run": break
    _t.sleep(0.05); res = c.get(f"/api/job/{r.get_json()['job']}").get_json()
assert res["status"] == "done", res
assert res["result"]["url"] == "https://www.instagram.com/reel/abc/" and not [f for f in os.listdir(server.IG_DIR) if not f.startswith("state_")], "게시 뒤 영상 지움"
# B-05 중복 게시 방지: 같은 캡션을 또 누르면 올리지 않고 처음 결과를 돌려줌 / 상태 파일이 사라져도(서버 재시작) 최근 게시물로 막음
n_post = sum(1 for m, u, _ in seen if u == "media_publish")
again = lambda: wait(c.post("/api/ig/reel", data={"token": "T" * 30, "caption": "[광고] 협찬\n맛있어요", "ad": "1",
                     "video": (io.BytesIO(b"x"), "r.mp4", "video/mp4")}, content_type="multipart/form-data").get_json()["job"])
assert again()["result"]["already"]
for f in os.listdir(server.IG_DIR): os.remove(os.path.join(server.IG_DIR, f))
assert again()["result"]["already"] and sum(1 for m, u, _ in seen if u == "media_publish") == n_post, "두 번 올라가지 않음"
assert c.post("/api/ig/check", json={"token": "T" * 30, "caption": "[광고]  협찬\n맛있어요"}).get_json()["found"]["id"] == "M1"
assert c.post("/api/ig/check", json={"token": "T" * 30, "caption": "다른 글"}).get_json()["found"] is None
assert c.post("/api/ig/insights", json={"token": "T" * 30, "ids": ["M1"]}).get_json()["insights"]["M1"] == {"reach": 120, "saved": 4}
# 직접 올리고 링크만 넣은 글 (2026-12-28): 게시물 목록에서 링크로 번호를 찾아 성과까지. 둘째 쪽에 있어도, /p/·/reel/ 가 달라도 같은 게시물
_g = server.graph
def _pages(method, url, **p):
    if url.endswith("/media") and method == "GET" and p.get("fields") == "id,permalink":
        if p.get("after") == "A2": return {"data": [{"id": "M77", "permalink": "https://www.instagram.com/reel/Hand_My-1/"}], "paging": {"cursors": {"after": "A3"}}}
        return {"data": [{"id": "M76", "permalink": "https://www.instagram.com/p/Photo123/"}], "paging": {"cursors": {"after": "A2"}, "next": "x"}}
    if url.endswith("/M76/insights") and "watch_time" in p["metric"]: raise RuntimeError("인스타가 거절했어요: metric")   # 사진 게시물에는 평균 시청이 없음
    return _g(method, url, **p)
server.graph = _pages
_u = "https://www.instagram.com/p/Hand_My-1/?igsh=abc"
_r = c.post("/api/ig/insights", json={"token": "T" * 30, "ids": ["M1"], "urls": [_u, "https://instagram.com/mukno/p/Photo123/", "https://www.instagram.com/reel/NotMine99/", "https://www.instagram.com/share/reel/Hand_My-1/"]}).get_json()
assert _r["found"] == {_u: "M77", "https://instagram.com/mukno/p/Photo123/": "M76"}, _r
assert set(_r["insights"]) == {"M1", "M76", "M77"} and all(v == {"reach": 120, "saved": 4} for v in _r["insights"].values()), _r
server.graph = _g
# 통합 로그인(2026~ 새 앱) 시스템 사용자 토큰 EAA…: graph.facebook.com, 계정 번호는 /me/assigned_instagram_accounts, 연장 안 함
_eaa = "EAA" + "x" * 30
assert c.post("/api/ig/me", json={"token": _eaa, "refresh": True}).get_json() == {"username": "muknol", "id": "17842", "type": "", "token": None, "followers": 1234}
assert c.post("/api/ig/check", json={"token": _eaa, "caption": "[광고] 협찬\n맛있어요"}).get_json()["found"]["id"] == "M1"
assert [u for m, u, _ in seen[-3:]] == ["assigned_instagram_accounts", "17842", "media"] and not any(u == "refresh_access_token" for m, u, p in seen if p.get("access_token") == _eaa)
assert c.post("/api/ig/reel", data={"token": "T" * 30, "caption": "맛있어요", "ad": "1",
              "video": (io.BytesIO(b"x"), "r.mp4", "video/mp4")}, content_type="multipart/form-data").status_code == 400, "광고 표시 없으면 거절"
assert c.get("/ig-video/../server.py").status_code == 404 and c.get("/ig-video/abc.mp4").status_code == 404
# R-02 현장음: 소리 있는 영상은 소리를 살리고(평균 음량 -40dB 초과), 없는 영상만 무음 트랙
snd = os.path.join(server.tempfile.gettempdir(), "t_snd.webm")
_sp.run([imageio_ffmpeg.get_ffmpeg_exe(), "-y", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc=size=360x640:rate=25:duration=2",
         "-f", "lavfi", "-i", "sine=frequency=440:duration=2", "-c:v", "libvpx-vp9", "-b:v", "500k", "-c:a", "libopus", snd], check=True)
out_mp4 = snd + ".mp4"
server.to_reel_mp4(snd, out_mp4)
vol = _sp.run([imageio_ffmpeg.get_ffmpeg_exe(), "-hide_banner", "-i", out_mp4, "-af", "volumedetect", "-f", "null", "-"], capture_output=True).stderr.decode(errors="replace")
mean = float(__import__("re").search(r"mean_volume: (-?[\d.]+) dB", vol).group(1))
assert mean > -40, f"현장음 평균 음량 {mean}dB"
os.remove(out_mp4); os.remove(snd)
# 화질 회의(2026-12-20): 앱이 만든 규격 영상은 다시 압축하지 않고 복사, 브라우저 녹화·keep 없음은 High 로 다시 압축
assert server.reel_copyable("Stream #0:0: Video: h264 (High) (avc1 / 0x31637661), yuv420p(tv, bt709, progressive), 1080x1920, 12000 kb/s, 30 fps, 30 tbr")
assert not server.reel_copyable("Video: h264 (High 10), yuv420p10le(tv, bt2020nc), 1080x1920, 30 fps") and not server.reel_copyable("Video: hevc (Main), yuv420p, 1080x1920, 30 fps")
assert not server.reel_copyable("Video: h264 (High), yuv420p(progressive), 3840x2160, 30 fps") and not server.reel_copyable("Video: h264 (High), yuv420p, 1080x1920, 15 fps")
app_mp4 = os.path.join(server.tempfile.gettempdir(), "t_app.mp4")
_sp.run([imageio_ffmpeg.get_ffmpeg_exe(), "-y", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc=size=360x640:rate=30:duration=1",
         "-c:v", "libx264", "-pix_fmt", "yuv420p", "-bf", "0", app_mp4], check=True)
def _vmd5(f):
    return _sp.run([imageio_ffmpeg.get_ffmpeg_exe(), "-loglevel", "error", "-i", f, "-map", "0:v", "-c", "copy", "-f", "md5", "-"], capture_output=True).stdout
for keep, same in ((True, True), (False, False)):
    server.to_reel_mp4(app_mp4, out_mp4, keep)
    info = _sp.run([imageio_ffmpeg.get_ffmpeg_exe(), "-hide_banner", "-i", out_mp4], capture_output=True).stderr.decode(errors="replace")
    assert (_vmd5(out_mp4) == _vmd5(app_mp4)) == same and "Audio: aac" in info, (keep, info[-300:])
    assert same or "h264 (High)" in info, info[-300:]
    os.remove(out_mp4)
os.remove(app_mp4)

# 릴스는 가벼운 모델부터 (빠름), 블로그는 글 잘 쓰는 모델부터
assert server.models_for("reels")[0] in server.LITE and server.models_for("blog") == server.BLOG and server.models_for(None) == server.BLOG and not set(server.BLOG) & set(server.LITE)   # 블로그는 가벼운 모델 없이 (평가 V02 1단계)
_seen = []
_ask = server.ask_ai
server.ask_ai = lambda parts, models=server.MODELS, **kw: (_seen.append(models), _ask(parts, models, **kw))[1]
server.do_draft({"채널": "인스타", "유형": "내돈내산", "분야": "맛집", "대상": "견본"}, [{"name": "a", "kind": "사진", "b64": ""}])
server.ask_ai = _ask
assert _seen[0] is server.SEES, "릴스 초안은 가벼운 모델 먼저 (사진 못 읽는 Groq 는 뺌)"

# 내 말투 배우기: 짧으면 거절, 길면 말투 한 줄 (빈칸 정리)
assert c.post("/api/mystyle", json={"text": "짧은 글"}).status_code == 400
_ask = server.ask_ai
server.ask_ai = lambda parts, models=server.MODELS, **kw: (_seen.append(parts[0]["text"]), {"말투": "어미 ~했어요 /  문장 짧게 / '진짜' 자주"})[1]
r = c.post("/api/mystyle", json={"text": "오늘은 판교 파스타집에 다녀왔어요. " * 20}).get_json()
server.ask_ai = _ask
assert "문장 말투'만 뽑아" in _seen[-1] and "판교 파스타집" in _seen[-1], "붙여넣은 글을 말투 뽑기 프롬프트로 보냄"
assert r["style"] == "어미 ~했어요 / 문장 짧게 / '진짜' 자주", r

# 주소 자동 채우기: 키가 있고 주소 칸이 비면 네이버 지역 검색 결과로 채움 (진짜 네이버는 부르지 않음)
server.NAVER_ID, server.NAVER_SECRET = "id", "secret"
_real = server.naver_local
server.naver_local = lambda q: [{"title": "<b>옥동식</b> <b>하남점</b>", "roadAddress": "경기 하남시 미사강변대로 1", "address": ""}]
fi = {"분야": "맛집", "유형": "내돈내산", "대상": "옥동식 하남점"}
assert server.fill_address(fi) == "경기 하남시 미사강변대로 1" and fi["지도"] == "경기 하남시 미사강변대로 1"
assert server.fill_address({**fi, "지도": "내가 쓴 주소"}) == "", "적어 둔 주소는 건드리지 않음"
assert c.get("/api/me").get_json()["naver"] is True
server.naver_local = _real
server.NAVER_ID = ""
assert server.naver_local("옥동식") == [] and server.fill_address(dict(fi, 지도="")) == "", "키가 없으면 조용히 건너뜀"
print("서버 점검 통과")


# AI 글 신고 (스토어 정책)
c = server.app.test_client()
assert c.post("/api/report", json={"reason": "그 밖", "kind": "blog"}).status_code == 401, "로그인해야 신고"
c.post("/api/login", json={"password": "pw1234"})
assert c.post("/api/report", json={"reason": "사실과 다른 내용", "kind": "reels", "note": "가격이 틀림", "excerpt": "가" * 900}).get_json() == {"ok": True}
assert c.post("/api/report", json={"reason": "아무거나", "kind": "blog"}).status_code == 400
assert c.post("/api/report", json={"reason": "그 밖", "kind": "x"}).status_code == 400
print("신고 점검 통과")


# 무료 AI 3곳 (제미나이가 다 찼을 때) + 회원별 하루 AI 한도
import io as _io, json as _json, base64 as _b64x
_sent = []
def _chat_open(req, timeout=0):
    body = _json.loads(req.data)
    _sent.append((req.full_url, req.headers.get("Authorization"), body))
    if "groq" in req.full_url:
        raise server.urllib.error.HTTPError(req.full_url, 429, "", {"retry-after": "120"}, None)
    return _io.BytesIO(_json.dumps({"choices": [{"message": {"content": '```json\n{"title": "대신 쓴 글"}\n```'}}]}).encode())
_uo2, server.urllib.request.urlopen = server.urllib.request.urlopen, _chat_open
_parts = [{"text": "글을 써 줘"}, {"inline_data": {"mime_type": "image/jpeg", "data": "QUJD"}}]
assert server.bd.call_chat("https://api.mistral.ai/v1", "k1", "mistral-medium-latest", _parts) == {"title": "대신 쓴 글", "_v": ""}, "껍데기 벗기고 읽기"
_u, _a, _b = _sent[-1]
assert _u == "https://api.mistral.ai/v1/chat/completions" and _a == "Bearer k1" and _b["response_format"] == {"type": "json_object"}
assert _b["messages"][0]["content"][1]["image_url"]["url"] == "data:image/jpeg;base64,QUJD" and "provider" not in _b, "사진은 data 주소로"
server.bd.call_chat("https://openrouter.ai/api/v1", "k2", "openrouter/free", _parts[:1], deny_training=True)
assert _sent[-1][2]["messages"][0]["content"] == "글을 써 줘" and _sent[-1][2]["provider"] == {"data_collection": "deny"}, "글만이면 문자열, OpenRouter 는 학습 거절"
try:
    server.bd.call_chat("https://api.groq.com/openai/v1", "k3", "openai/gpt-oss-120b", _parts[:1]); assert False
except server.bd.Busy as e:
    assert e.retry == 120, "429 는 알려 준 만큼 쉬게"
# 라우터: 제미나이가 모두 쉬는 중이면 키가 있는 곳으로 넘어감, 키 없는 곳은 목록에 없음
_ex, _gm, _pk = dict(server.EXTRA), server.bd.call_gemini, dict(server.parked)
server.EXTRA["mistral"] = ("https://api.mistral.ai/v1", "k1")
def _gbusy(*a, **k): raise server.bd.Busy("찼어요", 3600)
server.bd.call_gemini = _gbusy
_ms = [m for m in server.MODELS if ":" not in m] + server._names("mistral", ["mistral-medium-latest"])
assert _ms[-1] == "mistral:mistral-medium-latest"
assert server.EXTRA["groq"][1] or server._names("groq", ["x"]) == [], "키 없는 곳은 목록에 없음"
assert server.ask_ai(_parts, _ms, budget=30) == {"title": "대신 쓴 글", "_v": "", "_m": "mistral:mistral-medium-latest"} and "mistral" in _sent[-1][0], "제미나이가 다 차면 Mistral"
server.urllib.request.urlopen, server.EXTRA, server.bd.call_gemini = _uo2, _ex, _gm
server.parked.clear(); server.parked.update(_pk)
# 회원별 하루 한도: 다 쓰면 429, 다른 회원은 그대로, 비밀번호 주인은 제한 없음
_ok2, server.member_ok = server.member_ok, lambda t: True
def _tok(sub):
    return "eyJhbGciOiJIUzI1NiJ9." + _b64x.urlsafe_b64encode(_json.dumps({"sub": sub}).encode()).decode().rstrip("=") + ".sig"
_lim, server.AI_PER_DAY = server.AI_PER_DAY, 2
server.used.clear()
_m = server.app.test_client()
_h = {"Authorization": "Bearer " + _tok("m1")}
assert _m.post("/api/mystyle", json={}, headers=_h).status_code != 429
assert _m.post("/api/mystyle", json={}, headers=_h).status_code != 429
_r = _m.post("/api/mystyle", json={}, headers=_h)
assert _r.status_code == 429 and "2번" in _r.get_json()["error"], "세 번째는 막힘"
assert _m.get("/api/me", headers=_h).status_code == 200, "AI 아닌 요청은 그대로"
assert _m.post("/api/mystyle", json={}, headers={"Authorization": "Bearer " + _tok("m2")}).status_code != 429, "다른 회원은 따로"
_o = server.app.test_client(); _o.post("/api/login", json={"password": "pw1234"})
assert all(_o.post("/api/mystyle", json={}).status_code != 429 for _ in range(3)), "비밀번호 주인은 제한 없음"
server.member_ok, server.AI_PER_DAY = _ok2, _lim
server.used.clear()
print("무료 AI·회원 한도 점검 통과")

# 평가 V02 1단계: 잘못된 요청은 500 대신 400, 진행 중 작업 수, 모델 이름 기록
_b = server.app.test_client(); _b.post("/api/login", json={"password": "pw1234"})
_junk = [None, "글", [1, 2], {"info": "x"}, {"draft": "x"}, {"draft": {"blocks": 1, "media": []}}, {"media": "x"}, {"media": [1]}]
for _u in ("/api/draft", "/api/revise", "/api/check", "/api/guide", "/api/mystyle"):
    for _j in _junk:
        _r = _b.post(_u, data=json.dumps(_j), content_type="application/json")
        assert _r.status_code < 500, (_u, _j, _r.status_code)
    assert _b.post(_u, data="{깨진", content_type="application/json").status_code == 400, _u
assert _b.get("/health").get_json() == {"ok": True, "running": server.running()}
assert "running" in _b.get("/api/me").get_json()
_d = server.tag({"kind": "blog"}, {"_m": "gemini-flash-latest", "_v": "gemini-3.5-flash"}, _w := [])
assert _d["model"] == "gemini-flash-latest → gemini-3.5-flash" and not _w
server.tag({"kind": "blog"}, {"_m": "mistral:mistral-medium-latest", "_v": ""}, _w)
assert _w and "예비 AI" in _w[0]
print("요청 검사·모델 기록 점검 통과")

# 영상 사본 줄이기 (영상공유설계안_V01): 로그인 필요 · 이름 모양 검사 · 한 번 내려주고 지움
assert server.app.test_client().get("/api/media/shrunk/" + "a" * 32).status_code == 401
os.makedirs(server.SHRINK_DIR, exist_ok=True)
_n = "b" * 32
open(os.path.join(server.SHRINK_DIR, _n + ".mp4"), "wb").write(b"mp4")
assert _b.get("/api/media/shrunk/../x").status_code == 404 and _b.get("/api/media/shrunk/" + "B" * 32).status_code == 404
_r = _b.get("/api/media/shrunk/" + _n)
assert _r.status_code == 200 and _r.data == b"mp4" and _r.mimetype == "video/mp4"
assert _b.get("/api/media/shrunk/" + _n).status_code == 404   # 두 번째는 없음
assert _b.post("/api/media/shrink", data={}).status_code == 400
print("영상 사본 점검 통과")

# 평가 V03 P0 (2026-12-20): 엉뚱한 모양 400 · 사진 릴스에 Groq 없음 · 자동 고치기는 지어낸 말이 줄었을 때 받음
for _u in ("/api/ig/me", "/api/ig/check", "/api/ig/insights", "/api/report", "/api/login"):
    assert _b.post(_u, json=[1]).status_code == 400, _u
assert _b.post("/api/check", json={"info": {}, "draft": {"blocks": [1], "media": []}}).status_code == 400
assert not any(m.startswith("groq:") for m in server.SEES)
_old = ["'웨이팅·고소' 은 작성자가 말하지 않은 내용이에요 — 'x'라고 요청", "a"]
assert server.made(_old) == 2 and server.rest(_old) == ["a"]
assert server.rest(["글이 공백 제외 700자로 짧은 편이에요", "b"]) == ["b"], "짧다는 경고는 받는 기준에서 뺀다"
print("평가 V03 P0 서버 점검 통과")

# 기기가 그림을 한 장도 못 읽은 영상(blind)은 릴스에 넣지 않고 알린다. 모두 못 읽었으면 예전대로
_mb = server.media_meta([{"name": "a", "kind": "사진", "b64": "x"}, {"name": "v", "kind": "영상"}, {"name": "w", "kind": "영상", "sheet": "x", "dur": 9}])
assert [m.get("blind") for m in _mb] == [None, True, None], _mb
_ab = {"title": "커버", "open": [{"media": 2, "start": 0, "sec": 1.5}], "blocks": [{"media": 2, "sec": 1.5, "text": "훅"}, {"media": 1, "sec": 3, "text": "국밥"}], "hashtags": [], "caption": "캡션"}
_db = server.bd.assemble(_ab, _i7, _mb)
assert {b["media"] for b in _db["blocks"]} == {1, 3} and any("2번은 이 기기에서 열리지" in w for w in server.bd.check(_db, _i7)), _db["blocks"]
assert server.bd.assemble(_ab, _i7, [{**m, "blind": True} for m in _mb])["blocks"], "모두 못 읽어도 초안은 나온다"
print("열리지 않는 영상 빼기 통과")

# 릴스 음성 (2026-12-29): 문장 맞추기 · 쉼으로 나누기 · 한도 찬 모델 건너뛰기 · 엉뚱한 요청 400
_vd = {"kind": "reels", "blocks": [{"media": 1, "sec": 2, "text": "국물이 맑아요"}, {"media": 2, "sec": 3, "text": "수육국밥 11,000원 😋"}, {"media": 1, "sec": 2, "text": ""}], "cardShare": "보내기", "media": []}
_vi = {"한줄평": "국물이 맑고 깔끔"}
_vs = server.bd.voice_scenes(_vd)
assert [s for s, _ in _vs] == [2, 3, 2, server.bd.CARD_SEC], _vs
_say = server.bd.voice_lines({"say": ["국물이 맑아요!", "웨이팅이 길어도 재방문 의사 있어요", "가" * 60]}, _vi, _vd, [None, None, None, "내가 쓴 말"])
assert _say == ["국물이 맑아요!", "수육국밥 11,000원", "", "내가 쓴 말"], _say   # 지어낸 말·너무 긴 말은 자막으로, 작성자가 쓴 말은 그대로
_log = "silence_start: 0\nsilence_end: 0.1\nsilence_start: 1.0\nsilence_end: 1.6\nsilence_start: 1.9\nsilence_end: 2.05\nsilence_start: 2.7\nsilence_end: 3.4\nsilence_start: 4.4\nsilence_end: 4.9"
_sg = server.split_say(_log, 4.9, ["가나다라마", "바사아자차", "카타파하가"])
assert _sg == [(0.1, 1.0), (1.6, 2.7), (3.4, 4.4)], _sg   # 짧은 쉼(0.15초)은 문장 안의 쉼
assert server.split_say(_log, 4.9, ["가"] * 9) is None and server.split_say(_log, 4.9, ["가", "나", "가" * 80]) is None
# 신나게 읽어 문장 사이 쉼(0.1초)이 문장 안 쉼(0.15초)보다 짧아도 글자 수로 제자리를 찾는다 (2026-12-30)
_sg = server.split_say("silence_start: 1.0\nsilence_end: 1.1\nsilence_start: 2.5\nsilence_end: 2.65\nsilence_start: 4.1\nsilence_end: 4.2", 5.2, ["가" * 7, "나" * 21, "다" * 7])
assert _sg and [round(a, 2) for a, _ in _sg] == [0, 1.1, 4.2], _sg
# 짧거나 자막을 그대로 읽은 토막은 다시 써 달라고 한다, 알맞으면 그대로
_v2 = {**_vd, "blocks": _vd["blocks"][:2]}
_ok = ["뽀얀 국밥인데 국물이 이렇게 맑아요?", "만 천 원짜리 수육국밥인데 국물에 고기까지 올라와요!", "이 표는 지금 저장해 두고 같이 갈 분께도 보내 주세요!"]
assert server.bd.voice_thin({"say": _ok}, _v2, _vi) == "", server.bd.voice_thin({"say": _ok}, _v2, _vi)
assert "2번" in server.bd.voice_thin({"say": ["국물", "수육국밥 11,000원", "저장"]}, _v2, _vi), "자막 그대로"
assert server.bd.voice_thin({"say": [_ok[0], "수육국밥 11,000원", _ok[2]]}, _v2, _vi).startswith("아래 토막"), "하나만 짧아도 다 합쳐 모자라면 다시 (릴스회의_V05 3차: 짧은 대본이 빈틈의 원인)"
# 첫 글자 뒤의 짧은 막힘(0.15초)을 앞의 조용한 곳으로 알고 버리지 않는다 · 붙여 읽어 쉼이 0.1초도 안 되면 못 나눈 것 (V02 음성은 '닭'이 잘려 있었다)
assert server.split_say("silence_start: 0.15\nsilence_end: 0.29\nsilence_start: 1.4\nsilence_end: 1.7", 3.1, ["가" * 7] * 2)[0][0] == 0
assert server.split_say("silence_start: 1.4\nsilence_end: 1.47", 2.9, ["가" * 7] * 2) is None
_tts, _n = server.call_tts, []
def _fake(m, lines, who):
    _n.append(m)
    if len(_n) == 1:
        raise server.bd.Busy("가득", 60)
    if len(_n) == 2:
        raise RuntimeError("모양")
    return b"".join(((b"\x00\x20" * 60 + b"\x00\xe0" * 60) * 100) + b"\x00\x00" * 12000 for _ in lines)
server.call_tts = _fake
_out = server.do_voice(_vi, _vd, "f", ["하나 둘", "셋 넷", "", "다섯 여섯"])
assert _out.get("audio") and _n == server.TTS_MODELS[:3] and server.parked[_n[0]] > time.time(), _out.keys()
_n[:] = [0] * 9
server.call_tts = lambda *a: (_ for _ in ()).throw(server.bd.Busy("가득", 60))
assert server.do_voice(_vi, _vd, "m", ["하나"] * 4).get("limit") is True
for _m in server.TTS_MODELS:
    server.parked.pop(_m, None)
# 한도가 아닌 실패는 fail (하루 기다리라고 하지 않게) · 모두 빈 문장은 까닭을 알림 · 너무 긴 문장은 long
server.call_tts = lambda *a: (_ for _ in ()).throw(RuntimeError("시간"))
_f = server.do_voice(_vi, _vd, "m", ["하나"] * 4)
assert _f.get("fail") is True and "limit" not in _f, _f
try:
    server.do_voice(_vi, _vd, "m", [""] * 4)
    assert False, "빈 문장"
except ValueError as e:
    assert "모두 비어" in str(e)
server.call_tts = lambda m, lines, who: b"".join(((b"\x00\x20" * 60 + b"\x00\xe0" * 60) * 1000) + b"\x00\x00" * 12000 for _ in lines)
assert server.do_voice(_vi, _vd, "f", ["하나 둘", "셋 넷", "", "다섯 여섯"]).get("long") is True
server.call_tts = _tts
assert _b.post("/api/voice", json={"info": {}, "draft": {"kind": "blog", "blocks": [{}], "media": []}}).status_code == 400
assert _b.post("/api/voice", json={"info": {}, "draft": {"kind": "reels", "blocks": [], "media": []}}).status_code == 400
assert "/api/voice" in server.AI_PATHS
print("릴스 음성 점검 통과")
