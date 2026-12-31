package com.blogdoumi.app.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.floor
import kotlin.random.Random

// 웹 index.html 의 규칙 함수를 그대로 옮긴 것 (설계 5.7·5.8). android.* 금지 — JVM 시험에서 돈다.

sealed class WarnBtn {
    data class Ask(val label: String, val q: String) : WarnBtn()
    data class Prefill(val label: String, val text: String) : WarnBtn()
    object PickMore : WarnBtn(); object GoInfo : WarnBtn(); object GoQa : WarnBtn()
}

data class WarnRow(val text: String, val buttons: List<WarnBtn>)

/** 한 조각씩 붙이기의 조각 (웹 pieces). photos = (번호, 종류), name = 조각 이름 (3.7 부터 rules.js 가 줌) */
data class Piece(val photos: List<Pair<Int, String>>, val cap: String, val text: String, val title: Boolean = false, val end: Boolean = false, val name: String = "")

object Rules {
    /** JS 의 공백 종류(String.prototype.trim·정규식 \s 와 같은 글자들). 정규식 [] 안에 넣어 쓴다. */
    private const val WS = "\\t\\n\\u000B\\f\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF"
    private val WS_SET: Set<Char> = (listOf('\t', '\n', '\u000B', '\u000C', '\r', ' ', '\u00A0', '\u1680') +
        ('\u2000'..'\u200A') + listOf('\u2028', '\u2029', '\u202F', '\u205F', '\u3000', '\uFEFF')).toSet()
    private val CUT = Regex("[$WS]*—.*\\z")
    private val REQ = Regex("'([^']+)'라고 요청")
    private val ASK = Regex("\\[확인 필요:?[$WS]*([^\\]]*)\\]")
    private val HARD = Regex("표시 문구|쿠팡 링크|'제공받은 것'")
    private val COPY_HARD = Regex("표시 문구|쿠팡 링크")
    private val DAY = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    // ---------- 작은 도구 ----------
    fun pad(n: Int): String = n.toString().padStart(2, '0')

    fun uid(): String {
        val abc = "0123456789abcdefghijklmnopqrstuvwxyz"
        return System.currentTimeMillis().toString(36) + (1..5).map { abc[Random.nextInt(36)] }.joinToString("")
    }

    fun mmss(sec: Long): String { val s = sec.coerceAtLeast(0); return "${s / 60}:${pad((s % 60).toInt())}" }

    /** 숫자만 뽑기, 없으면 0 */
    fun num(v: String?): Int {
        val d = (v ?: "").filter { it in '0'..'9' }.trimStart('0')
        if (d.isEmpty()) return 0
        return if (d.length > 9) Int.MAX_VALUE else d.toInt()
    }

    /** JS String.prototype.trim 과 같은 글자를 양 끝에서 지운다 (플랫폼 trim 금지) */
    fun jsTrim(s: String): String = s.trim { it in WS_SET }

    // ---------- 글 상태 ----------
    fun isReels(p: Post): Boolean = p.i("채널") == "인스타"
    fun both(p: Post): Boolean = p.i("채널") == "둘다"
    /** 올리기 버튼·창 이름 (웹 upTo, P1-5: '옮기기' 대신) */
    fun upTo(p: Post): String = if ((p.draft?.kind?.takeIf { it.isNotEmpty() } ?: if (isReels(p)) "reels" else "blog") == "reels") "인스타" else "네이버"
    /** 인터뷰 질문 묶음 (웹 questions): 맛집 / 방문(체험단이거나 주소 있음) / 제품(+분야별 하나) */
    fun questions(p: Post): List<Pair<String, String>> {
        val a = areaOf(p.info)
        val kind = if (a in K.FOOD) "맛집" else if (a in K.QA) a
            else if (a != "육아템" && a != "제품" && (p.i("유형") == "체험단" || jsTrim(p.i("지도")).isNotEmpty())) "방문" else "제품"
        return K.QA.getValue(kind) + K.QA_MORE[a].orEmpty()
    }
    /** 답한 질문만, 질문 순서대로 (웹 answers) */
    fun answers(p: Post): List<Pair<String, String>> =
        questions(p).mapNotNull { (q, _) -> p.answers?.get(q)?.takeIf { it.isNotEmpty() }?.let { q to it } }
    fun feeling(p: Post): String =
        jsTrim((p.chips.map { "$it." } + p.i("느낌") + answers(p).map { (q, a) -> "\n$q: $a" }).joinToString(" "))
    fun titleOf(p: Post): String = p.draft?.title?.takeIf { it.isNotEmpty() } ?: p.i("대상").ifEmpty { "이름 없는 글" }

    fun needPhotos(p: Post): Int = maxOf(0, num(p.info["최소사진수"]) - p.media.size)
    fun isEmpty(p: Post): Boolean = p.media.isEmpty() && p.draft == null && p.i("대상").isEmpty() && feeling(p).isEmpty()

    /** 사진 한 장(old)을 새 사진으로 바꿔 끼운다. 초안들도 사진을 id 로 가리키므로 함께 바꾼다 (얼굴 흐리게, 평가 V05 P0-3). 갤러리에 저장한 사진은 예전 것이므로 '사진 저장'도 다시 */
    fun swapMedia(p: Post, old: String, new: Media): Post {
        fun fix(d: Draft?) = d?.copy(media = d.media.map { if (it.file == old) it.copy(file = new.id) else it })
        return p.copy(media = p.media.map { if (it.id == old) new else it }.distinctBy { it.id }, draft = fix(p.draft), prevDraft = fix(p.prevDraft), savedPhotos = false)
    }

