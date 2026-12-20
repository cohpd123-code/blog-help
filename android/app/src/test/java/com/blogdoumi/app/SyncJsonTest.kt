package com.blogdoumi.app

import com.blogdoumi.app.data.Json
import com.blogdoumi.app.model.Block
import com.blogdoumi.app.model.DMedia
import com.blogdoumi.app.model.Draft
import com.blogdoumi.app.model.Media
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.model.Rules
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 동기화 칸이 앱 저장(JSON)에서 빠지지 않는지. 규칙 자체(syncMerge 등)는 rules.js 라 가상 폰 RulesJsTest.syncCases 에서 golden 비교 */
class SyncJsonTest {
    private val expected = JSONObject(String(javaClass.classLoader!!.getResourceAsStream("golden/expected.json")!!.readBytes(), Charsets.UTF_8))
    private val cases: JSONArray = expected.getJSONObject("sync").getJSONArray("cases")

    /** golden 의 글 인자들 (id·info 가 있는 객체) */
    private fun postArgs(): List<JSONObject> = (0 until cases.length()).flatMap { i ->
        val a = cases.getJSONObject(i).getJSONArray("args")
        (0 until a.length()).mapNotNull { a.opt(it) as? JSONObject }.filter { it.has("id") && it.has("info") }
    }

    @Test fun syncFieldsSurviveRoundTrip() {
        val list = postArgs()
        assertTrue(list.isNotEmpty())
        for (o in list) {
            val p = Json.postFromJson(o)!!
            val back = Json.postToJson(p)
            if (o.has("syncRev")) assertEquals(o.getLong("syncRev"), back.getLong("syncRev"))
            if (o.has("syncDirty")) assertEquals(o.getBoolean("syncDirty"), back.getBoolean("syncDirty"))
            if (o.has("syncSig")) assertEquals(o.getString("syncSig"), back.getString("syncSig"))
            val om = o.optJSONArray("media") ?: JSONArray()
            val bm = back.getJSONArray("media")
            for (k in 0 until om.length()) {
                val a = om.getJSONObject(k)
                val b = (0 until bm.length()).map { bm.getJSONObject(it) }.first { it.getString("id") == a.getString("id") }
                for (key in listOf("remote", "th", "w", "h")) if (a.has(key)) assertEquals("$key", a.get(key).toString(), b.get(key).toString())
                for (key in listOf("remote", "th")) if (!a.has(key)) assertFalse("$key 는 참일 때만", b.has(key))
            }
        }
    }

    @Test fun backupHasNoSyncFields() {
        val p = Json.postFromJson(postArgs().first())!!.copy(syncRev = 7, syncDirty = true, syncSig = "x")
        val b = Json.postToJson(p, backup = true)
        for (k in listOf("syncRev", "syncDirty", "syncSig")) assertFalse(k, b.has(k))
    }

    @Test fun restoredPostsAreSentAgain() {   // 웹 restore: syncDirty = true, syncRev = 기기에 있던 값
        val p = Json.postFromJson(postArgs().first())!!.copy(updated = 10, syncRev = 5, syncDirty = false, syncSig = "s")
        val newer = p.copy(updated = 20)
        val text = Json.backupText(listOf(newer))
        val r = Json.mergeBackup(text, listOf(p)).changed.single()
        assertEquals(5L, r.syncRev)
        assertTrue(r.syncDirty)
        val fresh = Json.mergeBackup(text, emptyList()).changed.single()
        assertEquals(0L, fresh.syncRev)
        assertTrue(fresh.syncDirty)
    }

    @Test fun photoIdAndErrorText() {
        assertTrue(Sync.ID.matches("mk1a2b3c4d"))
        assertTrue(Sync.ID.matches("a_b-C9"))
        for (bad in listOf("", "../x", "a/b", "a.jpg", "가", "x".repeat(65))) assertFalse(bad, Sync.ID.matches(bad))
        assertEquals("이메일이나 비밀번호가 맞지 않아요", Sync.errText(JSONObject().put("error_code", "invalid_credentials").put("msg", "Invalid login credentials"), 400))
        assertEquals("이미 가입한 이메일이에요. 로그인해 주세요", Sync.errText(JSONObject().put("error_code", "user_already_exists"), 422))
        assertEquals("내 글 보관함(50MB)이 가득 찼어요. 오래된 글을 백업 받고 지워 주세요", Sync.errText(JSONObject().put("message", "quota"), 400))
        assertEquals("내 사진·영상 보관함(300MB)이 가득 찼어요. 오래된 글을 지우면 비워져요", Sync.errText(JSONObject().put("message", "new row violates row-level security policy"), 403))
        assertEquals("요청이 많아요. 잠시 뒤 다시 해 주세요", Sync.errText(null, 429))
        assertEquals("동기화 서버 오류(500)예요. 잠시 뒤 다시 해 주세요", Sync.errText(null, 500))
    }

