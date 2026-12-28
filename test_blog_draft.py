"""AI 없이 돌리는 자가 점검. 실행: py test_blog_draft.py  →  '점검 통과' 가 나오면 정상."""
import tempfile
from pathlib import Path

from PIL import Image

import blog_draft as b
REAL_CALL = b.call_gemini  # 아래에서 가짜로 바꾸기 전 진짜 함수 (한도 오류 점검용)

# info.txt 읽기: 설명(# ...)은 지우고 해시태그는 살림, 숫자 추출
info = b.parse_info("""유형: 체험단                 # 제품리뷰 / 쿠팡 / 체험단
제공받은것: 2인 식사권
플랫폼: 레뷰
필수키워드: 판교맛집, 판교파스타
필수해시태그: #판교맛집 #OO파스타
최소사진수: 3장
최소글자수: 1,500
""")
assert info["유형"] == "체험단", info
assert b.split_list(info["필수해시태그"]) == ["#판교맛집", "#OO파스타"]
# 붙여 쓴 해시태그도 하나씩 떼고, AI 가 준 태그와 겹치면 한 번만
assert b.hashtag_list("#하남맛집#동네맛집, 곰탕", "#곰탕", "#a#b") == ["#하남맛집", "#동네맛집", "#곰탕", "#a", "#b"]
assert b.num(info["최소사진수"]) == 3 and b.num(info["최소글자수"]) == 1500

# 설정.txt 는 = 로 구분
assert b.parse_settings("API_KEY = abc\nMODEL=gemini-x\n") == {"API_KEY": "abc", "MODEL": "gemini-x"}

# 고정 문구: 체험단 표시 / 쿠팡 고지 / 대가 없으면 없음
assert "레뷰 체험단" in b.disclosure(info)[0]
assert b.disclosure({"유형": "쿠팡", "제공받은것": "청소기"})[-1] == b.COUPANG_NOTICE
assert b.disclosure({"유형": "제품리뷰"}) == []

with tempfile.TemporaryDirectory() as d:
    folder = Path(d)
    # 파일 이름 순서와 촬영 순서를 일부러 반대로
    for name, when in [("a.jpg", "2026:12:20 13:00:00"), ("b.jpg", "2026:12:20 12:00:00")]:
        exif = Image.Exif()
        exif[306] = when
        Image.new("RGB", (40, 30), "red").save(folder / name, exif=exif)
    (folder / "c.heic").write_bytes(b"")
    media, skipped = b.list_media(folder)
    assert [m["file"] for m in media] == ["b.jpg", "a.jpg"], media
    assert skipped == ["c.heic"]

    # AI 답변 흉내: 사진 1만 쓰고, 범위 밖 번호(9)·필수 키워드 누락·[확인 필요] 포함
    ai = {"title": "판교맛집 다녀왔어요",
          "blocks": [{"media": 1, "text": "입구예요"}, {"media": 9, "text": "가격은 [확인 필요]"}],
          "hashtags": ["판교맛집", "#파스타"]}
    draft = b.assemble(ai, info, media)
    assert [x["media"] for x in draft["blocks"]] == [1, 2, None], "빠진 사진 2는 마지막 사진 다음에 (한줄평 뒤로 안 밀림)"
    assert draft["hashtags"] == ["#판교맛집", "#OO파스타", "#파스타"], draft["hashtags"]
    warns = " / ".join(b.check(draft, info))
    for w in ["사진이 2장", "최소 1500자", "판교파스타", "[확인 필요]"]:
        assert w in warns, (w, warns)
    assert "광고 표시" not in warns

    # 대가를 적지 않은 제품리뷰는 표시 문구 누락 경고
    assert any("광고 표시" in w for w in b.check(b.assemble(ai, {}, media), {}))

    # 미리보기 만들기 (제미나이 대신 위 답변을 돌려줌). 프로그램이 저장한 info.json 을 읽음
    b.call_gemini = lambda key, model, parts: ai
    b.write_info(folder, {"유형": "체험단", "제공받은것": "식사권", "한줄평": "맛있었음\n주차 불편"})
    assert b.read_info(folder)["한줄평"] == "맛있었음\n주차 불편"
    out, warns = b.make_draft(folder, "가짜키", "가짜모델")
    page = out.read_text(encoding="utf-8")
    assert "체험단을 통해 식사권을 무상으로" in page and "<mark>[확인 필요]</mark>" in page and "c.heic" in page
    assert (folder / "초안.json").exists() and warns
    assert "문단 1" in page and "사진 2" in page, "수정 요청용 번호 표시"

    # 수정 요청: 요청 글이 AI 에 전달되고, 이전 초안·기록이 남음
    sent = []
    b.call_gemini = lambda key, model, parts: sent.append(parts) or {**ai, "blocks": [{"문단": 1, "text": "입구예요"}, {"문단": 2, "text": "가격은 18,000원"}]}
    out, warns = b.revise(folder, "가짜키", "가짜모델", "문단 2 가격은 18,000원")
    page = out.read_text(encoding="utf-8")
    assert "18,000원" in sent[0][0]["text"] and "문단 2" in sent[0][0]["text"]
    assert "가격은 18,000원" in page and "<mark>" not in page
    assert (folder / "초안_이전.json").exists() and "18,000원" in (folder / "수정기록.txt").read_text(encoding="utf-8")
    assert "1번째 수정본" in page

    # "사진 1 빼 줘" → 수정 때는 빠진 사진을 다시 붙이지 않음
    b.call_gemini = lambda key, model, parts: {**ai, "blocks": [{"문단": 2, "text": "가격은 18,000원"}]}
    out, warns = b.revise(folder, "가짜키", "가짜모델", "사진 1 빼 줘")
    d = b.read_draft(folder)
    assert [x["media"] for x in d["blocks"]] == [2] and d["revision"] == 2

    # 한 단계 되돌리기 → 사진 1 이 다시 있음, 한 번 더 → 다시 빠짐
    b.undo(folder)
    assert [x["media"] for x in b.read_draft(folder)["blocks"]] == [1, 2]
    b.undo(folder)
    assert [x["media"] for x in b.read_draft(folder)["blocks"]] == [2]

    # 네이버용 내보내기: 번호·경고 없는 순수 글 + 글 순서대로 01_ 사진
    d = b.read_draft(folder)
    text = b.export_text(d)
    assert text.startswith(d["title"]) and "[협찬]" in text and "[사진 01]" in text and "문단" not in text
    out = b.export_media(folder, d)
    assert [f.name for f in out.iterdir()] == ["01_a.jpg"], "글에 남은 사진만, 글 순서대로"

# 표시 문구 조사·[협찬]
assert b.josa("식사권") == "을" and b.josa("서비스") == "를" and b.josa("OO") == "을(를)"
assert b.disclosure({"유형": "체험단", "제공받은것": "2인 식사권", "플랫폼": "레뷰"}) == \
    ["[협찬] 본 포스팅은 레뷰 체험단을 통해 2인 식사권을 무상으로 제공받아 작성한 후기입니다."]
assert b.disclosure({"유형": "체험단"})[0].startswith("[협찬] 본 포스팅은 체험단을 통해 서비스를")

# 위험 표현·주소 줄
d = b.assemble({"title": "t", "blocks": [{"media": None, "text": "내돈내산 최저가"}], "hashtags": []},
               {"유형": "체험단", "지도": "판교역로 1", "제공받은것": "x"}, [])
w = " ".join(b.check(d, {"유형": "체험단"}))
assert "내돈내산" in w and "최저가" in w and d["place"] == "판교역로 1" and "위치: 판교역로 1" in b.export_text(d)

# 가이드 추가 조건: 키워드 횟수(부족·과다), 제목 키워드, 영상 필수, 금지 사항
info = {"유형": "제품리뷰", "제공받은것": "x", "필수키워드": "판교맛집", "키워드횟수": "3", "제목키워드": "파스타", "영상필수": "예",
        "금지사항": "다른 업체 언급 금지"}
media = [{"file": "a", "kind": "사진"}]
d = b.assemble({"title": "후기", "blocks": [{"media": 1, "text": "판교맛집 좋아요"}], "hashtags": []}, info, media)
w = " ".join(b.check(d, info))
assert "본문에 1번이에요. 최소 3번" in w and "'판교맛집 본문에 3번 이상 넣어 줘'라고 요청" in w
assert "제목에 '파스타' 가 없어요" in w and "영상이 필수" in w
d = b.assemble({"title": "파스타 후기", "blocks": [{"media": 1, "text": "판교맛집 " * 9}], "hashtags": []}, info, media)
w = " ".join(b.check(d, info))
assert "9번이라 너무 많아요" in w and "제목에" not in w
assert not any("영상" in x for x in b.check(d, {**info, "영상필수": "아니오"}))
assert b.yes("예") and b.yes("필수") and not b.yes("") and not b.yes("없음") and not b.yes("아니요")
r = b.rules(info)
assert "제목에는 다음 키워드를 꼭 넣는다: 파스타" in r and "3번 이상, 8번 이하" in r and "다른 업체 언급 금지" in r
assert "주인공이 다른 사진은 묶지 않는다" in b.build_prompt(info, media) and "2~4장씩" not in b.build_prompt(info, media)
assert "제목에는 다음 키워드" not in b.rules({"필수키워드": "x"}), "조건이 없으면 줄도 없음"

