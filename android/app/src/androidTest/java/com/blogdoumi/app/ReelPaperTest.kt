package com.blogdoumi.app

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.blogdoumi.app.model.*
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

// 릴스 초안 화면: 새 칸(순서 번호·흑백·액자·가격 스티커·예고·메뉴판 가격 안내)이 글로 보이고, 미리보기가 끝 카드까지 재생된다. 화면은 files/paper_*.png
@RunWith(AndroidJUnit4::class)
class ReelPaperTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val ctx = ins.targetContext
    private fun snap(n: String) { File(ctx.filesDir, "paper_$n.png").outputStream().use { ins.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 90, it) } }

    @Test fun newFieldsShowAndPreviewPlays() {
        val s = (ctx.applicationContext as App).store
        val posts = s.posts; val coach = s.coachOff
        val pic = File(ctx.filesDir, "media/papert.jpg").apply { parentFile!!.mkdirs() }
        Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFC06030.toInt()) }.compress(Bitmap.CompressFormat.JPEG, 90, pic.outputStream())
        try {
            Thread.sleep(1500)
            rule.runOnUiThread {
                s.needLogin = false; s.coachOff = true
                s.posts = posts + Post(id = "papert", created = 1, updated = 1, info = mapOf("채널" to "인스타", "분야" to "맛집", "대상" to "시험 닭갈비"), music = "",
                    media = listOf(Media("v1", "a.jpg", "사진", "", "media/papert.jpg", "media/papert.jpg")),
                    draft = Draft(kind = "reels", title = "국물이 있는 닭갈비", pin = "태백 황지동", caption = "캡션", media = listOf(DMedia("v1", "사진")), card = listOf(listOf("메뉴", "닭갈비 1인 11,000원"), listOf("주의", "월요일 휴무")),
                        blocks = listOf(Block(1, "국물이 있는 닭갈비", 1.5, extra = """{"hi":"국물"}"""), Block(1, "사리 추가 각 3,000원", 1.6, whole = true), Block(1, "채소부터 듬뿍", 1.5, extra = """{"step":"채소","hi":"듬뿍"}"""), Block(1, "잠깐! 반만", 1.6, extra = """{"stop":true}""")),
                        extra = """{"cardName":"시험 닭갈비","cardSec":4.5,"tease":"끝에 한 장 정리!","badge":["1인분","11,000원"],"cardRead":"공기밥 1,000원","cardHead":"가기 전에 저장","cardShare":"친구에게 보내기"}"""))
                s.open("papert")
            }
            rule.waitForIdle()
            Thread.sleep(800); snap("top")
            for (t in listOf("번호 「채소」", "흑백 잠깐", "· 액자", "마지막 표 (4.5초)", "가격 스티커 (첫 장면): 1인분 11,000원", "예고 (셋째 장면): 끝에 한 장 정리!", "사진과 같은지 봐 주세요: 공기밥 1,000원"))
                assertTrue(t, rule.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty())
            rule.onNodeWithText("메뉴판 사진에서 읽은", substring = true).performScrollTo(); Thread.sleep(500); snap("info")
            rule.onNodeWithText("맞아요").performClick(); Thread.sleep(500)
            assertTrue("[맞아요]를 누르면 안내가 사라진다", rule.onAllNodesWithText("메뉴판 사진에서 읽은", substring = true).fetchSemanticsNodes().isEmpty())
            rule.onNodeWithContentDescription("릴스 미리보기").performScrollTo()
            rule.mainClock.autoAdvance = false
            rule.runOnUiThread { s.reelPlay() }
            fun step(n: Int) = repeat(n) { rule.mainClock.advanceTimeBy(50); Thread.sleep(15) }
            for (n in listOf("a" to 50, "b" to 34, "c" to 34, "card" to 44)) { step(n.second); Thread.sleep(400); snap("play_${n.first}") }
            step(80)
            rule.mainClock.autoAdvance = true
            rule.waitForIdle()
        } finally {
            rule.runOnUiThread { s.curId = null; s.posts = posts; s.coachOff = coach }
            File(ctx.filesDir, "posts/papert.json").delete(); pic.delete()
        }
    }
}
