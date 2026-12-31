package com.blogdoumi.app.data

import com.blogdoumi.app.model.Block
import com.blogdoumi.app.model.DMedia
import com.blogdoumi.app.model.Draft
import com.blogdoumi.app.model.IgJob
import com.blogdoumi.app.model.Job
import com.blogdoumi.app.model.Media
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.model.PostVoice
import com.blogdoumi.app.model.Rules
import com.blogdoumi.app.model.Stats
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.time.LocalDate
import java.time.format.DateTimeFormatter

// 글 JSON 읽기·쓰기 (설계 5.1~5.3). org.json 만, android.* 금지.
//
// 읽기 도우미: 기기의 org.json 은 JSON null 을 "null" 글자·0 으로 주고 시험용 org.json 은 "" 로 준다.
// 그래서 optString/optInt/optLong/optBoolean 을 직접 부르지 않고 이것만 쓴다.
// 모두 isNull(k)(키 없음 포함) 을 먼저 보고, 형이 다르면 기본값.

fun JSONObject.str(k: String, def: String = ""): String = if (isNull(k)) def else opt(k) as? String ?: def
fun JSONObject.strOrNull(k: String): String? = if (isNull(k)) null else opt(k) as? String
fun JSONObject.int(k: String, def: Int = 0): Int = intOrNull(k) ?: def
fun JSONObject.intOrNull(k: String): Int? = if (isNull(k)) null else (opt(k) as? Number)?.toInt()
fun JSONObject.long(k: String, def: Long = 0L): Long = longOrNull(k) ?: def
fun JSONObject.longOrNull(k: String): Long? = if (isNull(k)) null else (opt(k) as? Number)?.toLong()
fun JSONObject.dbl(k: String): Double? = if (isNull(k)) null else (opt(k) as? Number)?.toDouble()
/** 숫자 또는 숫자 글자("150") → 수. 웹 +(값) 과 같게 (빈 글자·숫자 아님은 null) */
fun JSONObject.numOrNull(k: String): Double? = if (isNull(k)) null else when (val v = opt(k)) {
    is Number -> v.toDouble()
    is String -> v.trim().toDoubleOrNull()
    else -> null
}
fun JSONObject.bool(k: String): Boolean = if (isNull(k)) false else opt(k) as? Boolean ?: false
fun JSONObject.arr(k: String): JSONArray? = if (isNull(k)) null else opt(k) as? JSONArray
fun JSONObject.obj(k: String): JSONObject? = if (isNull(k)) null else opt(k) as? JSONObject

/** 백업 파일이 아님 (JSON 이 아니거나 app != blogdoumi 거나 posts 가 배열이 아님) */
class NotBackup : Exception()

/** posts = 합친 뒤 전체(created 최신순), changed = 파일로 써야 할 글, n = 불러온 글 수 */
data class MergeResult(val posts: List<Post>, val changed: List<Post>, val n: Int)

object Json {
    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { if (isNull(it)) null else opt(it) as? String }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { if (isNull(it)) null else opt(it) as? JSONObject }

    private fun orNull(v: Any?): Any = v ?: JSONObject.NULL

    // ---------- 초안 ----------
    /** 서버로 보낼 때도 이것. blocks[].media 는 null 이라도 늘 쓴다 (서버가 대괄호로 읽음) */
    private val DRAFT_KEYS = setOf("kind", "ad", "caption", "account", "title", "notice", "blocks", "link", "place", "map", "mapName",
        "pin", "card", "hooks", "hashtags", "media", "made", "revision", "auto")
    private val POST_KEYS = setOf("id", "created", "updated", "media", "info", "draft", "prevDraft", "undone", "warns", "job", "error", "url",
        "doneAt", "copied", "copiedText", "savedPhotos", "titleCopied", "dirty", "mediaChanged", "openFields", "piece", "stats", "attached",
        "after", "labelOk", "igPosted", "music", "voice", "draftFeel", "cardOk", "igJob", "trashed", "syncRev", "syncDirty", "syncSig")
    private val BLOCK_KEYS = setOf("media", "text", "sec", "cap", "start", "whole")

