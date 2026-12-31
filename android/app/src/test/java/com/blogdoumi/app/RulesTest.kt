package com.blogdoumi.app

import com.blogdoumi.app.data.Json
import com.blogdoumi.app.model.Block
import com.blogdoumi.app.model.DMedia
import com.blogdoumi.app.model.Draft
import com.blogdoumi.app.model.Job
import com.blogdoumi.app.model.K
import com.blogdoumi.app.model.Piece
import com.blogdoumi.app.model.parseMonth
import com.blogdoumi.app.model.parsePieces
import com.blogdoumi.app.model.parseRhythm
import com.blogdoumi.app.model.Media
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.model.Rules
import com.blogdoumi.app.model.WarnBtn
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** 규칙 함수 시험. golden = 웹 함수·서버 조립을 그대로 돌린 정답 (tools\golden.bat 이 만듦) */
class RulesTest {
    private fun golden(name: String) = JSONObject(String(javaClass.classLoader!!.getResourceAsStream("golden/$name")!!.readBytes(), Charsets.UTF_8))
    private val inputs = golden("inputs.json")
    private val expected = golden("expected.json")
    private val today = LocalDate.of(2026, 12, 18)

    private fun post(info: Map<String, String> = emptyMap(), chips: List<String> = emptyList(), created: Long = 0, media: Int = 0,
                     draft: Draft? = null, warns: List<String> = emptyList(), url: String = "", copied: Boolean = false, job: Job? = null) =
        Post(id = "p$created", created = created, updated = created, info = info, chips = chips,
            media = (1..media).map { Media("m$it", "IMG_$it.jpg", "사진", "2026:12:18 10:00:0$it", "media/m$it.jpg", null) },
            draft = draft, warns = warns, url = url, copied = copied, job = job)

    /** 얼굴 흐리게 = 새 번호의 사진으로 (평가 V05 P0-3): 초안들도 새 번호를 가리키고, 그 사진이 없는 글은 그대로 */
    @Test fun swapMediaMovesDraftsToo() {
        val d = Draft(title = "t", blocks = listOf(Block(2, "글")), media = listOf(DMedia("m2", "사진"), DMedia("m1", "사진")))
        val p = post(media = 2, draft = d).copy(prevDraft = d.copy(title = "예전", media = listOf(DMedia("m1", "사진"))))
        val q = Rules.swapMedia(p, "m1", p.media[0].copy(id = "m9", file = "media/m9_blur.jpg"))
        assertEquals(listOf("m9", "m2"), q.media.map { it.id })
        assertEquals(listOf("m2", "m9"), q.draft!!.media.map { it.file })
        assertEquals(listOf("m9"), q.prevDraft!!.media.map { it.file })
        assertEquals("m9", Rules.usedMedia(q.draft!!).single().file)
        // 늦게 온 초안·다른 기기의 예전 글도 흐린 사진으로 (두 번 흐리게 한 것까지). 바꿀 게 없으면 같은 객체
        val map = mapOf("m1" to "m8", "m8" to "m9")
        assertEquals(listOf("m2", "m9"), Rules.reblur(q.copy(draft = d), map) { null }.draft!!.media.map { it.file })
        assertEquals(listOf("m9", "m2"), Rules.reblur(p, map) { id -> q.media.find { it.id == id } }.media.map { it.id })
        assertTrue(Rules.reblur(q, map) { null } === q && Rules.reblur(p, map) { null } === p)
    }

    /** 릴스 화면 모양 V03 의 글자 규칙 (정답 = 웹 app.js beatsOf·hiParts·cardSec·fxOf 를 그대로 돌린 값) */
    @Test fun reelLookRules() {
        fun beats(t: String, hi: String? = null, sec: Float = 2.4f) = Rules.beatsOf(t, sec, hi).joinToString("|")
        assertEquals("태백에만 있는|물닭갈비", beats("태백에만 있는 물닭갈비", "물닭갈비"))
        assertEquals("태백에만|있는 물닭갈비", beats("태백에만 있는 물닭갈비"))
        assertEquals("사리 추가|각 3,000원", beats("사리 추가 각 3,000원", "3,000원"))
        assertEquals("잠깐!|반만 먹은 거예요", beats("잠깐! 반만 먹은 거예요", "반만"))
        assertEquals("잠깐!|물", beats("잠깐! 물"))
        assertEquals("채소부터 듬뿍", beats("채소부터 듬뿍", "듬뿍"))
        assertEquals("마무리는 꼭|볶음밥", beats("마무리는 꼭 볶음밥", "볶음밥"))          // 8~9자는 색 낱말이 뒤에 있을 때만 나눈다
        assertEquals("마무리는 꼭 볶음밥", beats("마무리는 꼭 볶음밥"))
        assertEquals("태백에만 있는 물닭갈비", beats("태백에만 있는 물닭갈비", sec = 1.4f))   // 짧은 장면은 나누지 않음
        assertEquals("", beats(""))
        assertEquals(listOf("태백 " to false, "물닭갈비" to true, "!" to false), Rules.hiParts("태백 물닭갈비!", "물닭갈비"))
        assertEquals(listOf("보글보글 5분" to false), Rules.hiParts("보글보글 5분", "듬뿍"))   // 색 낱말이 다른 줄에 있으면 숫자도 안 칠한다
        assertEquals(listOf("보글보글 " to false, "5분" to true), Rules.hiParts("보글보글 5분", null))
        val d = Draft(kind = "reels", blocks = listOf(Block(1), Block(1, extra = """{"stop":true}"""), Block(1, extra = """{"step":"채소"}"""), Block(1)))
        assertEquals(listOf("", "thud", "pop", "whoosh", "ding"), (0..4).map { Rules.fxOf(d, it) })
        fun sec(x: String?) = Rules.cardSec(d.copy(extra = x))
        assertEquals(listOf(2.8, 2.8, 4.5, 8.0, 1.0, 2.8), listOf(null, "{}", """{"cardSec":4.5}""", """{"cardSec":99}""", """{"cardSec":0.2}""", """{"cardSec":null}""").map(::sec))
        assertEquals(13, Rules.secs(d.copy(extra = """{"cardSec":4.5,"cardShare":"보내기"}""")))
        assertNull(Rules.badge(d.copy(extra = """{"badge":["1인분"]}""")))
        assertNull(Rules.draftStr(d.copy(extra = """{"tease":null}"""), "tease"))
    }

