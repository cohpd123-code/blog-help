package com.blogdoumi.app

import com.blogdoumi.app.data.Json
import com.blogdoumi.app.data.NotBackup
import com.blogdoumi.app.data.dbl
import com.blogdoumi.app.data.int
import com.blogdoumi.app.data.long
import com.blogdoumi.app.data.str
import com.blogdoumi.app.data.strOrNull
import com.blogdoumi.app.model.Block
import com.blogdoumi.app.model.DMedia
import com.blogdoumi.app.model.Draft
import com.blogdoumi.app.model.Job
import com.blogdoumi.app.model.Media
import com.blogdoumi.app.model.Post
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate

/** JSON 읽기·쓰기·백업 시험 (설계 5.1~5.3, 9.1). web_backup.json = 웹 [백업 받기] 모양 견본 */
class JsonTest {
    private fun res(name: String) = String(javaClass.classLoader!!.getResourceAsStream("golden/$name")!!.readBytes(), Charsets.UTF_8)
    private val webText = res("web_backup.json")
    private val web = JSONObject(webText).getJSONArray("posts")
    private val read = Json.mergeBackup(webText, emptyList())
    private fun byId(id: String) = read.posts.first { it.id == id }
    private fun JSONObject.keySet(): Set<String> = keys().asSequence().toSet()

    @Test fun readWebBackup() {
        assertEquals(4, read.n)   // ⑤ id 없는 줄·info null 줄은 건너뜀
        assertEquals(4, read.changed.size)
        assertEquals(listOf("mk4m1n2o3p", "mk3i8j9k0l", "mk2e5f6g7h", "mk1a2b3c4d"), read.posts.map { it.id })   // created 최신순

        val p1 = byId("mk1a2b3c4d")
        assertEquals(listOf("맛있었어요", "분위기 좋아요"), p1.chips)
        assertFalse("느낌칩" in p1.info)
        assertEquals("파스타 18000원", p1.i("느낌"))
        assertEquals(1764573600000L, p1.doneAt)
        assertEquals("https://blog.naver.com/sample/223000000000", p1.url)
        val d = p1.draft!!
        assertNull(d.kind)
        assertNull(d.blocks[2].media)                      // media:null 견본
        assertEquals("사진 없는 문단이에요.\n줄바꿈도 있어요.", d.blocks[2].text)
        assertEquals(1, d.revision)
        assertEquals("2026. 12. 1. 오후 2:30:00", d.made)
        assertEquals(2, p1.prevDraft!!.auto)
        assertEquals("", d.link)                            // 서버가 준 "" 는 null 과 구분
        assertTrue(p1.copied && p1.openFields == true)

        val p2 = byId("mk2e5f6g7h")
        assertNull(p2.draft)                                // draft:null
        assertNull(p2.prevDraft)
        assertNull(p2.doneAt)                               // doneAt:null
        assertFalse(p2.undone)                              // 키 없음 → false
        assertNull(p2.openFields)   // 키 없음 = 기본(펼침)
        assertFalse("최소사진수" in p2.info)                // 숫자 값은 버림
        assertEquals("", p2.i("분야"))
        assertEquals(emptyList<String>(), p2.chips)

        val r = byId("mk3i8j9k0l").draft!!
        assertTrue(r.reels)
        assertEquals("광고", r.ad)
        assertEquals("", r.account)
        assertEquals(listOf(2.5, 3.0, 3.0, 3.0), r.blocks.map { it.sec })   // 서버 stretch: 사진뿐이면 3초까지
        assertEquals(1, r.blocks[0].media)
        assertTrue(byId("mk3i8j9k0l").dirty)
    }

