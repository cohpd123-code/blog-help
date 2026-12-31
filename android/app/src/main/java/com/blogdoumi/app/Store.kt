package com.blogdoumi.app

import kotlinx.coroutines.sync.withLock
import com.blogdoumi.app.media.Clip
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.provider.CalendarContract
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.content.FileProvider
import com.blogdoumi.app.data.Json
import com.blogdoumi.app.data.NotBackup
import com.blogdoumi.app.data.Repo
import com.blogdoumi.app.data.arr
import com.blogdoumi.app.data.bool
import com.blogdoumi.app.data.int
import com.blogdoumi.app.data.numOrNull
import com.blogdoumi.app.data.obj
import com.blogdoumi.app.data.str
import com.blogdoumi.app.data.strOrNull
import com.blogdoumi.app.media.Gallery
import com.blogdoumi.app.media.Images
import com.blogdoumi.app.media.Photo
import com.blogdoumi.app.media.Reel
import com.blogdoumi.app.media.ReelError
import com.blogdoumi.app.media.Sound
import com.blogdoumi.app.model.Draft
import com.blogdoumi.app.model.IgJob
import com.blogdoumi.app.model.K
import com.blogdoumi.app.model.Media
import com.blogdoumi.app.model.Piece
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.model.Rules
import com.blogdoumi.app.model.RulesJs
import com.blogdoumi.app.model.Stats
import com.blogdoumi.app.net.Api
import com.blogdoumi.app.net.ApiError
import com.blogdoumi.app.net.UpdateInfo
import com.blogdoumi.app.net.Updater
import com.blogdoumi.app.net.fromPlay
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.plus
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.concurrent.Executors
import com.blogdoumi.app.model.Job as WorkJob
import kotlinx.coroutines.Job as CoJob

/** 화면 아래 안내(스낵바). seq 는 같은 문구가 다시 와도 새 토스트로 알아보게. action = 글자 버튼(예: 되돌리기) */
data class Toast(val text: String, val ms: Long, val seq: Long, val action: String? = null, val onAction: (() -> Unit)? = null)

/** 예/아니오 확인창 (지우기·표시 문구 없이 복사·다시 쓰기). title 이 있으면 굵은 제목 줄, no = 그만두는 버튼 글자 */
data class Confirm(
    val text: String, val yes: String, val danger: Boolean, val title: String? = null, val no: String = "취소",
    /** 그만두기(취소·바깥 누르기·뒤로). 동기화 첫 로그인 확인의 [취소] = 로그아웃 */
    val onNo: (() -> Unit)? = null,
    val onYes: () -> Unit,
)

// 앱 상태와 모든 동작 (설계 6.4, 웹 index.html 의 동작을 이름 그대로).
// 상태는 mutableStateOf, 바꾸는 건 메인 스레드에서 copy 로만. 무거운 일은 withContext 로 넘긴다.
// 글 대상 동작은 모두 지금 열린 글(cur)에. 작업 중에 막히는 동작은 함수 첫 줄 blocked() 가 토스트를 띄운다.
class Store(val app: Application) {
    val repo: Repo = Repo(app)
    val api: Api = Api(repo.prefs)
    private val prefs get() = repo.prefs

    // 앱이 사는 동안 (폴링·사진 줄이기·영상이 끊기지 않게). 뒤에서 도는 작업이 실패해도 앱을 끄지 않고 기록만 (2026-12-20 초안 튕김)
    internal val scope = MainScope() + CoroutineExceptionHandler { _, e ->
        android.util.Log.e("Store", "뒤 작업 실패", e)
        Crash.note(app, e, "뒤 작업 실패(앱은 계속)")
        android.os.Handler(android.os.Looper.getMainLooper()).post {   // 상태는 메인 스레드에서
            preparing = emptyMap()
            toast("문제가 생겨 하던 일을 멈췄어요. 다시 눌러 주세요", 6000)
        }
    }
    private val disk = Executors.newSingleThreadExecutor().asCoroutineDispatcher()   // 파일 쓰기·지우기를 부른 순서대로
    internal val loaded = CompletableDeferred<Unit>()                                  // 기기 글을 다 읽었나

    // ---------- 상태 ----------
    var posts: List<Post> by mutableStateOf(emptyList())
    var bin: List<Post> by mutableStateOf(emptyList())            // 휴지통 (웹 trash). posts 에는 없다
    var picking: Boolean by mutableStateOf(false)                 // 목록에서 골라 지우기 중
    var picked: Set<String> by mutableStateOf(emptySet())
    // 목록 나눠 보기 (웹 lTab·lChan·lArea·lMonths). 앱을 새로 켜면 진행 중 + 전체
    var listDone: Boolean by mutableStateOf(false)
        private set
    private var chanSet: String by mutableStateOf("")
    private var areaSet: String by mutableStateOf("")
    var listMonths: Map<String, Boolean> by mutableStateOf(emptyMap())   // 'YYYY-MM' → 펼침 (직접 누른 달만)
    /** 고른 채널·분야. 그 글이 모두 없어지면 저절로 전체 */
    val listChan: String get() = chanSet.takeIf { c -> posts.any { Rules.inChan(it, c) } } ?: ""
    val listArea: String get() = areaSet.takeIf { a -> listChan.let { c -> posts.any { Rules.inChan(it, c) && Rules.listArea(it) == a } } } ?: ""
    fun shownPosts(): List<Post> = Rules.listOfTab(posts, listDone, listChan, listArea, LocalDate.now())
    var curId: String? by mutableStateOf(null)
    val cur: Post? get() = curId?.let { id -> posts.find { it.id == id } }
    var tab: String by mutableStateOf("info")
    var sel: Int? by mutableStateOf(null)
    var mSel: Int? by mutableStateOf(null)
    var shipOpen: Boolean by mutableStateOf(false)
    var needLogin: Boolean by mutableStateOf(false)
    var loginError: String by mutableStateOf("")
    var toast: Toast? by mutableStateOf(null)
    var confirm: Confirm? by mutableStateOf(null)
    var askText: TextFieldValue by mutableStateOf(TextFieldValue(""))
    var askFocus: Int by mutableIntStateOf(0)
    private val importing = mutableSetOf<String>()   // 사진을 넣는 중인 글. 빈 글이어도 떠날 때 지우지 않는다
    var preparing: Map<String, String> by mutableStateOf(emptyMap())   // 글 id → Dock 에 보일 문구 (서버에 보내는 동안도 포함)
    var reelProgress: Float? by mutableStateOf(null)
    var playKey: Int by mutableIntStateOf(0)
    var feelFocus: Int by mutableIntStateOf(0)
    /** 바뀌면 정보 탭이 인터뷰 질문으로 스크롤 (짧다는 경고의 [질문에 답하러 가기]) */
    var qaFocus: Int by mutableIntStateOf(0)
    var coachDone: Set<String> by mutableStateOf(readCoachDone())
    init { com.blogdoumi.app.ui.darkMode = prefs.getBoolean("dark", false) }
    fun setDark(on: Boolean) {
        com.blogdoumi.app.ui.darkMode = on
        prefs.edit().putBoolean("dark", on).apply()
    }

    var coachOff: Boolean by mutableStateOf(prefs.getString("coach", null) == "off")
    var server: String by mutableStateOf(api.base)
    var lastBackup: Long? by mutableStateOf(prefs.getString("lastBackup", null)?.toLongOrNull())
    /** 주 1회 자동 백업 (S-02, 기본 켬) · 마지막 자동 백업 시각 */
    var autoBackupOn: Boolean by mutableStateOf(prefs.getBoolean("autoBackup", true))
    var lastAutoBackup: Long? by mutableStateOf(prefs.getString("lastAutoBackup", null)?.toLongOrNull())
    /** 자동 백업이 마지막으로 실패한 시각 (성공하면 지움). 목록 백업 카드에 빨간 줄로 (평가보고서 V02 2단계: 실패가 안 보였음) */
    var autoBackupFail: Long? by mutableStateOf(prefs.getString("autoBackupFail", null)?.toLongOrNull())
    private var autoBackupBusy = false
    var serverDown: Boolean by mutableStateOf(false)
    /** [다시 연결]·자동 재확인 중 (목록 빨간 카드 버튼이 '연결하는 중…') */
    var connecting: Boolean by mutableStateOf(false)
    /** 옮기기 창 단계 카드 안에 남기는 실패 글 (photos·reel·cover·ig). 다른 글을 열거나 다시 성공하면 지움 (P1-8) */
    var shipErr: Map<String, String> by mutableStateOf(emptyMap())
    /** 바뀌면 정보 탭이 '올릴 곳·글 종류·세부 칸'으로 스크롤 ([고치기] = 웹 openSet) */
    var setFocus: Int by mutableIntStateOf(0)
    /** 옮기기 창이 '한 조각씩 붙이기' 화면인가 (웹 shipPieces) */
    var pieceOpen: Boolean by mutableStateOf(false)
    /** 분할 화면 안내를 보여 줄까 (처음 한 번, 분할 화면이 아닐 때) */
    var splitHint: Boolean by mutableStateOf(false)
    /** 앱이 분할 화면(멀티 윈도)인가 · 액티비티에서 다른 앱 열기 (옆 칸 열기는 액티비티에서 해야 해서 MainActivity 가 채움) */
    var inSplit: () -> Boolean = { false }
    var launch: (Intent) -> Unit = { app.startActivity(it) }
    /** 앱이 화면 앞에 있나 (MainActivity onStart/onStop). 아니면 초안 완료를 폰 알림으로 */
    var foreground: Boolean by mutableStateOf(false)
    var naverFill: Boolean by mutableStateOf(false)   // /api/me naver: 주소 칸이 비면 서버가 네이버에서 찾아 넣음   // 서버 연결 실패 → 목록 맨 위 안내 줄
    /** 바뀌면 Root 가 진동 (초안·고치기 끝) */
    var hapticKey: Int by mutableIntStateOf(0)

    private var styleAll: Map<String, Map<String, String>> by mutableStateOf(readStyles())

    // MainActivity 가 연결
    var onPick: () -> Unit = {}
    var onOpenBackup: () -> Unit = {}
    val voice = VoiceDesk(this, app)                   // 릴스 음성 (고르기·만들기·녹음)
    var onAskMic: (then: () -> Unit) -> Unit = {}
    /** 음성 칸 바꾸기 (VoiceDesk 만 부름). soon = 타자 중 */
    internal fun voiceEdit(id: String, soon: Boolean = false, f: (Post) -> Post): Post? = edit(id, write = !soon, f).also { if (soon) saveSoon(id) }
    var onAskStorage: (then: () -> Unit) -> Unit = {}   // 허용되면 then 을 이어서 실행
    var onAskNotify: () -> Unit = {}                      // 안드로이드 13+ 알림 권한 묻기 (처음 [초안 만들기] 때 한 번)

    private var booted = false
    private var toastSeq = 0L
    private var toastJob: CoJob? = null
    private val saveJobs = HashMap<String, CoJob>()     // 글마다 0.4초 뒤 저장
    private val polling = HashSet<String>()             // 글마다 폴링 하나
    private val igWatching = HashSet<String>()          // 글마다 인스타 올리기 확인 하나
    private class Req(val path: String, val body: JSONObject) { var tried = false }
    private val reqs = ReqBox()                          // 404 때 한 번 다시 보낼 마지막 요청 (메모리 + 파일)

    /** 마지막 요청을 파일(filesDir/reqs/<id>.json)에도 둔다: 앱을 껐다 켠 뒤 서버가 배포·재시작으로 작업을 잃어도(404)
     *  같은 요청을 한 번 다시 보낸다 (평가보고서 V02 2단계. 사진 base64 가 들어 있어 디스크 일은 disk 에서) */
    private inner class ReqBox {
        private val mem = HashMap<String, Req>()
        private val dir get() = File(app.filesDir, "reqs")
        private fun f(id: String) = File(dir, id.filter { it.isLetterOrDigit() || it == '-' || it == '_' } + ".json")
        operator fun get(id: String): Req? = mem[id]
        operator fun set(id: String, r: Req) { mem[id] = r; write(id, r) }
        fun write(id: String, r: Req) {
            val t = JSONObject().put("path", r.path).put("body", r.body).put("tried", r.tried).toString()
            scope.launch(disk) { runCatching { dir.mkdirs(); f(id).writeText(t) } }
        }
        /** 메모리에 없으면(앱을 다시 켬) 파일에서 */
        suspend fun load(id: String): Req? = mem[id] ?: withContext(disk) {
            runCatching { JSONObject(f(id).readText()).let { o -> Req(o.getString("path"), o.getJSONObject("body")).also { it.tried = o.optBoolean("tried") } } }.getOrNull()
        }?.also { mem[id] = it }
        fun remove(id: String) { mem.remove(id); scope.launch(disk) { f(id).delete() } }
        fun clear() { mem.clear(); scope.launch(disk) { dir.deleteRecursively() } }
    }

    fun styleOf(p: Post): List<String> = Rules.styleOf(styleAll, p)
    fun busy(): Boolean = cur?.job != null

    // ---------- 글 바꾸기·저장 ----------
    private fun now() = System.currentTimeMillis()
    val TRASH_MS = 2 * 86_400_000L
    internal fun get(id: String): Post? = posts.find { it.id == id }

    /** posts 안의 같은 id 글을 바꾼다. write 면 updated = 지금 + 파일 쓰기. 지워진 글이면 null */
    private fun commit(p: Post, write: Boolean): Post? {
        val i = posts.indexOfFirst { it.id == p.id }
        if (i < 0) return null
        // 동기화 칸(판 번호·안 보낸 수정)은 늘 지금 저장된 값 그대로 (오래 걸린 작업이 예전 글로 덮어써도 되돌아가지 않게. 바꾸는 건 Sync 만)
        val old = posts[i]
        val p0 = reblur(p)
        val p1 = if (p0.syncRev == old.syncRev && p0.syncDirty == old.syncDirty && p0.syncSig == old.syncSig) p0
            else p0.copy(syncRev = old.syncRev, syncDirty = old.syncDirty, syncSig = old.syncSig)
        val q = if (write) p1.copy(updated = now()) else p1
        posts = posts.toMutableList().also { it[i] = q }
        if (write) {
            syncDue()
            sync.mark(q)   // 기기 간 동기화: 내용이 바뀌었으면 3초 뒤 내 계정으로 보낸다 (웹 syncMark)
            saveJobs.remove(q.id)?.cancel()
            scope.launch(disk) {
                try { repo.save(q) } catch (e: Exception) {
                    withContext(Dispatchers.Main) { toast("기기 저장 공간이 부족해요. 끝난 글을 지워 주세요", 5000) }
                }
            }
        }
        return q
    }

    private fun save(p: Post): Post? = commit(p, true)
    private fun put(p: Post): Post? = commit(p, false)
    private inline fun edit(id: String, write: Boolean = true, f: (Post) -> Post): Post? = get(id)?.let { commit(f(it), write) }

    /** 타자 칠 때: 0.4초 뒤 저장, 새 입력이 오면 다시 */
    private fun saveSoon(id: String) {
        saveJobs.remove(id)?.cancel()
        saveJobs[id] = scope.launch {
            delay(400)
            saveJobs.remove(id)
            get(id)?.let { save(it) }
        }
    }

    /** 글을 목록·기기에서 지우고 그 글만 쓰던 사진 파일도 지운다 (다른 글이 쓰는 사진은 Repo 가 남김) */
    private fun removePost(id: String) {
        val p = get(id) ?: return
        saveJobs.remove(id)?.cancel()
        reqs.remove(id)
        preparing = preparing - id
        posts = posts.filter { it.id != id }
        syncDue()
        sync.drop(p)   // 서버에 있던 글이면 다른 기기에도 지우라고 알린다 (웹 syncDrop)
        val all = posts
        scope.launch(disk) {
            runCatching { repo.deletePost(id) }
            if (p.media.isNotEmpty()) runCatching { repo.deleteMediaFiles(p.media, all) }
        }
    }