    /** known 에 없는 키만 모은 JSON 글자 (없으면 null) */
    private fun JSONObject.rest(known: Set<String>): String? {
        val r = JSONObject()
        keys().forEach { k -> if (k !in known) r.put(k, opt(k)) }
        return if (r.length() == 0) null else r.toString()
    }

    /** 모르는 키를 먼저 넣는다 (아는 키가 덮어씀) */
    private fun JSONObject.putRest(extra: String?) {
        if (extra != null) runCatching { JSONObject(extra) }.getOrNull()?.let { e -> e.keys().forEach { k -> put(k, e.opt(k)) } }
    }

    fun draftToJson(d: Draft): JSONObject = JSONObject().apply {
        putRest(d.extra)
        if (d.reels) {   // 블로그 초안에는 kind·ad·caption·account 키를 쓰지 않는다
            put("kind", "reels")
            d.ad?.let { put("ad", it) }
            d.caption?.let { put("caption", it) }
            d.account?.let { put("account", it) }
        }
        put("title", d.title)
        put("notice", JSONArray(d.notice))
        put("blocks", JSONArray().apply {
            d.blocks.forEach { b ->
                put(JSONObject().apply {
                    putRest(b.extra)
                    put("media", orNull(b.media))   // put(k, null) 은 키를 지우므로 JSONObject.NULL
                    put("text", b.text)
                    b.sec?.let { put("sec", it) }
                    b.cap?.let { put("cap", it) }
                    b.start?.let { put("start", it) }
                    b.whole?.let { put("whole", it) }
                })
            }
        })
        d.link?.let { put("link", it) }
        d.place?.let { put("place", it) }
        d.map?.let { put("map", it) }
        d.mapName?.let { put("mapName", it) }
        d.pin?.let { put("pin", it) }
        d.card?.let { c -> put("card", JSONArray().apply { c.forEach { put(JSONArray(it)) } }) }
        d.hooks?.let { put("hooks", JSONArray(it)) }   // 서버가 릴스에만 준다 (빈 배열도 그대로)
        put("hashtags", JSONArray(d.hashtags))
        put("media", JSONArray().apply { d.media.forEach { put(JSONObject().put("file", it.file).put("kind", it.kind)) } })
        d.made?.let { put("made", it) }
        put("revision", d.revision)
        put("auto", d.auto)
    }

    fun draftFromJson(o: JSONObject): Draft = Draft(
        kind = o.strOrNull("kind"), title = o.str("title"), notice = o.arr("notice").strings(),
        ad = o.strOrNull("ad"),
        blocks = o.arr("blocks").objects().map { Block(it.intOrNull("media"), it.str("text"), it.dbl("sec"), it.strOrNull("cap"), it.dbl("start")?.takeIf { s -> s > 0 }, it.rest(BLOCK_KEYS), it.opt("whole") as? Boolean) },
        hooks = o.arr("hooks")?.strings(),
        caption = o.strOrNull("caption"), account = o.strOrNull("account"),
        link = o.strOrNull("link"), place = o.strOrNull("place"), map = o.strOrNull("map"), mapName = o.strOrNull("mapName"),
        pin = o.strOrNull("pin"),
        card = o.arr("card")?.let { c -> (0 until c.length()).mapNotNull { (c.opt(it) as? JSONArray)?.strings() } },
        hashtags = o.arr("hashtags").strings(),
        media = o.arr("media").objects().map { DMedia(it.str("file"), it.str("kind")) },
        made = o.strOrNull("made"), revision = o.int("revision"), auto = o.int("auto"),
        extra = o.rest(DRAFT_KEYS),
    )

    // ---------- 글 ----------
    private fun infoJson(p: Post): JSONObject = JSONObject().apply {
        p.info.forEach { (k, v) -> if (k != "느낌칩") put(k, v) }
        put("느낌칩", JSONArray(p.chips))
        p.answers?.let { put("답", JSONObject(it)) }
    }