    @Test fun roundTripKeepsContent() {
        val text = Json.backupText(read.posts)
        val again = Json.mergeBackup(text, emptyList())
        assertEquals(read.posts, again.posts)   // 글자 비교가 아니라 다시 읽어 내용 비교

        val j = JSONObject(text)
        assertEquals("blogdoumi", j.getString("app"))
        assertEquals(1, j.getInt("v"))
        val arr = j.getJSONArray("posts")
        assertEquals(4, arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            assertTrue(o.str("id").isNotEmpty())               // 웹 불러오기 조건 x.id && x.info
            assertNotNull(o.optJSONObject("info"))
            assertTrue(o.getJSONObject("info").get("느낌칩") is JSONArray)
            assertFalse(o.has("job"))                         // 백업에 job 없음
            assertEquals(0, o.getJSONArray("media").length()) // 사진은 백업에 없음
            if (o.getString("id") == "mk4m1n2o3p") assertEquals(1, o.getJSONObject("zzz").getInt("모르는"))   // 모르는 글 칸도 그대로 (웹과 같게, 2단계)
            else assertFalse(o.has("zzz"))
            for (dk in listOf("draft", "prevDraft")) {
                val d = o.optJSONObject(dk) ?: continue
                if (!d.has("kind")) for (b in 0 until d.getJSONArray("blocks").length())
                    assertTrue(d.getJSONArray("blocks").getJSONObject(b).has("media"))   // null 이라도 키는 있음
            }
        }
        val first = (0 until arr.length()).map { arr.getJSONObject(it) }.first { it.getString("id") == "mk1a2b3c4d" }
        val blocks = first.getJSONObject("draft").getJSONArray("blocks")
        assertTrue(blocks.getJSONObject(2).isNull("media"))
        assertFalse(first.getJSONObject("draft").has("kind"))
        val second = (0 until arr.length()).map { arr.getJSONObject(it) }.first { it.getString("id") == "mk2e5f6g7h" }
        assertFalse(second.getJSONObject("info").has("최소사진수"))
        assertEquals(listOf("맛있었어요", "분위기 좋아요"), first.getJSONObject("info").getJSONArray("느낌칩").let { a -> (0 until a.length()).map { a.getString(it) } })
    }

    // 8.5: 웹이 더한 키(hooks·blocks[].start·stats·attached·after·igPosted)와 앱이 모르는 키가 백업 왕복에서 그대로
    @Test fun backupKeepsNewAndUnknownKeys() {
        val raw = JSONObject("""{"app":"blogdoumi","v":1,"posts":[{"id":"r1","created":1,"updated":2,"info":{"대상":"가","느낌칩":[]},"media":[],
            "draft":{"kind":"reels","title":"t","notice":[],"blocks":[{"media":1,"text":"훅","sec":3,"start":2,"zoom":1.5},{"media":null,"text":""}],
              "hooks":["a","b"],"hashtags":[],"media":[{"file":"m1","kind":"영상"}],"revision":0,"auto":0,"music":{"id":7,"name":"곡"}},
            "prevDraft":null,"undone":false,"warns":[],"error":"","url":"https://x","doneAt":5,"copied":false,"copiedText":false,"savedPhotos":false,
            "titleCopied":false,"dirty":false,"mediaChanged":false,
            "stats":{"views":120,"at":9,"reach":80,"saved":3,"shares":1,"watch":4.2},"attached":["지도","영상"],"after":{"label":true},"igPosted":"179"}]}""")
        val p = Json.mergeBackup(raw.toString(), emptyList()).posts.single()
        val again = Json.mergeBackup(Json.backupText(listOf(p)), emptyList()).posts.single()
        assertEquals(p, again)
        val o = JSONObject(Json.backupText(listOf(again))).getJSONArray("posts").getJSONObject(0)
        val r = raw.getJSONArray("posts").getJSONObject(0)
        fun flat(j: JSONObject): Map<String, String> = j.keys().asSequence().associateWith { j.get(it).toString() }   // 키 순서 무시
        for (k in listOf("stats", "after")) assertEquals(flat(r.getJSONObject(k)), flat(o.getJSONObject(k)))
        assertEquals(r.getJSONArray("attached").toString(), o.getJSONArray("attached").toString())
        assertEquals("179", o.getString("igPosted"))
        val d = o.getJSONObject("draft")
        assertEquals("""["a","b"]""", d.getJSONArray("hooks").toString())
        assertEquals(mapOf("id" to "7", "name" to "곡"), flat(d.getJSONObject("music")))   // 앱이 모르는 키
        val b0 = d.getJSONArray("blocks").getJSONObject(0)
        assertEquals(2.0, b0.getDouble("start"), 0.0)
        assertEquals(1.5, b0.getDouble("zoom"), 0.0)
        assertFalse(d.getJSONArray("blocks").getJSONObject(1).has("zoom"))
    }

