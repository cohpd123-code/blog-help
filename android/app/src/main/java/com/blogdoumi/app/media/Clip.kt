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

// 릴스 영상 클립을 30fps 로 뽑는다 (B-06). MediaExtractor + MediaCodec 디코더로 앞에서부터 한 번만 풀고(되감기 없음),
// 그림은 한 장(Bitmap)을 계속 덮어써서 메모리는 클립 길이와 상관없이 그림 한 장 + 원본 한 프레임만 쓴다.
// 장면 길이(n 프레임)만큼만 풀고 멈추므로 긴 영상도 앞 몇 초만 읽는다. 실패하면 예외 → Reel 이 예전 방식(MediaMetadataRetriever)으로 이어 그린다.
object Clip {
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

    /**
     * YUV_420_888 한 장 → ARGB (BT.601). 원본(crop left·top, w×h)을 sw×sh 로 가까운 점 뽑기로 줄이고,
     * rot(0·90·180·270, 시계 방향)만큼 돌려 out 에 쓴다. y 는 픽셀 간격 1(규격), u·v 는 같은 행·픽셀 간격. 반환 = (가로, 세로)
     * 프레임마다 도는 곳이라 픽셀마다 객체를 만들지 않는다.
     */
    fun yuvToArgb(
        y: ByteArray, yRow: Int, u: ByteArray, v: ByteArray, cRow: Int, cPix: Int,
        left: Int, top: Int, w: Int, h: Int, sw: Int, sh: Int, rot: Int, out: IntArray,
    ): Pair<Int, Int> {
        val ow = if (rot == 90 || rot == 270) sh else sw
        val xs = IntArray(sw) { left + it * w / sw }
        for (sy in 0 until sh) {
            val yy0 = top + sy * h / sh
            val yi = yy0 * yRow
            val ci = (yy0 / 2) * cRow
            // 이 줄의 첫 점이 out 에서 놓일 자리와, 다음 점으로 갈 때 더할 값
            val (o0, dx) = when (rot) {
                90 -> (sh - 1 - sy) to ow
                180 -> ((sh - 1 - sy) * ow + sw - 1) to -1
                270 -> ((sw - 1) * ow + sy) to -ow
                else -> (sy * ow) to 1
            }
            var o = o0
            for (sx in 0 until sw) {
                val xx = xs[sx]
                val l = ((y.getOrElse(yi + xx) { 16 }.toInt() and 0xFF) - 16).coerceAtLeast(0) * 1192
                val c = ci + (xx / 2) * cPix
                val cu = (u.getOrElse(c) { -128 }.toInt() and 0xFF) - 128
                val cv = (v.getOrElse(c) { -128 }.toInt() and 0xFF) - 128
                val r = ((l + 1634 * cv) shr 10).coerceIn(0, 255)
                val g = ((l - 833 * cv - 400 * cu) shr 10).coerceIn(0, 255)
                val b = ((l + 2066 * cu) shr 10).coerceIn(0, 255)
                out[o] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                o += dx
            }
        }
        return if (rot == 90 || rot == 270) sh to sw else sw to sh
    }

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

    private fun toBitmap(img: Image, rot: Int, hd: Holder, max: Int): Bitmap {
        val cr = img.cropRect
        val (sw, sh) = fit(cr.width(), cr.height(), max)
        val pl = img.planes
        // 8비트 YUV 만 직접 푼다. 10비트 HDR 등 다른 모양이면 예외 → Reel 이 예전 방식으로 (줄무늬 그림 방지, 릴스구도점검_V01)
        if (img.format != ImageFormat.YUV_420_888 || pl.size < 3 || pl[0].pixelStride != 1) throw IllegalStateException("이 영상 형식은 직접 못 풀어요")
        hd.y = pl[0].copyTo(hd.y); hd.u = pl[1].copyTo(hd.u); hd.v = pl[2].copyTo(hd.v)
        if (hd.px.size != sw * sh) hd.px = IntArray(sw * sh)
        val (ow, oh) = yuvToArgb(
            hd.y, pl[0].rowStride, hd.u, hd.v, pl[1].rowStride, pl[1].pixelStride,
            cr.left, cr.top, cr.width(), cr.height(), sw, sh, rot, hd.px,
        )
        val b = hd.bmp?.takeIf { it.width == ow && it.height == oh } ?: Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888).also { hd.bmp = it }
        b.setPixels(hd.px, 0, ow, 0, 0, ow, oh)
        return b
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
                        cur = img.use { toBitmap(it, rot, hd, maxSide) }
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
