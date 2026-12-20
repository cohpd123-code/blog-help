package com.blogdoumi.app

import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.blogdoumi.app.media.Shrink
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

// 영상 720p 사본 (영상공유설계안_V01): 긴 변 1280 이하 · 60초 이하 · H.264 · 위치 정보 없음 · 25MB 이하.
// 시험 견본 assets/clip_av.mp4(소리 있음 → AAC 확인)와, 사용자 견본 files/reelsrc/diving/2_영상.mp4 가 있으면 그것도.
@RunWith(AndroidJUnit4::class)
class ShrinkTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun shrinkMakesSmallH264() = runBlocking {
        val sample = File(ctx.cacheDir, "shrinktest_src.mp4").also { f ->
            InstrumentationRegistry.getInstrumentation().context.assets.open("clip_av.mp4").use { i -> f.outputStream().use { i.copyTo(it) } }
        }
        check(sample, true)
        for (a in listOf("hdr_pq.mp4", "hdr_t10.mp4")) {   // S23+ 처럼 10비트·HDR 영상도 줄여져야 (2026-12-20 실기 실패)
            val f = File(ctx.cacheDir, a).also { f -> InstrumentationRegistry.getInstrumentation().context.assets.open(a).use { i -> f.outputStream().use { i.copyTo(it) } } }
            check(f, false)
        }
        val user = File(ctx.filesDir, "reelsrc/diving/2_영상.mp4")
        if (user.isFile) check(user, false)
    }

    private suspend fun check(src: File, sound: Boolean) {
        val dur = Shrink.duration(src.path)
        val from = if (dur > 3) 1.0 else 0.0
        val out = File(ctx.cacheDir, "shrinktest_out.mp4")
        val t0 = System.currentTimeMillis()
        Shrink.make(src.path, from, out)
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(out.path)
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt()
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt()
            val sec = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() / 1000.0
            Log.i("SHRINKTEST", "${src.name} ${dur}초 → ${w}×$h ${sec}초 ${out.length() / 1024}KB (${System.currentTimeMillis() - t0}ms)")
            assertTrue("긴 변 $w×$h", maxOf(w, h) <= 1280)
            assertTrue("길이 $sec", sec <= 60.5)
            assertEquals("길이가 원본(from 뒤)과 같게", minOf(60.0, dur - from), sec, 0.3)
            assertTrue("25MB 이하", out.length() <= Shrink.MAX_BYTES)
            assertNull("위치 정보 없음", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION))
        } finally { r.release() }
        val ex = MediaExtractor()
        try {
            ex.setDataSource(out.path)
            val mimes = (0 until ex.trackCount).map { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME) }
            assertTrue("h264 $mimes", MediaFormat.MIMETYPE_VIDEO_AVC in mimes)
            Log.i("SHRINKTEST", "트랙 $mimes")
            if (sound) assertTrue("현장음 $mimes", MediaFormat.MIMETYPE_AUDIO_AAC in mimes)
        } finally { ex.release() }
        out.delete()
    }
}