    // ---------- 공통 정답 견본 (9.1) ----------
    // 3.7: exportText·exportCaption·pieces·categoryOf·rhythm·monthly·portfolio·resultReport 는 앱이 rules.js 로 돌린다.
    // 그 정답 비교는 가상 폰 시험 RulesJsTest(다리 golden), 여기서는 rules.js 판 확인과 결과 해석만 본다. 예전 Kotlin 은 얼려서 비교하지 않음

    @Test fun rulesShaMatchesAsset() {   // golden.bat 이 복사한 assets/rules.js 와 정답(expected.json)이 같은 판인지 (복사 잊음 잡기)
        val b = java.io.File("src/main/assets/rules.js").readBytes()
        val sha = java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
        assertEquals("tools\\golden.bat 을 다시 돌려 주세요", expected.getString("rulesSha"), sha)
    }

    @Test fun parsePiecesFromJs() {   // rules.js RULES.pieces 결과 모양 (photos = {n,kind}, title·end 는 있을 때만, name 포함)
        val c = parsePieces("""[{"photos":[],"cap":"","text":"제목","title":true,"name":"제목"},
            {"photos":[{"n":1,"kind":"사진"},{"n":2,"kind":"영상"}],"cap":"창가","text":"글","name":"사진 01~02 + 문단"},
            {"photos":[],"cap":"","text":"#a","end":true,"name":"위치·해시태그"}]""")
        assertEquals(listOf(Piece(emptyList(), "", "제목", title = true, name = "제목"),
            Piece(listOf(1 to "사진", 2 to "영상"), "창가", "글", name = "사진 01~02 + 문단"),
            Piece(emptyList(), "", "#a", end = true, name = "위치·해시태그")), c)
    }

    // ---------- 8.5 계획 묶음 (golden attachList·numParts 는 Kotlin 계산, rhythm·monthly 는 결과 해석) ----------
    private fun strs(a: org.json.JSONArray) = (0 until a.length()).map { a.getString(it) }
    private val perf = inputs.getJSONObject("perfs")

    @Test fun goldenAttachList() {
        val rows = inputs.getJSONArray("attaches")
        val exp = expected.getJSONObject("attachList")
        assertEquals(exp.length(), rows.length())
        for (i in 0 until rows.length()) {
            val o = rows.getJSONObject(i)
            val io = o.getJSONObject("info")
            assertEquals(o.getString("name"), strs(exp.getJSONArray(o.getString("name"))), Rules.attachList(io.keys().asSequence().associateWith { io.getString(it) }))
        }
    }

    @Test fun goldenRhythm() {
        val rows = perf.getJSONArray("rhythm")
        val exp = expected.getJSONObject("rhythm")
        assertEquals(exp.length(), rows.length())
        for (i in 0 until rows.length()) {
            val o = rows.getJSONObject(i)
            val name = o.getString("name")
            val e = exp.getJSONObject(name)
            val r = parseRhythm(e.toString())   // rules.js 결과 해석 (계산 비교는 RulesJsTest)
            assertEquals(name, e.getInt("week"), r.week)
            val last = e.getJSONObject("last")
            assertEquals(name, last.keys().asSequence().associateWith { last.getString(it) }, r.last)
            assertEquals(name, if (e.isNull("gap")) null else e.getLong("gap"), r.gap)
            assertEquals(name, e.getBoolean("warn"), r.warn)
        }
    }

    /** 엔진이 늦게 뜰 때 쓰는 Kotlin 계산도 블로그·릴스를 나눈다 (예전엔 릴스를 블로그로 셈) */
    @Test fun rhythmFallbackSplitsReels() {
        val now = 1_766_890_800_000L; val day = 86_400_000L   // 2025-12-28 (일)
        fun p(chan: String, ago: Long) = Post(id = chan + ago, created = now, updated = now, url = "https://x", doneAt = now - ago * day, info = linkedMapOf("채널" to chan))
        val r = Rules.rhythm(listOf(p("블로그", 20), p("인스타", 1), p("인스타", 30)), now)
        assertEquals(listOf<Any?>(1, 0, 1, 1L, 20L, 1L, false, true), listOf(r.week, r.blog, r.reels, r.gap, r.gapBlog, r.gapReels, r.warn, r.warnBlog))
        assertEquals(false, Rules.rhythm(listOf(p("인스타", 20)), now).warnBlog)
    }