    /** backup = 백업용 (job 키 없음, media=[]) */
    fun postToJson(p: Post, backup: Boolean = false): JSONObject = JSONObject().apply {
        put("id", p.id)
        put("created", p.created)
        put("updated", p.updated)
        put("media", JSONArray().apply {
            if (!backup) p.media.forEach { m ->
                put(JSONObject().put("id", m.id).put("name", m.name).put("kind", m.kind).put("t", m.t)
                    .put("file", m.file).put("thumb", orNull(m.thumb)).apply {
                        if (m.remote) put("remote", true)   // 웹처럼 참일 때만 키가 있다 (syncSig 가 같게)
                        if (m.th) put("th", true)
                        m.w?.let { put("w", it) }
                        m.h?.let { put("h", it) }
                        if (m.gone) put("gone", true)
                        if (m.noUp) put("noUp", true)
                        if (m.vr) put("vr", true)
                        m.vo?.let { put("vo", it) }
                        if (m.cp) put("cp", true)
                        m.cpo?.let { put("cpo", it) }
                        if (m.noUpV) put("noUpV", true)
                        m.vdur?.let { put("vdur", it) }
                    })
            }
        })
        put("info", infoJson(p))
        put("draft", p.draft?.let { draftToJson(it) } ?: JSONObject.NULL)
        put("prevDraft", p.prevDraft?.let { draftToJson(it) } ?: JSONObject.NULL)
        put("undone", p.undone)
        put("warns", JSONArray(p.warns))
        if (!backup) put("job", p.job?.let { JSONObject().put("id", it.id).put("kind", it.kind).put("at", it.at).put("msg", it.msg).apply { it.feel?.let { f -> put("feel", f) } } } ?: JSONObject.NULL)
        put("error", p.error)
        put("url", p.url)
        put("doneAt", orNull(p.doneAt))
        put("copied", p.copied)
        put("copiedText", p.copiedText)
        put("savedPhotos", p.savedPhotos)
        put("titleCopied", p.titleCopied)
        put("dirty", p.dirty)
        put("mediaChanged", p.mediaChanged)
        p.openFields?.let { put("openFields", it) }   // 웹처럼 접고 펼친 적이 있을 때만 키가 있다
        if (p.piece > 0) put("piece", p.piece)   // 웹처럼 진행 중일 때만 키가 있다 (백업 모양을 웹과 같게)
        p.stats?.let { s ->
            put("stats", JSONObject().apply {
                s.views?.let { put("views", it) }; s.at?.let { put("at", it) }; s.reach?.let { put("reach", it) }
                s.saved?.let { put("saved", it) }; s.shares?.let { put("shares", it) }; s.watch?.let { put("watch", it) }
            })
        }
        if (p.attached.isNotEmpty()) put("attached", JSONArray(p.attached))
        if (p.after.isNotEmpty()) put("after", JSONObject(p.after as Map<*, *>))
        p.labelOk?.takeIf { it > 0 }?.let { put("labelOk", it) }
        p.igPosted?.let { put("igPosted", it) }
        p.music?.let { put("music", it) }   // 웹처럼 고른 적이 있을 때만 키가 있다
        p.voice?.let { v -> put("voice", JSONObject().put("who", v.who).put("say", JSONArray().apply { v.say.forEach { put(it ?: JSONObject.NULL) } }).put("of", JSONArray(v.of))) }
        p.draftFeel?.let { put("draftFeel", it) }
        p.cardOk?.let { put("cardOk", it) }
        p.igJob?.let { put("igJob", JSONObject().put("id", it.id).put("at", it.at)) }   // 웹 백업도 igJob 을 담는다 (job 만 뺌)
        putRest(p.extra)   // 웹이 새로 더한 칸 (평가보고서 V02 2단계 동기화 시험에서 찾음)
        if (!backup) p.trashed?.let { put("trashed", it) }   // 휴지통 글은 백업에 안 들어가지만 혹시 몰라 키도 뺀다
        if (!backup) {   // 동기화 표시는 기기 전용 (백업·서버로 보내는 글에는 없음, rules.js SYNC_SKIP)
            put("syncRev", p.syncRev)
            put("syncDirty", p.syncDirty)
            put("syncSig", p.syncSig)
        }
    }