# 내돈내산: 표시 문구 없음, '내돈내산' 허용, 주소 줄 포함. 할인·서비스를 받았으면 [협찬] + 다시 금지
own = {"유형": "내돈내산", "지도": "판교역로 1"}
d = b.assemble({"title": "t", "blocks": [{"media": None, "text": "내돈내산 후기 최저가"}], "hashtags": []}, own, [])
w = " ".join(b.check(d, own))
assert d["notice"] == [] and d["place"] == "판교역로 1" and "내돈내산" not in w and "최저가" in w and "표시 문구가 없어요" not in w
assert "'내돈내산'이라고 밝혀도" in b.rules(own) and "가게 된 계기" in b.build_prompt(own, [])
gift = {**own, "제공받은것": "음료 서비스"}
d = b.assemble({"title": "t", "blocks": [{"media": None, "text": "내돈내산 후기"}], "hashtags": []}, gift, [])
assert d["notice"][0].startswith("[협찬]") and "'내돈내산'" in " ".join(b.check(d, gift)) and "대가를 부정하는 말" in b.rules(gift)
assert b.disclosure({**own, "제공받은것": "없음"}) == []

# 설정 저장·읽기
import shutil as _sh
b.ROOT = Path(tempfile.mkdtemp())
assert b.read_settings() == ("", "gemini-flash-latest")
(b.ROOT / "설정.txt").write_text("API_KEY=old\nNAVER_CLIENT_ID=nid\n", encoding="utf-8")
b.write_settings("키123", "m1")
assert b.read_settings() == ("키123", "m1") and b.settings()["NAVER_CLIENT_ID"] == "nid", "키를 바꿔도 네이버 키 줄은 남음"
_sh.rmtree(b.ROOT)

# 한도 오류는 Busy 로, 하루 한도는 retryDelay 만큼 쉬게
import urllib.error as _ue, urllib.request as _ur, io as _io
def _fail(body, code):
    def f(*a, **k): raise _ue.HTTPError("u", code, "x", {}, _io.BytesIO(body.encode()))
    return f
_orig = _ur.urlopen
_ur.urlopen = _fail('{"error":{"details":[{"quotaId":"GenerateRequestsPerDayPerProjectPerModel-FreeTier"},{"retryDelay":"8892s"}]}}', 429)
try:
    REAL_CALL("k", "m", [{"text": "x"}], tries=1)
    raise AssertionError("오류가 나야 함")
except b.Busy as e:
    assert e.retry == 8892, e.retry
_ur.urlopen = _fail("{}", 503)
try:
    REAL_CALL("k", "m", [{"text": "x"}], tries=1)
    raise AssertionError("오류가 나야 함")
except b.Busy as e:
    assert e.retry == 60
_ur.urlopen = _orig
assert "수제 크림파스타" in b.build_prompt({"유형": "체험단", "소개": "수제 크림파스타"}, [{"kind": "사진"}]), "가게 소개가 초안 지시에 들어감"

# 인스타 릴스: 장면은 미디어가 꼭 있고, 해시태그 5개, 표시 문구는 캡션 첫 줄, 고치기·다시 검사도 릴스 그대로
ig = {"채널": "인스타", "유형": "체험단", "플랫폼": "레뷰", "제공받은것": "2인 식사권", "필수해시태그": "#a #b #c #d #e #f", "필수키워드": "판교맛집"}
assert "릴스" in b.build_prompt(ig, [{"kind": "사진"}]) and "블로그 글 초안" not in b.build_prompt(ig, [{"kind": "사진"}])
r = b.assemble({"title": "커버", "blocks": [{"media": 2, "sec": 30, "text": "훅"}, {"media": None, "text": "버림"}], "caption": "판교맛집 좋아요", "hashtags": ["#g"]},
               ig, [{"file": "a", "kind": "사진"}, {"file": "b", "kind": "영상"}])
assert r["kind"] == "reels" and [x["media"] for x in r["blocks"]] == [2, 1] and r["blocks"][0]["sec"] == 10
assert r["hashtags"] == ["#a", "#b", "#c", "#d", "#e"] and r["notice"][0].startswith("[광고] 레뷰 체험단") and r["ad"] == "광고"
assert any("5개까지" in w for w in b.check(r, ig)) and not any("캡션에 없어요" in w for w in b.check(r, ig))
assert "릴스 편집자" in b.build_revise_prompt(ig, r, "자막 짧게")
assert b.assemble(r, {**ig, "채널": ""}, r["media"], fill_missing=False)["kind"] == "reels", "다시 검사해도 릴스 유지"
assert b.assemble(r, ig, r["media"], fill_missing=False, kind="blog").get("kind") is None
assert b.insta_notice({"유형": "내돈내산"}) == [] and b.insta_notice({"유형": "쿠팡"})[0].startswith("[광고] 쿠팡")

# 맛집은 글 종류와 상관없이 가게 이름으로 찾은 네이버 지도 링크 줄, 쿠팡·맛집 아닌 제품은 없음
m = b.assemble({"title": "t", "blocks": [], "hashtags": []}, {"유형": "제품리뷰", "분야": "맛집", "대상": "판교 OO파스타", "지도": "성남시 분당구 판교역로 1"}, [])
assert m["map"].startswith("https://map.naver.com/p/search/") and m["mapName"] == "네이버 지도"
assert "🗺️ 네이버 지도: https://map.naver.com" in b.export_text(m) and "[장소" not in b.export_text(m)
assert b.assemble({"title": "t", "blocks": [], "hashtags": []}, {"유형": "제품리뷰", "분야": "가전", "대상": "청소기", "지도": "x"}, [])["map"] == ""
assert b.assemble({"title": "t", "blocks": [], "hashtags": []}, {"유형": "쿠팡", "분야": "맛집", "대상": "밀키트", "지도": "x"}, [])["map"] == ""
nm = {"유형": "내돈내산", "분야": "맛집", "대상": "정자동 국밥"}
assert any("주소 칸이 비어" in w for w in b.check(b.assemble({"title": "t", "blocks": [], "hashtags": []}, nm, []), nm)), "맛집인데 주소 없으면 알려 줌"
assert b.naver_map(nm).endswith(b.urllib.parse.quote("정자동 국밥")), "주소가 없어도 가게 이름으로 지도 링크"

# 「솔직 단골노트」 스타일: 규칙에 들어가고, 제목·본문 문장·자막 이모지는 검사가 잡는다 (소제목·✔ 줄은 통과)
assert "단골 친구가 결론부터" in b.build_prompt({"유형": "체험단", "분야": "맛집"}, []) and "단골 친구가 결론부터" in b.build_prompt({"유형": "체험단", "분야": "맛집", "채널": "인스타"}, [])
assert "🍽️ 메뉴 이야기" in b.signature({"분야": "맛집"}) and "💁 받아 보니" in b.signature({"유형": "체험단", "분야": "뷰티"}) and "📦 구성" in b.signature({"유형": "제품리뷰", "분야": "가전"})
ok = {"title": "판교 크림파스타 맛집 OO파스타 솔직후기", "notice": [], "link": "", "hashtags": [], "media": [],
      "blocks": [{"media": None, "text": "🍽️ 메뉴 이야기\n크림이 꾸덕했어요."}, {"media": None, "text": "✅ 한눈에 정리\n✔ 좋았던 점: 양\n✔ 아쉬운 점: 간"}]}
assert not [w for w in b.check(ok, {}) if "이모지" in w], "소제목·✔ 줄 이모지는 경고하지 않음"
bad = {**ok, "title": "판교 파스타 🍝", "blocks": [{"media": None, "text": "정말 맛있어요 😋 최고 👍 또 올게요 ✨"}]}
w = b.check(bad, {})
assert any("제목에 이모지" in x for x in w) and any("본문 문장 속 이모지가 3개" in x for x in w)
r = {"kind": "reels", "title": "판교 파스타", "notice": [], "link": "", "hashtags": [], "media": [{"kind": "사진"}], "caption": "c",
     "blocks": [{"media": 1, "sec": 2, "text": "진짜일까? 🤔"}, {"media": 1, "sec": 2, "text": "꾸덕 😋"}, {"media": 1, "sec": 2, "text": "정착 ✨"}]}
assert any("자막 이모지" in x for x in b.check(r, {}))
assert "📍 위치: 성남시 분당구 판교역로 1" in b.export_text(m)   # 국내 가게도 주소·네이버 지도 줄이 자동으로

lk = b.assemble({"title": "t", "blocks": [{"media": None, "text": "[나만의 스타일 「솔직 단골노트」]"}, {"media": None, "text": "결론부터 말하면 좋았어요."}], "hashtags": []}, {"유형": "내돈내산"}, [])
assert [x["text"] for x in lk["blocks"]] == ["결론부터 말하면 좋았어요."], "스타일 이름이 글에 새어 나오면 지운다"
assert "글에 쓰지 않는다" in b.signature({}) and "지어내지 않는다" in b.signature({})

# 해외 주소는 구글 지도 (이름 + 주소로 검색), 국내는 네이버 지도
for addr in ("1-2-3 Jingumae, Shibuya City, Tokyo", "일본 도쿄도 시부야구 진구마에 1-2-3", "東京都渋谷区神宮前1-2-3"):
    g = b.assemble({"title": "t", "blocks": [], "hashtags": []}, {"유형": "내돈내산", "분야": "맛집", "대상": "이치란 라멘", "지도": addr}, [])
    assert g["mapName"] == "구글 지도" and g["map"].startswith("https://www.google.com/maps/search/?api=1&query=") and b.urllib.parse.quote("이치란 라멘") in g["map"], addr
    assert "🗺️ 구글 지도: https://www.google.com/maps/" in b.export_text(g)