    /** 흐리기 전 사진 번호가 남은 글(늦게 온 초안, 다른 기기의 예전 글)을 흐린 사진으로. blurred = 예전 번호 → 새 번호. 바뀐 게 없으면 같은 객체 */
    fun reblur(p: Post, blurred: Map<String, String>, find: (String) -> Media?): Post {
        if (blurred.isEmpty()) return p
        var q = p
        for (old in (p.media.map { it.id } + listOfNotNull(p.draft, p.prevDraft).flatMap { d -> d.media.map { it.file } }).distinct()) {
            var id = blurred[old] ?: continue
            while (true) id = blurred[id] ?: break   // 흐린 사진을 또 흐리게 한 것
            q = swapMedia(q, old, q.media.find { it.id == id } ?: find(id) ?: continue)
        }
        return q
    }

    /** 초안에 실제로 들어간 사진 (글 순서) */
    fun usedMedia(d: Draft): List<DMedia> = d.blocks.mapNotNull { b -> b.media?.takeIf { it != 0 }?.let { d.media.getOrNull(it - 1) } }

    /** 끝 '한 장 정리' 초 (웹 cardSec): 서버가 줄 수에 맞춰 정한다, 예전 초안은 2.8 */
    fun cardSec(d: Draft): Double = (more(d.extra)?.optDouble("cardSec") ?: 0.0).let { if (it.isNaN() || it == 0.0) 2.8 else it.coerceIn(1.0, 8.0) }

    /** 영상 사본 최대 길이 초 (웹 VID_MAX, 영상공유설계안_V01) */
    const val VID_MAX = 60.0

    /** 60초 넘는 영상: 초안 장면들이 이 영상에서 쓰는 시작점 중 가장 이른 것 1초 앞부터 자른다 (없으면 처음부터, 웹 vidFrom) */
    fun vidFrom(p: Post, m: Media): Double {
        val d = p.draft ?: return 0.0
        val st = d.blocks.filter { b -> b.media?.let { d.media.getOrNull(it - 1)?.file } == m.id }.map { it.start ?: 0.0 }
        return if (st.isEmpty()) 0.0 else maxOf(0.0, st.min() - 1)
    }


    /** 릴스 전체 초 (JS Math.round). 끝 카드 포함 */
    fun secs(d: Draft): Int =
        floor(d.blocks.sumOf { b -> b.sec?.takeIf { it != 0.0 } ?: 2.0 } + (if (hasCard(d)) cardSec(d) else 0.0) + 0.5).toInt()

    /** 초안의 서버 칸 (cardHead·cardShare 등, Draft.extra 에 들어 있음). 없으면 null */
    fun draftStr(d: Draft, key: String): String? = str(d.extra, key)

    /** 장면의 서버 칸 (hi = 색 낱말, step = 순서 이름) */
    fun blockStr(b: Block, key: String): String? = str(b.extra, key)

    /** 흑백 '잠깐' 장면 */
    fun stop(b: Block): Boolean = more(b.extra)?.opt("stop") == true

    /** 첫 장면 가격 스티커 [작은 글, 가격] */
    fun badge(d: Draft): List<String>? = more(d.extra)?.optJSONArray("badge")?.takeIf { it.length() == 2 }?.let { listOf(it.optString(0), it.optString(1)) }

    /** 메뉴판 사진에서 읽어 확인이 필요한 가격 줄 ('공기밥 1,000원') */
    fun cardRead(d: Draft): String? = str(d.extra, "cardRead")

    private fun str(extra: String?, key: String): String? = (more(extra)?.opt(key) as? String)?.takeIf { it.isNotBlank() }

