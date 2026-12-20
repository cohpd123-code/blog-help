package com.blogdoumi.app

import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.blogdoumi.app.data.Json
import com.blogdoumi.app.model.Draft
import com.blogdoumi.app.model.RulesJs
import com.blogdoumi.app.model.parsePieces
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.security.MessageDigest

// 3.7 규칙 엔진 다리 시험 (웹규칙공유_설계_V01.md 6장): golden 입력 → Kotlin 모델 → Json → 붙이지 않은 WebView 의 rules.js → 정답과 글자 단위 비교.
// 대체 경로(Kotlin)로 빠지면 실패하도록 RulesJs.call 을 직접 부른다. 배포 전·rules.js 가 바뀐 날에 돌린다.
// golden 은 test/resources/golden 을 시험 APK assets 로 함께 넣어 읽는다 (build.gradle.kts).
@RunWith(AndroidJUnit4::class)
class RulesJsTest {
    companion object {
        private const val TAG = "RulesJsTest"
        private val ins get() = InstrumentationRegistry.getInstrumentation()
        private fun golden(n: String) = JSONObject(String(ins.context.assets.open("golden/$n").use { it.readBytes() }, Charsets.UTF_8))
        lateinit var inputs: JSONObject
        lateinit var expected: JSONObject
        private fun pss(): Int {   // 쓰레기를 치운 뒤 이 프로세스의 전체 PSS(KB)
            repeat(2) { Runtime.getRuntime().gc(); Thread.sleep(300) }
            return Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }.totalPss
        }