    // 배경 음악 p.music: 고른 곡·"없음"("")·고른 적 없음(키 없음)이 백업 왕복에서 그대로
    @Test fun backupKeepsMusic() {
        fun post(id: String, extra: String) = """{"id":"$id","created":1,"updated":2,"info":{"대상":"가"},"media":[]$extra}"""
        val raw = """{"app":"blogdoumi","v":1,"posts":[${post("m1", ""","music":"lofi"""")},${post("m2", ""","music":""""")},${post("m3", "")}]}"""
        val ps = Json.mergeBackup(raw, emptyList()).posts.associateBy { it.id }
        assertEquals("lofi", ps["m1"]!!.music)
        assertEquals("", ps["m2"]!!.music)
        assertNull(ps["m3"]!!.music)
        val again = Json.mergeBackup(Json.backupText(ps.values.toList()), emptyList()).posts.associateBy { it.id }
        assertEquals(ps, again)
        val o = JSONObject(Json.backupText(again.values.toList())).getJSONArray("posts")
        val byId = (0 until o.length()).map { o.getJSONObject(it) }.associateBy { it.getString("id") }
        assertEquals("lofi", byId["m1"]!!.getString("music"))
        assertEquals("", byId["m2"]!!.getString("music"))
        assertFalse(byId["m3"]!!.has("music"))
    }

    // 릴스 블록 whole(메뉴판 등 끝까지 훑기): 아는 키로 왕복, 없으면 키 없음. 같은 사진이 두 블록에 나와도 그대로. 모르는 키는 계속 보존
    @Test fun draftKeepsWholeAndRepeatedMedia() {
        val raw = JSONObject("""{"kind":"reels","title":"t","notice":[],"blocks":[{"media":1,"text":"a","sec":3},{"media":1,"text":"b","sec":3,"whole":true,"zoom":2}],
            "hashtags":[],"media":[{"file":"m1","kind":"사진"}]}""")
        val d = Json.draftFromJson(raw)
        assertEquals(listOf(null, true), d.blocks.map { it.whole })
        assertEquals(listOf(1, 1), d.blocks.map { it.media })
        val o = Json.draftToJson(d).getJSONArray("blocks")
        assertFalse(o.getJSONObject(0).has("whole"))
        assertTrue(o.getJSONObject(1).getBoolean("whole"))
        assertEquals(2, o.getJSONObject(1).getInt("zoom"))
        assertEquals(d, Json.draftFromJson(Json.draftToJson(d)))
    }

    // 릴스 화면 모양 V03 의 새 칸: 앱이 따로 두지 않아도 저장·동기화 왕복에서 그대로이고, 바뀌면 영상을 다시 만들게 초안 해시가 달라진다 (Store.igKeyOf)
    @Test fun draftKeepsReelLook() {
        val raw = JSONObject("""{"kind":"reels","title":"t","notice":[],"blocks":[{"media":1,"text":"태백 물닭갈비","sec":3,"hi":"물닭갈비","step":"채소","stop":true}],"hashtags":[],"media":[],
            "cardName":"이름","cardFoot":"방문 기준","cardSec":4.5,"tease":"예고","badge":["1인분","11,000원"],"cardRead":"공기밥 1,000원"}""")
        val d = Json.draftFromJson(raw)
        val o = Json.draftToJson(Json.draftFromJson(Json.draftToJson(d)))
        for (k in listOf("cardName", "cardFoot", "cardSec", "tease", "badge", "cardRead")) assertEquals(k, raw.get(k).toString(), o.get(k).toString())
        for (k in listOf("hi", "step", "stop")) assertEquals(k, raw.getJSONArray("blocks").getJSONObject(0).get(k), o.getJSONArray("blocks").getJSONObject(0).get(k))
        assertEquals("물닭갈비", com.blogdoumi.app.model.Rules.blockStr(d.blocks[0], "hi"))
        assertEquals(listOf("1인분", "11,000원"), com.blogdoumi.app.model.Rules.badge(d))
        assertTrue(com.blogdoumi.app.model.Rules.cardRead(d) == "공기밥 1,000원" && com.blogdoumi.app.model.Rules.stop(d.blocks[0]))
        for ((k, v) in listOf("cardSec" to 6, "badge" to org.json.JSONArray(listOf("2인분", "9원")), "tease" to "다른 예고"))
            assertTrue(k, Json.draftFromJson(JSONObject(raw.toString()).put(k, v)).hashCode() != d.hashCode())
    }

