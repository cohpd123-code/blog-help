package com.blogdoumi.app.media

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

// 릴스 영상 클립을 30fps 로 뽑는다 (B-06). MediaExtractor + MediaCodec 디코더로 앞에서부터 한 번만 풀고(되감기 없음),
// 그림은 한 장(Bitmap)을 계속 덮어써서 메모리는 클립 길이와 상관없이 그림 한 장 + 원본 한 프레임만 쓴다.
// 장면 길이(n 프레임)만큼만 풀고 멈추므로 긴 영상도 앞 몇 초만 읽는다. 실패하면 예외 → Reel 이 천천히 다시 만들고, 그래도 안 되면 멈춘 그림으로 넣는다.
object Clip {
    /** 무거운 영상 작업(초안 사진·장면 모음, 릴스 만들기, 영상 사본 줄이기)은 앱 전체에서 하나씩 (디코더·메모리가 겹쳐 꺼지지 않게, 평가V03 P0-2) */
    val heavy = Mutex()

    const val FPS = 30
    /** 그림 긴 변 상한 (릴스 720×1280 에 1.8배 디테일 컷까지 버티는 크기) */
    private const val MAX_SIDE = 1280
    /** 영상 클립은 앞 8초까지만 풀고 그 뒤는 마지막 그림 유지 (긴 장면에서 시간·전력 위험 줄이기) */
    const val MAX_FRAMES = 8 * FPS

    /** 내보낼 j번째 프레임의 시각(µs) */
    fun due(j: Int, rate: Double = 1.0): Long = (j * 1_000_000L / FPS * rate).toLong()   // rate 0.7 = 0.7배 느리게 (마지막 영상 컷)

    /**
     * 원본 프레임이 시각 순서로 올 때, 내보낼 30fps 프레임마다 '그 시각에 화면에 있던 원본 프레임'(시각 ≤ due 중 마지막)을 고른다.
     * frame(p) = (앞 그림으로 내보낼 개수, 이 프레임을 그림으로 바꿔야 하나). 원본이 60fps 면 쓰지 않을 프레임은 바꾸지 않는다.
     */
    class Picker(private val n: Int, private val rate: Double = 1.0) {
        private var j = 0
        private var prev = -1L
        val left: Int get() = n - j

        fun frame(p: Long): Pair<Int, Boolean> {
            var k = 0
            while (j < n && due(j, rate) < p) { j++; k++ }
            val gap = if (prev < 0) Long.MAX_VALUE / 4 else p - prev   // 다음 프레임은 대략 같은 간격 뒤에 온다고 본다
            prev = p
            return k to (j < n && p + gap > due(j, rate))
        }
    }

    /** 원본 w×h 를 긴 변 max(기본 MAX_SIDE, 1080 녹화는 1920) 이하로 줄인 크기 (비율 유지, 최소 1) */
    fun fit(w: Int, h: Int, max: Int = MAX_SIDE): Pair<Int, Int> {
        val m = maxOf(w, h)
        if (m <= max) return w to h
        return maxOf(1, w * max / m) to maxOf(1, h * max / m)
    }

    // 색 변환 계수 (>>10): [y 기준점, y 배율, v→r, u→g, v→g, u→b]. 디코더가 알려 준 색 표준·범위로 고른다 (릴스화질_회의결과_V01 B)
    val BT601 = intArrayOf(16, 1192, 1634, 400, 833, 2066)
    val BT709 = intArrayOf(16, 1192, 1836, 218, 546, 2163)
    val BT2020 = intArrayOf(16, 1192, 1719, 192, 666, 2193)   // HDR 영상(HLG·PQ)의 색 표준
    private val BT2020_FULL = intArrayOf(0, 1024, 1510, 168, 585, 1927)
    private val BT601_FULL = intArrayOf(0, 1024, 1436, 352, 731, 1815)
    private val BT709_FULL = intArrayOf(0, 1024, 1613, 192, 479, 1900)