    /** 서버가 준 sync.url 은 우리 수파베이스만 (악성 서버로 바꿔도 비밀번호가 다른 곳으로 가지 않게) */
    @Test fun supabaseUrlPinned() {
        assertEquals(Sync.SB_URL, Sync.sbUrl("https://blvydacsogfiektodsql.supabase.co"))
        assertEquals(Sync.SB_URL, Sync.sbUrl("https://blvydacsogfiektodsql.supabase.co/"))
        for (bad in listOf(null, "", "http://blvydacsogfiektodsql.supabase.co", "https://evil.supabase.co", "https://blvydacsogfiektodsql.supabase.co.evil.com",
            "https://blvydacsogfiektodsql.supabase.co:8443", "https://blvydacsogfiektodsql.supabase.co/x", "https://BLVYDACSOGFIEKTODSQL.supabase.co"))
            assertEquals("$bad", null, Sync.sbUrl(bad))
    }

    // 영상 사본 칸 (영상공유설계안_V01): vr·vo 는 동기화, cp·cpo·noUpV·vdur 는 기기에만. 저장 왕복에서 빠지지 않고, 거짓·없음은 키도 없음 (웹과 같게)
    @Test fun videoCopyFieldsRoundTrip() {
        val m = Media("v1", "VID_v1.mp4", "영상", "", "media/v1_cp.mp4", null, vr = true, vo = 11.5, cp = true, cpo = 11.5, noUpV = true, vdur = 95.2)
        val o = Json.postToJson(Post("p1", 1, 2, media = listOf(m))).getJSONArray("media").getJSONObject(0)
        assertEquals(true, o.get("vr")); assertEquals(11.5, o.getDouble("vo"), 0.0); assertEquals(true, o.get("cp"))
        assertEquals(11.5, o.getDouble("cpo"), 0.0); assertEquals(true, o.get("noUpV")); assertEquals(95.2, o.getDouble("vdur"), 0.0)
        val back = Json.postFromJson(Json.postToJson(Post("p1", 1, 2, info = mapOf("대상" to "x"), media = listOf(m))))!!.media[0]
        assertEquals(m, back)
        assertEquals(11.5, back.off, 0.0)
        val plain = Json.postToJson(Post("p1", 1, 2, media = listOf(m.copy(vr = false, vo = null, cp = false, cpo = null, noUpV = false, vdur = null)))).getJSONArray("media").getJSONObject(0)
        for (k in listOf("vr", "vo", "cp", "cpo", "noUpV", "vdur")) assertFalse(k, plain.has(k))
        assertEquals(0.0, m.copy(cp = false).off, 0.0)   // 원본은 당기지 않음
    }

    @Test fun vidFrom() {   // 웹 vidFrom: 이 영상을 쓰는 장면 시작점 최솟값 − 1, 0 이상. 안 쓰면 0
        val m = Media("v1", "a.mp4", "영상", "", "f", null)
        val d = Draft(media = listOf(DMedia("p0", "사진"), DMedia("v1", "영상")), blocks = listOf(
            Block(2, start = 40.0), Block(1, start = 3.0), Block(2, start = 12.5), Block(null)))
        assertEquals(11.5, Rules.vidFrom(Post("p", 1, 1, draft = d), m), 0.0)
        assertEquals(0.0, Rules.vidFrom(Post("p", 1, 1, draft = d.copy(blocks = listOf(Block(2, start = 0.5)))), m), 0.0)
        assertEquals(0.0, Rules.vidFrom(Post("p", 1, 1, draft = d.copy(blocks = listOf(Block(2)))), m), 0.0)   // 시작점 없음 = 0
        assertEquals(0.0, Rules.vidFrom(Post("p", 1, 1, draft = d.copy(blocks = listOf(Block(1, start = 9.0)))), m), 0.0)   // 다른 사진만
        assertEquals(0.0, Rules.vidFrom(Post("p", 1, 1), m), 0.0)
    }
}