    // ---------- 마감 알림·위젯 다시 맞추기 ----------
    private var dueKey: String? = null
    /** 마감일·발행·이름이 바뀐 글이 있을 때만 알람을 다시 예약하고 위젯을 다시 그린다 */
    private fun syncDue() {
        val k = posts.filter { it.url.isEmpty() && it.i("마감일").isNotEmpty() }
            .joinToString("|") { it.id + "/" + it.i("마감일") + "/" + Rules.titleOf(it) } + "#" + LocalDate.now()
        if (k == dueKey) return
        dueKey = k
        val all = posts
        runCatching { Notify.schedule(app, all) }
        runCatching { DueWidget.render(app, all) }
    }

    /** 웹 newPost(): 가장 최근 글의 채널·유형·분야·플랫폼을 이어받아 맨 앞에 넣고 바로 저장 */
    private fun createPost(): Post {
        val last = posts.firstOrNull()
        val t = now()
        val info = linkedMapOf(
            // 늘 '둘 다'로 만들던 사람은 채널을 골라 봐도 그대로 (한쪽이 조용히 빠지지 않게)
            "채널" to (prefs.getString("lastChannel", null)?.ifEmpty { null } ?: last?.i("채널")?.ifEmpty { null } ?: "블로그").let { if (it == "둘다") it else listChan.ifEmpty { it } },
            "유형" to (last?.i("유형")?.ifEmpty { null } ?: "체험단"),
            "분야" to (listArea.ifEmpty { null }?.let { if (it == "기타") "" else it } ?: last?.i("분야") ?: ""),   // 고른 분야로 시작 (새 글이 숨지 않게)
            "플랫폼" to (last?.i("플랫폼") ?: ""),
        )
        val p = Post(id = Rules.uid(), created = t, updated = t, info = info)
        posts = listOf(p) + posts
        return save(p) ?: p
    }

    // ---------- 작업 중 막기 · 오류 ----------
    /** 작업 중(또는 사진 줄이는 중)이면 BUSY_OK 밖의 동작을 막고 토스트 */
    private fun blocked(act: String): Boolean {
        val p = cur ?: return false
        if (act in K.BUSY_OK || (p.job == null && p.id !in preparing)) return false
        toast("지금 작업이 끝난 뒤 눌러 주세요")
        return true
    }

    /** 오류 문구. 401(로그인) 이면 로그인 화면을 띄운다 */
    private fun errText(e: Throwable): String {
        if (e is ApiError) {
            if (e.status == 401) { needLogin = true; sync.on401(e.body) }
            return e.message
        }
        return "인터넷이 끊겼어요. 연결을 확인하고 다시 눌러 주세요."
    }

    private fun JSONArray?.strs(): List<String> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { if (isNull(it)) null else opt(it) as? String }

    internal fun infoBody(p: Post): JSONObject = Json.infoFor(p, styleOf(p), myStyle, myInsta)

    // ---------- 토스트 ----------
    fun toast(msg: String, ms: Long = 2600, action: String? = null, onAction: (() -> Unit)? = null) {
        val t = Toast(msg, ms, ++toastSeq, action, onAction)
        toast = t
        toastJob?.cancel()
        toastJob = scope.launch {
            delay(ms)
            if (toast === t) toast = null
        }
    }

    // ---------- 목록·글 이동 ----------
    fun newPost() {
        wake()
        markGo("new")
        val p = createPost()
        open(p.id)   // 갤러리는 바로 열지 않음: 글 화면의 [사진·영상 고르기]로 (웹 3.5)
    }

    fun open(id: String?) {
        val c = cur
        if (c != null && c.id != id && Rules.isEmpty(c) && c.job == null && c.id !in importing) removePost(c.id)   // 빈 글은 떠날 때 자동 삭제
        val p = id?.let { get(it) }
        if (curId != p?.id) {
            voice.leave()
            igClose()   // 앞 글의 '올리기 전에 확인' 창이 이 글 위에 남지 않게 (평가 V04 P0-1)
            askText = TextFieldValue("")
            shipErr = emptyMap()
        }
        curId = p?.id
        if (p == null && perfBack == null) c?.let { x -> get(x.id)?.let { follow(it) } }
        if (p == null) perfBack?.let { monthOpen = it; perfBack = null }   // 성과 보기에서 연 글을 닫으면 성과 보기로 돌아감
        sel = null
        mSel = null
        shipOpen = false
        pieceOpen = false
        tab = if (p?.draft != null) "draft" else "info"
        p?.let { sync.fetchMedia(it.id) }   // 다른 기기에서 넣은 사진은 글을 열 때 받는다 (웹 fetchMedia)
        if (p?.draft != null && p.dirty) scope.launch {
            recheck(p.id)
            get(p.id)?.let { save(it) }
        }
    }

    fun back() = open(null)

    /** 지금 열린 글을 휴지통으로 (웹 delete) */
    fun delete() { cur?.let { toBin(listOf(it.id)) } }

    // ---------- 골라 지우기 · 휴지통 (웹 picking·trash, 2일 뒤 자동 삭제) ----------
    fun pickMode(on: Boolean) { picking = on; picked = emptySet() }
    fun pickOne(id: String) { picked = if (id in picked) picked - id else picked + id }
    fun pickAll() { picked = shownPosts().map { it.id }.toSet() }   // 지금 보이는 글만
    /** 탭·채널·분야 바꾸기. 고르는 중이면 고른 것을 비운다 (안 보이는 글이 지워지지 않게) */
    fun showList(done: Boolean = listDone, chan: String = listChan, area: String = listArea) {
        if (done == listDone && chan == listChan && area == listArea) return
        listDone = done; chanSet = chan; areaSet = area
        if (picked.isNotEmpty()) { picked = emptySet(); toast("보이는 글이 바뀌어서 고른 것을 비웠어요", 4000) }
    }
    /** 방금 보던 글이 목록에 보이게: 발행했거나 채널·분야를 바꿨으면 그 탭으로, 안 맞는 고르기는 전체로 (웹 followCur) */
    private fun follow(p: Post) {
        listDone = p.url.isNotEmpty()
        if (!Rules.inChan(p, listChan)) chanSet = ""
        if (listArea.isNotEmpty() && listArea != Rules.listArea(p)) areaSet = ""
    }
    fun pickTrash() {
        val list = shownPosts().filter { it.id in picked }.ifEmpty { return }
        val ids = list.map { it.id }
        val pub = list.count { it.url.isNotEmpty() }
        val go = { toBin(ids); pickMode(false) }
        // 많이 고르거나 발행한 글·작업 중인 글이 들어 있으면 한 번 묻는다 (웹 pickTrash)
        val why = listOfNotNull(
            "초안을 만드는 중인 글이 있어요.".takeIf { list.any { it.job != null } },
            "발행한 글 ${pub}개가 들어 있어요. 네이버·인스타에 올린 글은 그대로 있어요.".takeIf { pub > 0 },
            "블로그와 인스타를 함께 만들 글은 양쪽에서 사라져요.".takeIf { listChan.isNotEmpty() && list.any { Rules.inChan(it, "블로그") && Rules.inChan(it, "인스타") } },
        )
        if (why.isNotEmpty() || list.size >= 10)
            confirm = Confirm((why + "글 ${list.size}개를 휴지통으로 옮길까요? 2일 뒤 지워져요.").joinToString("\n"), "옮기기", true) { confirm = null; go() }
        else go()
    }

    private fun toBin(ids: List<String>) {
        val t = now()
        val list = posts.filter { it.id in ids }.map { it.copy(trashed = t, job = null) }.ifEmpty { return }
        if (curId in ids) { voice.leave(); curId = null; sel = null; mSel = null; shipOpen = false }
        list.forEach { saveJobs.remove(it.id)?.cancel(); reqs.remove(it.id); saveNow(it); sync.mark(it) }   // 휴지통도 다른 기기에 (trashed)
        preparing = preparing - ids.toSet()
        posts = posts.filter { it.id !in ids }
        bin = bin + list
        syncDue()
        toast("${list.size}개를 휴지통으로 옮겼어요 · 2일 뒤 자동으로 지워져요", 6000, "되돌리기") { list.forEach { untrash(it.id, quiet = true) } }
    }

    fun untrash(id: String, quiet: Boolean = false) {
        val q = bin.find { it.id == id } ?: return
        val r = q.copy(trashed = null)
        bin = bin.filter { it.id != id }
        posts = (posts + r).sortedByDescending { it.created }
        saveNow(r)
        sync.mark(r)
        syncDue()
        if (!quiet) toast("되살렸어요")
    }

    /** ids = null 이면 휴지통 비우기 */
    fun purge(ids: List<String>?) {
        val list = if (ids == null) bin else bin.filter { it.id in ids }
        if (list.isEmpty()) return
        val text = if (list.size == 1 && ids != null) "'${Rules.titleOf(list[0])}' 글을 지금 지울까요? 되살릴 수 없어요." else "휴지통의 글 ${list.size}개를 모두 지울까요? 되살릴 수 없어요."
        confirm = Confirm(text, "지우기", true) { confirm = null; drop(list) }
    }

    /** 기기에서 글 파일과 그 글만 쓰던 사진을 지운다 (다른 글이 쓰는 사진은 Repo 가 남김) */
    private fun drop(list: List<Post>, keep: List<Post>? = null) {
        val ids = list.map { it.id }.toSet()
        bin = bin.filter { it.id !in ids }
        val all = keep ?: (posts + bin)
        list.forEach { sync.drop(it) }
        scope.launch(disk) {
            list.forEach { p ->
                runCatching { repo.deletePost(p.id) }
                if (p.media.isNotEmpty()) runCatching { repo.deleteMediaFiles(p.media, all) }
            }
        }
    }

    private fun saveNow(p: Post) = scope.launch(disk) { runCatching { repo.save(p) } }


    @JvmName("setTabAction")
    fun setTab(t: String) {
        val p = cur ?: return
        if (t == "draft" && p.draft == null) return
        tab = t
        sel = null
        if (t == "draft" && p.dirty) scope.launch {
            recheck(p.id)
            get(p.id)?.let { save(it) }
        }
    }

    // ---------- 사진 ----------
    private fun wake() {
        scope.launch { try { api.call("/api/me") } catch (e: Exception) { } }   // 잠든 서버를 미리 깨움 (결과 무시)
    }

    fun pick() {
        wake()
        markGo("drop")   // 따라하기 '사진·영상 고르기' 단계 끝
        Crash.step(app, "사진 고르기 창")
        onPick()
    }

    fun pickMore() {
        if (blocked("pickMore")) return
        wake()
        tab = "info"
        sel = null
        Crash.step(app, "사진 고르기 창")
        onPick()
    }

    fun msel(i: Int) {
        val m = mSel
        if (m != null && m != i) {   // 두 번째로 누른 자리로 옮기기
            mSel = null
            move(m, i)
        } else mSel = if (m == i) null else i
    }

    /** 사진 순서 바꾸기 (누르고 또 누르기 · 길게 눌러 끌기 · TalkBack 앞/뒤로 옮기기 공통) */
    fun move(from: Int, to: Int) {
        val p = cur ?: return
        if (from == to || from !in p.media.indices || to !in p.media.indices) return
        mSel = null
        val list = p.media.toMutableList()
        list.add(to, list.removeAt(from))
        save(p.copy(media = list, mediaChanged = p.mediaChanged || p.draft != null))
    }

    /** [얼굴 흐리게]: 고른 사진을 얼굴이 모자이크된 새 사진으로 바꿔 끼운다 (원본 파일은 남김). 같은 사진을 쓰는 다른 글(블로그·릴스 짝)도 함께 */
    fun blurFace() {
        if (blocked("blurFace")) return
        val p = cur ?: return
        val i = mSel ?: return
        val m = p.media.getOrNull(i)?.takeIf { it.kind == "사진" } ?: return
        if (m.file.isEmpty()) { toast("이 폰에 아직 없는 사진이에요. 사진이 보인 뒤 다시 눌러 주세요", 5000); return }   // 작은 미리보기로 원본을 덮지 않게
        mSel = null
        toast("얼굴을 찾는 중…", 20000)
        scope.launch {
            val nm = try { Photo.blurFaces(app, m) } catch (e: Throwable) { null }
            if (nm == null) { toast("얼굴을 찾지 못했어요", 4000); return@launch }
            val saved = get(p.id)?.savedPhotos == true
            toast(if (!swapPhoto(m.id, nm)) "그사이 사진이 바뀌었어요. 다시 눌러 주세요"
                else if (saved) "얼굴을 흐리게 했어요 · 올릴 사진을 다시 저장해 주세요 (갤러리에 저장해 둔 것은 흐리기 전 사진이에요)"
                else "얼굴을 흐리게 했어요 · 원본 사진은 폰 갤러리에 그대로 있어요", 6000)
        }
    }

    /** 흐리게 한 사진의 예전 번호 → 새 번호. 늦게 온 초안·다른 기기의 예전 글이 흐리기 전 사진을 되살리지 않게 기억한다 */
    private var blurred: Map<String, String>
        get() = prefs.getString("blurred", null)?.let { s -> JSONObject(s).let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }.orEmpty()
        set(v) = prefs.edit().putString("blurred", JSONObject(v).toString()).apply()
    private fun reblur(p: Post): Post = Rules.reblur(p, blurred) { id -> (posts + bin).firstNotNullOfOrNull { q -> q.media.find { it.id == id } } }

    /** 그 사진을 쓰는 모든 글(휴지통도)에서 새 사진으로 바꾼다. 그 사진이 없으면 false */
    internal fun swapPhoto(old: String, nm: Media): Boolean {
        val uses = (posts + bin).filter { p -> p.media.any { it.id == old } }
        if (uses.isEmpty()) return false
        blurred = blurred + (old to nm.id)
        for (p in uses) if (p.trashed == null) save(Rules.swapMedia(p, old, nm)) else syncUpdate(p.id) { Rules.swapMedia(it, old, nm) }?.let { sync.mark(it) }
        return true
    }

    /** 갤러리에 저장하는 사이 얼굴을 흐리게 했으면 '저장 끝'으로 하지 않고 알린다 (p = 저장을 시작할 때의 글) */
    private fun blurredSince(p: Post): Boolean = p.media.any { it.id in blurred }.also { if (it) toast("저장하는 동안 얼굴을 흐리게 해서, 저장된 것은 흐리기 전 모습이에요. 지우고 다시 저장해 주세요", 8000) }

    /** 4.10 까지는 흐린 사진이 예전 번호를 그대로 썼다(파일 이름에만 새 번호) → 켤 때 새 번호로 옮겨 다른 기기도 받게 */
    private fun oldBlurs() {
        for ((id, m) in (posts + bin).flatMap { it.media }.mapNotNull { m -> Regex("media/(.+)_blur\\.jpg").matchEntire(m.file)?.let { it.groupValues[1] to m } })
            if (id != m.id) swapPhoto(m.id, m.copy(id = id, remote = false, th = false, gone = false, noUp = false))
    }

    fun mdel() {
        if (blocked("mdel")) return
        val p = cur ?: return
        val i = mSel ?: return
        val gone = p.media.getOrNull(i) ?: return
        mSel = null
        save(p.copy(media = p.media.filterIndexed { k, _ -> k != i }, mediaChanged = p.mediaChanged || p.draft != null))
        val all = posts
        scope.launch(disk) { runCatching { repo.deleteMediaFiles(listOf(gone), all) } }
    }

    fun feel() {
        if (blocked("feel")) return
        feelFocus++
    }

    /** 고르기·공유받기 공통 (화면명세 16-1). newPost 면 새 글을 만들어 열고 넣는다 */
    fun addFiles(uris: List<Uri>, newPost: Boolean = false) {
        if (uris.isEmpty()) return
        val target = if (newPost) null else curId
        scope.launch {
            loaded.await()
            // 사진 고르기 창에 있는 동안 폰이 앱을 정리하면(4.6 기록: LOW_MEMORY·상태 400) 앱이 새로 켜지며 결과가 오는데,
            // 그때는 아직 보던 글이 다시 열리기 전이라 예전엔 고른 사진을 버렸다. 글을 다 읽은 뒤 다시 연 글(restoreScreen)에 넣는다
            val id = if (newPost) createPost().id.also { open(it) } else (target ?: curId ?: createPost().id.also { open(it) })
            Crash.step(app, "사진 넣기 ${uris.size}개")
            importing += id
          try {
            val n = uris.size
            val items = mutableListOf<Media>()
            var skipped = 0
            uris.forEachIndexed { k, u ->
                toast("사진 ${k + 1}/${n} 넣는 중…", 20000)
                val m = try { Images.importUri(app, u) } catch (e: Exception) { null }
                if (m == null) skipped++ else items += m
            }
            items.sortWith(compareBy<Media> { it.t }.thenBy { it.name })   // 이번에 넣은 것끼리만 촬영 순서 → 기존 뒤에
            val p = get(id)
            if (p == null) {   // 그사이 글이 지워졌으면 복사한 파일도 지운다
                val all = posts
                scope.launch(disk) { runCatching { repo.deleteMediaFiles(items, all) } }
                toast("글이 지워져 사진을 넣지 못했어요", 4000)
                return@launch
            }
            save(p.copy(media = p.media + items, mediaChanged = p.mediaChanged || (p.draft != null && items.isNotEmpty())))
            toast(if (skipped > 0) "${skipped}개는 읽지 못했어요" else "${items.size}개 넣었어요 · 촬영 순서로 정렬", 4000)
          } finally {
            importing -= id
          }
        }
    }

