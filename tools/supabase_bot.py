# 블로그도우미 수파베이스 지킴이 봇 (GitHub Actions .github/workflows/supabase-daily.yml 이 하루 3번 부름)
#   MODE=wake  : posts 표를 한 줄 읽어 '일주일 안 쓰면 멈춤' 을 막는다.
#   MODE=clean : wake + 오래된 사진·지운 글·대기 계정 정리, 용량 안전장치, 용량 경고 이슈.
# 표준 라이브러리만. 환경변수: SUPABASE_URL, SUPABASE_SECRET_KEY(sb_secret_…), 선택 GITHUB_TOKEN·GITHUB_REPOSITORY.
# 저장소가 공개라 실행 기록을 누구나 본다 → 개수와 MB 만 찍는다. 이메일·계정 id·글 id·파일 이름·키·주소는 절대 찍지 않는다.
# DB 함수: tools/supabase_setup.sql 7장, tools/supabase_setup_v2.sql (모두 service_role 만 실행 가능)
import json, os, sys, uuid
import urllib.error, urllib.request

PHOTO_DAYS = 30          # 줄인 사진 보관 일수 (썸네일은 남김)
DELETED_DAYS = 30        # 지운 글 줄을 남겨 두는 일수 (다른 기기가 '지움' 을 받아 갈 시간)
PENDING_DAYS = 30        # 대기·거절 계정을 남겨 두는 일수
MB = 1024 * 1024
MEDIA_LIMIT = 1024 * MB  # 무료 사진 보관함 한도 1GB
MEDIA_WARN = 700 * MB    # 이만큼이면 이슈로 알림
MEDIA_CLEAN = 800 * MB   # 이만큼 넘으면 오래된 사진부터 지움
DB_LIMIT = 500 * MB      # 무료 DB 한도
DB_WARN = 400 * MB
BATCH = 50               # 용량 안전장치 한 번에 지우는 개수
ROUNDS = 40              # 안전장치 최대 반복 (줄인 사진 단계, 썸네일 단계 각각)
ISSUE_TITLE = "수파베이스 용량 경고"


class Fail(Exception):
    """기록에 남겨도 되는 것만 담는다: HTTP 상태 코드 또는 짧은 종류 이름."""


def call(method, url, headers, body=None):
    data = None if body is None else json.dumps(body).encode()
    h = dict(headers, **({"Content-Type": "application/json"} if body is not None else {}))
    try:
        with urllib.request.urlopen(urllib.request.Request(url, data, h, method=method), timeout=60) as r:
            raw = r.read()
    except urllib.error.HTTPError as e:
        raise Fail(f"HTTP {e.code}") from None
    except (urllib.error.URLError, OSError):
        raise Fail("연결 실패") from None
    try:
        return json.loads(raw) if raw.strip() else None
    except ValueError:
        raise Fail("응답 형식 오류") from None


class Supa:
    def __init__(self, url, key):
        self.url = url.rstrip("/")
        # 새 비밀 키(sb_secret_)는 JWT 가 아니다. apikey 헤더가 인증이고, Authorization 에는 같은 값만 허용된다
        # (supabase-js 와 같은 방식. 게이트웨이가 service_role 토큰으로 바꿔 넘김). 공식 문서 guides/getting-started/api-keys
        self.h = {"apikey": key, "Authorization": "Bearer " + key}

    def rpc(self, name, **args):
        return call("POST", f"{self.url}/rest/v1/rpc/{name}", self.h, args)

    def wake(self):
        call("GET", f"{self.url}/rest/v1/posts?select=id&limit=1", self.h)

    def remove(self, names):
        """사진 보관함 media 에서 지우기. 100개씩. 지운 개수."""
        names = list(names)
        for i in range(0, len(names), 100):
            call("DELETE", f"{self.url}/storage/v1/object/media", self.h, {"prefixes": names[i:i + 100]})
        return len(names)

    def drop_user(self, uid):
        uid = str(uuid.UUID(str(uid)))  # 주소에 uuid 말고는 못 들어가게
        call("DELETE", f"{self.url}/auth/v1/admin/users/{uid}", self.h)

    def usage(self):
        u = self.rpc("bot_usage") or {}
        return int(u.get("media") or 0), int(u.get("db") or 0)


def mb(n):
    return f"{n / MB:.0f}MB"


def squeeze(s):
    """사진 보관함이 800MB 를 넘으면 오래된 줄인 사진부터, 그래도 넘으면 썸네일까지 50개씩 지운다."""
    gone = 0
    for thumbs in (False, True):
        for _ in range(ROUNDS):
            media, _db = s.usage()
            if media <= MEDIA_CLEAN:
                return gone
            names = s.rpc("bot_oldest", p_thumbs=thumbs, p_limit=BATCH) or []
            if not names:
                break
            gone += s.remove(names)
    return gone


