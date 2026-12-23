package com.blogdoumi.app.model

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import com.blogdoumi.app.data.Json
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

// 3.7 웹 규칙 공유 (웹규칙공유_설계_V01.md 3장): 웹과 같은 assets/rules.js 를 화면에 붙이지 않은 WebView 하나에서 실행한다.
// 두 앱은 rulesCall(이름, 인자 JSON 배열) 하나만 부른다. 인자는 JSONObject.quote 로만 넣어 스크립트 끼워넣기를 막는다.
// JS 가 준비되지 않았거나 실패하면 예전 Kotlin(Rules.*, 3.7 부터 '얼림' = 웹이 바뀌어도 안 고침)으로 대신하고 Log 를 남긴다.
// 화면·영상 프레임에서 자주 부르는 함수(feeling·questions·numParts·wrapText·attachList…)는 Kotlin 그대로 (설계 5장).
@SuppressLint("StaticFieldLeak")   // 앱 Context 만 쥔다
object RulesJs {
    private const val TAG = "RulesJs"
    private const val WAIT = 2000L

    private var ctx: Context? = null
    private var web: WebView? = null
    private var ready = CompletableDeferred<Boolean>()
    /** 기능 확인 실패(오래된 WebView·WebView 없음) 때 한 번 불림 → 업데이트 안내 */
    var onBroken: (() -> Unit)? = null
    /** 성능 기록: 만들기 시작 → 준비까지 ms (-1 = 아직), 대체 경로를 쓴 횟수 */
    var readyMs: Long = -1L; private set
    var fallbacks: Int = 0; private set