    @Test fun goldenMonthly() {
        val rows = perf.getJSONArray("monthly")
        val exp = expected.getJSONObject("monthly")
        assertEquals(exp.length(), rows.length())
        for (i in 0 until rows.length()) {
            val o = rows.getJSONObject(i)
            val name = o.getString("name")
            val e = exp.getJSONObject(name)
            val m = parseMonth(e.toString())   // rules.js 결과 해석 (계산 비교는 RulesJsTest)
            val er = e.getJSONObject("rows")
            assertEquals(name, er.keys().asSequence().associateWith { er.getJSONObject(it).let { r -> r.getInt("n") to r.getLong("views") } }, m.rows)
            assertEquals(name, listOf(e.getInt("n").toLong(), e.getLong("views"), e.getLong("coupang"), e.getLong("apply"), e.getLong("picked")),
                listOf(m.n.toLong(), m.views, m.coupang, m.apply, m.picked))
            assertEquals(name, if (e.isNull("rate")) null else e.getLong("rate"), m.rate)
            assertEquals(name, e.getString("focus"), m.focus)
        }
    }

    @Test fun goldenNumParts() {
        val exp = expected.getJSONObject("numParts")
        val rows = strs(inputs.getJSONArray("nums"))
        assertEquals(exp.length(), rows.size)
        for (l in rows) {
            val a = exp.getJSONArray(l)
            assertEquals(l, (0 until a.length()).map { a.getJSONArray(it).let { x -> x.getString(0) to x.getBoolean(1) } }, Rules.numParts(l))
        }
    }

    @Test fun goldenBundlesAllChecked() {   // 정답 묶음이 늘면 여기서 알림 (13개 + rulesSha + sync. JS 로 옮긴 8개와 sync 는 RulesJsTest 가 비교)
        val names = expected.keys().asSequence().toSet()
        assertEquals(setOf("exportText", "pieces", "exportCaption", "categoryOf", "wrapText", "questions", "feeling",
            "attachList", "rhythm", "monthly", "portfolio", "resultReport", "numParts", "rulesSha", "sync", "aim", "tone"), names)
    }

    @Test fun needViewsAndInfoFor() {
        val day = 86_400_000L
        val p = post(url = "https://blog.naver.com/a/1").copy(doneAt = 0L + day)
        assertTrue(Rules.needViews(p, 9 * day))
        assertFalse(Rules.needViews(p, 7 * day))
        assertFalse(Rules.needViews(p.copy(stats = com.blogdoumi.app.model.Stats(views = 5)), 9 * day))
        assertTrue(Rules.trackNote(p, 9 * day).contains("조회수"))
        val i = Json.infoFor(post(media = 3), emptyList(), "", "@me")
        assertEquals("2026:12:18 10:00:01", i.getString("방문일"))
        assertEquals("@me", i.getString("내인스타"))
    }

    @Test fun goldenQuestionsAndFeeling() {   // 인터뷰 질문 묶음 + '\n질문: 답' 이 붙는 한줄평
        val rows = inputs.getJSONArray("feelings")
        val q = expected.getJSONObject("questions")
        val f = expected.getJSONObject("feeling")
        assertTrue(rows.length() >= 9)
        for (i in 0 until rows.length()) {
            val o = rows.getJSONObject(i)
            val name = o.getString("name")
            val p = Json.postFromJson(JSONObject().put("id", "x").put("info", o.getJSONObject("info")))!!
            val want = q.getJSONArray(name).let { a -> (0 until a.length()).map { a.getString(it) } }
            assertEquals(name, want, Rules.questions(p).map { it.first })
            assertEquals(name, f.getString(name), Rules.feeling(p))
        }
    }

    @Test fun goldenWrapText() {
        val wraps = inputs.getJSONArray("wraps")
        val exp = expected.getJSONObject("wrapText")
        val measure = { s: String -> s.codePointCount(0, s.length) * 40f }
        for (i in 0 until wraps.length()) {
            val o = wraps.getJSONObject(i)
            val name = o.getString("name")
            val want = exp.getJSONArray(name).let { a -> (0 until a.length()).map { a.getString(it) } }
            assertEquals(name, want, Rules.wrapText(o.getString("text"), o.getDouble("max").toFloat(), measure))
        }
    }

    // ---------- 9.2 ----------
    @Test fun jsTrim() {
        assertEquals("a b", Rules.jsTrim("\u3000 a b \uFEFF\u00A0\n\t\u2028\u202F"))
        assertEquals("\u200B x", Rules.jsTrim("\u200B x "))   // 폭 없는 공백은 JS trim 이 안 지움
        assertEquals("", Rules.jsTrim(" \u2000\u200A "))
        assertEquals("가 나", Rules.jsTrim("가 나"))
    }

    @Test fun num() {
        assertEquals(15, Rules.num("15장"))
        assertEquals(1500, Rules.num("1,500자"))
        assertEquals(0, Rules.num(null))
        assertEquals(0, Rules.num(""))
        assertEquals(0, Rules.num("없음"))
        assertEquals(7, Rules.num("007"))
    }

    @Test fun smallTools() {
        assertEquals("03", Rules.pad(3))
        assertEquals("123", Rules.pad(123))
        assertEquals("0:07", Rules.mmss(7))
        assertEquals("2:05", Rules.mmss(125))
        assertTrue(Rules.uid().matches(Regex("[0-9a-z]{9,}")))
        assertEquals("[리뷰 마감] 판교 파스타 · 리뷰노트", Rules.calTitle(mapOf("대상" to "판교 파스타", "플랫폼" to "리뷰노트")))
        assertEquals("[리뷰 마감] 체험단", Rules.calTitle(emptyMap()))
        assertEquals("내용", Rules.cutNote("내용 — 할 일"))
        assertEquals("줄\n바꿈 — 뒤\n남음", Rules.cutNote("줄\n바꿈 — 뒤\n남음"))   // 웹: . 이 줄바꿈을 못 넘어 그대로
        assertEquals(LocalDate.of(2026, 12, 24), Rules.dayDate("2026-12-24"))
        assertNull(Rules.dayDate("2026-1-2"))
        assertNull(Rules.dayDate("2026-02-30"))
        assertEquals("2026-01-02", Rules.dayString(LocalDate.of(2026, 1, 2)))
        assertTrue(Rules.madeNow().matches(Regex("\\d{4}\\. \\d{1,2}\\. \\d{1,2}\\. 오[전후] \\d{1,2}:\\d{2}:\\d{2}")))
    }

