package com.blogdoumi.app

import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.blogdoumi.app.model.Block
import com.blogdoumi.app.model.Draft
import com.blogdoumi.app.model.Post
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

// 직접 올린 릴스 (2026-12-28 사용자 요청): 링크를 저장하면 성과를 바로 불러오고, 내 게시물이 아니면 주소만 남는다.
// 가짜 서버(127.0.0.1)가 HandMade99 만 M9 로 찾아 준다. 화면은 files/iglink.png
@RunWith(AndroidJUnit4::class)
class IgLinkTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val asked = java.util.Collections.synchronizedList(mutableListOf<JSONObject>())

    private fun serve(s: ServerSocket) = thread(isDaemon = true) {
        while (!s.isClosed) try {
            s.accept().use { c ->
                val i = c.getInputStream(); val head = StringBuilder()
                while (!head.endsWith("\r\n\r\n")) { val b = i.read(); if (b < 0) break; head.append(b.toChar()) }
                val len = Regex("(?i)content-length: (\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
                val body = ByteArray(len); var at = 0
                while (at < len) { val k = i.read(body, at, len - at); if (k < 0) break; at += k }
                var out = "{}"
                if ("/api/ig/insights" in head.lineSequence().first()) {
                    val q = JSONObject(String(body)); asked += q
                    val found = JSONObject(); val ids = mutableListOf<String>()
                    q.getJSONArray("urls").let { for (k in 0 until it.length()) if ("HandMade99" in it.getString(k)) { found.put(it.getString(k), "M9"); ids += "M9" } }
                    q.getJSONArray("ids").let { for (k in 0 until it.length()) ids += it.getString(k) }
                    val m = JSONObject(); ids.forEach { m.put(it, JSONObject().put("views", 1520).put("reach", 1210).put("saved", 38).put("shares", 12).put("ig_reels_avg_watch_time", 8400)) }
                    out = JSONObject().put("insights", m).put("found", found).toString()
                }
                c.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${out.toByteArray().size}\r\nConnection: close\r\n\r\n$out".toByteArray())
            }
        } catch (_: Exception) {}
    }

    @Test fun linkBringsStats() {
        val s = (ins.targetContext.applicationContext as App).store
        val prefs = ins.targetContext.getSharedPreferences("blogdoumi", 0)
        val had = prefs.getString("server", null); val posts = s.posts; val user = s.igUser; val tok = s.api.secret.get("igToken")
        val web = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")); serve(web)
        fun p() = s.posts.first { it.id == "iglink" }
        try {
            Thread.sleep(1500)   // 켤 때의 서버 확인이 먼저 끝나게
            prefs.edit().putString("server", "http://127.0.0.1:${web.localPort}").commit()
            s.api.secret.put("igToken", "T".repeat(30))
            rule.runOnUiThread {
                s.needLogin = false; s.igUser = "mukno_test"
                s.posts = posts + Post(id = "iglink", created = 1, updated = 1, info = mapOf("채널" to "인스타", "대상" to "견본 가게"), draft = Draft(kind = "reels", title = "견본", blocks = listOf(Block(null, "자막", 3.0))))
                s.open("iglink"); s.saveUrl("https://www.instagram.com/p/HandMade99/?igsh=x")
            }
            rule.waitUntil(15_000) { p().stats?.reach == 1210L }
            assertEquals("M9", p().igPosted); assertEquals(1520L, p().stats?.views); assertEquals(8.4, p().stats?.watch!!, 0.01)
            rule.runOnUiThread { s.shipOpen = true }
            rule.waitUntil(20_000) { rule.onAllNodesWithText("인스타 성과 불러오기").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("인스타 성과 불러오기").performScrollTo(); rule.waitForIdle(); Thread.sleep(600)
            File(ins.targetContext.filesDir, "iglink.png").outputStream().use { ins.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 90, it) }
            // 다른 게시물로 바꾸면 예전 번호를 버린다. 못 찾으면 주소만 남는다
            val n = asked.size
            rule.runOnUiThread { s.saveUrl("https://www.instagram.com/reel/NotMine99/") }
            rule.waitUntil(15_000) { asked.size > n }
            Thread.sleep(500)
            assertNull(p().igPosted); assertTrue("NotMine99" in p().url)
        } finally {
            web.close()
            prefs.edit().apply { if (had == null) remove("server") else putString("server", had) }.commit()
            if (tok != null) s.api.secret.put("igToken", tok) else s.api.secret.remove("igToken")
            rule.runOnUiThread { s.shipOpen = false; s.curId = null; s.igUser = user; s.posts = posts }
            File(ins.targetContext.filesDir, "posts/iglink.json").delete()
        }
    }
}