    /** 디코더 출력 형식 → 계수. 표준을 안 알려 주면 HD(짧은 변 720 이상)는 BT.709, 그 밖은 BT.601 (방송·폰 관례) */
    fun coefOf(fmt: MediaFormat?, w: Int, h: Int): IntArray {
        val std = fmt?.takeIf { it.containsKey(MediaFormat.KEY_COLOR_STANDARD) }?.getInteger(MediaFormat.KEY_COLOR_STANDARD)
        val full = fmt?.takeIf { it.containsKey(MediaFormat.KEY_COLOR_RANGE) }?.getInteger(MediaFormat.KEY_COLOR_RANGE) == MediaFormat.COLOR_RANGE_FULL
        val sd = std == MediaFormat.COLOR_STANDARD_BT601_PAL || std == MediaFormat.COLOR_STANDARD_BT601_NTSC || (std == null && minOf(w, h) < 720)
        if (std == MediaFormat.COLOR_STANDARD_BT2020) return if (full) BT2020_FULL else BT2020
        return if (sd) (if (full) BT601_FULL else BT601) else (if (full) BT709_FULL else BT709)
    }

    private fun at(a: ByteArray, i: Int, d: Int) = if (i >= 0 && i < a.size) a[i].toInt() and 0xFF else d

    /**
     * YUV_420_888 한 장 → ARGB. 원본(crop left·top, w×h)을 sw×sh 로 줄이고, rot(0·90·180·270, 시계 방향)만큼 돌려 out 에 쓴다.
     * 줄이기: 2배 이상이면 칸 넓이 평균(계단·반짝임 없음), 그 밖은 쌍선형. 색(u·v)은 늘 쌍선형 (예전 '가까운 점 뽑기' 대신, 화질 회의 A).
     * y 는 픽셀 간격 1(규격), u·v 는 같은 행·픽셀 간격. 반환 = (가로, 세로). 프레임마다 도는 곳이라 픽셀마다 객체를 만들지 않는다.
     */
    fun yuvToArgb(
        y: ByteArray, yRow: Int, u: ByteArray, v: ByteArray, cRow: Int, cPix: Int,
        left: Int, top: Int, w: Int, h: Int, sw: Int, sh: Int, rot: Int, out: IntArray, k: IntArray = BT601,
    ): Pair<Int, Int> {
        val ow = if (rot == 90 || rot == 270) sh else sw
        val box = w >= 2 * sw && h >= 2 * sh
        // 가로 위치 미리 계산: 상자면 [x0,x1), 아니면 쌍선형 (x0, 무게 0~255). 색은 원본 가운데 위치 기준 (256배 고정소수점)
        val x0 = IntArray(sw); val x1 = IntArray(sw); val cx = IntArray(sw)
        for (sx in 0 until sw) {
            val f = maxOf(0, ((2L * sx + 1) * w * 128 / sw).toInt() - 128)   // 출력 칸 가운데의 원본 위치 ×256
            if (box) { x0[sx] = left + sx * w / sw; x1[sx] = maxOf(x0[sx] + 1, left + (sx + 1) * w / sw) }
            else { x0[sx] = left + minOf(f shr 8, w - 1); x1[sx] = if ((f shr 8) + 1 < w) f and 255 else 0 }
            cx[sx] = maxOf(0, (left * 256 + f - 128) / 2)
        }
        val (yo, ym, rv, gu, gv, bu) = k
        for (sy in 0 until sh) {
            val fy = maxOf(0, ((2L * sy + 1) * h * 128 / sh).toInt() - 128)
            val y0: Int; val y1: Int
            if (box) { y0 = top + sy * h / sh; y1 = maxOf(y0 + 1, top + (sy + 1) * h / sh) }
            else { y0 = top + minOf(fy shr 8, h - 1); y1 = if ((fy shr 8) + 1 < h) fy and 255 else 0 }
            val cy = maxOf(0, (top * 256 + fy - 128) / 2)
            val cr0 = (cy shr 8) * cRow; val cr1 = cr0 + cRow; val cwy = cy and 255
            // 이 줄의 첫 점이 out 에서 놓일 자리와, 다음 점으로 갈 때 더할 값
            val (o0, dx) = when (rot) {
                90 -> (sh - 1 - sy) to ow
                180 -> ((sh - 1 - sy) * ow + sw - 1) to -1
                270 -> ((sw - 1) * ow + sy) to -ow
                else -> (sy * ow) to 1
            }
            var o = o0
            for (sx in 0 until sw) {
                val luma: Int
                if (box) {
                    var sum = 0
                    for (yy in y0 until y1) { val r = yy * yRow; for (xx in x0[sx] until x1[sx]) sum += at(y, r + xx, 16) }
                    luma = sum / ((y1 - y0) * (x1[sx] - x0[sx]))
                } else {
                    val i = y0 * yRow + x0[sx]; val ax = x1[sx]; val n = if (ax > 0) 1 else 0; val m = if (y1 > 0) yRow else 0
                    val top2 = at(y, i, 16) * (256 - ax) + at(y, i + n, 16) * ax
                    val bot2 = at(y, i + m, 16) * (256 - ax) + at(y, i + m + n, 16) * ax
                    luma = (top2 * (256 - y1) + bot2 * y1) shr 16
                }
                val c0 = (cx[sx] shr 8) * cPix; val cwx = cx[sx] and 255
                val cu = ((at(u, cr0 + c0, 128) * (256 - cwx) + at(u, cr0 + c0 + cPix, 128) * cwx) * (256 - cwy) + (at(u, cr1 + c0, 128) * (256 - cwx) + at(u, cr1 + c0 + cPix, 128) * cwx) * cwy shr 16) - 128
                val cv = ((at(v, cr0 + c0, 128) * (256 - cwx) + at(v, cr0 + c0 + cPix, 128) * cwx) * (256 - cwy) + (at(v, cr1 + c0, 128) * (256 - cwx) + at(v, cr1 + c0 + cPix, 128) * cwx) * cwy shr 16) - 128
                val l = (luma - yo).coerceAtLeast(0) * ym
                val r = ((l + rv * cv) shr 10).coerceIn(0, 255)
                val g = ((l - gv * cv - gu * cu) shr 10).coerceIn(0, 255)
                val b = ((l + bu * cu) shr 10).coerceIn(0, 255)
                out[o] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                o += dx
            }
        }
        return if (rot == 90 || rot == 270) sh to sw else sw to sh
    }