    /** id 가 없거나 info 가 객체가 아니면 null (그 글 버림). 모르는 키는 extra 에 담아 그대로 돌려준다 */
    fun postFromJson(o: JSONObject): Post? {
        val id = o.str("id").ifEmpty { return null }
        val io = o.obj("info") ?: return null
        val info = LinkedHashMap<String, String>()
        io.keys().forEach { k -> if (k != "느낌칩") io.strOrNull(k)?.let { info[k] = it } }
        val media = o.arr("media").objects().mapNotNull { m ->
            val mid = m.str("id").ifEmpty { return@mapNotNull null }
            val kind = m.str("kind")
            Media(
                id = mid, name = m.str("name").ifEmpty { if (kind == "영상") "VID_$mid.mp4" else "IMG_$mid.jpg" },
                kind = kind, t = m.str("t"), file = m.str("file"), thumb = m.strOrNull("thumb"),
                remote = m.bool("remote"), th = m.bool("th"), w = m.intOrNull("w"), h = m.intOrNull("h"),
                gone = m.bool("gone"), noUp = m.bool("noUp"),
                vr = m.bool("vr"), vo = m.dbl("vo")?.takeIf { it > 0 }, cp = m.bool("cp"), cpo = m.dbl("cpo"), noUpV = m.bool("noUpV"), vdur = m.dbl("vdur"),
            )
        }
        val job = o.obj("job")?.let { j -> j.str("id").takeIf { it.isNotEmpty() }?.let { Job(it, j.str("kind"), j.long("at"), j.str("msg"), j.strOrNull("feel")) } }
        return Post(
            id = id, created = o.long("created"), updated = o.long("updated"),
            info = info, chips = io.arr("느낌칩").strings(), media = media,
            answers = io.obj("답")?.let { a -> LinkedHashMap<String, String>().apply { a.keys().forEach { k -> a.strOrNull(k)?.let { put(k, it) } } } },
            draft = o.obj("draft")?.let { draftFromJson(it) }, prevDraft = o.obj("prevDraft")?.let { draftFromJson(it) },
            undone = o.bool("undone"), warns = o.arr("warns").strings(), job = job,
            error = o.str("error"), url = o.str("url"), doneAt = o.longOrNull("doneAt"),
            copied = o.bool("copied"), copiedText = o.bool("copiedText"), savedPhotos = o.bool("savedPhotos"),
            titleCopied = o.bool("titleCopied"), dirty = o.bool("dirty"), mediaChanged = o.bool("mediaChanged"),
            openFields = if (o.has("openFields")) o.bool("openFields") else null, piece = o.int("piece").coerceAtLeast(0),
            stats = o.obj("stats")?.let { s ->
                Stats(s.numOrNull("views")?.toLong(), s.longOrNull("at"), s.numOrNull("reach")?.toLong(), s.numOrNull("saved")?.toLong(),
                    s.numOrNull("shares")?.toLong(), s.numOrNull("watch"))
            },
            attached = o.arr("attached").strings(),
            after = o.obj("after")?.let { a -> a.keys().asSequence().associateWith { a.bool(it) } }.orEmpty(),
            labelOk = o.longOrNull("labelOk")?.takeIf { it > 0 },
            igPosted = o.opt("igPosted")?.takeIf { it != JSONObject.NULL }?.toString()?.ifEmpty { null },
            music = o.strOrNull("music"),
            voice = o.obj("voice")?.let { v -> PostVoice(v.str("who"), v.arr("say").let { a -> (0 until (a?.length() ?: 0)).map { i -> if (a!!.isNull(i)) null else a.optString(i) } }, v.arr("of").strings()) },
            igJob = o.obj("igJob")?.let { j -> j.str("id").takeIf { it.isNotEmpty() }?.let { IgJob(it, j.long("at")) } },
            trashed = o.longOrNull("trashed"), draftFeel = o.strOrNull("draftFeel"), cardOk = o.strOrNull("cardOk"),
            syncRev = o.long("syncRev"), syncDirty = o.bool("syncDirty"), syncSig = o.str("syncSig"),
            extra = o.rest(POST_KEYS),
        )
    }