    // ---------- 정보 입력 ----------
    /** v 는 화면 글자. 저장은 jsTrim (설계 5.10) */
    fun setText(k: String, v: String) {
        val p = cur ?: return
        val nv = Rules.jsTrim(v)
        if ((p.info[k] ?: "") == nv) return
        put(p.copy(info = p.info + (k to nv), dirty = p.dirty || p.draft != null))
        saveSoon(p.id)
    }

    /** 인터뷰 질문 답 (웹 input data-q): 빈 답은 지운다 */
    fun setAnswer(q: String, v: String) {
        val p = cur ?: return
        val nv = Rules.jsTrim(v)
        val a = LinkedHashMap(p.answers.orEmpty())
        if (nv.isEmpty()) a.remove(q) else a[q] = nv
        if (a == p.answers.orEmpty() && p.answers != null) return
        put(p.copy(answers = a, dirty = p.dirty || p.draft != null))
        saveSoon(p.id)
    }

    /** 질문 칸으로: 탭을 바꾸면 정보 화면이 새로 그려져 그때의 qaFocus 를 '본 값'으로 잡으므로, 화면이 뜬 뒤에 올린다 (아니면 안 내려감) */
    fun goQa() { val far = tab != "info"; setTab("info"); if (far) scope.launch { delay(350); qaFocus++ } else qaFocus++ }

    /** '올릴 곳·글 종류·세부 칸' 접는 칸 열고 닫기 (기억, 웹 toggle → openFields) */
    fun setOpenFields(v: Boolean) {
        val p = cur ?: return
        if (p.openFields == v) return
        put(p.copy(openFields = v))
        saveSoon(p.id)
    }

    /** 가게·제품 칸의 [고치기]: 접는 칸을 펼치고 그리로 (웹 openSet) */
    fun openSet() {
        setOpenFields(true)
        setFocus++
    }

    fun setRadio(k: String, v: String) {
        val p = cur ?: return
        if (k == "채널") prefs.edit().putString("lastChannel", v).apply()   // 다음 새 글도 같은 곳으로
        save(p.copy(info = p.info + (k to v), dirty = p.dirty || p.draft != null))
    }

    fun toggleChip(c: String) {
        val p = cur ?: return
        put(p.copy(chips = if (c in p.chips) p.chips - c else p.chips + c))
        saveSoon(p.id)
    }

    // ---------- 서버 작업 (화면명세 4장, 서버명세 5장) ----------
    private suspend fun startJob(id: String, kind: String, path: String, body: JSONObject) {
        edit(id, write = false) { it.copy(error = "") } ?: return
        var job: WorkJob? = null
        var err = ""
        try {
            val r = api.call(path, body)
            job = WorkJob(r.str("job"), kind, now(), "", body.optJSONObject("info")?.optString("한줄평"))
            reqs[id] = Req(path, body)
        } catch (e: Exception) {
            err = errText(e)
        }
        val j = job
        edit(id) { if (j != null) it.copy(job = j) else it.copy(error = err) }
        poll(id)
    }

    private fun errorResult(msg: String): JSONObject = JSONObject().put("status", "error").put("error", msg)

    private fun pollAll() = posts.forEach { poll(it.id); igWatch(it.id) }   // 앱을 다시 켜도 인스타 올리기는 이어서 확인

    private fun poll(id: String) {
        if (get(id)?.job == null || !polling.add(id)) return
        scope.launch {
            try {
                while (true) {
                    delay(1500)
                    val job = get(id)?.job ?: break
                    var r: JSONObject? = null
                    try {
                        r = api.call("/api/job/" + job.id)
                    } catch (e: Exception) {
                        val st = (e as? ApiError)?.status ?: 0
                        if (st == 401) {   // 그만 (로그인 뒤 다시)
                            needLogin = true
                            break
                        }
                        val rq = if (st == 404) reqs.load(id) else null
                        if (st == 404 && rq != null && !rq.tried) {   // 서버가 잠들었다 깨서(또는 배포로) 작업이 사라짐 → 한 번만 다시 요청
                            rq.tried = true
                            reqs.write(id, rq)
                            try {
                                val nid = api.call(rq.path, rq.body).str("job")
                                edit(id) { p -> p.copy(job = p.job?.copy(id = nid, msg = "서버가 다시 켜져서 처음부터 다시 요청했어요")) }
                                continue
                            } catch (e2: Exception) {
                                r = errorResult(errText(e2))
                            }
                        } else if (st == 404 || now() - job.at > 15 * 60_000L) r = errorResult(errText(e))
                        else continue   // 잠깐 끊김·서버 깨는 중 → 계속 기다림
                    }
                    val res = r ?: continue
                    if (res.str("status") == "run") {
                        val msg = res.str("msg")
                        if (msg != job.msg) edit(id, write = false) { p -> p.copy(job = p.job?.copy(msg = msg)) }
                        continue
                    }
                    reqs.remove(id)
                    val p = get(id) ?: break
                    if (res.str("status") == "error") save(p.copy(job = null, error = res.str("error")))
                    else finish(p.copy(job = null), job, res.obj("result") ?: JSONObject())
                    break
                }
            } finally {
                polling.remove(id)
            }
        }
    }

    private fun finish(p: Post, job: WorkJob, res: JSONObject) {
        if (job.kind == "guide") {
            val r = LinkedHashMap<String, String>()
            res.keys().forEach { k -> res.strOrNull(k)?.let { r[k] = it } }
            val (q, n) = Rules.applyGuide(p, r)
            save(q)
            toast(if (n > 0) "가이드에서 ${n}칸을 채웠어요" else "새로 채울 칸이 없었어요", 4000)
            return
        }
        val made = Rules.madeNow()
        val revise = job.kind == "revise"
        val first = res.obj("first")?.let { Json.draftFromJson(it).copy(made = made, revision = 0) }
        val auto = res.int("auto")
        val filled = res.strOrNull("filled")?.takeIf { it.isNotBlank() }   // 주소 칸이 비어 서버가 네이버에서 찾아 넣은 주소
        val info = if (filled != null && p.i("지도").isBlank()) p.info + ("지도" to filled) else p.info
        val d = Json.draftFromJson(res.obj("draft") ?: JSONObject())
            .copy(made = made, revision = if (revise) (p.draft?.revision ?: 0) + 1 else 0, auto = auto)
        save(
            p.copy(
                info = info, prevDraft = first ?: p.draft, undone = false, draft = d, warns = res.arr("warns").strs(),
                copied = false, copiedText = false, savedPhotos = false, titleCopied = false, dirty = false,
                mediaChanged = if (job.kind == "draft") false else p.mediaChanged,
                voice = if (revise) p.voice else p.voice?.copy(say = emptyList(), of = emptyList()),   // 새 초안에 예전 문장을 읽지 않게
                draftFeel = job.feel ?: p.draftFeel,   // 이 초안이 본 질문 답·느낀 점 (바뀌면 초안 위 안내)
            ),
        )
        sel = null
        if (job.kind == "draft" && curId == p.id) tab = "draft"
        if (!foreground) get(p.id)?.let { runCatching { Notify.draftDone(app, it) } }   // 앱이 뒤에 있으면 폰 알림
        hapticKey++
        toast(
            (if (revise) "고쳤어요 · 마음에 안 들면 되돌리기"
            else if (auto > 0) "초안이 나왔어요 · 고칠 것 ${auto}건은 자동으로 고쳤어요 (처음 초안은 되돌리기)"
            else "초안이 나왔어요"
            ) + (if (filled != null) " · 주소는 네이버에서 찾아 넣었어요 ($filled) — 다르면 정보 칸에서 고쳐 주세요" else ""),
            if (filled != null) 8000 else 5000,
        )
    }

    /** /api/check 로 다시 맞추고 검사 (AI 안 씀). 결과는 메모리에만, 저장은 부른 쪽이 */
    private suspend fun recheck(id: String, d0: Draft? = null): Boolean {
        val p = get(id) ?: return false
        val d = d0 ?: p.draft ?: return false
        return try {
            val r = api.call("/api/check", JSONObject().put("info", infoBody(p)).put("draft", Json.draftToJson(d)))
            val nd = Json.draftFromJson(r.obj("draft") ?: JSONObject()).copy(made = d.made, revision = d.revision, auto = 0)
            val w = r.arr("warns").strs()
            // 점검을 못 했다·예비 AI 로 썼다는 안내는 AI 로 고칠 때까지 남긴다 (웹 recheck)
            edit(id, write = false) { q -> q.copy(draft = nd, warns = w + q.warns.orEmpty().filter { it.startsWith("AI 한도나 시간이") || it.startsWith("지금 글 잘 쓰는") }, dirty = false) }
            true
        } catch (e: Exception) {
            val m = errText(e)
            edit(id, write = false) { it.copy(error = m) }
            false
        }
    }

    /** 지난번에 앱이 갑자기 꺼졌으면 그 이유를 한 번 보여 주고 [기록 복사] (Crash.kt) */
    private fun exitReport() {
        scope.launch {
            val r = withContext(Dispatchers.IO) { Crash.lastExit(app, prefs) } ?: return@launch
            val behind = r.lineSequence().firstOrNull { it.startsWith("1)") }?.contains("화면 뒤") == true
            val alive = Crash.onlyNote(r)
            confirm = Confirm(
                if (alive) "앱이 꺼진 것은 아니에요. 글과 사진도 그대로 있어요. 같은 알림이 자주 나오면 [기록 복사]를 누른 뒤 클로드에게 붙여 넣어 주세요. 글·사진 내용은 들어 있지 않아요."
                else (if (behind) "앱이 화면 뒤에 있을 때(사진 고르기 창 등) 폰이 메모리를 정리하느라 껐어요. 앱 안의 오류는 아니에요. 자주 그러면 " else "원인을 고치려면 이 기록이 필요해요. ") +
                    "[기록 복사]를 누른 뒤 클로드에게 붙여 넣어 주세요. 글·사진 내용은 들어 있지 않아요.\n\n쓰던 글은 그대로예요. 그 글을 열어 하던 단계(초안 만들기·영상 만들기 등)를 다시 눌러 주세요.", "기록 복사", false,
                title = if (alive) "뒤에서 하던 일이 실패했어요" else "지난번에 앱이 갑자기 꺼졌어요", no = "닫기",
            ) {
                confirm = null
                toast(if (copy(r)) "기록을 복사했어요 · 클로드에게 붙여 넣어 주세요" else "복사하지 못했어요", 5000)
            }
        }
    }

    /** 무거운 영상 일(초안 준비·릴스 만들기) 중인가. 영상 사본 줄이기(Sync.vidAll)가 이때는 기다린다 (2026-12-20 초안 튕김: 디코더·메모리가 겹침) */
    val busyMedia: Boolean get() = preparing.isNotEmpty() || reelProgress != null

    /** 사진을 줄여 base64 글자만 모아 /api/draft (화면명세 16-3, 둘 다면 13장). 사진은 2장씩 동시에(메모리 작은 폰은 1장), 영상은 하나씩 */
    private fun makeDraft() {
        val id = cur?.id ?: return
        markGo("draft")
        edit(id, write = false) { it.copy(error = "") }
        preparing = preparing + (id to "사진을 줄이는 중…")
        scope.launch {
          try {
            val src = get(id)?.media ?: emptyList()
            val side = if (src.size > 30) 640 else 768
            val media = JSONArray()
            var total = 0L
            val reels = get(id)?.let { Rules.isReels(it) || Rules.both(it) } == true   // 릴스(또는 둘 다)면 영상 장면 모음도
            val small = app.getSystemService(android.app.ActivityManager::class.java)?.let { it.isLowRamDevice || it.memoryClass < 256 } ?: true
            val photos = Semaphore(if (small) 1 else 2)
            val video = Semaphore(1)
            val t0 = System.currentTimeMillis()
            sync.pauseVid()   // 뒤에서 줄이던 영상 사본은 멈추고(다음 맞추기 때 다시) 이 일이 먼저
            val outs = Clip.heavy.withLock { withContext(Dispatchers.Default) {
                coroutineScope {
                    src.map { m ->
                        async {
                            (if (m.kind == "영상") video else photos).withPermit {
                                val b64 = try { Base64.getEncoder().encodeToString(Images.jpeg(app, m, side, 80)) } catch (e: Throwable) { null }
                                var n = b64?.length?.toLong() ?: 0L
                                val o = JSONObject().put("name", m.id).put("kind", m.kind).put("b64", b64 ?: JSONObject.NULL)
                                // 릴스(또는 둘 다)면 영상 장면 모음도: AI 가 좋은 구간을 골라 여러 컷으로 자른다 (웹 sheet, 릴스영상고도화_V01)
                                if (m.kind == "영상" && m.file.isNotEmpty() && reels)
                                    runCatching { Reel.sheet(File(app.filesDir, m.file).path, m.off) }.getOrNull()?.let { (b, dur, lo) -> n += b.length; o.put("sheet", b).put("dur", dur).put("lo", lo) }
                                o to n
                            }
                        }
                    }.awaitAll()
                }
            } }
            outs.forEach { (o, n) -> media.put(o); total += n }   // 순서는 사진 순서 그대로
            android.util.Log.i("Store", "초안 사진 줄이기 ${src.size}개 ${System.currentTimeMillis() - t0}ms")
            if (id in preparing) preparing = preparing + (id to "서버에 보내는 중…")
            val p = get(id) ?: return@launch
            if (total > K.MAX_B64) {
                put(p.copy(error = "사진이 너무 많아요. 30장 정도로 줄여 주세요."))
                return@launch
            }
            fun body(q: Post) = JSONObject().put("info", infoBody(q)).put("media", media)
            if (Rules.both(p)) {   // 둘 다: 같은 사진으로 인스타 글을 하나 더 만들어 두 초안을 함께 요청
                val q = put(p.copy(info = p.info + ("채널" to "블로그"))) ?: return@launch
                val r = save(createPost().copy(media = q.media, info = q.info + ("채널" to "인스타"), chips = q.chips, answers = q.answers)) ?: return@launch
                preparing = preparing + (r.id to "서버에 보내는 중…")
                scope.launch { try { startJob(r.id, "draft", "/api/draft", body(r)) } finally { preparing = preparing - r.id } }
                toast("블로그 글과 인스타 릴스를 함께 만들어요 · 목록에 글이 2개 생겨요", 5000)
                startJob(id, "draft", "/api/draft", body(q))
            } else startJob(id, "draft", "/api/draft", body(p))
          } finally {
            preparing = preparing - id   // 서버 응답(작업 번호·오류)까지 받은 뒤에 푼다. 그 전에 풀면 다시 눌러 작업이 2개 생김
          }
        }
    }

    fun draft() {
        if (blocked("draft")) return
        if (Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("askedNotify", false)) {   // 알림 허용은 처음 한 번만 묻는다 (거절해도 그대로)
            prefs.edit().putBoolean("askedNotify", true).apply()
            onAskNotify()
        }
        makeDraft()
    }

    /** [처음부터 다시 쓰기]: AI 를 한 번 더 쓰므로 확인창 뒤에 (P0-2) */
    fun redraft() {
        if (blocked("redraft")) return
        confirm = Confirm(
            "AI 를 한 번 더 써서 20~40초 걸려요. 지금 초안은 [되돌리기]로 다시 볼 수 있어요.", "다시 쓰기", false,
            title = "지금 초안을 버리고 다시 쓸까요?", no = "그만두기",
        ) {
            confirm = null
            if (!blocked("redraft")) makeDraft()   // 다시 쓰기 전 초안은 finish 에서 prevDraft 로 남는다
        }
    }

