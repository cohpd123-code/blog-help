package com.blogdoumi.app

import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.blogdoumi.app.model.Media
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.model.Rules
import com.blogdoumi.app.model.Stats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

// 목록 나눠 보기 (웹 s24 와 같은 뜻): 진행/발행 탭 · 블로그·인스타 · 분야, 보이는 글만 골라 지움, 새 글이 숨지 않음.
// 화면은 files/list_*.png 로 남긴다. 견본 글은 메모리에만 두고 끝나면 되돌린다 (지우기·새 글은 저장되므로 그 글만 정리).
@RunWith(AndroidJUnit4::class)
class ListTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val ins = InstrumentationRegistry.getInstrumentation()

    private fun shot(n: String) {
        rule.waitForIdle(); Thread.sleep(500)
        File(ins.targetContext.filesDir, "list_$n.png").outputStream().use { ins.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    @Test fun tabsChannelsAreasAndPicking() {
        val s = (ins.targetContext.applicationContext as App).store
        val old = s.posts; val login = s.needLogin; val coach = s.coachOff; val dark = com.blogdoumi.app.ui.darkMode
        val now = System.currentTimeMillis(); val today = LocalDate.now()
        var k = 0
        val pics = HashMap<Int, String>()
        fun pic(i: Int) = pics.getOrPut(i % 6) {   // 견본 사진 (색 바탕에 접시 모양)
            val b = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b); val q = android.graphics.Paint(1)
            c.drawColor(android.graphics.Color.HSVToColor(floatArrayOf(i % 6 * 55f, .35f, .75f))); q.color = -1; c.drawCircle(150f, 150f, 100f, q)
            q.color = android.graphics.Color.HSVToColor(floatArrayOf(i % 6 * 55f + 20, .7f, .6f)); c.drawCircle(150f, 150f, 70f, q)
            File(ins.targetContext.filesDir, "lt${i % 6}.jpg").apply { outputStream().use { o -> b.compress(Bitmap.CompressFormat.JPEG, 85, o) } }.name
        }
        fun mk(name: String, area: String, chan: String = "블로그", type: String = "내돈내산", days: Int? = null, due: LocalDate? = null, views: Long? = null) = Post(
            id = "lt" + k++, created = now - k * 1000L, updated = now, url = if (days != null) "https://x/$k" else "", doneAt = days?.let { now - it * 86_400_000L },
            media = List(5) { Media(id = "m$k-$it", name = "$it.jpg", kind = "사진", t = "", file = pic(k), thumb = pic(k)) }, stats = views?.let { Stats(views = it) },
            info = linkedMapOf("채널" to chan, "유형" to type, "분야" to area, "대상" to name, "플랫폼" to if (type == "체험단") "리뷰노트" else "", "마감일" to (due?.toString() ?: "")),
        )
        val list = listOf(
            mk("견본 OO국밥", "맛집"), mk("견본 이름이 아주 긴 이탈리안 레스토랑 미사 강변 본점", "아기랑 맛집", type = "체험단", due = today.plusDays(2)),
            mk("견본 유아 식판", "제품", "둘다", "제품리뷰", due = today.minusDays(1)), mk("견본 OO키즈카페", "아이랑 갈 곳", "인스타"),
            mk("견본 OO초밥", "맛집", "인스타", days = 1), mk("견본 OO초밥 블로그", "맛집", days = 9), mk("견본 OO카페", "카페·디저트", days = 10, views = 1520, type = "체험단"),
        ) + (0 until 20).map { mk("견본 다이빙 $it", "다이빙", if (it % 2 == 0) "블로그" else "인스타", days = 40 + it * 6, views = 300L + it) }
        try {
            Thread.sleep(1500)
            rule.runOnUiThread { s.needLogin = false; s.coachOff = true; s.pickMode(false); s.open(null); s.posts = list; s.listMonths = emptyMap(); s.showList(false, "", "") }
            fun ids() = s.shownPosts().map { Rules.nameOf(it) }
            shot("1_doing")
            assertEquals("견본 유아 식판", ids().first()); assertEquals(4, ids().size)
            rule.onNodeWithText(if (ins.targetContext.resources.configuration.fontScale > 1.3f) "인스타" else "인스타 2").performClick()   // 큰 글씨에서는 숫자를 뺌
            rule.waitForIdle()
            assertEquals(setOf("견본 유아 식판", "견본 OO키즈카페"), ids().toSet())
            rule.onNodeWithText("맛집 0").assertExists(); assertTrue(rule.onAllNodesWithText("아기랑 맛집", substring = true).fetchSemanticsNodes().isEmpty())
            shot("2_insta")
            rule.onNodeWithText("발행 완료 23").performClick(); rule.waitForIdle(); assertEquals(11, ids().size)
            rule.runOnUiThread { s.showList(true, "", "") }; shot("3_done")
            rule.runOnUiThread { com.blogdoumi.app.ui.darkMode = true }; shot("7_dark"); rule.runOnUiThread { com.blogdoumi.app.ui.darkMode = dark }
            rule.runOnUiThread { s.showList(true, "블로그", "맛집") }; shot("4_filter"); assertEquals(listOf("견본 OO초밥 블로그"), ids())
            // ☁️ 동기화 줄이 늦게 끼어들어도 맨 위를 보던 중이면 보인다 (4.12: 위로 숨고 [새 글 쓰기]가 [+] 로 줄던 것)
            rule.runOnUiThread { s.showList(false, "", "") }; rule.waitForIdle()
            fun st(n: String) = s.sync.javaClass.getDeclaredField("$n\$delegate").run { isAccessible = true; @Suppress("UNCHECKED_CAST") (get(s.sync) as androidx.compose.runtime.MutableState<Any?>) }
            val sb0 = st("sb").value; val in0 = st("signedIn").value
            val sb = sb0 ?: Class.forName("com.blogdoumi.app.Sync\$Sb").declaredConstructors.first { it.parameterCount == 2 }.run { isAccessible = true; newInstance("http://localhost:1", "x") }
            rule.runOnUiThread { st("sb").value = null }; rule.waitForIdle(); assertEquals(null, s.sync.line())
            rule.runOnUiThread { st("sb").value = sb; st("signedIn").value = true }; rule.waitForIdle()
            rule.onNodeWithText("새 글 쓰기", useUnmergedTree = true).assertIsDisplayed(); rule.onNodeWithText(s.sync.line()!!.first, substring = true).assertIsDisplayed(); shot("9_sync")
            rule.runOnUiThread { st("sb").value = sb0; st("signedIn").value = in0; s.showList(true, "블로그", "맛집") }; rule.waitForIdle()
            // 골라 지우기: 보이는 글만, 발행한 글이면 묻는다. 고르는 중 분야를 바꾸면 비운다. 뒤로 가기는 고르기만 끝냄
            rule.onNodeWithText("선택").performClick(); rule.onNodeWithText("모두 선택").performClick(); rule.waitForIdle(); assertEquals(1, s.picked.size); shot("5_pick")
            rule.runOnUiThread { s.pickTrash() }; rule.waitForIdle(); assertTrue(s.confirm!!.text.contains("발행한 글 1개")); shot("6_confirm")
            rule.runOnUiThread { s.confirm = null; s.showList(area = "다이빙") }; rule.waitForIdle(); assertTrue(s.picked.isEmpty() && s.picking)
            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle(); assertTrue(!s.picking && !rule.activity.isFinishing)
            // 분야·채널을 고른 채 새 글: 그 분야·채널로 시작
            rule.runOnUiThread { s.showList(true, "인스타", ""); s.listMonths = s.shownPosts().associate { Rules.kst(Rules.doneTime(it)).take(7) to true } }; rule.waitForIdle()
            repeat(3) { rule.onRoot().performTouchInput { swipeUp() }; rule.waitForIdle() }
            rule.onNodeWithText("인스타 11").assertExists(); rule.onNodeWithText("전체 보기").assertExists(); shot("8_away")
            rule.onNodeWithText("전체 보기").performClick(); rule.waitForIdle(); rule.onNodeWithText("글 23개").assertExists()
            rule.runOnUiThread { s.showList(false, "인스타", "제품"); s.newPost() }; rule.waitForIdle()
            assertEquals("인스타" to "제품", s.cur!!.i("채널") to s.cur!!.i("분야"))
            rule.runOnUiThread { s.back() }; rule.waitForIdle()
            // 다른 탭의 글을 열었다 돌아오면 그 글이 보이는 쪽으로
            rule.runOnUiThread { s.open(list.last().id); s.back() }; rule.waitForIdle(); assertTrue(s.listDone && s.listChan == "인스타" && list.last().id in s.shownPosts().map { it.id })
            // 진행 중을 내려 둔 채 글을 열고 발행하면, 돌아왔을 때 발행 완료 맨 위부터 (탭마다 스크롤이 따로)
            rule.runOnUiThread { s.showList(false, "", ""); s.posts = list }; rule.waitForIdle()
            rule.onNodeWithText("선택").assertExists()
            rule.runOnUiThread { s.open(list[0].id); s.posts = s.posts.map { if (it.id == list[0].id) it.copy(url = "https://x/z", doneAt = now) else it }; s.back() }; rule.waitForIdle()
            assertTrue(s.listDone); rule.onNodeWithText("이번 주 블로그", substring = true).assertExists()
            rule.runOnUiThread { s.showList(true, "", "") }; rule.waitForIdle()
            rule.onNodeWithContentDescription("견본 OO초밥, 맛집, 인스타", substring = true).assertExists()
        } finally { rule.runOnUiThread { s.confirm = null; s.pickMode(false); s.open(null); s.posts = old; s.showList(false, "", ""); s.needLogin = login; s.coachOff = coach } }
    }
}
