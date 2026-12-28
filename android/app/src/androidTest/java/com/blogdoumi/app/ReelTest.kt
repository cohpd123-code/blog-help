package com.blogdoumi.app

import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.blogdoumi.app.media.Images
import com.blogdoumi.app.media.Reel
import com.blogdoumi.app.model.Block
import com.blogdoumi.app.model.DMedia
import com.blogdoumi.app.model.Draft
import com.blogdoumi.app.model.Media
import com.blogdoumi.app.model.Post
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.sqrt

// 릴스 영상 점검 (PRD 7절): 첫 프레임이 검지 않은지(B-01) · 영상 장면 현장음이 −40dB 넘는지(R-02) · 길이(정보 카드 2.2초, R-03).
// 견본 영상 assets/clip_av.mp4 = 360×640 30fps 3초 + 440Hz 소리 (ffmpeg 로 만든 시험용)
@RunWith(AndroidJUnit4::class)
class ReelTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    private fun post(media: Media, kind: String, start: Double? = null) = Post(
        id = "reeltest", created = 0, updated = 0, info = mapOf("대상" to "시험"), media = listOf(media),
        draft = Draft(
            kind = "reels", title = "커버 문구", notice = listOf("[광고] 시험"), ad = "[광고]",
            blocks = listOf(Block(1, "1인 9,000원 훅", 2.0, start = start)), media = listOf(DMedia(media.id, kind)),
            card = listOf(listOf("가격", "9,000원")),
        ),
    )

    /** 끝 카드 (2026-12-20 저장·보내기 권유): 줄 0·2·5개 견본을 2초 프레임으로 그려 files/endcard.png 에 남긴다 (웹 reelCard 와 눈으로 비교) */
    @Test fun endCardDrawsSaveAndShare() {
        val ex = { h: String, s: String -> org.json.JSONObject().put("cardHead", h).put("cardShare", s).toString() }
        val ds = listOf(
            Draft(kind = "reels", blocks = listOf(Block(1, "a", 2.0)), card = listOf(listOf("위치", "세부"), listOf("이름", "세부 스노쿨링")), extra = ex("세부 가기 전에 저장", "같이 갈 버디에게 보내기")),
            Draft(kind = "reels", ad = "[광고]", blocks = listOf(Block(1, "a", 2.0)), card = listOf(listOf("이런 분께", "데이트할 때"), listOf("메뉴", "생면 파스타"), listOf("가격", "1.8만원"), listOf("웨이팅", "20분"), listOf("주차", "건물 1시간")), extra = ex("주문할 때 꺼내 보게 저장", "맛집 찾는 친구에게 보내기")),
            Draft(kind = "reels", blocks = listOf(Block(1, "a", 2.0)), card = emptyList(), extra = ex("살 때 비교하게 저장", "고민하던 친구에게 보내기")),
        )
        assertTrue(com.blogdoumi.app.model.Rules.hasCard(ds[2]))
        assertTrue(!com.blogdoumi.app.model.Rules.hasCard(Draft(kind = "reels", blocks = listOf(Block(1, "a", 2.0)))))
        val out = Bitmap.createBitmap(Reel.W * 3 + 40, Reel.H, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        c.drawColor(Color.WHITE)
        ds.forEachIndexed { i, d ->
            val b = Bitmap.createBitmap(Reel.W, Reel.H, Bitmap.Config.ARGB_8888)
            Reel.frame(android.graphics.Canvas(b), d, d.blocks.size, null, 2.0f, com.blogdoumi.app.model.Rules.CARD_SEC.toFloat(), false)
            c.drawBitmap(b, (i * (Reel.W + 20)).toFloat(), 0f, null)
        }
        File(ctx.filesDir, "endcard.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** t 초 프레임의 평균 밝기 (0~255) */
    /** 명암 펴기 (2026-12-28): 그림 화소가 (x - b) × g, 값이 없으면 그대로 */
    @Test fun toneStretchesPicture() {
        val src = Bitmap.createBitmap(90, 160, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.rgb(150, 150, 150)) }
        val p = post(Media(id = "m", name = "a.jpg", kind = "사진", t = "", file = "", thumb = ""), "사진")
        fun px(tone: DoubleArray?): Int {
            val b = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888)
            Reel.frame(android.graphics.Canvas(b), p.draft!!, 0, src, 1f, 2f, false, null, tone)
            return android.graphics.Color.red(b.getPixel(20, 1200))
        }
        org.junit.Assert.assertEquals(150, px(null))
        org.junit.Assert.assertEquals(162.0, px(doubleArrayOf(20.0, 1.25)).toDouble(), 2.0)
    }

    private fun brightness(f: File, us: Long): Double {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(f.path)
            val b = r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)!!
            var sum = 0.0
            var n = 0
            for (y in 0 until b.height step 16) for (x in 0 until b.width step 16) {
                val c = b.getPixel(x, y); sum += .3 * Color.red(c) + .59 * Color.green(c) + .11 * Color.blue(c); n++
            }
            return sum / n
        } finally { r.release() }
    }

    /** 소리 트랙의 RMS (dBFS). 소리 트랙이 없으면 null */
    private fun audioDb(f: File): Double? {
        val ex = MediaExtractor()
        ex.setDataSource(f.path)
        val t = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") } ?: return null
        ex.selectTrack(t)
        val fmt = ex.getTrackFormat(t)
        val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        c.configure(fmt, null, null, 0); c.start()
        val info = MediaCodec.BufferInfo()
        var sum = 0.0; var n = 0L; var eos = false
        while (true) {
            if (!eos) {
                val ii = c.dequeueInputBuffer(10_000)
                if (ii >= 0) {
                    val sz = ex.readSampleData(c.getInputBuffer(ii)!!, 0)
                    if (sz < 0) { c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eos = true } else { c.queueInputBuffer(ii, 0, sz, ex.sampleTime, 0); ex.advance() }
                }
            }
            val oi = c.dequeueOutputBuffer(info, 10_000)
            if (oi >= 0) {
                if (info.presentationTimeUs < 2_000_000) {   // 영상 장면(처음 2초)만
                    val sb = c.getOutputBuffer(oi)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                    while (sb.hasRemaining()) { val v = sb.get() / 32768.0; sum += v * v; n++ }
                }
                c.releaseOutputBuffer(oi, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
        c.stop(); c.release(); ex.release()
        return 10 * log10(sum / maxOf(1, n) + 1e-12)
    }

    @Test fun videoSceneHasSoundAndBrightFirstFrame() = runBlocking {
        val dir = File(ctx.filesDir, "media").apply { mkdirs() }
        val f = File(dir, "reeltest_clip.mp4")
        InstrumentationRegistry.getInstrumentation().context.assets.open("clip_av.mp4").use { i -> f.outputStream().use { i.copyTo(it) } }
        val out = Reel.makeMp4(ctx, post(Media("v1", "clip.mp4", "영상", "2026:12:19 10:00:00", "media/reeltest_clip.mp4", null), "영상", start = 0.5)) {}
        try {
            val first = brightness(out, 0)
            val db = audioDb(out)
            val r = MediaMetadataRetriever().apply { setDataSource(out.path) }
            val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong(); r.release()
            Log.i("REELTEST", "video: firstBrightness=%.1f audioDb=%.1f durationMs=%d".format(first, db ?: -999.0, ms))
            assertTrue("첫 프레임이 검어요 ($first)", first > 10)
            assertTrue("현장음이 없어요", db != null && db > -40)
            assertEquals(4800.0, ms.toDouble(), 150.0)   // 장면 2초 + 정보 카드 2.8초
        } finally { out.delete(); f.delete() }
    }

    /** 평가 V04: 영상을 못 푸는 폰에서도 앱을 끄는 옛 방식(장면마다 수십 번 뽑기)으로 돌아가지 않고, 멈춘 그림으로 끝까지 만든다.
     *  0 = 한 장도 못 풀 때, 10 = 풀다가 끊길 때. 처음엔 다시 만들어 보고(시도 2번) 그다음에 받아들인다 */
    @Test fun brokenVideoBecomesStill() = runBlocking {
        val f = File(File(ctx.filesDir, "media").apply { mkdirs() }, "reeltest_broken.mp4")
        InstrumentationRegistry.getInstrumentation().context.assets.open("clip_av.mp4").use { i -> f.outputStream().use { i.copyTo(it) } }
        val p = post(Media("v1", "clip.mp4", "영상", "2026:12:19 10:00:00", "media/reeltest_broken.mp4", null), "영상")
        try {
            for (cut in listOf(0, 10)) {
                var calls = 0
                Reel.testDecode = { path, _, rot, us, rate, side, on -> calls++; if (cut > 0) com.blogdoumi.app.media.Clip.decode(path, cut, rot, us, rate, side, on); throw IllegalStateException("시험: 못 풂") }
                val out = Reel.makeMp4(ctx, p) {}
                val light = listOf(0L, 1_000_000L, 1_900_000L).map { brightness(out, it) }
                Log.i("REELTEST", "broken cut=$cut calls=$calls stills=${Reel.stills} light=$light")
                assertEquals("다시 만들어 본 횟수", 2, calls)
                assertEquals(1, Reel.stills)
                assertTrue(Reel.note, "멈춘 그림" in Reel.note)
                assertTrue("검은 화면 $light", light.all { it > 10 })
                out.delete()
            }
            Reel.testDecode = null
            Reel.makeMp4(ctx, p) {}.delete()
            assertEquals("정상 영상이면 알림도 없음", 0, Reel.stills)
        } finally { Reel.testDecode = null; f.delete() }
    }

    // 주인공 따라가기 (웹 s12 와 같은 견본 assets/diving.mp4 = 960×544 4초, 검은 사람이 왼쪽 25% → 오른쪽 75% 로 헤엄):
    // 만든 릴스에서 사람의 화면 속 가로 위치가 늘 가운데(0.5±0.12)인지. 프레임은 files/reelout/aim_*.png 로 남김 (화면 확인용)
    @Test fun horizontalVideoFollowsSwimmer() = runBlocking {
        val dir = File(ctx.filesDir, "media").apply { mkdirs() }
        val f = File(dir, "reeltest_diving.mp4")
        InstrumentationRegistry.getInstrumentation().context.assets.open("diving.mp4").use { i -> f.outputStream().use { i.copyTo(it) } }
        val p = post(Media("v1", "diving.mp4", "영상", "2026:12:20 10:00:00", "media/reeltest_diving.mp4", null), "영상")
        val out = Reel.makeMp4(ctx, p.copy(draft = p.draft!!.copy(blocks = listOf(Block(1, "", 4.0))))) {}
        val keep = File(ctx.filesDir, "reelout").apply { mkdirs() }
        val xs = ArrayList<Double>()
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(out.path)
            for (ms in listOf(600L, 1200L, 1800L, 2400L, 3000L, 3600L, 4800L)) {   // 4.8초 = 마지막 정보 카드
                val b = r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)!!
                b.compress(Bitmap.CompressFormat.PNG, 90, File(keep, "aim_$ms.png").outputStream())
                var sx = 0.0; var n = 0
                for (y in (b.height * 0.41).toInt() until (b.height * 0.46).toInt() step 2) for (x in 0 until b.width step 2) {
                    val c = b.getPixel(x, y)
                    if (Color.red(c) + Color.green(c) + Color.blue(c) < 120) { sx += x; n++ }
                }
                val at = if (n > 20) sx / n / b.width else -1.0
                if (ms < 4000) xs.add(at)
                Log.i("REELTEST", "aim t=${ms}ms 사람 가로 위치=%.3f (점 $n)".format(at))
            }
        } finally { r.release(); out.delete(); f.delete() }
        assertTrue("사람의 화면 속 가로 위치 $xs", xs.all { kotlin.math.abs(it - 0.5) < 0.12 })
    }

    // 사용자 견본(작업함/견본/다이빙)을 files/reelsrc/diving/ 에 1_사진.jpg·2_영상.mp4·3_영상.mp4·draft.json(웹이 만든 초안) 으로 넣었을 때만 돈다.
    // 웹과 같은 초안으로 릴스를 만들어 files/reelout/diving_reel.mp4 로 남긴다 (사람이 직접 보는 용)
    @Test fun userDivingReel() = runBlocking {
        val src = File(ctx.filesDir, "reelsrc/diving")
        val names = listOf("1_사진.jpg", "2_영상.mp4", "3_영상.mp4")
        assumeTrue(names.all { File(src, it).exists() } && File(src, "draft.json").exists())
        val dir = File(ctx.filesDir, "media").apply { mkdirs() }
        val media = names.mapIndexed { k, n ->
            File(src, n).copyTo(File(dir, "diving_$k.${n.substringAfterLast('.')}"), overwrite = true)
            Media("m${k + 1}", n, if (n.endsWith(".mp4")) "영상" else "사진", "2026:12:20 10:00:00", "media/diving_$k.${n.substringAfterLast('.')}", null)
        }
        val web = com.blogdoumi.app.data.Json.draftFromJson(org.json.JSONObject(File(src, "draft.json").readText()))
        val d = web.copy(media = media.map { DMedia(it.id, it.kind) })   // 웹 초안의 사진 id 를 이 기기 사진에 맞춤 (순서 같음)
        val p = Post(id = "diving", created = 0, updated = 0, info = mapOf("대상" to "다이빙"), media = media, draft = d)
        val keep = File(ctx.filesDir, "reelout").apply { mkdirs() }
        Reel.makeMp4(ctx, p, hd = true) {}.copyTo(File(keep, "diving_reel_hd.mp4"), overwrite = true)   // 폰과 같은 1080 (2026-12-20 폰에서 멈춤)
        val out = Reel.makeMp4(ctx, p, hd = false) {}
        out.copyTo(File(keep, "diving_reel.mp4"), overwrite = true)
        Log.i("REELTEST", "diving: ${out.length() / 1024}KB 장면 ${d.blocks.size}")
        for (n in listOf("2_영상.mp4", "3_영상.mp4")) {   // 장면 모음 (웹 sheet 와 비교용)
            val sh = Reel.sheet(File(src, n).path)
            assertTrue("장면 모음 $n", sh != null)
            File(keep, "sheet_$n.jpg").writeBytes(java.util.Base64.getDecoder().decode(sh!!.first))
            Log.i("REELTEST", "sheet $n: 길이 ${sh.second} 저화질 ${sh.third}")
        }
        out.delete()
        Unit
    }

    // 릴스화면개선안_V01 점검: 사진 4장(세로 3·가로 1)을 앱 폴더 files/reelsrc/p1~4.jpg 에 넣었을 때만 돈다 (사진은 저장소에 넣지 않음.
    // 넣기: adb exec-in run-as com.blogdoumi.app sh -c "cat > files/reelsrc/p1.jpg" < p1.jpg).
    // 장면별 자막 자리(subAt)를 로그로 남기고, 만든 영상과 첫 장면·가로 사진 장면 프레임을 files/reelout/ 에 저장한다.
    @Test fun samplePhotoReel() = runBlocking {
        val ext = ctx.filesDir
        val pics = (1..4).map { File(ext, "reelsrc/p$it.jpg") }
        assumeTrue(pics.all { it.exists() })
        val dir = File(ctx.filesDir, "media").apply { mkdirs() }
        val media = pics.mapIndexed { k, f ->
            f.copyTo(File(dir, "reelsample_$k.jpg"), overwrite = true)
            Media("s$k", "p$k.jpg", "사진", "2026:12:19 10:00:0$k", "media/reelsample_$k.jpg", null)
        }
        val texts = listOf("980엔에 이 맛?", "도쿄 이치란 라멘", "맵기 5단계로 주문", "가성비 좋고 맛있다")
        val p = Post(
            id = "reelsample", created = 0, updated = 0, info = mapOf("대상" to "이치란"), media = media,
            draft = Draft(
                kind = "reels", title = "도쿄 이치란 라멘", pin = "도쿄 시내", hooks = listOf(texts[0]),
                blocks = texts.mapIndexed { k, t -> Block(k + 1, t, if (k == 0) 2.0 else 3.0) },
                media = media.map { DMedia(it.id, "사진") },
                card = listOf(listOf("메뉴", "돈코츠라멘"), listOf("가격", "980엔"), listOf("맵기", "5단계"), listOf("웨이팅", "10분")),
            ),
        )
        val d = p.draft!!
        media.forEachIndexed { k, m ->
            val b = Images.load(ctx, m.file, 1440)
            Log.i("REELTEST", "pos scene=${k + 1} wide=${Reel.wide(b)} at=${Reel.subAt(d, k, b, false)}")
        }
        val out = Reel.makeMp4(ctx, p) {}
        val keep = File(ext, "reelout").apply { mkdirs() }
        out.copyTo(File(keep, "reel_sample.mp4"), overwrite = true)
        val r = MediaMetadataRetriever().apply { setDataSource(out.path) }
        try {
            for ((name, us) in listOf("first_0s" to 0L, "first_1s" to 1_000_000L, "wide_9s" to 9_500_000L, "card_12s" to 12_500_000L))
                r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)!!.compress(Bitmap.CompressFormat.PNG, 100, File(keep, "$name.png").outputStream())
        } finally { r.release(); out.delete(); media.forEach { File(ctx.filesDir, it.file).delete() } }
        assertTrue(brightness(File(keep, "reel_sample.mp4"), 0) > 10)
    }

    /** us 프레임의 (빨강 평균 − 파랑 평균). 왼쪽(빨강)이 보이면 +, 오른쪽(파랑)이면 − */
    private fun redMinusBlue(r: MediaMetadataRetriever, us: Long): Double {
        val b = r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)!!
        var sum = 0.0; var n = 0
        for (y in b.height / 3 until b.height * 2 / 3 step 16) for (x in 0 until b.width step 16) { val c = b.getPixel(x, y); sum += Color.red(c) - Color.blue(c); n++ }
        return sum / n
    }

    // 릴스첫게시_점검보고_V01 (웹 reelFrame): 가로 사진은 꽉 채워 끝에서 끝까지 훑는다. 같은 사진이 두 장면(둘째는 whole)에 나와도 되고,
    // 장면마다 방향이 바뀐다 (1장면 왼→오, 2장면 오→왼). hd = true 면 인코더가 되는 한 1080×1920. 프레임은 files/reelout/pan_*.png 로 남긴다
    @Test fun widePhotoPansBothWaysAndHd() = runBlocking {
        val dir = File(ctx.filesDir, "media").apply { mkdirs() }
        val f = File(dir, "reeltest_wide.jpg")
        val w = 1600; val h = 900
        Bitmap.createBitmap(IntArray(w * h) { k -> val x = k % w; Color.rgb(230 - 200 * x / w, 60, 30 + 200 * x / w) }, w, h, Bitmap.Config.ARGB_8888)
            .compress(Bitmap.CompressFormat.JPEG, 90, f.outputStream())
        val m = Media("w1", "wide.jpg", "사진", "2026:12:19 10:00:00", "media/reeltest_wide.jpg", null)
        val p = Post(
            id = "reeltest", created = 0, updated = 0, info = mapOf("대상" to "시험"), media = listOf(m),
            draft = Draft(kind = "reels", title = "", blocks = listOf(Block(1, "메뉴판 1번째", 3.0, whole = true), Block(1, "메뉴판 2번째", 3.0, whole = true)),   // 2026-12-20: 주인공이 보이는 가로 사진은 훑지 않고 주인공을 가운데에 (horizontalVideoFollowsSwimmer). 메뉴판(whole)은 계속 훑음
                media = listOf(DMedia("w1", "사진")), card = listOf(listOf("가격", "9,000원"))),
        )
        val out = Reel.makeMp4(ctx, p, hd = true) {}
        val keep = File(ctx.filesDir, "reelout").apply { mkdirs() }
        val r = MediaMetadataRetriever().apply { setDataSource(out.path) }
        try {
            val vw = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt()
            val s1 = redMinusBlue(r, 200_000); val e1 = redMinusBlue(r, 2_800_000)
            val s2 = redMinusBlue(r, 3_200_000); val e2 = redMinusBlue(r, 5_800_000)
            Log.i("REELTEST", "pan: width=$vw scene1 %.0f→%.0f scene2 %.0f→%.0f".format(s1, e1, s2, e2))
            for ((name, us) in listOf("pan_1_start" to 200_000L, "pan_1_mid" to 1_500_000L, "pan_1_end" to 2_800_000L, "pan_2_start" to 3_200_000L))
                r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)!!.compress(Bitmap.CompressFormat.PNG, 100, File(keep, "$name.png").outputStream())
            assertTrue("1장면은 왼쪽(빨강)에서 시작해 오른쪽(파랑)으로 ($s1 → $e1)", s1 > 60 && e1 < -60)
            assertTrue("2장면은 반대로 오른쪽에서 왼쪽으로 ($s2 → $e2)", s2 < -60 && e2 > 60)
            assertTrue("크기가 이상해요 ($vw)", vw == 1080 || vw == 720)
        } finally { r.release(); out.delete(); f.delete() }
    }

    @Test fun photoReelHasBrightFirstFrameAndNoSound() = runBlocking {
        val dir = File(ctx.filesDir, "media").apply { mkdirs() }
        val f = File(dir, "reeltest_photo.jpg")
        Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200, 120, 60)) }
            .compress(Bitmap.CompressFormat.JPEG, 90, f.outputStream())
        val out = Reel.makeMp4(ctx, post(Media("p1", "photo.jpg", "사진", "2026:12:19 10:00:00", "media/reeltest_photo.jpg", null), "사진").copy(music = "")) {}   // 배경 음악 없음
        try {
            val first = brightness(out, 0)
            Log.i("REELTEST", "photo: firstBrightness=%.1f".format(first))
            assertTrue("첫 프레임이 검어요 ($first)", first > 10)
            assertNull("사진만 있는 릴스에 소리 트랙이 있어요", audioDb(out))
        } finally { out.delete(); f.delete() }
    }

    // 배경 음악: 사진 1장 + 잔잔한 로파이 → 소리 트랙이 생기고 RMS 가 0 이 아님 (사진만이라 볼륨 0.8)
    @Test fun photoReelWithMusicHasSound() = runBlocking {
        val dir = File(ctx.filesDir, "media").apply { mkdirs() }
        val f = File(dir, "reeltest_music.jpg")
        Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(60, 120, 200)) }
            .compress(Bitmap.CompressFormat.JPEG, 90, f.outputStream())
        val out = Reel.makeMp4(ctx, post(Media("p2", "photo.jpg", "사진", "2026:12:19 10:00:00", "media/reeltest_music.jpg", null), "사진").copy(music = "lofi")) {}
        try {
            val db = audioDb(out)
            val r = MediaMetadataRetriever().apply { setDataSource(out.path) }
            val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong(); r.release()
            Log.i("REELTEST", "music: audioDb=%.1f durationMs=%d".format(db ?: -999.0, ms))
            assertTrue("배경 음악 소리 트랙이 없거나 조용해요 ($db)", db != null && db > -40)
            assertEquals(4800.0, ms.toDouble(), 150.0)   // 장면 2초 + 정보 카드 2.8초
        } finally { out.delete(); f.delete() }
    }
}