    @Test fun feeling() {
        val p = post(mapOf("느낌" to "파스타 18000원"), listOf("맛있었어요", "가성비 좋아요"))
        assertEquals("맛있었어요. 가성비 좋아요. 파스타 18000원", Rules.feeling(p))
        assertEquals("맛있었어요.", Rules.feeling(post(chips = listOf("맛있었어요"))))
        assertEquals("", Rules.feeling(post()))
        assertTrue(Rules.isEmpty(post()))
        assertFalse(Rules.isEmpty(post(chips = listOf("맛있었어요"))))
    }

    @Test fun autoBackupDue() {   // S-02: 켜짐·글 있음·7일 이상 지남(또는 처음)일 때만
        val day = 86_400_000L
        val now = 100 * day
        assertTrue(Rules.autoBackupDue(null, now, true, 3))
        assertTrue(Rules.autoBackupDue(now - 7 * day, now, true, 3))
        assertFalse(Rules.autoBackupDue(now - 6 * day, now, true, 3))
        assertFalse(Rules.autoBackupDue(null, now, false, 3))   // 끔
        assertFalse(Rules.autoBackupDue(null, now, true, 0))    // 글 없음
        assertTrue(Rules.autoBackupDue(now + day, now, true, 3)) // 시계가 뒤로 갔으면 다시
    }

    @Test fun resetFields() {   // 3.5 한 번만: 예전 false → 기본(null), true·null 은 그대로
        val a = post().copy(openFields = false)
        val b = post().copy(openFields = true)
        val c = post()
        val r = Rules.resetFields(listOf(a, b, c))
        assertEquals(listOf<Boolean?>(null, true, null), r.map { it.openFields })
        assertTrue(r[1] === b && r[2] === c)   // 안 바뀐 글은 다시 저장하지 않게 같은 객체
    }

    @Test fun upToAndProgress() {   // P1-5·P1-6 (웹 upTo·progress)
        assertEquals("네이버", Rules.upTo(post()))
        assertEquals("인스타", Rules.upTo(post(mapOf("채널" to "인스타"))))
        assertEquals("인스타", Rules.upTo(post(draft = Draft(kind = "reels"))))
        assertEquals("1/6 접수" to 0f, Rules.progress(post()))
        assertEquals("4/6 검사" to 3f / 6, Rules.progress(post(mapOf("대상" to "가"), media = 1, draft = Draft(), warns = listOf("a"))))
        assertEquals("3/6 초안 중", Rules.progress(post(mapOf("대상" to "가"), media = 1, job = Job("j", "draft", 0))).first)
        assertEquals("6/6 발행 완료" to 1f, Rules.progress(post(url = "u")))
    }

    @Test fun richHtml() {   // 웹 copyRich: 첫 덩어리가 30자 이하 한 줄이면 굵게, 줄바꿈은 <br>, 글자는 이스케이프
        assertEquals("<p><b>소제목</b></p><p>본문 &lt;a&gt;<br>둘째 줄</p>", Rules.richHtml("소제목\n\n본문 <a>\n둘째 줄"))
        assertEquals("<p>한 덩어리뿐</p>", Rules.richHtml("한 덩어리뿐"))
        assertEquals("<p>첫 줄<br>둘째</p><p>다음</p>", Rules.richHtml("첫 줄\n둘째\n\n다음"))
    }

    @Test fun titleShowAndCounts() {
        assertEquals("이름 없는 글", Rules.titleOf(post()))
        assertEquals("가게", Rules.titleOf(post(mapOf("대상" to "가게"), draft = Draft(title = ""))))
        assertEquals("초안 제목", Rules.titleOf(post(mapOf("대상" to "가게"), draft = Draft(title = "초안 제목"))))
        assertEquals(7, Rules.needPhotos(post(mapOf("최소사진수" to "10장"), media = 3)))
        assertEquals(0, Rules.needPhotos(post(mapOf("최소사진수" to "2"), media = 3)))
        val reel = Rules.showOf(post(mapOf("채널" to "인스타", "유형" to "체험단")))
        assertFalse("최소글자수" in reel)
        assertEquals("계정태그", reel.last())
        assertFalse("계정태그" in Rules.showOf(post(mapOf("채널" to "둘다", "유형" to "쿠팡"))))
        assertEquals(K.SHOW["제품리뷰"], Rules.showOf(post(mapOf("채널" to "블로그", "유형" to "제품리뷰"))))
        assertEquals("인스타", Rules.upTo(post(mapOf("채널" to "인스타"))))
        assertEquals("네이버", Rules.upTo(post(mapOf("채널" to "둘다"))))
        val d = Draft(blocks = listOf(Block(2, "a", 1.4), Block(null, "b"), Block(1, "", null)), media = listOf(DMedia("x", "사진"), DMedia("y", "영상")))
        assertEquals(listOf(DMedia("y", "영상"), DMedia("x", "사진")), Rules.usedMedia(d))
        assertEquals(5, Rules.secs(d))   // 1.4 + 2 + 2 = 5.4 → Math.round 5
        assertEquals(4, Rules.secs(Draft(blocks = listOf(Block(1, sec = 1.5), Block(2, sec = 2.0)))))   // 3.5 → 4 (JS Math.round)
        assertEquals(8, Rules.secs(d.copy(card = listOf(listOf("메뉴", "라멘")))))   // 정보 카드 +2.8 → 8.2 → 8
        assertEquals(5, Rules.secs(d.copy(card = emptyList())))
        assertEquals(6, Rules.secs(Draft(blocks = listOf(Block(1, sec = 3.0)), card = listOf(listOf("a", "b")))))   // 3 + 2.8 = 5.8 → 6
    }

