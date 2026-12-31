package com.blogdoumi.app

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.blogdoumi.app.media.Reel
import com.blogdoumi.app.media.ReelError
import com.blogdoumi.app.media.Sound
import com.blogdoumi.app.media.Voice
import com.blogdoumi.app.model.*
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.math.sin
import kotlin.math.sqrt

// 릴스 음성 (웹 s26 과 같은 뜻): 처음엔 없음 → 여성 고르고 만들기 → 문장 고치면 다시 → 영상에 소리 → 한도 → 녹음 창. 화면은 files/voice_*.png
@RunWith(AndroidJUnit4::class)
class VoiceFlowTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val ctx = ins.targetContext
    @Volatile private var full = false
    @Volatile private var ask = JSONObject()

    /** 장면마다 시작 0.1초 뒤 1초 소리 */
    private fun tone(secs: List<Double>): ByteArray {
        val x = ShortArray((secs.sum() * Sound.RATE).toInt()); var at = 0.0
        for (s in secs) { for (i in 0 until Sound.RATE) { val k = ((at + .1) * Sound.RATE).toInt() + i; if (k < x.size) x[k] = (9000 * sin(i * .06)).toInt().toShort() }; at += s }
        val f = File(ctx.cacheDir, "vt.m4a"); Voice.save(x, f); return f.readBytes().also { f.delete() }
    }
    private fun serve(s: ServerSocket) = thread(isDaemon = true) {
        while (!s.isClosed) try {
            s.accept().use { c ->
                val i = c.getInputStream(); val head = StringBuilder()
                while (!head.endsWith("\r\n\r\n")) { val b = i.read(); if (b < 0) break; head.append(b.toChar()) }
                val len = Regex("(?i)content-length: (\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
                val body = ByteArray(len); var at = 0
                while (at < len) { val k = i.read(body, at, len - at); if (k < 0) break; at += k }
                var out = "{}"
                val line = head.lineSequence().first()
                if ("/api/voice" in line) { ask = JSONObject(String(body)); out = "{\"job\":\"J\"}" }
                if ("/api/job/J" in line) {
                    val d = ask.getJSONObject("draft").getJSONArray("blocks"); val given = ask.getJSONArray("say")
                    val secs = (0 until d.length()).map { d.getJSONObject(it).getDouble("sec") } + 2.8
                    val r = JSONObject().put("say", JSONArray(secs.indices.map { if (it < given.length() && !given.isNull(it)) given.getString(it) else "${it + 1}번 장면을 읽어요" }))
                    if (ask.getString("who").isNotEmpty() && (0 until r.getJSONArray("say").length()).any { r.getJSONArray("say").getString(it).isNotEmpty() }) { if (full) r.put("limit", true) else r.put("audio", Base64.encodeToString(tone(secs), Base64.NO_WRAP)) }
                    out = JSONObject().put("status", "done").put("result", r).toString()
                }
                c.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${out.toByteArray().size}\r\nConnection: close\r\n\r\n".toByteArray() + out.toByteArray())
            }
        } catch (_: Exception) {}
    }
    /** 시험 시계를 0.1초씩 넘기며 글자가 나올 때까지 (자동으로 두면 녹음이 끝날 때까지 한 번에 지나간다) */
    private fun step(t: String): Boolean { repeat(80) { if (has(t)) return true; rule.mainClock.advanceTimeBy(100); Thread.sleep(60) }; return false }
    private fun shot(n: String) { rule.waitForIdle(); Thread.sleep(500); snap(n) }
    private fun snap(n: String) { File(ctx.filesDir, "voice_$n.png").outputStream().use { ins.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 90, it) } }
    private fun has(t: String) = rule.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun level(x: ShortArray, t: Double): Double { var e = 0.0; val s = (t * Sound.RATE).toInt(); for (i in s until s + 4000) { val v = x[i] / 32768.0; e += v * v }; return sqrt(e / 4000) }

    @Test fun pickMakeEditReelLimitRecord() {
        val s = (ctx.applicationContext as App).store
        val prefs = ctx.getSharedPreferences("blogdoumi", 0)
        val had = prefs.getString("server", null); val posts = s.posts.filter { it.id != "voicet" }; val coach = s.coachOff   // 앞 시험의 늦은 저장이 남긴 견본은 뺀다
        val web = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")); serve(web)
        fun p() = s.posts.first { it.id == "voicet" }
        val pic = File(ctx.filesDir, "media/voicet.jpg").apply { parentFile!!.mkdirs() }
        Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF8A6B4A.toInt()) }.compress(Bitmap.CompressFormat.JPEG, 90, pic.outputStream())
        try {
            Thread.sleep(1500)
            prefs.edit().putString("server", "http://127.0.0.1:${web.localPort}").commit()
            rule.runOnUiThread {
                s.needLogin = false; s.coachOff = true
                s.posts = posts + Post(id = "voicet", created = 1, updated = 1, info = mapOf("채널" to "인스타", "분야" to "맛집", "대상" to "음성 국밥"), music = "",
                    media = listOf(Media("v1", "a.jpg", "사진", "", "media/voicet.jpg", "media/voicet.jpg")),
                    draft = Draft(kind = "reels", title = "국밥", blocks = listOf(Block(1, "국물이 맑아요", 2.0), Block(1, "깍두기 별미", 2.0)), media = listOf(DMedia("v1", "사진")), card = listOf(listOf("주차", "무료")), caption = "국밥"))
                s.open("voicet")
            }
            rule.waitForIdle()
            assertTrue(p().voice == null && s.voice.file(p()) == null)
            rule.waitUntil(20_000) { !has("서버에 연결하지 못했어요") }   // 앞 시험이 남긴 안내가 버튼을 덮지 않게
            rule.onNodeWithText("여성").performScrollTo(); shot("0")
            rule.onNodeWithText("여성").performClick()
            rule.onNodeWithText("음성 만들기").performScrollTo().performClick()
            rule.waitUntil(20_000) { s.voice.file(p()) != null }
            rule.onNodeWithText("여성").performScrollTo(); shot("1")
            assertEquals(listOf("1번 장면을 읽어요", "2번 장면을 읽어요", "3번 장면을 읽어요"), p().voice!!.say)
            rule.runOnUiThread { s.voice.stop() }
            // 문장을 고치면 다시 만들어야 하고, 고친 문장은 그대로
            rule.onNodeWithText("2번 장면을 읽어요").performScrollTo().performTextReplacement("깍두기가 정말 별미였고 국물도 맑아서 좋았어요")
            rule.waitUntil(5_000) { s.voice.file(p()) == null }
            rule.onNodeWithText("이 문장으로 음성 만들기").performScrollTo(); shot("2")
            val q = runBlocking { s.voice.ready(p()) }
            assertEquals("깍두기가 정말 별미였고 국물도 맑아서 좋았어요", q.voice!!.say[1])
            // 영상에 음성이 장면 자리에 들어가고, 말하는 동안 음악이 작아진다
            val f = runBlocking { Reel.makeMp4(ctx, q.copy(music = "lofi"), hd = false, voice = s.voice.file(q)) {} }
            val n = (6.8 * Sound.RATE).toInt()
            val x = Sound.mix(listOf(Sound.Part(f.path, 0, 0, n)), n)!!
            Log.i("VOICETEST", "1장면 %.3f · 2장면 %.3f · 카드 %.3f · 끝 %.3f".format(level(x, .6), level(x, 2.6), level(x, 4.6), level(x, 5.9)))
            assertTrue(level(x, .6) > .08 && level(x, 2.6) > .08 && level(x, 4.6) > .08); assertTrue(level(x, 1.6) < level(x, .6) / 2)
            // 한도가 찼으면 폰에 든 한국어 음성, 그것도 없으면 까닭을 알린다
            full = true
            rule.runOnUiThread { s.voice.edit(0, "국물이 정말 맑아요") }
            val got = runBlocking { runCatching { s.voice.ready(p()) } }
            Log.i("VOICETEST", "한도: ${got.exceptionOrNull()?.message ?: "폰 음성으로 만듦 ${s.voice.file(got.getOrThrow())!!.length()}바이트"}")
            got.exceptionOrNull()?.let { assertTrue(it is ReelError && "오늘 무료 음성을 다 썼어요" in it.message!!) } ?: assertTrue(Voice.heard(s.voice.file(p())!!, 6.8))
            // 내 목소리: 녹음이 없으면 막고, 창에서 끝까지 녹음
            full = false
            rule.runOnUiThread { s.voice.pick("me") }
            assertTrue("아직 녹음하지 않았어요" in runBlocking { runCatching { s.voice.ready(p()) } }.exceptionOrNull()!!.message!!)
            ins.uiAutomation.grantRuntimePermission(ctx.packageName, android.Manifest.permission.RECORD_AUDIO)
            rule.runOnUiThread { rule.activity.currentFocus?.let { v -> v.clearFocus(); (ctx.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0) } }
            rule.waitUntil(20_000) { !has("오늘 무료 음성을 다 써서") }   // 안내 글이 버튼을 덮고 있는 동안은 기다린다
            rule.onNodeWithText("녹음하기").performScrollTo(); shot("3"); rule.onNodeWithText("녹음하기").performClick()
            rule.waitUntil(15_000) { has("녹음 시작") }; shot("4")
            rule.mainClock.autoAdvance = false
            rule.onNodeWithText("녹음 시작").performClick()
            assertTrue("세는 중", step("2초 뒤 시작")); assertTrue("녹음 중", step("녹음 중 · 장면 2/3")); Thread.sleep(300); snap("5")
            rule.onNodeWithText("멈추기").performClick(); assertTrue("멈춘 안내", step("녹음을 멈췄어요. 다시"))
            rule.onNodeWithText("녹음 시작").performClick()
            assertTrue("다시 녹음 중", step("녹음 중 · 장면 1/3"))
            rule.mainClock.autoAdvance = true
            rule.waitUntil(30_000) { has("이 녹음 쓰기") || has("목소리가 들리지 않았어요") }; shot("6")
            Log.i("VOICETEST", "녹음 길이 ${s.voice.take.length()}바이트 · ${if (has("이 녹음 쓰기")) "소리 있음" else "소리 없음(가상 폰)"}")
            assertTrue(s.voice.take.length() > 1000)
            File(ctx.cacheDir, "voice_take.m4a").writeBytes(tone(listOf(2.0, 2.0, 2.8)))
            // 녹음한 뒤 장면이 바뀌었으면 그 녹음은 넣지 않는다 (다른 글의 목소리가 섞이지 않게)
            val keep = p().draft!!
            rule.runOnUiThread { s.posts = s.posts.map { if (it.id == "voicet") it.copy(draft = keep.copy(blocks = keep.blocks.map { b -> b.copy(sec = 3.0) })) else it }; s.voice.recUse(p()) }
            assertNull(s.voice.file(p()))
            rule.runOnUiThread { s.posts = s.posts.map { if (it.id == "voicet") it.copy(draft = keep) else it } }
            assertNull(s.voice.file(p()))
            rule.runOnUiThread { s.voice.recUse(p()) }
            assertNotNull(s.voice.file(p())); assertFalse(s.voice.recOpen)
            // 문장이 모두 비면 음성 없는 영상을 말없이 만들지 않고 알린다 · 글을 닫으면 녹음 창도 닫힘
            rule.runOnUiThread { s.voice.pick("m"); (0..2).forEach { s.voice.edit(it, "") }; s.voice.recOpen = true }
            assertTrue("모두 비어 있어요" in runBlocking { runCatching { s.voice.ready(p()) } }.exceptionOrNull()!!.message!!)
            rule.runOnUiThread { s.open(null) }; assertFalse(s.voice.recOpen)
            rule.runOnUiThread { s.open("voicet"); s.voice.pick("me") }
            // 동기화로 보내는 글에는 고른 것과 문장만
            assertEquals("me", com.blogdoumi.app.data.Json.postToJson(p(), true).getJSONObject("voice").getString("who"))
        } finally {
            web.close()
            prefs.edit().apply { if (had == null) remove("server") else putString("server", had) }.commit()
            rule.runOnUiThread { s.voice.stop(); s.voice.recOpen = false; s.curId = null; s.coachOff = coach; s.posts = posts }
            File(ctx.filesDir, "posts/voicet.json").delete(); pic.delete(); s.voice.sweep(posts.map { it.id }.toSet())
        }
    }
}