    /** 앱 시작 때 화면이 그려진 뒤(idle) 메인 스레드에서 한 번 */
    fun start(c: Context) {
        if (ctx == null) ctx = c.applicationContext
        if (web == null) create()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create() {
        val c = ctx ?: return
        val t0 = SystemClock.elapsedRealtime()
        // 아직 시작 전에 부른 호출(앱 시작 직후 발행 리듬 등)도 이 준비를 기다리게, 끝나지 않은 준비는 그대로 쓴다
        val d = if (ready.isCompleted) CompletableDeferred<Boolean>().also { ready = it } else ready
        val src = try { c.assets.open("rules.js").use { String(it.readBytes(), Charsets.UTF_8) } } catch (e: Exception) { broken("rules.js 없음", e); return }
        val w = try { WebView(c) } catch (e: Throwable) { broken("WebView 없음", e); return }   // WebView 가 꺼졌거나 없는 기기
        val made = SystemClock.elapsedRealtime() - t0
        w.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
        }
        var injected = false
        w.webViewClient = object : WebViewClient() {
            override fun onPageFinished(v: WebView, url: String?) {
                if (v !== web || injected) return
                injected = true
                // rules.js + 기능 확인 (.at() = 크롬 92, \p{} = 64). 문법을 모르는 엔진이면 스크립트 전체가 실패해 "null"
                v.evaluateJavascript("$src\n;typeof rulesCall === 'function' && typeof [].at === 'function' && /\\p{Extended_Pictographic}/u.test('📍')") { r ->
                    if (r == "true") {
                        readyMs = SystemClock.elapsedRealtime() - t0
                        Log.i(TAG, "규칙 엔진 준비됨 ${readyMs}ms (WebView 만들기 ${made}ms)")
                        d.complete(true)
                    } else broken("기능 확인 실패: $r", null)
                }
            }

            // 렌더러가 죽어도 앱은 살린다. 다음 호출 때 다시 만든다
            override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail?): Boolean {
                Log.w(TAG, "렌더러 종료 (다음 호출 때 다시 만듦)")
                if (v === web) { web = null; d.complete(false) }
                v.destroy()
                return true
            }
        }
        web = w
        w.loadUrl("about:blank")
    }

    private fun broken(why: String, e: Throwable?) {
        Log.w(TAG, "규칙 엔진을 못 씀 → Kotlin 대신: $why", e)
        web?.destroy()
        web = null
        ready.complete(false)
        noRetry = true
        onBroken?.invoke()
    }
    private var noRetry = false

    /** rulesCall 결과 JSON 글자. 준비 안 됨·실패·2초 넘음이면 null */
    suspend fun call(name: String, vararg args: Any?): String? = withContext(Dispatchers.Main.immediate) {
        if (web == null && !noRetry) create()   // 렌더러가 죽은 뒤면 다시 만든다 (start 전이면 ctx 가 없어 그냥 넘어감)
        val ok = withTimeoutOrNull(WAIT) { ready.await() } ?: false   // start 전이면 idle 때 시작될 때까지 기다림
        val w = web
        if (!ok || w == null) return@withContext null
        val a = JSONArray().apply { args.forEach { put(it ?: JSONObject.NULL) } }.toString()
        val js = "(function(){try{return rulesCall(${JSONObject.quote(name)},${JSONObject.quote(a)})}catch(e){return null}})()"
        val r = withTimeoutOrNull(WAIT) { suspendCancellableCoroutine { k -> w.evaluateJavascript(js) { k.resume(it) } } }
        if (r == null || r == "null") null else JSONTokener(r).nextValue() as? String   // evaluateJavascript 는 결과를 JSON 으로 한 번 더 싼다
    }

    private suspend fun <T> via(name: String, vararg args: Any?, parse: (String) -> T, old: () -> T): T {
        val r = call(name, *args)?.let { runCatching { parse(it) }.onFailure { e -> Log.w(TAG, "$name 결과 해석 실패: ${e.javaClass.simpleName}") }.getOrNull() }
        if (r != null) return r
        fallbacks++
        Log.w(TAG, "$name: Kotlin 대체 경로")
        return old()
    }

    private fun str(s: String) = JSONTokener(s).nextValue() as String
    private fun posts(list: List<Post>) = JSONArray().apply { list.forEach { put(Json.postToJson(it, backup = true)) } }

    suspend fun exportText(d: Draft): String = via("exportText", Json.draftToJson(d), parse = ::str) { Rules.exportText(d) }
    /** me = 연결한 내 인스타 아이디 (웹 localStorage.igUser, 없으면 ""). 캡션의 계정 태그가 내 계정이면 뺀다. 얼린 Kotlin 대체 경로는 me 를 모름 */
    suspend fun exportCaption(d: Draft, me: String = ""): String = via("exportCaption", Json.draftToJson(d), me, parse = ::str) { Rules.exportCaption(d) }
    suspend fun categoryOf(info: Map<String, String>): String = via("categoryOf", JSONObject(info), parse = ::str) { Rules.categoryOf(info) }
    suspend fun pieces(d: Draft): List<Piece> = via("pieces", Json.draftToJson(d), parse = ::parsePieces) { Rules.pieces(d).map { it.copy(name = Rules.pieceName(it)) } }
    /** 네이버 영상 올리기 창 칸: (제목, 정보, 태그) */
    suspend fun videoMeta(d: Draft, cap: String): Triple<String, String, String> = via("videoMeta", Json.draftToJson(d), cap, parse = { s ->
        JSONObject(s).let { o -> Triple(o.getString("title"), o.getString("info"), o.getString("tags")) }
    }) { Rules.videoMeta(d, cap) }
    suspend fun resultReport(p: Post): String = via("resultReport", Json.postToJson(p, backup = true), parse = ::str) { Rules.resultReport(p) }
    /** ch = {neighbors, visitors, followers} 채널 숫자 (평가 V02 3단계, 없으면 빈 칸) */
    suspend fun portfolio(list: List<Post>, ch: JSONObject = JSONObject()): String = via("portfolio", posts(list), ch, parse = ::str) { Rules.portfolio(list) }
    suspend fun rhythm(list: List<Post>, now: Long): Rules.Rhythm = via("rhythm", posts(list), now, parse = ::parseRhythm) { Rules.rhythm(list, now) }
    /** 성과 보기: rules.js perf 만 (Kotlin 대체 경로 없음 — 실패하면 null). extra = prefs "monthly" 통째 */
    suspend fun perf(list: List<Post>, extra: JSONObject, ym: String, kind: String): Perf? =
        call("perf", posts(list), extra, ym, 6, kind)?.let { runCatching { parsePerf(it) }.onFailure { e -> Log.w(TAG, "perf 결과 해석 실패: ${e.javaClass.simpleName}") }.getOrNull() }
    /** 주별(토~금) 팔로워. 새 주부터, 적힌 주만. 실패하면 빈 목록 (표를 안 그림) */
    suspend fun followWeeks(extra: JSONObject, today: String): List<FollowWeek> = call("followWeeks", extra, today, 12)?.let { s ->
        runCatching { JSONArray(s).let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { FollowWeek(it.getString("from"), it.getString("to"), it.getLong("followers"), if (it.isNull("diff")) null else it.getLong("diff")) } } } }.getOrNull()
    } ?: emptyList()
    suspend fun monthly(list: List<Post>, extra: Map<String, String>?, ym: String): Rules.Month =
        via("monthly", posts(list), extra?.let { JSONObject(it) }, ym, parse = ::parseMonth) { Rules.monthly(list, extra, ym) }
}

// ---------- JS 결과 해석 (android.* 없음 — JVM 시험에서 돈다) ----------
private fun num(o: JSONObject, k: String): Long = (o.opt(k) as? Number)?.toLong() ?: 0L

