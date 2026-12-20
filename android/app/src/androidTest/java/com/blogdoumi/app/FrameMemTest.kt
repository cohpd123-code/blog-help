package com.blogdoumi.app

import android.media.MediaMetadataRetriever
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.blogdoumi.app.media.Images
import com.blogdoumi.app.media.Reel
import com.blogdoumi.app.model.Media
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

// 초안 '사진을 줄이는 중' 에 영상에서 장면을 뽑는 방식별 폰 메모리 비교 (2026-12-20 S23+ LOW_MEMORY).
// -e mode old : 4.6 방식(대표 장면 원본 크기 1번 + 칸마다 MediaMetadataRetriever 24번), new : 지금 코드(Images.jpeg + Reel.sheet).
// 폰 전체 남은 메모리는 밖에서 /proc/meminfo 로 잰다 (미디어 서버의 디코더 메모리까지 들어가게).
@RunWith(AndroidJUnit4::class)
class FrameMemTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun frames() {
        val vids = File(ctx.filesDir, "media").listFiles()?.filter { it.name.endsWith(".mp4") }.orEmpty()
        assumeTrue("files/media 에 영상이 있어야 해요", vids.isNotEmpty())
        val old = InstrumentationRegistry.getArguments().getString("mode") == "old"
        val t0 = System.currentTimeMillis()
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
                if (runCatching { kotlinx.coroutines.runBlocking { Images.jpeg(ctx, m, 768, 80) } }.isSuccess) n++
                if (Reel.sheet(v.path) != null) n += 24
            }
            Log.i("FrameMem", "${if (old) "예전" else "지금"} ${v.name} 그림 ${n}장 ${System.currentTimeMillis() - a}ms")
        }
        Log.i("FrameMem", "전체 ${System.currentTimeMillis() - t0}ms")
    }

    /** 10비트(P010) 영상도 Clip.syncFrames 가 직접 풀고, 색이 예전 방식(MediaMetadataRetriever) 그림과 크게 다르지 않은지 */
    @Test fun tenBit() {
        val f = File(ctx.filesDir, "media_hdr/t10.mp4")
        assumeTrue("files/media_hdr/t10.mp4 (VP9 10비트) 가 있어야 해요", f.isFile)
        val got = com.blogdoumi.app.media.Clip.syncFrames(f.path, listOf(0L, 2_000_000L, 4_000_000L), 256)
        org.junit.Assert.assertEquals(3, got.count { it != null })
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(f.path)
            for ((at, b) in got.filterNotNull()) {
                val ref = r.getScaledFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, b.width, b.height)!!
                var diff = 0L
                for (y in 0 until b.height step 8) for (x in 0 until b.width step 8) {
                    val p = b.getPixel(x, y); val q = ref.getPixel(x * ref.width / b.width, y * ref.height / b.height)
                    diff += Math.abs((p shr 16 and 255) - (q shr 16 and 255)) + Math.abs((p shr 8 and 255) - (q shr 8 and 255)) + Math.abs((p and 255) - (q and 255))
                }
                val avg = diff / ((b.height / 8) * (b.width / 8) * 3).toDouble()
                Log.i("FrameMem", "10비트 ${at / 1000}ms ${b.width}x${b.height} 예전 그림과 평균 차이 $avg")
                org.junit.Assert.assertTrue("10비트 색이 너무 달라요: $avg", avg < 25)
            }
        } finally { r.release() }
    }
}