    private operator fun IntArray.component6() = this[5]

    /** 디코더 한 프레임을 덮어쓸 그림·버퍼 (프레임마다 새로 만들지 않게) */
    private class Holder {
        var y = ByteArray(0); var u = ByteArray(0); var v = ByteArray(0); var px = IntArray(0)
        var bmp: Bitmap? = null
    }

    private fun Image.Plane.copyTo(old: ByteArray): ByteArray {
        val b = buffer.duplicate().apply { rewind() }
        val a = if (old.size == b.remaining()) old else ByteArray(b.remaining())
        b.get(a)
        return a
    }

    /** 16비트 표본(P010: 위 10비트에 값)의 윗바이트만 모아 8비트 평면으로 (보폭도 절반) */
    private fun hiBytes(a: ByteArray): ByteArray = ByteArray(a.size / 2) { a[it * 2 + 1] }

    /** 이 영상이 HDR10(PQ) 인지. 갤럭시 'HDR10+ 동영상' 이 이것 (HLG 는 SDR 화면에서도 그럴듯해 BT.2020 계수로만 풂) */
    fun isPq(fmt: MediaFormat?): Boolean =
        fmt?.takeIf { it.containsKey(MediaFormat.KEY_COLOR_TRANSFER) }?.getInteger(MediaFormat.KEY_COLOR_TRANSFER) == MediaFormat.COLOR_TRANSFER_ST2084

