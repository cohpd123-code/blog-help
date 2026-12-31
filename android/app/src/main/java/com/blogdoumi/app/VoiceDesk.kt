package com.blogdoumi.app

import android.media.MediaPlayer
import android.media.MediaRecorder
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.blogdoumi.app.data.Json
import com.blogdoumi.app.data.obj
import com.blogdoumi.app.data.str
import com.blogdoumi.app.media.ReelError
import com.blogdoumi.app.media.Voice
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.net.ApiError
import com.blogdoumi.app.model.PostVoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** 릴스 음성: 고르기·만들기·녹음·들어 보기 (웹 voicePick·voiceMake·voiceRec·voicePlay). 소리 파일 이름에 열쇠를 넣어, 글이 바뀌면 저절로 안 맞게 된다 */
class VoiceDesk(private val store: Store, private val app: android.app.Application) {
    private val dir get() = File(app.filesDir, "voice").apply { mkdirs() }
    var busy by mutableStateOf<String?>(null); private set      // 음성을 만드는 중인 글 id
    var textOnly by mutableStateOf(false); private set          // 그중 읽을 문장만 쓰는 중
    var playing by mutableStateOf(false); private set
    var made by mutableIntStateOf(0); private set               // 파일이 새로 생기면 화면을 다시 그리게
    var recOpen by mutableStateOf(false)                        // 녹음 창
    private var player: MediaPlayer? = null

    fun who(p: Post): String = p.voice?.who.orEmpty()
    fun name(p: Post): String = Voice.LIST.firstOrNull { it.first == who(p) }?.second ?: "없음"
    private fun path(p: Post, who: String): File {
        val h = MessageDigest.getInstance("SHA-1").digest(Voice.key(who, p.draft!!, p.voice).toByteArray()).take(8).joinToString("") { "%02x".format(it) }
        return File(dir, "${p.id}_${who}_$h.m4a")
    }
    /** 지금 글·장면·문장에 맞는 음성 파일 (없으면 null) */
    fun file(p: Post, who: String = who(p)): File? = if (made < 0 || who.isEmpty() || p.draft == null) null else path(p, who).takeIf { it.length() > 0 }
    /** 예전 것이라도 만든 적이 있나 */
    fun had(p: Post, who: String): Boolean = made >= 0 && dir.list().orEmpty().any { it.startsWith("${p.id}_${who}_") }
    private fun keep(p: Post, who: String, from: File) {
        val to = path(p, who)
        dir.listFiles().orEmpty().filter { it.name.startsWith("${p.id}_${who}_") && it != to }.forEach { it.delete() }
        from.copyTo(to, overwrite = true); from.delete()
        made++
    }
    /** 지워진 글의 소리 치우기 (앱을 켤 때) */
    fun sweep(ids: Set<String>) { dir.listFiles().orEmpty().filter { it.name.substringBeforeLast('_').substringBeforeLast('_') !in ids }.forEach { it.delete() } }

    fun pick(who: String) {
        val p = store.cur ?: return
        stop(); store.musicPlay("")
        store.voiceEdit(p.id) { it.copy(voice = (it.voice ?: PostVoice()).copy(who = who)) }
    }
    fun edit(i: Int, text: String) {
        val p = store.cur ?: return
        val d = p.draft ?: return
        val t = text.replace(Regex("\\s+"), " ").trim().take(120)
        val say = Voice.say(d, p.voice).toMutableList()
        if (i !in say.indices || say[i] == t) return
        say[i] = t
        stop()
        store.voiceEdit(p.id, soon = true) { it.copy(voice = (it.voice ?: PostVoice()).copy(say = say, of = Voice.spots(d).map { s -> s.k })) }
    }

