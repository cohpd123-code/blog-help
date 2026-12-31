package com.blogdoumi.app.media

import kotlinx.coroutines.sync.withLock
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.os.Build
import android.os.Looper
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
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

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
    private const val BG = 0xFF111111.toInt()
    private const val INK = 0xFF0B0D12.toInt()
    private const val LIME = 0xFFC8FF3D.toInt()
    private const val RED = 0xFFE0392B.toInt()
    private const val HOT = 0xFFFF5A45.toInt()        // '잠깐!' 글씨 (어두운 흑백 위에서 RED 보다 잘 보임)
    private const val DARK_HALF = 0x800B0D12.toInt()   // rgba(11,13,18,.5)

    private val heavy: Typeface =
        if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, 800, false) else Typeface.DEFAULT_BOLD
    private val black: Typeface =
        if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, 900, false) else Typeface.DEFAULT_BOLD
    private val semi: Typeface =
        if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, 600, false) else Typeface.DEFAULT

    /** 장면 초 (없거나 0 이면 2, 웹 b.sec || 2) */
    fun secOf(b: Block): Float = (b.sec?.takeIf { it != 0.0 } ?: 2.0).toFloat()

    /** 장면의 원본 사진·영상 (웹 p.media.find(x => x.id === d.media[b.media - 1]?.file)) */
    fun sceneMedia(p: Post, d: Draft, b: Block): Media? {
        val n = b.media ?: return null
        val mm = d.media.getOrNull(n - 1) ?: return null
        return p.media.find { it.id == mm.file }
    }

    // ---------- 화면 모양 V03 (2026-12-30, 웹 app.js '화면 모양 V03' 과 같은 계산. 고칠 때는 웹을 먼저) ----------
    // 큰 자막 + 라임 강조, 두 덩어리 자막, 액자, 순서 번호, 흑백 '잠깐', 끝의 '한 장 정리'. 초안의 새 칸(hi·step·stop·badge·tease·card*)은 Rules 가 extra 에서 읽는다

    /** 장면 i, 장면 시작 후 t초 한 프레임 (720×1280 좌표). 순서: 사진/영상 → 흑백 → 장면 바뀜 효과 → 글자 → [광고] 배지(맨 위). i = 장면 수면 끝 카드 */
    fun frame(c: Canvas, d: Draft, i: Int, src: Bitmap?, t: Float, sec: Float, isVideo: Boolean, cx: Float? = null, tone: DoubleArray? = null, full: Float = 1f) {   // full = 원본이 읽은 그림보다 몇 배 큰지 (다가가는 한도를 원본으로)
        c.drawColor(BG)
        if (i == d.blocks.size) return card(c, d, src, t)
        val b = d.blocks.getOrNull(i) ?: return adMark(c, d)
        val stop = Rules.stop(b)
        val hi = Rules.blockStr(b, "hi")
        val box = ok(src) && (pano(src) || b.whole == true && !isVideo)              // 전체가 보여야 하는 장면(메뉴판·간판·파노라마)은 액자에
        // 자막은 두 덩어리로 차례로 뜬다. 앞 덩어리 시간은 글자 수만큼 (35~60%, 0.7초 이상)
        val txt = b.text.ifEmpty { if (i > 0) "" else d.title }
        val parts = if (i > 0) Rules.beatsOf(txt, sec, hi) else listOf(txt)
        val long = { s: String -> s.count { it != ' ' } }
        val cut = max(0.7f, sec * (long(parts[0]).toFloat() / max(1, long(txt))).coerceIn(0.35f, 0.6f))
        val n = if (parts.size > 1 && t >= cut) 1 else 0
        val near = if (parts.size > 1) cut else max(0.6f, sec * 0.4f)                // 전체를 보여 주다가 다가가기 시작하는 때
        val pic = { to: Canvas ->
            if (ok(src)) { if (box) boxPic(to, src!!, i, t, sec, stop) else fillPic(to, src!!, i, t, sec, cx, picPaint(tone, stop), near, stop, full, parts.size < 2 && sec <= 1.6f) }
            if (stop) to.drawColor(DARK_HALF)                                       // '잠깐!' 장면: 흑백(붓에서) + 어둡게
        }
        // 웹 녹화는 컷 뒤 첫 그림이 이미 조금 지난 때라 약하게 찍힌다 → 앱도 그만큼 약하게 (두 칸)
        if (i > 0 && t < 0.066f) rush(c, 1 - (t + 1f / FPS) / 0.1f, pic) else pic(c)
        // 인스타가 위 14%·아래 35%를 가리므로 글자는 그 사이에: 첫 장면 훅은 위(주인공을 안 가리게), 나머지는 아래 60%
        val wait = stop && n == 0                                                    // '잠깐!'
        val y = when {
            wait -> H * 0.46f
            i > 0 || box -> min(H * 0.62f, max(H * 0.6f, if (box) boxLow(src!!) + 42 * U else 0f))
            else -> H * (if (d.ad.isNullOrEmpty()) 0.25f else 0.285f)
        }
        val big = when { wait && parts.size > 1 -> 76; i == 0 -> 46; else -> 50 }
        val base = when {
            wait -> HOT
            !stop && n == 1 && parts.none { q -> Rules.hiParts(q, hi).any { it.second } } -> LIME    // 뒤 덩어리는 답이라, 앞뒤 어디에도 색 낱말이 없으면 통째로 라임
            else -> Color.WHITE
        }
        val head = if (txt.isEmpty()) y else caption(c, parts[n], hi, y, big, if (i == 0) 9f else if (n > 0) t - cut else t, base, if (stop) HOT else LIME, if (box) 30 else 38)
        val badge = Rules.badge(d)
        if (i == 0 && badge != null && !box) priceTag(c, badge[0], badge[1], !d.ad.isNullOrEmpty())
        val step = Rules.blockStr(b, "step")
        if (step != null) stepChip(c, d.blocks.take(i + 1).count { Rules.blockStr(it, "step") != null }, step, t)
        val over = if (box) H * 0.165f else head - 22 * U                    // 위치·예고 칩은 자막 바로 위 (액자면 액자 위)
        if (i == 1 && !(box && step != null) && !d.pin.isNullOrEmpty()) chip(c, d.pin, over, INK, Color.WHITE, t / 0.2f)
        if (i == 2 && !stop && !(box && step != null)) Rules.draftStr(d, "tease")?.let { chip(c, it, over, LIME, INK, (t - 0.3f) / 0.2f) }
        adMark(c, d)
    }

    /** 사진·영상을 그리는 붓: 명암 펴기 tone = [b, g] → (x - b) × g (웹 toneOn) → 흑백 */
    private fun picPaint(tone: DoubleArray?, gray: Boolean) = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        if (tone == null && !gray) return@apply
        val m = ColorMatrix()
        if (tone != null) {
            val g = tone[1].toFloat(); val o = (-tone[0] * tone[1]).toFloat()
            m.postConcat(ColorMatrix(floatArrayOf(g, 0f, 0f, 0f, o, 0f, g, 0f, 0f, o, 0f, 0f, g, 0f, o, 0f, 0f, 0f, 1f, 0f)))
        }
        if (gray) m.postConcat(GRAY)
        colorFilter = ColorMatrixColorFilter(m)
    }

    private val GRAY = ColorMatrix(floatArrayOf(.3f, .59f, .11f, 0f, 0f, .3f, .59f, .11f, 0f, 0f, .3f, .59f, .11f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))   // 캔버스 'saturation' 덧칠과 같은 밝기

    private fun ok(src: Bitmap?) = src != null && !src.isRecycled && src.width > 0 && src.height > 0

    /** 가로·정사각 (세로 3:4 보다 넓으면, 웹 wideOf 가 true 이거나 'pano') */
    internal fun wide(src: Bitmap?): Boolean = ok(src) && src!!.width.toFloat() / src.height > 0.8f

    /** 가로 2.2배 넘는 파노라마 → 액자 (웹 wideOf === 'pano') */
    internal fun pano(src: Bitmap?): Boolean = ok(src) && src!!.width.toFloat() / src.height > 2.2f

    /** 전체를 먼저 보여 주고 다가간다 (웹 reelPic, 사용자 2026-12-30). at = 다가가기 시작하는 때(둘째 덩어리 자막과 함께), 0.35초.
     *  가로·정사각은 흐린 배경 위에 전체 → 원본 화소의 1.3배·처음의 2.2배까지만 (화면의 85% 넘게 찰 만큼 다가갈 수 있으면 끝까지). 세로는 꽉 찬 화면에서 12% 만, 짧은 장면은 6% 만 느리게 */
    private fun fillPic(c: Canvas, src: Bitmap, i: Int, t: Float, sec: Float, cx: Float?, pic: Paint, at: Float, gray: Boolean, full: Float, short: Boolean) {
        val sw = src.width.toFloat()
        val sh = src.height.toFloat()
        val cover = max(W / sw, H / sh)
        val fit = min(W / sw, H / sh)
        val wide = wide(src)
        val from = if (wide) fit else cover
        val cap = if (fit * 2.2f >= cover * 0.85f) cover else fit * 2.2f
        val calm = !wide && short
        val z = min(cap, 1.3f * W / 1080f * full)                                   // 거의 다 차면(88%) 마저 채운다: 얇은 띠는 덜 맞춘 것처럼 보인다
        val to = if (wide) max(fit, if (z >= cover * 0.88f) cover else z) else if (calm) cover else cover * 1.12f
        val r = 1f - ((t - at) / 0.35f).coerceIn(0f, 1f)
        val e = 1f - r * r * r
        val s = (from + (to - from) * e) * (1f + (if (calm) 0.06f else 0.03f) * (if (sec > 0f) t / sec else 0f))
        val dw = sw * s
        val dh = sh * s
        val aim = cx ?: 0.5f                                                        // 주인공(사람·음식) 쪽으로
        val x = min(0f, max(W - dw, W / 2 - (if (wide) 0.5f + (aim - 0.5f) * e else aim) * dw))
        val y = if (dh < H) min(H * (0.39f + 0.11f * e) - dh / 2, H - dh) else (H - dh) / 2   // 전체를 보여 줄 때는 조금 위로 (아래 자막이 덜 가리게)
        if (dh < H - 1) blurBg(c, src, i, 0.45f, gray)
        c.drawBitmap(src, null, RectF(x, y, x + dw, y + dh), pic)
    }

    private fun boxScale(src: Bitmap) = min((W - 28 * U) / src.width, H * 0.31f / src.height)
    /** 액자 아랫변 (자막 자리 계산용) */
    private fun boxLow(src: Bitmap) = H * 0.385f + src.height * boxScale(src) / 2

    /** 액자 (웹 reelBox): 흐린 배경 위에 전체가 보이게, 흰 테두리·살짝 기울임 */
    private fun boxPic(c: Canvas, src: Bitmap, i: Int, t: Float, sec: Float, gray: Boolean) {
        blurBg(c, src, i, 0.62f, gray)
        val w = src.width * boxScale(src)
        val h = src.height * boxScale(src)
        val z = (0.985f + 0.03f * (if (sec > 0f) t / sec else 0f)) * (0.94f + 0.06f * min(1f, t / 0.16f))
        c.save()
        c.translate(W / 2f, H * 0.385f)
        c.rotate(Math.toDegrees((if (i % 2 == 1) 1 else -1) * 0.022).toFloat())
        c.scale(z, z)
        c.drawRoundRect(-w / 2 - 3 * U, -h / 2 - 3 * U, w / 2 + 3 * U, h / 2 + 3 * U, 9 * U, 9 * U, brush(Color.WHITE).shadow(14, 5, 0.55f))
        c.clipPath(Path().apply { addRoundRect(RectF(-w / 2, -h / 2, w / 2, h / 2), 7 * U, 7 * U, Path.Direction.CW) })
        c.drawBitmap(src, null, RectF(-w / 2, -h / 2, w / 2, h / 2), picPaint(null, gray))
        c.restore()
    }

    // 흐린 배경 (웹 blurBg): 18×32 로 줄였다가 조금씩 밀어 겹쳐 72×128 로 키운다. 장면마다 처음 한 번만 만들어 다시 쓴다
    // (영상이 배경인 끝 카드는 멈춘 그림이라 한 번이면 되고, 파노라마 영상은 첫 그림의 흐린 배경을 그대로 쓴다)
    private var blurOf = WeakReference<Bitmap>(null)
    private var blurAt = -1
    private var blurOut: Bitmap? = null

    @Synchronized
    private fun blur(src: Bitmap, i: Int): Bitmap {
        if (blurOf.get() === src && blurAt == i) blurOut?.let { return it }
        val f = Paint(Paint.FILTER_BITMAP_FLAG)
        val s = max(144f / src.width, 256f / src.height) * 1.1f
        var b = Bitmap.createBitmap(144, 256, Bitmap.Config.ARGB_8888)
        Canvas(b).drawBitmap(src, null, RectF((144 - src.width * s) / 2, (256 - src.height * s) / 2, (144 + src.width * s) / 2, (256 + src.height * s) / 2), f)
        repeat(3) { b = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true) }   // 반씩 줄여 18×32 (한 번에 줄이면 점이 튐)
        val out = Bitmap.createBitmap(72, 128, Bitmap.Config.ARGB_8888)
        val g = Canvas(out)
        listOf(0 to 0, -3 to 0, 3 to 0, 0 to -3, 0 to 3, -2 to -2, 2 to 2, -2 to 2, 2 to -2).forEachIndexed { n, (x, y) ->
            f.alpha = 255 / (n + 1)
            g.drawBitmap(b, null, RectF(x - 4f, y - 4f, x + 76f, y + 132f), f)
        }
        blurOf = WeakReference(src); blurAt = i; blurOut = out
        return out
    }

    private fun blurBg(c: Canvas, src: Bitmap, i: Int, dark: Float, gray: Boolean = false) {
        c.drawBitmap(blur(src, i), null, RectF(-W * 0.02f, -H * 0.02f, W * 1.02f, H * 1.02f), picPaint(null, gray))
        c.drawColor(alpha(INK, dark))
    }

    // 장면이 바뀌는 0.1초 (웹 reelFrame): 세로를 40줄로 줄였다 늘려 덮어 위아래로 휙 지나가는 느낌. 같은 그림을 밀어 겹치면 그물무늬가 남았다 (릴스회의_V05).
    // 화면을 되읽을 수 없어 1/4 크기 비트맵에 한 번 더 그린다. 비트맵은 미리보기(메인)·녹화가 하나씩 다시 쓴다
    private val snaps = arrayOfNulls<Bitmap>(2)
    private val ALL = RectF(0f, 0f, W.toFloat(), H.toFloat())

    private fun rush(c: Canvas, k: Float, pic: (Canvas) -> Unit) {
        pic(c)
        val me = if (Looper.myLooper() == Looper.getMainLooper()) 0 else 1
        val snap = snaps[me] ?: Bitmap.createBitmap(W / 4, H / 4, Bitmap.Config.ARGB_8888).also { snaps[me] = it }
        pic(Canvas(snap).apply { drawColor(BG); scale(0.25f, 0.25f) })
        var b: Bitmap = snap
        repeat(3) { b = Bitmap.createScaledBitmap(b, b.width, b.height / 2, true) }   // 320 → 40줄. 매번 새 그림이라 다음 프레임이 안 덮어씀
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        p.alpha = (255 * 0.8f * k).roundToInt()
        c.drawBitmap(b, null, ALL, p)
        p.alpha = (255 * 0.6f * k).roundToInt()
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
        c.drawBitmap(b, null, ALL, p)
    }

    /** [광고] 배지. 법적 표시: 끝 카드까지 모든 프레임 처음부터 끝까지 */
    private fun adMark(c: Canvas, d: Draft) {
        if (d.ad.isNullOrEmpty()) return
        c.drawRoundRect(14 * U, 93 * U, (14 + 44) * U, (93 + 24) * U, 5 * U, 5 * U, brush(Color.WHITE))
        mid(c, "광고", 36 * U, 105.5f * U, brush(BG).apply { typeface = heavy; textSize = 13 * U; textAlign = Paint.Align.CENTER })
    }

    private fun alpha(color: Int, a: Float) = Color.argb((Color.alpha(color) * a.coerceIn(0f, 1f)).roundToInt(), Color.red(color), Color.green(color), Color.blue(color))

    private fun brush(c: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c }

    /** 캔버스 shadowBlur(흐림 = blur/2) 를 안드로이드 그림자 반지름(흐림 = 0.577r + 0.5)으로. 단위 u */
    private fun Paint.shadow(blur: Int, dy: Int, a: Float) = apply { setShadowLayer(blur * U * 0.866f, 0f, dy * U, alpha(Color.BLACK, a)) }

    /** 세로 가운데 y 에 글자. max 보다 넓으면 가로로 줄임 (canvas fillText maxWidth) */
    private fun mid(c: Canvas, txt: String, x: Float, y: Float, p: Paint, maxW: Float = Float.MAX_VALUE) {
        val w = p.measureText(txt)
        val sx = p.textScaleX
        if (w > maxW) p.textScaleX = sx * maxW / w
        val fm = p.fontMetrics
        c.drawText(txt, x, y - (fm.ascent + fm.descent) / 2, p)
        p.textScaleX = sx
    }

    /** 오른쪽 인스타 버튼 줄 폭 (R-03): 화면 높이 45% 아래 줄은 오른쪽 44u 를 비운다 (웹 SIDE) */
    internal fun side(y: Float): Float = if (y > H * 0.45f) 44 * U else 0f

    /** 릴스 글씨: 웹은 검은고딕, 앱은 폰의 가장 굵은 글꼴 (사용자 결정 2026-12-30 '폰 글씨 그대로') */
    private fun capPaint(px: Float, c: Int, align: Paint.Align = Paint.Align.LEFT) = brush(c).apply { typeface = black; textSize = px; textAlign = align }

    /** 자막 (웹 caption): 검은 테두리를 두른 큰 글씨가 톡 튀어나온다. 한 줄에 안 들어가면 줄이고, 그래도 길면 두 줄. t = 나온 지 몇 초, 돌려줌 = 실제로 놓인 자막의 윗변 */
    internal fun caption(c: Canvas, txt: String, hi: String?, y: Float, big: Int, t: Float = 9f, base: Int = Color.WHITE, mark: Int = LIME, least: Int = 38): Float {
        val max = W - side(y) - 48 * U
        val fill = capPaint(big * U, base)
        val wide = { s: String -> fill.measureText(s) }
        val floor = (if (big > 40) least else 31) * U
        while (wide(txt) > max && fill.textSize > floor) fill.textSize -= U
        var lines = listOf(txt)
        if (wide(txt) > max) {
            fill.textSize = big * U
            val q = txt.split(" ")
            val cut = (1 until q.size).map { k -> listOf(q.take(k).joinToString(" "), q.drop(k).joinToString(" ")) }.minByOrNull { it.maxOf(wide) }
            if (cut != null) {
                while (cut.maxOf(wide) > max && fill.textSize > 26 * U) fill.textSize -= U
                lines = cut
            }
            if (lines.maxOf(wide) > max) { fill.textSize = 28 * U; lines = Rules.wrapText(txt, max, wide) }
        }
        val size = fill.textSize
        val w = if (lines.maxOf(wide) > 268 * U) W - side(y) else W.toFloat()          // 오른쪽 버튼 줄에 닿을 만큼 길 때만 왼쪽으로
        val at = if (big > 45 && lines.size < 2) y else min(y, H * 0.64f - lines.size * size * 0.61f)   // 아래 35%는 인스타 글이 가린다
        val lh = size * 1.22f
        val k = min(1f, t / 0.16f)
        val z = 0.8f + 0.2f * k + 0.07f * sin(Math.PI.toFloat() * k)
        val a = min(1f, 0.75f + k)
        val edge = Paint(fill).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeWidth = size * 0.24f; color = alpha(INK, a) }.shadow(3, 3, 0.5f * a)
        val fm = fill.fontMetrics
        c.save()
        c.translate(w / 2, at)
        c.scale(z, z)
        for (pass in 0..1) lines.forEachIndexed { j, l ->   // 테두리를 먼저 다 그려야 옆 글자를 덮지 않는다
            val yy = (j - (lines.size - 1) / 2f) * lh - (fm.ascent + fm.descent) / 2
            var x = -wide(l) / 2
            if (pass == 0) c.drawText(l, x, yy, edge)
            else for ((part, on) in Rules.hiParts(l, hi)) {
                fill.color = alpha(if (on) mark else base, a)
                c.drawText(part, x, yy, fill)
                x += wide(part)
            }
        }
        c.restore()
        return at - lines.size * lh / 2
    }

    private val SAVE = floatArrayOf(1f, -9f, 14f, -9f, 14f, 9f, 7.5f, 3.5f, 1f, 9f)    // 책갈피
    private val SEND = floatArrayOf(0f, -4f, 17f, -9f, 10f, 9f, 6.5f, 1.5f)             // 종이비행기

    /** 알약 칩 한 줄 (웹 chip). on = 떠오르는 정도 0~1, icon 이 있으면 끝 카드의 큰 알약 (흰 표 한가운데 = 176u) */
    private fun chip(c: Canvas, txt: String, y: Float, bg: Int, fg: Int, on: Float, icon: FloatArray? = null) {
        val a = on.coerceIn(0f, 1f)
        if (a == 0f) return
        val ic = if (icon != null) 24 * U else 0f
        var fs = if (icon != null) 19 else 15
        val p = capPaint(fs * U, alpha(fg, a))
        while (p.measureText(txt) + ic > 262 * U && fs > 12) p.textSize = --fs * U
        val tw = p.measureText(txt) + ic
        val h = (if (icon != null) 34 else 28) * U
        val w = tw + (if (icon != null) 32 else 24) * U
        val z = 0.85f + 0.15f * a + 0.06f * sin(Math.PI.toFloat() * a)
        c.save()
        c.translate(if (icon != null) 176 * U else W / 2f, y)
        c.scale(z, z)
        c.drawRoundRect(-w / 2, -h / 2, w / 2, h / 2, h / 2, h / 2, brush(alpha(bg, a)).shadow(6, 2, 0.35f * a))
        val x = -tw / 2
        if (icon != null) c.drawPath(poly(icon.size / 2) { floatArrayOf(x + icon[it * 2] * U, icon[it * 2 + 1] * U) }, p)
        mid(c, txt, x + ic, U, p)
        c.restore()
    }

    /** 폭에 맞게 글자 크기를 줄인다 (가로로 누르지 않음) */
    private fun shrink(p: Paint, txt: String, w: Float) = p.apply { textSize *= min(1f, w / measureText(txt).coerceAtLeast(1f)) }

    private fun poly(n: Int, at: (Int) -> FloatArray) = Path().apply {
        for (k in 0 until n) at(k).let { (x, y) -> if (k == 0) moveTo(x, y) else lineTo(x, y) }
        close()
    }

    /** 위 가운데 ① 채소 (웹 stepChip) */
    private fun stepChip(c: Canvas, n: Int, name: String, t: Float) {
        val y = H * 0.185f
        val a = min(1f, t / 0.2f)
        val p = capPaint(17 * U, alpha(Color.WHITE, a))
        val w = p.measureText(name) + 52 * U
        val x = (W - w) / 2
        c.drawRoundRect(x, y - 16 * U, x + w, y + 16 * U, 16 * U, 16 * U, brush(alpha(INK, a)))
        c.drawCircle(x + 17 * U, y, 12 * U, brush(alpha(LIME, a)))
        mid(c, "$n", x + 17 * U, y + U, capPaint(17 * U, alpha(INK, a), Paint.Align.CENTER))
        mid(c, name, x + 36 * U, y + U, p)
    }

    /** 첫 장면 가격 스티커: 톱니 원 (웹 priceTag) */
    private fun priceTag(c: Canvas, small: String, big: String, ad: Boolean) {
        c.save()
        c.translate(288 * U, (if (ad) 300 else 288) * U)   // 광고 글은 훅이 아래로 내려와 있어 조금 더 아래에
        c.rotate(Math.toDegrees(-0.12).toFloat())
        c.drawPath(poly(40) { k -> val r = (if (k % 2 == 1) 47 else 53) * U; val a = k * Math.PI.toFloat() / 20; floatArrayOf(cos(a) * r, sin(a) * r) }, brush(RED).shadow(8, 3, 0.4f))
        mid(c, small, 0f, -15 * U, capPaint(15 * U, Color.WHITE, Paint.Align.CENTER), 78 * U)
        mid(c, big, 0f, 9 * U, shrink(capPaint(24 * U, LIME, Paint.Align.CENTER), big, 76 * U))
        c.restore()
    }

    private val CARE = Regex("^(주의|휴무|브레이크)")
    private val WON = Regex("[0-9]\\s?[만천]?\\s?원")

    /** 끝 '한 장 정리' (웹 reelCard): 흰 표(검은 머리 + [이름표, 값] 줄 + 방문 기준·계정) 아래에 저장 권유 → 보내기 권유가 차례로. 줄이 없으면 권유만 */
    private fun card(c: Canvas, d: Draft, src: Bitmap?, t: Float) {
        val rows = d.card.orEmpty().take(6)
        val k = min(1f, t / 0.22f)
        if (ok(src)) blurBg(c, src!!, d.blocks.size, 0.42f)
        val head = Rules.draftStr(d, "cardHead") ?: if (!d.ad.isNullOrEmpty()) "저장해 두고 확인하세요" else "가기 전에 저장해 두세요"
        val share = Rules.draftStr(d, "cardShare")
        val name = Rules.draftStr(d, "cardName") ?: d.title
        val turn = if (share != null) Rules.cardSec(d).toFloat() * 0.55f else 99f
        var bottom = H * 0.44f
        if (rows.isEmpty()) caption(c, name, null, H * 0.34f, 34, t)
        else {
            val x = 26 * U
            val w = W - 60 * U
            val top = 122 * U
            val hh = 46 * U
            val footTxt = Rules.draftStr(d, "cardFoot")
            val foot = (if (footTxt != null) 20 else 8) * U
            val vx = x + 70 * U
            val vw = w - 82 * U
            val big = (if (rows.size < 4) 21 else if (rows.size < 5) 19 else 17) * U   // 줄이 적으면 크게
            val vp = capPaint(big, INK)
            val vals = rows.map { r ->   // 값은 두 줄까지. 가격(각 3,000원)은 갈라지지 않게 띄어쓰기에서 나눈다
                val v = r.getOrElse(1) { "" }
                val q = v.split(" ")
                if (q.size < 2 || vp.measureText(v) <= vw) return@map listOf(v)
                var j = q.size - 1
                while (j > 1 && vp.measureText(q.take(j).joinToString(" ")) > vw) j--
                if (j > 1 && q[j - 1] == "각") j--
                listOf(q.take(j).joinToString(" "), q.drop(j).joinToString(" "))
            }
            val units = vals.fold(0f) { a, v -> a + if (v.size > 1) 1.55f else 1f }
            val rh = min(big * 2.18f, (H * 0.585f - top - hh - foot - 8 * U) / units)
            val fs = min(big, rh * 0.5f)
            val h = hh + 8 * U + units * rh + foot
            bottom = top + h
            if (k < 1f) c.saveLayerAlpha(null, (255 * k).roundToInt()) else c.save()
            c.translate(0f, (1 - k) * 26 * U)
            c.drawRoundRect(x + 4 * U, top + 5 * U, x + 4 * U + w, top + 5 * U + h, 16 * U, 16 * U, brush(alpha(Color.BLACK, 0.45f)))
            c.drawRoundRect(x, top, x + w, top + h, 16 * U, 16 * U, brush(Color.WHITE))
            c.drawPath(Path().apply { val r = 16 * U; addRoundRect(RectF(x, top, x + w, top + hh), floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f), Path.Direction.CW) }, brush(INK))
            mid(c, name, x + w / 2, top + 12.5f * U, capPaint(13 * U, Color.WHITE, Paint.Align.CENTER), w - 30 * U)   // 웹 14u·21u: 폰 글꼴은 글자가 커서 두 줄이 맞닿아 조금 줄임
            mid(c, "한 장 정리", x + w / 2, top + 32.5f * U, capPaint(19 * U, LIME, Paint.Align.CENTER))
            vp.textSize = fs
            val price = rows.indexOfFirst { WON.containsMatchIn(it.getOrElse(1) { "" }) }     // 대표 가격 = 첫 가격 줄
            val line = brush(alpha(Color.BLACK, 0.12f))
            var y = top + hh + 4 * U
            rows.forEachIndexed { j, r ->
                val label = r.getOrElse(0) { "" }
                val h1 = rh * (if (vals[j].size > 1) 1.55f else 1f)
                val m = y + h1 / 2
                val care = CARE.containsMatchIn(label)
                val a = ((t - 0.18f - 0.13f * j) / 0.18f).coerceIn(0f, 1f)                // 한 줄씩 왼쪽에서 (멈춘 그림처럼 보이지 않게)
                if (a <= 0f) { y += h1; return@forEachIndexed }
                if (a < 1f) c.saveLayerAlpha(x, y, x + w, y + h1, (255 * a).roundToInt()) else c.save()
                c.translate(-10 * U * (1 - a) * (1 - a), 0f)
                c.drawRoundRect(x + 11 * U, m - fs * 0.75f, x + 61 * U, m + fs * 0.75f, 6 * U, 6 * U, brush(if (care) RED else LIME))
                mid(c, label, x + 36 * U, m + U * 0.6f, shrink(capPaint(fs * 0.82f, if (care) Color.WHITE else INK, Paint.Align.CENTER), label, 44 * U))
                vp.color = if (care || j == price) RED else INK
                vals[j].forEachIndexed { q, l -> mid(c, l, vx, m + (q - (vals[j].size - 1) / 2f) * fs * 1.22f + U * 0.6f, vp, vw) }
                c.restore()
                y += h1
                if (j < rows.size - 1) c.drawRect(x + 11 * U, y, x + w - 11 * U, y + max(1f, U * 0.7f), line)
            }
            if (footTxt != null) mid(c, footTxt, x + w / 2, top + h - 11 * U, brush(0xFF666B73.toInt()).apply { typeface = semi; textSize = 10.5f * U; textAlign = Paint.Align.CENTER }, w - 24 * U)
            c.restore()
        }
        val y = min(bottom + 24 * U, H * 0.62f)
        if (share != null && t >= turn) chip(c, share, y, RED, Color.WHITE, (t - turn) / 0.2f, SEND)
        else chip(c, head, y, LIME, INK, (t - 0.3f - 0.13f * rows.size) / 0.2f, SAVE)
        adMark(c, d)
    }

    /**
     * 릴스 MP4 (H.264 30fps, 영상 장면이 있으면 현장음 AAC) 를 cacheDir/reel_<글 id>.mp4 에 만든다.
     * 크기: 넉넉한 폰은 인스타 권장 1080×1920·16Mbps, 그 밖은 720×1280·8Mbps (hd = null 이면 [canHd] 로 판단, 시험은 직접 지정).
     * onProgress(완료/전체) 는 메인 스레드에서 1% 바뀔 때마다. 실패 시 ReelError(문구).
     */
    suspend fun makeMp4(ctx: Context, p: Post, hd: Boolean? = null, voice: File? = null, onProgress: (Float) -> Unit): File = Clip.heavy.withLock { make(ctx, p, hd, voice, onProgress) }

    private suspend fun make(ctx: Context, p: Post, hd: Boolean?, voice: File?, onProgress: (Float) -> Unit): File = withContext(Dispatchers.Default) {
        val d = p.draft
        if (d == null || d.blocks.isEmpty()) throw ReelError(FAIL)
        if (d.blocks.any { b -> sceneMedia(p, d, b)?.let { it.file.isEmpty() || !File(ctx.filesDir, it.file).isFile } == true })
            throw ReelError(if (p.media.any { it.file.isEmpty() && it.vr && !it.gone }) FETCHING else NO_SRC)
        val counts = d.blocks.map { (secOf(it).toDouble() * FPS).roundToInt().coerceAtLeast(0) }   // 장면 프레임 수 = round(sec×30)
        val cardN = if (!Rules.hasCard(d)) 0 else (Rules.cardSec(d) * FPS).roundToInt()   // 끝 카드 프레임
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
                val f = make(ctx, p, d, counts, cardN, total, t.first, t.second, voice, onProgress)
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

    private suspend fun make(ctx: Context, p: Post, d: Draft, counts: List<Int>, cardN: Int, total: Int, hd: Boolean, safe: Boolean, voice: File?, onProgress: (Float) -> Unit): File {
        val tmp = File(ctx.cacheDir, "reel_making.mp4")
        tmp.delete()
        try {
            val out = encode(ctx, p, d, counts, cardN, total, tmp, hd, safe, voice, onProgress)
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
        ctx: Context, p: Post, d: Draft, counts: List<Int>, cardN: Int, total: Int, tmp: File, hd: Boolean, safe: Boolean, voice: File?, onProgress: (Float) -> Unit,
    ): Int {
        val sound = runCatching { sound(ctx, p, d, counts, total, voice) }.onFailure { if (it is ReelError) throw it }.getOrNull()   // 현장음 (R-02). 못 만들면 소리 없이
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
        suspend fun put(i: Int, src: Bitmap?, j: Int, sec: Float, isVideo: Boolean, cx: Float? = null, tone: DoubleArray? = null, full: Float = 1f) {
            currentCoroutineContext().ensureActive()
            val c = surface.lockHardwareCanvas()
            try {
                if (big) c.scale(1.5f, 1.5f)                                       // 720×1280 좌표로 그려 1080×1920 에 (글씨는 선명하게 다시 그려짐)
                frame(c, d, i, src, j.toFloat() / FPS, sec, isVideo, cx, tone, full)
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
        try {
            for ((i, b) in d.blocks.withIndex()) {
                val n = counts[i]
                last = null
                var tone: DoubleArray? = null                                      // 명암 펴기 값 (영상은 첫 그림으로 정해 끝까지 같게)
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
                        val path = if (ok) aimVideo(file, r, rot, startUs, minOf(sec, Clip.MAX_FRAMES.toFloat() / FPS), aimX(b)) else null       // 녹화 전에 0.2초마다 주인공 위치를 미리 봄
                        val cxAt = { j: Int -> path?.let { Aim.now(it, minOf(j, Clip.MAX_FRAMES - 1).toFloat() / FPS) } }   // 8초 뒤 멈춘 그림은 위치도 멈춤
                        var j = 0
                        var cur: Bitmap? = null
                        var still: Float? = null
                        var full = 1f                                                      // 720 으로 저장해도 미리보기와 똑같이 다가가게
                        try {
                            decode(file, minOf(n, Clip.MAX_FRAMES), rot, startUs, 1.0, if (big) 1920 else 1280) { b -> cur = b; if (j == 0) { tone = toneSee(b, true); full = fullOf(ctx, m, b) }; put(i, b, j, sec, true, cxAt(j), tone, full); j++ }
                            while (j < n) { put(i, cur, j, sec, true, cxAt(j), tone, full); j++ }   // 8초 넘는 장면은 마지막 그림 유지
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: ReelError) {
                            throw e   // 인코더 쪽 문제 → makeMp4 가 다시 만든다
                        } catch (e: Exception) {
                            Log.w("Reel", "영상 풀기 실패(${j}프레임, 천천히=$safe): ${e.message}")
                            if (!safe) throw e
                            stills++
                            if (cur == null) { cur = grab(r, startUs, if (big) 1920 else 1280); still = aimSee(cur, aimX(b)); tone = toneSee(cur, true); full = fullOf(ctx, m, cur) }
                            while (j < n) { put(i, cur, j, sec, true, cxAt(j) ?: still, tone, full); j++ }
                        }
                        last = cur
                    } finally {
                        r.release()
                    }
                } else {
                    val src = m?.src?.takeIf { it.isNotEmpty() }?.let { Images.load(ctx, it, if (big) 2560 else 1920) }?.apply { setHasMipMap(true) }   // 사진은 장면마다 한 번 읽어 재사용. 2배 넘게 줄여 그려도 자글거리지 않게
                    val full = fullOf(ctx, m, src)
                    val cx = aimSee(src, aimX(b))
                    tone = toneSee(src, false)
                    for (j in 0 until n) put(i, src, j, sec, false, cx, tone, full)
                    last = src
                }
            }
            for (j in 0 until cardN) put(d.blocks.size, last, j, Rules.cardSec(d).toFloat(), false)
            enc.signalEndOfInputStream()
            drain(true, 0)
            return out
        } finally {
            snaps[1] = null
            runCatching { enc.stop() }
            runCatching { enc.release() }
            runCatching { surface.release() }
            if (muxStarted) runCatching { mux.stop() }
            runCatching { mux.release() }
        }
    }

    /** 영상 장면들의 원래 소리를 장면 자리에 깔고 배경 음악(p.music)을 더한 AAC (둘 다 없으면 null = 소리 없는 영상) */
    private fun sound(ctx: Context, p: Post, d: Draft, counts: List<Int>, total: Int, voice: File?): Pair<MediaFormat, List<Sound.Sample>>? {
        val parts = mutableListOf<Sound.Part>()
        var f = 0
        for ((i, b) in d.blocks.withIndex()) {
            val m = sceneMedia(p, d, b)
            if (m?.kind == "영상" && m.file.isNotEmpty() && counts[i] > 0) {
                val path = File(ctx.filesDir, m.file).path
                val r = MediaMetadataRetriever()
                val durUs = try { r.setDataSource(path); (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000 } catch (e: Exception) { -1L } finally { r.release() }
                parts += Sound.Part(path, startUs(b, durUs, m.off), (f.toLong() * Sound.RATE / FPS).toInt(), (minOf(counts[i], Clip.MAX_FRAMES).toLong() * Sound.RATE / FPS).toInt())
            }
            f += counts[i]
        }
        val n = (total.toLong() * Sound.RATE / FPS).toInt()
        val pcm = if (parts.isEmpty()) null else Sound.mix(parts, n)
        val music = p.music.orEmpty()   // 부르는 쪽이 기본값(마지막에 고른 곡)까지 채워 넘긴다 (Store.musicOf)
        if (music.isEmpty() && voice == null) return pcm?.let { Sound.aac(it) }
        val out = pcm ?: ShortArray(n)
        // 배경 음악: 영상 장면이 있으면 현장음 아래로 작게 0.25, 사진만이면 0.8. 못 불러오면 음악 없이
        // 영상 + 음성이면 음악은 음성 뒤에 깐다: 말하는 동안 현장음만 줄이고 음악은 0.25 그대로 (함께 줄이면 음악이 안 들리고 말 사이가 비었다, 릴스회의_V05)
        val late = voice != null && parts.isNotEmpty()
        val bed = { runCatching { Sound.bed(ctx, music, out, if (parts.isNotEmpty()) 0.25f else 0.8f) }.getOrDefault(false) }
        var ok = !late && bed()
        // 음성: 말하는 동안 음악·현장음을 줄이고 그 위에. 골랐는데 못 넣으면 소리 없는 영상 대신 알린다
        if (voice != null && !runCatching { Voice.into(voice, out) }.getOrDefault(false)) throw ReelError("음성 파일을 열지 못했어요 · 초안의 [음성]에서 다시 만들어 주세요")
        if (late) ok = bed()
        if (ok || voice != null) Sound.fx(ctx, d, counts.map { it * Sound.RATE / FPS }, out)
        return if (ok || pcm != null || voice != null) Sound.aac(out) else null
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

    /** 원본이 읽은 그림보다 몇 배 큰지 (웹 fitPic 의 _full): 다가가는 한도를 원본으로 재야 작게 읽은 미리보기도 저장한 영상과 똑같이 다가간다. 영상은 1920 으로 푸니 그만큼까지만 */
    internal fun fullOf(ctx: Context, m: Media?, src: Bitmap?): Float = runCatching {
        if (m == null || !ok(src)) return 1f
        val side = if (m.kind == "영상" && m.file.isNotEmpty()) {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(File(ctx.filesDir, m.file).path)
                min(1920, max(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt(), r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt()))
            } finally { r.release() }
        } else BitmapFactory.Options().apply { inJustDecodeBounds = true; BitmapFactory.decodeFile(File(ctx.filesDir, m.src!!).path, this) }.let { max(it.outWidth, it.outHeight) }
        max(1f, side.toFloat() / max(src!!.width, src.height))
    }.getOrDefault(1f)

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
