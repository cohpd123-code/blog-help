package com.blogdoumi.app

import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.blogdoumi.app.media.Clip
import com.blogdoumi.app.media.Images
import com.blogdoumi.app.media.Reel
import com.blogdoumi.app.model.Block
import com.blogdoumi.app.model.DMedia
import com.blogdoumi.app.model.Draft
import com.blogdoumi.app.model.Media
import com.blogdoumi.app.model.Post
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

// 영상에서 그림을 뽑는 곳의 메모리·시간 (2026-12-20 S23+ LOW_MEMORY → 4.7·4.8). 합격 기준이 있다 (평가V03 P0-10).
// 기본은 저장소의 작은 시험 영상(androidTest/assets)으로 돌고, 큰 영상으로 재려면 files/media(초안)·files/media_mp4(영상 만들기)에 넣는다.
// 폰 전체 남은 메모리(미디어 서버 디코더 포함)는 밖에서 /proc/meminfo 로 잰다 (스크래치 m2.sh). 여기서는 앱 전체 PSS 최고치를 본다.
// -e mode old : 4.6 방식(대표 장면 원본 크기 1번 + 칸마다 MediaMetadataRetriever 24번)과 비교용
@RunWith(AndroidJUnit4::class)
class FrameMemTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    /** dir 에 영상이 없으면 저장소 시험 영상을 넣어 쓴다 (조용히 건너뛰지 않게) */
    private fun vids(dir: String, vararg asset: String): List<File> {
        val d = File(ctx.filesDir, dir).apply { mkdirs() }
        d.listFiles()?.filter { it.name.endsWith(".mp4") }?.sortedBy { it.name }?.takeIf { it.isNotEmpty() }?.let { return it }
        return asset.map { a -> File(d, a).also { f -> InstrumentationRegistry.getInstrumentation().context.assets.open(a).use { i -> f.outputStream().use { i.copyTo(it) } } } }
    }

    private fun asset(name: String) = File(ctx.cacheDir, name).also { f -> InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { i -> f.outputStream().use { i.copyTo(it) } } }

    /** 앱 전체 PSS 최고치(MB)를 재며 block 을 돈다 */
    private fun <T> peak(block: () -> T): Pair<T, Long> {
        var pss = android.os.Debug.getPss()
        val w = Thread { while (!Thread.interrupted()) { pss = maxOf(pss, android.os.Debug.getPss()); try { Thread.sleep(200) } catch (e: InterruptedException) { break } } }.apply { start() }
        try { return block() to pss / 1000 } finally { w.interrupt(); w.join() }
    }

    @Test fun frames() {
        val vids = vids("media", "clip_av.mp4", "diving.mp4")
        val old = InstrumentationRegistry.getArguments().getString("mode") == "old"
        val t0 = System.currentTimeMillis()
        val (_, mb) = peak {
            for (v in vids) {
                val a = System.currentTimeMillis()
                var n = 0
                if (old) {
                    val r = MediaMetadataRetriever()
                    try {
                        r.setDataSource(v.path)
                        val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
                        r.getFrameAtTime(minOf(2000L, dur / 2) * 1000, MediaMetadataRetriever.OPTION_CLOSEST)?.let { n++; it.recycle() }
                        for (k in 0 until 24) r.getScaledFrameAtTime(dur * 1000 * k / 24 + 300_000, MediaMetadataRetriever.OPTION_CLOSEST, 1280, 1280)?.let { n++; it.recycle() }
                    } finally { r.release() }
                } else {
                    val m = Media(id = v.nameWithoutExtension, name = v.name, kind = "영상", t = "", file = "media/${v.name}", thumb = null)
                    if (runCatching { runBlocking { Images.jpeg(ctx, m, 768, 80) } }.isSuccess) n++
                    assertNotNull("장면 모음을 못 만들었어요: ${v.name}", Reel.sheet(v.path))
                    n += 24
                }
                val ms = System.currentTimeMillis() - a
                Log.i("FrameMem", "${if (old) "예전" else "지금"} ${v.name} 그림 ${n}장 ${ms}ms")
                if (!old) assertTrue("영상 하나 장면 뽑기가 너무 느려요: ${v.name} ${ms}ms", ms < 30_000)   // 가상 폰 4K 영상 하나 약 4.5초, 다시 켠 직후 첫 읽기는 25초
            }
        }
        Log.i("FrameMem", "전체 ${System.currentTimeMillis() - t0}ms · 앱 최고 ${mb}MB")
        if (!old) assertTrue("앱 메모리가 너무 많아요: ${mb}MB", mb < 400)
    }

    /** 10비트(P010) 영상도 Clip.syncFrames 가 직접 풀고, 색이 예전 방식(MediaMetadataRetriever) 그림과 크게 다르지 않은지 */
    @Test fun tenBit() {
        val f = asset("hdr_t10.mp4")
        val got = Clip.syncFrames(f.path, listOf(0L, 1_000_000L), 256)
        assertEquals(2, got.count { it != null })
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(f.path)
            for ((at, b) in got.filterNotNull()) {
                val ref = r.getScaledFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, b.width, b.height)!!
                val avg = diff(b) { x, y -> ref.getPixel(x * ref.width / b.width, y * ref.height / b.height) }
                Log.i("FrameMem", "10비트 ${at / 1000}ms ${b.width}x${b.height} 예전 그림과 평균 차이 $avg")
                assertTrue("10비트 색이 너무 달라요: $avg", avg < 25)
            }
        } finally { r.release() }
    }

    /** HDR10(PQ) 영상을 SDR 로 바꾼 색이 같은 장면의 SDR 영상과 비슷한지 (hdr_pq.mp4 ↔ hdr_sdr.mp4, 같은 원본 색 막대를 ffmpeg 로. 바꾸기 전 94.5 → 약 8.5) */
    @Test fun pq() {
        val pq = asset("hdr_pq.mp4"); val sdr = asset("hdr_sdr.mp4")
        val ex = MediaExtractor()
        try { ex.setDataSource(pq.path); assertTrue("PQ 영상을 알아보지 못했어요", Clip.isPq(ex.getTrackFormat(0))) } finally { ex.release() }
        val ts = listOf(0L, 1_000_000L)
        val a = Clip.syncFrames(pq.path, ts, 320)
        val b = Clip.syncFrames(sdr.path, ts, 320)
        for (k in ts.indices) {
            val (ta, x) = a[k]!!; val (tb, y) = b[k]!!
            assertEquals(ta, tb)
            val avg = diff(x) { xx, yy -> y.getPixel(xx, yy) }
            Log.i("FrameMem", "PQ ${ta / 1000}ms 평균 차이 ${"%.1f".format(avg)}")
            assertTrue("HDR 색이 SDR 과 너무 달라요: $avg", avg < 20)
        }
    }

    private fun diff(b: Bitmap, ref: (Int, Int) -> Int): Double {
        var d = 0L; var n = 0
        for (y in 0 until b.height step 4) for (x in 0 until b.width step 4) {
            val p = b.getPixel(x, y); val q = ref(x, y)
            d += Math.abs((p shr 16 and 255) - (q shr 16 and 255)) + Math.abs((p shr 8 and 255) - (q shr 8 and 255)) + Math.abs((p and 255) - (q and 255)); n++
        }
        return d / (n * 3.0)
    }

    /** 영상 만들기(Reel.makeMp4): 영상마다 6초 장면. 큰 시험은 files/media_mp4 에 가로 HDR 4K 2개 (2026-12-20: 4.7 은 14분 넘게, 4.8 은 69초) */
    @Test fun mp4() {
        val vids = vids("media_mp4", "hdr_pq.mp4", "diving.mp4")
        val media = vids.mapIndexed { k, v -> Media("v$k", v.name, "영상", "2026:12:20 10:00:00", "media_mp4/${v.name}", null) }
        val p = Post(
            id = "memtest", created = 0, updated = 0, info = mapOf("대상" to "시험"), media = media,
            draft = Draft(
                kind = "reels", title = "커버", notice = listOf("[광고] 시험"), ad = "[광고]",
                blocks = media.indices.map { Block(it + 1, "장면 ${it + 1}", 6.0) }, media = media.map { DMedia(it.id, "영상") },
                card = listOf(listOf("가격", "9,000원")),
            ),
        )
        val t0 = System.currentTimeMillis()
        val (out, mb) = peak { runBlocking { Reel.makeMp4(ctx, p, hd = false) {} } }
        val ms = System.currentTimeMillis() - t0
        Log.i("FrameMem", "영상 만들기 ${vids.size}개 ${out.length() / 1024}KB ${ms}ms · 앱 최고 ${mb}MB")
        out.copyTo(File(ctx.getExternalFilesDir(null), "memtest_reel.mp4"), overwrite = true)
        assertTrue("영상 만들기가 너무 느려요: ${ms}ms", ms < 180_000)
        assertTrue("앱 메모리가 너무 많아요: ${mb}MB", mb < 500)
    }
}
