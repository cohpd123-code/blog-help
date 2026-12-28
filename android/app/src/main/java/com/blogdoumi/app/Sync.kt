package com.blogdoumi.app

import com.blogdoumi.app.media.Clip
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.util.Log
import com.blogdoumi.app.data.Json
import com.blogdoumi.app.data.arr
import com.blogdoumi.app.data.bool
import com.blogdoumi.app.data.long
import com.blogdoumi.app.data.longOrNull
import com.blogdoumi.app.data.obj
import com.blogdoumi.app.data.str
import com.blogdoumi.app.media.Gallery
import com.blogdoumi.app.media.Images
import com.blogdoumi.app.media.Shrink
import com.blogdoumi.app.model.Media
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.model.Rules
import com.blogdoumi.app.model.RulesJs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 동기화 오류. status 0 = 인터넷 끊김, -1 = 앱 안 문제(문구 그대로), 그 밖 = HTTP 상태 */
class SyncErr(val status: Int, override val message: String) : Exception(message)

/** 목록 상태 줄 (웹 syncSt): busy 맞추는 중 · at 마지막으로 맞춘 ms · off 오프라인 · err 실패 이유 */
data class SyncSt(val busy: Boolean = false, val at: Long = 0L, val off: Boolean = false, val err: String = "")

/** 내 회원 정보 (profiles): status = pending | approved | suspended | rejected */
data class Me(val status: String, val role: String, val name: String)

/**
 * 기기 간 동기화·회원 (웹 static/sync.js 를 그대로 옮김, 동기화_앱반영_명세_V01.md). 수파베이스와 SDK 없이 REST 로 직접 주고받는다 (PATCH 안 씀).
 * 무엇을 보내고, 받은 글을 어떻게 합치고, 충돌 때 사본을 어떻게 만드는지는 rules.js 의 syncData·syncSig·syncMerge·syncConflict 를 RulesJs 로 그대로 실행 (이식 금지).
 * 로그인 표는 키 저장소로 암호화(Secret "sbAuth"). 토큰·이메일·비밀번호는 로그에 남기지 않는다. 관리 화면은 웹에만.
 */
class Sync(private val s: Store, private val scope: CoroutineScope) {
    private class Auth(val access: String, val refresh: String, val exp: Long, val uid: String, val email: String, val url: String)
    private class Sb(val url: String, val key: String)

    private val prefs get() = s.repo.prefs
    private val secret get() = s.api.secret
    private fun now() = System.currentTimeMillis()

    // ---------- 화면이 보는 상태 ----------
    private var sb: Sb? by mutableStateOf(null)            // 서버 /api/me 의 sync {url, key}. 없으면 동기화·회원 기능을 모두 숨긴다
    private var auth: Auth? = null
    var signedIn: Boolean by mutableStateOf(false); private set
    var email: String by mutableStateOf(""); private set
    var me: Me? by mutableStateOf(null); private set
    var adopted: Boolean by mutableStateOf(false); private set   // 이 기기 글이 이 계정 것으로 정해졌나 (prefs syncUser = 계정 id)
    var st: SyncSt by mutableStateOf(SyncSt()); private set
    /** 계정 창: 열림 · 모드(in 로그인 / up 가입 / wait 승인 대기 / me 내 계정) · 창 안 빨간 글 · 보내는 중 */
    var open: Boolean by mutableStateOf(false)
    var mode: String by mutableStateOf("in")
    var err: String by mutableStateOf("")
    var busy: Boolean by mutableStateOf(false); private set
    /** 사진을 받는 중인 글 id (사진 자리에 '사진을 받는 중…') */
    var fetching: Set<String> by mutableStateOf(emptySet()); private set

    val on: Boolean get() = sb != null
    val isAdmin: Boolean get() = me?.status == "approved" && me?.role == "admin"
    val canSync: Boolean get() = sb != null && signedIn && me?.status == "approved" && adopted

    init {
        auth = secret.get("sbAuth")?.let { runCatching { authOf(JSONObject(it), null) }.getOrNull() }
        signedIn = auth != null
        email = auth?.email ?: ""
        adopted = auth != null && prefs.getString("syncUser", null) == auth?.uid
        s.api.bearer = { if (auth != null) tok() else "" }   // AI 서버에도 (승인 회원이면 서버 비밀번호 없이 통과)
    }