def alert(media, db, done):
    """용량이 경고선 이상이면 이슈를 열거나 댓글, 둘 다 아래면 열린 이슈를 닫는다."""
    token, repo = os.environ.get("GITHUB_TOKEN"), os.environ.get("GITHUB_REPOSITORY")
    if not token or not repo:
        print("알림: GITHUB_TOKEN·GITHUB_REPOSITORY 가 없어 이슈는 건너뜀")
        return
    api = os.environ.get("GITHUB_API_URL", "https://api.github.com").rstrip("/") + f"/repos/{repo}/issues"
    h = {"Authorization": "Bearer " + token, "Accept": "application/vnd.github+json", "User-Agent": "blogdoumi-bot"}
    open_ = [i["number"] for i in call("GET", api + "?state=open&per_page=100", h) or []
             if i.get("title") == ISSUE_TITLE and "pull_request" not in i]
    if media >= MEDIA_WARN or db >= DB_WARN:
        msg = (f"- 사진 보관함: **{mb(media)}** / 한도 {mb(MEDIA_LIMIT)} (경고선 {mb(MEDIA_WARN)}, {mb(MEDIA_CLEAN)} 넘으면 봇이 오래된 사진부터 지움)\n"
               f"- 데이터베이스: **{mb(db)}** / 한도 {mb(DB_LIMIT)} (경고선 {mb(DB_WARN)})\n"
               f"- 이번에 봇이 정리한 것: {done}\n\n"
               "**할 일**\n1. 웹 [관리] 화면에서 용량을 확인하세요.\n"
               "2. 오래된 글은 백업(내보내기)한 뒤 지우세요. 지운 글은 30일 뒤 봇이 완전히 정리합니다.")
        if open_:
            call("POST", f"{api}/{open_[0]}/comments", h, {"body": msg})
            print("알림: 열린 용량 경고 이슈에 댓글을 담")
        else:
            call("POST", api, h, {"title": ISSUE_TITLE, "body": msg})
            print("알림: 용량 경고 이슈를 새로 엶")
    else:
        for n in open_:
            call("POST", f"{api}/{n}/comments", h, {"body": f"용량이 경고선 아래로 내려왔어요 (사진 {mb(media)}, DB {mb(db)}). 이슈를 닫습니다."})
            call("PATCH", f"{api}/{n}", h, {"state": "closed"})
        if open_:
            print(f"알림: 용량 경고 이슈 {len(open_)}개 닫음")


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    url, key = os.environ.get("SUPABASE_URL"), os.environ.get("SUPABASE_SECRET_KEY")
    mode = os.environ.get("MODE", "wake")
    if not url or not key or mode not in ("wake", "clean"):
        print("설정 오류: SUPABASE_URL·SUPABASE_SECRET_KEY 와 MODE(wake/clean) 가 필요함")
        return 2
    key = key.strip()
    if not key.startswith("sb_secret_"):   # 2026-12-20: 공개용 키(sb_publishable_)를 넣어 모든 단계가 401 이었음
        print("설정 오류: 비밀값 SUPABASE_SECRET_KEY 가 sb_secret_ 로 시작하지 않음 (공개용 키를 넣은 듯). 수파베이스 Settings → API Keys 의 Secret key 로 바꿔 넣을 것")
        return 2
    s = Supa(url, key)
    failed = []

    def step(name, fn):
        try:
            return fn()
        except Fail as e:
            failed.append(name)
            print(f"[실패] {name}: {e}")
        except Exception as e:  # 예상 못 한 오류도 종류 이름만 (내용에 데이터가 섞일 수 있음)
            failed.append(name)
            print(f"[실패] {name}: {type(e).__name__}")

    step("깨우기", s.wake)
    if not failed:
        print("깨우기: 정상")
    if mode == "clean":
        n = {}
        n["오래된 사진"] = step("오래된 사진", lambda: s.remove(s.rpc("bot_old_media", p_days=PHOTO_DAYS) or []))
        n["안 쓰는 사진"] = step("안 쓰는 사진", lambda: s.remove(s.rpc("bot_orphan_media") or []))

        def drop_posts():
            rows = s.rpc("bot_old_deleted", p_days=DELETED_DAYS) or []
            for r in rows:
                s.rpc("bot_drop_post", p_user=r["user_id"], p_id=r["id"])
            return len(rows)
        n["지운 글"] = step("지운 글", drop_posts)

        def drop_users():
            ids = s.rpc("bot_stale_users", p_days=PENDING_DAYS) or []
            for u in ids:
                s.drop_user(u)
            return len(ids)
        n["대기 계정"] = step("대기 계정", drop_users)
        n["용량 안전장치"] = step("용량 안전장치", lambda: squeeze(s))
        for k, v in n.items():
            print(f"{k}: {'실패' if v is None else f'{v}개'}")

        def report():
            media, db = s.usage()
            print(f"용량: 사진 {mb(media)} / {mb(MEDIA_LIMIT)}, DB {mb(db)} / {mb(DB_LIMIT)}")
            alert(media, db, ", ".join(f"{k} {'실패' if v is None else f'{v}개'}" for k, v in n.items()))
        step("용량 알림", report)
    if failed:
        print(f"실패한 단계 {len(failed)}개: {', '.join(failed)}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