assert m["mapName"] == "네이버 지도" and "🗺️ 네이버 지도:" in b.export_text(m)   # 국내 가게는 네이버 지도 줄이 자동으로
assert not b.abroad({"유형": "내돈내산", "분야": "맛집", "지도": "서울 송파구 올림픽로 300"}) and not b.abroad({"유형": "내돈내산", "분야": "맛집", "지도": "성남시 분당구 판교역로 1"})
assert "네이버 지도:" in b.export_text({**m, "map": "https://map.naver.com/p/search/x", "mapName": None}), "예전 초안(지도 이름 없음)은 네이버 지도로"

# 인터뷰 질문 답은 사실로 살려 쓰라고 블로그·릴스 규칙에 들어가고, 짧다는 경고는 질문으로 안내
assert "'질문: 답'" in b.rules({}) and "'질문: 답'" in b.reels_rules({})
short = b.check({"title": "t", "notice": [], "link": "", "hashtags": [], "media": [], "blocks": [{"media": None, "text": "짧음"}]}, {"최소글자수": "1000"})
assert any("질문에 더 답하거나" in w for w in short)

# 릴스 길이: 기본 20초(2026-12-20). 사진이 적으면 사진 장면을 3.5초까지 늘림, 사진이 많으면 그대로, 16초 미만은 경고
M = lambda n: [{"kind": "사진"}] * n
bl = [{"media": i + 1, "sec": 1.5 if i == 0 else 2.0, "text": ""} for i in range(6)]
b.stretch(bl, M(6)); assert round(sum(x["sec"] for x in bl), 1) == 19 and bl[0]["sec"] == 1.5
bl = [{"media": i + 1, "sec": 2.0, "text": ""} for i in range(12)]
b.stretch(bl, M(12)); assert all(x["sec"] == 2.0 for x in bl)
bl = [{"media": i + 1, "sec": 2.0, "text": ""} for i in range(2)]
b.stretch(bl, M(2)); assert bl[1]["sec"] == 3.5
# 영상 재료가 남으면 안 쓴 구간을 자막 없는 컷으로 더해 20초 (폰에서 14초짜리 스노쿨링 초안)
bl = [{"sec": 3, "media": 2, "start": .5, "text": "훅"}, {"sec": 3, "media": 1, "text": "어디"}, {"sec": 4, "media": 3, "start": .5, "text": "a"}, {"sec": 4, "media": 2, "start": 5, "text": "끝"}]
b.stretch(bl, [{"kind": "사진"}, {"kind": "영상", "dur": 14.0}, {"kind": "영상", "dur": 21.5}])
assert round(sum(x["sec"] for x in bl), 1) >= 20 and bl[-1]["text"] == "끝" and all(x["text"] or x.get("start") for x in bl), bl
assert "같이 갈 사람에게 보내" in b.reels_rules({})

# 분야 = 블로그 카테고리: 분야별 소제목·제목, 육아 일상은 일기, 예전 분야(가전·육아)는 새 이름으로
assert b.area({"분야": "가전"}) == "제품" and b.area({"분야": "육아"}) == "육아템" and b.area({}) == ""
assert "👶 아기랑 가 보니" in b.signature({"분야": "아기랑 맛집", "유형": "내돈내산"}) and "6가지" in b.signature({"분야": "아기랑 맛집"})
assert "🧸 놀아 보니" in b.flow({"분야": "아이랑 갈 곳", "유형": "체험단"})
assert "⛳ 쳐 보니" in b.signature({"분야": "골프", "유형": "내돈내산"})
assert "📅 오늘 있었던 일" in b.signature({"분야": "육아 일상", "유형": "내돈내산"}) and "📅" in b.flow({"분야": "육아 일상", "유형": "내돈내산"})
assert "✅ 한눈에 정리" not in b.signature({"분야": "육아 일상", "유형": "내돈내산"})
assert b.flow({"분야": "육아템", "유형": "쿠팡"}) == b.TEMPLATES["쿠팡"]
assert b.has_place({"분야": "다이빙", "유형": "제품리뷰"}) and not b.has_place({"분야": "육아템", "유형": "제품리뷰"})
assert set(b.HEADS) <= set(b.AREAS) and set(b.POINTS) <= set(b.AREAS)
assert b.CAUTION.get(b.area({"분야": "육아"}))   # 예전 육아 글도 효능 단정 검사

# 주소 칸에 지도 링크를 붙여넣으면 그 링크를 지도로 쓰고, 📍 위치 줄에는 넣지 않는다
gi = {"유형": "내돈내산", "분야": "맛집", "대상": "이치란", "지도": "https://www.google.com/maps/search/?api=1&query=x"}
assert b.map_link(gi) == ("구글 지도", gi["지도"]) and b.address(gi) == ""
assert b.map_link({**gi, "지도": "https://naver.me/abc"})[0] == "네이버 지도"
assert b.address({**gi, "지도": "경기 하남시 감이로 17"}) == "경기 하남시 감이로 17"

# 작성자가 말하지 않은 웨이팅·재방문 의사는 경고 (자동 고치기 버튼 문구 포함)
ri = {"유형": "내돈내산", "분야": "맛집", "대상": "이치란", "한줄평": "맵기 5단계가 딱 좋았어요"}
assert b.untold("웨이팅 끝에 만난 소스 / 진짜 맛있어서 또 갈 집", ri) == "웨이팅·또 갈", "말하지 않은 것을 모두 모아 한 번에 알림"
assert b.untold("진짜 맛있어서 또 갈 집", ri) == "또 갈"
assert b.untold("또 갈 집", {**ri, "한줄평": "다음에 또 가고 싶어요"}) == ""
assert b.untold("맵기 5단계 정착", ri) == ""
rp = b.build_reels_prompt(ri, [{"kind": "사진"}])
assert "둘째 장면 자막에는 가게" in rp and "되풀이하지 않는다" in rp

# 국내 가게 글: 글 끝에 주소 + 가게 이름으로 찾은 네이버 지도 링크가 자동으로 (해외는 구글 지도)
pi = {"유형": "내돈내산", "분야": "맛집", "대상": "옥동식 하남점", "지도": "경기 하남시 감이로 17", "채널": "블로그"}
pm = [{"file": "1.jpg", "kind": "사진"}]
pd = b.assemble({"title": "t", "blocks": [{"media": 1, "text": "돼지곰탕은 14,000원 이며 맑았어요"}], "hashtags": []}, pi, pm)
assert pd["place"] == "경기 하남시 감이로 17" and pd["map"].endswith(b.urllib.parse.quote("옥동식 하남점"))
assert "14,000원이며" in pd["blocks"][0]["text"]
pd2 = b.assemble({"title": "t", "blocks": [{"media": 1, "text": "x"}, {"media": None, "text": "[장소 넣기: 옥동식 하남점] ← 예전 자리 표시"}], "hashtags": []}, pi, pm, fill_missing=False)
assert not any(x["text"].startswith("[장소 넣기") for x in pd2["blocks"]) and pd2["map"]   # 예전 초안을 고치면 자리 표시 대신 지도 줄
assert "📍 위치: 경기 하남시 감이로 17" in b.export_text(pd) and "🗺️ 네이버 지도:" in b.export_text(pd)
jp = b.assemble({"title": "t", "blocks": [], "hashtags": []}, {**pi, "대상": "이치란", "지도": "일본 도쿄 신바시"}, pm)
assert jp["map"].startswith("https://www.google.com/maps") and not any(x["text"].startswith("[장소") for x in jp["blocks"])
assert "대표 메뉴" in b.signature(pi) and "되풀이하지 않는다" in b.signature(pi)

# 릴스 위치 칩·정보 카드 (릴스디벨롭안_V01)
assert b.card_rows([["메뉴", "라멘"], ["가격", "980엔"], ["x"], "bad", ["", "y"]]) == [["메뉴", "라멘"], ["가격", "980엔"]]
assert b.card_rows([["메뉴", "라멘"]]) == [["메뉴", "라멘"]] and b.card_rows(None) == []
assert len(b.card_rows([["a", "b"]] * 9)) == 5
assert b.carry({"title": "새"}, {"kind": "reels", "pin": "성수동", "card": [["a", "b"]]})["pin"] == "성수동"
assert b.carry({"pin": ""}, {"kind": "reels", "pin": "성수동"})["pin"] == ""
assert "pin" in b.reels_rules({}) and "card" in b.reels_rules({})

# 블로그 디벨롭 (블로그디벨롭안_V01): 제목 겹침·말하지 않은 재방문·사진 설명·방문 달
assert b.twice("도쿄 신바시 라멘 맛집 이치란 신바시점 솔직후기") == "신바시"
assert b.twice("도쿄 신바시 라멘 맛집 이치란 솔직후기") == "" and b.twice("아기랑 맛집 아기 의자") == ""
fi = {"분야": "맛집", "유형": "내돈내산", "한줄평": "국물이 진했어요"}
fd = b.assemble({"title": "도쿄 신바시 라멘 맛집 이치란 신바시점 내돈내산 솔직후기",
                 "blocks": [{"media": 1, "cap": "▲ 돈코츠 라멘", "text": "✔ 재방문: 있음"}, {"media": None, "cap": "x", "text": "끝"}], "hashtags": []},
                fi, [{"file": "1.jpg", "kind": "사진"}])