    companion object {
        /** 보낼 칸: base(마지막으로 맞춘 서버 값)와 다른 칸만 (지운 칸은 '' 로 보내 서버에서도 지움).
         *  base 가 없으면(4.7 이전에서 올라왔거나 처음 로그인) 다른 기기 값을 덮지 않게 서버에 비어 있는 칸만 채운다 */
        internal fun monthlyDiff(mine: JSONObject, base: JSONObject?, server: JSONObject): JSONObject {
            val out = JSONObject()
            for (ym in mine.keys()) {
                val m = mine.optJSONObject(ym) ?: continue
                for (f in m.keys()) {
                    val v = m.optString(f)
                    val send = if (base != null) v != (base.optJSONObject(ym)?.optString(f, "") ?: "")
                        else v.isNotEmpty() && (server.optJSONObject(ym)?.optString(f, "") ?: "").isEmpty()
                    if (send) out.put(ym, (out.optJSONObject(ym) ?: JSONObject()).put(f, v))
                }
            }
            return out
        }

        /** 사진 id = 파일 이름·보관함 경로. rules.js syncTake 와 같은 검사 (웹 /^[\w-]{1,64}$/) */
        val ID = Regex("^[A-Za-z0-9_-]{1,64}$")
        private val UID = Regex("^[0-9A-Za-z-]{1,64}$")
        private const val PHOTO_SIDE = 1600
        private const val PHOTO_Q = 80
        private const val MAX_BYTES = 25 * 1024 * 1024   // 받는 응답 상한 (줄인 사진은 0.3~0.5MB)
        /** 이 앱이 쓰는 수파베이스는 하나뿐. 서버 주소를 악성 서버로 바꿔도 비밀번호·표가 다른 곳으로 가지 않게 고정 */
        const val SB_URL = "https://blvydacsogfiektodsql.supabase.co"

        /** 서버가 준 sync.url 이 우리 수파베이스면 끝 / 를 뗀 주소, 아니면 null (= 동기화 꺼짐) */
        fun sbUrl(url: String?): String? = url?.trimEnd('/')?.takeIf { it == SB_URL }

        /** 웹 sbErr 와 같은 문구 */
        fun errText(j: JSONObject?, st: Int): String {
            val m = listOf("msg", "message", "error_description", "error").firstNotNullOfOrNull { k -> j?.opt(k)?.takeIf { it is String && it.isNotEmpty() } as? String } ?: ""
            val code = (j?.opt("error_code") as? String) ?: ""
            fun has(r: String, t: String = m) = Regex(r, RegexOption.IGNORE_CASE).containsMatchIn(t)
            return when {
                has("invalid login|invalid_credentials", m + code) -> "이메일이나 비밀번호가 맞지 않아요"
                has("already registered|user_already_exists", m + code) -> "이미 가입한 이메일이에요. 로그인해 주세요"
                has("password") && has("least|short|weak") -> "비밀번호를 8자 이상으로 해 주세요"
                has("email") && has("invalid|valid") -> "이메일 주소를 확인해 주세요"
                Regex("not_approved").containsMatchIn(m) -> "관리자가 가입을 승인하면 쓸 수 있어요"
                Regex("admin_only").containsMatchIn(m) -> "관리자만 할 수 있어요"
                Regex("not_self").containsMatchIn(m) -> "내 계정은 바꿀 수 없어요"
                Regex("quota").containsMatchIn(m) -> "내 글 보관함(50MB)이 가득 찼어요. 오래된 글을 백업 받고 지워 주세요"
                has("row-level security|Unauthorized") && st == 403 -> "내 사진·영상 보관함(300MB)이 가득 찼어요. 오래된 글을 지우면 비워져요"
                has("signup.*disabled|signups not allowed") -> "지금은 가입을 받지 않아요"
                st == 429 -> "요청이 많아요. 잠시 뒤 다시 해 주세요"
                else -> "동기화 서버 오류(${st})예요. 잠시 뒤 다시 해 주세요"
            }
        }
    }

    // ---------- 수파베이스 부르기 ----------
    private class Resp(val code: Int, val bytes: ByteArray) {
        val ok get() = code in 200..299
        fun json(): Any? = runCatching { JSONTokener(String(bytes, Charsets.UTF_8)).nextValue() }.getOrNull()
    }

    private fun offline() = SyncErr(0, "인터넷이 끊겼어요. 연결되면 다시 맞춰요")

    /** 서버가 알려 준 주소 (아직 모르면 로그인 때 저장한 주소) */
    private fun base(): String = sb?.url ?: auth?.url?.takeIf { it == SB_URL } ?: throw SyncErr(-1, "동기화 정보가 없어요")
    private fun key(): String = sb?.key ?: prefs.getString("sbKey", null) ?: throw SyncErr(-1, "동기화 정보가 없어요")