    /** 서버로 보내는 info: 저장된 info + 느낌칩 + 한줄평(feeling) + 말투(style 을 ', ' 로). 저장하지 않는다 */
    /** mine = 내 예전 블로그 글에서 배운 말투 (웹 localStorage.myStyle, 없으면 ""). 서버가 블로그에만 쓴다 */
    /** 방문일 = 가장 이른 사진 촬영 시각 'YYYY:MM:DD HH:MM:SS' (B-03, 가격 'YYYY년 M월 방문 기준'). 내인스타 = 블로그 끝 인스타 안내 계정 (G-04, 꺼져 있으면 "") */
    fun infoFor(p: Post, style: List<String>, mine: String = "", insta: String = ""): JSONObject = infoJson(p).apply {
        put("한줄평", Rules.feeling(p))
        put("말투", style.joinToString(", "))
        put("내글말투", mine)
        put("방문일", p.media.map { it.t }.filter { it.isNotEmpty() }.minOrNull() ?: "")
        put("내인스타", insta)
    }

    // ---------- 백업 ----------
    /** monthly = 직접 적은 달별 숫자(prefs "monthly", 웹 localStorage.monthly). 웹처럼 늘 키가 있다 (평가 V02 2단계) */
    fun backupText(posts: List<Post>, monthly: JSONObject = JSONObject()): String = JSONObject().apply {
        put("app", "blogdoumi")
        put("v", 1)
        put("posts", JSONArray().apply { posts.forEach { put(postToJson(it, backup = true)) } })
        put("monthly", monthly)
    }.toString()

    /** 백업의 monthly 를 이 기기 것(mine)에 더한 새 값. 이 기기에 빈 칸만, 달 키는 YYYY-MM 만 (웹 restore 와 같게). 더한 것이 없으면 null */
    fun mergeMonthly(text: String, mine: JSONObject): JSONObject? {
        val inc = runCatching { (JSONTokener(text).nextValue() as JSONObject).optJSONObject("monthly") }.getOrNull() ?: return null
        val out = JSONObject(mine.toString())
        var n = 0
        inc.keys().forEach { ym ->
            val v = inc.optJSONObject(ym)
            if (v == null || !Regex("^\\d{4}-\\d{2}$").matches(ym)) return@forEach
            val m = out.optJSONObject(ym) ?: JSONObject()
            val add = v.keys().asSequence().filter { k -> v.optString(k).isNotEmpty() && !v.isNull(k) && m.optString(k).isEmpty() }.toList()
            if (add.isNotEmpty()) { add.forEach { m.put(it, v.get(it)) }; out.put(ym, m); n++ }
        }
        return if (n > 0) out else null
    }

    /** 웹 restore 그대로 합치기. 기기 것이 같거나 새것이면 건너뜀, 들어오는 글은 기기 사진 유지·job 없음 */
    fun mergeBackup(text: String, posts: List<Post>): MergeResult {
        val j = try { JSONTokener(text).nextValue() as? JSONObject } catch (e: JSONException) { null } ?: throw NotBackup()
        if (j.str("app") != "blogdoumi") throw NotBackup()
        val arr = j.arr("posts") ?: throw NotBackup()
        var all = posts
        val changed = mutableListOf<Post>()
        var n = 0
        for (x in arr.objects()) {
            val p = postFromJson(x) ?: continue
            val old = all.firstOrNull { it.id == p.id }
            if (old != null && old.updated >= p.updated) continue
            // 내 계정에도 다시 보낸다 (웹 restore: syncRev = 기기에 있던 같은 글의 값, syncDirty = true)
            val rec = p.copy(media = old?.media ?: emptyList(), job = null, syncRev = old?.syncRev ?: 0L, syncDirty = true, syncSig = old?.syncSig ?: "")
            all = all.filter { it.id != rec.id } + rec
            changed.removeAll { it.id == rec.id }
            changed += rec
            n++
        }
        return MergeResult(all.sortedByDescending { it.created }, changed, n)
    }

    fun backupName(today: LocalDate): String = "블로그도우미_백업_${today.format(DateTimeFormatter.BASIC_ISO_DATE)}.json"
}