assert fd["blocks"][0]["cap"] == "돈코츠 라멘" and "cap" not in fd["blocks"][1]
fw = " ".join(b.check(fd, fi))
assert "재방문" in fw and "두 번" in fw and "30자" in fw and "짧은 편" in fw and "질문에" in fw
assert "재방문" not in " ".join(b.check(fd, {**fi, "한줄평": "또 갈 거예요"}))
# 주소 자동 채우기: 가게 이름 낱말이 모두 이름·주소에 있을 때만 (엉뚱한 주소 대신 비워 둠)
items = [{"title": "<b>옥동식</b> 서교점", "roadAddress": "서울 마포구 양화로7길 44-10", "address": "서울 마포구 서교동"},
         {"title": "<b>옥동식</b> <b>하남점</b>", "roadAddress": "경기 하남시 미사강변대로 1", "address": "경기 하남시 망월동"}]
assert b.pick_address("옥동식 하남점", items) == "경기 하남시 미사강변대로 1"
assert b.pick_address("정자동 OO국밥", [{"title": "OO국밥 정자점", "roadAddress": "경기 성남시 분당구 정자일로 1", "address": "경기 성남시 분당구 정자동 1"}]).startswith("경기 성남시")
assert b.pick_address("옥동식 미사점", items) == "" and b.pick_address("x", []) == ""
assert b.needs_address({"분야": "맛집", "유형": "내돈내산", "대상": "옥동식 하남점"})
assert not b.needs_address({"분야": "맛집", "유형": "내돈내산", "대상": "옥동식", "지도": "주소 있음"}) and not b.needs_address({"분야": "제품", "유형": "체험단", "대상": "청소기"})
assert b.untold("다음번에 방문한다면 면 추가까지", fi) == "다음번에" and b.untold("다음번에 또", {"한줄평": "다음에 또 올래요"}) == ""
assert "방문 기준" in b.when(fi) and "방문" not in b.when({"분야": "제품"})
assert "정해진 첫마디" in b.signature(fi) and "cap" in b.rules(fi)

# 내 예전 글에서 배운 말투: 블로그 프롬프트에만 들어간다 (릴스는 짧은 자막이라 뺌)
assert "평소 말투" in b.style_rule({"내글말투": "어미 ~했어요"}) and "~했어요" in b.style_rule({"내글말투": "어미 ~했어요"})
assert b.style_rule({"내글말투": "어미 ~했어요", "채널": "인스타"}) == "" and b.style_rule({}) == ""
assert b.untold("국물이 진해서 속이 확 풀리더라구요", {"한줄평": "국물이 진했어요"}) == "속이 확"
assert b.untold("또 오고 싶고 입맛에 맞았어요", {}) == "재방문·입맛에" or "입맛에" in b.untold("또 오고 싶고 입맛에 맞았어요", {})
assert b.untold("속이 풀리는 맛", {"한줄평": "해장으로 딱"}) == "" and b.untold("입맛에 잘 맞았어요", {}) == "입맛에"

# 8.5 계획 (PRD_점수8.5고도화_V01): 예시 일반화·방문 달·반복·소제목 불일치·제목 끝말·쿠팡 링크 두 곳·내 인스타 줄
assert "신바시" not in b.rules(fi) and "돈코츠" not in b.rules(fi) and "성수동" not in b.reels_rules({})   # B-02
assert "2025년 7월 방문 기준" == b.when({**fi, "방문일": "2025:07:03 12:00:00"}) and b.when({**fi, "방문일": "x"}) == b.when(fi)   # B-03
assert b.untold("웨이팅이 있었어요", {"한줄평": "한 줄로 말하면 맛있어요"}) == "웨이팅" and b.untold("웨이팅이 있었어요", {"한줄평": "줄 서서 먹었어요"}) == ""   # '한 줄'은 웨이팅 말이 아니다
assert b.untold("또 갈래요", {"한줄평": "또한 친절했어요"}) == "또 갈" and b.untold("또 갈래요", {"한줄평": "또 가고 싶어요"}) == ""
assert b.repeats("15,000원 국밥. 국밥 15,000원. 또 15,000원. ✔ 가격 15,000 원") == [("15,000원", 4)] and b.repeats("15,000원 결론, 본문 15,000원, ✔ 15,000원") == []
assert b.head_of("📍 판교역 3분\n본문") == ("📍 판교역 3분", "본문") and b.head_of("✔ 좋았던 점: x") == ("", "✔ 좋았던 점: x")
assert b.head_off([{"text": "📍 웨이팅 15분\n바로 들어갔어요"}]) == 1 and b.head_off([{"text": "📍 웨이팅 15분\n15 분 기다렸어요"}]) == 0
assert b.ending({"대상": "a"}, True) in ("솔직후기", "방문 후기", "다녀온 후기") and b.ending({"대상": "a"}, True) == b.ending({"대상": "a"}, True)
assert len({b.ending({"대상": x}, False) for x in "abcdefg"}) > 1 and b.opener({"대상": "a"}) in b.OPENERS
assert "⏳ 3개월 써 보니" in b.flow({"유형": "쿠팡", "사용기간": "3개월"}) and "사용 기간" in b.signature({"유형": "쿠팡"})
cd = b.assemble({"title": "t", "blocks": [{"media": 1, "text": "📦 구성\n상자"}, {"media": None, "text": "✅ 한눈에 정리\n✔ 좋았던 점: x"}], "hashtags": []},
                {"유형": "쿠팡", "쿠팡링크": "https://link.coupang.com/a", "내인스타": "@my.acct"}, [{"file": "1.jpg", "kind": "사진"}])
assert cd["blocks"][-1]["text"] == b.INSTA_LINE + "@my.acct" and len(b.assemble(cd, {"유형": "쿠팡", "내인스타": "my.acct"}, cd["media"], False)["blocks"]) == 3
et = b.export_text(cd)
assert et.count(b.BUY) == 2 and et.index("📦 구성") < et.index("[사진 01]") < et.index("상자"), et   # W-03·W-05
assert b.insta_of({"내인스타": "https://www.instagram.com/my.acct/"}) == "@my.acct" and b.insta_of({"내인스타": "한글"}) == ""
rd = b.assemble_reels({"title": "t", "hooks": ["이 국밥 진짜?", "송파 국밥 정착", "9,000원에 이 양?", "넷째"], "blocks": [{"media": 1, "sec": 3, "text": "a", "start": "2.46"}, {"media": 2, "text": "b", "start": "x"}],
                       "caption": "c", "hashtags": []}, {"유형": "내돈내산"}, [{"file": "1", "kind": "영상"}, {"file": "2", "kind": "사진"}], True)
assert rd["hooks"] == ["이 국밥 진짜?", "송파 국밥 정착", "9,000원에 이 양?"] and rd["blocks"][0]["start"] == 2.5 and "start" not in rd["blocks"][1]   # R-01·R-03
cr = b.carry({"blocks": [{"media": 1, "sec": 2, "text": "새 자막"}]}, rd)
assert cr["hooks"] == rd["hooks"] and cr["blocks"][0]["start"] == 2.5, "고쳐도 훅 후보·클립 시작점 유지"
assert "hooks" in b.reels_rules({})
assert b.short_title("송파 아기랑 가기 좋은 한식 맛집 룸 있는 OO한식당 다녀온 후기") == "송파 아기랑 가기 좋은 한식 맛집 룸 있는 OO한식당 후기" and b.short_title("짧은 제목 다녀온 후기") == "짧은 제목 다녀온 후기"
print("점검 통과")

# 릴스첫게시_점검보고_V01: 대표 사진(best)이 첫 장면·썸네일, 원래 첫 장면은 자막 없이 둘째로, 메뉴판 whole, 위치 칩 중복 빼기
_m = [{"kind": "사진", "file": f"f{i}"} for i in range(1, 6)]
_ai = {"title": "t", "best": 2, "pin": "신바시역 근처", "caption": "c", "hashtags": [],
       "blocks": [{"media": 1, "sec": 1.5, "text": "훅"}, {"media": 3, "sec": 3, "text": "신바시역 근처 이치란"}, {"media": 2, "sec": 3, "text": "국물"}, {"media": 4, "sec": 3, "text": "메뉴", "whole": True}]}
_d = b.assemble_reels(_ai, {"유형": "내돈내산"}, _m, True)
assert [x["media"] for x in _d["blocks"]] == [2, 1, 3, 2, 4, 5] and _d["blocks"][0]["text"] == "훅" and _d["blocks"][1]["text"] == "" and _d["blocks"][4].get("whole")
assert [x["media"] for x in b.assemble_reels(b.carry({"blocks": _d["blocks"], "caption": "c", "hashtags": []}, _d), {"유형": "내돈내산"}, _m, True)["blocks"]] == [2, 1, 3, 2, 4, 5], "고쳐도 그대로"
_ai2 = {**_ai, "best": 1, "blocks": [{"media": 1, "sec": 1.5, "text": "훅"}, {"media": 3, "sec": 3, "text": "신바시역 근처 이치란"}]}
assert b.assemble_reels(_ai2, {"유형": "내돈내산"}, _m, False)["pin"] == "", "둘째 자막에 같은 위치가 있으면 칩 빼기"
assert '"best"' in b.reels_rules({}) and "whole" in b.reels_rules({})
_ai3 = {**_ai, "blocks": [{"media": 1, "sec": 1.5, "text": "훅"}, {"media": 2, "sec": 3, "text": "신바시역 근처 이치란"}, {"media": 3, "sec": 3, "text": "c"}]}
_d3 = b.assemble_reels(_ai3, {"유형": "내돈내산"}, _m, False)
assert [x["media"] for x in _d3["blocks"]] == [2, 1, 3] and _d3["blocks"][1]["text"] == "신바시역 근처 이치란" and _d3["pin"] == "", "같은 그릇 연달아 안 나오게, 이름은 입구로"
print("릴스 대표 사진 점검 통과")