    private suspend fun raw(path: String, method: String = "GET", body: ByteArray? = null, type: String = "application/json",
                            head: Map<String, String> = emptyMap(), noAuth: Boolean = false, root: String = base(), k: String = key()): Resp {
        val url = root + path
        val t = if (!noAuth && auth != null) tok() else ""
        return withContext(Dispatchers.IO) {
            val c = try { URL(url).openConnection() as HttpURLConnection } catch (e: Exception) { throw offline() }
            try {
                c.connectTimeout = 30_000
                c.readTimeout = 60_000
                c.useCaches = false
                c.instanceFollowRedirects = false
                c.requestMethod = method
                c.setRequestProperty("apikey", k)
                if (t.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $t")
                head.forEach { (a, b) -> c.setRequestProperty(a, b) }
                if (body != null) {
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", type)
                    c.setFixedLengthStreamingMode(body.size)
                    c.outputStream.use { it.write(body) }
                }
                val code = c.responseCode
                val bytes = (if (code >= 400) c.errorStream else c.inputStream)?.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > MAX_BYTES) throw IOException("너무 큼")
                    }
                    out.toByteArray()
                } ?: ByteArray(0)
                Resp(code, bytes)
            } catch (e: IOException) {
                throw offline()
            } finally {
                c.disconnect()
            }
        }
    }

    private suspend fun sbJson(path: String, method: String = "GET", body: Any? = null, noAuth: Boolean = false): Any? {
        val r = raw(path, method, body?.toString()?.toByteArray(Charsets.UTF_8), noAuth = noAuth)
        val j = r.json()
        if (!r.ok) throw SyncErr(r.code, errText(j as? JSONObject, r.code))
        return j
    }

    private suspend fun rpc(fn: String, args: JSONObject): Any? = sbJson("/rest/v1/rpc/$fn", "POST", args)

    // ---------- 로그인 표 (1시간짜리, 만료 1분 전에 새로) ----------
    private val tokLock = Mutex()

    private suspend fun tok(): String = tokLock.withLock {
        val a = auth ?: return ""
        if (a.exp * 1000 - now() > 60_000) return a.access
        try {
            val r = raw("/auth/v1/token?grant_type=refresh_token", "POST", JSONObject().put("refresh_token", a.refresh).toString().toByteArray(Charsets.UTF_8), noAuth = true)
            val j = r.json() as? JSONObject
            if (r.ok && j != null) setAuth(j)
            else if (r.code == 400 || r.code == 401) {
                setAuth(null)
                st = SyncSt()
                s.toast("로그인이 풀렸어요. 목록 아래 [☁️ 로그인·가입]에서 다시 로그인해 주세요", 6000)
            }
        } catch (e: SyncErr) {
            // 인터넷이 끊겼으면 지금 표로 두고 다음에 다시
        }
        auth?.access ?: ""
    }

    private fun authOf(j: JSONObject, prev: Auth?): Auth? {
        val access = j.str("access_token").ifEmpty { return null }
        val user = j.obj("user")
        return Auth(
            access, j.str("refresh_token").ifEmpty { prev?.refresh ?: "" },
            j.longOrNull("expires_at") ?: (now() / 1000 + (j.longOrNull("expires_in") ?: 3600L)),
            user?.str("id")?.ifEmpty { null } ?: j.str("uid").ifEmpty { null } ?: prev?.uid ?: return null,
            user?.str("email")?.ifEmpty { null } ?: j.str("email").ifEmpty { null } ?: prev?.email ?: "",
            j.str("url").ifEmpty { null } ?: sb?.url ?: prev?.url ?: "",
        ).takeIf { UID.matches(it.uid) }
    }

    /** 따라하기를 껐다고 계정에 적기 (웹 coachKeep). 못 적으면 다음 로그인 연장 때 다시 */
    fun coachKeep() {
        if (auth == null) return
        scope.launch {
            try { sbJson("/auth/v1/user", "PUT", JSONObject().put("data", JSONObject().put("coach", "off"))) } catch (e: SyncErr) { }
        }
    }

    private fun setAuth(j: JSONObject?) {
        val a = j?.let { authOf(it, auth) }
        if (a?.uid != auth?.uid) {   // 로그아웃·다른 계정: 돌던 맞추기가 예전 계정 글·사진을 새 표로 올리지 않게 멈춘다
            running?.cancel(); soonJob?.cancel(); vidJob?.cancel()
            marking.values.forEach { it.cancel() }; marking.clear()
            st = SyncSt()
        }
        auth = a
        if (a == null) {
            secret.remove("sbAuth")
            me = null
            adopted = false
        } else {
            // 키 저장소가 고장 나면 저장하지 않고 이번 실행 동안만 (평문으로 남기지 않음)
            secret.put("sbAuth", JSONObject().put("access_token", a.access).put("refresh_token", a.refresh).put("expires_at", a.exp)
                .put("uid", a.uid).put("email", a.email).put("url", a.url).toString())
            j.obj("user")?.let { if (s.coachAcct(a.uid, it.obj("user_metadata")?.str("coach") == "off")) coachKeep() }
            sb?.let { prefs.edit().putString("sbKey", it.key).apply() }   // 공개 키 (비밀 아님). 서버보다 먼저 표를 새로 받을 때
        }
        signedIn = a != null
        email = a?.email ?: ""
    }

    // ---------- 시작·서버 응답 ----------
    /** 서버 /api/me 의 sync. 우리 수파베이스 주소(SB_URL) + sb_publishable_ 공개 키일 때만 쓴다 */
    private fun setSb(o: JSONObject?): Boolean {
        val url = sbUrl(o?.str("url")) ?: ""
        val key = o?.str("key").orEmpty()
        val ok = url.isNotEmpty() && key.startsWith("sb_publishable_")
        sb = if (ok) Sb(url, key) else null
        val a = auth
        if (sb != null && a != null && a.url != url) { setAuth(null); st = SyncSt() }   // 다른 수파베이스의 표는 보내지 않는다
        return sb != null
    }

    /** 앱을 열 때·서버에 다시 연결될 때 (웹 syncStart) */
    fun start(o: JSONObject?) {
        if (!setSb(o) || auth == null) return
        scope.launch {
            try { loadMe() } catch (e: SyncErr) { st = SyncSt(off = true); return@launch }
            if (me?.status == "approved" && !adopted) adopt()
            run()
            s.curId?.let { fetchMedia(it) }   // 앱을 열자마자 보던 글이면
        }
    }

    /** 서버가 401 (서버 비밀번호 또는 회원 로그인 필요). 본문의 sync 로 회원 로그인 화면을 띄운다 (웹 showLogin) */
    fun on401(body: JSONObject?) {
        body?.obj("sync")?.let { setSb(it) }
        if (sb == null) return
        err = ""
        mode = if (body?.str("reason") == "pending" || auth != null) "wait" else "in"
        if (auth != null) scope.launch { runCatching { loadMe() } }
    }

    /** 서버 주소가 다른 곳으로 바뀜: 예전 서버 쪽 로그인 표는 지운다 (이 기기 글은 그대로) */
    fun forget() {
        val a = auth
        val root = runCatching { base() }.getOrNull()
        val k = runCatching { key() }.getOrNull()
        if (a != null && root != null && k != null) scope.launch {   // 예전 수파베이스 쪽 표도 끊는다 (실패해도 무시, 화면은 안 막음)
            runCatching { raw("/auth/v1/logout?scope=local", "POST", "{}".toByteArray(), head = mapOf("Authorization" to "Bearer ${a.access}"), noAuth = true, root = root, k = k) }
        }
        setAuth(null)
        sb = null
        st = SyncSt()
        open = false
    }

    // ---------- 가입·로그인 ----------
    private suspend fun loadMe(): Me? {
        val a = auth ?: return null
        val rows = sbJson("/rest/v1/profiles?select=status,role,name&id=eq.${a.uid}") as? JSONArray
        val o = rows?.optJSONObject(0)
        me = o?.let { Me(it.str("status"), it.str("role"), it.str("name")) }
        return me
    }

    private suspend fun redeem(code: String): String {
        val r = rpc("redeem_invite", JSONObject().put("p_code", code)) as? JSONObject ?: JSONObject()
        return when {
            r.bool("ok") -> ""
            r.bool("locked") -> "코드를 5번 틀려 코드 넣기가 막혔어요. 관리자 승인을 기다려 주세요"
            r.bool("blocked") -> "쓸 수 없는 계정이에요. 관리자에게 물어봐 주세요"
            else -> "초대 코드가 맞지 않아요 (남은 횟수 ${maxOf(0L, r.long("left"))}번)"
        }
    }

    private suspend fun signOut() {
        try { if (auth != null) raw("/auth/v1/logout?scope=local", "POST", "{}".toByteArray()) } catch (e: SyncErr) { }   // scope=local: 이 기기만 (실패해도 기기에서 지움)
        setAuth(null)
        st = SyncSt()
    }

    private suspend fun afterLogin() {
        loadMe()
        if (me?.status == "approved") {
            open = false   // 처음 로그인 확인창이 계정 창 뒤에 가리지 않게
            if (!adopt()) return
            s.loggedIn()
            run(full = true)
        } else {
            mode = "wait"
            if (!s.needLogin) open = true
        }
    }

    /** 예/아니오 확인창을 띄우고 답을 기다린다 ([취소]·바깥 누르기 = 아니오) */
    private suspend fun ask(text: String): Boolean {
        val d = CompletableDeferred<Boolean>()
        s.confirm = Confirm(text, "확인", false, onYes = { d.complete(true) }, onNo = { d.complete(false) })
        return d.await()
    }

    private val adoptLock = Mutex()

    /** 처음 로그인: 이 기기 글을 내 계정에 올릴지 묻는다. 다른 계정 글이 있으면 섞이지 않게 백업 받고 비운다 (웹 adoptUser) */
    private suspend fun adopt(): Boolean = adoptLock.withLock {
        if (adopted) return true
        val a = auth ?: return false
        s.loaded.await()
        val prev = prefs.getString("syncUser", null)
        if (prev == a.uid) { adopted = true; return true }
        val all = s.syncAll()   // 휴지통 글·빈 글까지 (다른 계정에 섞이지 않게)
        val mine = s.posts.filter { !Rules.isEmpty(it) }
        if (prev != null && all.isNotEmpty()) {
            if (!ask("이 기기에는 다른 계정의 글이 ${all.size}개 있어요 (휴지통 포함).\n\n[확인]: 그 글을 백업 파일로 받은 뒤 이 기기에서 비우고, 이 계정 글을 받아요.\n[취소]: 로그아웃해요.")) { signOut(); return false }
            // 웹은 백업 파일을 내려받는다. 앱은 공유 창을 닫으면 잃으니 다운로드 폴더에 바로 쓰고, 못 쓰면 비우지 않는다
            val saved = runCatching {
                Gallery.saveBackup(s.app, Json.backupText(all, s.monthAll()), null, "블로그도우미_다른계정백업_${LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)}.json")
            }.isSuccess
            if (!saved) {
                s.toast("백업 파일을 만들지 못해 글을 비우지 않았어요. 로그아웃할게요", 6000)
                signOut()
                return false
            }
            s.toast("다른 계정 글 ${all.size}개를 다운로드 › 블로그도우미 폴더에 백업했어요", 6000)
            s.syncWipe()
        } else if (mine.isNotEmpty()) {
            if (!ask("이 기기에 있는 글 ${mine.size}개를 내 계정에 올릴까요?\n올리면 다른 기기에서도 보여요. (원본은 이 기기에 두고, 줄인 사진과 720p 영상 사본만 올려요)\n\n[취소]하면 로그아웃해요.")) { signOut(); return false }
            all.forEach { p -> s.syncUpdate(p.id) { it.copy(syncDirty = true, syncRev = 0L) } }
        }
        prefs.edit().putString("syncUser", a.uid).putString("syncSince", "").putString("syncTomb", "{}").apply()
        adopted = true
        true
    }

    // ---------- 계정 창 동작 (화면이 부른다) ----------
    fun openAcct() {
        err = ""
        mode = if (auth == null) "in" else if (me?.status == "approved") "me" else "wait"
        open = true
    }

    private fun act(f: suspend () -> Unit) {
        if (busy) return
        err = ""
        busy = true
        scope.launch {
            try { f() } catch (e: CancellationException) { throw e } catch (e: SyncErr) { err = e.message } catch (e: Exception) { err = "잠시 뒤 다시 해 주세요" } finally { busy = false }
        }
    }

    fun signIn(mail: String, pw: String) = act {
        setAuth(sbJson("/auth/v1/token?grant_type=password", "POST", JSONObject().put("email", mail.trim()).put("password", pw), noAuth = true) as? JSONObject)
        if (auth == null) throw SyncErr(-1, "로그인하지 못했어요. 잠시 뒤 다시 해 주세요")
        afterLogin()
    }

    fun signUp(mail: String, pw: String, pw2: String, name: String, code: String) = act {
        if (pw.length < 8) throw SyncErr(-1, "비밀번호를 8자 이상으로 해 주세요")
        if (pw != pw2) throw SyncErr(-1, "비밀번호 확인이 달라요")
        if (name.isBlank()) throw SyncErr(-1, "이름을 적어 주세요")
        val j = sbJson("/auth/v1/signup", "POST", JSONObject().put("email", mail.trim()).put("password", pw).put("data", JSONObject().put("name", name.trim())), noAuth = true) as? JSONObject
        if (j == null || j.str("access_token").isEmpty()) throw SyncErr(-1, "가입은 됐어요. 로그인해 주세요")
        setAuth(j)
        val msg = if (code.isNotBlank()) redeem(code.trim()) else ""
        afterLogin()
        if (msg.isNotEmpty()) { mode = "wait"; if (!s.needLogin) open = true; err = msg }
        else s.toast(if (me?.status == "approved") "가입됐어요 · 이제 글이 다른 기기와 맞춰져요" else "가입 요청을 보냈어요", 5000)
    }

    fun code(c: String) = act {
        if (c.isBlank()) return@act
        val msg = redeem(c.trim())
        if (msg.isNotEmpty()) err = msg else { s.toast("코드가 맞아요 · 이제 쓸 수 있어요", 4000); afterLogin() }
    }

    fun recheck() = act {
        afterLogin()
        if (me?.status != "approved") err = "아직 승인 전이에요"
    }

    fun logout() {
        s.confirm = Confirm("로그아웃할까요? 이 기기의 글은 그대로 남아요.", "로그아웃", false, onYes = {
            scope.launch {
                signOut()
                err = ""
                if (s.needLogin) mode = "in" else open = false
            }
        })
    }

    fun changePw(pw: String, pw2: String) = act {
        if (pw.length < 8) throw SyncErr(-1, "비밀번호를 8자 이상으로 해 주세요")
        if (pw != pw2) throw SyncErr(-1, "비밀번호 확인이 달라요")
        sbJson("/auth/v1/user", "PUT", JSONObject().put("password", pw))
        s.toast("비밀번호를 바꿨어요", 4000)
        open = false
    }

    fun syncNow() {
        open = false
        scope.launch {
            runNow()
            s.toast(st.err.ifEmpty { if (st.off) "인터넷이 끊겨 있어요" else "맞췄어요" })
        }
    }

    /** 목록 맨 위 상태 줄 (없으면 null = 줄 숨김). wait = 승인 대기·쓸 수 없는 계정 (빨간 글 + [자세히]) */
    fun line(): Pair<String, Boolean>? {
        if (sb == null || !signedIn) return null
        val m = me
        if (m?.status != "approved") return Pair(if (m?.status == "pending") "가입 승인을 기다리는 중이에요" else if (m != null) "쓸 수 없는 계정이에요" else "계정 확인 중…", true)
        val t = st
        return Pair(
            when {
                t.busy -> "맞추는 중…"
                t.off -> "오프라인 — 연결되면 맞춰요"
                t.err.isNotEmpty() -> "맞추지 못했어요 — " + t.err
                t.at > 0L -> "동기화됨 · " + ago(t.at)
                else -> "맞추기 전"
            },
            t.err.isNotEmpty(),
        )
    }

    private fun ago(t: Long): String {
        val sec = (now() - t) / 1000
        return if (sec < 60) "방금" else if (sec < 3600) "${sec / 60}분 전"
        else Instant.ofEpochMilli(t).atZone(ZoneId.of("Asia/Seoul")).format(DateTimeFormatter.ofPattern("HH:mm"))
    }

    // ---------- 맞추기 (지운 글 알리기 → 받기 → 보내기, 한 번에 하나) ----------
    private var running: Job? = null
    private var again = false
    private var fullAgain = false
    private var raced = false
    private var soonJob: Job? = null
    private val marking = HashMap<String, Job>()

    fun run(full: Boolean = false) {
        if (!canSync) return
        if (running?.isActive == true) { again = true; if (full) fullAgain = true; return }
        val uid = auth?.uid ?: return
        running = scope.launch {
            st = st.copy(busy = true)
            try {
                var f = full
                do {
                    again = false
                    if (fullAgain) { f = true; fullAgain = false }
                    pushTombs(uid)   // 지운 글 알리기를 먼저 (받기가 지운 글을 되살리지 않게)
                    pull(f, uid)
                    f = false
                    pushAll(uid)
                    monthly(uid)
                } while (again)
                st = SyncSt(at = now())
                vidRun()   // 영상 사본은 글 맞추기와 따로, 뒤에서 (큰 영상 때문에 글 맞추기가 멈추지 않게)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SyncErr) {
                st = SyncSt(at = st.at, off = e.status == 0, err = if (e.status == 0) "" else e.message)
                if (e.status == 0 && again) soon()   // 끊긴 채 기다리는 사이 망이 다시 잡혔으면 (연결 대기 30초) 곧 다시
                if (e.status == 401 || e.status == 403 || "승인" in e.message) scope.launch { runCatching { loadMe() } }   // 정지·승인 취소면 상태 줄에 바로
            } catch (e: Exception) {
                st = SyncSt(at = st.at, err = "잠시 뒤 다시 맞춰요")
            }
        }
    }

    /** 달별 숫자 (웹 syncMonthly, tools/supabase_setup_v5.sql). 고친 게 있으면 서버 값을 먼저 받아, 마지막으로 맞춘 값(monthlyBase)과
     *  달라진 칸만 push_kv 로 보낸다 — 예전엔 기기 사본 전체(빈 칸 포함)를 보내 다른 기기가 고친 값을 지웠다 (평가V03 P0-4).
     *  고친 게 없으면 받아서 합친다(서버 칸이 이김). 표가 없거나 실패해도 글 동기화는 그대로 (조용히 다음 번에). 계정이 바뀌면 멈춤 */
    private suspend fun monthly(uid: String) {
        try {
            val was = prefs.getString("monthlyUid", null)
            if (was != null && was != uid) prefs.edit().remove("monthlyDirty").remove("monthlyBase").putString("monthly", "{}").apply()   // 다른 계정 숫자는 올리지 않음
            val mine = JSONObject(js("monthlyClean", runCatching { JSONObject(prefs.getString("monthly", null) ?: "{}") }.getOrDefault(JSONObject())))
            val stamp = prefs.getString("monthlyDirty", null)
            val row = (sbJson("/rest/v1/user_kv?select=data&key=eq.monthly&user_id=eq.$uid") as? JSONArray)?.optJSONObject(0)
            same(uid)
            val server = JSONObject(js("monthlyClean", row?.opt("data")))
            var now = server
            if (stamp != null || (was == null && mine.length() > 0)) {   // 로그인 전에 적은 숫자는 처음 한 번 (빈 서버 칸만 채움)
                val base = prefs.getString("monthlyBase", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
                val diff = monthlyDiff(mine, base, server)
                if (diff.length() > 0) {
                    now = JSONObject(js("monthlyClean", rpc("push_kv", JSONObject().put("p_key", "monthly").put("p_data", diff))))
                    same(uid)
                }
            }
            if (prefs.getString("monthlyDirty", null) == stamp) {   // 보내는 사이 또 고쳤으면 그 칸은 다음 번에
                val cur = runCatching { JSONObject(prefs.getString("monthly", null) ?: "{}") }.getOrDefault(JSONObject())
                prefs.edit().putString("monthly", js("monthlyMerge", cur, now)).putString("monthlyBase", now.toString()).remove("monthlyDirty").apply()
            }
            prefs.edit().putString("monthlyUid", uid).apply()
            s.monthRev++
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Sync", "달별 숫자 맞추기 건너뜀: ${e.javaClass.simpleName}")
        }
    }

    private suspend fun runNow() {
        run()
        running?.join()
    }

    /** 3초 뒤 맞추기 (연속 저장은 묶어서 한 번) */
    fun soon() {
        soonJob?.cancel()
        soonJob = scope.launch { delay(3000); run() }
    }

    /** 글 저장 때 (Store.commit·휴지통): 기기 전용 칸이 아닌 내용이 바뀌었으면 '안 보낸 수정' (웹 syncMark) */
    fun mark(p: Post) {
        if (prefs.getString("syncUser", null) == null) return   // 한 번도 로그인한 적 없는 기기: 처음 로그인 때 모두 올린다
        if (p.syncDirty) { soon(); return }
        marking.remove(p.id)?.cancel()
        marking[p.id] = scope.launch {
            val sig = runCatching { sigOf(p) }.getOrNull()   // 규칙 엔진이 안 되면 고친 것으로 (잃지 않게)
            val cur = s.syncFind(p.id) ?: return@launch
            if (!cur.syncDirty && sig != cur.syncSig) s.syncUpdate(p.id) { if (it.syncDirty) it else it.copy(syncDirty = true) }
            if (s.syncFind(p.id)?.syncDirty == true) soon()
        }.also { j -> j.invokeOnCompletion { if (marking[p.id] === j) marking.remove(p.id) } }
    }

    /** 글 지우기: 서버에 있던 글(syncRev > 0)이면 다른 기기에도 지우라고 알린다 (웹 syncDrop) */
    fun drop(p: Post) {
        if (p.syncRev <= 0L) return
        val t = tombs()
        t.put(p.id, p.syncRev)
        prefs.edit().putString("syncTomb", t.toString()).apply()
        soon()
    }

    private fun tombs(): JSONObject = runCatching { JSONObject(prefs.getString("syncTomb", null) ?: "{}") }.getOrDefault(JSONObject())

    private suspend fun js(name: String, vararg a: Any?): String =
        RulesJs.call(name, *a) ?: throw SyncErr(-1, "규칙 엔진을 쓸 수 없어요. 앱을 다시 열어 주세요")

    private suspend fun sigOf(p: Post): String = JSONTokener(js("syncSig", Json.postToJson(p))).nextValue() as String

    /** 그사이 이 기기에서 또 고쳤나 (받은 글로 덮지 않고, 받은 시점도 넘기지 않는다 → 다음에 다시 받음) */
    private fun stale(id: String, local: Post?): Boolean {
        val bad = s.syncFind(id) !== local || s.typing(id) || marking[id]?.isActive == true
        if (bad) raced = true
        return bad
    }

    /** 받은 줄 하나 (rules.js syncMerge 가 정한 대로). 받은 글은 updated 를 바꾸지 않고 그대로 저장. 바꿨으면 true */
    private suspend fun takeRow(row: JSONObject): Boolean {
        val id = row.str("id")
        if (id.isEmpty() || id.length > 64) return false
        marking[id]?.join()
        val local = s.syncFind(id)
        val r = JSONObject(js("syncMerge", local?.let { Json.postToJson(it) }, row))
        when (r.str("op")) {
            "put" -> {
                var np = r.obj("post")?.let { Json.postFromJson(it) } ?: return false
                np = np.copy(job = local?.job, igJob = local?.igJob)   // 진행 중 작업은 이 기기 것만
                np = np.copy(syncSig = sigOf(np))   // 이 앱이 저장하는 모양으로 서명 (다음 저장 때 괜히 '고친 글'이 되지 않게)
                if (stale(id, local)) return false
                s.syncPut(np)
                if (s.curId == id) fetchMedia(id)   // 보고 있는 글에 새 사진이 왔으면 받는다
                return true
            }
            "del" -> {
                if (local == null || stale(id, local)) return false
                s.syncDel(id)
                return true
            }
        }
        return false
    }

    /** 맞추기를 시작한 계정(uid)이 그대로인지. 로그아웃·다른 계정이면 멈춘다 (요청마다 직전에) */
    private fun same(uid: String) { if (auth?.uid != uid) throw CancellationException("계정이 바뀌어 맞추기를 멈춤") }

    private suspend fun pull(full: Boolean, uid: String) {
        val since = if (full) "" else prefs.getString("syncSince", null) ?: ""
        // 서버 시각 기준, 2분 겹쳐 받는다 (경계에서 빠지는 글이 없게. 겹친 것은 판 번호가 같아 그냥 넘어감)
        val from = if (since.isEmpty()) "" else runCatching { OffsetDateTime.parse(since).minusMinutes(2).toInstant().toString() }.getOrDefault("")
        var max = since
        var off = 0
        raced = false
        while (true) {
            same(uid)
            val rows = sbJson(
                "/rest/v1/posts?select=id,data,rev,deleted,synced_at&user_id=eq.$uid" +
                    (if (from.isNotEmpty()) "&synced_at=gte." + URLEncoder.encode(from, "UTF-8") else "") +
                    "&order=synced_at.asc,id.asc&limit=100&offset=$off",
            ) as? JSONArray ?: throw SyncErr(-1, "동기화 서버 응답을 읽지 못했어요")
            for (i in 0 until rows.length()) {
                val row = rows.optJSONObject(i) ?: continue
                same(uid)
                takeRow(row)
                val at = row.str("synced_at")
                if (at > max) max = at
            }
            if (rows.length() < 100) break
            off += 100
        }
        same(uid)
        if (!raced) prefs.edit().putString("syncSince", max).apply()
    }

    private suspend fun pushTombs(uid: String) {
        val t = tombs()
        for (id in t.keys().asSequence().toList()) {   // 지운 글: 지움 표시도 판 번호 검사를 받는다
            same(uid)
            val r = rpc("push_post", JSONObject().put("p_id", id).put("p_data", JSONObject().put("id", id)).put("p_updated", now())
                .put("p_deleted", true).put("p_base_rev", t.optLong(id))) as? JSONObject ?: JSONObject()
            if (r.bool("conflict") && !r.bool("deleted") &&
                takeRow(JSONObject().put("id", id).put("data", r.opt("data") ?: JSONObject()).put("rev", r.opt("rev") ?: 0).put("deleted", false))
            ) s.toast("다른 기기에서 고친 글이라 지우지 않고 다시 가져왔어요", 6000)
            val now = tombs()
            now.remove(id)
            prefs.edit().putString("syncTomb", now.toString()).apply()
        }
    }

    private suspend fun pushAll(uid: String) {
        for (p in s.syncAll().filter { it.syncDirty && !Rules.isEmpty(it) }) pushOne(p.id, uid)
    }

    private suspend fun pushOne(id: String, uid: String) {
        do {   // 사진 먼저: 다른 기기가 글을 받았을 때 사진이 이미 있게. 올리는 사이에 사진이 바뀌면(얼굴 흐리게) 그것까지
            val ids = s.syncFind(id)?.media?.map { it.id }
            upMedia(id, uid)
        } while (s.syncFind(id)?.media?.map { it.id } != ids)
        val p = s.syncFind(id) ?: return
        if (!p.syncDirty) return
        val pj = Json.postToJson(p)
        val sig = JSONTokener(js("syncSig", pj)).nextValue() as String
        val data = JSONObject(js("syncData", pj))
        same(uid)
        val r = rpc("push_post", JSONObject().put("p_id", id).put("p_data", data).put("p_updated", p.updated)
            .put("p_deleted", false).put("p_base_rev", p.syncRev)) as? JSONObject ?: throw SyncErr(-1, "동기화 서버 응답을 읽지 못했어요")
        if (r.bool("ok")) {
            val rev = r.long("rev")
            val latest = s.syncFind(id) ?: return
            val same = latest === p || sigOf(latest) == sig   // 보내는 사이에 또 고쳤으면 다음에 한 번 더
            s.syncUpdate(id) { q -> if (same && (q === latest)) q.copy(syncRev = rev, syncDirty = false, syncSig = sig) else q.copy(syncRev = rev) }
            return
        }
        if (!r.bool("conflict")) throw SyncErr(-1, "동기화 서버 응답을 읽지 못했어요")
        // 그사이 다른 기기가 먼저 고침 → 서버 것이 이기고, 이 기기 것은 '(이 기기 사본)' 새 글로 (아무것도 사라지지 않게)
        val latest = s.syncFind(id) ?: p   // 보내는 사이 고친 것까지 사본에 담는다
        val row = JSONObject().put("id", id).put("data", r.opt("data") ?: JSONObject.NULL).put("rev", r.opt("rev") ?: 0).put("deleted", r.bool("deleted"))
        val c = JSONObject(js("syncConflict", Json.postToJson(latest), row, Rules.uid()))
        val copy = c.obj("copy")?.let { Json.postFromJson(it) }?.copy(job = null, trashed = null)
        val keep = c.obj("keep")?.let { Json.postFromJson(it) }?.let { it.copy(syncSig = sigOf(it)) }
        if (s.syncFind(id) !== latest) { again = true; return }   // 또 고쳤으면 다음 차례에 다시
        if (copy != null) { s.syncPut(copy, front = true); again = true }
        if (keep != null) s.syncPut(keep) else s.syncDel(id)
        if (copy != null) s.toast("다른 기기에서 먼저 고친 글이 있어서, 이 기기에서 고친 내용은 \"(이 기기 사본)\" 새 글로 남겼어요. 필요 없는 쪽을 지워 주세요", 9000)
    }

    // ---------- 사진 (보관함 media, 비공개: <계정 id>/<사진 id>.jpg 와 _t.jpg) ----------
    private fun mediaPath(name: String): String = "/storage/v1/object/media/${auth?.uid ?: throw SyncErr(-1, "로그인해 주세요")}/$name"

    private suspend fun upFile(name: String, bytes: ByteArray, uid: String, type: String = "image/jpeg") {
        same(uid)
        val r = raw(mediaPath(name), "POST", bytes, type, mapOf("x-upsert" to "true"))
        if (r.ok) return
        val j = r.json() as? JSONObject
        val full = r.code == 403 && Regex("row-level security|Unauthorized", RegexOption.IGNORE_CASE).containsMatchIn(j?.toString() ?: "")
        throw SyncErr(r.code, if (full) "내 사진·영상 보관함(300MB)이 가득 찼어요. 오래된 글을 지우면 비워져요" else "사진을 올리지 못했어요 (${r.code})")
    }

    /** 없으면 null (없는 파일은 400 안에 404 가 온다) */
    private suspend fun getFile(name: String): ByteArray? {
        val r = raw(mediaPath(name).replace("/object/media/", "/object/authenticated/media/"))
        if (r.ok) return r.bytes
        if (r.code == 400 || r.code == 404) return null
        throw SyncErr(r.code, "사진을 받지 못했어요 (${r.code})")
    }

    private fun setMedia(postId: String, mid: String, f: (Media) -> Media) {
        s.syncUpdate(postId) { p -> p.copy(media = p.media.map { if (it.id == mid) f(it) else it }) }
    }

    private suspend fun upMedia(id: String, uid: String) {
        val p = s.syncFind(id) ?: return
        for (m in p.media) {
            if (!ID.matches(m.id)) continue
            if (m.kind == "사진" && m.file.isNotEmpty() && !m.remote && !m.noUp) {
                val b = try { Images.jpeg(s.app, m, PHOTO_SIDE, PHOTO_Q) } catch (e: Exception) { null }   // 못 읽는 사진은 이 기기에만
                if (b == null) setMedia(id, m.id) { it.copy(noUp = true) }
                else { upFile("${m.id}.jpg", b, uid); setMedia(id, m.id) { it.copy(remote = true) } }
            }
            val t = m.thumb
            if (t != null && !m.th) {
                val bytes = withContext(Dispatchers.IO) { s.repo.file(t).takeIf { it.isFile }?.readBytes() } ?: continue
                upFile("${m.id}_t.jpg", bytes, uid)
                setMedia(id, m.id) { it.copy(th = true) }
            }
        }
    }

    private suspend fun write(rel: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        val f = s.repo.file(rel)
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".part")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(f)) { f.writeBytes(bytes); tmp.delete() }
    }

    /** 글을 열 때만: 이 기기에 없는 사진을 받아 둔다 (목록에서는 안 받아 전송량 절약, 웹 fetchMedia) */
    fun fetchMedia(id: String) {
        if (!canSync || id in fetching) return
        val p = s.syncFind(id) ?: return
        // 영상 사본(vr)도: 이 기기에 파일이 없거나, 받은 사본(cp)인데 원래 기기가 구간을 바꿔 다시 올렸으면(cpo != vo) 새로 받음
        val need = p.media.filter { !it.gone && ID.matches(it.id) && (it.file.isEmpty() && (it.remote || it.vr || (it.th && it.thumb == null)) || newCopy(it)) }
        if (need.isEmpty()) return
        fetching = fetching + id
        scope.launch {
            try {
                for (m in need) {
                    if (m.kind == "영상" && (m.file.isEmpty() || newCopy(m)) && m.vr) {   // 영상 720p 사본 (원본과 다른 이름으로)
                        val b = getFile("${m.id}.mp4")
                        if (b != null) {
                            val rel = "media/${m.id}_cp.mp4"
                            write(rel, b)
                            setMedia(id, m.id) { it.copy(file = rel, cp = true, cpo = m.vo ?: 0.0) }
                        } else setMedia(id, m.id) { it.copy(gone = true) }   // 30일 지나 지워졌다
                    } else if (m.remote) {
                        val b = getFile("${m.id}.jpg")
                        if (b != null) {
                            val rel = "media/${m.id}.jpg"
                            write(rel, b)
                            var th = m.thumb
                            if (th == null) th = runCatching {
                                val t = "thumbs/${m.id}.jpg"
                                write(t, Images.jpeg(s.app, m.copy(file = rel, kind = "사진"), 360, 72))
                                t
                            }.getOrNull()
                            setMedia(id, m.id) { it.copy(file = rel, thumb = th ?: it.thumb) }
                            continue
                        }
                        setMedia(id, m.id) { it.copy(gone = true) }   // 봇이 30일 뒤 지웠다 → 썸네일만 보여 준다
                    }
                    if (m.th && m.thumb == null) {
                        val b = getFile("${m.id}_t.jpg") ?: continue
                        val t = "thumbs/${m.id}.jpg"
                        write(t, b)
                        setMedia(id, m.id) { it.copy(thumb = t) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
            } finally {
                fetching = fetching - id
            }
        }
    }

    private fun newCopy(m: Media) = m.cp && m.vr && (m.cpo ?: 0.0) != (m.vo ?: 0.0)

    // ---------- 영상 사본 (영상공유설계안_V01): 다른 기기에서도 릴스를 만들 수 있게 720p·60초 사본을 <계정>/<영상id>.mp4 에 ----------
    private var vidJob: Job? = null
    private val vidFails = HashMap<String, Int>()   // 줄이기 실패 횟수 (앱을 다시 켜면 처음부터)

    /** 초안 준비·릴스 만들기가 먼저: 뒤에서 줄이던 사본은 멈춘다. 사본 표시(vr)가 안 켜졌으니 다음 맞추기 때 처음부터 다시 */
    fun pauseVid() { vidJob?.cancel() }

    /** 이 기기 원본 영상 중 사본이 없거나 구간이 바뀐 것을 하나씩 줄여 올린다 (동시에 하나만). 다 올리면 vr 을 켜 글을 다시 보낸다 (웹 vidRun) */
    private fun vidRun() {
        if (vidJob?.isActive == true || !canSync) return
        val uid = auth?.uid ?: return
        vidJob = scope.launch { try { vidAll(uid) } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.w("Sync", "영상 사본 건너뜀: ${e.javaClass.simpleName}") } }   // 메모리 부족(Error)도 앱을 끄지 않게
    }

    private suspend fun vidAll(uid: String) {
        // 4.8: 예전엔 한 번 실패(화면 뒤로 가서 디코더를 뺏기는 등)로 '못 보냄'이 굳어 다시 올리지 않았다 → 새 버전에서 한 번 풀어 다시 시도
        if (prefs.getInt("noUpVReset", 0) != BuildConfig.VERSION_CODE) {
            for (p in s.syncAll()) for (m in p.media) if (m.noUpV) setMedia(p.id, m.id) { it.copy(noUpV = false) }
            prefs.edit().putInt("noUpVReset", BuildConfig.VERSION_CODE).apply()
        }
        for (p0 in s.syncAll()) {
            if (Rules.isEmpty(p0) || p0.syncRev <= 0L) continue   // 글이 먼저 계정에 있어야 (봇이 글에 없는 파일은 하루 뒤 지움)
            for (m0 in p0.media) {
                if (m0.kind != "영상" || m0.file.isEmpty() || m0.cp || m0.noUpV || !ID.matches(m0.id)) continue
                while (s.busyMedia) delay(2000)   // 초안 준비·릴스 만들기와 겹치면 디코더·메모리가 모자라 튕길 수 있어 기다린다 (2026-12-20)
                same(uid)
                val p = s.syncFind(p0.id) ?: break
                val m = p.media.find { it.id == m0.id } ?: continue
                val src = s.repo.file(m.file).takeIf { it.isFile } ?: continue
                val dur = if (m.vr) 0.0 else withContext(Dispatchers.IO) { Shrink.duration(src.path) }
                val want = if ((if (m.vr) m.vdur ?: 0.0 else dur) > Rules.VID_MAX) Rules.vidFrom(p, m) else 0.0
                if (m.vr && (m.vo ?: 0.0) == want) continue
                val out = File(s.app.cacheDir, "vid_copy.mp4")
                try {
                    try { Clip.heavy.withLock { Shrink.make(src.path, want, out) } } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                        val n = (vidFails[m.id] ?: 0) + 1
                        vidFails[m.id] = n
                        Log.w("Sync", "영상 줄이기 실패 ${n}번째: ${e.javaClass.simpleName}")
                        if (n >= 3) {   // 세 번 실패해야 '못 보냄'으로 (한 번은 잠깐 메모리·디코더가 모자란 것일 수 있음)
                            Crash.note(s.app, e, "영상 사본 줄이기 실패 (앱은 계속, 다음에 켤 때 기록 창)")   // 실기에서만 나는 실패라 이유를 [기록 복사]로 받는다
                            setMedia(p.id, m.id) { it.copy(noUpV = true) }
                            s.toast("이 영상은 줄이지 못해 다른 기기로 보내지 못했어요. 이 폰에서는 그대로 쓸 수 있어요", 7000)
                        }
                        continue
                    }
                    upFile("${m.id}.mp4", withContext(Dispatchers.IO) { out.readBytes() }, uid, "video/mp4")
                } catch (e: SyncErr) {
                    if (e.status == 403) {
                        setMedia(p.id, m.id) { it.copy(noUpV = true) }
                        s.toast("내 계정 보관함(300MB)이 차서 영상 사본을 올리지 못했어요. 오래된 글을 지우면 비워져요", 7000)
                    }
                    continue   // 잠깐 끊김 등은 다음 맞추기 때 다시
                } finally { out.delete() }
                same(uid)
                s.syncUpdate(p.id) { q ->
                    q.copy(syncDirty = true, media = q.media.map { if (it.id != m.id) it else it.copy(vr = true, vdur = if (dur > 0) dur else it.vdur, vo = want.takeIf { w -> w > 0 }) })
                }
                soon()
            }
        }
    }

    /** 기기 파일이 없는 사진·영상 자리의 문구 (웹 goneMsg) */
    fun goneMsg(postId: String, m: Media): String = when {
        m.kind == "영상" -> if (m.vr && !m.gone && canSync) "영상을 받는 중…" else "영상은 처음 넣은 기기에 있어요"
        m.remote && !m.gone && canSync -> "사진을 받는 중…"
        else -> "사진은 처음 넣은 기기에 있어요"
    }
}