    // 인스타 올리기 작업 p.igJob = {id, at}: 웹 백업처럼 왕복에서 그대로, 없으면 키 없음. 진행 글자는 '인스타에 올리는 중…'
    @Test fun backupKeepsIgJob() {
        val raw = """{"app":"blogdoumi","v":1,"posts":[{"id":"g1","created":1,"updated":2,"info":{"대상":"가"},"media":[],"igJob":{"id":"abc123","at":1766200000000}},
            {"id":"g2","created":1,"updated":2,"info":{"대상":"나"},"media":[],"igJob":null}]}"""
        val ps = Json.mergeBackup(raw, emptyList()).posts.associateBy { it.id }
        assertEquals(com.blogdoumi.app.model.IgJob("abc123", 1766200000000L), ps["g1"]!!.igJob)
        assertNull(ps["g2"]!!.igJob)
        val again = Json.mergeBackup(Json.backupText(ps.values.toList()), emptyList()).posts.associateBy { it.id }
        assertEquals(ps, again)
        val o = JSONObject(Json.backupText(again.values.toList())).getJSONArray("posts")
        val byId = (0 until o.length()).map { o.getJSONObject(it) }.associateBy { it.getString("id") }
        assertEquals("abc123", byId["g1"]!!.getJSONObject("igJob").getString("id"))
        assertEquals(1766200000000L, byId["g1"]!!.getJSONObject("igJob").getLong("at"))
        assertFalse(byId["g2"]!!.has("igJob"))
        assertEquals("인스타에 올리는 중…", com.blogdoumi.app.model.Rules.progress(ps["g1"]!!).first)
    }

    @Test fun webKeysEqualModelKeys() {
        // ① 은 웹 글 객체의 키를 모두 가진 견본 (job 은 웹 백업에서 빠짐) → 앱이 쓰는 키와 정확히 같아야 함
        val raw = (0 until web.length()).map { web.getJSONObject(it) }.first { it.optString("id") == "mk1a2b3c4d" }
        val mine = Json.postToJson(byId("mk1a2b3c4d"), backup = true)
        assertEquals(raw.keySet(), mine.keySet())
        assertEquals(raw.getJSONObject("draft").keySet(), mine.getJSONObject("draft").keySet())
        assertEquals(raw.getJSONObject("info").keySet(), mine.getJSONObject("info").keySet())
        val rawReel = (0 until web.length()).map { web.getJSONObject(it) }.first { it.optString("id") == "mk3i8j9k0l" }
        assertEquals(rawReel.getJSONObject("draft").keySet(), Json.postToJson(byId("mk3i8j9k0l"), true).getJSONObject("draft").keySet())
        assertEquals(raw.keySet() + "job" + listOf("syncRev", "syncDirty", "syncSig"), Json.postToJson(byId("mk1a2b3c4d")).keySet())   // 기기 파일에는 job·동기화 표시도
    }

    @Test fun deviceFileKeepsMediaAndJob() {
        val p = Post(
            "a1", 10, 20, mapOf("대상" to "가"), listOf("좋아요"),
            listOf(Media("m1", "IMG_1.HEIC", "사진", "2026:12:18 10:00:00", "media/m1.heic", "thumbs/m1.jpg"),
                Media("m2", "VID_2.mp4", "영상", "2026:12:18 10:00:01", "media/m2.mp4", null)),
            job = Job("j1", "draft", 123L, "msg"), doneAt = null,
        )
        val back = Json.postFromJson(JSONObject(Json.postToJson(p).toString()))
        assertEquals(p, back)
        val b = Json.postToJson(p, backup = true)
        assertFalse(b.has("job"))
        assertEquals(0, b.getJSONArray("media").length())
        // 이름이 없는 사진은 만들어 줌
        val noName = JSONObject("""{"id":"x","created":1,"updated":1,"info":{},"media":[{"id":"q","kind":"영상","t":"","file":"media/q.mp4","thumb":null,"name":null}]}""")
        assertEquals("VID_q.mp4", Json.postFromJson(noName)!!.media[0].name)
    }

