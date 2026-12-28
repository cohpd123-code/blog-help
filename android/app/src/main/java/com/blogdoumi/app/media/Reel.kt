package com.blogdoumi.app.media

import kotlinx.coroutines.sync.withLock
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.os.Build
import android.view.Surface
import com.blogdoumi.app.model.Block
import com.blogdoumi.app.model.Draft
import com.blogdoumi.app.model.Media
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.model.Rules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import android.util.Log
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class ReelError(message: String) : Exception(message)

// 릴스 영상 (설계 8장, 서버명세 8.4). 미리보기(ReelView)와 저장 영상이 같은 frame() 으로 그린다.
object Reel {
    const val W = 720
    const val H = 1280
    private const val U = 2f                     // W / 360
    private const val FPS = 30
    private const val MIME = "video/avc"
    private const val NO_ENCODER = "이 폰에서는 영상 만들기가 안 돼요. [사진만 저장]을 써 주세요"
    private const val FAIL = "영상 만들기가 멈췄어요. 한 번 더 눌러 주세요"
    /** 다른 기기에서 고른 사진·영상은 이 폰에 작은 미리보기만 있어 크게 늘리면 깨지고 영상은 멈춘다 → 만들지 않고 안내 */
    /** 다른 기기에서 올린 영상 사본(vr)을 아직 받는 중 (웹 reelErr 'fetching') */
    const val FETCHING = "다른 기기에서 올린 영상을 받는 중이에요. 잠시 뒤 다시 눌러 주세요"
    const val NO_SRC = "이 릴스의 영상·사진 원본이 이 폰에 없어요 (다른 기기에서 고른 것). 원본이 있는 기기에서 만들거나, 정보 탭에서 이 폰의 사진·영상으로 다시 골라 주세요"
    private const val INK = 0xFF111111.toInt()