    fun ask(q: String) {
        if (blocked("ask")) return
        val p = cur ?: return
        val d = p.draft ?: return
        val s = Rules.jsTrim(q)
        if (s.isEmpty()) return
        Rules.learnStyle(styleAll, Rules.styleKey(p), s)?.let { writeStyles(it) }
        askText = TextFieldValue("")
        val body = JSONObject().put("info", infoBody(p)).put("draft", Json.draftToJson(d)).put("request", s)
        scope.launch { startJob(p.id, "revise", "/api/revise", body) }
    }

    /** [바뀐 내용 반영하기] (웹 feelFix): 바뀐 줄만 알려 그 사실이 들어간 곳만 고치게 한다. 말투 배우기는 안 함 */
    fun feelFix() {
        if (blocked("ask")) return
        val p = cur ?: return
        val d = p.draft ?: return
        fun lines(t: String?) = t.orEmpty().split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        val was = lines(p.draftFeel); val now = lines(Rules.feeling(p))
        val add = now.filter { it !in was }; val gone = was.filter { it !in now }
        fun say(k: String, xs: List<String>) = if (xs.isEmpty()) "" else "\n[$k]\n" + xs.joinToString("\n")
        val req = "작성자가 질문 답·느낀 점을 바꿨어. 바뀐 사실이 들어가야 할 ${if (d.reels) "장면 자막·캡션" else "문단"}만 고치고 나머지는 그대로 둬. " +
            "예전 내용은 이제 맞지 않으니 글에서 지금 내용으로 바꾸거나 빼 줘." + say("지금 내용", add) + say("예전 내용", gone)
        val body = JSONObject().put("info", infoBody(p)).put("draft", Json.draftToJson(d)).put("request", req)
        scope.launch { startJob(p.id, "revise", "/api/revise", body) }
    }

    fun prefill(s: String) {
        if (blocked("prefill")) return
        askText = TextFieldValue(s, TextRange(s.length))
        askFocus++
    }

    fun blk(i: Int) {
        if (sel != i) sel = i
    }

    /** 문단(text=true) 또는 사진·장면 빼기. 둘 다 비면 블록 삭제 → /api/check */
    fun cut(i: Int, text: Boolean) {
        if (blocked("cut")) return
        val p = cur ?: return
        val old = p.draft ?: return
        val b = old.blocks.getOrNull(i) ?: return
        val nb = if (text) b.copy(text = "") else b.copy(media = null)
        val blocks = old.blocks.toMutableList()
        if (nb.text.isEmpty() && (nb.media == null || nb.media == 0)) blocks.removeAt(i) else blocks[i] = nb
        val d = old.copy(blocks = blocks, revision = old.revision + 1)
        sel = null
        scope.launch {
            if (recheck(p.id, d)) {
                edit(p.id, write = false) { it.copy(prevDraft = old, undone = false, copied = false, copiedText = false, titleCopied = false) }
                toast("뺐어요 · 되돌리기로 다시 살릴 수 있어요")
            }
            get(p.id)?.let { save(it) }
        }
    }

    fun undo() {
        if (blocked("undo")) return
        val p = cur ?: return
        val prev = p.prevDraft ?: return
        put(p.copy(draft = prev, prevDraft = p.draft, undone = !p.undone))
        scope.launch {
            recheck(p.id)
            val q = get(p.id)?.let { save(it) } ?: return@launch
            toast(if (q.undone) "한 단계 되돌렸어요" else "다시 앞으로 돌렸어요")
        }
    }

    /** 가이드 붙여넣기 칸·버튼 공통. 작업 중이면 조용히 무시 (웹 paste 이벤트) */
    fun guide(text: String) {
        val p = cur ?: return
        if (p.job != null || p.id in preparing) return
        if (Rules.jsTrim(text).length < 10) {
            toast("가이드 글을 먼저 복사해 주세요", 4000)
            return
        }
        preparing = preparing + (p.id to "가이드를 보내는 중…")
        scope.launch { try { startJob(p.id, "guide", "/api/guide", JSONObject().put("text", text)) } finally { preparing = preparing - p.id } }
    }

    fun pasteGuide() {
        if (blocked("pasteGuide")) return
        val t = clipText()
        if (t == null) toast("붙여넣기가 막혔어요. 아래 칸을 길게 눌러 붙여넣어 주세요", 5000) else guide(t)
    }

    // ---------- 내 말투 ----------
    private fun readStyles(): Map<String, Map<String, String>> = try {
        val o = JSONObject(prefs.getString("style", null) ?: "{}")
        val out = LinkedHashMap<String, Map<String, String>>()
        o.keys().forEach { k ->
            val g = o.obj(k) ?: return@forEach
            val m = LinkedHashMap<String, String>()
            g.keys().forEach { gk -> g.strOrNull(gk)?.let { m[gk] = it } }
            out[k] = m
        }
        out
    } catch (e: Exception) {
        emptyMap()
    }

    private fun writeStyles(all: Map<String, Map<String, String>>) {
        styleAll = all
        val o = JSONObject()
        all.forEach { (k, v) -> o.put(k, JSONObject().apply { v.forEach { (a, b) -> put(a, b) } }) }
        prefs.edit().putString("style", o.toString()).apply()
    }

    fun forgetStyle() {
        if (blocked("forgetStyle")) return
        val p = cur ?: return
        writeStyles(styleAll - Rules.styleKey(p))
        toast("기억한 말투를 지웠어요")
    }