    /** 읽을 문장(빈 것만 AI 가 씀) + 음성. who 가 비면 문장만. 돌려줌 = 음성이 붙은 지금 글 */
    suspend fun make(id: String, who: String): Post {
        if (busy != null) throw ReelError("음성을 만드는 중이에요 · 끝난 뒤 눌러 주세요")
        busy = id; textOnly = who.isEmpty()
        try {
            val p = store.get(id) ?: throw ReelError("글이 지워졌어요")
            val d = p.draft ?: throw ReelError("초안이 없어요")
            fun mark(x: com.blogdoumi.app.model.Draft) = Voice.spots(x).map { it.k to it.sec }   // 초만 바뀌어도 음성이 어긋난다
            val of = Voice.spots(d).map { it.k }
            val body = JSONObject().put("info", store.infoBody(p)).put("draft", Json.draftToJson(d)).put("who", who)
                .put("say", JSONArray().apply { Voice.say(d, p.voice).forEach { put(it ?: JSONObject.NULL) } })
            val job = store.api.call("/api/voice", body).str("job")
            val t0 = System.currentTimeMillis()
            var r: JSONObject
            while (true) {
                delay(1000)
                val late = System.currentTimeMillis() - t0 > 240_000
                r = try { store.api.call("/api/job/$job") } catch (e: ApiError) { if (e.status != 0 || late) throw e; continue }   // 잠깐 끊긴 것은 기다린다
                if (r.str("status") == "error") throw ReelError(r.str("error"))
                if (r.str("status") != "run") break
                if (late) throw ReelError("음성이 너무 늦어요. 잠시 뒤 다시 눌러 주세요")
            }
            val res = r.obj("result") ?: throw ReelError("음성을 받지 못했어요. 다시 눌러 주세요")
            val a = res.optJSONArray("say") ?: JSONArray()
            val say = (0 until a.length()).map { a.optString(it) }
            val now = store.get(id)
            if (now?.draft == null || mark(now.draft) != mark(d)) throw ReelError("그사이 장면이 바뀌었어요. 다시 눌러 주세요")
            val q = store.voiceEdit(id) { it.copy(voice = (it.voice ?: PostVoice()).copy(say = say, of = of)) } ?: throw ReelError("글이 지워졌어요")
            val tmp = File(app.cacheDir, "voice_$id.m4a")
            if (res.str("audio").isNotEmpty()) withContext(Dispatchers.IO) { tmp.writeBytes(Base64.decode(res.str("audio"), Base64.DEFAULT)); keep(q, who, tmp) }
            else if (res.optBoolean("limit") || res.optBoolean("fail")) {   // 한도이거나 AI 가 응답하지 않음 → 폰 음성
                val limit = res.optBoolean("limit")
                val cut = runCatching { Voice.device(app, q.draft!!, say, who, tmp) }.getOrNull()
                    ?: throw ReelError(if (!limit) "AI 음성이 응답하지 않아요. 잠시 뒤 다시 눌러 주세요" else "오늘 무료 음성을 다 썼어요 (오후 5시쯤 다시 채워져요). 지금은 [내 목소리]로 녹음하거나 [없음]을 골라 주세요")
                withContext(Dispatchers.IO) { keep(q, who, tmp) }
                store.toast((if (limit) "오늘 무료 음성을 다 써서" else "AI 음성이 응답하지 않아서") + " 폰에 들어 있는 음성으로 읽었어요" + if (cut) " · 문장이 길어 끝까지 못 읽어요" else "", 7000)
            }
            if (res.optBoolean("long")) store.toast("문장이 길어 끝까지 못 읽어요 · 조금 줄여 주세요", 8000)
            return q
        } catch (e: ReelError) { throw e
        } catch (e: ApiError) { if (e.status == 401) store.needLogin = true; throw ReelError(e.message ?: "음성을 만들지 못했어요. 다시 눌러 주세요")
        } finally { busy = null }
    }
    /** [음성 만들기]: 만들고 바로 들려 준다 */
    fun run(who: String = who(store.cur!!)) {   // who = "" 면 읽을 문장만
        val p = store.cur ?: return
        store.scope.launch {
            try { val q = make(p.id, who); if (store.curId == p.id && who.isNotEmpty()) file(q)?.let { play(it) } } catch (e: Exception) { store.toast(e.message ?: "음성을 만들지 못했어요. 다시 눌러 주세요", 8000) }
        }
    }
    /** 영상을 만들기 전: 골랐는데 아직 없거나 문장이 바뀌었으면 먼저 만든다 */
    suspend fun ready(p: Post): Post {
        val w = who(p)
        if (w.isEmpty() || file(p) != null) return p
        if (w == "me") throw ReelError("내 목소리를 아직 녹음하지 않았어요 · 초안의 [음성]에서 녹음하거나 [없음]을 골라 주세요")
        return make(p.id, w).also { if (file(it) == null) throw ReelError("읽을 문장이 모두 비어 있어요 · 문장을 적거나 [없음]을 골라 주세요") }   // 음성 없는 영상을 말없이 만들지 않는다
    }

    fun play(f: File) {
        stop(); store.musicPlay("")
        player = runCatching { MediaPlayer().apply { setDataSource(f.path); setOnCompletionListener { stop() }; prepare(); start() } }.getOrNull()
        playing = player != null
    }
    fun stop() { player?.let { runCatching { it.release() } }; player = null; playing = false }

    // ---------- 내 목소리 녹음: 영상을 소리 없이 틀어 놓고 처음부터 끝까지 한 번에 ----------
    private var rec: MediaRecorder? = null
    val take: File get() = File(app.cacheDir, "voice_take.m4a")
    fun openRec() {
        val p = store.cur ?: return
        store.onAskMic { if (store.curId == p.id) { stop(); store.musicPlay(""); recOpen = true } }
    }
    fun recPrepare(): Boolean = runCatching {
        recStop()
        @Suppress("DEPRECATION")
        rec = (if (android.os.Build.VERSION.SDK_INT >= 31) MediaRecorder(app) else MediaRecorder()).apply {
            setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioSamplingRate(44_100); setAudioEncodingBitRate(128_000)
            setOutputFile(take.path)
            prepare()
        }
    }.onFailure { recStop() }.isSuccess
    private var mine: Pair<String, String>? = null   // 이 녹음을 한 글과 그때의 열쇠
    fun recStart(p: Post): Boolean { mine = p.id to Voice.key("me", p.draft!!, p.voice); return runCatching { rec!!.start() }.isSuccess }
    /** 녹음을 끝낸다. 제대로 끝났으면 true */
    fun recStop(): Boolean { val r = rec ?: return false; rec = null; val ok = runCatching { r.stop() }.isSuccess; runCatching { r.release() }; return ok }
    fun recUse(p: Post) {
        recOpen = false
        val q = store.get(p.id)?.takeIf { it.draft != null && mine == it.id to Voice.key("me", it.draft, it.voice) }
            ?: return store.toast("그사이 글이 바뀌어서 이 녹음을 쓸 수 없어요 · 다시 녹음해 주세요", 7000)
        keep(q, "me", take); store.toast("녹음을 넣었어요 · 영상을 만들면 함께 들어가요", 5000)
    }
    /** 글을 옮기거나 닫을 때: 들어 보던 소리와 녹음 창을 끈다 (앞 글의 녹음이 다른 글에 들어가지 않게) */
    fun leave() { stop(); recOpen = false }
}