# 릴스영상고도화_V01: 한 영상 여러 컷(겹침·끝 넘김·4컷 한도), 영상 컷 늘리기, 마무리 한마디, 카드 머리말, 고치기 때 컷 시작점 유지
_vm = [{"kind": "사진", "file": "p"}, {"kind": "영상", "file": "v2", "dur": 21.5, "lo": True}, {"kind": "영상", "file": "v3", "dur": 14.0}]
_va = {"title": "t", "best": 1, "outro": "시야 하나로 충분", "caption": "c", "hashtags": [], "blocks": [
    {"media": 3, "start": 0.3, "sec": 1.5, "text": "훅"}, {"media": 2, "start": 6.5, "sec": 2, "text": "어디"},
    {"media": 2, "start": 7.0, "sec": 2, "text": "겹침"}, {"media": 1, "sec": 2, "text": "사진"},
    {"media": 3, "start": 5.5, "sec": 2, "text": "손"}, {"media": 2, "start": 21.3, "sec": 3, "text": "끝"}]}
_vd = b.assemble_reels(_va, {"유형": "내돈내산", "분야": "다이빙"}, _vm, True)
_cuts = [(x["media"], x.get("start", 0), x["sec"]) for x in _vd["blocks"]]
assert _vd["blocks"][0]["media"] == 3, "영상으로 연 훅은 대표 사진으로 바꾸지 않음"
assert "겹침" not in [x["text"] for x in _vd["blocks"]], "같은 영상 겹친 구간은 뺌"
assert all(s + c <= 21.5 - b.CUT_TAIL + 1e-6 for m, s, c in _cuts if m == 2), _cuts
assert _vd["blocks"][-1]["text"] == "시야 하나로 충분" and _vd["outro"] == "시야 하나로 충분"
assert _vd["cardHead"] == "다이빙 가기 전에 저장" and _vd["cardShare"] == "같이 갈 버디에게 보내기"
assert b.card_head({"유형": "체험단", "분야": "맛집"}) == "주문할 때 꺼내 보게 저장" and b.card_share({"유형": "체험단", "분야": "맛집"}) == "맛집 찾는 친구에게 보내기"
assert sum(x["sec"] for x in _vd["blocks"]) >= 12, "영상 재료가 있으면 영상 컷을 늘려 20초 쪽으로"
_many = b.assemble_reels({**_va, "blocks": [{"media": 2, "start": t, "sec": 1.5, "text": str(t)} for t in (1, 4, 7, 10, 13)]}, {}, _vm, False)
assert sum(x["media"] == 2 for x in _many["blocks"]) == 4, "한 영상 최대 4컷"
_vc = b.carry({"blocks": [{"media": 2, "sec": 2, "text": "a"}, {"media": 2, "sec": 2, "text": "b"}], "caption": "c", "hashtags": []}, _vd)
_old2 = [x["start"] for x in _vd["blocks"] if x["media"] == 2 and x["text"]]   # 자막 컷끼리 (자막 없는 채우기 컷은 따로)
assert [x["start"] for x in _vc["blocks"]] == _old2[:2] and _vc["outro"] == _vd["outro"], "고쳐도 같은 영상의 n번째 컷 시작점·마무리 유지"
assert any("20~28초" in w for w in b.check_reels({**_vd, "blocks": _vd["blocks"][:2]}, {"유형": "내돈내산"})), "영상 재료가 넉넉한데 짧으면 경고"
assert "(저화질)" in b.build_reels_prompt({}, _vm) and "21.5초" in b.build_reels_prompt({}, _vm)
# 첫 장면 영상 우선 (2026-12-20): 프롬프트에 규칙, 저화질 영상으로 연 훅은 대표 사진으로
assert "영상 우선" in b.reels_rules({})
_lo = b.assemble_reels({**_va, "blocks": [{"media": 2, "start": 1, "sec": 1.5, "text": "훅"}, {"media": 3, "start": 0.3, "sec": 2, "text": "어디"}]}, {}, _vm, False)
assert _lo["blocks"][0]["media"] == 1 and _lo["blocks"][0]["text"] == "훅", "저화질 영상으로 연 훅은 대표 사진으로"
print("릴스 영상 컷 점검 통과")
# 2026-12-28: 사진으로 시작한 답이라도 AI 가 고른 가장 센 영상 구간(open)이 첫 장면으로, 둘째로 센 구간은 셋째 장면 안으로
_om = [{"kind": "사진", "file": "p"}, {"kind": "영상", "file": "v2", "dur": 14.0}, {"kind": "영상", "file": "v3", "dur": 14.0}, {"kind": "사진", "file": "q"}]
_ob = lambda *x: [dict(zip(("media", "start", "sec", "text"), y)) for y in x]
_oa = lambda bl, op, m=_om, f=True: b.assemble_reels({"title": "t", "best": 1, "caption": "c", "hashtags": [], "open": op, "blocks": bl}, {}, m, f)["blocks"]
_o = _oa(_ob((1, 0, 2, "훅"), (4, 0, 2, "어디"), (2, 5, 2, "움직임"), (3, 8, 2, "둘째 센"), (2, 10, 2, "끝")), [{"media": 2, "start": 5, "sec": 1.5, "x": .4}, {"media": 3, "start": 8, "sec": 1.5}])
assert (_o[0]["media"], _o[0]["start"], _o[0]["text"], _o[0]["x"]) == (2, 5, "훅", .4), _o
assert any(x["media"] == 3 and x["start"] == 8 for x in _o[:3]) and _o[1]["media"] == 1, "둘째로 센 구간은 셋째 안, 대표 사진은 둘째"
_ov = sorted((x["start"], x["start"] + x["sec"]) for x in _o if x["media"] == 2)
assert all(p[1] <= q[0] + 1e-6 for p, q in zip(_ov, _ov[1:])), _ov
for _bad in (None, [], "x", [{"media": 1, "start": 0}], [{"media": 9}], [{"media": 2, "start": "가"}], [3]):
    assert _oa(_ob((1, 0, 2, "훅"), (2, 5, 2, "움직임")), _bad)[0]["media"] == 1, _bad
assert _oa(_ob((1, 0, 2, "훅"), (2, 5, 2, "a")), [{"media": 2, "start": 5}], [_om[0], {**_om[1], "lo": True}])[0]["media"] == 1, "저화질은 앞으로 안 옮김"
assert _oa(_ob((1, 0, 2, "훅"), (2, 5, 2, "a")), [{"media": 2, "start": 5}], f=False)[0]["media"] == 1, "고치기에서 사진으로 바꿔 달라면 그대로"
_o4 = _oa(_ob((1, 0, 2, "훅"), (2, 1, 1.5, "a"), (2, 4, 1.5, "b"), (2, 7, 1.5, ""), (2, 10, 1.5, "d")), [{"media": 2, "start": 12, "sec": 1.5}])
assert _o4[0]["media"] == 2 and sum(x["media"] == 2 for x in _o4) <= 4 and {"a", "b", "d"} <= {x["text"] for x in _o4}, _o4
assert _oa(_ob((2, 5, 2, "훅"), (1, 0, 2, "어디")), [{"media": 2, "start": 5.5}])[0]["start"] == 5, "이미 센 영상으로 열었으면 그대로"
_op = {"blocks": _ob((1, 0, 2, "훅"), (2, 5, 2, "a")), "media": _om, "caption": "c", "hashtags": [], "title": "t", "notice": "광고", "ad": "광고"}
assert any("영상으로 시작해 줘" in w for w in b.check_reels(_op, {})) and any("저화질이라" in w for w in b.check_reels({**_op, "media": [_om[0], {**_om[1], "lo": True}]}, {}))
# 배포 전 검토(2026-12-28): 옮기며 지운 장면의 자막이 남고, 그 초안을 고치기로 다시 조립해도 장면·자막이 그대로
_long = [_om[0], {**_om[1], "dur": 30.0}, _om[2], _om[3]]
for _st, _sec, _os in ((6.5, 3, 6.5), (6.5, 2, 6.5), (1.1, 3.7, 3.3), (8.1, 2, 6.5), (6.5, 4, 8.4)):
    _bl = _oa(_ob((1, 0, 2, "훅"), (2, _st, _sec, "풍덩"), (4, 0, 2, "끝")), [{"media": 2, "start": _os, "sec": 1.5}], _long)
    assert [x["text"] for x in _bl if x["text"]][0] == "훅" and {"풍덩", "끝"} <= {x["text"] for x in _bl}, (_st, _sec, _os, _bl)
    assert [(x["media"], x.get("start"), x["text"]) for x in _oa(_bl, None, _long, False)][:len(_bl)] == [(x["media"], x.get("start"), x["text"]) for x in _bl], (_st, _sec, _os, _bl)
