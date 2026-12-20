package com.blogdoumi.app

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.blogdoumi.app.media.Images
import com.blogdoumi.app.media.Reel
import com.blogdoumi.app.media.Shrink
import com.blogdoumi.app.model.Media
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Base64

// 초안 '사진을 줄이는 중' 튕김 재현 (2026-12-20 사용자 보고): 로그인한 폰은 초안 사진 줄이기와 영상 사본 줄이기(vidRun)가 함께 돈다.
// files/media 에 있는 사진·영상(가상 폰에서 직접 고른 것)으로 둘을 동시에 돌리고, 시간과 메모리 최고치를 기록한다.
@RunWith(AndroidJUnit4::class)
class DraftStressTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun draftPhotosWhileShrinking(): Unit = runBlocking {
        // 큰 사진·영상(가상 폰에서 직접 고른 것)이 없으면 저장소 시험 영상으로 (조용히 건너뛰지 않게, 평가V03 P0-10)
        val files = File(ctx.filesDir, "media").listFiles()?.filter { it.length() > 500_000 }?.takeIf { it.isNotEmpty() }
            ?: listOf("clip_av.mp4", "diving.mp4").map { a -> File(ctx.filesDir, "media/stress_$a").also { f -> f.parentFile!!.mkdirs(); InstrumentationRegistry.getInstrumentation().context.assets.open(a).use { i -> f.outputStream().use { i.copyTo(it) } } } }
        var fails = 0
        val rt = Runtime.getRuntime()
        var peak = 0L
        var pss = 0L   // 그림·코덱 메모리까지 친 앱 전체 (메모리가 모자란 폰에서 안드로이드가 앱을 끄는 기준에 가까움)
        val watch = Thread { var k = 0; while (!Thread.interrupted()) { peak = maxOf(peak, rt.totalMemory() - rt.freeMemory()); if (k++ % 10 == 0) pss = maxOf(pss, android.os.Debug.getPss()); try { Thread.sleep(50) } catch (e: InterruptedException) { break } } }.apply { start() }
        val t0 = System.currentTimeMillis()
        val alone = InstrumentationRegistry.getArguments().getString("alone") == "1"
        val shrink = async(Dispatchers.Default) {
            if (alone) return@async
            for (v in files.filter { it.name.endsWith(".mp4") }) runCatching { Shrink.make(v.path, 0.0, File(ctx.cacheDir, "stress_${v.name}")) }.onFailure { Log.w("Stress", "줄이기 실패 ${it.javaClass.simpleName}") }
        }
        var total = 0L
        val draft = async(Dispatchers.Default) {
            for (f in files) {
                val rel = "media/${f.name}"
                val vid = f.name.endsWith(".mp4")
                val m = Media(id = f.nameWithoutExtension, name = f.name, kind = if (vid) "영상" else "사진", t = "", file = rel, thumb = null)
                val a = System.currentTimeMillis()
                try { total += Base64.getEncoder().encodeToString(Images.jpeg(ctx, m, 768, 80)).length } catch (e: Throwable) { fails++; Log.w("Stress", "사진 줄이기 실패 ${f.name} ${e.javaClass.simpleName} ${e.message}") }   // Store.makeDraft 와 같게
                val b = System.currentTimeMillis()
                if (vid) (Reel.sheet(f.path) ?: run { fails++; null })?.let { total += it.first.length; File(ctx.cacheDir, "sheet_${f.nameWithoutExtension}.jpg").writeBytes(Base64.getDecoder().decode(it.first)) }
                Log.i("Stress", "${f.name} ${f.length() / 1000}KB 사진 ${b - a}ms 장면모음 ${System.currentTimeMillis() - b}ms")
            }
            System.currentTimeMillis() - t0
        }
        val draftMs = draft.await()
        shrink.await()
        watch.interrupt()
        Log.i("Stress", "초안 사진 줄이기 ${draftMs}ms · 전체 ${System.currentTimeMillis() - t0}ms · 보낼 글자 ${total / 1000}KB · 자바 메모리 최고 ${peak / 1_000_000}MB · 앱 전체 최고 ${pss / 1000}MB / 자바 한도 ${rt.maxMemory() / 1_000_000}MB · 파일 ${files.size}개")
        assertEquals("사진·장면 모음 실패", 0, fails)
        assertTrue("초안 사진 줄이기가 너무 느려요: ${draftMs}ms", draftMs < 120_000)
        assertTrue("앱 메모리가 너무 많아요: ${pss / 1000}MB", pss / 1000 < 500)
    }
}