    private val heavy: Typeface =
        if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, 800, false) else Typeface.DEFAULT_BOLD

    /** 장면 초 (없거나 0 이면 2, 웹 b.sec || 2) */
    fun secOf(b: Block): Float = (b.sec?.takeIf { it != 0.0 } ?: 2.0).toFloat()

    /** 장면의 원본 사진·영상 (웹 p.media.find(x => x.id === d.media[b.media - 1]?.file)) */
    fun sceneMedia(p: Post, d: Draft, b: Block): Media? {
        val n = b.media ?: return null
        val mm = d.media.getOrNull(n - 1) ?: return null
        return p.media.find { it.id == mm.file }
    }

    /** 장면 i, 장면 시작 후 t초 한 프레임 (720×1280 좌표). 순서: 배경 → 사진/영상 → 커버 → 자막 → [광고] 배지(맨 위) */
    fun frame(c: Canvas, d: Draft, i: Int, src: Bitmap?, t: Float, sec: Float, isVideo: Boolean, cx: Float? = null, tone: DoubleArray? = null) {
        c.drawColor(INK)
        val pic = picPaint(tone)
        if (i == d.blocks.size) return card(c, d, src, t, cx ?: 0.5f, pic)                         // 마지막 정보 카드 (i = 장면 수)
        // 릴스화면개선안_V01: 1.8배 디테일 컷은 뺐다. 릴스첫게시_점검보고_V01 (2026-12-20, 웹 reelFrame): 가로·정사각 사진과 메뉴판처럼
        // 끝까지 읽어야 하는 장면(whole)은 화면을 꽉 채우고 끝에서 끝까지 천천히 훑는다(pan). 가로 2.2배 넘는 파노라마만 전체 보기 + 흐린 배경(fit)
        val fit = pano(src)
        val pan = !fit && (wide(src) || d.blocks.getOrNull(i)?.whole == true)
        if (ok(src)) {
            val sw = src!!.width.toFloat()
            val sh = src.height.toFloat()
            val k = if (sec > 0f) t / sec else 0f
            val punch = if (i != 0) 1f else 1f + 0.12f * (1f - (t / 0.4f).coerceAtMost(1f)).let { it * it }   // 첫 장면 0.4초 동안 살짝 다가오며 시작 (영상도)
            val move = if (isVideo || pan || i == 0) 1f else if (i % 2 == 1) 1.06f - 0.06f * k else 1f + 0.06f * k   // 사진은 천천히 다가가기·물러나기를 번갈아 (6%)
            val aim = if (fit || d.blocks.getOrNull(i)?.whole == true) null else cx
            if (aim != null) {   // 주인공(사람·물고기)을 화면 가운데에 (웹 reelFrame 2026-12-20): 영상은 따라가고, 사진은 화면 폭 6%만 천천히 흐름
                val s = max(W / sw, H / sh) * punch * move
                val dw = sw * s
                val dh = sh * s
                val drift = if (isVideo) 0f else (if (i % 2 == 1) -1 else 1) * (k - 0.5f) * 0.06f * W
                val x = min(0f, max(W - dw, W / 2 - aim * dw + drift))
                c.drawBitmap(src, null, RectF(x, (H - dh) / 2, x + dw, (H + dh) / 2), pic)
            } else if (pan && !isVideo) {   // 주인공이 없는 가로 사진(풍경)·메뉴판만 끝에서 끝까지 훑음. 가로 영상은 이미 움직이니 가운데 고정
                val s = max(W / sw, H / sh) * punch
                val e = k * k * (3 - 2 * k)                                       // 처음·끝은 천천히
                val q = if (i % 2 == 1) 1 - e else e                               // 장면마다 방향을 번갈아
                val x = -(sw * s - W) * q
                val y = -(sh * s - H) * q
                c.drawBitmap(src, null, RectF(x, y, x + sw * s, y + sh * s), pic)
            } else if (fit) {
                val bg = max(W / sw, H / sh) * 1.1f
                c.drawBitmap(blur(src, bg), null, RectF((W - sw * bg) / 2, (H - sh * bg) / 2, (W + sw * bg) / 2, (H + sh * bg) / 2), dim)
                c.drawColor(Color.argb(64, 0, 0, 0))                               // rgba(0,0,0,.25)
                val s = W / sw * FIT_ZOOM * punch * move
                c.drawBitmap(src, null, RectF((W - sw * s) / 2, H * FIT_Y - sh * s / 2, (W + sw * s) / 2, H * FIT_Y + sh * s / 2), pic)
            } else {
                val s = max(W / sw, H / sh) * punch * move                       // cover: 꽉 채우고 넘치는 부분은 잘림
                c.drawBitmap(src, null, RectF((W - sw * s) / 2, (H - sh * s) / 2, (W + sw * s) / 2, (H + sh * s) / 2), pic)
            }
        }
        // 인스타가 위 14%·아래 35%를 가리므로 그 사이에 (웹과 같음: 커버 24%, 자막 26% 또는 60%, 광고 93u)
        val b = d.blocks.getOrNull(i)
        val sub = b?.text.orEmpty()
        val cover = i == 0 && d.title.isNotEmpty() && sub.isEmpty()              // 첫 장면은 훅 하나만 크게 (R-01). 훅 자막이 없을 때만 커버 문구
        if (cover) box(c, d.title, H * 0.24f, 26f, Color.WHITE, INK)
        val a = if (i == 0) 1f else (t / 0.25f).coerceAtMost(1f)                  // 둘째 장면부터 자막이 0.25초 동안 떠오름
        val at = subAt(d, i, src, cover)
        val y = H * at + (1 - a) * 12 * U
        val tall = if (sub.isNotEmpty()) say(c, sub, y, a, big = i == 0) else 0f   // 첫 장면 훅은 크게 (R-01)
        if (i == 1 && !d.pin.isNullOrEmpty()) {                                   // 둘째 장면 위치 칩: 자막이 위면 자막 아래, 아래면 자막 위
            val up = at > 0.5f
            pill(c, "📍 " + d.pin, y + (if (up) -1 else 1) * (tall / 2 + 24 * U), a)
        }
        adMark(c, d)
    }

    /** 사진·영상을 그리는 붓. tone = 명암 펴기 [b, g] → (x - b) × g (웹 toneOn) */
    private fun picPaint(tone: DoubleArray?) = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        if (tone != null) {
            val g = tone[1].toFloat(); val o = (-tone[0] * tone[1]).toFloat()
            colorFilter = android.graphics.ColorMatrixColorFilter(floatArrayOf(g, 0f, 0f, 0f, o, 0f, g, 0f, 0f, o, 0f, 0f, g, 0f, o, 0f, 0f, 0f, 1f, 0f))
        }
    }

    private fun ok(src: Bitmap?) = src != null && !src.isRecycled && src.width > 0 && src.height > 0

    private const val FIT_Y = 0.47f      // 전체 보기 사진의 가운데 높이 (인스타가 가리는 위 14%·아래 35% 사이)
    private const val FIT_ZOOM = 1.15f   // 양옆 7%만 잘라 조금 크게

    /** 가로·정사각 사진·가로 영상 (세로 3:4 보다 넓으면) → 꽉 채워 훑기 (웹 wideOf 가 true 이거나 'pano') */
    internal fun wide(src: Bitmap?): Boolean = ok(src) && src!!.width.toFloat() / src.height > 0.8f

    /** 가로 2.2배 넘는 파노라마 → 전체 보기 + 흐린 배경 (웹 wideOf === 'pano') */
    internal fun pano(src: Bitmap?): Boolean = ok(src) && src!!.width.toFloat() / src.height > 2.2f

    /** 자막 세로 자리 (화면 높이 비율). 파노라마 전체 보기는 사진 윗변 바로 위, 단 [광고] 표시 아래(24.5%)부터 (웹 fitSub). 그 밖(훑기 포함)은 subY */
    internal fun subAt(d: Draft, i: Int, src: Bitmap?, cover: Boolean): Float =
        if (pano(src)) max(0.245f, FIT_Y - src!!.height.toFloat() * W * FIT_ZOOM / src.width / H / 2 - 0.05f) else subY(d, i, src, cover)

    // 흐린 배경 (웹 blur(18px) brightness(.55)). 회의: RenderEffect 는 안드로이드 12 이상·하드웨어 캔버스에서만 되고 영상 인코딩 캔버스·미리보기에서
    // 결과가 달라질 수 있어, 모든 버전에서 같은 '줄였다가 부드럽게 키우기'로 한다 (출력 기준 약 24px 덩어리 → 18px 흐림과 비슷). 밝기는 색 행렬 0.55.
    private val dim = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setScale(0.55f, 0.55f, 0.55f, 1f) })
    }
    private var blurKey: Bitmap? = null
    private var blurOut: Bitmap? = null

    /** src 를 화면 배율 scale 로 깔 때 쓸 흐린 그림 (마지막 하나만 기억: 사진 장면은 한 번만 만든다) */
    @Synchronized
    private fun blur(src: Bitmap, scale: Float): Bitmap {
        if (blurKey === src) blurOut?.let { return it }
        val tw = max(1f, src.width * scale / 24).roundToInt()
        val th = max(1f, src.height * scale / 24).roundToInt()
        var b = src
        while (b.width / 2 >= tw * 2 && b.height / 2 >= 2) {                     // 반씩 줄여 가며 (한 번에 줄이면 깜빡이는 점이 생김)
            val n = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
            if (b !== src) b.recycle()
            b = n
        }
        val small = Bitmap.createScaledBitmap(b, tw, th, true)
        if (b !== src && b !== small) b.recycle()
        val out = Bitmap.createScaledBitmap(small, tw * 4, th * 4, true)         // 한 번 더 부드럽게 키워 마름모 무늬를 없앰
        if (small !== out) small.recycle()
        blurKey = src
        blurOut = out
        return out
    }

    /** [광고] 배지. 법적 표시: 정보 카드까지 모든 프레임 처음부터 끝까지 */
    private fun adMark(c: Canvas, d: Draft) {
        if (d.ad.isNullOrEmpty()) return
        c.drawRoundRect(14 * U, 93 * U, (14 + 44) * U, (93 + 24) * U, 5 * U, 5 * U, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        val p = textPaint(13 * U, INK)
        val fm = p.fontMetrics
        c.drawText("광고", 36 * U, 105.5f * U - (fm.ascent + fm.descent) / 2, p)
    }

    private fun alpha(color: Int, a: Float) = Color.argb((Color.alpha(color) * a).roundToInt(), Color.red(color), Color.green(color), Color.blue(color))

    /** 가운데 맞춘 글자를 세로 가운데 y 에. max 보다 넓으면 가로로 줄임 (canvas fillText maxWidth) */
    private fun mid(c: Canvas, txt: String, x: Float, y: Float, p: Paint, maxW: Float = Float.MAX_VALUE) {
        val w = p.measureText(txt)
        val sx = p.textScaleX
        if (w > maxW) p.textScaleX = sx * maxW / w
        val fm = p.fontMetrics
        c.drawText(txt, x, y - (fm.ascent + fm.descent) / 2, p)
        p.textScaleX = sx
    }

    /** 흰 알약 칩 하나 (웹 pill) */
    /** 오른쪽 인스타 버튼 줄 폭 (R-03): 화면 높이 45% 아래 줄은 오른쪽 44u 를 비운다 (웹 SIDE) */
    internal fun side(y: Float): Float = if (y > H * 0.45f) 44 * U else 0f

    private fun pill(c: Canvas, txt: String, y: Float, a: Float) {
        val W = Reel.W - side(y)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = heavy; textSize = 15 * U; textAlign = Paint.Align.CENTER; color = alpha(0xFF16181B.toInt(), a) }
        val w = minOf(W - 48 * U, p.measureText(txt) + 26 * U)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb((242 * a).roundToInt(), 255, 255, 255)
            setShadowLayer(4 * U, 0f, 0f, Color.argb((64 * a).roundToInt(), 0, 0, 0))
        }
        c.drawRoundRect((W - w) / 2, y - 16 * U, (W + w) / 2, y + 16 * U, 16 * U, 16 * U, bg)
        mid(c, txt, W / 2f, y + U, p, W - 64 * U)
    }

    /** 마지막 정보 카드 (웹 reelCard): 마지막 장면 사진을 어둡게 깔고 '가기 전에 저장해 두세요' + [이름, 값] 줄 */
    private fun card(c: Canvas, d: Draft, src: Bitmap?, t: Float, cx: Float, pic: Paint) {
        val a = (t / 0.25f).coerceAtMost(1f)
        if (ok(src)) {
            val s = max(W / src!!.width.toFloat(), H / src.height.toFloat()) * 1.05f
            val dw = src.width * s
            val dh = src.height * s
            val x = min(0f, max(W - dw, W / 2 - cx * dw))                        // 마지막 장면처럼 주인공을 가운데에
            c.drawBitmap(src, null, RectF(x, (H - dh) / 2, x + dw, (H + dh) / 2), pic)
        }
        c.drawColor(Color.argb((0.62f * a * 255).roundToInt(), 12, 13, 15))
        // 위 노란 띠 = 저장 권유(서버 card_head), 아래 흰 알약 = 보내기 권유(cardShare, 0.6초 뒤 떠오르고 1.4초에 한 번 톡). 웹 reelCard 와 같게 (2026-12-20 11명 회의)
        val none = d.card.isNullOrEmpty()   // 줄이 없으면 띠·알약을 가운데로 모은다
        val top = H * (if (none) 0.34f else 0.21f)
        val rise = (1 - a) * 12 * U
        val head = Rules.draftStr(d, "cardHead") ?: if (!d.ad.isNullOrEmpty()) "저장해 두고 확인하세요" else "가기 전에 저장해 두세요"
        val hp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = black; textAlign = Paint.Align.CENTER; color = alpha(0xFF16181B.toInt(), a) }
        var fs = 18
        while (fs > 15) { hp.textSize = fs * U; if (hp.measureText(head) + 28 * U <= W - 48 * U) break; fs-- }
        hp.textSize = fs * U
        val hw = minOf(W - 48 * U, hp.measureText(head) + 28 * U)
        c.drawRoundRect((W - hw) / 2, top - 17 * U + rise, (W + hw) / 2, top + 17 * U + rise, 3 * U, 3 * U, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = alpha(0xFFFFE38A.toInt(), a) })
        mid(c, head, W / 2f, top + U + rise, hp, hw - 20 * U)
        val rows = d.card.orEmpty().take(5)
        val y0 = H * 0.30f
        val gap = minOf(40 * U, (H * 0.52f - y0) / maxOf(1, rows.size - 1))
        val kp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = heavy; textSize = 15 * U; color = Color.argb((166 * a).roundToInt(), 255, 255, 255) }
        val vp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = black; textSize = 19 * U }
        val line = Paint().apply { color = Color.argb((46 * a).roundToInt(), 255, 255, 255) }
        val vx = maxOf(100 * U, 50 * U + (rows.maxOfOrNull { kp.measureText(it.getOrElse(0) { "" }) } ?: 0f))   // 이름이 길어도 값과 겹치지 않게 ('수온·시야' 견본)
        rows.forEachIndexed { j, r ->
            val y = y0 + j * gap
            mid(c, r.getOrElse(0) { "" }, 36 * U, y, kp)
            var x = vx
            val right = W - 36 * U - side(y)
            for ((part, hi) in Rules.numParts(r.getOrElse(1) { "" })) {
                vp.color = alpha(if (hi) 0xFFFFE14D.toInt() else Color.WHITE, a)
                mid(c, part, x, y, vp, right - x)
                x += vp.measureText(part)
            }
            val ly = y + minOf(22 * U, gap / 2)
            c.drawRect(36 * U, ly, right, ly + max(1f, U / 2), line)
        }
        val share = Rules.draftStr(d, "cardShare")
        if (share != null && t > 0.6f) {
            val k = ((t - 0.6f) / 0.25f).coerceAtMost(1f)
            val y = H * (if (none) 0.44f else 0.60f) + (1 - k) * 10 * U
            val pop = if (t > 1.4f && t < 1.8f) 1 + 0.06f * kotlin.math.sin(Math.PI.toFloat() * (t - 1.4f) / 0.4f) else 1f
            val cx = (W - side(y)) / 2   // pill 이 오른쪽 버튼 줄을 피해 그리는 가운데
            c.save(); c.scale(pop, pop, cx, y); pill(c, share, y, k); c.restore()
        }
        adMark(c, d)
    }

    private fun textPaint(px: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = heavy
        textSize = px
        textAlign = Paint.Align.CENTER
        this.color = color
    }

    /** 줄마다 둥근 띠를 깐 가운데 글자 (웹 box) */
    /** 첫 자막과 커버가 같은 말인지 (띄어쓰기 무시, 한쪽이 다른 쪽을 포함) */
    fun same(x: String, y: String): Boolean {
        val a = x.filterNot { it.isWhitespace() }
        val b = y.filterNot { it.isWhitespace() }
        return a.contains(b) || b.contains(a)
    }

    // 자막 자리 (릴스고도화안_V02, 웹 subY): 위(26%)·아래(60%) 띠 중 덜 복잡한 쪽. 커버가 있는 첫 장면은 아래.
    // 사진을 18x32 로 줄여(cover) 이웃 칸 밝기 차이 평균으로 복잡함을 잰다. 아래가 위보다 20% 이상 덜 복잡할 때만 아래. 장면마다 한 번.
    private val calm = object : LinkedHashMap<String, Float>() {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Float>?) = size > 64
    }

    private fun subY(d: Draft, i: Int, src: Bitmap?, cover: Boolean): Float {
        if (cover) return 0.60f
        if (src == null || src.isRecycled || src.width <= 0 || src.height <= 0) return 0.26f
        val key = "${System.identityHashCode(d)}:$i"
        calm[key]?.let { return it }
        val sm = Bitmap.createBitmap(18, 32, Bitmap.Config.ARGB_8888)
        val k = max(18f / src.width, 32f / src.height)
        val dw = src.width * k
        val dh = src.height * k
        Canvas(sm).drawBitmap(src, null, RectF((18 - dw) / 2, (32 - dh) / 2, (18 + dw) / 2, (32 + dh) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        val px = IntArray(18 * 32)
        sm.getPixels(px, 0, 18, 0, 0, 18, 32)
        sm.recycle()
        val y = calmY(px)
        calm[key] = y
        return y
    }

    /** 18x32 화소(ARGB)에서 자막 자리. 위 띠 = 줄 6~10, 아래 띠 = 줄 18~21 */
    fun calmY(px: IntArray): Float {
        fun l(j: Int): Float { val v = px[j]; return 0.3f * Color.red(v) + 0.59f * Color.green(v) + 0.11f * Color.blue(v) }
        fun busy(y0: Int, y1: Int): Float {
            var sum = 0f
            var n = 0
            for (y in y0 until y1) for (x in 1 until 18) { val j = y * 18 + x; sum += abs(l(j) - l(j - 1)) + abs(l(j) - l(j - 18)); n++ }
            return sum / n
        }
        return if (busy(18, 22) < busy(6, 11) * 0.8f) 0.60f else 0.26f
    }

    private val black: Typeface =
        if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, 900, false) else Typeface.DEFAULT_BOLD

    // 자막 글씨 (웹 say): 상자 없이 900 굵기 흰 글씨 + 검은 테두리·그림자, 숫자+단위는 노랑(Rules.numParts). 25u(첫 장면 훅은 33u) → 21u 까지 줄이고, 그래도 길면 띄어쓰기에서 두 줄.
    // 돌려줌 = 자막 높이 (위치 칩 자리 계산용)
    internal fun say(c: Canvas, txt: String, y: Float, a: Float, big: Boolean = false): Float {
        val W = Reel.W - side(y)
        val max = W - 64 * U
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = black; textSize = (if (big) 33 else 25) * U }   // 첫 장면 훅은 33u
        // 줄 나누기 판단은 한글 한 글자 = 글자 크기 폭으로 (웹 PC 맑은 고딕과 같게). 폰 글꼴은 한글이 좁아 웹은 두 줄인 자막이 한 줄에 작게 들어갔다
        val wide = { s: String -> var t = 0f; s.codePoints().forEach { cp -> t += if (cp in 0xAC00..0xD7A3 || cp in 0x3131..0x318E) fill.textSize else fill.measureText(String(Character.toChars(cp))) }; t }
        while (wide(txt) > max && fill.textSize > 21 * U) fill.textSize -= U
        var lines = listOf(txt)
        if (wide(txt) > max) {
            val w = txt.split(" ")
            val cut = (1 until w.size).map { k -> listOf(w.take(k).joinToString(" "), w.drop(k).joinToString(" ")) }
                .minByOrNull { it.maxOf { z -> wide(z) } }
            lines = if (cut != null && cut.maxOf { wide(it) } <= max) cut else Rules.wrapText(txt, max) { wide(it) }
        }
        val stroke = Paint(fill).apply {
            style = Paint.Style.STROKE; strokeWidth = 5 * U; strokeJoin = Paint.Join.ROUND
            color = Color.argb((224 * a).roundToInt(), 0, 0, 0)
            setShadowLayer(5 * U, 0f, 0f, Color.argb((140 * a).roundToInt(), 0, 0, 0))
        }
        val fm = fill.fontMetrics
        val lh = fill.textSize * 1.28f
        lines.forEachIndexed { k, l ->
            val yy = y + (k - (lines.size - 1) / 2f) * lh - (fm.ascent + fm.descent) / 2
            var x = (W - fill.measureText(l)) / 2
            for ((part, hi) in Rules.numParts(l)) {
                c.drawText(part, x, yy, stroke)
                fill.color = if (hi) Color.rgb(0xFF, 0xE1, 0x4D) else Color.WHITE
                fill.alpha = (255 * a).roundToInt()
                c.drawText(part, x, yy, fill)
                x += fill.measureText(part)
            }
        }
        return lines.size * lh
    }

    private fun box(c: Canvas, text: String, y: Float, size: Float, bg: Int, fg: Int, a: Float = 1f) {
        val p = textPaint(size * U, fg).apply { alpha = (Color.alpha(fg) * a).roundToInt() }
        val lines = Rules.wrapText(text, W - 56 * U) { p.measureText(it) }
        val lh = size * 1.35f * U
        val fm = p.fontMetrics
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg; alpha = (Color.alpha(bg) * a).roundToInt() }
        lines.forEachIndexed { k, l ->
            val w = p.measureText(l) + 20 * U
            val yy = y + (k - (lines.size - 1) / 2f) * lh
            c.drawRoundRect((W - w) / 2, yy - lh / 2, (W + w) / 2, yy + lh / 2, 6 * U, 6 * U, bgPaint)
            c.drawText(l, W / 2f, yy + U - (fm.ascent + fm.descent) / 2, p)
        }
    }

    /**
     * 릴스 MP4 (H.264 30fps, 영상 장면이 있으면 현장음 AAC) 를 cacheDir/reel_<글 id>.mp4 에 만든다.
     * 크기: 넉넉한 폰은 인스타 권장 1080×1920·16Mbps, 그 밖은 720×1280·8Mbps (hd = null 이면 [canHd] 로 판단, 시험은 직접 지정).
     * onProgress(완료/전체) 는 메인 스레드에서 1% 바뀔 때마다. 실패 시 ReelError(문구).
     */
    suspend fun makeMp4(ctx: Context, p: Post, hd: Boolean? = null, onProgress: (Float) -> Unit): File = Clip.heavy.withLock { make(ctx, p, hd, onProgress) }

    private suspend fun make(ctx: Context, p: Post, hd: Boolean?, onProgress: (Float) -> Unit): File = withContext(Dispatchers.Default) {
        val d = p.draft
        if (d == null || d.blocks.isEmpty()) throw ReelError(FAIL)
        if (d.blocks.any { b -> sceneMedia(p, d, b)?.let { it.file.isEmpty() || !File(ctx.filesDir, it.file).isFile } == true })
            throw ReelError(if (p.media.any { it.file.isEmpty() && it.vr && !it.gone }) FETCHING else NO_SRC)
        val counts = d.blocks.map { (secOf(it).toDouble() * FPS).roundToInt().coerceAtLeast(0) }   // 장면 프레임 수 = round(sec×30)
        val cardN = if (!Rules.hasCard(d)) 0 else (Rules.CARD_SEC * FPS).roundToInt()   // 정보 카드 프레임 = round(1.5×30)
        val total = counts.sum() + cardN
        if (total == 0) throw ReelError(FAIL)
        val first = hd ?: canHd(ctx)
        lowered = false
        // 다시 만들기 순서 (릴스화질_회의결과_V01 D): 1080 → 1080 천천히 → 720 천천히. 예전엔 한 번 실패하면 바로 720 이라 화질이 크게 떨어졌다
        val tries = if (first) listOf(true to false, true to true, false to true) else listOf(false to false, false to true)
        var err: ReelError? = null
        for ((k, t) in tries.withIndex()) {
            try {
                stills = 0
                val f = make(ctx, p, d, counts, cardN, total, t.first, t.second, onProgress)
                lowered = first && made < 1920
                Log.i("Reel", "만든 크기 ${made * 9 / 16}×$made (시도 ${k + 1}${if (t.second) ", 천천히" else ""})")
                return@withContext f
            } catch (e: ReelError) {
                if (e.message?.startsWith(FAIL) != true) throw e
                err = e
                Log.w("Reel", "다시 만들기 (${if (tries.getOrNull(k + 1)?.first == true) 1080 else 720}·천천히): ${e.message}")
            }
        }
        throw err!!
    }

    /** 시험에서만: 영상 풀기를 실패하는 것으로 바꿔 끼움 (ReelTest) */
    internal var testDecode: (suspend (String, Int, Int, Long, Double, Int, suspend (Bitmap?) -> Unit) -> Any?)? = null

    /** 마지막으로 만든 릴스의 세로 크기 (1920 또는 1280) */
    @Volatile var made = 0
        private set
    /** 1080 으로 만들 폰인데 720 으로 떨어졌으면 true → 화면이 '이 폰에서는 720 으로 만들었어요' 알림 */
    @Volatile var lowered = false
        private set

    /** 끝까지 풀지 못해 멈춘 그림으로 들어간 영상 장면 수 */
    @Volatile var stills = 0
        private set
    /** 다 만든 뒤 알림에 붙일 말 (평소대로면 "") */
    val note: String get() = (if (stills > 0) " · 이 폰에서 못 읽는 영상 장면 ${stills}개는 멈춘 그림으로 넣었어요" else "") + (if (lowered) " · 이 폰에서는 720 으로 만들었어요" else "")

    private suspend fun make(ctx: Context, p: Post, d: Draft, counts: List<Int>, cardN: Int, total: Int, hd: Boolean, safe: Boolean, onProgress: (Float) -> Unit): File {
        val tmp = File(ctx.cacheDir, "reel_making.mp4")
        tmp.delete()
        try {
            val out = encode(ctx, p, d, counts, cardN, total, tmp, hd, safe, onProgress)
            // 자체 점검: 인코더가 프레임을 많이 버렸으면(0.2초 넘게) 조용히 넘기지 않는다. 몇 장은 길이 점검이 허용 (소리와 0.2초 안)
            if (abs(out - total) > 6) { Log.w("Reel", "프레임 수 다름 out=$out total=$total"); throw ReelError("$FAIL (기록 F$out/$total)") }
            val r = MediaMetadataRetriever()
            val ms = try {
                r.setDataSource(tmp.path)
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            } finally {
                r.release()
            }
            if (ms == null || abs(ms / 1000.0 - total.toDouble() / FPS) > 0.3) { Log.w("Reel", "길이 다름 ms=$ms total=$total"); throw ReelError("$FAIL (기록 L$ms/$total)") }
            val dst = File(ctx.cacheDir, "reel_${p.id}.mp4")   // 글마다 따로: 가게 이름이 같은 두 글이 서로의 영상을 덮지 않게
            dst.delete()
            if (!tmp.renameTo(dst)) { tmp.copyTo(dst, overwrite = true); tmp.delete() }
            return dst
        } catch (e: CancellationException) {
            tmp.delete(); throw e
        } catch (e: ReelError) {
            tmp.delete(); throw e
        } catch (e: OutOfMemoryError) {   // 메모리가 모자라면 더 천천히·작게 다시 만든다 (예전엔 재시도를 건너뜀)
            Log.w("Reel", "메모리 부족", e)
            tmp.delete(); throw ReelError("$FAIL (기록 메모리)")
        } catch (e: Exception) {
            Log.w("Reel", "영상 만들기 실패", e)
            tmp.delete(); throw ReelError("$FAIL (기록 ${e.javaClass.simpleName})")
        }
    }

    /** 1080×1920 으로 만들어도 될 폰: 저사양 표시(isLowRamDevice)가 없고 전체 메모리 3GB 이상 (4GB 폰은 보통 3.5GB 남짓으로 보임). 인코더 지원은 encode 에서 따로 확인 */
    fun canHd(ctx: Context): Boolean {
        val am = ctx.getSystemService(ActivityManager::class.java) ?: return false
        if (am.isLowRamDevice) return false
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return mi.totalMem >= 3L shl 30
    }

    /** 인코더 설정 (화질 회의 C): 1080 16Mbps·720 8Mbps, VBR(안 되면 CBR), High 는 인코더가 지원할 때만, 키프레임 2초, BT.709 제한 범위 SDR 표시 */
    private fun format(w: Int, h: Int, caps: MediaCodecInfo.CodecCapabilities?, high: Boolean) = MediaFormat.createVideoFormat(MIME, w, h).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        setInteger(MediaFormat.KEY_BIT_RATE, if (h >= 1920) 16_000_000 else 8_000_000)
        val enc = caps?.encoderCapabilities
        when {
            enc?.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR) == true -> setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
            enc?.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR) == true -> setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
        }
        if (high) caps?.profileLevels?.filter { it.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh }?.maxByOrNull { it.level }?.let {
            setInteger(MediaFormat.KEY_PROFILE, it.profile)
            setInteger(MediaFormat.KEY_LEVEL, minOf(it.level, if (h >= 1920) MediaCodecInfo.CodecProfileLevel.AVCLevel41 else MediaCodecInfo.CodecProfileLevel.AVCLevel31))
        }
        setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
        setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
        setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        if (Build.VERSION.SDK_INT >= 29) setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)   // 출력 순서 = 입력 순서 (꼭 유지)
    }

    /** 인코딩 본체. 돌려줌 = 먹서에 쓴 프레임 수 */
    private suspend fun encode(
        ctx: Context, p: Post, d: Draft, counts: List<Int>, cardN: Int, total: Int, tmp: File, hd: Boolean, safe: Boolean, onProgress: (Float) -> Unit,
    ): Int {
        val sound = runCatching { sound(ctx, p, d, counts, total) }.getOrNull()   // 현장음 (R-02). 못 만들면 소리 없이
        val enc = try { MediaCodec.createEncoderByType(MIME) } catch (e: Exception) { throw ReelError(NO_ENCODER) }
        // 1080: 폰이 넉넉하고 이 인코더가 1080×1920 30fps 를 지원할 때만. 설정이 거절되면 720 으로 다시
        val caps = runCatching { enc.codecInfo.getCapabilitiesForType(MIME) }.getOrNull()
        var big = hd && caps?.videoCapabilities?.areSizeAndRateSupported(1080, 1920, FPS.toDouble()) == true
        val surface: Surface = try {
            // 설정이 거절되면: 1080 High → 1080 기본 → 720 High → 720 기본
            val sizes = (if (big) listOf(1080 to 1920) else emptyList()) + listOf(W to H)
            val ok = sizes.flatMap { listOf(it to true, it to false) }.firstOrNull { (sz, high) ->
                runCatching { enc.configure(format(sz.first, sz.second, caps, high), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) }.onFailure { enc.reset() }.isSuccess
            } ?: throw IllegalStateException("인코더 설정 실패")
            big = ok.first.second >= 1920
            made = ok.first.second
            enc.createInputSurface().also { enc.start() }
        } catch (e: Exception) {
            enc.release(); throw ReelError(NO_ENCODER)
        }
        val mux = try { MediaMuxer(tmp.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4) } catch (e: Exception) {
            surface.release(); enc.release(); throw e
        }
        var muxStarted = false
        var track = -1
        var out = 0
        val info = MediaCodec.BufferInfo()

        // 인코더 출력을 먹서로. eos 가 아니면 out >= until 이 될 때까지 기다린다.
        // lag = 그리기가 인코더보다 앞서도 되는 장수. 0 부터 시작해(빨리 그리면 HWUI 가 프레임을 버림, 가상 폰 126장 중 1~2장),
        // 출력이 나오기 시작한 뒤에도 1초 넘게 막히는 인코더(앞 프레임을 쥐고 있어야 내보냄)면 한 장씩 늘린다(최대 3).
        var lag = 0
        fun drain(eos: Boolean, until: Int) {
            var idle = 0
            while (eos || out < until) {
                val idx = enc.dequeueOutputBuffer(info, 10_000L)
                when {
                    idx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        // 출력이 늦는 인코더: 입력 대기는 1초 뒤 계속, 마무리는 10초 넘으면 실패
                        if (++idle > (if (eos) 1000 else 100)) { if (eos) throw ReelError(FAIL) else { if (out > 0 && lag < 3) lag++; return } }   // 첫 출력 전(인코더 데우는 중)은 늘리지 않음
                    }
                    idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (muxStarted) throw ReelError(FAIL)
                        track = mux.addTrack(enc.outputFormat)
                        val at = sound?.let { mux.addTrack(it.first) }
                        mux.start()
                        muxStarted = true
                        if (at != null) {   // 소리는 미리 다 만들어 두었으므로 한 번에 쓴다 (먹서가 시각 순서로 섞어 씀)
                            val ai = MediaCodec.BufferInfo()
                            for (s in sound.second) {
                                ai.set(0, s.data.size, s.us, s.flags)
                                mux.writeSampleData(at, java.nio.ByteBuffer.wrap(s.data), ai)
                            }
                        }
                    }
                    idx >= 0 -> {
                        idle = 0
                        val buf = enc.getOutputBuffer(idx)
                        val config = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (buf != null && info.size > 0 && !config) {
                            if (!muxStarted) throw ReelError(FAIL)
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            info.presentationTimeUs = out.toLong() * 1_000_000L / FPS   // 출력 번호로 시각을 다시 매김 → 정확히 30fps
                            mux.writeSampleData(track, buf, info)
                            out++
                        }
                        val end = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        enc.releaseOutputBuffer(idx, false)
                        if (end) return
                    }
                }
            }
        }

        var f = 0
        var lastPct = -1
        var posted = 0L
        suspend fun put(i: Int, src: Bitmap?, j: Int, sec: Float, isVideo: Boolean, cx: Float? = null, tone: DoubleArray? = null) {
            currentCoroutineContext().ensureActive()
            val c = surface.lockHardwareCanvas()
            try {
                if (big) c.scale(1.5f, 1.5f)                                       // 720×1280 좌표로 그려 1080×1920 에 (글씨는 선명하게 다시 그려짐)
                frame(c, d, i, src, j.toFloat() / FPS, sec, isVideo, cx, tone)
            } finally {
                // HWUI 는 앞 프레임과 2ms 안에 들어온 프레임을 (줄이 밀려 있으면) 버린다 → 올리는 간격을 4ms 이상으로 (영상 13초에 최대 약 1.6초 늘어남)
                val gap = (if (safe) 20_000_000L else 4_000_000L) - (System.nanoTime() - posted)   // 다시 만들 때는 20ms (인코더가 받을 틈)
                if (gap > 0) Thread.sleep(gap / 1_000_000, (gap % 1_000_000).toInt())
                surface.unlockCanvasAndPost(c)
                posted = System.nanoTime()
            }
            drain(false, f - lag)
            f++
            val pct = f * 100 / total
            if (pct != lastPct) {
                lastPct = pct
                val v = f.toFloat() / total
                withContext(Dispatchers.Main) { onProgress(v) }
            }
        }

        val decode = testDecode ?: { path, n, rot, us, rate, side, on -> Clip.decode(path, n, rot, us, rate, side, on) }
        var last: Bitmap? = null                                                   // 마지막 장면 그림 (정보 카드 바탕)
        var lastCx: Float? = null                                                  // 마지막 장면 주인공 위치 (정보 카드도 같은 곳)
        var tone: DoubleArray? = null                                              // 장면마다 명암 펴기 값 (영상은 첫 그림으로 정해 끝까지 같게, 정보 카드는 마지막 장면 것)
        try {
            for ((i, b) in d.blocks.withIndex()) {
                val n = counts[i]
                last = null
                lastCx = null
                tone = null
                if (n == 0) continue
                val sec = secOf(b)
                val m = sceneMedia(p, d, b)
                if (m?.kind == "영상" && m.file.isNotEmpty()) {   // 다른 기기 영상(파일 없음)은 아래에서 썸네일 사진으로
                    // B-06: 디코더로 앞에서부터 30fps 로 (Clip.kt). 못 풀면 처음부터 한 번 더 천천히, 그래도 안 되면 마지막으로 나온 그림(없으면 한 장만 뽑아)으로 멈춰 둔다.
                    // 예전 방식(장면마다 MediaMetadataRetriever 수십 번)은 4K·HDR 에서 폰 메모리를 바닥내 앱이 꺼졌던 길이라 지움 (평가 V04)
                    val file = File(ctx.filesDir, m.file).path
                    val r = MediaMetadataRetriever()
                    try {
                        val ok = runCatching { r.setDataSource(file) }.isSuccess
                        val rot = if (ok) r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0 else 0
                        val durUs = if (ok) (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000 else -1L
                        val startUs = startUs(b, durUs, m.off)
                        val rate = if (i == d.blocks.size - 1) Rules.SLOW else 1.0   // 마지막 영상 컷은 0.7배 느리게 (원본 시각 = 시작 + 출력 시각×0.7)
                        val path = if (ok && b.whole != true) aimVideo(file, r, rot, startUs, minOf(sec * rate.toFloat(), Clip.MAX_FRAMES.toFloat() / FPS), aimX(b)) else null       // 녹화 전에 0.2초마다 주인공 위치를 미리 봄
                        val cxAt = { j: Int -> path?.let { Aim.now(it, (minOf(j, Clip.MAX_FRAMES - 1).toFloat() / FPS * rate).toFloat()) } }   // 8초 뒤 멈춘 그림은 위치도 멈춤
                        var j = 0
                        var cur: Bitmap? = null
                        var still: Float? = null
                        try {
                            decode(file, minOf(n, Clip.MAX_FRAMES), rot, startUs, rate, if (big) 1920 else 1280) { b -> cur = b; if (j == 0) tone = toneSee(b, true); put(i, b, j, sec, true, cxAt(j), tone); j++ }
                            while (j < n) { put(i, cur, j, sec, true, cxAt(j), tone); j++ }   // 8초 넘는 장면은 마지막 그림 유지
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: ReelError) {
                            throw e   // 인코더 쪽 문제 → makeMp4 가 다시 만든다
                        } catch (e: Exception) {
                            Log.w("Reel", "영상 풀기 실패(${j}프레임, 천천히=$safe): ${e.message}")
                            if (!safe) throw e
                            stills++
                            if (cur == null) { cur = grab(r, startUs, if (big) 1920 else 1280); still = aimSee(cur, aimX(b)); tone = toneSee(cur, true) }
                            while (j < n) { put(i, cur, j, sec, true, cxAt(j) ?: still, tone); j++ }
                        }
                        last = cur
                        lastCx = cxAt(n - 1) ?: still   // 마지막으로 보인 그림의 위치 (느린 장면은 원본 0.7×sec 시점)
                    } finally {
                        r.release()
                    }
                } else {
                    val src = m?.src?.takeIf { it.isNotEmpty() }?.let { Images.load(ctx, it, if (big) 1920 else 1440) }   // 사진은 장면마다 한 번 읽어 재사용
                    val cx = aimSee(src, aimX(b))
                    tone = toneSee(src, false)
                    for (j in 0 until n) put(i, src, j, sec, false, cx, tone)
                    last = src
                    lastCx = cx
                }
            }
            for (j in 0 until cardN) put(d.blocks.size, last, j, Rules.CARD_SEC.toFloat(), false, lastCx, tone)
            enc.signalEndOfInputStream()
            drain(true, 0)
            return out
        } finally {
            runCatching { enc.stop() }
            runCatching { enc.release() }
            runCatching { surface.release() }
            if (muxStarted) runCatching { mux.stop() }
            runCatching { mux.release() }
        }
    }

    /** 영상 장면들의 원래 소리를 장면 자리에 깔고 배경 음악(p.music)을 더한 AAC (둘 다 없으면 null = 소리 없는 영상) */
    private fun sound(ctx: Context, p: Post, d: Draft, counts: List<Int>, total: Int): Pair<MediaFormat, List<Sound.Sample>>? {
        val parts = mutableListOf<Sound.Part>()
        var f = 0
        for ((i, b) in d.blocks.withIndex()) {
            val m = sceneMedia(p, d, b)
            if (m?.kind == "영상" && m.file.isNotEmpty() && counts[i] > 0) {
                val path = File(ctx.filesDir, m.file).path
                val r = MediaMetadataRetriever()
                val durUs = try { r.setDataSource(path); (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000 } catch (e: Exception) { -1L } finally { r.release() }
                parts += Sound.Part(path, startUs(b, durUs, m.off), (f.toLong() * Sound.RATE / FPS).toInt(), (minOf(counts[i], Clip.MAX_FRAMES).toLong() * Sound.RATE / FPS).toInt(), if (i == d.blocks.size - 1) Rules.SLOW else 1.0)
            }
            f += counts[i]
        }
        val n = (total.toLong() * Sound.RATE / FPS).toInt()
        val pcm = if (parts.isEmpty()) null else Sound.mix(parts, n)
        val music = p.music.orEmpty()   // 부르는 쪽이 기본값(마지막에 고른 곡)까지 채워 넘긴다 (Store.musicOf)
        if (music.isEmpty()) return pcm?.let { Sound.aac(it) }
        val out = pcm ?: ShortArray(n)
        // 배경 음악: 영상 장면이 있으면 현장음 아래로 작게 0.25, 사진만이면 0.8. 못 불러오면 음악 없이
        val ok = runCatching { Sound.bed(ctx, music, out, if (parts.isNotEmpty()) 0.25f else 0.8f) }.getOrDefault(false)
        return if (ok || pcm != null) Sound.aac(out) else null
    }

    // ---------- 주인공 따라가기 (웹 rules.js aimCols·aimAt·aimPath 와 같은 계산, golden aim.json 으로 검사. 2026-12-20) ----------
    // 가로 사진·영상을 세로 화면에 담을 때, 줄마다 흔한 색(물·하늘·바닥)을 빼고 튀는 것(사람·물고기)의 가로 위치를 가운데에 둔다.
    private fun aimFrac(sw: Int, sh: Int) = min(1.0, 9.0 / 16 * sh / sw)

    /** 그림 한 장 → 주인공 가로 위치 (가로 64칸으로 줄여 봄). 세로로 긴 그림·못 찾으면 null */
    internal fun aimSee(src: Bitmap?, near: Double? = null): Float? = runCatching {
        if (!ok(src)) return null
        val frac = aimFrac(src!!.width, src.height)
        if (frac >= 0.95) return null
        val px = aimPx(src)
        Aim.at(Aim.cols(px, 64, px.size / 64), frac, near)?.toFloat()
    }.getOrNull()

    /** 가로 64칸으로 줄인 화소 (ARGB) */
    private fun aimPx(src: Bitmap): IntArray {
        val w = 64
        val h = max(8, (64.0 * src.height / src.width).roundToInt())
        val sm = Bitmap.createScaledBitmap(src, w, h, true)
        val px = IntArray(w * h).also { sm.getPixels(it, 0, w, 0, 0, w, h) }
        if (sm !== src) sm.recycle()
        return px
    }

    /** 이 장면의 명암 펴기 값 (웹 toneSee) */
    internal fun toneSee(src: Bitmap?, video: Boolean): DoubleArray? = runCatching { if (ok(src)) Aim.tone(aimPx(src!!), video) else null }.getOrNull()

    /** 인스타 표지 시각(ms) = 대표 사진(draft 의 best) 장면 가운데, 없으면 첫 장면 가운데 (웹 igPost 와 같게).
     *  첫 장면을 영상으로 열어도 표지는 먹음직한 사진 (전문가 검수 2026-12-20) */
    fun coverMs(d: Draft): Long {
        val best = d.extra?.let { runCatching { org.json.JSONObject(it).optInt("best", -1) }.getOrNull() } ?: -1
        val bi = maxOf(0, d.blocks.indexOfFirst { it.media == best })
        val sec = { b: Block? -> b?.sec?.takeIf { it != 0.0 } ?: 2.0 }
        return Math.round((d.blocks.take(bi).sumOf { sec(it) } + sec(d.blocks.getOrNull(bi)) / 2) * 1000)
    }

    /** AI 가 장면마다 적은 주인공 가로 위치 x (0~1, 없으면 null). Block 의 모르는 칸(extra)에 들어 있음 */
    internal fun aimX(b: Block?): Double? = b?.extra?.let { runCatching { org.json.JSONObject(it).optDouble("x") }.getOrNull() }?.takeIf { it in 0.0..1.0 }

    /** 영상: 시작부터 sec 초까지 0.2초마다 미리 봐서 위치 목록 */
    // 녹화 전에 0.2초마다 주인공 위치를 미리 봄. 디코더 하나로 작게(160) 풀어서 본다 — MediaMetadataRetriever 는 부를 때마다
    // 미디어 서버가 원본 크기 디코더를 새로 만들어 4K·HDR 영상이면 폰 메모리가 바닥난다(2026-12-20). 못 풀면 따라가지 않고 가운데로.
    private suspend fun aimVideo(file: String, r: MediaMetadataRetriever, rot: Int, startUs: Long, sec: Float, near: Double?): List<Float>? {
        // 세로 영상(폰 기본)은 화면에 다 들어가 따라갈 필요가 없으니 프레임을 뽑지 않는다
        val vw = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        val vh = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        if (vw > 0 && vh > 0 && (if (rot % 180 != 0) aimFrac(vh, vw) else aimFrac(vw, vh)) >= 0.95) return null
        val step = Math.round(Aim.DT * FPS)   // 30fps 중 6장마다 = 0.2초
        val xs = ArrayList<Double?>()
        try {
            var j = 0
            Clip.decode(file, (sec * FPS).toInt() + 1, rot, startUs, 1.0, 160) { b -> if (j++ % step == 0) xs.add(aimSee(b, near)?.toDouble()) }
            return Aim.path(xs)?.map { it.toFloat() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Reel", "주인공 위치 못 봄(가운데로): ${e.message}")
            return null
        }
    }

    /** 릴스용 영상 장면 모음 (웹 sheet, 릴스영상고도화_V01): 4열 × 최대 16칸(16초까지 1초마다, 넘으면 ceil(길이/16)초 간격, 각 t+0.3초),
     *  칸 왼쪽 위 검은 바탕 노란 'N초'. AI 가 보고 좋은 구간을 골라 자른다. 반환 (JPEG base64, 길이 초(0.1 단위), 짧은 변 720 미만) */
    /** off = 받은 사본(cp)의 vo: 칸의 'N초'와 길이를 원본 기준으로 적어 AI 가 고른 시작점이 원래 기기와 같게 (웹 sheet) */
    fun sheet(path: String, off: Double = 0.0): Triple<String, Double, Boolean>? {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(path)
            val dur = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return null) / 1000.0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            var vw = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return null
            var vh = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return null
            if (rot % 180 != 0) vw = vh.also { vh = vw }
            if (vw <= 0 || vh <= 0) return null
            val n = if (dur > 16) 24 else 16   // 웹 sheetN: 16초 넘으면 4×6 칸 (릴스구도점검_V01)
            val step = maxOf(1, kotlin.math.ceil(dur / n).toInt())
            val ts = ArrayList<Double>()
            var t = 0.0
            while (t < dur - 0.3 && ts.size < n) { ts += minOf(t + 0.3, dur - 0.1); t += step }
            if (ts.isEmpty()) return null
            val cw = if (vw >= vh) 256 else 144
            val ch = (cw.toDouble() * vh / vw).roundToInt().takeIf { it > 0 } ?: 144
            val out = Bitmap.createBitmap(4 * cw, (ts.size + 3) / 4 * ch, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            val bg = Paint().apply { color = Color.BLACK }
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.YELLOW; textSize = 18f; typeface = Typeface.DEFAULT_BOLD }
            // 디코더 하나로 칸마다 가까운 키프레임을 칸 크기로만 푼다 (Clip.syncFrames). 칸의 'N초'는 실제 뽑은 시각이라 AI 가 고른 시작점이 어긋나지 않음.
            // 예전처럼 칸마다 MediaMetadataRetriever 를 부르면 미디어 서버가 원본 크기 디코더를 24번 새로 만들어 4K·8K HDR 영상에서 폰 메모리가 바닥났다
            // (2026-12-20 S23+ LOW_MEMORY). 그래서 못 풀면 예전 방식으로 돌아가지 않고 장면 모음만 뺀다 — 초안은 대표 장면 한 장으로 계속 (평가V03 P0-1)
            // 하드웨어 디코더가 굳으면(가상 폰에서 자주: 자료 15개를 받고 그림을 안 냄) 소프트웨어 디코더로 한 번만 더 해 본다
            val pick = { soft: Boolean -> Clip.syncFrames(path, ts.map { (it * 1_000_000).toLong() }, maxOf(cw, ch), soft) }
            val fast = runCatching { pick(false) }.recoverCatching { Log.w("Reel", "장면 모음 다시: ${it.message}"); pick(true) }
                .onFailure { Log.w("Reel", "장면 모음 못 만듦(빼고 계속): ${it.message}") }.getOrNull() ?: run { out.recycle(); return null }
            for ((k, s) in ts.withIndex()) {
                val x = (k % 4 * cw).toFloat(); val y = (k / 4 * ch).toFloat()
                val got = fast.getOrNull(k)
                got?.second?.let { c.drawBitmap(it, null, RectF(x, y, x + cw, y + ch), null); it.recycle() }
                c.drawRect(x, y, x + 46, y + 24, bg)
                c.drawText("${((got?.first ?: (s * 1_000_000).toLong()) / 1_000_000.0 + off).toInt()}초", x + 4, y + 18, tp)
            }
            val bytes = java.io.ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
            out.recycle()
            return Triple(java.util.Base64.getEncoder().encodeToString(bytes), Math.round((dur + off) * 10) / 10.0, minOf(vw, vh) < 720)
        } catch (e: Throwable) {   // 메모리 부족이어도 장면 모음만 빼고 계속
            return null
        } finally {
            runCatching { r.release() }
        }
    }

    /** 영상 장면의 시작 시각 µs (웹 clipStart: max(0, min(b.start − off, 길이 − 장면 초))). off = 받은 사본은 원본에서 vo 초 뒤부터라 그만큼 당김 */
    internal fun startUs(b: Block, durUs: Long, off: Double = 0.0): Long {
        val s = (((b.start ?: 0.0) - off) * 1_000_000).toLong()
        return if (s <= 0L) 0L else s.coerceAtMost(maxOf(0L, durUs - (secOf(b) * 1_000_000).toLong()))
    }

    /** 미리보기용: 영상 장면의 시작 지점(startUs) 그림. 못 뽑으면 null (릴스구도점검_V01: 예전엔 늘 0초 그림이라 실제 영상과 달랐음) */
    internal suspend fun startFrame(path: String, b: Block, off: Double = 0.0): Bitmap? {
        val r = MediaMetadataRetriever()   // 길이·방향만 읽고, 그림은 앱의 디코더로 한 장 (장면마다 원본 크기 디코더를 새로 만들지 않게, 평가 V04 P0-3)
        return try {
            r.setDataSource(path)
            val durUs = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            Clip.decode(path, 1, rot, startUs(b, durUs, off), 1.0, 1280) {}
        } catch (e: CancellationException) { throw e } catch (e: Throwable) { null } finally { r.release() }
    }

    /** 영상의 us 시각 프레임 (긴 변 max 이하, 1080 녹화는 1920). 못 뽑으면 null */
    private fun grab(r: MediaMetadataRetriever, us: Long, max: Int = 1280, opt: Int = MediaMetadataRetriever.OPTION_CLOSEST): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(us, opt, max, max)
        else r.getFrameAtTime(us, opt)?.let { Images.scaleDown(it, max) }
    }.getOrNull()
}