    /** PQ 값(0~255) → 빛의 양. 203니트(BT.2408 기준 흰색)를 1로 */
    private val PQ_LIN = FloatArray(256) { i ->
        val p = (i / 255.0).pow(1 / 78.84375)
        (10000 * (max(p - 0.8359375, 0.0) / (18.8515625 - 18.6875 * p)).pow(1 / 0.1593017578125) / 203).toFloat()
    }
    /** 빛의 양(0~1, 4096칸) → BT.709 감마 0~255 */
    private val SDR_GAMMA = IntArray(4097) { i -> val l = i / 4096.0; (255 * (if (l < 0.018) 4.5 * l else 1.099 * l.pow(0.45) - 0.099)).roundToInt().coerceIn(0, 255) }
    private fun q(v: Float) = (v * 4096).toInt().coerceIn(0, 4096)

    /** HDR10(PQ, BT.2020) 그림을 SDR(BT.709)로: 화소마다 빛의 양으로 풀고 → BT.709 색으로 → 흰색보다 밝은 곳은 부드럽게 눌러 → 감마. FrameMemTest.pq 로 확인 */
    private fun pqToSdr(px: IntArray, n: Int) {
        for (i in 0 until n) {
            val c = px[i]
            val r0 = PQ_LIN[c shr 16 and 255]; val g0 = PQ_LIN[c shr 8 and 255]; val b0 = PQ_LIN[c and 255]
            var r = 1.6605f * r0 - 0.5876f * g0 - 0.0728f * b0
            var g = -0.1246f * r0 + 1.1329f * g0 - 0.0083f * b0
            var b = -0.0182f * r0 - 0.1006f * g0 + 1.1187f * b0
            val y = 0.2126f * r + 0.7152f * g + 0.0722f * b
            if (y > 0.8f) { val k = (0.8f + 0.2f * (1 - exp(-(y - 0.8f) / 0.2f))) / y; r *= k; g *= k; b *= k }
            px[i] = (0xFF shl 24) or (SDR_GAMMA[q(r)] shl 16) or (SDR_GAMMA[q(g)] shl 8) or SDR_GAMMA[q(b)]
        }
    }