    @Test fun numParts() {   // 기대값 = 웹 numParts 를 node 로 돌린 결과
        fun np(s: String) = Rules.numParts(s)
        assertEquals(listOf("5단계" to true, "라 맵다" to false), np("5단계라 맵다"))
        assertEquals(listOf("18,000원" to true, "에 먹었어요" to false), np("18,000원에 먹었어요"))
        assertEquals(listOf("7:30~9시" to true, " 웨이팅" to false), np("7:30~9시 웨이팅"))
        assertEquals(listOf("2인" to true, "이 딱" to false), np("2인이 딱"))
        assertEquals(listOf("가격 " to false, "9,500원" to true), np("가격 9,500원"))
        assertEquals(listOf("30분" to true, " 기다림" to false), np("30분 기다림"))
        assertEquals(listOf("100%만" to true, "족" to false), np("100%만족"))
        assertEquals(listOf("맛 " to false, "3.5점" to true), np("맛 3.5점"))
        assertEquals(listOf("숫자 없음" to false), np("숫자 없음"))
        assertEquals(listOf("12개월" to true), np("12개월"))
        assertEquals(listOf("1인분" to true, "이" to false), np("1인분이"))
    }

    @Test fun mapLink() {   // 웹 exportText·showOf (네이버 지도 링크, 맛집이면 지도 칸)
        val d = Draft(notice = listOf("[협찬]"), blocks = listOf(Block(null, "본문")), place = "성남시 분당구 1",
            map = "https://map.naver.com/p/search/가게", hashtags = listOf("#a"))
        assertEquals(d, Json.draftFromJson(JSONObject(Json.draftToJson(d).toString())))
        val g = d.copy(mapName = "구글 지도", map = "https://www.google.com/maps/search/?api=1&query=x")
        assertEquals(g, Json.draftFromJson(JSONObject(Json.draftToJson(g).toString())))
        assertEquals("지도", Rules.showOf(post(mapOf("채널" to "블로그", "유형" to "제품리뷰", "분야" to "맛집"))).last())
        assertEquals(1, Rules.showOf(post(mapOf("채널" to "블로그", "유형" to "체험단", "분야" to "맛집"))).count { it == "지도" })
        assertFalse("지도" in Rules.showOf(post(mapOf("채널" to "블로그", "유형" to "쿠팡", "분야" to "맛집"))))
    }

    @Test fun steps() {
        assertEquals(listOf(false, false, false, false, false, false) to 0, Rules.steps(post()))
        val d = Draft(title = "t")
        assertEquals(4, Rules.steps(post(mapOf("대상" to "가"), media = 1, draft = d)).second)
        assertEquals(3, Rules.steps(post(mapOf("대상" to "가"), media = 1, draft = d, warns = listOf("w"))).second)
        assertEquals(5, Rules.steps(post(mapOf("대상" to "가"), media = 1, draft = d, copied = true)).second)
        assertEquals(1, Rules.steps(post(chips = listOf("좋아요"))).second)
        val done = Rules.steps(post(url = "https://blog.naver.com/a/1", warns = listOf("w")))
        assertEquals(List(6) { true } to -1, done)
        assertEquals(3, Rules.steps(post(job = Job("j", "revise", 0))).second)
        assertEquals(0, Rules.steps(post(media = 2, job = Job("j", "guide", 0))).second)
    }

    @Test fun trackNote() {
        assertEquals("**초안 쓰는 중** — 사진·영상 5개를 보고 글을 쓰는 중이에요",
            Rules.trackNote(post(job = Job("j", "draft", 0, "사진·영상 5개를 보고 글을 쓰는 중이에요 — 자세히"))))
        assertEquals("**가이드 읽는 중**", Rules.trackNote(post(job = Job("j", "guide", 0))))
        assertEquals("느낀 점을 체크해 주세요", Rules.trackNote(post()))
        val fx = listOf("짧아요 — '더 길게'라고 요청", "제목 — '제목 고쳐'라고 요청")
        assertEquals("고칠 것 **2건** — [모두 고치기] 한 번이면 돼요",
            Rules.trackNote(post(mapOf("대상" to "가"), media = 1, draft = Draft(), warns = fx)))
        assertEquals("고칠 것 **3건** — 2건은 [모두 고치기], 1건은 직접",
            Rules.trackNote(post(mapOf("대상" to "가"), media = 1, draft = Draft(), warns = fx + "사진이 4장이에요")))
        assertEquals("고칠 것 **2건** — 항목 옆 버튼으로 직접 해 주세요",
            Rules.trackNote(post(mapOf("대상" to "가"), media = 1, draft = Draft(), warns = listOf("a", "b"))))
        assertEquals("오른쪽 위 [인스타에 올리기]를 누를 차례예요",
            Rules.trackNote(post(mapOf("대상" to "가", "채널" to "인스타"), media = 1, draft = Draft(kind = "reels"))))
        assertEquals("오른쪽 위 [네이버에 올리기]를 누를 차례예요",
            Rules.trackNote(post(mapOf("대상" to "가"), media = 1, draft = Draft())))
        assertEquals("**발행 완료** — 체험단 사이트에 글 주소를 제출하세요", Rules.trackNote(post(mapOf("유형" to "체험단"), url = "u")))
        assertEquals("**발행 완료**", Rules.trackNote(post(mapOf("유형" to "쿠팡"), url = "u")))
    }