assert {"a", "b", "c", "d"} <= {x["text"] for x in _oa(_ob((1, 0, 2, "훅"), (2, 1, 1.5, "a"), (2, 4, 1.5, "b"), (2, 7, 1.5, "c"), (2, 10, 1.5, "d")), [{"media": 2, "start": 20}], _long)}, "4컷 한도로 뺀 장면의 자막도 남음"
assert not b.apart({"see": ["1: 빵 | 갈색 접시"], "blocks": [{"media": 1, "text": "빵이 정말 컸어요"}]}), "주인공이 한 글자여도 글에 있으면 맞는 것"
print("릴스 첫 장면 영상 점검 통과")
_xd = b.assemble_reels({"title": "t", "caption": "c", "hashtags": [], "blocks": [{"media": 2, "start": 6, "sec": 2, "x": "0.45", "text": "a"}, {"media": 2, "start": 9, "sec": 2, "x": 7, "text": "b"}]}, {}, _vm, False)
assert [x.get("x") for x in _xd["blocks"] if x["text"]] == [0.45, 1.0]   # 자막 없는 컷은 20초 채우기로 더한 것
assert [x.get("x") for x in b.carry({"blocks": [{"media": 2, "sec": 2, "text": "a"}, {"media": 2, "sec": 2, "text": "b"}]}, _xd)["blocks"]] == [0.45, 1.0], "고쳐도 주인공 위치 유지"
print("주인공 위치 힌트 점검 통과")
assert "아쉬운 점을 말했을 때만" in b.reels_rules({}), "작성자가 말하지 않은 아쉬운 점을 릴스가 지어내지 않게 (앱 세션 실측 2026-12-20)"
print("릴스 아쉬운 점 점검 통과")
# 평가 V02 1단계: 지어낸 감각·단정 낱말, 1,300자 기준(모든 분야), 쿠팡 써 본 기간, 카드 초
assert b.untold("고소한 냄새가 나고 주차 공간도 넉넉해요", {"한줄평": "맛있었어요"}) == "고소·냄새·주차·넉넉"
assert b.untold("고소한 들깨 국물", {"한줄평": "국물이 고소했어요"}) == "", "작성자가 말한 감각은 괜찮음"
assert b.untold("기대 이상이었어요", {"소개": "기대이상 맛집"}) == ""
_sd = b.assemble({"title": "짧은 제품 솔직후기", "blocks": [{"media": 1, "text": "좋아요"}], "hashtags": []}, {"유형": "쿠팡", "분야": "제품", "사용기간": "3개월"}, [{"file": "1.jpg", "kind": "사진"}])
_sw = b.check(_sd, {"유형": "쿠팡", "분야": "제품", "사용기간": "3개월"})
assert any("짧은 편" in w and "질문에" in w for w in _sw), "제품 글도 1,300자 안내"
assert any("써 본 기간 '3개월'" in w and "라고 요청" in w for w in _sw)
assert "써 본 기간: 3개월" in b.build_prompt({"유형": "쿠팡", "분야": "제품", "사용기간": "3개월"}, [{"kind": "사진"}])
assert "공백 제외 1300자" in b.build_prompt({"유형": "체험단", "분야": "맛집"}, [{"kind": "사진"}])
assert "마지막 2.8초" in b.reels_rules({})
print("1단계 사실·길이 점검 통과")
_pr = b.assemble_reels({"title": "t", "caption": "c", "hashtags": [], "blocks": [{"media": 1, "sec": 2, "text": "a"}]}, {"분야": "맛집"}, [{"file": "1.jpg", "kind": "사진"}], False)
assert any("영상이 없어요" in w and "요청" not in w for w in b.check_reels(_pr, {"분야": "맛집"})), "맛집 릴스에 영상이 없으면 안내만"
assert not any("영상이 없어요" in w for w in b.check_reels(_pr, {"분야": "제품"}))
print("릴스 영상 0개 안내 점검 통과")
# 평가 V02 2단계: 대표 사진·✅ 분리·말끝 섞임·제목 상호
_bm = [{"file": f"{i}.jpg", "kind": "사진"} for i in (1, 2, 3)]
_bi = {"유형": "체험단", "분야": "맛집", "대상": "판교 OO파스타"}
_bb = b.assemble({"title": "판교 파스타 솔직후기", "best": 2, "blocks": [{"media": 1, "text": "맛있었습니다. 좋았습니다."}, {"media": 2, "text": "크림이 좋아요. 또 좋아요."},
                  {"media": None, "text": "✅ 한눈에 정리\n✔ 좋았던 점: 크림\n📝 솔직 한줄평\n좋아요"}], "hashtags": []}, _bi, _bm)
assert _bb["best"] == 2
_bs = b.blog_style(_bb, _bi)
assert any("2번 사진을 첫 사진" in w for w in _bs) and any("따로 나눠" in w for w in _bs) and any("말끝" in w for w in _bs) and any("OO파스타" in w for w in _bs), _bs
assert not b.blog_style({**_bb, "title": "판교 OO파스타 솔직후기", "blocks": [{"media": 2, "text": "좋아요. 맛있어요."}]}, _bi)
assert "best" not in b.assemble({"title": "t", "best": 9, "blocks": [], "hashtags": []}, _bi, _bm)
print("블로그 대표 사진·말끝·제목 점검 통과")
# 2026-12-20 '자막 중복은 밤티': 끝 카드가 자막에서 한 말을 되풀이하지 않게 + 릴스 최대 40초
_subs = "세부 바다에서 만난 니모 최대 시야 15m 맑은 바다 물도 따뜻해서 놀기 딱임 장비 상태도 깔끔하고 좋음"
assert b.card_rows([["포인트", "세부 바다"], ["시야", "최대 15m (좋음)"], ["수온", "따뜻함"], ["장비", "상태 좋음"]], _subs) == []
assert b.card_rows([["메뉴", "돈코츠 라멘"], ["가격", "1.2만원"], ["웨이팅", "20분"]], "20분 기다릴 만함") == [["메뉴", "돈코츠 라멘"], ["가격", "1.2만원"]]
assert "최대 40초" in b.build_reels_prompt({"분야": "맛집"}, [{"kind": "사진"}] * 3)
# 2026-12-20 끝 카드 저장·공유 (11명 회의): 카드가 빠져 권유 없이 끝나지 않게, 추천 줄은 작성자 답이 있을 때만
_dv = {"유형": "내돈내산", "분야": "다이빙", "대상": "세부 스노쿨링"}
assert b.card_rows([["포인트", "세부 바다"], ["시야", "최대 15m (좋음)"]], _subs, _dv, "세부") == [["위치", "세부"], ["이름", "세부 스노쿨링"]], "줄이 모자라면 위치·이름으로"
assert b.card_head(_dv, "세부") == "세부 가기 전에 저장" and b.card_head(_dv, "판교역 근처") == "판교역 가기 전에 저장" and b.card_head(_dv, "서울 성동구 성수동") == "다이빙 가기 전에 저장"
assert b.card_rows([], "", {"분야": "맛집", "지도": "경기 성남시 분당구 판교역로 1"}) == [["위치", "분당구"]], "주소는 구·동까지, 번지 없음"
assert b.card_rows([], "", {"분야": "육아 일상", "대상": "우리 아들", "지도": "서울 강남구 역삼동 1"}) == [], "육아 일상은 이름·주소를 넣지 않음"
_ad = {"유형": "체험단", "분야": "맛집", "한줄평": "다시 갈지, 누구에게 추천할지: 데이트로 또 갈래요"}
assert b.card_rows([["추천", "데이트 강추"], ["메뉴", "파스타"], ["가격", "1.8만원"]], "", _ad) == [["메뉴", "파스타"], ["가격", "1.8만원"]], "추천·강추 낱말은 버림"
assert b.card_rows([["이런 분께", "데이트할 때"], ["메뉴", "파스타"]], "", _ad)[0] == ["이런 분께", "데이트할 때"]
assert b.card_rows([["이런 분께", "아이랑 가는 분"], ["메뉴", "파스타"]], "", _ad)[0] == ["메뉴", "파스타"], "답에 없는 대상은 버림"
assert not any(r[0] == "이런 분께" for r in b.card_rows([["이런 분께", "데이트할 때"]], "", {"분야": "맛집"})), "답이 없으면 추천 줄 없음"
assert b.card_rows([["이런 분께", "3~6세"], ["놀거리", "모래놀이"]], "", {"분야": "아이랑 갈 곳", "한줄평": "몇 살에게 추천할지: 3~6세"})[0] == ["이런 분께", "3~6세"]
assert b.card_cta("좋았어요", _dv).endswith("같이 갈 사람에게 보내 두세요") and b.card_cta("좋았어요\n세부 갈 때 꺼내 보게 저장해 두세요", _dv).count("저장") == 1
assert b.card_cta(b.card_cta("[광고]\n좋았어요", _ad), _ad).startswith("[광고]") and b.card_cta(b.card_cta("x", _ad), _ad).count("저장") == 1
_vd2 = b.assemble_reels({**_va, "card": [], "pin": "세부"}, _dv, _vm, True)
assert _vd2["card"] and _vd2["cardHead"] == "세부 가기 전에 저장" and _vd2["cardShare"], "다이빙 릴스도 끝 카드와 권유가 나옴"
assert "이런 분께" in b.reels_rules({})
print("끝 카드 중복·40초·저장·공유 점검 통과")
# 평가 V02 3단계: 같은 길이 사진 장면은 짧게·길게 번갈아 (합은 그대로, 첫 장면·영상은 그대로)
_vm = [{"file": f"{i}.jpg", "kind": "사진"} for i in range(1, 6)] + [{"file": "v.mp4", "kind": "영상", "dur": 10}]
_vb = [{"media": 1, "sec": 2.5}, {"media": 2, "sec": 2.5}, {"media": 3, "sec": 2.5}, {"media": 4, "sec": 2.5}, {"media": 6, "sec": 2.0}, {"media": 5, "sec": 2.5}]
b.vary(_vb, _vm)
assert [x["sec"] for x in _vb] == [2.5, 2.1, 2.9, 2.5, 2.0, 2.5], _vb
print("장면 길이 섞기 점검 통과")