    private fun toBitmap(img: Image, rot: Int, hd: Holder, max: Int, k: IntArray, pq: Boolean): Bitmap {
        val cr = img.cropRect
        val (sw, sh) = fit(cr.width(), cr.height(), max)
        val pl = img.planes
        // 8비트 YUV 는 직접 푼다. 10비트 HDR(P010)은 윗바이트로, HDR10(PQ)이면 SDR 색으로 바꿔서. 그 밖은 예외 (줄무늬 그림 방지, 릴스구도점검_V01)
        // 2026-12-20: 예전엔 영상 만들기에서 10비트를 예외로 넘겨, 장면마다 MediaMetadataRetriever 를 수십 번 불러 HDR 4K 면 폰이 꺼질 위험이 있었음
        val wide = pl.size >= 3 && pl[0].pixelStride == 2 && (img.format == ImageFormat.YUV_420_888 || img.format == ImageFormat.YCBCR_P010)
        if (pl.size < 3 || !(img.format == ImageFormat.YUV_420_888 && pl[0].pixelStride == 1 || wide)) throw IllegalStateException("이 영상 형식은 직접 못 풀어요")
        val d = if (wide) 2 else 1
        hd.y = pl[0].copyTo(hd.y); hd.u = pl[1].copyTo(hd.u); hd.v = pl[2].copyTo(hd.v)
        if (wide) { hd.y = hiBytes(hd.y); hd.u = hiBytes(hd.u); hd.v = hiBytes(hd.v) }
        if (hd.px.size != sw * sh) hd.px = IntArray(sw * sh)
        val (ow, oh) = yuvToArgb(
            hd.y, pl[0].rowStride / d, hd.u, hd.v, pl[1].rowStride / d, pl[1].pixelStride / d,
            cr.left, cr.top, cr.width(), cr.height(), sw, sh, rot, hd.px, k,
        )
        if (pq) pqToSdr(hd.px, ow * oh)
        val b = hd.bmp?.takeIf { it.width == ow && it.height == oh } ?: Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888).also { hd.bmp = it }
        b.setPixels(hd.px, 0, ow, 0, 0, ow, oh)
        return b
    }

    /**
     * 디코더 하나로 시각마다 가장 가까운 키프레임 한 장씩, 긴 변 maxSide 이하로 푼다 (초안 장면 모음·대표 장면).
     * MediaMetadataRetriever 는 부를 때마다 미디어 서버가 원본 크기 디코더를 새로 만들어, 4K·8K HDR 영상 두 개면 폰 메모리가 바닥나
     * 앱이 꺼졌다(2026-12-20 갤럭시 S23+ LOW_MEMORY, 상태 100). 여기서는 디코더를 한 번만 만들고 그림도 작게만 만든다.
     * 돌려주는 것: 시각마다 (실제로 뽑은 키프레임 시각 µs, 그림) 또는 null. 디코더를 못 만들거나 형식을 못 풀면 예외 → 부른 쪽이 정함.
     * soft = 하드웨어 디코더가 굳었을 때 다시 해 볼 소프트웨어 디코더 (1080p 이하만, 더 크면 메모리 때문에 원래 디코더)
     */
    fun syncFrames(path: String, timesUs: List<Long>, maxSide: Int, soft: Boolean = false): List<Pair<Long, Bitmap>?> {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        val hd = Holder()
        try {
            ex.setDataSource(path)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?: throw IllegalStateException("영상 트랙 없음")
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val rot = if (fmt.containsKey(MediaFormat.KEY_ROTATION)) fmt.getInteger(MediaFormat.KEY_ROTATION) else 0
            fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            val mime = fmt.getString(MediaFormat.KEY_MIME)!!
            val name = if (soft && android.os.Build.VERSION.SDK_INT >= 29 && max(fmt.getInteger(MediaFormat.KEY_WIDTH), fmt.getInteger(MediaFormat.KEY_HEIGHT)) <= 1920)
                android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { !it.isEncoder && it.isSoftwareOnly && mime in it.supportedTypes }?.name else null
            val c = if (name != null) MediaCodec.createByCodecName(name) else MediaCodec.createDecoderByType(mime)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()
            var coef = coefOf(fmt, fmt.getInteger(MediaFormat.KEY_WIDTH), fmt.getInteger(MediaFormat.KEY_HEIGHT))
            var pq = isPq(fmt)
            val info = MediaCodec.BufferInfo()
            return timesUs.map { t ->
                ex.seekTo(t, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                val sync = ex.sampleTime
                if (sync < 0) return@map null
                c.flush()
                var got: Bitmap? = null
                var inEos = false
                var fed = 0
                var idle = 0
                while (got == null) {
                    if (!inEos) {
                        val ii = c.dequeueInputBuffer(10_000)
                        if (ii >= 0) {
                            val sz = ex.readSampleData(c.getInputBuffer(ii)!!, 0)
                            if (sz < 0 || fed >= 60) { c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEos = true }
                            else { c.queueInputBuffer(ii, 0, sz, ex.sampleTime, 0); ex.advance(); fed++ }
                        }
                    }
                    val oi = c.dequeueOutputBuffer(info, 10_000)
                    if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val of = c.outputFormat
                        coef = coefOf(of, of.getInteger(MediaFormat.KEY_WIDTH), of.getInteger(MediaFormat.KEY_HEIGHT))
                        if (of.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) pq = isPq(of)
                    }
                    if (oi < 0) {
                        if (++idle > 300) throw IllegalStateException("디코더 멈춤")   // 약 3초
                        continue
                    }
                    idle = 0
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    if (info.size > 0 && info.presentationTimeUs >= sync) {   // 키프레임 앞에 나오는 B 프레임은 건너뜀
                        val img = c.getOutputImage(oi) ?: throw IllegalStateException("그림을 못 받음")
                        got = img.use { toBitmap(it, rot, hd, maxSide, coef, pq) }.let { it.copy(Bitmap.Config.ARGB_8888, false) }
                    }
                    c.releaseOutputBuffer(oi, false)
                    if (eos) break
                }
                got?.let { sync to it }
            }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { ex.release() }
            hd.bmp?.recycle()
        }
    }

    /**
     * path 영상의 startUs(R-03 시작 지점)부터 n 프레임(30fps)을 emit 으로 차례로 넘긴다. 영상이 짧으면 마지막 그림을 이어 쓴다.
     * 같은 Bitmap 을 계속 덮어쓰므로 emit 안에서만 쓰거나, 마지막 그림이 필요하면 돌려준 값을 쓴다.
     * 디코더가 이 형식을 못 풀거나 3초 넘게 멈추면 예외 (이미 넘긴 개수만큼은 그대로).
     */
    suspend fun decode(path: String, n: Int, rot: Int, startUs: Long = 0L, rate: Double = 1.0, maxSide: Int = MAX_SIDE, emit: suspend (Bitmap?) -> Unit): Bitmap? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        val hd = Holder()
        try {
            ex.setDataSource(path)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?: throw IllegalStateException("영상 트랙 없음")
            ex.selectTrack(track)
            val base = maxOf(0L, ex.sampleTime) + startUs                         // 내보낼 0번 프레임의 원본 시각
            if (startUs > 0) ex.seekTo(base, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)   // 앞 키프레임부터 풀고 시작 전 프레임은 건너뜀
            val fmt = ex.getTrackFormat(track)
            fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()
            var coef = coefOf(fmt, fmt.getInteger(MediaFormat.KEY_WIDTH), fmt.getInteger(MediaFormat.KEY_HEIGHT))
            var pq = isPq(fmt)
            val pick = Picker(n, rate)
            val info = MediaCodec.BufferInfo()
            var cur: Bitmap? = null
            var inEos = false
            var idle = 0
            while (pick.left > 0) {
                currentCoroutineContext().ensureActive()
                if (!inEos) {
                    val ii = c.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val sz = ex.readSampleData(c.getInputBuffer(ii)!!, 0)
                        if (sz < 0) { c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEos = true }
                        else { c.queueInputBuffer(ii, 0, sz, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val oi = c.dequeueOutputBuffer(info, 10_000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {   // 실제로 풀어 보니 알게 된 색 표준·범위로 다시 고름
                    val of = c.outputFormat
                    coef = coefOf(of, of.getInteger(MediaFormat.KEY_WIDTH), of.getInteger(MediaFormat.KEY_HEIGHT))
                    if (of.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) pq = isPq(of)
                }
                if (oi < 0) {
                    if (++idle > 300) throw IllegalStateException("디코더 멈춤")   // 약 3초
                    continue
                }
                idle = 0
                val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                if (!eos || info.size > 0) {
                    val (k, need) = pick.frame(info.presentationTimeUs - base)
                    repeat(k) { emit(cur) }
                    if (need) {
                        val img = c.getOutputImage(oi) ?: throw IllegalStateException("그림을 못 받음")
                        cur = img.use { toBitmap(it, rot, hd, maxSide, coef, pq) }
                    }
                }
                c.releaseOutputBuffer(oi, false)
                if (eos) break
            }
            if (cur == null) throw IllegalStateException("그림 없음")
            repeat(pick.left) { emit(cur) }   // 영상이 장면보다 짧으면 마지막 그림 유지
            return cur
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { ex.release() }
        }
    }
}