    @Test fun ddayAndByDeadline() {
        assertEquals(6, Rules.dday(post(mapOf("마감일" to "2026-12-24")), today))
        assertEquals(0, Rules.dday(post(mapOf("마감일" to "2026-12-18")), today))
        assertEquals(-8, Rules.dday(post(mapOf("마감일" to "2026-12-10")), today))
        assertEquals(14, Rules.dday(post(mapOf("마감일" to "2027-01-01")), today))
        assertNull(Rules.dday(post(mapOf("마감일" to "2026-12-24"), url = "u"), today))
        assertNull(Rules.dday(post(), today))
        assertNull(Rules.dday(post(mapOf("마감일" to "12/24")), today))
        val a = post(mapOf("마감일" to "2026-12-30"), created = 1)
        val b = post(mapOf("마감일" to "2026-12-20"), created = 2)
        val c = post(created = 3)
        val e = post(created = 4)
        val late = post(mapOf("마감일" to "2026-12-01"), created = 5)
        assertEquals(listOf("p5", "p2", "p1", "p4", "p3"), listOf(a, b, c, e, late).sortedWith(Rules.byDeadline(today)).map { it.id })
    }

    @Test fun warnRows() {
        val d = Draft(title = "제목 [확인 필요: 메뉴 가격]", caption = "[확인 필요]",
            blocks = listOf(Block(1, "본문 [확인 필요:영업시간] 그리고 [확인 필요: 메뉴 가격]")))
        val warns = listOf(
            "필수 키워드 '판교맛집' 가 제목·본문에 없어요 — '판교맛집 넣어 줘'라고 요청",
            "[확인 필요] 2곳 — 내용을 알려 주며 고쳐 달라고 하거나 네이버에서 직접 고치기",
            "사진이 8장이에요. 최소 10장 필요 — 사진을 더 넣어 주세요",
            "'제공받은 것' 칸이 비어 표시 문구에 '서비스'로 들어가요 — 실제로 받은 것을 적어 주세요",
            "광고 표시 문구가 없어요 — '제공받은 것' 칸을 채워 주세요",
            "본문이 공백 제외 900자예요. 최소 1500자 필요 — 느낀 점을 더 적거나 '더 길게 써 줘'라고 요청",
            "쿠팡 링크 칸이 비어 있어요",
            "그 밖 경고",
        )
        val rows = Rules.warnRows(warns, d)
        assertEquals("필수 키워드 '판교맛집' 가 제목·본문에 없어요", rows[0].text)
        assertEquals(emptyList<WarnBtn>(), rows[0].buttons)   // 요청은 맨 위 [모두 고치기] 하나로 (P1-2)
        assertEquals(listOf(WarnBtn.Prefill("메뉴 가격 알려 주기", "메뉴 가격: "), WarnBtn.Prefill("영업시간 알려 주기", "영업시간: "),
            WarnBtn.Ask("모르면 빼기", "[확인 필요] 표시된 문장은 빼 줘")), rows[1].buttons)
        assertEquals(listOf(WarnBtn.PickMore), rows[2].buttons)
        assertEquals(listOf(WarnBtn.GoInfo), rows[3].buttons)
        assertEquals("'제공받은 것' 칸이 비어 표시 문구에 '서비스'로 들어가요", rows[3].text)
        assertEquals(listOf(WarnBtn.GoInfo), rows[4].buttons)
        assertEquals(emptyList<WarnBtn>(), rows[5].buttons)
        assertEquals(listOf(WarnBtn.GoInfo), rows[6].buttons)
        assertEquals(emptyList<WarnBtn>(), rows[7].buttons)
        assertEquals(listOf("판교맛집 넣어 줘", "더 길게 써 줘"), Rules.requests(warns))
        assertEquals("'제공받은 것' 칸이 비어 표시 문구에 '서비스'로 들어가요", Rules.hardWarn(warns))
        assertNull(Rules.hardWarn(listOf("사진이 8장이에요 — x")))
        assertTrue(Rules.needsCopyConfirm(warns))
        assertTrue(Rules.needsCopyConfirm(listOf("쿠팡 링크 칸이 비어 있어요")))
        assertFalse(Rules.needsCopyConfirm(listOf("'제공받은 것' 칸이 비어 있어요")))   // 복사 확인은 표시 문구·쿠팡 링크만
        // [확인 필요] 안에 아무것도 없으면 알려 주기 버튼 없이 모르면 빼기만
        val only = Rules.warnRows(listOf("[확인 필요] 1곳 — x"), Draft(blocks = listOf(Block(null, "a [확인 필요] b"))))
        assertEquals(listOf(WarnBtn.Ask("모르면 빼기", "[확인 필요] 표시된 문장은 빼 줘")), only[0].buttons)
        // '질문에' 가 있으면 요청 부분이 없어도 [질문에 답하러 가기] (웹 draftPane)
        val qa = Rules.warnRows(listOf(
            "맛집 글이 공백 제외 900자로 짧은 편이에요 (보통 1200자 이상). 지어내지 않고 늘리려면 느낀 점 아래 질문에 더 답해 주세요",
            "본문이 공백 제외 900자예요. 최소 1500자 필요 — 느낀 점 아래 질문에 더 답하거나 '더 길게 써 줘'라고 요청",
        ), Draft())
        assertEquals(listOf(WarnBtn.GoQa), qa[0].buttons)
        assertEquals(listOf(WarnBtn.GoQa), qa[1].buttons)
    }