/** pieces: [{photos:[{n,kind}], cap, text, title?, end?, name}] */
fun parsePieces(s: String): List<Piece> {
    val a = JSONArray(s)
    return (0 until a.length()).map { i ->
        val o = a.getJSONObject(i)
        val ph = o.optJSONArray("photos") ?: JSONArray()
        Piece(
            (0 until ph.length()).map { ph.getJSONObject(it).let { x -> x.getInt("n") to x.optString("kind") } },
            o.optString("cap"), o.getString("text"), o.optBoolean("title"), o.optBoolean("end"), o.getString("name"),
        )
    }
}

/** rhythm: {week, last:{분야:'YYYY-MM-DD'}, gap|null, warn} */
fun parseRhythm(s: String): Rules.Rhythm {
    val o = JSONObject(s)
    val last = o.getJSONObject("last")
    fun gap(k: String): Long? = if (!o.has(k) || o.isNull(k)) null else num(o, k)
    val week = o.getInt("week")
    return Rules.Rhythm(week, last.keys().asSequence().associateWith { last.getString(it) }, gap("gap"), o.getBoolean("warn"),
        o.optInt("blog", week), o.optInt("reels", 0), if (o.has("gapBlog")) gap("gapBlog") else gap("gap"), gap("gapReels"), o.optBoolean("warnBlog", o.getBoolean("warn")))
}

data class FollowWeek(val from: String, val to: String, val followers: Long, val diff: Long?)
data class PerfMonth(val ym: String, val n: Int, val blog: Int, val reels: Int, val views: Long, val counted: Int, val avg: Long, val noViews: Int, val picked: Long,
                     val reach: Long, val saved: Long, val shares: Long, val apply: Long, val coupang: Long, val adpost: Long, val income: Long, val rate: Long?)
data class PerfArea(val area: String, val n: Int, val avg: Long?)
data class PerfPost(val id: String, val title: String, val area: String, val type: String, val kind: String, val date: String,
                    val views: Long?, val reach: Long?, val saved: Long?, val shares: Long?, val rank: Int?, val x: Double?, val hot: Boolean)
data class Perf(val kind: String, val months: List<PerfMonth>, val areas: List<PerfArea>, val posts: List<PerfPost>, val typical: Long, val tips: List<String>)

/** perf: {kind, months:[..], areas:[{area,n,avg|null}], posts:[{id,title,area,type,kind,date,views|null,..,rank|null,x|null,hot}], typical, tips:[..]} */
fun parsePerf(s: String): Perf {
    val o = JSONObject(s)
    fun <T> arr(k: String, f: (JSONObject) -> T) = o.getJSONArray(k).let { a -> (0 until a.length()).map { f(a.getJSONObject(it)) } }
    val tips = o.getJSONArray("tips")
    fun opt(x: JSONObject, k: String) = if (x.isNull(k)) null else num(x, k)
    return Perf(
        o.getString("kind"),
        arr("months") { m -> PerfMonth(m.getString("ym"), m.getInt("n"), m.getInt("blog"), m.getInt("reels"), num(m, "views"), m.getInt("counted"), num(m, "avg"),
            m.getInt("noViews"), num(m, "picked"), num(m, "reach"), num(m, "saved"), num(m, "shares"),
            num(m, "apply"), num(m, "coupang"), num(m, "adpost"), num(m, "income"), opt(m, "rate")) },
        arr("areas") { a -> PerfArea(a.getString("area"), a.getInt("n"), opt(a, "avg")) },
        arr("posts") { p -> PerfPost(p.getString("id"), p.getString("title"), p.getString("area"), p.getString("type"), p.getString("kind"), p.getString("date"),
            opt(p, "views"), opt(p, "reach"), opt(p, "saved"), opt(p, "shares"), if (p.isNull("rank")) null else p.getInt("rank"),
            if (p.isNull("x")) null else p.getDouble("x"), p.getBoolean("hot")) },
        num(o, "typical"),
        (0 until tips.length()).map { tips.getString(it) },
    )
}

/** monthly: {rows:{분야:{n,views}}, n, views, coupang, apply, picked, rate|null, focus} */
fun parseMonth(s: String): Rules.Month {
    val o = JSONObject(s)
    val rows = o.getJSONObject("rows")
    return Rules.Month(
        rows.keys().asSequence().associateWith { rows.getJSONObject(it).let { r -> r.getInt("n") to num(r, "views") } },
        o.getInt("n"), num(o, "views"), num(o, "coupang"), num(o, "apply"), num(o, "picked"),
        if (o.isNull("rate")) null else num(o, "rate"), o.getString("focus"),
    )
}