    @Test fun nullAndWrongTypes() {
        // 기기 org.json 은 null 을 "null"·0 으로 주므로 도우미가 isNull 을 먼저 봐야 함
        val o = JSONObject("""{"id":"n1","created":null,"updated":"12","info":{"대상":null,"분야":"맛집","x":true},"error":null,"url":null,
            "draft":{"title":null,"notice":null,"blocks":[{"media":null,"text":null},{"media":2.0,"text":"a","sec":null},"bad",null],"hashtags":[null,"#a",3],"media":null,"revision":null,"auto":"1","link":null},
            "prevDraft":"문자열","job":null,"doneAt":null,"warns":null,"undone":null,"copied":"true"}""")
        val p = Json.postFromJson(o)!!
        assertEquals(0L, p.created)
        assertEquals(0L, p.updated)            // 형이 다르면 기본값
        assertEquals(mapOf("분야" to "맛집"), p.info)
        assertEquals("", p.error)
        assertEquals("", p.url)
        assertNull(p.doneAt)
        assertNull(p.job)
        assertNull(p.prevDraft)                // 객체가 아니면 없음
        assertFalse(p.undone)
        assertFalse(p.copied)
        assertEquals(emptyList<String>(), p.warns)
        val d = p.draft!!
        assertEquals("", d.title)
        assertEquals(emptyList<String>(), d.notice)
        assertEquals(listOf(Block(null, ""), Block(2, "a", null)), d.blocks)
        assertEquals(listOf("#a"), d.hashtags)
        assertEquals(emptyList<DMedia>(), d.media)
        assertEquals(0, d.revision)
        assertEquals(0, d.auto)
        assertNull(d.link)
        assertNull(Json.postFromJson(JSONObject("""{"id":"x","info":null}""")))
        assertNull(Json.postFromJson(JSONObject("""{"id":null,"info":{}}""")))
        assertNull(Json.postFromJson(JSONObject("""{"info":{}}""")))
        assertNull(Json.postFromJson(JSONObject("""{"id":"x","info":[]}""")))
        // 도우미 자체
        val h = JSONObject("""{"a":null,"b":"s","c":3,"d":1.5}""")
        assertEquals("def", h.str("a", "def"))
        assertNull(h.strOrNull("a"))
        assertEquals("", h.str("c"))
        assertEquals(3, h.int("c"))
        assertEquals(0, h.int("b"))
        assertEquals(7L, h.long("zz", 7L))
        assertEquals(1.5, h.dbl("d")!!, 0.0)
        assertNull(h.dbl("a"))
    }

    @Test fun draftWriteRules() {
        val blog = Draft(kind = null, title = "t", ad = "광고", caption = "c", account = "@a",
            blocks = listOf(Block(null, "글"), Block(1, "")), media = listOf(DMedia("m1", "사진")))
        val j = Json.draftToJson(blog)
        for (k in listOf("kind", "ad", "caption", "account", "made", "link", "place")) assertFalse(k, j.has(k))
        for (k in listOf("title", "notice", "blocks", "hashtags", "media", "revision", "auto")) assertTrue(k, j.has(k))
        val b0 = j.getJSONArray("blocks").getJSONObject(0)
        assertTrue(b0.has("media") && b0.isNull("media"))
        assertFalse(b0.has("sec"))
        assertTrue(j.toString().contains("\"media\":null"))
        val reel = Draft(kind = "reels", title = "t", ad = "", caption = "c", account = null, link = "", place = null,
            blocks = listOf(Block(1, "자막", 1.5)), media = listOf(DMedia("m1", "사진")), made = "m", revision = 2, auto = 1)
        val rj = Json.draftToJson(reel)
        assertEquals("reels", rj.getString("kind"))
        assertEquals("", rj.getString("ad"))
        assertFalse(rj.has("account"))
        assertEquals("", rj.getString("link"))
        assertFalse(rj.has("place"))
        assertEquals(1.5, rj.getJSONArray("blocks").getJSONObject(0).getDouble("sec"), 0.0)
        assertEquals(reel, Json.draftFromJson(JSONObject(rj.toString())))
        assertFalse(rj.has("pin") || rj.has("card"))   // 없으면 안 씀
        val pc = reel.copy(pin = "신바시역 1분", card = listOf(listOf("메뉴", "라멘 980엔"), listOf("맵기", "5단계")))
        val pj = Json.draftToJson(pc)
        assertEquals("신바시역 1분", pj.getString("pin"))
        assertEquals("5단계", pj.getJSONArray("card").getJSONArray(1).getString(1))
        assertEquals(pc, Json.draftFromJson(JSONObject(pj.toString())))   // 백업·초안 저장 왕복
        val cb = Draft(title = "t", blocks = listOf(Block(1, "창가 자리", cap = "창가 2인석"), Block(null, "글")), media = listOf(DMedia("m1", "사진")))
        val cj = Json.draftToJson(cb)
        assertEquals("창가 2인석", cj.getJSONArray("blocks").getJSONObject(0).getString("cap"))
        assertFalse(cj.getJSONArray("blocks").getJSONObject(1).has("cap"))   // 없으면 안 씀
        assertEquals(cb, Json.draftFromJson(JSONObject(cj.toString())))
    }