# 릴스구도점검_V01: 대표 사진을 첫 장면으로 옮겨도 주인공 위치(x) 유지, AI 가 빠뜨린 영상은 가운데 구간
_gm = [{"file": "1.jpg", "kind": "사진"}, {"file": "2.jpg", "kind": "사진"}, {"file": "v.mp4", "kind": "영상", "dur": 20}]
_g = b.assemble_reels({"title": "t", "best": 2, "caption": "c", "hashtags": [], "blocks": [{"media": 1, "sec": 2, "text": "입구", "x": .5}, {"media": 2, "sec": 2, "text": "국밥", "x": .7}]}, {"유형": "내돈내산"}, _gm, True)
assert _g["blocks"][0]["media"] == 2 and _g["blocks"][0]["x"] == .7, _g["blocks"]
_gv = [x for x in _g["blocks"] if x["media"] == 3]
assert 8.5 in [x["start"] for x in _gv], _gv   # AI 가 빠뜨린 영상은 가운데 구간 (20초 채우기 컷이 더 붙을 수 있음)
print("릴스 구도 점검 통과")

# 평가 V03 P0-6: AI 가 틀리게 쓴 'YYYY년 (M월) (방문) 기준'은 방문일로 바뀐다
_i = {"분야": "맛집", "유형": "체험단", "방문일": "2026-12-03"}
assert b.tidy("2024년 방문 기준 가격이며", _i).startswith("2026년 12월 방문 기준")
assert b.tidy("2025년 3월 기준 14,000원", _i).startswith("2026년 12월 방문 기준")
assert b.tidy("2024년에 처음 갔어요", _i) == "2024년에 처음 갔어요"
assert b.tidy("2023년 기준 누적 판매 100만 대", _i) == "2023년 기준 누적 판매 100만 대", "가격·방문이 아닌 연도는 그대로 (평가 V04 P0-2)"
assert b.tidy("가격은 2024년 기준 9,900원. 2023년 기준 매장은 30곳", _i) == "가격은 2026년 12월 방문 기준 9,900원. 2023년 기준 매장은 30곳"
assert b.tidy("2025년 기준 14,000원", {**_i, "소개": "런치 2025년 기준 14,000원"}) == "2025년 기준 14,000원", "가이드에 적힌 연도는 그대로"
for _t in ("국밥은 1만 2천 원 (2024년 기준)", "수육은 3.5만원(2024년 기준)이에요", "2024년 기준으로 성인 입장료는 12,000원이에요", "2024년 기준 메뉴판에 적힌 국밥은 9,000원"):
    assert "2026년 12월 방문 기준" in b.tidy(_t, _i), _t
for _t in ("수육 25,000원, 2023년 기준 전국 30개 매장", "2023년 기준 가격 만족도 1위 브랜드", "2023년 기준 매출 5억 원"):
    assert b.tidy(_t, _i) == _t, _t
print("방문 연도 바로잡기 점검 통과")

# 평가 V04: 소제목과 본문이 한 줄로 오면 나눈다 (문단 전체가 사진 위로 올라가던 것)
_long = "소금빵은 3,500원이고 함께 곁들인 아이스 라떼는 5,500원이었어요. 하얀 접시 위에 담겨 나왔어요."
assert b.split_head("☕ 소금빵 가격·버터 풍미. " + _long) == "☕ 소금빵 가격·버터 풍미\n" + _long
assert b.split_head("☕ " + _long) == _long, "앞부분이 문장이면 소제목이 아니라 본문"
assert b.split_head("📍 위치·분위기\n" + _long) == "📍 위치·분위기\n" + _long and b.split_head("✔ 좋았던 점: " + _long) == "✔ 좋았던 점: " + _long
assert b.split_head(b.split_head("☕ 소금빵 가격. " + _long)) == b.split_head("☕ 소금빵 가격. " + _long), "다시 검사해도 그대로"
assert b.split_head("☕ [확인 필요: 가격] " + _long) == "[확인 필요: 가격] " + _long, "확인 필요 표시는 그대로"
assert b.split_head("☕️ '소금빵'과 " + _long) == "'소금빵'과 " + _long
assert b.split_head("✅ 한눈에 정리 - " + _long) == "✅ 한눈에 정리\n" + _long
assert b.split_head("🍞 1. 소금빵 가격. " + _long) == "🍞 1. 소금빵 가격\n" + _long
assert not b.split_head("☕ 소금빵 vs. 크루아상 무엇이 더 나을지 고민하다 " + _long).startswith("☕ 소금빵 vs\n")
_d = b.assemble({"title": "t", "blocks": [{"media": None, "text": None}, {"media": 1, "text": "☕ 소금빵 가격. " + _long}], "hashtags": []}, _i, [{"kind": "사진", "file": "a"}])
assert b.head_of(_d["blocks"][0]["text"]) == ("☕ 소금빵 가격", _long)

# 평가 V04 P0-3: 놓치던 지어낸 말 잡기, 헛경고 빼기, 4개 넘게도 모두
assert b.untold("아삭한 식감과 깊은 맛, 든든하고 훌륭한 서비스", {"한줄평": "맛있었어요"}) == "아삭·깊은 맛·훌륭·든든·서비스"
assert b.untold("✔ 주차·웨이팅: 건물 주차 2시간 무료", {"한줄평": "건물 주차 2시간 무료"}) == "", "우리 틀의 줄 이름은 헛경고"
assert b.untold("제 입맛에는 간이 조금 셌어요", {"한줄평": "간이 셌어요"}) == ""
assert b.untold("위례 가성비 맛집", {"필수키워드": "위례 가성비 맛집"}) == "", "가이드가 넣으라는 말"
for _t in ("주신 선물 덕분에", "겉은 말랑하고 소금빵은", "먹고 소파에 앉았어요", "생후 3주차 아기"):
    assert b.untold(_t, {"한줄평": "좋았어요"}) == "", _t
assert b.untold("주차 공간이 있고 기대이상이에요", {"한줄평": "좋았어요"}) == "주차·기대 이상"
print("소제목 나누기·지어낸 말 점검 통과")

# 평가 V05 P0-2: 고칠 때 AI 는 사진을 못 보므로 사진 번호는 원래 글에서만 가져온다
_pm = [{"kind": "사진", "file": f"f{i}"} for i in range(1, 5)]
_pd = b.assemble({"title": "t", "best": 3, "blocks": [{"media": 3, "cap": "반찬", "text": "반찬 이야기"}, {"media": 1, "cap": "외관", "text": "외관 이야기"}, {"media": 2, "text": ""}, {"media": 4, "cap": "계란찜", "text": "계란찜 이야기"}, {"media": None, "text": "총평"}], "hashtags": []}, {}, _pm)
_fix = lambda bl, **k: b.assemble(b.carry({"title": "t", "blocks": bl, "hashtags": [], **k}, _pd), {}, _pm, fill_missing=False)
_is = lambda d: [(x["media"], x.get("cap", ""), x["text"]) for x in d["blocks"]]
_all = [{"문단": 1, "cap": "반찬", "text": "반찬 고침"}, {"문단": 2, "text": "외관 이야기"}, {"문단": 3, "text": ""}, {"문단": "4", "cap": "계란찜", "text": "계란찜 이야기"}, {"문단": 5, "text": "총평"}]
_want = [(3, "반찬", "반찬 고침"), (1, "외관", "외관 이야기"), (2, "", ""), (4, "계란찜", "계란찜 이야기"), (None, "", "총평")]
assert _is(_fix(_all)) == _want, _is(_fix(_all))
_bad = _fix([{**x, "media": 5 - i, "사진": 5 - i} for i, x in enumerate(_all, 1)], best=1)   # AI 가 사진 번호·대표 사진을 틀리게 적어 보내도
assert _is(_bad) == _want and _bad["best"] == 3, "사진·대표 사진은 원래 글 것"
assert [x["media"] for x in _fix([_all[3], _all[0], {"문단": None, "text": "새 문단"}, {"문단": 1, "text": "나눈 문단"}, {"문단": 99, "text": "없는 번호"}])["blocks"]] == [4, 3, None, None, None], "순서를 바꾸거나 빼거나 더해도 짝은 그대로"
assert _is(_fix([{k: v for k, v in x.items() if k != "문단"} for x in _all])) == _want, "번호를 안 적었으면 문단 수가 같을 때만 순서대로"
assert _is(_fix([{**x, "문단": f} for x, f in zip(_all, ("1번", "문단 2", 3.0, "4", None))])) == _want, "번호를 조금 다르게 적어도 읽음"
for _x in ([{"text": "하나뿐"}], None, ["글"]):
    try: _fix(_x)
    except RuntimeError: pass
    else: raise AssertionError(_x)
