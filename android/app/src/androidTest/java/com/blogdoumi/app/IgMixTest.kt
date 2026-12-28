package com.blogdoumi.app

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.runtime.MutableState
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.blogdoumi.app.model.Block
import com.blogdoumi.app.model.DMedia
import com.blogdoumi.app.model.Draft
import com.blogdoumi.app.model.Media
import com.blogdoumi.app.model.Post
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

// 평가 V04 P0-1: A 글의 영상을 만드는 동안 B 글로 옮기면, 'A 영상 + B 캡션·광고 표시'로 확인 창이 열리지 않아야 한다.
// 글은 화면 상태에만 넣고 저장하지 않는다 (끝나면 원래 목록으로).
@RunWith(AndroidJUnit4::class)
class IgMixTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val store = (ins.targetContext.applicationContext as App).store
    private val pic = File(ins.targetContext.filesDir, "media/igmix.jpg")
    @Suppress("UNCHECKED_CAST")
    private val list = Store::class.java.getDeclaredField("posts\$delegate").apply { isAccessible = true }.get(store) as MutableState<List<Post>>
    private lateinit var before: List<Post>

    private fun ui(f: () -> Unit) = ins.runOnMainSync(f)
    private fun until(sec: Int, why: String, ok: () -> Boolean) {
        repeat(sec * 10) { var y = false; ui { y = ok() }; if (y) return; Thread.sleep(100) }
        throw AssertionError("$sec 초 안에 안 됨: $why")
    }
    private fun post(id: String, ad: Boolean) = Post(
        id = id, created = 1, updated = 1, info = mapOf("채널" to "인스타", "대상" to "같은 이름"), music = "",
        media = listOf(Media("m$id", "a.jpg", "사진", "2026:12:19 10:00:00", "media/igmix.jpg", null)),
        draft = Draft(kind = "reels", title = "글 $id", notice = if (ad) listOf("[광고] 시험") else emptyList(), blocks = listOf(Block(1, "자막 $id", 1.0)), media = listOf(DMedia("m$id", "사진"))),
    )

    @Before fun put() {
        pic.parentFile!!.mkdirs()
        Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200, 120, 60)) }.compress(Bitmap.CompressFormat.JPEG, 90, pic.outputStream())
        ui { before = list.value.filter { it.id != "igA" && it.id != "igB" }; list.value = before + post("igA", false) + post("igB", true) }
    }

    @After fun back() { ui { store.igVideo = null; store.curId = null; list.value = before }; pic.delete() }

    @Test fun movingToAnotherPostWhileMaking() {
        ui { store.open("igA"); store.igReview() }
        ui { store.open("igB") }
        until(90, "영상 만들기 끝") { store.reelProgress == null }
        ui { assertNull("B 글을 보는데 A 글 영상의 확인 창이 열림", store.igVideo) }
    }

    @Test fun openWindowThenAnotherPost() {
        ui { store.open("igA"); store.igReview() }
        until(90, "영상 만들기 끝") { store.reelProgress == null }
        ui {
            assertNotNull("A 글에 그대로 있으면 창이 열려야 함", store.igVideo)
            store.open("igB")   // 알림을 눌러 다른 글로
            assertNull("A 글 영상이 B 글 위에 남음", store.igVideo)
        }
    }

    @Test fun changedDraftIsNotPosted() {
        ui { store.open("igA"); store.igReview() }
        until(90, "영상 만들기 끝") { store.reelProgress == null }
        ui {
            assertTrue(store.igMine(store.cur!!))
            list.value = list.value.map { if (it.id == "igA") it.copy(draft = it.draft!!.copy(title = "바뀐 초안")) else it }
            store.igPost()
            assertNull("바뀐 초안으로 올리기를 시작함", store.igMsg)
            assertNull(store.igVideo)
            assertTrue("왜 안 올렸는지 알려 줘야 함", store.toast?.text?.contains("글이 바뀌어서") == true)
        }
    }

    /** 얼굴 흐리게 = 사진 파일이 바뀜 → 흐리기 전 영상은 올리지도 다시 쓰지도 않는다. 사본 표시(vr)만 바뀐 것은 괜찮다 */
    @Test fun blurredPhotoNeedsNewVideo() {
        ui { store.open("igA"); store.igReview() }
        until(90, "영상 만들기 끝") { store.reelProgress == null }
        fun media(f: (Media) -> Media) { list.value = list.value.map { if (it.id == "igA") it.copy(media = it.media.map(f)) else it } }
        val pic2 = File(pic.parentFile, "igmix2.jpg")
        pic.copyTo(pic2, overwrite = true)
        try {
            ui {
                media { it.copy(vr = true) }
                assertTrue("사본을 올렸다고 다시 만들라고 하면 안 됨", store.igMine(store.cur!!))
                media { it.copy(file = "media/igmix2.jpg") }
                store.igPost()
                assertNull("흐리기 전 영상으로 올리기를 시작함", store.igMsg)
                assertNull(store.igVideo)
                store.igReview()
                assertNull("흐리기 전 영상을 다시 씀", store.igVideo)
                assertNotNull(store.reelProgress)
            }
            until(90, "다시 만들기 끝") { store.reelProgress == null }
            ui { assertNotNull(store.igVideo) }
        } finally { pic2.delete() }
    }

    /** 평가 V05 P0-3: 흐린 사진은 새 번호로, 같은 사진을 쓰는 짝 글(블로그·릴스)까지. 뒤늦게 온 예전 글(다른 기기)도 흐린 사진으로 */
    @Test fun blurGoesToEveryPostWithThatPhoto() = ui {
        val shared = list.value.first { it.id == "igA" }.media[0]
        list.value = list.value.map { if (it.id == "igB") it.copy(media = listOf(shared), draft = it.draft!!.copy(media = listOf(DMedia("migA", "사진")))) else it }
        val nm = shared.copy(id = "migNew", file = "media/igmix_none.jpg")
        val before = list.value.first { it.id == "igB" }
        assertTrue(store.swapPhoto("migA", nm))
        for (id in listOf("igA", "igB")) list.value.first { it.id == id }.let { assertTrue(it.media[0].id == "migNew" && it.draft!!.media[0].file == "migNew") }
        store.syncPut(before)
        for (id in listOf("igA", "igB")) list.value.first { it.id == id }.let { assertTrue(it.media[0].id == "migNew" && it.draft!!.media[0].file == "migNew") }
        for (id in listOf("igA", "igB")) File(ins.targetContext.filesDir, "posts/$id.json").delete()
    }

    /** P0-4: 성과 보기를 열어 둔 사이 다른 기기의 숫자가 와도, 고친 칸만 저장 */
    @Test fun monthSavesOnlyTypedFields() = ui {
        val old = store.monthAll().toString()
        try {
            store.monthSet(org.json.JSONObject("""{"2026-12":{"neighbors":"500","visitors":"7","followers":"130"}}"""))
            store.monthSave("2026-12", mapOf("visitors" to "9명"))
            assertTrue(store.monthAll().toString(), store.monthExtra("2026-12") == mapOf("neighbors" to "500", "visitors" to "9", "followers" to "130"))
        } finally { store.monthSet(org.json.JSONObject(old)) }
    }
}