    @Test fun applyGuide() {
        val p = post(mapOf("대상" to "내가 적음", "유형" to "체험단"))
        val r = linkedMapOf("플랫폼" to "디너의 여왕", "분야" to "카페", "대상" to "가이드 이름", "소개" to "소개글", "마감일" to "", "최소사진수" to "10")
        val (q, n) = Rules.applyGuide(p, r)
        assertEquals(3, n)
        assertEquals("디너의여왕", q.i("플랫폼"))
        assertEquals("내가 적음", q.i("대상"))
        assertEquals("", q.i("분야"))
        assertEquals("소개글", q.i("소개"))
        assertEquals(true, q.openFields)
        assertFalse(q.dirty)   // 초안이 없으면 dirty 안 켬
        val (q2, n2) = Rules.applyGuide(p.copy(draft = Draft()), mapOf("분야" to "뷰티", "플랫폼" to "새 사이트"))
        assertEquals(2, n2)
        assertEquals("뷰티", q2.i("분야"))
        assertEquals("새 사이트", q2.i("플랫폼"))
        assertTrue(q2.dirty)
        val (q3, n3) = Rules.applyGuide(p.copy(draft = Draft()), mapOf("대상" to "x"))
        assertEquals(0, n3)
        assertFalse(q3.dirty)
        assertEquals(true, q3.openFields)
    }

    @Test fun learnStyleAndStyleOf() {
        var all: Map<String, Map<String, String>> = emptyMap()
        all = Rules.learnStyle(all, "blog", "더 담백하게")!!
        all = Rules.learnStyle(all, "blog", "더 짧게 줄여 줘")!!
        all = Rules.learnStyle(all, "reels", "자막을 더 짧게")!!
        assertNull(Rules.learnStyle(all, "blog", "제목 다시 지어 줘"))
        assertNull(Rules.learnStyle(all, "blog", "더 담백하게 "))   // 정확히 같을 때만
        val blog = post(mapOf("채널" to "둘다"))
        assertEquals("blog", Rules.styleKey(blog))
        assertEquals(listOf("더 짧게 줄여 줘", "더 담백하게"), Rules.styleOf(all, blog))   // STYLE 묶음 순서
        all = Rules.learnStyle(all, "blog", "더 길게 써 줘")!!
        assertEquals(listOf("더 길게 써 줘", "더 담백하게"), Rules.styleOf(all, blog))
        val reel = post(mapOf("채널" to "인스타"))
        assertEquals("reels", Rules.styleKey(reel))
        assertEquals(listOf("자막을 더 짧게"), Rules.styleOf(all, reel))
        assertEquals(emptyList<String>(), Rules.styleOf(emptyMap(), reel))
        val info = Json.infoFor(post(mapOf("채널" to "블로그", "대상" to "가"), listOf("맛있었어요")), Rules.styleOf(all, blog))
        assertEquals("더 길게 써 줘, 더 담백하게", info.getString("말투"))
        assertEquals("맛있었어요.", info.getString("한줄평"))
        assertEquals("맛있었어요", info.getJSONArray("느낌칩").getString(0))
        assertEquals("가", info.getString("대상"))
        assertEquals("", info.getString("내글말투"))   // 배운 말투가 없어도 키는 보낸다 (웹 infoFor)
        assertEquals("~했어요 체", Json.infoFor(post(), emptyList(), "~했어요 체").getString("내글말투"))
    }

    @Test fun saveNameAndReelFileName() {
        assertEquals("판교 파스타 솔직후기_03.jpg", Rules.saveName("판교 파스타 솔직후기", 3, "IMG_1234.HEIC", true))
        assertEquals("글_12.mp4", Rules.saveName("글", 12, "VID_1.mp4", false))
        assertEquals("판교 OO 파스타 맛집_릴스.mp4", Rules.reelFileName("판교 OO/파스타:  맛집?"))
        assertEquals("먹놀키_릴스.mp4", Rules.reelFileName("..."))
    }

    @Test fun urls() {
        assertTrue(Rules.isNaverUrl("https://blog.naver.com/sample/223"))
        assertTrue(Rules.isNaverUrl("https://m.blog.naver.com/sample/223"))
        assertTrue(Rules.isNaverUrl("http://naver.me/abc"))
        assertFalse(Rules.isNaverUrl("https://blog.naver.com.evil.com/x"))
        assertFalse(Rules.isNaverUrl("blog.naver.com/x"))
        assertFalse(Rules.isNaverUrl(" https://blog.naver.com/x"))
        assertTrue(Rules.isInstaUrl("https://www.instagram.com/reel/abc/"))
        assertTrue(Rules.isInstaUrl("https://instagram.com/p/abc"))
        assertFalse(Rules.isInstaUrl("https://instagram.co/p"))
        assertFalse(Rules.isInstaUrl("https://m.instagram.com/p"))
    }

    @Test fun constants() {
        assertEquals(14, K.TIPS.size)
        assertEquals(listOf("new", "drop", "draft", "ship"), K.TIPS.filter { it.go }.map { it.id })
        assertTrue(K.TIPS.last().textReels!!.startsWith("위에서부터 차례로 하면 끝이에요: 영상 만들어 저장"))
        assertEquals(listOf("길이", "말투", "자막", "첫장면"), K.STYLE.keys.toList())
        assertEquals(listOf("new", "chan", "type", "drop", "photos", "guide", "feel", "cal", "draft", "warns", "blk", "ask", "ship", "shipSteps"), K.TIPS.map { it.id })
        assertTrue("첫 장면을 더 강하게" in K.QUICK_REELS)
        assertEquals(17, K.FIELDS.size)   // + 필수첨부·사용기간 (B-04·W-05)
        assertEquals("대상", K.FIELDS.keys.first())
        assertFalse("투잡커넥트" in K.SITES)
        assertEquals(15_000_000, K.MAX_B64)
    }

