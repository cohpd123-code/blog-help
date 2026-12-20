package com.blogdoumi.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.blogdoumi.app.data.Json
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.model.RulesJs
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

// 동기화 시험 5개 (평가보고서 V02 2단계): Sync.takeRow 와 같은 길 = 안드로이드 글(Json) → rules.js syncMerge/syncConflict → 다시 안드로이드 글.
// 서버(수파베이스) 없이 받은 줄(row)을 손으로 만들어 넣는다. 규칙 자체 정답은 RulesJsTest.syncCases(golden).
@RunWith(AndroidJUnit4::class)
class SyncFlowTest {
    companion object {
        @BeforeClass @JvmStatic fun boot() {
            val ins = InstrumentationRegistry.getInstrumentation()
            ins.runOnMainSync { RulesJs.start(ins.targetContext) }
            assertNotNull("규칙 엔진이 안 켜짐", runBlocking { RulesJs.call("categoryOf", JSONObject()) })
        }
    }

    private fun js(name: String, vararg a: Any?): JSONObject =
        JSONObject(runBlocking { RulesJs.call(name, *a) }.also { assertNotNull("$name 가 JS 에서 실패", it) }!!)

    private fun sig(p: Post): String = JSONTokener(runBlocking { RulesJs.call("syncSig", Json.postToJson(p)) }!!).nextValue() as String

    private fun raw(id: String, title: String, extra: JSONObject.() -> Unit = {}) = JSONObject().put("id", id).put("created", 1L).put("updated", 2L)
        .put("media", org.json.JSONArray()).put("info", JSONObject().put("채널", "블로그").put("대상", "견본 가게"))
        .put("draft", JSONObject().put("title", title).put("blocks", org.json.JSONArray()).put("model", "gemini-x").put("see", org.json.JSONArray().put("창가 자리")))
        .apply(extra)

    /** 다른 기기(같은 안드로이드 앱)가 올린 글 한 줄: data = 앱이 저장하는 모양의 백업 글 */
    private fun row(id: String, rev: Long, title: String, extra: JSONObject.() -> Unit = {}) = JSONObject()
        .put("id", id).put("rev", rev).put("deleted", false).put("synced_at", "2026-12-20T01:00:00Z")
        .put("data", Json.postToJson(Json.postFromJson(raw(id, title, extra))!!, backup = true))

    private fun local(id: String, rev: Long, title: String, dirty: Boolean = false): Post {
        val p = Json.postFromJson(raw(id, title))!!
        return p.copy(syncRev = rev, syncDirty = dirty).let { it.copy(syncSig = sig(it)) }
    }

    /** 1. 처음 보는 글을 받으면 그대로 넣고, 웹이 새로 더한 칸(초안 model·see, 글 monthly 같은 칸)이 안드로이드를 거쳐도 남는다 */
    @Test fun newPostKeepsUnknownFields() {
        val r = js("syncMerge", null, row("s1", 3, "새 글") { put("future", JSONObject().put("a", 1)) })
        assertEquals("put", r.getString("op"))
        val p = Json.postFromJson(r.getJSONObject("post"))!!
        assertEquals(3L, p.syncRev)
        assertFalse(p.syncDirty)
        assertEquals("새 글", p.draft?.title)
        val back = Json.postToJson(p)
        assertEquals(1, back.getJSONObject("future").getInt("a"))
        assertEquals("gemini-x", back.getJSONObject("draft").getString("model"))
        assertEquals("창가 자리", back.getJSONObject("draft").getJSONArray("see").getString(0))
        assertEquals(r.getJSONObject("post").getString("syncSig"), sig(p))   // 저장 모양 그대로 → 다음 저장 때 '고친 글'로 다시 올리지 않는다
    }

    /** 2. 이미 같은 판(rev)이면 건너뛴다 (2분 겹쳐 받기에서 같은 줄이 또 와도 아무 일 없음) */
    @Test fun sameRevSkips() {
        assertEquals("skip", js("syncMerge", Json.postToJson(local("s2", 5, "그대로")), row("s2", 5, "그대로")).getString("op"))
    }

    /** 3. 이 기기에서 고친 글이 아직 안 올라갔으면 받은 것으로 덮지 않고 먼저 보낸다 */
    @Test fun dirtyLocalPushesFirst() {
        assertEquals("push", js("syncMerge", Json.postToJson(local("s3", 5, "내가 고침", dirty = true)), row("s3", 6, "다른 기기")).getString("op"))
    }

    /** 4. 다른 기기에서 지운 글: 이 기기에 있으면 지우고, 없으면 건너뛴다 */
    @Test fun deletedRowRemoves() {
        val del = row("s4", 7, "").put("deleted", true)
        assertEquals("del", js("syncMerge", Json.postToJson(local("s4", 6, "지울 글")), del).getString("op"))
        assertEquals("skip", js("syncMerge", null, del).getString("op"))
    }

    /** 5. 보낸 수정이 거절됨(충돌): 서버 글이 이기고, 이 기기 글은 '(이 기기 사본)' 새 글로 남아 다음에 올라간다 */
    @Test fun conflictMakesCopy() {
        val mine = local("s5", 5, "내 제목", dirty = true)
        val r = js("syncConflict", Json.postToJson(mine), row("s5", 6, "다른 기기 제목"), "s5copy")
        val keep = Json.postFromJson(r.getJSONObject("keep"))!!
        val copy = Json.postFromJson(r.getJSONObject("copy"))!!
        assertEquals("다른 기기 제목", keep.draft?.title)
        assertEquals(6L, keep.syncRev)
        assertEquals("s5copy", copy.id)
        assertTrue(copy.draft!!.title.endsWith(" (이 기기 사본)"))
        assertTrue(copy.i("대상").endsWith(" (이 기기 사본)"))
        assertTrue(copy.syncDirty)
        assertEquals(0L, copy.syncRev)
        // 내용이 같으면 사본 없이 판 번호만 맞춘다
        val same = js("syncConflict", Json.postToJson(local("s5", 5, "같은 제목", dirty = true)), row("s5", 6, "같은 제목"), "x")
        assertTrue(same.isNull("copy"))
    }
}