    // ---------- 달력·외부 열기 ----------
    fun cal() {
        if (blocked("cal")) return
        val p = cur ?: return
        val day = Rules.dayDate(p.i("마감일")) ?: return
        val title = Rules.calTitle(p.info)
        val note = "블로그도우미에서 넣은 리뷰 마감일"
        val start = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()   // 하루 종일 일정은 UTC 자정 기준
        val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 86_400_000L)
            .putExtra(CalendarContract.Events.TITLE, title)
            .putExtra(CalendarContract.Events.DESCRIPTION, note)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            app.startActivity(intent)
            toast("알림은 저장 화면에서 '2일 전'으로 골라 주세요", 4000)
        } catch (e: ActivityNotFoundException) {   // 달력 앱이 없으면 웹과 같은 구글 캘린더 주소
            val f = DateTimeFormatter.BASIC_ISO_DATE
            openUrl(
                "https://calendar.google.com/calendar/render?action=TEMPLATE&text=${Uri.encode(title)}" +
                    "&dates=${day.format(f)}/${day.plusDays(1).format(f)}&details=${Uri.encode(note)}",
            )
        }
    }

    fun openUrl(url: String) {
        try {
            app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            toast("열 수 있는 앱이 없어요")
        }
    }

    fun openGuide() = openUrl(api.base + "/guide")

    // ---------- 클립보드 ----------
    private val clipboard: ClipboardManager? get() = app.getSystemService(ClipboardManager::class.java)

    private fun copy(text: String): Boolean = try {
        val cm = clipboard ?: throw IllegalStateException()
        cm.setPrimaryClip(ClipData.newPlainText("블로그도우미", text))
        true
    } catch (e: Exception) {
        false
    }

    /** 서식 포함 복사 (웹 copyRich): 글자 + HTML(첫 소제목 굵게). 안 되면 글자만 */
    /** 영상 창 칸 하나 복사 (웹 copyMeta) */
    fun copyMeta(v: String) { if (copy(v)) toast("복사했어요 · 네이버 영상 창의 칸에 붙여넣으세요", 2500) }

    private fun copyRich(text: String): Boolean = try {
        val cm = clipboard ?: throw IllegalStateException()
        cm.setPrimaryClip(ClipData.newHtmlText("블로그도우미", text, Rules.richHtml(text)))
        true
    } catch (e: Exception) {
        copy(text)
    }

    /** 복사 성공 안내: 안드로이드 13+ 는 시스템이 복사를 알려 주므로 띄우지 않는다 (알림줄이 버튼을 가리지 않게). 오류 안내는 그대로 toast */
    private fun copied(msg: String, ms: Long) {
        if (Build.VERSION.SDK_INT < 33) toast(msg, ms)
    }

    /** 클립보드 비우기 (안드로이드 9+ clearPrimaryClip, 그 아래는 빈 글로 덮기) */
    private fun clearClip() {
        try {
            val cm = clipboard ?: return
            if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(ClipData.newPlainText("", ""))
            toast("클립보드를 비웠어요")
        } catch (e: Exception) {
            toast("클립보드를 비우지 못했어요")
        }
    }

    /** 클립보드 글. 읽을 수 없으면 null */
    private fun clipText(): String? = try {
        clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(app)?.toString()
    } catch (e: Exception) {
        null
    }

    // ---------- 옮기기 창 (화면명세 12장) ----------
    fun ship() {
        val p = cur ?: return
        if (p.draft == null) return
        markGo("ship")
        pieceOpen = false   // 올리기 창은 늘 전체 단계부터
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (p.dirty) {   // info 가 바뀌었으면 표시 문구를 다시 맞춘 뒤 연다 (실패하면 오류 상자만)
                if (!recheck(p.id)) return@launch
                get(p.id)?.let { save(it) }
            }
            get(p.id)?.let { prepShip(it) }   // 3.7: 창이 읽을 규칙 결과를 먼저 계산
            if (curId == p.id) shipOpen = true
        }
    }

    // ---------- 3.7 웹 규칙(rules.js) 결과 (웹규칙공유_설계_V01 3장): 올리기 창은 열기 전에 계산해 둔 값만 읽는다 ----------
    /** 올리기 창·인스타 확인 창이 쓰는 카테고리·조각·본문·캡션. draft·info 가 같을 때만 그대로 쓴다 */
    class ShipRules(val id: String, val draft: Draft, val info: Map<String, String>, val category: String, val pieces: List<Piece>, val text: String, val caption: String, val me: String = "",
                    /** 조각마다 영상이 있으면 네이버 영상 창 칸 (제목, 정보, 태그), 없으면 null (웹 shipPieces 의 pc-vid) */
                    val vmeta: List<Triple<String, String, String>?> = emptyList())
    var shipRules: ShipRules? by mutableStateOf(null)
        private set
    /** 창이 읽는 값: 이 글의 마지막 계산 (draft 가 바뀐 직후면 다시 계산될 때까지 앞의 값) */
    fun shipRulesOf(p: Post): ShipRules? = shipRules?.takeIf { it.id == p.id }
    /** 같은 draft·info 로 계산해 둔 값이 있으면 그대로, 없으면 rules.js 로 (준비 안 됐거나 실패하면 예전 Kotlin) */
    suspend fun prepShip(p: Post): ShipRules? {
        val d = p.draft ?: return null
        val me = igUser   // 캡션은 내 인스타 아이디에 따라 달라진다 (내 계정 태그는 뺌) → 연결을 바꾸면 다시 계산
        shipRules?.takeIf { it.id == p.id && it.draft == d && it.info == p.info && it.me == me }?.let { return it }
        val t = System.nanoTime()
        val pcs = if (d.reels) emptyList() else RulesJs.pieces(d)
        val r = ShipRules(p.id, d, p.info, RulesJs.categoryOf(p.info), pcs,
            if (d.reels) "" else RulesJs.exportText(d), if (d.reels) RulesJs.exportCaption(d, me) else "", me,
            pcs.map { c -> if (c.photos.any { it.second == "영상" }) RulesJs.videoMeta(d, c.cap) else null })
        android.util.Log.i("RulesJs", "올리기 창 규칙 계산 ${(System.nanoTime() - t) / 1_000_000}ms")
        shipRules = r
        return r
    }

    /** 목록 위 발행 리듬 (G-02). 발행 글·분야·날짜가 바뀔 때만 rules.js 로 다시 계산 (null = 발행 글 없음) */
    var rhythm: Rules.Rhythm? by mutableStateOf(null)
        private set
    private var today: String by mutableStateOf(Rules.kst(System.currentTimeMillis()))
    private fun watchRhythm() = scope.launch {
        snapshotFlow { today to posts.filter { it.url.isNotEmpty() }.map { Triple(it.url, it.doneAt, it.info["분야"]) } }.collectLatest { (_, pub) ->
            rhythm = if (pub.isEmpty()) null else RulesJs.rhythm(posts.filter { it.url.isNotEmpty() }, System.currentTimeMillis())
        }
    }

    /** 규칙 엔진을 못 쓰는 기기(오래된 WebView): 처음 한 번만 안내. 앱은 예전 규칙으로 계속 돈다 */
    private fun jsBroken() {
        if (prefs.getBoolean("jsHint", false)) return
        prefs.edit().putBoolean("jsHint", true).apply()
        scope.launch { toast("Play 스토어에서 'Android System WebView' 를 업데이트해 주세요. 복사 문구를 최신 규칙으로 만들 수 있어요", 10000) }
    }
    init {
        RulesJs.onBroken = { jsBroken() }
        // 앱을 새로 켜면 지난번에 만든 릴스 영상은 다시 쓰지 않으므로 지운다 (글마다 하나씩 쌓이지 않게)
        val t = System.currentTimeMillis()
        scope.launch(Dispatchers.IO) { app.cacheDir.listFiles { f -> f.name.endsWith(".mp4") && (f.name.startsWith("reel_") || f.name.startsWith("릴스_")) && f.lastModified() < t }?.forEach { it.delete() } }
    }

    fun closeShip() {
        shipOpen = false
        pieceOpen = false
    }

    // ---------- 한 조각씩 붙이기 (P1-4, 웹 shipPieces·pieceGo) ----------
    /** [한 조각씩 붙이기]: 조각 화면으로. 분할 화면이면 네이버 블로그 앱을 옆에, 아니면 처음 한 번 분할 화면 안내 */
    fun piece() {
        if (cur?.draft == null) return
        pieceOpen = true
        if (inSplit()) openNaver(adjacent = true)
        else if (!prefs.getBoolean("splitHinted", false)) {
            prefs.edit().putBoolean("splitHinted", true).apply()
            splitHint = true
        }
    }

    fun pieceBack() { pieceOpen = false; splitHint = false }

    /** 네이버 블로그 앱 열기 (없으면 웹 글쓰기). adjacent = 분할 화면 옆 칸에 */
    fun openNaver(adjacent: Boolean = inSplit()) {
        splitHint = false
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK or (if (adjacent) Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT else 0)
        try {
            launch(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage("com.nhn.android.blog").addFlags(flags))
        } catch (e: ActivityNotFoundException) {
            try {
                launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://blog.naver.com/GoBlogWrite.naver")).addFlags(flags))
            } catch (e2: ActivityNotFoundException) {
                toast("열 수 있는 앱이 없어요")
            }
        }
    }

    /** [이전](-1) / [복사하고 다음으로](+1). 마지막 조각이면 복사하고 끝내기 → 본문 복사 끝으로 표시 */
    fun pieceGo(dir: Int) {
        val p = cur ?: return
        val d = p.draft ?: return
        val all = shipRulesOf(p)?.pieces?.takeIf { it.isNotEmpty() && !d.reels } ?: return   // 창이 보여 주는 조각 그대로
        val k = minOf(p.piece, all.size - 1).coerceAtLeast(0)
        if (dir < 0) { save(p.copy(piece = maxOf(0, k - 1))); return }
        val c = all[k]
        if (!copyRich(c.text)) { toast("복사가 막혔어요. 아래 글을 길게 눌러 복사해 주세요", 5000); return }
        val q = if (c.title) p.copy(titleCopied = true) else p
        if (k == all.size - 1) {
            save(q.copy(piece = 0, copiedText = true, copied = true))
            pieceOpen = false
            copied("마지막 조각을 복사했어요 · 붙여넣고 발행한 뒤 글 주소를 넣어 주세요", 5000)
            return
        }
        save(q.copy(piece = k + 1))
        copied("${if (c.title) "제목" else "문단"}을 복사했어요 · 네이버에 붙여넣으세요", 2500)
    }

    /** 제목 복사 + 네이버 글쓰기 열기 (링크는 복사 결과와 상관없이 열림) */
    fun copyTitle() {
        val p = cur ?: return
        val d = p.draft ?: return
        if (copy(d.title)) {
            save(p.copy(titleCopied = true))
            copied("제목을 복사했어요 · 네이버 제목 칸에 붙여넣으세요", 4000)
        } else toast("제목 복사가 막혔어요. 네이버에서 직접 적어 주세요", 5000)
        openUrl("https://blog.naver.com/GoBlogWrite.naver")
    }

    /** 본문(블로그)·캡션(릴스) 복사. 표시 문구·쿠팡 링크 경고가 있으면 먼저 확인창 */
    fun copyText(confirmed: Boolean = false) {
        val p = cur ?: return
        val d = p.draft ?: return
        if (!confirmed && Rules.needsCopyConfirm(p.warns)) {
            confirm = Confirm("광고 표시 문구나 쿠팡 링크가 빠져 있어요. 대가를 받은 글이면 표시 문구가 꼭 있어야 해요. 그래도 복사할까요?", "복사", false) {
                confirm = null
                copyText(true)
            }
            return
        }
        val again = p.copiedText
        val reel = d.reels
        val what = if (reel) "캡션" else "본문"
        scope.launch(start = CoroutineStart.UNDISPATCHED) {   // 보통은 창을 열 때 계산해 둔 값이라 바로 복사
            val r = prepShip(p) ?: return@launch
            if (copy(if (reel) r.caption else r.text)) {
                save(p.copy(copiedText = true, copied = true))
                copied(
                    if (again) "${what}을 다시 복사했어요"
                    else if (reel) "캡션을 복사했어요 · 인스타 캡션 칸에 붙여넣으세요"
                    else "본문을 복사했어요 · 네이버 본문 칸에 붙여넣으세요",
                    4000,
                )
            } else {
                save(p)
                toast("복사가 막혔어요. [본문 복사]를 눌러 주세요")
            }
        }
    }

    /** 글 순서 사진을 01, 02… 이름으로 갤러리에 (위치정보 지움) */
    fun savePhotos() {
        val p = cur ?: return
        val d = p.draft ?: return
        if (Gallery.needsPermission(app)) {
            onAskStorage { savePhotos() }
            return
        }
        // 지워진 사진은 건너뛰되 번호 k 는 그대로 소모 (본문의 [사진 03~05] 번호와 같게)
        // 다른 기기에서 넣어 이 기기에 파일이 없는 사진도 건너뛴다 (웹: 기기 파일 있는 것만)
        val items = Rules.usedMedia(d).mapIndexedNotNull { k, mm -> p.media.find { it.id == mm.file && it.file.isNotEmpty() }?.let { (k + 1) to it } }
        toast("사진 위치정보를 지우는 중…", 20000)
        shipErr = shipErr - "photos"
        scope.launch {
            try {
                val kept = Gallery.savePhotos(app, Rules.titleOf(p), items)
                if (blurredSince(p)) return@launch
                edit(p.id) { it.copy(savedPhotos = true) }
                toast(if (kept > 0) "${kept}장은 원본 그대로 저장돼요 (위치정보가 남을 수 있어요)" else "위치정보를 지웠어요", 4000)
            } catch (e: Exception) {
                toast("사진 저장이 막혔어요. 다시 눌러 주세요")
                if (curId == p.id) shipErr = shipErr + ("photos" to "사진 저장이 막혔어요. 저장 공간을 확인하고 [다시 시도]를 눌러 주세요.")
            }
        }
    }

    /** [표지 이미지 저장]: 대표(첫) 사진 위에 제목(블로그)·커버 문구(릴스)를 얹어 갤러리에 (P1-10) */
    fun saveCover() {
        if (blocked("saveCover")) return
        val p = cur ?: return
        val d = p.draft ?: return
        val m = Rules.usedMedia(d).firstOrNull()?.let { mm -> p.media.find { it.id == mm.file } } ?: p.media.firstOrNull() ?: return
        if (Gallery.needsPermission(app)) {
            onAskStorage { saveCover() }
            return
        }
        shipErr = shipErr - "cover"
        toast("표지 이미지를 만드는 중…", 20000)
        scope.launch {
            try {
                val bytes = Photo.cover(app, m, d.title, d.reels)
                Gallery.saveJpeg(app, bytes, Rules.titleOf(p).replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().take(40) + "_표지.jpg")
                toast("표지 이미지를 저장했어요", 4000)
            } catch (e: Throwable) {
                toast("표지 이미지 저장이 막혔어요. 다시 눌러 주세요", 4000)
                if (curId == p.id) shipErr = shipErr + ("cover" to "표지 이미지 저장이 막혔어요. 저장 공간을 확인하고 [다시 시도]를 눌러 주세요.")
            }
        }
    }

    fun reelSave() {
        if (blocked("reelSave")) return
        if (reelProgress != null) return
        val p = cur ?: return
        if (p.draft == null) return
        if (Gallery.needsPermission(app)) {
            onAskStorage { reelSave() }
            return
        }
        toast("릴스 영상을 만드는 중이에요 · 다른 앱을 봐도 이어서 만들어요", 60000)
        shipErr = shipErr - "reel"
        reelProgress = 0f
        var lastPct = -1
        scope.launch {
            try {
                sync.pauseVid()
                val q = voice.ready(p)   // 음성을 골랐는데 아직 없으면 먼저 만든다
                val key = igKeyOf(q)     // 만들기 전의 열쇠: 만드는 중 다시 녹음하면 이 영상은 예전 것이 된다
                val f = Reel.makeMp4(app, q.copy(music = musicOf(q)), voice = voice.file(q)) { v ->
                    val pct = (v * 100).toInt()
                    if (pct != lastPct) {   // 프레임마다 부르므로 1% 바뀔 때만 화면에 알림
                        lastPct = pct
                        scope.launch { if (reelProgress != null) reelProgress = v.coerceIn(0f, 1f) }
                    }
                }
                Gallery.saveVideo(app, f, Rules.reelFileName(Rules.titleOf(p)))
                igKeep(f, key)   // 지우지 않고 남겨 [확인하고 바로 올리기]가 다시 쓴다 (웹 p._reel)
                if (blurredSince(p)) return@launch
                edit(p.id) { it.copy(savedPhotos = true) }
                toast("릴스 영상을 저장했어요" + Reel.note, 6000)
            } catch (e: Exception) {
                val msg = (e as? ReelError)?.message ?: "영상 만들기가 멈췄어요. 한 번 더 눌러 주세요"
                toast(msg, 6000)
                if (curId == p.id) shipErr = shipErr + ("reel" to msg)
            } finally {
                reelProgress = null
            }
        }
    }

    fun reelPlay() {
        if (blocked("reelPlay")) return
        playKey++
    }

    /** 클립보드 주소를 넣고 저장. 성공하면 넣은 주소(칸에 보여 줄 것), 못 읽으면 null */
    fun pasteUrl(): String? {
        if (cur == null) return null
        val t = clipText()?.let { Rules.jsTrim(it) }
        if (t.isNullOrEmpty()) {
            toast("붙여넣기가 막혔어요. 칸을 길게 눌러 붙여넣고 [주소 저장]을 눌러 주세요", 5000)
            return null
        }
        saveUrl(t)
        return t
    }

    fun saveUrl(v: String) {
        val p = cur ?: return
        val s = Rules.jsTrim(v)
        val reel = p.draft?.reels == true
        if (if (reel) !Rules.isInstaUrl(s) else !Rules.isNaverUrl(s)) {
            toast(if (reel) "인스타 릴스 주소를 넣어 주세요 (instagram.com/…)" else "네이버 블로그 글 주소를 넣어 주세요 (blog.naver.com/…)", 5000)
            return
        }
        // 다른 게시물로 바꿨으면 번호도 새로 찾는다 (성과가 예전 게시물 것이 되지 않게)
        val saved = p.copy(url = s, doneAt = p.doneAt ?: now(), igPosted = p.igPosted.takeIf { p.url.isEmpty() || Rules.igCode(p.url) == Rules.igCode(s) })
        save(saved)
        val miss = Rules.attachList(p.info).filter { it !in p.attached }   // B-04: 가이드 필수 첨부를 다 넣었는지
        val msg = if (miss.isNotEmpty()) "발행 완료로 표시했어요 · 가이드 필수 첨부(${miss.joinToString(", ")})를 넣었는지 확인해 주세요" else "발행 완료로 표시했어요 · 목록의 [발행 완료]에 모여요"
        val ms = if (miss.isNotEmpty()) 7000L else 4000L
        toast(msg, ms)
        val token = if (igOn && Rules.igHas(saved)) api.secret.get("igToken") else null
        if (token != null) scope.launch {   // 링크를 넣으면 성과도 바로 (2026-12-28 사용자 요청, 웹 saveUrl)
            try {
                val (n, err) = igFetch(token, listOf(saved))
                if (n > 0) toast("성과도 불러왔어요 · $msg", ms) else toast("주소는 저장했어요 · $err", 8000)
            } catch (e: Exception) {
                if ((e as? ApiError)?.status == 401) needLogin = true
                toast("주소는 저장했어요 · 성과는 못 불러왔어요: ${errText(e)}", 8000)
            }
        }
    }

    // ---------- 성과·첨부·게시 뒤 체크 (8.5 계획 B-04·G-01·G-03) ----------
    /** 가이드 필수 첨부 체크 (웹 attach) */
    fun toggleAttach(v: String, on: Boolean) {
        val p = cur ?: return
        save(p.copy(attached = if (on) (p.attached + v).distinct() else p.attached - v))
    }

    /** 메뉴판에서 읽은 가격이 맞다고 누름 (웹 cardOk) */
    fun cardOk() { val p = cur ?: return; save(p.copy(cardOk = p.draft?.let { Rules.cardRead(it) })) }

    /** 게시 뒤 체크 (웹 after, label = 유료 파트너십 레이블) */
    /** 광고 릴스 유료 파트너십 레이블 체크 (웹 labelOk = 시각 / 0). 예전 판 after.label 도 같이 맞춤 */
    fun setLabelOk(on: Boolean) {
        val p = cur ?: return
        save(p.copy(labelOk = if (on) now() else null, after = if (on || "label" !in p.after) p.after else p.after - "label"))
    }

    fun setAfter(k: String, on: Boolean) {
        val p = cur ?: return
        save(p.copy(after = p.after + (k to on)))
    }

    /** 조회수 저장 (숫자만, 비우면 지움) */
    fun saveViews(v: String) {
        val p = cur ?: return
        val n = v.filter { it.isDigit() }.toLongOrNull()
        save(p.copy(stats = (p.stats ?: Stats()).copy(views = n, at = now())))
        toast(if (n != null) "조회수를 적었어요" else "조회수를 지웠어요")
    }

    /** [업체 결과 보고 문구] (G-03) */
    fun copyReport() {
        val p = cur ?: return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            toast(if (copy(RulesJs.resultReport(p))) "결과 보고 문구를 복사했어요 · 업체 문자·카톡에 붙여넣어 보내세요" else "복사가 막혔어요", 5000)
        }
    }

    /** [포트폴리오 복사] 최근 발행 10개 (G-03) */
    fun copyPortfolio() {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            toast(if (copy(RulesJs.portfolio(posts, channel()))) "최근 리뷰 목록을 복사했어요 · 체험단 신청서에 붙여넣으세요" else "복사가 막혔어요", 5000)
        }
    }

    // ---------- 성과 보기 (웹 perfPage): 직접 적는 숫자는 prefs "monthly" = {"YYYY-MM": {coupang, adpost, apply}} (예전 picked 는 남겨 둠) ----------
    var monthOpen: String? by mutableStateOf(null)   // 열린 달 'YYYY-MM' (null = 닫힘)
    private var perfBack: String? = null
    /** 성과 보기 채널: all · blog · reels (prefs "perfKind") */
    var perfKind: String by mutableStateOf(prefs.getString("perfKind", null) ?: "all")
        private set
    fun choosePerfKind(k: String) { perfKind = k; prefs.edit().putString("perfKind", k).apply() }
    /** 성과 보기의 글별 성과 줄 → 그 글 열기 (닫으면 성과 보기로 돌아옴) */
    fun openFromPerf(id: String) { perfBack = monthOpen; monthOpen = null; open(id) }
    fun monthAll(): JSONObject = runCatching { JSONObject(prefs.getString("monthly", null) ?: "{}") }.getOrDefault(JSONObject())
    fun monthExtra(ym: String): Map<String, String> = runCatching {
        val o = JSONObject(prefs.getString("monthly", null) ?: "{}").optJSONObject(ym) ?: return emptyMap()
        o.keys().asSequence().associateWith { o.optString(it) }
    }.getOrDefault(emptyMap())
    /** typed = 이번에 고친 칸만. 다 저장하면 화면을 열어 둔 사이 다른 기기에서 온 숫자를 예전 값·빈칸으로 덮는다 (평가 V04 P0-4) */
    fun monthSave(ym: String, typed: Map<String, String>) {
        val all = monthAll()
        if (typed.isNotEmpty()) {
            val m = all.optJSONObject(ym) ?: JSONObject()
            typed.forEach { (k, v) -> m.put(k, v.filter { it in '0'..'9' }.take(12)) }
            monthSet(all.put(ym, m))
        }
        toast("이달 숫자를 저장했어요")
    }

    /** 달별 숫자 저장 + 내 계정에 보낼 표시 (웹 monthlySet → Sync.monthly 가 push_kv 로 보냄) */
    fun monthSet(all: JSONObject) {
        prefs.edit().putString("monthly", all.toString()).putString("monthlyDirty", now().toString()).apply()
        monthRev++
        sync.soon()
    }

    /** 포트폴리오 채널 숫자 (웹 channel): 최근 달부터 칸마다 처음 나온 0 아닌 값 */
    fun channel(): JSONObject {
        val all = monthAll()
        val months = all.keys().asSequence().sortedDescending().toList()
        fun pick(k: String) = months.map { all.optJSONObject(it)?.optString(k).orEmpty() }.firstOrNull { (it.toLongOrNull() ?: 0L) != 0L }.orEmpty()
        return JSONObject().put("neighbors", pick("neighbors")).put("visitors", pick("visitors")).put("followers", pick("followers"))
    }
    /** 인스타 팔로워 수 → 이달 monthly.followers (웹 keepFollowers: 지난 달 숫자는 나중에 채울 수 없어서 볼 때마다 적음) */
    fun keepFollowers(n: Long?) {
        n ?: return
        val all = monthAll()
        val day = Rules.kst(System.currentTimeMillis())
        val ym = day.take(7)
        all.put(ym, (all.optJSONObject(ym) ?: JSONObject()).put("followers", n.toString()).put(Rules.followKey(day.takeLast(2).toInt()), n.toString()))   // 날짜 칸은 주별 표에 (rules.js followWeeks)
        monthSet(all)
        monthRev++
    }
    var monthRev: Int by mutableStateOf(0)   // 팔로워가 저절로 들어오면 성과 보기를 다시 그리게

    // ---------- 블로그 글 끝 인스타 안내 (G-04): prefs "myInsta" = '@계정' (없으면 꺼짐) ----------
    var myInsta: String by mutableStateOf(prefs.getString("myInsta", null) ?: "")
    var myInstaOpen: Boolean by mutableStateOf(false)
    /** 저장하면 true. 링크·@ 를 떼고 영문·숫자·._ 1~30자만 */
    fun myInstaSave(v: String): Boolean {
        val id = Rules.jsTrim(v).replace(Regex("^https?://(www\\.)?instagram\\.com/"), "").replace(Regex("[/?].*$"), "").replace(Regex("^@*"), "")
        if (!Regex("^[A-Za-z0-9._]{1,30}$").matches(id)) { toast("인스타 계정 이름을 영문·숫자로 넣어 주세요 (예: @my_food)", 5000); return false }
        myInsta = "@$id"
        prefs.edit().putString("myInsta", myInsta).apply()
        myInstaOpen = false
        toast("다음 블로그 초안부터 글 끝에 인스타 안내가 들어가요", 5000)
        return true
    }
    fun myInstaOff() {
        myInsta = ""
        prefs.edit().remove("myInsta").apply()
        myInstaOpen = false
        toast("글 끝 인스타 안내를 껐어요")
    }

    // ---------- 릴스 훅 고르기·클립 시작 지점 (R-01·R-03): AI 없이 바꾸고 /api/check 로 다시 검사 ----------
    fun pickHook(h: String) = changeDraft { d -> d.copy(blocks = d.blocks.mapIndexed { k, b -> if (k == 0) b.copy(text = h) else b }) }
    fun clip(i: Int, dv: Int) = changeDraft { d ->
        d.copy(blocks = d.blocks.mapIndexed { k, b -> if (k != i) b else b.copy(start = ((b.start ?: 0.0) + dv).coerceAtLeast(0.0).takeIf { it > 0 }) })
    }
    // ---------- 배경 음악 (웹 MUSIC·musicOf·musicPlay): 글마다 p.music, 새 글은 마지막에 고른 곡(prefs "music") ----------
    fun musicOf(p: Post): String = p.music ?: prefs.getString("music", null) ?: Sound.defaultFor(Rules.areaOf(p.info))   // '없음'을 직접 고르면 그대로 없음
    fun pickMusic(id: String) {
        val p = cur ?: return
        prefs.edit().putString("music", id).apply()
        save(p.copy(music = id))
        musicPlay(id, 5)
    }
    private var player: android.media.MediaPlayer? = null
    private var musicGen = 0
    /** 스피커로 반복 재생 (볼륨 0.5). sec 이 있으면 그만큼 뒤 끔. 돌려줌 = musicStop 에 줄 번호 */
    fun musicPlay(id: String, sec: Int = 0, vol: Float = .5f): Int {
        val g = ++musicGen
        player?.let { runCatching { it.release() } }
        player = null
        if (id.isEmpty()) return g
        player = runCatching {
            android.media.MediaPlayer().apply {
                app.assets.openFd("music/$id.m4a").use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                isLooping = true
                setVolume(vol, vol)
                prepare()
                start()
            }
        }.getOrNull()
        if (sec > 0) scope.launch { delay(sec * 1000L); musicStop(g) }
        return g
    }
    /** g 번 재생이 아직 그대로면 끈다 (그 사이 다른 곡을 틀었으면 두기, 웹 me === musicEl) */
    fun musicStop(g: Int) { if (g == musicGen) musicPlay("") }

    private fun changeDraft(f: (Draft) -> Draft) {
        if (blocked("cut")) return
        val p = cur ?: return
        val old = p.draft ?: return
        val d = f(old)
        if (d == old) return
        scope.launch {
            if (recheck(p.id, d)) edit(p.id, write = false) { it.copy(prevDraft = old, undone = false, savedPhotos = false) }
            get(p.id)?.let { save(it) }
        }
    }

    fun copyUrl() {
        val p = cur ?: return
        toast(if (copy(p.url)) "글 주소를 복사했어요" else "복사가 막혔어요. 다시 눌러 주세요", 4000)
    }

    /** 글 주소 복사 + 체험단 사이트 열기 */
    fun submit() {
        if (blocked("submit")) return
        val p = cur ?: return
        val site = K.SITES[p.i("플랫폼")] ?: return
        copy(p.url)
        toast("글 주소를 복사했어요 · 체험단 사이트에서 [리뷰 등록]에 붙여넣으세요", 6000)
        openUrl(site)
    }

    /** 같은 사진·정보로 다른 채널 글을 하나 더 만든다 (사진 파일은 함께 씀) */
    fun twin() {
        if (blocked("twin")) return
        val p = cur ?: return
        val d = p.draft ?: return
        val chan = if (d.reels) "블로그" else "인스타"
        val r = save(createPost().copy(media = p.media, info = p.info + ("채널" to chan), chips = p.chips, answers = p.answers)) ?: return
        shipOpen = false
        open(r.id)
        toast("${if (chan == "인스타") "인스타 릴스" else "블로그 글"}용 새 글을 만들었어요 · 아래 [${if (chan == "인스타") "릴스 초안" else "초안"} 만들기]를 누르세요", 5000)
    }

    // ---------- 백업 ----------
    /** cacheDir/share 에 써서 공유 창으로 (카톡 '나에게 보내기'·파일에 저장) */
    fun setAutoBackup(v: Boolean) {
        autoBackupOn = v
        prefs.edit().putBoolean("autoBackup", v).apply()
        if (v) autoBackup()
    }

    /** 앱을 열 때: 지난 자동 백업이 7일 넘었으면 다운로드 폴더에 한 파일을 덮어쓰고 알림. 실패하면 조용히 다음에 앱을 열 때 다시 */
    private fun autoBackup() {
        if (autoBackupBusy || !Rules.autoBackupDue(lastAutoBackup, now(), autoBackupOn, posts.size)) return
        autoBackupBusy = true
        val list = posts
        scope.launch {
            try {
                val at = Gallery.saveBackup(app, Json.backupText(list, monthAll()), prefs.getString("autoBackupUri", null))
                val t = now()
                lastAutoBackup = t
                autoBackupFail = null
                prefs.edit().putString("lastAutoBackup", t.toString()).putString("autoBackupUri", at).remove("autoBackupFail").apply()
                Notify.backupSaved(app, list.size)
            } catch (e: Exception) {   // 다음에 앱을 열 때 다시 시도하고, 그동안 카드에 실패를 보여 준다
                val t = now()
                autoBackupFail = t
                prefs.edit().putString("autoBackupFail", t.toString()).apply()
            } finally {
                autoBackupBusy = false
            }
        }
    }

    fun backup() {
        val list = posts
        if (list.isEmpty()) return
        scope.launch {
            val f = try {
                withContext(Dispatchers.IO) {
                    val dir = File(app.cacheDir, "share")
                    dir.mkdirs()
                    File(dir, Json.backupName(LocalDate.now())).also { it.writeText(Json.backupText(list, monthAll()), Charsets.UTF_8) }
                }
            } catch (e: Exception) {
                toast("기기 저장 공간이 부족해요. 끝난 글을 지워 주세요", 5000)
                return@launch
            }
            val uri = FileProvider.getUriForFile(app, "com.blogdoumi.app.files", f)
            val send = Intent(Intent.ACTION_SEND)
                .setType("application/json")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri(f.name, uri)   // 선택 창을 거쳐도 받는 앱이 읽을 수 있게
            try {
                app.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (e: ActivityNotFoundException) {
                toast("열 수 있는 앱이 없어요")
                return@launch
            }
            toast("글 ${list.size}개를 백업 파일로 받았어요", 4000)
            val t = now()
            lastBackup = t
            prefs.edit().putString("lastBackup", t.toString()).apply()
        }
    }

    fun restore() = onOpenBackup()

    /** 백업 파일 합치기 (설계 5.3). 바뀐 글만 파일로 쓰고 updated 는 파일 값 그대로 */
    fun readBackup(uri: Uri) {
        scope.launch {
            loaded.await()
            val snap = posts
            val r = try {
                withContext(Dispatchers.IO) {
                    val text = app.contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) } ?: throw NotBackup()
                    Json.mergeBackup(text, snap).also { Json.mergeMonthly(text, monthAll())?.let { m -> withContext(Dispatchers.Main) { monthSet(m) } } }
                }
            } catch (e: Exception) {
                toast("블로그도우미 백업 파일이 아니에요", 5000)
                return@launch
            }
            val ids = r.changed.map { it.id }.toSet()
            ids.forEach { saveJobs.remove(it)?.cancel() }
            posts = (posts.filter { it.id !in ids } + r.changed).sortedByDescending { it.created }
            val changed = r.changed
            if (changed.isNotEmpty()) sync.soon()   // 불러온 글은 내 계정에도 (syncDirty)
            scope.launch(disk) {
                var failed = false
                changed.forEach { p -> try { repo.save(p) } catch (e: Exception) { failed = true } }
                if (failed) withContext(Dispatchers.Main) { toast("기기 저장 공간이 부족해요. 끝난 글을 지워 주세요", 5000) }
            }
            toast(
                if (r.n > 0) "글 ${r.n}개를 불러왔어요. 사진은 다시 골라 주세요 (사진이 바뀌면 초안을 다시 만들어야 해요)"
                else "새로 불러올 글이 없었어요 (이미 같은 글이 있음)",
                5000,
            )
        }
    }

    // ---------- 따라하기 ----------
    private fun readCoachDone(): Set<String> = try {
        val a = JSONArray(prefs.getString("coachDone", null) ?: "[]")
        (0 until a.length()).mapNotNull { a.opt(it) as? String }.toSet()
    } catch (e: Exception) {
        emptySet()
    }

    fun coachNext(id: String) {
        coachDone = coachDone + id
        prefs.edit().putString("coachDone", JSONArray(coachDone.toList()).toString()).apply()
    }

    /** go 단계(new·draft·ship)는 안내한 버튼을 실제로 누르면 완료 */
    private fun markGo(id: String) {
        if (id !in coachDone) coachNext(id)
    }

    fun coachOffNow() {
        coachOff = true
        prefs.edit().putString("coach", "off").apply()
        sync.coachKeep()
        toast("따라하기를 껐어요. 목록 오른쪽 위 [?]에서 다시 볼 수 있어요", 4000)
    }

    /** 끈 것을 로그인한 계정에 기억한다 (웹 coachAcct). Sync.setAuth 가 로그인·연장 때마다 부른다. 돌려주는 값 = 계정에 적어야 하는지 */
    fun coachAcct(uid: String, off: Boolean): Boolean {
        val was = prefs.getString("coachUid", null)
        if (was != null && was != uid) {   // 다른 계정
            coachDone = emptySet()
            coachOff = false
            prefs.edit().remove("coachDone").remove("coach").apply()
        }
        prefs.edit().putString("coachUid", uid).apply()
        val mine = prefs.getString("coach", null) == "off"
        if (off && !mine) {
            coachOff = true
            prefs.edit().putString("coach", "off").apply()
        }
        return mine && !off
    }

    /** 따라하기 다시 보기: 목록에서 처음부터. 끈 기록은 그대로라 앱을 새로 켜면 다시 안 나온다 */
    fun tour() {
        coachDone = emptySet()
        coachOff = false
        prefs.edit().remove("coachDone").apply()
        shipOpen = false
        if (cur != null) open(null)
    }

    // ---------- 로그인·서버 ----------
    fun login(pw: String) {
        loginError = ""
        scope.launch {
            try {
                api.call("/api/login", JSONObject().put("password", pw))
                needLogin = false
                pollAll()
            } catch (e: Exception) {
                loginError = if (e is ApiError) e.message else "인터넷이 끊겼어요. 연결을 확인하고 다시 눌러 주세요."
            }
        }
    }

    /** [서버 주소] 저장 (설계 5.6) */
    @JvmName("setServerAction")
    fun setServer(v: String) {
        val s = Rules.jsTrim(v).trimEnd('/')
        // 암호화 안 된 http 는 이 폰 시험 서버(localhost·10.0.2.2·127.0.0.1)만 허용 (network_security_config 와 같게)
        if (!Regex("^(https://|http://(localhost|10\\.0\\.2\\.2|127\\.0\\.0\\.1)(:|/|$))").containsMatchIn(s)) {
            toast("주소는 https:// 로 시작해야 해요", 4000)
            return
        }
        val moved = Uri.parse(api.base).host != Uri.parse(s).host
        prefs.edit().putString("server", s).apply()
        server = api.base
        if (moved) {   // 보안: 다른 서버로 옮기면 예전 서버의 로그인 쿠키·인스타 토큰을 보내지 않게 지운다 (같은 호스트면 그대로)
            api.secret.remove("session")
            api.secret.remove("igToken")
            sync.forget()   // 회원 로그인 표도 예전 서버 것이라 지운다 (이 기기 글은 그대로)
            prefs.edit().remove("igUser").remove("igAt").apply()
            igUser = ""
            toast("서버가 바뀌어서 다시 로그인해야 해요. 인스타도 다시 연결해 주세요", 6000)
        } else toast("서버 주소를 바꿨어요", 4000)
        checkServer()
    }

    /** /api/me 로 로그인 확인 + 서버 깨우기. 2.5초 넘으면 깨우는 중 토스트, 성공하면 모든 글 폴링 */
    private fun checkServer() {
        if (connecting) return
        connecting = true
        scope.launch {
            val slow = scope.launch {
                // 8초: 깨어 있는 서버도 폰 LTE + 로그인 확인(미국 서버→서울 수파베이스 2번)이면 2~3초 걸려 예전 2.5초는 헛안내가 났다.
                // 정말 잠든 서버는 30~60초라 8초여도 안내가 뜬다 (2026-12-22, 깨우기는 수파베이스 blog-wake 가 10분마다)
                delay(8000)
                // 목록의 빨간 카드가 이미 같은 말('깨는 데 1분')을 하고 있으면 겹쳐 띄우지 않는다
                if (!(serverDown && curId == null)) toast("서버를 깨우는 중이에요. 오래 안 쓰면 처음엔 1분쯤 걸려요", 60000)
            }
            try {
                val r = api.call("/api/me")
                slow.cancel()
                serverDown = false
                flushReports()
                naverFill = r.bool("naver")
                // F-02: 서버가 요구하는 최소 앱 버전보다 낮으면 업데이트 카드 (서버 /api/* 모양이 바뀐 경우)
                tooOld = (r.obj("minApp")?.int("android") ?: 0) > BuildConfig.VERSION_CODE
                if (tooOld) { if (canUpdate) checkUpdate(false, force = true) else toast("이 앱 버전은 서버와 맞지 않아요. 플레이 스토어에서 업데이트해 주세요", 8000) }
                igRefresh()
                if (!r.bool("key")) toast("서버에 제미나이 키가 없어요. 배포 안내 3단계를 확인해 주세요", 8000)
                else if (toast?.text?.startsWith("서버를") == true) toast = null
                pollAll()
                sync.start(r.obj("sync"))   // 수파베이스 주소·공개 키 (없으면 동기화·회원 기능 꺼짐)
            } catch (e: Exception) {
                slow.cancel()
                if (toast?.text?.startsWith("서버를") == true) toast = null   // '깨우는 중' 안내가 실패 뒤에 남지 않게
                if ((e as? ApiError)?.status == 401) { needLogin = true; sync.on401(e.body) }
                else {
                    serverDown = true
                    // 목록에는 맨 위 빨간 카드가 같은 말을 하므로, 글 화면에 있을 때만 아래 안내를 띄운다 (겹침·중복 방지)
                    if (curId != null) toast("서버에 연결하지 못했어요. 인터넷과 목록 오른쪽 위 ⋮ 메뉴의 [서버 주소]를 확인해 주세요", 8000)
                }
            } finally {
                connecting = false
            }
        }
    }

    /** 목록 빨간 카드의 [다시 연결] */
    fun reconnect() = checkServer()

    /** 인터넷이 다시 붙으면 (서버 연결이 끊긴 상태일 때만) 다시 확인 */
    private fun watchNetwork() {
        runCatching {
            app.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    scope.launch { if (serverDown) checkServer(); sync.run() }   // 연결되면 내 계정과 맞추기
                }
            })
        }
    }

    /** 앱 시작 (처음 한 번만): 기기 글 읽기 → 서버 확인 → 폴링 */
    fun boot() {
        if (booted) return
        booted = true
        scope.launch {
            var stored = try { withContext(disk) { repo.loadAll() } } catch (e: Exception) { emptyList() }
            // 휴지통: 2일 지난 글은 지우고, 나머지는 휴지통 목록으로 (웹 boot 와 같게)
            val t0 = now()
            val gone = stored.filter { it.trashed != null && t0 - it.trashed > TRASH_MS }
            bin = stored.filter { it.trashed != null && it !in gone }
            stored = stored.filter { it.trashed == null }
            if (repo.loadFailed == 0) (stored + bin).map { it.id }.toSet().let { ids -> withContext(disk) { voice.sweep(ids) } }   // 지워진 글의 음성 파일
            if (gone.isNotEmpty()) drop(gone, stored + bin + posts)   // 아직 posts 에 안 넣은 글의 사진은 남게
            stored = stored.map { q -> heal(q, stored + bin).also { if (it !== q) saveNow(it) } }   // 원본 없이 받은 글이 같은 사진·영상을 가진 글의 파일을 쓰게 (예전에 받은 글 고치기)
            // 3.5 한 번만: 예전 앱이 늘 저장하던 openFields=false 는 사용자가 고른 값이 아니므로 '기본(펼침)'으로 (사용자 결정)
            if (!prefs.getBoolean("fieldsV2", false)) {
                val fixed = Rules.resetFields(stored)
                fixed.filterIndexed { i, q -> q !== stored[i] }.forEach { saveNow(it) }
                stored = fixed
                prefs.edit().putBoolean("fieldsV2", true).apply()
            }
            val have = posts.map { it.id }.toSet()   // 읽는 사이 새로 만든 글(공유받기 등)은 그대로 둔다
            posts = (posts + stored.filter { it.id !in have }).sortedByDescending { it.created }
            oldBlurs()
            loaded.complete(Unit)
            restoreScreen()
            exitReport()
            // 초안 준비·릴스 만들기 동안 앱이 화면 뒤에서 정리되지 않게 (BusyService) + 발자국
            scope.launch {
                var was = false
                snapshotFlow { busyMedia }.collect { on ->
                    if (on) BusyService.start(app)
                    if (on || was) Crash.step(app, if (on) (preparing.values.firstOrNull() ?: "릴스 만들기") else "초안·릴스 준비 끝")
                    was = on
                }
            }
            watchRhythm()
            syncDue()
            autoBackup()
            checkServer()
            watchNetwork()
            checkUpdate(false)
        }
    }

    /** 앱이 다시 앞으로 올 때 (웹 visibilitychange) */
    fun onResume() {
        pollAll()
        if (igOn) igRefresh()   // 하루 한 번 팔로워 수
        if (serverDown) checkServer()
        today = Rules.kst(System.currentTimeMillis())   // 날짜가 바뀌었으면 발행 리듬도 다시
        if (booted && loaded.isCompleted) {
            checkUpdate(false)
            syncDue()   // 날짜가 바뀌었으면 위젯의 D-n 도 새로
            autoBackup()
            sync.run()   // 화면으로 돌아오면 받기 → 보내기 (웹 visibilitychange)
        }
    }

    // ---------- 기기 간 동기화 (Sync.kt 가 부른다. 받은 글·사진 표시는 updated 를 바꾸지 않고 그대로 저장 = 웹 putLocal) ----------
    val sync: Sync = Sync(this, scope)   // 만들 때 서버 요청에 회원 표(Bearer)를 붙이게 연결
    internal fun syncFind(id: String): Post? = get(id) ?: bin.find { it.id == id }
    internal fun syncAll(): List<Post> = posts + bin
    /** 아직 파일로 안 쓴 타자(0.4초 저장 대기)가 있는 글 — 받은 글로 덮지 않는다 */
    internal fun typing(id: String): Boolean = saveJobs[id]?.isActive == true

    private fun closeIfCur(id: String) { if (curId == id) { voice.leave(); curId = null; sel = null; mSel = null; shipOpen = false; pieceOpen = false } }

    /** 받은 글·충돌 결과 넣기 (같은 id 는 바꾸고, trashed 면 휴지통 쪽). 그 글에서 빠진 사진 파일은 지운다 */
    /**
     * 동기화로 받은 글은 사진 정보만 오고 기기 파일(file)이 비어 있다. 같은 사진 id 를 이 폰의 다른 글(예: [인스타 글 하나 더])이
     * 파일로 갖고 있으면 그 파일을 같이 쓴다 (원본 영상·사진). 없으면 그대로 (릴스는 원본이 없다고 안내). 바뀐 게 없으면 같은 객체
     */
    internal fun heal(p: Post, all: List<Post> = posts + bin): Post {
        if (p.media.none { it.file.isEmpty() }) return p
        val have = all.asSequence().filter { it.id != p.id }.flatMap { it.media }.filter { it.file.isNotEmpty() }.associateBy { it.id }
        val m = p.media.map { m -> if (m.file.isNotEmpty()) m else have[m.id]?.let { h -> m.copy(file = h.file, thumb = m.thumb ?: h.thumb, cp = h.cp, cpo = h.cpo) } ?: m }
        return if (m == p.media) p else p.copy(media = m)
    }

    internal fun syncPut(q: Post, front: Boolean = false) {
        val b = reblur(q)   // 다른 기기의 예전 글이 흐리기 전 사진을 되살리지 않게
        val p = heal(b)
        val old = syncFind(p.id)
        val rest = posts.filter { it.id != p.id }
        bin = bin.filter { it.id != p.id }
        if (p.trashed != null) { posts = rest; bin = bin + p; closeIfCur(p.id) }
        else posts = if (front) listOf(p) + rest else (rest + p).sortedByDescending { it.created }
        syncDue()
        saveNow(p)
        if (b !== q) sync.mark(p)   // 바로잡은 글을 다른 기기에도
        val gone = old?.media.orEmpty().filter { m -> p.media.none { it.id == m.id } }
        if (gone.isNotEmpty()) { val all = posts + bin; scope.launch(disk) { runCatching { repo.deleteMediaFiles(gone, all) } } }
    }

    /** 지금 글에 f 를 적용해 그대로 저장 (updated·동기화 표시는 f 가 정한 대로). 없는 글이면 null */
    internal fun syncUpdate(id: String, f: (Post) -> Post): Post? {
        val i = posts.indexOfFirst { it.id == id }
        val q: Post
        if (i >= 0) { q = f(posts[i]); posts = posts.toMutableList().also { it[i] = q } }
        else {
            val k = bin.indexOfFirst { it.id == id }
            if (k < 0) return null
            q = f(bin[k]); bin = bin.toMutableList().also { it[k] = q }
        }
        saveNow(q)
        return q
    }

    /** 다른 기기에서 지운 글을 이 기기에서도 지운다 (지움 알림은 보내지 않음) */
    internal fun syncDel(id: String) {
        val p = syncFind(id) ?: return
        saveJobs.remove(id)?.cancel()
        reqs.remove(id)
        preparing = preparing - id
        closeIfCur(id)
        posts = posts.filter { it.id != id }
        bin = bin.filter { it.id != id }
        syncDue()
        val all = posts + bin
        scope.launch(disk) {
            runCatching { repo.deletePost(id) }
            if (p.media.isNotEmpty()) runCatching { repo.deleteMediaFiles(p.media, all) }
        }
    }

    /** 다른 계정의 글을 이 기기에서 모두 비운다 (백업 파일을 받은 뒤에만 부른다) */
    internal fun syncWipe() {
        val list = posts + bin
        saveJobs.values.forEach { it.cancel() }
        saveJobs.clear()
        reqs.clear()
        preparing = emptyMap()
        voice.leave(); curId = null; sel = null; mSel = null; shipOpen = false; pieceOpen = false
        posts = emptyList()
        bin = emptyList()
        syncDue()
        scope.launch(disk) { list.forEach { p -> runCatching { repo.deletePost(p.id) }; if (p.media.isNotEmpty()) runCatching { repo.deleteMediaFiles(p.media, emptyList()) } } }
    }

    /** 회원 로그인이 끝나 서버를 쓸 수 있게 됨 → 로그인 화면 닫고 다시 연결 */
    internal fun loggedIn() {
        if (needLogin) { needLogin = false; reconnect() }
    }

    // ---------- 보던 화면 기억 (P1-9) ----------
    // 앱이 정리됐다가 다시 켜져도 보던 글·탭·옮기기 창으로. 그 글이 지워졌으면 목록.
    private var openedByIntent = false

    private fun restoreScreen() {
        if (!openedByIntent && curId == null) {
            prefs.getString("lastPost", null)?.let { id ->
                if (get(id) != null) {
                    open(id)
                    if (prefs.getString("lastTab", null) == "draft") setTab("draft")
                    if (prefs.getBoolean("lastShip", false) && cur?.draft != null) shipOpen = true
                }
            }
        }
        scope.launch {
            snapshotFlow { Triple(curId, tab, shipOpen) }.collect { (id, t, sh) ->
                prefs.edit().putString("lastPost", id).putString("lastTab", t).putBoolean("lastShip", sh).apply()
            }
        }
    }

    /** 알림·위젯에서 연 경우: EXTRA_OPEN = 글 id (빈 값이면 목록), EXTRA_NEW = 새 글 */
    fun openFrom(id: String?, new: Boolean) {
        openedByIntent = true
        scope.launch {
            loaded.await()
            if (new) newPost()
            else if (id != null) {
                shipOpen = false
                open(id.takeIf { get(it) != null })
            }
        }
    }

    // ---------- 앱 안 업데이트 (direct 빌드만, 플레이에서 받은 앱은 플레이가) ----------
    var update: UpdateInfo? by mutableStateOf(null)       // 있으면 목록 맨 위 카드
    var updPct: Int? by mutableStateOf(null)              // 내려받는 중 %
    var updErr: Boolean by mutableStateOf(false)
    var updNote: String? by mutableStateOf(null)          // '이 출처 허용' 안내
    private var updHidden = 0                             // [나중에] 누른 버전 (다음 앱 실행까지)
    var tooOld: Boolean by mutableStateOf(false)          // 서버 minApp 보다 낮은 앱 (F-02) → 업데이트 카드에 한 줄 더
    val canUpdate: Boolean get() = Updater.ON && !fromPlay(app)

    /** manual = ⋮ [업데이트 확인]. 아니면 6시간에 한 번 조용히 (실패해도 아무 말 안 함) */
    fun checkUpdate(manual: Boolean, force: Boolean = false) {
        if (!canUpdate) {
            if (manual) toast("최신 버전이에요 (${BuildConfig.VERSION_NAME})", 4000)
            return
        }
        val last = prefs.getLong("updAt", 0L)
        if (!manual && !force && now() - last < 6 * 3_600_000L) return
        scope.launch {
            val info = try { Updater.fetch() } catch (e: Exception) { null }
            if (info == null) {
                if (manual) toast("업데이트를 확인하지 못했어요. 인터넷을 확인하고 다시 눌러 주세요", 4000)
                return@launch
            }
            prefs.edit().putLong("updAt", now()).apply()
            if (info.code > BuildConfig.VERSION_CODE) {
                if (manual || force) updHidden = 0
                if (info.code != updHidden) update = info
            } else {
                update = null
                if (manual) toast("최신 버전이에요 (${BuildConfig.VERSION_NAME})", 4000)
            }
        }
    }

    fun laterUpdate() {
        updHidden = update?.code ?: 0
        update = null
        updErr = false
        updNote = null
    }

    /** [업데이트]: '이 출처 허용' 확인 → 내려받기(%) → 설치 화면 */
    fun startUpdate() {
        val info = update ?: return
        if (updPct != null) return
        if (!Updater.canInstall(app)) {
            updNote = "먹놀키의 '이 출처 허용'을 켠 뒤 뒤로 돌아와 [업데이트]를 다시 눌러 주세요"
            Updater.openInstallSettings(app)
            return
        }
        updNote = null
        updErr = false
        updPct = 0
        scope.launch {
            try {
                val f = Updater.download(app, info.apk) { v -> scope.launch { if (updPct != null) updPct = v } }
                updPct = null
                Updater.install(app, f)
            } catch (e: Exception) {
                updPct = null
                updErr = true
            }
        }
    }

    // ---------- AI 글 신고 (플레이 'AI 생성 콘텐츠' 정책) ----------
    /** 보내지 못한 신고는 기기에 모아 두고 다음 연결 때 다시 보낸다 */
    fun report(reason: String, note: String) {
        val p = cur ?: return
        val d = p.draft ?: return
        val body = JSONObject().put("reason", reason).put("note", Rules.jsTrim(note))
            .put("kind", if (d.reels) "reels" else "blog")
        scope.launch {
            body.put("excerpt", (if (d.reels) RulesJs.exportCaption(d, igUser) else RulesJs.exportText(d)).take(500))
            try {
                api.call("/api/report", body)
                toast("신고했어요. 고마워요", 4000)
            } catch (e: Exception) {
                if ((e as? ApiError)?.status == 401) needLogin = true
                val a = try { JSONArray(prefs.getString("reports", null) ?: "[]") } catch (x: Exception) { JSONArray() }
                a.put(body)
                prefs.edit().putString("reports", a.toString()).apply()
                toast("신고를 저장했어요. 연결되면 보낼게요", 4000)
            }
        }
    }

    private fun flushReports() {
        val text = prefs.getString("reports", null) ?: return
        scope.launch {
            val a = try { JSONArray(text) } catch (e: Exception) { JSONArray() }
            val left = JSONArray()
            for (k in 0 until a.length()) {
                val b = a.optJSONObject(k) ?: continue
                try { api.call("/api/report", b) } catch (e: Exception) { left.put(b) }
            }
            if (left.length() == 0) prefs.edit().remove("reports").apply()
            else prefs.edit().putString("reports", left.toString()).apply()
        }
    }

    /** ⋮ [개인정보 처리방침] */
    fun openPrivacy() = openUrl(api.base + "/static/privacy.html")

    // ---------- 인스타 릴스 바로 올리기 (인스타자동등록안_V01.md, 웹 igSetup·igReview·igPost 와 같게) ----------
    // 토큰은 이 기기 설정값에만 둔다. 60일짜리라 7일마다 서버를 거쳐 연장. 사람이 영상·캡션을 보고 체크해야 올라간다.
    var igUser: String by mutableStateOf(prefs.getString("igUser", null) ?: "")
    // ---------- 내 말투 배우기 (웹 myStyle·myStyleSave): 예전 블로그 글 → 서버가 말투만 뽑음 → prefs "myStyle" (백업에는 안 넣음) ----------
    var myStyle: String by mutableStateOf(prefs.getString("myStyle", null) ?: "")
    var myStyleOpen: Boolean by mutableStateOf(false)
    var myStyleBusy: Boolean by mutableStateOf(false)
    var myStyleErr: String? by mutableStateOf(null)   // 창 안 빨간 글 (스낵바는 대화창 뒤에 가려지므로 함께 보여 줌)

    fun myStyleSave(raw: String) {
        if (myStyleBusy) return
        val text = Rules.jsTrim(raw)
        if (text.length < 300) {
            myStyleErr = "글을 300자 넘게 붙여넣어 주세요 (글 2~3개면 더 정확해요)"
            toast(myStyleErr!!, 4000)
            return
        }
        myStyleErr = null
        myStyleBusy = true
        scope.launch {
            try {
                val r = api.call("/api/mystyle", JSONObject().put("text", text))
                myStyle = r.str("style")
                prefs.edit().putString("myStyle", myStyle).apply()
                myStyleOpen = false
                toast("내 말투를 배웠어요 · 다음 블로그 초안부터 이렇게 써요", 5000)
            } catch (e: Exception) {
                if ((e as? ApiError)?.status == 401) needLogin = true
                myStyleErr = e.message ?: "말투를 배우지 못했어요"
                toast(myStyleErr!!, 6000)
            } finally {
                myStyleBusy = false
            }
        }
    }

    fun myStyleOff() {
        myStyle = ""
        prefs.edit().remove("myStyle").apply()
        myStyleOpen = false
        toast("배운 말투를 지웠어요")
    }

    var igSetupOpen: Boolean by mutableStateOf(false)
    var igVideo: File? by mutableStateOf(null)        // 있으면 '올리기 전에 확인' 창이 열린다
    var igMsg: String? by mutableStateOf(null)        // 올리는 중 진행 문구 (있는 동안 버튼 막음)
    var igErr: String? by mutableStateOf(null)        // 연결·올리기 실패 이유 (창 안 빨간 글. 창이 닫히면 비움)
    private var igCache: File? = null                  // 마지막으로 만든 릴스 영상 (초안이 그대로면 다시 씀)
    private var igKey = ""
    var igNote = ""                                    // 만들며 알릴 것 (멈춘 그림·720). 알림은 확인 창 뒤에 가려져 창 안에 보인다
        private set
    private var igVideoKey = ""                        // igVideo 를 만든 글 (igKeyOf)
    /** 확인 창의 영상이 지금 보는 글의 지금 초안·사진(얼굴 흐리게 포함)·음악으로 만든 것인가. 아니면 올리지 않는다 — 앞 글 영상이 이 글 캡션·광고 표시로 올라가던 것 (평가 V04 P0-1) */
    fun igMine(p: Post) = igVideo != null && igVideoKey == igKeyOf(p)
    /** 확인 창은 같은 글이면 그린다 (초안·사진만 바뀌었으면 [올리기] 때 igMine 이 막고 이유를 알림) */
    fun igHere(p: Post) = igVideoKey.startsWith("${p.id}:")
    internal fun igShow(f: File, key: String) { igVideoKey = key; igVideo = f }
    private fun igKeyOf(p: Post) = "${p.id}:${p.draft.hashCode()}:${p.media.map { it.id to it.file }.hashCode()}:${musicOf(p)}:${voice.file(p)?.let { it.name + it.lastModified() } ?: voice.who(p)}"   // 사진을 바꿔 끼우거나 얼굴을 흐리게 해도 새로 만들게 (사본 올림 표시 vr 같은 것은 빼고)
    private fun igKeep(f: File, key: String) {
        igCache?.takeIf { it != f && it != igVideo }?.let { runCatching { it.delete() } }
        igCache = f
        igKey = key
        igNote = Reel.note
    }
    val igOn: Boolean get() = igUser.isNotEmpty()

    fun igConnect(token: String) {
        val t = token.trim()
        if (t.isEmpty()) { igErr = "토큰을 붙여넣어 주세요"; return }   // 스낵바는 대화창 뒤에 가려지므로 창 안 빨간 글로 (W11)
        igErr = null
        scope.launch {
            try {
                val r = api.call("/api/ig/me", JSONObject().put("token", t))
                val type = r.str("type")
                if (type.isNotEmpty() && !Regex("BUSINESS|CREATOR", RegexOption.IGNORE_CASE).containsMatchIn(type))
                    throw ApiError(400, "개인 계정이에요. 인스타 설정에서 프로페셔널 계정(크리에이터)으로 바꿔 주세요")
                api.secret.put("igToken", t)   // 토큰은 키 저장소로 암호화
                prefs.edit().putString("igUser", r.str("username")).putString("igAt", now().toString()).apply()
                igUser = r.str("username")
                keepFollowers(r.numOrNull("followers")?.toLong())   // 평가 V02 3단계: 팔로워 수 자동
                igSetupOpen = false
                // 붙여넣은 토큰이 클립보드에 남아 있으면 지울지 묻는다 (다른 앱이 읽지 않게)
                if (clipText()?.trim() == t) toast("@${igUser} 계정을 연결했어요 · 클립보드에 토큰이 남아 있어요. 지울까요?", 10000, "지우기") { clearClip() }
                else toast("@${igUser} 계정을 연결했어요", 4000)
            } catch (e: Exception) {
                igErr = e.message ?: "연결하지 못했어요"
                toast(igErr!!, 6000)
            }
        }
    }

    fun igOff() {
        api.secret.remove("igToken")
        prefs.edit().remove("igUser").remove("igAt").apply()
        igUser = ""
        igSetupOpen = false
        toast("인스타 연결을 끊었어요")
    }

    /** 앱을 켤 때: 연결한 지 7일 넘었으면 토큰 연장 (실패해도 조용히, 올릴 때 다시 안내).
     *  7일이 안 됐어도 오늘 팔로워 수가 없으면 하루 한 번 받는다 (연장 없이, 웹 igRefresh. 평가 V04 주별 팔로워) */
    fun igRefresh() {
        val token = api.secret.get("igToken") ?: return
        val old = now() - (prefs.getString("igAt", null)?.toLongOrNull() ?: 0L) >= 7 * 86_400_000L
        val day = Rules.kst(System.currentTimeMillis())
        if (igAsked == day || (!old || token.startsWith("EAA")) && !monthExtra(day.take(7))[Rules.followKey(day.takeLast(2).toInt())].isNullOrEmpty()) return
        igAsked = day
        scope.launch {
            runCatching {
                val r = api.call("/api/ig/me", JSONObject().put("token", token).put("refresh", old))
                if (api.secret.get("igToken") != token) return@launch   // 기다리는 동안 연결을 끊었거나 계정을 바꿈
                keepFollowers(r.numOrNull("followers")?.toLong())
                val e = prefs.edit().putString("igUser", r.str("username"))
                r.strOrNull("token")?.takeIf { it.isNotEmpty() }?.let { if (api.secret.put("igToken", it)) e.putString("igAt", now().toString()) }
                e.apply()
            }.onFailure { igAsked = "" }
        }
    }
    private var igAsked = ""   // 오늘 이미 물어봤으면 그날 (화면을 켤 때마다 묻지 않게)

    /** [확인하고 바로 올리기]: 영상을 만들어(초안이 그대로면 만든 것 재사용) 확인 창을 연다 */
    fun igReview() {
        if (reelProgress != null) return
        if (igMsg != null) { toast("다른 릴스를 보내는 중이에요 · 잠시 뒤 눌러 주세요", 4000); return }
        val p = cur ?: return
        if (p.draft == null) return
        val key = igKeyOf(p)
        igCache?.takeIf { igKey == key && it.exists() }?.let { igShow(it, key); return }
        toast("올릴 영상을 만드는 중이에요 · 다른 앱을 봐도 이어서 만들어요", 60000)
        shipErr = shipErr - "ig"
        reelProgress = 0f
        var lastPct = -1
        scope.launch {
            try {
                sync.pauseVid()
                val q = voice.ready(p)   // 음성을 골랐는데 아직 없으면 먼저 만든다
                val key = igKeyOf(q)     // 만들기 전의 열쇠: 만드는 중 다시 녹음하면 이 영상은 예전 것이 된다
                val f = Reel.makeMp4(app, q.copy(music = musicOf(q)), voice = voice.file(q)) { v ->
                    val pct = (v * 100).toInt()
                    if (pct != lastPct) {
                        lastPct = pct
                        scope.launch { if (reelProgress != null) reelProgress = v.coerceIn(0f, 1f) }
                    }
                }
                igKeep(f, key)
                val here = cur
                if (here != null && key == igKeyOf(here)) {
                    igShow(f, key)
                    toast("영상을 만들었어요" + Reel.note.ifEmpty { " · 확인해 주세요" }, if (Reel.note.isEmpty()) 2600 else 6000)
                } else toast((if (here?.id == p.id) "만드는 동안 글이 바뀌었어요" else "${Rules.titleOf(p)} 영상을 만들었어요") + " · 그 글의 올리기 창에서 다시 눌러 주세요", 8000)   // 다른 글을 보는 중이면 창을 띄우지 않음 (평가 V04 P0-1)
            } catch (e: Exception) {
                val msg = (e as? ReelError)?.message ?: "영상 만들기가 멈췄어요. 한 번 더 눌러 주세요"
                toast(msg, 6000)
                if (curId == p.id) shipErr = shipErr + ("ig" to msg)
            } finally {
                reelProgress = null
            }
        }
    }

    /** 확인 창 닫기 (영상 파일은 다시 열 때 쓰려고 남겨 둔다) */
    fun igClose() {
        if (igMsg == null) igVideo = null
    }

    /** 확인 창의 [인스타에 올리기] (체크한 뒤에만 불림) */
    fun igPost() {
        val p = cur ?: return
        val d = p.draft ?: return
        val f = igVideo ?: return
        if (!igMine(p)) { igClose(); toast("글이 바뀌어서 올리지 않았어요 · [확인하고 바로 올리기]를 다시 눌러 주세요", 7000); return }
        val token = api.secret.get("igToken")
        if (token == null) { igSetupOpen = true; return }
        if (igMsg != null) return
        if (p.igJob != null) { igErr = "이 릴스는 지금 올리는 중이에요 · 끝나면 알려 드릴게요"; toast(igErr!!, 5000); return }
        igErr = null
        igMsg = "영상을 서버로 보내는 중이에요…"
        scope.launch {
            try {
                val fields = mapOf(
                    "token" to token, "caption" to RulesJs.exportCaption(d, igUser),
                    "ad" to if (d.notice.any { it.startsWith("[광고]") }) "1" else "0",
                    "keep" to "1",   // 앱이 만든 고정 30fps H.264 는 서버가 다시 압축하지 않고 그대로 (화질 회의)
                    "thumb" to Reel.coverMs(d).toString(),   // 표지 = 대표 사진(best) 장면 가운데, 없으면 첫 장면 가운데 (ms)
                )
                val jid = api.upload("/api/ig/reel", fields, "video", f, "video/mp4").str("job")
                edit(p.id) { it.copy(igJob = IgJob(jid, now())) }   // 영상은 서버에 있으니 나머지(1~3분)는 뒤에서 기다린다
                igMsg = null
                igVideo = null
                shipErr = shipErr - "ig"
                toast("인스타에 올리는 중이에요 (보통 1~3분) · 다른 글을 써도 돼요. 끝나면 알려 드릴게요", 7000)
                igWatch(p.id)
            } catch (e: Exception) {
                if ((e as? ApiError)?.status == 401) needLogin = true
                val msg = (e as? ApiError)?.message ?: "인터넷이 끊겼어요. 연결을 확인하고 다시 눌러 주세요."
                if (curId == p.id) {
                    igErr = msg
                    shipErr = shipErr + ("ig" to "인스타에 올리지 못했어요: $msg")
                }
                toast(if (curId == p.id) msg else "'${Rules.titleOf(p)}' 릴스: $msg", 7000)   // 다른 글 창에 이 글의 실패가 보이지 않게
                igMsg = null
            }
        }
    }

    /** 올리기 작업이 끝날 때까지 뒤에서 확인 (웹 igWatch, 앱을 다시 켜도 이어서) */
    private fun igWatch(id: String) {
        if (get(id)?.igJob == null || !igWatching.add(id)) return
        scope.launch {
            try {
                while (true) {
                    delay(3000)
                    val job = get(id)?.igJob ?: break
                    val s = try {
                        api.call("/api/job/" + job.id)
                    } catch (e: Exception) {
                        val st = (e as? ApiError)?.status ?: 0
                        if (st == 401) { needLogin = true; break }   // 로그인 뒤 pollAll 이 다시 부른다
                        if (st == 404 || now() - job.at > 15 * 60_000L) JSONObject().put("status", "lost")
                        else continue   // 잠깐 끊김 → 계속 기다림
                    }
                    val status = s.str("status")
                    if (status == "run") continue
                    val r = s.obj("result")
                    val p = edit(id) {
                        if (status != "done") it.copy(igJob = null)
                        else it.copy(igJob = null, url = r?.str("url").orEmpty().ifEmpty { it.url }, doneAt = it.doneAt ?: now(),
                            igPosted = r?.opt("id")?.takeIf { v -> v != JSONObject.NULL }?.toString() ?: it.igPosted)
                    } ?: break
                    if (status == "done" && igVideo == null && igKey.startsWith("$id:")) { igCache?.let { runCatching { it.delete() } }; igCache = null }
                    val name = p.i("대상").let { if (it.isNotEmpty()) "'$it' " else "" }
                    val paid = (p.draft?.notice?.isNotEmpty() == true) && p.i("유형") != "쿠팡"
                    when {
                        status == "lost" -> toast("${name}릴스 결과를 받지 못했어요 · 올리기 창 ⑤의 [올라갔는지 확인]을 눌러 주세요", 9000)
                        status != "done" -> toast("${name}릴스를 올리지 못했어요: ${s.str("error")}", 9000)
                        r?.bool("already") == true -> toast("${name}릴스는 이미 올라가 있어서 다시 올리지 않았어요 · 게시 완료로 표시했어요", 6000)
                        else -> toast("@${r?.str("username").orEmpty()}에 ${name}릴스를 올렸어요${if (paid) " · 인스타 앱에서 유료 파트너십 레이블을 켜 주세요" else ""}", 9000)
                    }
                    break
                }
            } finally {
                igWatching.remove(id)
            }
        }
    }

    /** [올라갔는지 확인] (B-05): 올리기가 끊겼을 때 최근 게시물에 같은 캡션이 있는지 */
    var igChecking: Boolean by mutableStateOf(false)
    fun igCheck() {
        val p = cur ?: return
        val d = p.draft ?: return
        val token = api.secret.get("igToken") ?: run { igSetupOpen = true; return }
        if (igChecking) return
        igChecking = true
        scope.launch {
            try {
                val r = api.call("/api/ig/check", JSONObject().put("token", token).put("caption", RulesJs.exportCaption(d, igUser)))
                val f = r.obj("found")
                if (f == null) toast("최근 게시물에 이 릴스가 없어요. 아직 처리 중이면 1~2분 뒤 다시 확인해 주세요", 6000)
                else {
                    val mid = f.opt("id")?.takeIf { it != JSONObject.NULL }?.toString()
                    edit(p.id) { it.copy(url = f.str("url").ifEmpty { it.url }, igPosted = mid ?: it.igPosted, doneAt = it.doneAt ?: now()) }
                    if (igMsg == null) igVideo = null
                    toast("올라가 있어요 · 게시 완료로 표시했어요", 5000)
                }
            } catch (e: Exception) {
                if ((e as? ApiError)?.status == 401) needLogin = true
                toast(errText(e), 6000)
            } finally {
                igChecking = false
            }
        }
    }

    /** 성과를 20개씩 불러와 글에 적는다 (웹 igFetch). 링크만 있는 글은 서버가 게시물 번호를 찾아 준다 → (불러온 수, 못 불러온 까닭) */
    private suspend fun igFetch(token: String, list: List<Post>): Pair<Int, String> {
        var n = 0
        var err = ""
        for (part in list.chunked(20)) {
            val r = api.call("/api/ig/insights", JSONObject().put("token", token).put("ids", JSONArray(part.mapNotNull { it.igPosted }))
                .put("urls", JSONArray(part.filter { it.igPosted == null }.map { it.url })))
            for (x in part) {
                val id = x.igPosted ?: r.obj("found")?.strOrNull(x.url)
                val m = id?.let { r.obj("insights")?.obj(it) }
                if (m == null) {
                    if (err.isEmpty()) err = "@$igUser 계정에서 이 게시물을 못 찾았어요. 릴스의 [⋯] → [링크 복사]로 가져온 주소인지 확인해 주세요"
                    continue
                }
                val bad = m.strOrNull("error")
                if (bad != null) err = "$bad (토큰을 만들 때 인사이트 권한도 체크해야 해요)" else n++
                fun v(k: String) = m.numOrNull(k)?.toLong()
                edit(x.id) {
                    if (it.url != x.url) it   // 기다리는 동안 주소를 바꿨으면 예전 게시물 성과를 적지 않는다
                    else if (bad != null) it.copy(igPosted = id)
                    else it.copy(igPosted = id, stats = Stats(views = v("views") ?: it.stats?.views, at = now(), reach = v("reach"), saved = v("saved"), shares = v("shares"),
                        watch = m.numOrNull("ig_reels_avg_watch_time")?.let { w -> Math.round(w / 100) / 10.0 }))
                }
            }
        }
        return n to err
    }

    /** [인스타 성과 불러오기] (R-04): 조회·도달·저장·보내기·평균 시청 */
    fun igStats() {
        val p = cur ?: return
        val token = api.secret.get("igToken") ?: run { igSetupOpen = true; return }
        if (igStatsBusy) return
        igStatsBusy = true
        scope.launch {
            try {
                val (n, err) = igFetch(token, listOf(p))
                if (n > 0) toast("인스타 성과를 불러왔어요") else toast(err, 7000)
            } catch (e: Exception) {
                if ((e as? ApiError)?.status == 401) needLogin = true
                toast(errText(e), 7000)
            } finally {
                igStatsBusy = false
            }
        }
    }

    /** 성과 보기 [릴스 성과 모두 불러오기] (평가 V02 3단계, 웹 igStatsAll): 인스타에 올린 글을 20개씩 */
    var igStatsBusy: Boolean by mutableStateOf(false)
    val canStatsAll: Boolean get() = igOn && posts.any { Rules.igHas(it) }
    fun igStatsAll() {
        if (igStatsBusy) return
        val token = api.secret.get("igToken") ?: run { igSetupOpen = true; return }
        val list = posts.filter { Rules.igHas(it) }
        igStatsBusy = true
        scope.launch {
            try {
                val (n, err) = igFetch(token, list)
                toast(if (n > 0) "릴스 ${n}편의 성과를 불러왔어요${if (err.isNotEmpty()) " (일부는 못 불러왔어요)" else ""}" else err, 6000)
            } catch (e: Exception) {
                if ((e as? ApiError)?.status == 401) needLogin = true
                toast(errText(e), 7000)
            } finally {
                igStatsBusy = false
            }
        }
    }

}