    /** extra 글자 → JSON. 릴스가 프레임마다 여러 번 물어서 푼 것을 기억해 둔다 (읽기만 할 것) */
    private fun more(extra: String?): org.json.JSONObject? = extra?.let { x ->
        synchronized(parsed) { parsed.getOrPut(x) { runCatching { org.json.JSONObject(x) }.getOrDefault(org.json.JSONObject()) } }
    }
    private val parsed = object : LinkedHashMap<String, org.json.JSONObject>() {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, org.json.JSONObject>) = size > 64
    }

    /** 9자가 넘는 자막은 띄어쓰기에서 두 덩어리로 나눠 차례로, 8~9자는 색 낱말이 뒤에 있을 때만 (웹 beatsOf). 색 낱말이 뒤에 있으면 그 앞에서, '잠깐!' 은 따로 */
    fun beatsOf(txt: String, sec: Float, hi: String?): List<String> {
        val w = txt.split(" ").filter { it.isNotEmpty() }
        fun len(a: List<String>) = a.sumOf { it.length }
        fun gap(j: Int) = kotlin.math.abs(len(w.take(j)) - len(w.drop(j)))
        val wait = w.firstOrNull() == "잠깐!"
        val at = if (hi.isNullOrEmpty()) -1 else w.indexOfFirst { it.startsWith(hi.substringBefore(' ')) }
        if (sec < 1.5f || w.size < 2 || !wait && len(w) <= (if (at > 0) 7 else 9)) return listOf(txt)
        var k = 1
        if (!wait) { if (at > 0 && len(w.take(at)) <= 9) k = at else for (j in 2 until w.size) if (gap(j) < gap(k)) k = j }
        if (k > 1 && w[k - 1] == "각") k--   // '각 3,000원'은 붙여서
        return listOf(w.take(k).joinToString(" "), w.drop(k).joinToString(" "))
    }

    /** 자막 한 줄 → (조각, 강조?). 색 낱말(hi)이 그 줄에 있으면 그것만, 없으면 숫자 (웹 hiParts) */
    fun hiParts(l: String, hi: String?): List<Pair<String, Boolean>> {
        val at = if (hi.isNullOrEmpty()) -1 else l.indexOf(hi)
        return if (at < 0) (if (hi.isNullOrEmpty()) numParts(l) else listOf(l to false)) else listOf(l.substring(0, at) to false, hi!! to true, l.substring(at + hi.length) to false).filter { it.first.isNotEmpty() }
    }

    /** 장면 i 가 시작될 때의 효과음 (웹 fxOf). i = 장면 수면 끝 카드 */
    fun fxOf(d: Draft, i: Int): String = when {
        i == 0 -> ""
        i == d.blocks.size -> "ding"
        stop(d.blocks[i]) -> "thud"
        blockStr(d.blocks[i], "step") != null -> "pop"
        else -> "whoosh"
    }

    /** 끝 카드를 그릴지 (웹 hasCard, 2026-12-20 회의): 줄이 있거나 보내기 권유(cardShare)가 있으면 */
    fun hasCard(d: Draft): Boolean = !d.card.isNullOrEmpty() || draftStr(d, "cardShare") != null

    private val NUM = Regex("[0-9][0-9,.:~]*[가-힣%]{0,2}")

    /** 숫자 강조 조각 (웹 numParts): 숫자 + 단위 2글자까지, 끝 두 글자가 한글이고 마지막이 조사면 뺀다 → (조각, 노랑?) */
    fun numParts(l: String): List<Pair<String, Boolean>> {
        val out = mutableListOf<Pair<String, Boolean>>()
        var last = 0
        for (m in NUM.findAll(l)) {
            var w = m.value
            if (w.length >= 2 && w.takeLast(2).all { it in '가'..'힣' } && w.last() in "에은는이가을를도라로의만") w = w.dropLast(1)
            if (m.range.first > last) out += l.substring(last, m.range.first) to false
            out += w to true
            last = m.range.first + w.length
        }
        if (last < l.length) out += l.substring(last) to false
        return out
    }

    fun showOf(p: Post): List<String> {
        val base = K.SHOW[p.i("유형")] ?: emptyList()
        val map = if (areaOf(p.info) in K.PLACES && p.i("유형") != "쿠팡" && "지도" !in base) listOf("지도") else emptyList()
        return (base + map).filter { !(isReels(p) && it in K.BLOG_ONLY) } +
            (if ((isReels(p) || both(p)) && p.i("유형") != "쿠팡") listOf("계정태그") else emptyList())
    }

    // ---------- 진행 단계 ----------
    /** (done 6칸, now). now = -1 이면 전부 끝 (작업 종류를 모르면 -1) */
    fun steps(p: Post): Pair<List<Boolean>, Int> {
        val done = if (p.url.isNotEmpty()) K.STEPS.map { true } else listOf(
            p.i("대상").isNotEmpty() || feeling(p).isNotEmpty(), p.media.isNotEmpty(), p.draft != null,
            p.draft != null && p.warns.isEmpty(), p.copied, false,
        )
        var now = done.indexOf(false)
        p.job?.let { now = mapOf("guide" to 0, "draft" to 2, "revise" to 3)[it.kind] ?: -1 }
        return done to now
    }

    /** 안내 한 줄. 굵게는 **…** 로 표시 (화면이 굵게 그림) */
    /** 광고 릴스를 발행했는데 유료 파트너십 레이블 체크 전 (웹 needLabel. 예전 판 체크 after.label 도 켠 것으로) */
    fun needLabel(p: Post): Boolean = p.draft?.reels == true && p.url.isNotEmpty() && (p.labelOk ?: 0L) <= 0L && p.after["label"] != true &&
        p.draft.notice.isNotEmpty() && p.i("유형") != "쿠팡"

    fun trackNote(p: Post, at: Long = System.currentTimeMillis()): String {
        if (needLabel(p)) return "인스타 앱에서 이 릴스의 **유료 파트너십 레이블**을 켰나요? 켰으면 [인스타에 올리기] 창 아래에서 체크해 주세요"
        if (needViews(p, at)) return "발행 7일이 지났어요 — [${upTo(p)}에 올리기] 창 맨 아래에 **조회수**를 적어 주세요"
        p.job?.let { j -> return "**${K.JOB[j.kind] ?: ""}**" + (if (j.msg.isNotEmpty()) " — " + cutNote(j.msg) else "") }
        val now = steps(p).second
        val w = p.warns.size
        val notes = listOf(
            "느낀 점을 체크해 주세요", "사진을 골라 주세요", "초안을 만들 차례예요",
            requests(p.warns).size.let { r ->   // 웹 fixable: 버튼의 (N건)과 같은 계산
                when {
                    r == w -> "고칠 것 **${w}건** — [모두 고치기] 한 번이면 돼요"
                    r > 0 -> "고칠 것 **${w}건** — ${r}건은 [모두 고치기], ${w - r}건은 직접"
                    else -> "고칠 것 **${w}건** — 항목 옆 버튼으로 직접 해 주세요"
                }
            }, "오른쪽 위 [${upTo(p)}에 올리기]를 누를 차례예요",
            if (p.draft?.reels == true) "게시했으면 [인스타에 올리기] → **⑤ 릴스 주소**에 넣어 주세요"
            else "발행했으면 [네이버에 올리기] → **④ 글 주소**에 넣어 주세요",
        )
        return notes.getOrNull(now)
            ?: if (p.i("유형") in K.GUIDE) "**발행 완료** — 체험단 사이트에 글 주소를 제출하세요" else "**발행 완료**"
    }

    // ---------- 성과·리듬 (8.5 계획, 웹 kst·attachList·rhythm·monthly·portfolio·resultReport 그대로) ----------
    private const val DAY_MS = 86_400_000L
    private const val KST = 9 * 3_600_000L
    /** 날(1~31) → 달별 숫자 안의 그날 팔로워 칸 이름 (웹 rules.js followKey: 1일 followersa … 26일 followersz, 27일 followersza …) */
    fun followKey(d: Int): String = "followers" + (if (d > 26) "z" else "") + ('a' + (if (d > 26) d - 27 else d - 1))
    /** 한국 날짜 'YYYY-MM-DD' (기기 시간대와 상관없이) */
    fun kst(t: Long): String = java.time.Instant.ofEpochMilli(t + KST).toString().substring(0, 10)
    /** 가이드 칸 값이 '예' 쪽인가 (웹 yesOf: 비었거나 아니·없·해당 없음·-·x 면 아님) */
    fun yesOf(v: String?): Boolean { val s = jsTrim(v ?: ""); return s.isNotEmpty() && !Regex("^(아니|없|해당\\s*없|-|x$)", RegexOption.IGNORE_CASE).containsMatchIn(s) }
    /** 가이드 필수 첨부 (B-04): 필수첨부 칸을 , ， 、 · / 와 '및' 으로 나눔 + 영상필수면 '영상'. 겹치면 하나 */
    fun attachList(info: Map<String, String>): List<String> {
        val a = (info["필수첨부"] ?: "").split(Regex("\\s*[,，、·/]\\s*|\\s+및\\s+")).map { jsTrim(it) }.filter { it.isNotEmpty() }
        return (if (yesOf(info["영상필수"])) a + "영상" else a).distinct()
    }
    /** 발행 7일이 지났는데 조회수가 없음 (목록 '조회수 적기') */
    fun needViews(p: Post, now: Long = System.currentTimeMillis()): Boolean =
        p.url.isNotEmpty() && p.doneAt != null && now - p.doneAt > 7 * DAY_MS && (p.stats?.views ?: 0L) == 0L

    /** G-02 발행 리듬: week = 이번 주(월요일부터, 한국 날짜) 발행 수, last = 분야 → 마지막 발행일, gap = 마지막 발행 뒤 지난 날(없으면 null), warn = 14일 이상 */
    /** 평가 V02 3단계: blog·reels = 이번 주 편수, gapBlog·gapReels = 마지막 발행 뒤 지난 날(없으면 null), warnBlog = 블로그 14일 공백 (rules.js rhythm.) */
    data class Rhythm(val week: Int, val last: Map<String, String>, val gap: Long?, val warn: Boolean,
                      val blog: Int = week, val reels: Int = 0, val gapBlog: Long? = gap, val gapReels: Long? = null, val warnBlog: Boolean = warn)
    fun rhythm(list: List<Post>, now: Long): Rhythm {
        fun day(t: Long) = Math.floorDiv(t + KST, DAY_MS)
        val today = day(now)
        val monday = today - Math.floorMod(today + 3, 7L)
        val pub = list.filter { it.url.isNotEmpty() && it.doneAt != null && it.doneAt != 0L }
        val last = LinkedHashMap<String, Long>()
        for (p in pub) { val a = areaOf(p.info).ifEmpty { "기타" }; if ((last[a] ?: 0L) < p.doneAt!!) last[a] = p.doneAt }
        fun gapOf(l: List<Post>) = l.maxOfOrNull { it.doneAt!! }?.let { today - day(it) }
        fun week(l: List<Post>) = l.count { day(it.doneAt!!) >= monday }
        val gap = gapOf(pub)
        val (r, b) = pub.partition { upTo(it) == "인스타" }   // 엔진이 늦게 뜨면(켠 직후) 이 값이 그대로 보이므로 rules.js 와 같게 나눈다 (4.12 가상 폰 시험)
        return Rhythm(week(pub), last.mapValues { kst(it.value) }, gap, gap != null && gap >= 14,
            week(b), week(r), gapOf(b), gapOf(r), (gapOf(b) ?: 0L) >= 14)
    }

    /** G-05 월간 돌아보기. extra = 직접 적은 coupang·apply·picked (글자). rows = 분야 → (편수, 조회수 합) */
    data class Month(val rows: Map<String, Pair<Int, Long>>, val n: Int, val views: Long, val coupang: Long, val apply: Long, val picked: Long, val rate: Long?, val focus: String)
    fun monthly(list: List<Post>, extra: Map<String, String>?, ym: String): Month {
        val rows = LinkedHashMap<String, Pair<Int, Long>>()
        for (p in list) if (p.url.isNotEmpty() && p.doneAt != null && p.doneAt != 0L && kst(p.doneAt).take(7) == ym) {
            val a = areaOf(p.info).ifEmpty { "기타" }
            val r = rows[a] ?: (0 to 0L)
            rows[a] = (r.first + 1) to (r.second + (p.stats?.views ?: 0L))
        }
        // 웹 sort 는 안정 정렬: 글당 조회수가 같으면 먼저 나온 분야
        val best = rows.entries.filter { it.value.second != 0L }.sortedByDescending { it.value.second.toDouble() / it.value.first }.firstOrNull()
        val n = rows.values.sumOf { it.first }
        val views = rows.values.sumOf { it.second }
        fun num(k: String) = extra?.get(k)?.trim()?.toDoubleOrNull()?.toLong() ?: 0L
        val apply = num("apply")
        val picked = num("picked")
        return Month(rows, n, views, num("coupang"), apply, picked, if (apply != 0L) Math.round(picked.toDouble() / apply * 100) else null,
            if (best != null) "다음 달은 글당 조회수가 가장 높은 '${best.key}' 분야를 한 편 더 써 보세요"
            else if (n > 0) "발행 7일 뒤 조회수를 적으면 잘 되는 분야를 골라 드려요" else "이번 달 발행한 글이 아직 없어요")
    }

    /** G-03 체험단 신청서에 붙일 내 리뷰 목록 (최근 발행 10개) */
    fun portfolio(list: List<Post>): String {
        val pub = list.filter { it.url.isNotEmpty() }.sortedByDescending { it.doneAt ?: 0L }.take(10)
        return (listOf("[최근 리뷰]") + pub.map { p ->
            val v = p.stats?.views ?: 0L
            "- ${areaOf(p.info).ifEmpty { "기타" }} · ${p.draft?.title?.ifEmpty { null } ?: p.i("대상")}${if (v != 0L) " (조회 $v)" else ""}\n  ${p.url}"
        }).joinToString("\n")
    }

    /** G-03 업체에 보내는 결과 보고 문구 (보내기는 직접) */
    fun resultReport(p: Post): String = listOf(
        "안녕하세요. ${if (p.i("플랫폼").isNotEmpty()) p.i("플랫폼") + " " else ""}체험단으로 ${p.i("대상")} 리뷰를 발행했어요.", "글 주소: ${p.url}",
        p.doneAt?.takeIf { it != 0L }?.let { "발행일: ${kst(it)}" } ?: "",
        p.stats?.views?.takeIf { it != 0L }?.let { v -> "조회수: $v" + (p.stats.at?.takeIf { it != 0L }?.let { " (${kst(it)} 기준)" } ?: "") } ?: "",
        "좋은 기회 주셔서 감사합니다.",
    ).filter { it.isNotEmpty() }.joinToString("\n")

    /** 주 1회 자동 백업 차례인가 (S-02): 켜져 있고, 글이 있고, 지난 자동 백업이 7일 이상 전(또는 없음) */
    fun autoBackupDue(last: Long?, now: Long, on: Boolean, n: Int): Boolean =
        on && n > 0 && (last == null || last <= 0L || now - last >= 7 * 86_400_000L || now < last)

    /** 3.5 한 번만 도는 정리: openFields=false → null(기본 펼침). 바뀌지 않은 글은 같은 객체 그대로 */
    fun resetFields(posts: List<Post>): List<Post> = posts.map { if (it.openFields == false) it.copy(openFields = null) else it }

    /** 목록 카드 진행 (웹 progress, P1-6): ('4/6 검사', 막대 채움 0~1). 작업 중이면 ' 중', 발행이면 '6/6 발행 완료' */
    fun progress(p: Post): Pair<String, Float> {
        val now = steps(p).second
        val end = now < 0
        val n = K.STEPS.size
        val k = if (end) n else now + 1
        return (if (p.igJob != null) "인스타에 올리는 중…" else "$k/$n ${if (end) "발행 완료" else K.STEPS[now]}${if (p.job != null) " 중" else ""}") to (if (end) n else now).toFloat() / n
    }

    // ---------- 마감 ----------
    /** 마감까지 남은 날. 마감일이 없거나(꼴이 틀려도) 발행했으면 null */
    fun dday(p: Post, today: LocalDate): Int? {
        if (p.url.isNotEmpty()) return null
        val day = dayDate(p.i("마감일")) ?: return null
        return ChronoUnit.DAYS.between(today, day).toInt()
    }

    /** 마감 가까운 순, 마감일 없는 글은 뒤에 (최근 것 먼저) */
    fun byDeadline(today: LocalDate): Comparator<Post> = Comparator { a, b ->
        val c = (dday(a, today) ?: 1_000_000_000).compareTo(dday(b, today) ?: 1_000_000_000)
        if (c != 0) c else b.created.compareTo(a.created)
    }

    fun dayString(d: LocalDate): String = d.toString()
    fun dayDate(s: String): LocalDate? = if (DAY.matches(s)) runCatching { LocalDate.parse(s) }.getOrNull() else null

    // ---------- 카테고리 (네이버블로그_세팅가이드 표와 같게) ----------
    /** 예전 분야(가전·육아)는 새 이름으로 (웹 areaOf) */
    fun areaOf(info: Map<String, String>): String { val f = jsTrim(info["분야"] ?: ""); return K.ALIAS[f] ?: f }

    // ---------- 목록 나눠 보기 (웹 inChan·listArea·shownPosts, 2026-12-28 요청) ----------
    fun listArea(p: Post): String = areaOf(p.info).ifEmpty { "기타" }
    fun nameOf(p: Post): String = p.i("대상").ifEmpty { titleOf(p) }   // 목록에서는 검색용 긴 제목보다 가게 이름을 먼저
    fun chanOf(p: Post): String = if (p.draft?.reels == true || isReels(p)) "인스타" else if (both(p)) "블로그+인스타" else "블로그"
    fun doneTime(p: Post): Long = p.doneAt?.takeIf { it > 0L } ?: p.created
    /** c = ""(전체) / 블로그 / 인스타. 둘 다 만들 글은 양쪽에 */
    fun inChan(p: Post, c: String): Boolean = c.isEmpty() || (if (chanOf(p) == "인스타") c == "인스타" else c == "블로그" || both(p))
    /** 진행 중(마감 가까운 순) 또는 발행 완료(최근 발행 순) 가운데 그 채널·분야 글. 골라 지우기는 늘 이 안에서만 */
    fun listOfTab(posts: List<Post>, done: Boolean, chan: String, area: String, today: LocalDate): List<Post> =
        posts.filter { it.url.isNotEmpty() == done && inChan(it, chan) && (area.isEmpty() || listArea(it) == area) }
            .sortedWith(if (done) compareByDescending { doneTime(it) } else byDeadline(today))
    /** 그 채널에 글이 있는 분야 (순서는 늘 같게: AREAS → 모르는 분야 → 기타) */
    fun listAreas(posts: List<Post>, chan: String): List<String> {
        val has = posts.filter { inChan(it, chan) }.map { listArea(it) }.toSet()
        return (K.AREAS + (has - K.AREAS.toSet() - "기타") + "기타").filter { it in has }
    }
    /** 화면 읽어 주기 한 문장 (웹 sayPost): 'D-2'·'4/6'·'12/28' 이 빼기·분수로 읽히지 않게 */
    fun say(p: Post, today: LocalDate): String {
        val n = dday(p, today)
        val t = p.i("유형")
        val now = steps(p).second
        val d = kst(doneTime(p))
        return listOf(
            nameOf(p), if (t == "내돈내산") "" else t + if (t == "체험단" && p.i("플랫폼").isNotEmpty()) " " + p.i("플랫폼") else "",
            when { n == null -> ""; n < 0 -> "마감 지남"; n == 0 -> "오늘 마감"; else -> "마감까지 ${n}일" }, listArea(p), chanOf(p),
            when {
                p.error.isNotEmpty() -> "오류가 났어요, 열어서 확인"
                p.url.isNotEmpty() -> "${d.substring(5, 7).toInt()}월 ${d.substring(8, 10).toInt()}일 발행"
                p.igJob != null -> "인스타에 올리는 중"
                now >= 0 -> "${K.STEPS.size}단계 중 ${now + 1}단계 ${K.STEPS[now]}" + if (p.job != null) " 중" else ""
                else -> ""
            },
            if (p.url.isEmpty()) "사진 ${p.media.size}장" else if (needViews(p)) "조회수 적기" else p.stats?.views?.takeIf { it > 0 }?.let { "조회 $it" } ?: "",
        ).filter { it.isNotEmpty() }.joinToString(", ")
    }
    private val NEAR = Regex("하남|위례|송파|성남|분당|판교")
    fun categoryOf(info: Map<String, String>): String {
        if (info["유형"] == "쿠팡") return "추천템"
        val f = areaOf(info)
        val addr = jsTrim(info["지도"] ?: "")
        if (f == "맛집") return "맛집 기록 → " + (if (addr.isEmpty() || NEAR.containsMatchIn(addr)) "동네 맛집" else if (Regex("^(서울|경기|인천)").containsMatchIn(addr)) "수도권 맛집" else "여행 맛집")
        if (f == "카페·디저트" || f == "아기랑 맛집") return "맛집 기록 → $f"
        if (f == "아이랑 갈 곳" || f == "육아 일상") return "육아 → $f"
        if (f == "육아템") return "육아 → 육아템 리뷰"
        if (f == "다이빙" || f == "골프") return "취미생활 → $f"
        return "제품 리뷰"
    }

    /** 쿠팡 링크 문구 (웹 BUY·서버 blog_draft.BUY 와 같게, W-05) */
    const val BUY = "👉 가격 확인하기: "

    /** 그림 글자(웹 \p{Extended_Pictographic})로 시작하는 소제목 줄인가. ✔ 로 시작하면 아님 (웹 isHead). 기기 정규식이 이 속성을 몰라서 범위로 */
    fun isHead(s: String): Boolean {
        if (s.isEmpty() || s.startsWith("✔")) return false
        val cp = s.codePointAt(0)
        return cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x23E9..0x23F3 || cp in 0x23F8..0x23FA ||
            cp in 0x2194..0x2199 || cp in 0x21A9..0x21AA || cp in 0x2B05..0x2B07 || cp in 0x2B1B..0x2B1C || cp in 0x25FB..0x25FE ||
            cp in 0x2934..0x2935 || cp in 0x231A..0x231B ||
            cp in intArrayOf(0xA9, 0xAE, 0x203C, 0x2049, 0x2122, 0x2139, 0x2328, 0x2388, 0x23CF, 0x24C2, 0x25AA, 0x25AB, 0x25B6, 0x25C0, 0x2B50, 0x2B55, 0x3030, 0x303D, 0x3297, 0x3299)
    }

    /** 문단 첫 줄이 소제목이면 (소제목, 나머지) — 소제목은 사진 위 (웹 headOf, W-03) */
    fun headOf(t: String): Pair<String, String> {
        val f = t.substringBefore('\n')
        return if (isHead(jsTrim(f))) jsTrim(f) to jsTrim(if ('\n' in t) t.substringAfter('\n') else "") else "" to t
    }

    // ---------- 내보내기 (법적 표시 위치 — 웹과 글자 하나까지 같게) ----------
    // 3.7 부터 exportText·exportCaption·pieces·pieceName·categoryOf·resultReport·portfolio·rhythm·monthly 는 '얼림':
    // 앱은 RulesJs(웹 rules.js) 결과를 쓰고, 이 Kotlin 은 JS 를 못 쓸 때의 대체 경로로만 남는다. 웹이 바뀌어도 고치지 않는다 (3.8 에서 지움)
    /** 네이버 본문: 표시 문구가 첫 줄. 이어지는 사진은 [사진 03~06] 한 자리로 */
    fun exportText(d: Draft): String {
        val out = if (d.notice.isNotEmpty()) (d.notice + "").toMutableList() else mutableListOf()
        val run = mutableListOf<Pair<Int, String>>()
        var n = 0
        fun flush() {
            if (run.isEmpty()) return
            val kind = run.map { it.second }.distinct().joinToString("·")
            out += "[$kind ${pad(run[0].first)}${if (run.size > 1) "~" + pad(run.last().first) else ""}]"
            run.clear()
        }
        for (b in d.blocks) {
            val m = b.media
            if (m != null && m != 0) run += ++n to (d.media.getOrNull(m - 1)?.kind ?: "사진")
            if (b.text.isNotEmpty()) {
                val (hd, rest) = if (m != null && m != 0) headOf(b.text) else "" to b.text
                if (hd.isNotEmpty()) { out += hd; out += "" }   // 소제목은 사진 위 (W-03)
                flush()
                if (m != null && m != 0 && !b.cap.isNullOrEmpty()) out += "▲ " + b.cap   // 사진 설명은 사진 자리 바로 아래 (웹 exportText)
                if (rest.isNotEmpty()) { out += rest; out += "" }
                if (!d.link.isNullOrEmpty() && b.text.startsWith("✅")) { out += BUY + d.link; out += "" }   // 쿠팡 링크: 한눈에 정리 아래 + 글 끝 (W-05)
            }
        }
        flush()
        if (!d.link.isNullOrEmpty()) { out += BUY + d.link; out += "" }
        if (!d.place.isNullOrEmpty()) { out += "📍 위치: ${d.place}"; out += "" }
        if (!d.map.isNullOrEmpty()) { out += "🗺️ ${mapLabel(d)}: ${d.map}"; out += "" }
        out += d.hashtags.joinToString(" ")
        return out.joinToString("\n")
    }

    /** 한 조각씩 붙이기 (웹 pieces, P1-4): 제목 / (사진 번호 + ▲설명) + 문단 … / 끝 줄(구매 링크·위치·지도·해시태그). 내용은 exportText 와 같다 */
    fun pieces(d: Draft): List<Piece> {
        val out = mutableListOf(Piece(emptyList(), "", d.title, title = true))
        val run = mutableListOf<Pair<Int, String>>()
        var n = 0
        var head = if (d.notice.isNotEmpty()) d.notice.joinToString("\n") + "\n\n" else ""   // 표시 문구는 첫 문단 조각 맨 앞
        for (b in d.blocks) {
            val m = b.media
            val has = m != null && m != 0
            if (has) run += ++n to (d.media.getOrNull(m!! - 1)?.kind ?: "사진")
            if (b.text.isNotEmpty()) {
                val (hd, rest) = if (has) headOf(b.text) else "" to b.text
                val last = out.last()
                if (hd.isNotEmpty() && !last.title) out[out.lastIndex] = last.copy(text = last.text + "\n\n" + hd)   // 소제목은 앞 조각 끝에 붙여 사진보다 먼저 (W-03)
                else if (hd.isNotEmpty()) { out += Piece(emptyList(), "", head + hd); head = "" }
                out += Piece(run.toList(), if (has) b.cap.orEmpty() else "", head + rest)
                run.clear()
                head = ""
                if (!d.link.isNullOrEmpty() && b.text.startsWith("✅")) out[out.lastIndex] = out.last().let { it.copy(text = it.text + "\n\n" + BUY + d.link) }
            }
        }
        val tail = listOfNotNull(
            d.link?.takeIf { it.isNotEmpty() }?.let { BUY + it }, d.place?.takeIf { it.isNotEmpty() }?.let { "📍 위치: $it" },
            d.map?.takeIf { it.isNotEmpty() }?.let { "🗺️ ${mapLabel(d)}: $it" }, d.hashtags.joinToString(" ").takeIf { it.isNotEmpty() },
        )
        out += Piece(run.toList(), "", head + tail.joinToString("\n\n"), end = true)
        return out
    }

    /** 조각 이름: '제목' / '사진 03~04 + 문단' / '위치·해시태그' */
    /** 네이버 영상 올리기 창 칸 (웹 rules.js videoMeta, 2026-12-20): 제목 40자 · 정보 = 그 영상 사진 설명(없으면 제목) 200자 ·
     *  태그 = 해시태그에서 #·특수문자를 뺀 것 10개까지 쉼표로 (네이버가 '특수문자는 태그로 등록할 수 없습니다'로 막음). rules.js 실패 때 대체용 */
    fun videoMeta(d: Draft, cap: String): Triple<String, String, String> {
        val tags = d.hashtags.map { it.replace(Regex("[^0-9A-Za-z가-힣]"), "") }.filter { it.isNotEmpty() }.distinct().take(10)
        return Triple(d.title.take(40), cap.ifEmpty { d.title }.take(200), tags.joinToString(", "))
    }

    fun pieceName(c: Piece): String = if (c.title) "제목" else
        (if (c.photos.isNotEmpty()) "사진 ${pad(c.photos[0].first)}${if (c.photos.size > 1) "~" + pad(c.photos.last().first) else ""} + " else "") +
            (if (c.end) "위치·해시태그" else "문단")

    /** 서식 복사용 HTML (웹 copyRich): 빈 줄로 나눈 덩어리마다 <p>, 첫 덩어리가 30자 이하 한 줄이고 뒤가 더 있으면 굵게 */
    fun richHtml(text: String): String {
        fun h(x: String) = x.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")
        val a = text.split("\n\n")
        return a.mapIndexed { i, x ->
            "<p>" + (if (i == 0 && a.size > 1 && x.length <= 30 && !x.contains('\n')) "<b>${h(x)}</b>" else h(x).replace("\n", "<br>")) + "</p>"
        }.joinToString("")
    }

    /** 지도 줄 이름: 서버가 해외 주소면 "구글 지도" 를 준다 (웹 d.mapName || '네이버 지도') */
    fun mapLabel(d: Draft): String = d.mapName?.takeIf { it.isNotEmpty() } ?: "네이버 지도"

    /** 인스타 캡션: 표시 문구가 첫 줄. null(키 없음)은 줄을 안 만들고 "" 는 빈 줄로 남는다 (웹 filter 그대로) */
    fun exportCaption(d: Draft): String {
        // 표시 문구가 한 줄이고 캡션 첫 줄이 있으면 '[광고] … · 첫 줄' 한 줄로 (60자 이하일 때만, T4·R-01)
        val cap = (d.caption ?: "").split("\n")
        val first = jsTrim(cap[0])
        val lead = if (d.notice.size == 1 && first.isNotEmpty()) "${d.notice[0]} · $first" else ""
        val lines = if (lead.isNotEmpty() && lead.length <= 60) mutableListOf(lead, cap.drop(1).joinToString("\n"))
            else d.notice.toMutableList().also { l -> d.caption?.let { l += it } }
        lines += ""
        d.account?.let { lines += it }
        d.place?.let { lines += if (it.isEmpty()) "" else "📍 위치: $it" }
        d.link?.let { lines += if (it.isEmpty()) "" else "구매 링크: $it" }
        val s = (lines.joinToString("\n") + "\n\n" + d.hashtags.joinToString(" ")).replace(Regex("\n{3,}"), "\n\n")
        return jsTrim(s)
    }

    /** 글자(코드포인트) 단위 줄 나누기. 새 줄은 그 글자가 공백이면 빈 줄로 시작 (웹 trimStart) */
    fun wrapText(text: String, max: Float, measure: (String) -> Float): List<String> {
        val lines = mutableListOf<String>()
        var line = ""
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val ch = String(Character.toChars(cp))
            i += ch.length
            if (measure(line + ch) > max && line.isNotEmpty()) { lines += line; line = jsTrim(ch) } else line += ch
        }
        if (line.isNotEmpty()) lines += line
        return lines
    }

    /** 사진 저장 파일 이름. jpeg = 다시 인코딩한 사진 */
    /** 저장 파일 이름 앞부분: 글 제목 (어느 발행물 것인지 알아보게, 웹 fileStem 과 같게) */
    fun fileStem(title: String): String =
        title.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]+"), " ").replace(Regex("[$WS]+"), " ").trim().take(40).trimStart('.').trim().ifEmpty { "먹놀키" }

    /** 제목_순서.확장자 */
    fun saveName(title: String, k: Int, name: String, jpeg: Boolean): String =
        "${fileStem(title)}_${pad(k)}." + if (jpeg) "jpg" else name.substringAfterLast('.')

    fun reelFileName(title: String): String = fileStem(title) + "_릴스.mp4"

    fun calTitle(info: Map<String, String>): String {
        val plat = info["플랫폼"] ?: ""
        return "[리뷰 마감] ${(info["대상"] ?: "").ifEmpty { "체험단" }}${if (plat.isNotEmpty()) " · $plat" else ""}"
    }

    // ---------- 검사 경고 ----------
    /** ' — ' 부터 끝을 잘라낸다 */
    fun cutNote(w: String): String = w.replace(CUT, "")

    /** 경고 속 '…'라고 요청 의 요청문들 */
    fun requests(warns: List<String>): List<String> = warns.mapNotNull { REQ.find(it)?.groupValues?.get(1) }

    /** 경고마다 보여 줄 글과 버튼 (서버명세 7.2 판정 순서) */
    fun warnRows(warns: List<String>, d: Draft): List<WarnRow> {
        val all = d.title + " " + (d.caption ?: "") + " " + d.blocks.joinToString(" ") { it.text }
        val asks = ASK.findAll(all).map { jsTrim(it.groupValues[1]) }.distinct().toList()
        return warns.map { s ->
            val f = REQ.find(s)?.groupValues?.get(1)
            // P1-2: AI 가 고칠 수 있는 경고(요청)는 맨 위 [모두 고치기] 하나로. 줄에는 직접 할 일만
            val buttons: List<WarnBtn> = when {
                f != null || s.contains("질문에") -> if (s.contains("질문에")) listOf(WarnBtn.GoQa) else emptyList()
                s.contains("[확인 필요]") -> asks.filter { it.isNotEmpty() }.map { WarnBtn.Prefill("$it 알려 주기", "$it: ") } +
                    WarnBtn.Ask("모르면 빼기", "[확인 필요] 표시된 문장은 빼 줘")
                s.contains("사진이") || s.contains("영상을") -> listOf(WarnBtn.PickMore)
                s.contains("칸") -> listOf(WarnBtn.GoInfo)
                else -> emptyList()
            }
            WarnRow(cutNote(s), buttons)
        }
    }

    /** 옮기기 창 맨 위 빨간 줄용: 필수 경고 첫 것의 ' — ' 앞부분 */
    fun hardWarn(warns: List<String>): String? = warns.firstOrNull { HARD.containsMatchIn(it) }?.let { cutNote(it) }

    /** 본문·캡션 복사 전에 확인창을 띄워야 하나 */
    fun needsCopyConfirm(warns: List<String>): Boolean = warns.any { COPY_HARD.containsMatchIn(it) }

    // ---------- 내 말투 ----------
    fun styleKey(p: Post): String = if (isReels(p)) "reels" else "blog"

    /** STYLE 버튼 문구와 정확히 같을 때만 기억한 새 묶음을 돌려준다. null = 기억할 문장 아님 */
    fun learnStyle(all: Map<String, Map<String, String>>, key: String, q: String): Map<String, Map<String, String>>? {
        val g = K.STYLE.entries.firstOrNull { q in it.value }?.key ?: return null
        return all + (key to ((all[key] ?: emptyMap()) + (g to q)))
    }

    /** 이 글 채널의 기억한 말투 (STYLE 묶음 순서) */
    fun styleOf(all: Map<String, Map<String, String>>, p: Post): List<String> {
        val mine = all[styleKey(p)] ?: return emptyList()
        return K.STYLE.keys.mapNotNull { mine[it] }
    }

    // ---------- 가이드 채우기 ----------
    /** 사람이 적은 칸은 덮지 않음, 분야는 4개만, 플랫폼은 공백 지워 목록 표기로. (새 글, 채운 칸 수) */
    fun applyGuide(p: Post, r: Map<String, String>): Pair<Post, Int> {
        val info = LinkedHashMap(p.info)
        var n = 0
        for ((k, v0) in r) {
            var v = v0
            if (v.isEmpty() || (info[k] ?: "").isNotEmpty() || (k == "분야" && v !in K.AREAS)) continue
            if (k == "플랫폼") v = K.PLATFORMS.firstOrNull { it == v.replace(Regex("[$WS]"), "") } ?: v
            info[k] = v
            n++
        }
        return p.copy(info = info, openFields = true, dirty = p.dirty || (p.draft != null && n > 0)) to n
    }

    // ---------- 주소 ----------
    fun isNaverUrl(s: String): Boolean = K.NAVER_URL.containsMatchIn(s)
    fun isInstaUrl(s: String): Boolean = K.INSTA_URL.containsMatchIn(s)

    /** 인스타 링크의 게시물 글자 (웹 igCode, 서버 ig_code). /p/ 와 /reel/ 이 달라도 같은 게시물이면 같다. 공유 링크(/share/…)는 빈 글자 */
    fun igCode(s: String): String = Regex("""instagram\.com/(?!share/)(?:[\w.]+/)?(?:p|reels?|tv)/([\w-]{5,40})""").find(s)?.groupValues?.get(1) ?: ""

    /** 인스타 성과를 불러올 수 있는 글: 앱이 올렸거나, 직접 올리고 링크를 넣은 릴스 (웹 igHas) */
    fun igHas(p: Post): Boolean = p.url.isNotEmpty() && (p.igPosted != null || (p.draft?.reels == true && isInstaUrl(p.url)))

    /** 웹 toLocaleString('ko-KR') 꼴: '2026. 12. 18. 오후 2:30:00' */
    fun madeNow(): String {
        val t = LocalDateTime.now()
        val h = t.hour % 12
        return "${t.year}. ${t.monthValue}. ${t.dayOfMonth}. ${if (t.hour < 12) "오전" else "오후"} ${if (h == 0) 12 else h}:${pad(t.minute)}:${pad(t.second)}"
    }
}