_pr = b.build_revise_prompt({}, _pd, "맛 표현 빼 줘")
assert '"문단": 1, "cap"' in _pr and '"best"' not in _pr and '"media"' not in _pr and '"best"' in b.rules({}), "고칠 때는 사진 번호를 묻지 않음"
# 실제로 있었던 일 (2026-12-23 채점, 아기랑 맛집): 메뉴판 사진에 계란찜 설명이 붙은 글
_was = [{"media": 3, "cap": "갈비정식 반찬", "text": "14개월 아기와 편안하게 한정식을 즐기고 싶은 분들에게 권하고 싶어요. 독립적인 공간이 있어서 아이와 함께 가도 주변 눈치 보"}, {"media": 1, "cap": "가게 외관", "text": "📍 올림픽로 무료 주차 3시간\n갈색 벽면에 하얀색 간판이 길게 붙어 있고 검은색 글자로 이름이 적혀 있어요. 아래쪽으로는 짙은"}, {"media": 2, "cap": "식당 로고", "text": "베이지색 원 안에 노란색으로 알파벳 C를 형상화한 로고가 그려져 있어요. 매장에 들어서니 외부만큼이나 내부 인테리어도 정갈하고"}, {"media": 6, "cap": "프라이빗 룸", "text": "👶 14개월 아기 의자와 룸 식당\n베이지색 바탕에 세 개의 점과 선이 나란히 배치되어 좌석 구조를 상징적으로 보여주고 있어요."}, {"media": 4, "cap": "부드러운 계란찜", "text": "🍽️ 갈비정식 18,000원 구성\n노란색 원형 그릇 안에 붉은색 고명이 다섯 군데 올라가 있는 계란찜의 모습이에요. 몽글몽글해"}, {"media": 5, "cap": "정식 메뉴판", "text": "분홍색 배경 중앙에 붉은 점이 찍힌 하얀 사각형이 메뉴판처럼 놓여 있어요. 자리에 앉아 메뉴를 고를 때도 정식 종류가 명확해서"}]
_now = [{"media": 4, "cap": "갈비정식 반찬", "text": "프라이빗한 룸에서 14개월 아기와 편안하게 식사하고 싶은 분들에게 권하고 싶은 곳이에요. 하얀 접시 위에 초록색, 빨간색, 노"}, {"media": 1, "cap": "가게 외관", "text": "📍 올림픽로 무료 주차 3시간\n갈색 벽면에 하얀색 간판이 길게 붙어 있고 검은색 글자로 이름이 적힌 깔끔한 외관이에요. 아래쪽"}, {"media": 2, "cap": "식당 로고", "text": "베이지색 원 안에 노란색으로 알파벳 C를 형상화한 로고가 그려져 있는 모습이에요. 매장 내부도 외부만큼이나 정갈하고 따뜻한 인"}, {"media": 6, "cap": "프라이빗 룸", "text": "👶 아기 의자와 룸 식당\n베이지색 바탕에 세 개의 점과 선이 나란히 배치되어 좌석 구조를 상징적으로 보여주는 안내판이 보여요."}, {"media": 5, "cap": "부드러운 계란찜", "text": "🍽️ 갈비정식 18,000원 구성\n노란색 원형 그릇 안에 붉은색 고명이 다섯 군데 올라가 있는 계란찜의 모습이에요. 몽글몽글해"}, {"media": 3, "cap": "정식 메뉴판", "text": "분홍색 배경 중앙에 붉은 점이 찍힌 하얀 사각형이 메뉴판처럼 놓여 있어요. 자리에 앉아 메뉴를 고를 때도 정식 종류가 명확해서"}]
assert b.mixed({"blocks": _was}, {"blocks": _now}) and not b.mixed({"blocks": _was}, {"blocks": _was}) and not b.mixed(_pd, _fix(_all)), "짝이 바뀐 글을 알아봄"
# 2026-12-28 사용자 신고: 첫 초안에서 문단과 사진이 서로 다름 (실제 AI 답에서 가져온 모양)
_sm = [{"kind": "사진", "file": f"s{i}"} for i in range(1, 6)]
_see = ["1: 식전 빵 | 바구니에 담긴 바게트", "2: 샐러드 | 초록 잎채소와 방울토마토", "3: 새우 튀김 | 주황색 새우 한 마리", "4: 휴지통 | 회색 격자무늬 통", "5: 샐러드 볼 | 가까이 찍은 채소"]
_sd = lambda *bl, see=_see: b.assemble({"see": see, "title": "t", "blocks": [dict(zip(("media", "text"), x)) for x in bl], "hashtags": []}, {}, _sm)
_mix2 = _sd((1, ""), (2, ""), (3, "주황색 새우가 바삭해 보였어요"), (4, "밤에 쓰기엔 소음이 조금 커요"), (5, "채소가 싱싱해 보여요"))
assert [n for n, _ in b.apart(_mix2)] == [1, 2, 4], b.apart(_mix2)
_w = next(w for w in b.check(_mix2, {}) if "그 사진 이야기가 없어요" in w)
assert "사진 1·2·4 바로" in _w and b.re.search(r"'([^']+)'라고 요청", _w)[1].startswith("사진 1번(식전 빵), 2번(샐러드), 4번(휴지통)"), _w
_good = _sd((1, "바게트가 바구니에 담겨 나왔어요"), (2, ""), (5, "샐러드는 잎채소가 가득했어요"), (3, "새우 튀김은 주황색이에요"), (4, "휴지통은 회색이에요"), (None, "🤔 아쉬운 점\n밤에 소음이 커요"))
assert not b.apart(_good), "같은 음식 두 장은 묶어도 됨"
assert [n for n, _ in b.apart(_sd((1, "바게트 빵이에요"), (None, "주차는 2시간 무료예요"), see=_see))] == [2, 3, 4, 5], "AI 가 빠뜨린 사진도 알려 줌"
assert not b.apart(_sd((1, ""), (2, "아무 글"), see=None)) and not b.apart(_sd((1, "아무 글"), see=["1: 모름 | "])), "예전 초안·장면 없는 영상은 검사하지 않음"
assert _sd((1, "글"), see="글자")["title"] == "t" and "see" not in _sd((1, "글"), see="글자"), "모양이 틀려도 초안은 만듦"
_keep = b.assemble(b.carry({"title": "t", "see": ["1: 엉뚱 | 엉뚱"], "blocks": [{"문단": i, "text": x["text"]} for i, x in enumerate(_mix2["blocks"], 1)], "hashtags": []}, _mix2), {}, _sm, fill_missing=False)
assert _keep["see"] == _see and "2: 샐러드 |" in b.build_revise_prompt({}, _mix2, "고쳐 줘"), "사진에 보이는 것은 고쳐도 남고, 고칠 때 AI 에게 알려 줌"
_l, _r = (b.build_revise_prompt({}, _mix2, "x", look=k) for k in (True, False))
assert "사진을 번호 순으로 뒤에 붙였다" in _l and "볼 수 없다" not in _l and "볼 수 없다" in _r and "뒤에 붙였다" not in _r
# 서로 바뀐 글을 제자리로 돌린 것은 '짝이 바뀐 글'이 아니다
_t1, _t3 = "바구니에 담긴 바게트가 먼저 나왔어요. 노릇노릇해요", "주황색 새우 튀김이 접시에 올라 있어요. 꼬리까지 있어요"
_x, _y = _sd((1, _t3), (3, _t1)), _sd((1, _t1), (3, _t3))
assert not b.mixed(_x, _y) and b.mixed(_y, _x), "바로잡은 것은 받고, 뒤바꾼 것은 막음"
print("사진과 설명의 짝 점검 통과")

# 릴스 고치기: 말을 고쳐 달라는 요청에 AI 가 장면을 지우면 제자리에 되살리고, 장면·길이를 줄여 달라면 그대로 뺀다
_d = {"kind": "reels", "blocks": [{"media": m, "sec": 3.0, "text": t} for m, t in ((1, "훅"), (2, "아삭한 반찬"), (3, "든든한 밥"), (4, ""))]}
_ai = {"blocks": [{"media": 1, "sec": 1.5, "text": "훅"}]}
_k = lambda req: [(x["media"], x["text"]) for x in b.carry(_ai, _d, req)["blocks"]]
assert _k("아삭 이야기는 빼 줘 / " + b.NO_MADEUP) == [(1, "훅"), (2, ""), (3, ""), (4, "")], _k("아삭 이야기는 빼 줘")
assert _k("40초 안으로 장면을 줄여 줘") == _k(None) == [(1, "훅")] and len(_ai["blocks"]) == 1
print("릴스 고치기 장면 지키기 통과")
# 같은 영상·사진을 여러 장면에 써도 길이·장수는 한 번씩만 센다
_u = {"kind": "reels", "notice": "", "link": "", "title": "커버", "caption": "캡션", "hashtags": [], "media": [{"kind": "사진", "file": "a"}, {"kind": "영상", "file": "v", "dur": 8.0}],
      "blocks": [{"media": m, "sec": 3.0, "text": ""} for m in (1, 2, 2, 2, 1)]}
_w = " ".join(b.check_reels(_u, {"채널": "인스타", "최소사진수": "2"}))
assert "사진이 1장이에요" in _w and "24초" not in _w, _w
print("릴스 영상 길이·사진 수 세기 통과")
