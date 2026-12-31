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

    // ---------- 화면 모양 V03 (2026-12-30): 화소로 확인 ----------
    private val LIME = 0xFFC8FF3D.toInt()
    private val RED = 0xFFE0392B.toInt()
    private val INK = 0xFF0B0D12.toInt()

    private fun shot(d: Draft, i: Int, src: Bitmap?, t: Float, sec: Float = 3f): Bitmap {
        return Bitmap.createBitmap(Reel.W, Reel.H, Bitmap.Config.ARGB_8888).also { Reel.frame(android.graphics.Canvas(it), d, i, src, t, sec, false) }
    }

    /** 칸(u 단위) 안에서 그 색(±12)인 화소의 비율 % */
    private fun share(b: Bitmap, c: Int, l: Int, t: Int, r: Int, bt: Int): Double {
        var n = 0; var all = 0
        for (y in t * 2 until bt * 2) for (x in l * 2 until r * 2) {
            val v = b.getPixel(x, y); all++
            if (maxOf(kotlin.math.abs(Color.red(v) - Color.red(c)), kotlin.math.abs(Color.green(v) - Color.green(c)), kotlin.math.abs(Color.blue(v) - Color.blue(c))) <= 12) n++
        }
        return 100.0 * n / all
    }

    private fun solid(w: Int, h: Int, c: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(c) }

    /** 끝 '한 장 정리': 흰 표·검은 머리·라임/빨강 이름표, 저장 권유(라임) → 보내기 권유(빨강), [광고]. 줄이 없으면 권유만. files/endcard.png 에도 남긴다 */
    @Test fun endCardDrawsTableAndTwoAsks() {
        val more = """{"cardHead":"주문할 때 꺼내 보게 저장","cardShare":"맛집 찾는 친구에게 보내기","cardName":"성수 파스타집","cardFoot":"2026년 12월 방문 기준","cardSec":4.5}"""
        val d = Draft(kind = "reels", title = "제목", ad = "[광고]", blocks = listOf(Block(1, "a", 2.0)), extra = more,
            card = listOf(listOf("메뉴", "파스타 1.8만원"), listOf("사리", "라면, 우동, 당면, 쫄면 각 3,000원"), listOf("주차", "건물 1시간"), listOf("주의", "월요일 쉬어요")))
        val src = solid(720, 1280, Color.rgb(40, 90, 160))
        val a = shot(d, 1, src, 1.5f); val b = shot(d, 1, src, 3.5f)
        val none = shot(d.copy(card = emptyList()), 1, src, 1.5f)
        val old = shot(Draft(kind = "reels", title = "예전 초안", blocks = listOf(Block(1, "a", 2.0)), card = listOf(listOf("가격", "9,000원"))), 1, null, 1.5f)
        val out = Bitmap.createBitmap(Reel.W * 4, Reel.H, Bitmap.Config.ARGB_8888)
        listOf(a, b, none, old).forEachIndexed { i, x -> android.graphics.Canvas(out).drawBitmap(x, (i * Reel.W).toFloat(), 0f, null) }
        File(ctx.filesDir, "endcard.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("검은 머리", share(a, INK, 30, 126, 60, 164) > 90)
        assertTrue("흰 표", share(a, Color.WHITE, 26, 180, 326, 370) > 60)
        assertTrue("라임 이름표", share(a, LIME, 40, 178, 84, 203) > 20)
        assertTrue("가격은 빨강", share(a, RED, 96, 178, 310, 203) > 1)
        assertTrue("대표 가격만 빨강", share(a, RED, 96, 212, 310, 262) == 0.0)
        assertTrue("주의는 빨강 이름표", share(a, RED, 37, 317, 87, 345) > 20)
        val ask = { x: Bitmap, c: Int -> share(x, c, 40, 383, 312, 413) }
        assertTrue("먼저 저장 권유 ${ask(a, LIME)} ${ask(a, RED)}", ask(a, LIME) > 25 && ask(a, RED) < 1)
        assertTrue("나중에 보내기 권유 ${ask(b, LIME)} ${ask(b, RED)}", ask(b, RED) > 25 && ask(b, LIME) < 1)
        for (x in listOf(a, b, none)) assertTrue("[광고]", share(x, Color.WHITE, 15, 94, 57, 116) > 60)
        assertTrue("줄이 없으면 표도 없음", share(none, Color.WHITE, 26, 180, 326, 200) < 1)
        val early = shot(d, 1, src, 0.4f)   // 줄은 하나씩 들어온다: 첫 줄이 보일 때 넷째 줄은 아직
        assertTrue("한 줄씩", share(early, LIME, 40, 178, 84, 203) > 20 && share(early, RED, 37, 317, 87, 345) == 0.0)
        assertTrue("예전 초안", share(old, Color.WHITE, 26, 180, 326, 200) > 60 && share(old, LIME, 40, 215, 312, 260) > 10)
        assertTrue(!com.blogdoumi.app.model.Rules.hasCard(Draft(kind = "reels", blocks = listOf(Block(1, "a", 2.0)))))
    }

    /** 색 낱말은 라임, 없으면 숫자만. 두 덩어리 자막은 뒷부분에서 바뀌고, 순서 번호·가격 스티커·위치 칩·예고가 제자리에 */
    @Test fun hiWordStepBadgeAndChips() {
        val src = solid(720, 1280, Color.rgb(90, 90, 90))
        fun d(vararg b: Block) = Draft(kind = "reels", title = "", ad = "[광고]", pin = "태백 황지동", blocks = b.toList(), extra = """{"badge":["1인분","11,000원"],"tease":"끝에 한 장 정리!"}""")
        val lime = { b: Bitmap -> share(b, LIME, 18, 360, 300, 408) }
        val x = """{"hi":"물닭갈비","step":"채소"}"""
        val all = d(Block(1, "국물이 있는 닭갈비", 3.0, extra = """{"hi":"국물"}"""), Block(1, "태백에만 있는 물닭갈비", 3.0, extra = x), Block(1, "그냥 자막", 3.0), Block(1, "듬뿍", 3.0, extra = x),
            Block(1, "사장님이 직접 끓여 주세요", 3.0))
        val first = shot(all, 0, src, 1f)
        assertTrue("첫 자막은 위쪽 라임", share(first, LIME, 18, 160, 342, 205) > 2)
        assertTrue("가격 스티커", share(first, RED, 240, 245, 335, 335) > 40)
        val a = shot(all, 1, src, 0.8f); val b = shot(all, 1, src, 2f)
        assertTrue("앞 덩어리엔 색 낱말이 없음 ${lime(a)}", lime(a) == 0.0)
        assertTrue("뒷 덩어리 ${lime(b)}", lime(b) > 5)
        assertTrue("위치 칩", share(b, INK, 130, 322, 230, 344) > 30)
        assertTrue("순서 번호", share(b, LIME, 130, 104, 180, 132) > 15)
        val c = shot(all, 2, src, 1f)
        assertTrue("색 낱말·숫자가 없으면 흰색만", lime(c) == 0.0)
        assertTrue("예고 칩", share(c, LIME, 100, 322, 260, 344) > 20)
        val e = shot(all, 4, src, 2.5f)
        assertTrue("뒤 덩어리에 색 낱말이 없으면 통째로 라임 ${lime(e)}", lime(e) > 5 && share(e, Color.WHITE, 18, 360, 300, 408) < 0.2)
        assertTrue("앞 덩어리는 흰색", lime(shot(all, 4, src, 0.6f)) == 0.0)
        assertTrue("스티커는 첫 장면만", share(c, RED, 240, 245, 335, 335) == 0.0)
        // 두 줄 자막은 아랫변이 64% 안에 들게 올라가고, 위치 칩은 올라간 자막 바로 위에 (겹치지 않게)
        val two = shot(d(Block(1, "", 3.0), Block(1, "아주아주기다란띄어쓰기없는자막입니다", 3.0)), 1, src, 1f)
        fun rows(c: Int) = (300 * 2 until 440 * 2).filter { y -> (18 * 2 until 300 * 2).count { x -> two.getPixel(x, y) == c } > 40 }
        assertTrue("자막 아랫변 ${rows(Color.WHITE).max() / 2}u", rows(Color.WHITE).max() / 2 <= 410)
        val dark = rows(INK); val chip = dark.zipWithNext().first { (p, q) -> q - p > 1 }.first - dark.first()
        assertTrue("칩(28u)과 자막이 떨어져 있음 ${chip / 2}u", chip / 2 in 24..30)
        val hue = shot(d(Block(1, "", 3.0), Block(1, "맵기 3단계", 3.0, extra = """{"hi":"볶음밥"}""")), 1, src, 1f)
        assertTrue("색 낱말이 이 자막에 없으면 숫자도 안 칠한다", lime(hue) == 0.0)
        for (f in listOf(first, a, b, c, shot(all, 1, src, 0f))) assertTrue("[광고]", share(f, Color.WHITE, 15, 94, 57, 116) > 60)
    }

    /** '잠깐!' 장면은 흑백 + 어둡게, 자막은 빨강. 장면이 바뀌는 순간 두 칸은 밝게 번진다 */
    @Test fun stopSceneIsGrayAndCutsRush() {
        val src = solid(720, 1280, Color.rgb(200, 80, 40))
        val d = Draft(kind = "reels", blocks = listOf(Block(1, "", 3.0), Block(1, "", 3.0, extra = """{"stop":true}"""), Block(1, "", 3.0), Block(1, "잠깐! 반만 먹은 거예요", 3.0, extra = """{"stop":true,"hi":"반만"}""")))
        val g = shot(d, 1, src, 1f).getPixel(100, 900)
        val n = shot(d, 2, src, 1f).getPixel(100, 900)
        assertTrue("흑백 ${Integer.toHexString(g)}", maxOf(Color.red(g), Color.green(g), Color.blue(g)) - minOf(Color.red(g), Color.green(g), Color.blue(g)) <= 6)
        assertTrue("어둡게", Color.red(g) in 45..75)   // 밝기 (.3·.59·.11) ≈ 111 의 절반
        assertEquals("다른 장면은 색 그대로", Color.rgb(200, 80, 40), n)
        val w = shot(d, 3, src, 0.9f)
        assertTrue("가운데 큰 '잠깐!'", share(w, 0xFFFF5A45.toInt(), 90, 262, 270, 326) > 15)
        val r = shot(d, 2, src, 0f).getPixel(100, 640)
        assertTrue("바뀌는 순간은 밝다 ${Integer.toHexString(r)}", Color.blue(r) > Color.blue(n) + 10)
        // 가로줄 무늬는 위아래로 번져 옅어진다
        val bars = Bitmap.createBitmap(IntArray(720 * 1280) { k -> if (k / 720 / 20 % 2 == 0) Color.BLACK else Color.WHITE }, 720, 1280, Bitmap.Config.ARGB_8888)
        fun span(t: Float): Int { val b = shot(d, 2, bars, t); val v = (500 until 700).map { Color.green(b.getPixel(360, it)) }; return v.max() - v.min() }
        assertTrue("번짐 ${span(0f)} < ${span(1f)}", span(0f) < 160 && span(1f) > 240)
    }

    /** 액자: 가로로 긴 메뉴판의 왼쪽 끝·오른쪽 끝이 한 화면에 다 보이고, 흰 테두리, 뒤는 어두운 흐린 배경 */
    @Test fun wholePhotoIsFramed() {
        val w = 1600; val h = 900
        val src = Bitmap.createBitmap(IntArray(w * h) { k -> if (k % w < 200) Color.RED else if (k % w >= 1400) Color.BLUE else Color.rgb(230, 230, 230) }, w, h, Bitmap.Config.ARGB_8888)
        val d = Draft(kind = "reels", blocks = listOf(Block(1, "", 3.0), Block(1, "", 3.0, whole = true), Block(1, "", 3.0)))
        val b = shot(d, 1, src, 1.5f)
        assertTrue("왼쪽 끝", share(b, Color.RED, 14, 165, 60, 310) > 40)
        assertTrue("오른쪽 끝", share(b, Color.BLUE, 300, 165, 346, 310) > 40)
        assertTrue("흰 테두리", share(b, Color.WHITE, 0, 130, 360, 345) > 0.8)
        val bg = b.getPixel(360, 1200)
        assertTrue("어두운 배경 ${Integer.toHexString(bg)}", Color.green(bg) in 70..120)
        // whole 이 아니면 액자 없이: 전체가 보이다가 다가가 양 끝은 화면 밖으로 (2026-12-30)
        assertTrue("처음엔 끝까지 보임", share(shot(d, 2, src, .3f), Color.RED, 2, 240, 30, 300) > 90)
        val near = shot(d, 2, src, 2.9f)
        assertTrue("다가간 뒤", share(near, Color.RED, 0, 240, 30, 360) < 1 && share(near, Color.rgb(230, 230, 230), 100, 240, 260, 360) > 90)
    }

    /** 효과음: 첫 장면엔 없고, 장면이 바뀌는 자리마다 (끝 카드 포함) 소리가 난다 */
    @Test fun effectsLandOnCuts() {
        val r = com.blogdoumi.app.media.Sound.RATE
        val d = Draft(kind = "reels", card = listOf(listOf("가격", "1원")), blocks = listOf(Block(1, sec = 1.0), Block(1, sec = 1.0), Block(1, sec = 1.0, extra = """{"step":"가"}"""), Block(1, sec = 1.0, extra = """{"stop":true}""")))
        val out = ShortArray(r * 6)
        com.blogdoumi.app.media.Sound.fx(ctx, d, List(4) { r }, out)
        fun peak(a: Double, b: Double) = ((a * r).toInt() until (b * r).toInt()).maxOf { kotlin.math.abs(out[it].toInt()) }
        val first = (1..4).map { k -> (k * r until out.size).first { kotlin.math.abs(out[it].toInt()) > 300 } * 1000.0 / r - k * 1000 }
        Log.i("REELTEST", "fx peaks=${(1..4).map { peak(it.toDouble(), it + .9) }} firstMs=$first")
        assertEquals("첫 장면은 조용", 0, peak(0.0, 1.0))
        for (k in 1..4) assertTrue("장면 $k", peak(k.toDouble(), k + .5) > 1000)
        assertTrue("장면이 바뀌고 0.12초 안에 $first", first.all { it < 120 })
    }

    /** 웹 견본과 눈으로 비교 (files/reelsrc/ref/ 에 웹 견본 재료와 draft.json 을 넣었을 때만): 웹 cmp.py 와 같은 장면·시각을 files/reelout/ref.png 로, 실제 영상을 ref.mp4 로 */
    @Test fun webReferenceSheet() = runBlocking {
        val dir = File(ctx.filesDir, "reelsrc/ref")
        assumeTrue(File(dir, "draft.json").exists())
        val names = listOf("a.mp4", "b.mp4", "shop.jpg", "b.mp4", "c.mp4", "d.mp4", "menu.jpg", "b.mp4", "e.mp4")
        val media = names.mapIndexed { k, n -> Media("m$k", n, if (n.endsWith(".mp4")) "영상" else "사진", "", "reelsrc/ref/$n", null) }
        fun draft(f: String) = com.blogdoumi.app.data.Json.draftFromJson(org.json.JSONObject(File(dir, f).readText())).let { x -> x.copy(media = media.map { DMedia(it.id, it.kind) }) }
        val times = listOf(0 to .8f, 1 to .6f, 1 to 2f, 2 to .6f, 2 to 2f, 3 to 1.2f, 4 to .6f, 4 to 2f, 5 to 1.2f, 7 to .5f, 7 to 2f, 9 to 1.5f, 9 to 3.6f, 3 to .03f)
        val short = listOf(0 to .8f, 1 to .6f, 1 to 2f, 2 to .6f, 2 to 2f, 3 to 1.2f, 4 to 1.2f, 6 to 2f, 7 to .5f, 7 to 2f, 8 to .6f, 8 to 2f, 9 to 1.5f, 9 to 3.4f)
        val keep = File(ctx.filesDir, "reelout").apply { mkdirs() }
        for ((name, list) in listOf("ref" to short, "ex" to times)) {   // 보통 견본(draft.json) · 극단 견본(ex.json: 광고·6줄 표·긴 자막)
        val d = draft(if (name == "ref") "draft.json" else "ex.json")
        val sheet = Bitmap.createBitmap(360 * 7, 640 * 2, Bitmap.Config.ARGB_8888)
        list.forEachIndexed { k, (i, t) ->
            val m = media.getOrElse(i) { media.last() }
            val vid = m.kind == "영상"
            suspend fun at(s: Float) = com.blogdoumi.app.media.Clip.decode(File(ctx.filesDir, m.file).path, 1, 0, (s * 1_000_000).toLong(), 1.0, 1280) {}
            val src = if (vid) at(minOf(3.9f, t)) else Images.load(ctx, m.file, 1440)
            val b = Bitmap.createBitmap(Reel.W, Reel.H, Bitmap.Config.ARGB_8888)
            Reel.frame(android.graphics.Canvas(b), d, i, src, t, d.blocks.getOrNull(i)?.sec?.toFloat() ?: 4.5f, vid, Reel.aimSee(src), Reel.toneSee(if (vid) at(.3f) else src, vid))
            android.graphics.Canvas(sheet).drawBitmap(b, null, android.graphics.Rect(k % 7 * 360, k / 7 * 640, k % 7 * 360 + 360, k / 7 * 640 + 640), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            File(keep, "${name}_%02d.png".format(k)).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        File(keep, "$name.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val out = Reel.makeMp4(ctx, Post(id = "ref", created = 0, updated = 0, media = media, draft = draft("draft.json"), music = "beat"), hd = true) {}
        Log.i("REELTEST", "ref: ${Reel.made} stills=${Reel.stills} ${out.length() / 1024}KB")
        out.copyTo(File(keep, "ref.mp4"), overwrite = true); out.delete()
        assertEquals(0, Reel.stills)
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
    // 전체를 보여 줄 때도 다가간 뒤에도 사람이 화면 밖으로 안 나가고, 다가간 뒤에는 원본에서보다 가운데에 가까운지 (작은 영상이라 흐려지지 않게 1.16배까지만 다가감). 프레임은 files/reelout/aim_*.png 로 남김 (화면 확인용)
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
                for (y in (b.height * 0.3).toInt() until (b.height * 0.6).toInt() step 2) for (x in 0 until b.width step 2) {
                    val c = b.getPixel(x, y)
                    if (Color.red(c) + Color.green(c) + Color.blue(c) < 120) { sx += x; n++ }
                }
                val at = if (n > 20) sx / n / b.width else -1.0
                if (ms < 4000) xs.add(at)
                Log.i("REELTEST", "aim t=${ms}ms 사람 가로 위치=%.3f (점 $n)".format(at))
            }
        } finally { r.release(); out.delete(); f.delete() }
        assertTrue("사람이 늘 화면 안 $xs", xs.all { it in 0.15..0.85 })
        assertTrue("다가간 뒤(3.6초, 원본 70%)는 가운데 쪽으로 $xs", xs.last() < 0.695)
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
    // 만든 영상과 첫 장면·가로 사진 장면 프레임을 files/reelout/ 에 저장한다.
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

    // 사용자 2026-12-30 "큰 화면 보여줬다가 확대" (웹 reelPic, s12): 가로 장면은 왼쪽 끝·오른쪽 끝이 다 보이다가 주인공 쪽으로 다가간다. 세로는 1.12배만
    @Test fun wideShowsAllThenZooms() {
        fun at(b: Bitmap, x: Int): Int { val v = b.getPixel(x, 540); return Color.red(v) - Color.blue(v) }   // 왼쪽(빨강)이면 +, 오른쪽(파랑)이면 −
        fun ramp(w: Int, h: Int) = Bitmap.createBitmap(IntArray(w * h) { k -> val x = k % w; Color.rgb(230 - 200 * x / w, 60, 30 + 200 * x / w) }, w, h, Bitmap.Config.ARGB_8888)
        val d = Draft(kind = "reels", blocks = List(3) { Block(1, "", 3.0) })
        fun draw(src: Bitmap, t: Float, cx: Float?) = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888).also { Reel.frame(android.graphics.Canvas(it), d, 1, src, t, 3f, true, cx) }
        val wide = ramp(1920, 1080)
        val whole = draw(wide, .3f, .75f); val near = draw(wide, 2.8f, .75f)
        val got = listOf(at(whole, 6), at(whole, 713), at(near, 6), at(near, 360), at(near, 713))
        Log.i("REELTEST", "whole→near $got")
        assertTrue("처음엔 양 끝이 다 보임 $got", got[0] > 180 && got[1] < -180)
        assertTrue("그다음 주인공(75%)이 가운데 $got", got[3] in -120..-80 && got[2] < 60)
        val tall = ramp(1080, 1920)
        val g = listOf(at(draw(tall, .3f, null), 6), at(draw(tall, 2.8f, null), 6))
        assertTrue("세로는 꽉 찬 화면에서 살짝만 $g", g[0] > 180 && g[1] in 140..185)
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
