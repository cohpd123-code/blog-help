package com.blogdoumi.app

import android.graphics.Bitmap
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

// 성과 보기 화면 (평가 V04): 발행한 글이 없는 분류를 눌러도 꺼지지 않고, 주별 팔로워가 보이고,
// 적는 중에 다른 기기의 숫자가 와도 저장하면 고친 칸만 바뀐다. 화면은 files/perf_*.png 로 남긴다.
@RunWith(AndroidJUnit4::class)
class PerfScreenTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val ins = InstrumentationRegistry.getInstrumentation()

    private fun shot(n: String) {
        rule.waitForIdle(); Thread.sleep(400)
        File(ins.targetContext.filesDir, "$n.png").outputStream().use { ins.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 90, it) }
    }
    private fun wait(t: String) = rule.waitUntil(20_000) { rule.onAllNodesWithText(t).fetchSemanticsNodes().isNotEmpty() }

    @Test fun emptyKindsFollowersAndTypedFields() {
        val s = (ins.targetContext.applicationContext as App).store
        val old = s.monthAll().toString(); val posts = s.posts; val kind = s.perfKind
        val day = com.blogdoumi.app.model.Rules.kst(System.currentTimeMillis()); val ym = day.take(7)
        val key = com.blogdoumi.app.model.Rules.followKey(day.takeLast(2).toInt())
        try {
            Thread.sleep(1500)   // 서버 확인(로그인 화면)이 먼저 뜨는 것을 기다림
            rule.runOnUiThread {
                s.needLogin = false; s.posts = emptyList(); s.choosePerfKind("all")
                s.monthSet(JSONObject().put(ym, JSONObject().put("followers", "903").put(key, "903").put("neighbors", "512")))
                s.monthOpen = ym
            }
            for (k in listOf("블로그", "릴스", "전체")) { wait(k); rule.onNodeWithText(k).performScrollTo().performClick(); rule.waitForIdle() }
            wait("인스타 팔로워 (주별)")
            rule.onNodeWithText("인스타 팔로워 (주별)").performScrollTo(); rule.onNodeWithText("903명", substring = false).assertExists(); shot("perf_follow")
            rule.onNodeWithText("하루 방문자").performScrollTo().performTextInput("77")
            rule.runOnUiThread { val a = s.monthAll(); a.getJSONObject(ym).put("neighbors", "530"); s.monthSet(a) }   // 다른 기기에서 옴
            rule.waitForIdle()
            rule.onNodeWithText("하루 방문자").assertTextContains("77")
            rule.onNodeWithText("블로그 이웃 수").assertTextContains("530")
            shot("perf_input")
            rule.onNodeWithText("저장").performScrollTo().performClick(); rule.waitForIdle()
            assertEquals(mapOf("followers" to "903", key to "903", "neighbors" to "530", "visitors" to "77"), s.monthExtra(ym))
        } finally { rule.runOnUiThread { s.monthOpen = null; s.posts = posts; s.choosePerfKind(kind); s.monthSet(JSONObject(old)) } }
    }
}