        /** A1: 화면에 붙이지 않은 WebView 에서 evaluateJavascript 가 도는지 + 시작 시간·메모리 */
        @BeforeClass @JvmStatic fun boot() {
            inputs = golden("inputs.json")
            expected = golden("expected.json")
            val pss0 = pss()
            val t0 = SystemClock.elapsedRealtime()
            ins.runOnMainSync { RulesJs.start(ins.targetContext) }
            val ok = runBlocking { RulesJs.call("categoryOf", JSONObject()) } != null
            val wall = SystemClock.elapsedRealtime() - t0
            val pss1 = pss()
            Log.i(TAG, "준비=$ok 시작→준비 ${RulesJs.readyMs}ms (첫 호출까지 ${wall}ms) · 앱 프로세스 PSS ${pss0}KB → ${pss1}KB (+${pss1 - pss0}KB, 렌더러 프로세스는 따로)")
            assertTrue("붙이지 않은 WebView 에서 규칙 엔진이 준비되지 않았어요", ok)
        }
    }

    private fun call(name: String, vararg args: Any?): String = runBlocking { RulesJs.call(name, *args) }.also { assertNotNull("$name 가 JS 에서 실패", it) }!!
    private fun str(json: String) = org.json.JSONTokener(json).nextValue() as String
    private fun mapOf(o: JSONObject) = o.keys().asSequence().associateWith { o.getString(it) }
    private val perf get() = inputs.getJSONObject("perfs")
    private val posts get() = perf.getJSONArray("posts").let { a -> (0 until a.length()).map { Json.postFromJson(a.getJSONObject(it))!! } }
    private fun postsJson() = JSONArray().apply { posts.forEach { put(Json.postToJson(it, backup = true)) } }

    @Test fun rulesShaMatchesGolden() {   // golden.bat 이 복사한 rules.js 와 정답이 같은 판인지
        val b = ins.targetContext.assets.open("rules.js").use { it.readBytes() }
        val sha = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
        assertEquals(expected.getString("rulesSha"), sha)
    }

    @Test fun exportTextCaptionPieces() {
        val drafts = inputs.getJSONArray("drafts")
        val text = expected.getJSONObject("exportText")
        val cap = expected.getJSONObject("exportCaption")
        val pcs = expected.getJSONObject("pieces")
        var n = 0
        for (i in 0 until drafts.length()) {
            val o = drafts.getJSONObject(i)
            val name = o.getString("name")
            val d = Json.draftToJson(Json.draftFromJson(o.getJSONObject("draft")))   // Kotlin 모델을 한 바퀴
            if (cap.has(name)) assertEquals(name, cap.getString(name), str(call("exportCaption", d)))
            if (text.has(name)) assertEquals(name, text.getString(name), str(call("exportText", d)))
            if (pcs.has(name)) {
                val want = pcs.getJSONArray(name)
                val got = parsePieces(call("pieces", d))
                assertEquals(name, want.length(), got.size)
                got.forEachIndexed { k, c ->
                    val w = want.getJSONObject(k)
                    assertEquals("$name $k", w.getString("name"), c.name)
                    assertEquals("$name $k", (0 until w.getJSONArray("photos").length()).map { w.getJSONArray("photos").getInt(it) }, c.photos.map { it.first })
                    assertEquals("$name $k", w.getString("cap"), c.cap)
                    assertEquals("$name $k", w.getString("text"), c.text)
                }
            }
            n++
        }
        assertTrue(text.length() >= 5 && cap.length() >= 5 && pcs.length() >= 5 && n >= 10)
    }

    // exportCaption(d, me): 계정 태그가 연결한 내 아이디면 뺀다 (대소문자·@ 무시), 남의 계정이면 그대로
    @Test fun captionDropsMyOwnAccount() {
        val d = Json.draftToJson(Draft(kind = "reels", title = "t", caption = "첫 줄", account = "@Mukno_Test", hashtags = listOf("#a")))
        assertFalse(str(call("exportCaption", d, "mukno_test")).contains("@Mukno_Test"))
        assertTrue(str(call("exportCaption", d, "other")).contains("@Mukno_Test"))
        assertTrue(str(call("exportCaption", d)).contains("@Mukno_Test"))
    }

    @Test fun videoMetaSameAsKotlin() {   // 네이버 영상 창 칸: rules.js 와 대체 Kotlin 이 같은 결과
        val d = Draft(title = "세부 스노쿨링 솔직후기", hashtags = listOf("#세부", "#스노쿨링!", "#a_b", "#세부"))
        for (cap in listOf("", "거북이 만난 순간")) {
            val o = org.json.JSONObject(call("videoMeta", Json.draftToJson(d), cap))
            assertEquals(com.blogdoumi.app.model.Rules.videoMeta(d, cap), Triple(o.getString("title"), o.getString("info"), o.getString("tags")))
        }
    }

    @Test fun categoryOf() {
        val infos = inputs.getJSONArray("infos")
        val exp = expected.getJSONObject("categoryOf")
        assertEquals(exp.length(), infos.length())
        for (i in 0 until infos.length()) {
            val o = infos.getJSONObject(i)
            assertEquals(o.getString("name"), exp.getString(o.getString("name")), str(call("categoryOf", JSONObject(mapOf(o.getJSONObject("info"))))))
        }
    }

    @Test fun rhythmMonthlyPortfolioReport() {
        val all = postsJson()
        val rh = perf.getJSONArray("rhythm")
        for (i in 0 until rh.length()) {
            val o = rh.getJSONObject(i)
            assertEquals(o.getString("name"), expected.getJSONObject("rhythm").getJSONObject(o.getString("name")).toString(),
                JSONObject(call("rhythm", all, o.getLong("now"))).toString())
        }
        val mo = perf.getJSONArray("monthly")
        for (i in 0 until mo.length()) {
            val o = mo.getJSONObject(i)
            val extra = if (o.isNull("extra")) null else JSONObject(mapOf(o.getJSONObject("extra")))   // Kotlin 이 쥐는 모양(글자)으로 한 바퀴
            assertEquals(o.getString("name"), expected.getJSONObject("monthly").getJSONObject(o.getString("name")).toString(),
                JSONObject(call("monthly", all, extra, o.getString("ym"))).toString())
        }
        assertEquals(expected.getJSONObject("portfolio").getString("all"), str(call("portfolio", all)))
        val rep = expected.getJSONObject("resultReport")
        val withUrl = posts.filter { it.url.isNotEmpty() }
        assertEquals(rep.length(), withUrl.size)
        for (p in withUrl) assertEquals(p.id, rep.getString(p.id), str(call("resultReport", Json.postToJson(p, backup = true))))
    }

    @Test fun typedWrappersAndShipDelay() {   // 앱이 쓰는 입구(대체 경로 포함)와 올리기 창 열기 지연 (pieces·본문·캡션·카테고리 = Store.prepShip)
        val drafts = inputs.getJSONArray("drafts")
        val list = (0 until drafts.length()).map { Json.draftFromJson(drafts.getJSONObject(it).getJSONObject("draft")) }
        val big = list.filter { !it.reels }.maxBy { it.blocks.size }
        val before = RulesJs.fallbacks
        val ms = (1..5).map {
            val t = SystemClock.elapsedRealtime()
            runBlocking { RulesJs.pieces(big); RulesJs.exportText(big); RulesJs.exportCaption(big); RulesJs.categoryOf(mapOf("분야" to "맛집")) }
            SystemClock.elapsedRealtime() - t
        }
        val t = SystemClock.elapsedRealtime()
        runBlocking { RulesJs.rhythm(posts, System.currentTimeMillis()) }
        Log.i(TAG, "올리기 창 계산(블록 ${big.blocks.size}개) ${ms}ms · 리듬 ${SystemClock.elapsedRealtime() - t}ms")
        assertEquals("대체 경로로 빠졌어요", before, RulesJs.fallbacks)
        assertTrue("올리기 창 계산이 느려요: $ms", ms.drop(1).max() < 100)
    }

    /** 동기화 규칙 golden (expected.json 의 sync.cases): rules.js 를 그대로 실행한 결과가 정답과 같은지 (JSON 비교, 키 순서 무시) */
    @Test fun syncCases() {
        fun canon(v: Any?): String = when (v) {
            is JSONObject -> v.keys().asSequence().sorted().joinToString(",", "{", "}") { JSONObject.quote(it) + ":" + canon(v.opt(it)) }
            is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { canon(v.opt(it)) }
            is String -> JSONObject.quote(v)
            is Number -> if (v.toDouble() == Math.floor(v.toDouble())) v.toLong().toString() else v.toString()
            null, JSONObject.NULL -> "null"
            else -> v.toString()
        }
        val cases = expected.getJSONObject("sync").getJSONArray("cases")
        assertTrue("sync.cases 가 비었어요", cases.length() > 0)
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val fn = c.getString("fn")
            val a = c.getJSONArray("args")
            val got = org.json.JSONTokener(call(fn, *Array(a.length()) { a.opt(it) })).nextValue()
            assertEquals("$fn #$i", canon(c.opt("want")), canon(got))
        }
    }
}