    // 평가 V02 3단계: 리듬 블로그·릴스 칸, 광고 릴스 레이블 체크 (labelOk 는 백업·동기화로 오감)
    @Test fun stage3() {
        val r = parseRhythm("""{"week":3,"last":{},"gap":2,"warn":false,"blog":1,"reels":2,"gapBlog":15,"gapReels":null,"warnBlog":true}""")
        assertEquals(1, r.blog); assertEquals(2, r.reels); assertEquals(15L, r.gapBlog); assertNull(r.gapReels); assertTrue(r.warnBlog)
        val old = parseRhythm("""{"week":3,"last":{},"gap":2,"warn":false}""")   // 예전 rules.js 결과도 읽힘
        assertEquals(3, old.blog); assertEquals(2L, old.gapBlog)
        val ad = post(url = "https://instagram.com/reel/x", draft = Draft(kind = "reels", notice = listOf("[광고]")), info = mapOf("유형" to "체험단"))
        assertTrue(Rules.needLabel(ad))
        assertTrue(Rules.trackNote(ad).contains("유료 파트너십 레이블"))
        val ok = ad.copy(labelOk = 1L)
        assertFalse(Rules.needLabel(ok))
        assertFalse(Rules.needLabel(ad.copy(info = mapOf("유형" to "쿠팡"))))
        assertEquals(1L, Json.postFromJson(Json.postToJson(ok, backup = true))!!.labelOk)
    }

    /** 직접 올린 릴스 링크 (웹 igCode·igHas, 서버 ig_code 와 같게) */
    @org.junit.Test fun igLinks() {
        for (u in listOf("https://www.instagram.com/p/Hand_My-1/?igsh=x", "https://instagram.com/reel/Hand_My-1/", "https://www.instagram.com/mukno/reel/Hand_My-1", "https://www.instagram.com/reels/Hand_My-1/"))
            org.junit.Assert.assertEquals(u, "Hand_My-1", Rules.igCode(u))
        for (u in listOf("https://www.instagram.com/share/reel/Hand_My-1/", "https://www.instagram.com/mukno/", "")) org.junit.Assert.assertEquals(u, "", Rules.igCode(u))
        val p = com.blogdoumi.app.model.Post(id = "a", created = 1, updated = 1, url = "https://www.instagram.com/p/Hand_My-1/", draft = Draft(kind = "reels", title = "t"))
        org.junit.Assert.assertTrue(Rules.igHas(p))
        org.junit.Assert.assertFalse(Rules.igHas(p.copy(url = "")))
        org.junit.Assert.assertFalse(Rules.igHas(p.copy(url = "https://blog.naver.com/a/1", draft = Draft(title = "t"))))
    }

    /** 네이버 영상 창 칸 (웹 rules.js videoMeta 와 같은 결과, 대체 경로) */
    @org.junit.Test fun videoMetaStripsTagSymbols() {
        val d = Draft(title = "세부 스노쿨링 거북이 만난 날 솔직후기 아주 길게 써 본 제목입니다 정말로", hashtags = listOf("#세부", "#스노쿨링!", "#세부", "#a_b", "#", "#1", "#2", "#3", "#4", "#5", "#6", "#7", "#8"))
        val (t, i, g) = Rules.videoMeta(d, "")
        org.junit.Assert.assertEquals(d.title.take(40), t)
        org.junit.Assert.assertEquals(d.title, i)
        org.junit.Assert.assertEquals("세부, 스노쿨링, ab, 1, 2, 3, 4, 5, 6, 7", g)
        org.junit.Assert.assertEquals("거북이", Rules.videoMeta(d, "거북이").second)
    }

    /** 목록 나눠 보기 (웹 inChan·listAreas, 2026-12-28 요청) */
    @org.junit.Test fun listByTabChannelArea() {
        fun p(id: String, ch: String, a: String, url: String = "", at: Long? = null) = com.blogdoumi.app.model.Post(id = id, created = 1, updated = 1, url = url, doneAt = at, info = mapOf("채널" to ch, "분야" to a, "대상" to id, "유형" to "내돈내산"))
        val l = listOf(p("블1", "블로그", "맛집"), p("인1", "인스타", "제품"), p("둘1", "둘다", "다이빙"), p("끝1", "블로그", "", "u", 5), p("끝2", "블로그", "맛집", "u", 9))
        val t = java.time.LocalDate.now()
        fun ids(done: Boolean, c: String, a: String) = Rules.listOfTab(l, done, c, a, t).map { it.id }
        org.junit.Assert.assertEquals(setOf("인1", "둘1"), ids(false, "인스타", "").toSet())
        org.junit.Assert.assertEquals(listOf("블1"), ids(false, "블로그", "맛집"))
        org.junit.Assert.assertEquals(listOf("끝2", "끝1"), ids(true, "", ""))
        org.junit.Assert.assertEquals(listOf("맛집", "다이빙", "기타"), Rules.listAreas(l, "블로그"))
        org.junit.Assert.assertEquals("인1, 제품, 인스타, 6단계 중 2단계 사진, 사진 0장", Rules.say(l[1], t))
    }
}