    @Test fun mergeRules() {
        val local = byId("mk1a2b3c4d")
        val photo = listOf(Media("m1", "IMG_1.jpg", "사진", "2026:12:18 10:00:00", "media/m1.jpg", "thumbs/m1.jpg"))
        // 기기 것이 새것이면 건너뜀
        val newer = local.copy(updated = local.updated + 1, media = photo, info = local.info + ("대상" to "기기에서 고침"))
        val r1 = Json.mergeBackup(webText, listOf(newer))
        assertEquals(3, r1.n)
        assertEquals("기기에서 고침", r1.posts.first { it.id == local.id }.i("대상"))
        assertFalse(r1.changed.any { it.id == local.id })
        // 같으면 건너뜀
        assertEquals(3, Json.mergeBackup(webText, listOf(local)).n)
        // 파일 것이 새것이면 덮되 기기 사진은 유지, job 은 없앰
        val older = local.copy(updated = local.updated - 1, media = photo, job = Job("j", "draft", 1))
        val r2 = Json.mergeBackup(webText, listOf(older))
        assertEquals(4, r2.n)
        val got = r2.posts.first { it.id == local.id }
        assertEquals(photo, got.media)
        assertNull(got.job)
        assertEquals("판교 견본파스타", got.i("대상"))
        assertEquals(4, r2.posts.size)
        // 기기에만 있는 글은 그대로
        val mine = Post("only", 99_999_999_999_999L, 1)
        assertEquals("only", Json.mergeBackup(webText, listOf(mine)).posts.first().id)
        // 백업 파일이 아님
        for (bad in listOf("""{"app":"other","posts":[]}""", """{"app":"blogdoumi","posts":{}}""", """{"app":"blogdoumi"}""",
            "[1,2]", "글자", "", """{"app":null,"posts":[]}""")) {
            try { Json.mergeBackup(bad, emptyList()); fail(bad) } catch (e: NotBackup) { }
        }
        // v 는 검사하지 않음
        assertEquals(0, Json.mergeBackup("""{"app":"blogdoumi","v":99,"posts":[]}""", emptyList()).n)
    }

    @Test fun backupName() {
        assertEquals("블로그도우미_백업_20261218.json", Json.backupName(LocalDate.of(2026, 12, 18)))
        assertEquals("블로그도우미_백업_20260105.json", Json.backupName(LocalDate.of(2026, 1, 5)))
    }

    // 평가 V02 2단계: 직접 적은 달별 숫자(monthly)도 백업에. 불러올 때는 이 기기에 없는 달만, 달 키는 YYYY-MM 만 (웹 restore 와 같게)
    @Test fun backupMonthly() {
        val m = JSONObject().put("2026-12", JSONObject().put("coupang", "12500").put("adpost", "3000").put("apply", "8"))
        val text = Json.backupText(emptyList(), m)
        assertEquals("12500", JSONObject(text).getJSONObject("monthly").getJSONObject("2026-12").getString("coupang"))
        assertTrue(JSONObject(Json.backupText(emptyList())).getJSONObject("monthly").length() == 0)   // 적은 게 없어도 키는 있음 (웹과 같게)
        val inc = """{"app":"blogdoumi","v":1,"posts":[],"monthly":{"2026-12":{"coupang":"1","neighbors":"300","visitors":""},"2026-11":{"apply":"3"},"2026/10":{"apply":"9"},"2026-09":"x"}}"""
        val mine = JSONObject().put("2026-12", JSONObject().put("coupang", "777"))
        val out = Json.mergeMonthly(inc, mine)!!
        assertEquals("777", out.getJSONObject("2026-12").getString("coupang"))   // 이 기기 값이 이김
        assertEquals("300", out.getJSONObject("2026-12").getString("neighbors"))   // 있는 달도 빈 칸은 채움 (이달은 팔로워 때문에 늘 있음)
        assertFalse(out.getJSONObject("2026-12").has("visitors"))                  // 빈칸은 옮기지 않음
        assertEquals("3", out.getJSONObject("2026-11").getString("apply"))        // 없던 달은 채움
        assertFalse(out.has("2026/10"))                                           // 이상한 달 키는 버림
        assertFalse(out.has("2026-09"))                                           // 객체가 아니면 버림
        assertNull(Json.mergeMonthly("""{"app":"blogdoumi","posts":[]}""", mine))   // 예전 백업(monthly 없음)
        assertNull(Json.mergeMonthly(inc, out))                                    // 더할 달이 없으면 그대로
    }
}
