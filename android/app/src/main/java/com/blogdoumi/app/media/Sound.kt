package com.blogdoumi.app.media

import android.content.Context
import android.media.AudioFormat
import android.media.MediaMetadataRetriever
import com.blogdoumi.app.model.Draft
import com.blogdoumi.app.model.Rules
import java.io.File
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder

// 현장음 (R-02, 웹 recordReel 의 AudioContext 와 같은 결과): 영상 장면의 원래 소리를 그 장면 자리에 깔고 나머지는 무음.
// 스피커로는 내지 않고 파일에만 넣는다. 모노 44.1kHz 로 모아(긴 릴스 30초 ≈ 2.6MB) AAC 로 한 번에 인코딩 → Reel 이 먹서 두 번째 트랙으로.
object Sound {
    const val RATE = 44_100

    /** 인코딩된 AAC 한 덩어리 */
    class Sample(val data: ByteArray, val us: Long, val flags: Int)

    /** 한 장면 소리 자리: path 영상의 startUs 부터 len 샘플을, 결과의 at 샘플 자리에 */
    /** speed 0.7 = 마지막 영상 컷처럼 화면을 0.7배로 느리게 할 때 소리도 같이 늘림 (음이 조금 낮아짐, 웹은 음높이 유지) */
    class Part(val path: String, val startUs: Long, val at: Int, val len: Int, val speed: Double = 1.0)

    /** 장면 소리를 깐 모노 PCM(총 n 샘플). 소리 트랙이 하나도 없으면 null (그때는 소리 없는 영상) */
    fun mix(parts: List<Part>, n: Int): ShortArray? {
        val out = ShortArray(n)
        var any = false
        for (p in parts) runCatching { if (decodeInto(p, out)) any = true }   // 한 영상이 못 읽혀도 나머지는 살린다
        return if (any) out else null
    }

    /** 배경 음악 (웹 MUSIC, tools/make_music.py 로 만든 곡 → assets/music/<id>.m4a). id "" = 없음 */
    val MUSIC = listOf("" to "없음", "lofi" to "잔잔한 로파이", "acoustic" to "경쾌한 기타", "beat" to "신나는 비트", "piano" to "따뜻한 피아노",
        "cafe" to "카페 보사노바", "kids" to "귀여운 우쿨렐레", "summer" to "여름 트로피컬", "cinema" to "감성 시네마틱")

    /** 곡을 한 번도 고르지 않았을 때 분야에 맞는 기본곡 (2026-12-20 사용자 결정 '음악 없으면 기본곡': 사진 장면이 무음으로 끊기지 않게). 웹·아이폰 같게 */
    fun defaultFor(area: String): String = when (area) {
        "다이빙", "골프" -> "summer"
        "카페·디저트" -> "cafe"
        "아기랑 맛집", "아이랑 갈 곳", "육아템", "육아 일상" -> "kids"
        "맛집" -> "acoustic"
        "제품", "뷰티" -> "beat"
        else -> "lofi"
    }

    /**
     * 배경 음악을 out 에 더한다 (웹 recordReel 의 bed): 곡을 반복해 out 길이만큼, 처음 0.2초 0→vol, 마지막 1.2초 vol→0.
     * 곡을 못 풀면 false (out 은 그대로)
     */
    fun bed(ctx: Context, id: String, out: ShortArray, vol: Float): Boolean {
        if (id.isEmpty() || MUSIC.none { it.first == id }) return false   // 받은 글의 music 이 이상한 값이면 (파일 이름에 쓰므로 정해진 곡만)
        val one = asset(ctx, "music/$id.m4a") ?: return false
        val len = one.size
        val n = out.size
        val up = 0.2f * RATE
        val down = 1.2f * RATE
        for (i in 0 until n) {
            val g = vol * minOf(1f, i / up, (n - i) / down)
            out[i] = (out[i] + one[i % len] * g).toInt().coerceIn(-32768, 32767).toShort()
        }
        return true
    }

    /** 효과음 (웹 reelFx, tools/make_sfx.py 로 만든 소리 → assets/sfx): 장면이 바뀌는 순간에 절반 크기로. lens = 장면마다 샘플 수. 소리가 없어도 영상은 만든다 */
    fun fx(ctx: Context, d: Draft, lens: List<Int>, out: ShortArray) {
        val got = HashMap<String, ShortArray?>()
        var at = 0
        for (i in 0..d.blocks.size) {
            if (i > 0) at += lens[i - 1]
            val name = if (i == d.blocks.size && !Rules.hasCard(d)) "" else Rules.fxOf(d, i)
            val one = (if (name.isEmpty()) null else got.getOrPut(name) { runCatching { asset(ctx, "sfx/$name.m4a") }.getOrNull() }) ?: continue
            for (k in 0 until minOf(one.size, out.size - at)) out[at + k] = (out[at + k] + one[k] * 0.5f).toInt().coerceIn(-32768, 32767).toShort()
        }
    }

    /** 앱에 든 소리 파일(assets) → 모노 PCM. 못 풀면 null */
    private fun asset(ctx: Context, path: String): ShortArray? {
        val f = File(ctx.cacheDir, path.replace('/', '_'))   // MediaExtractor 가 경로로 읽으므로 꺼내 둔다 (앱이 곡을 바꿔도 맞게 매번)
        ctx.assets.open(path).use { i -> f.outputStream().use { i.copyTo(it) } }
        val r = MediaMetadataRetriever()
        val ms = try { r.setDataSource(f.path); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L } finally { r.release() }
        val one = ShortArray((ms * RATE / 1000).toInt())
        return if (one.isNotEmpty() && decodeInto(Part(f.path, 0, 0, one.size), one)) one else null
    }

    /** 장면 하나를 풀어 out 에 깐다 (채널 평균 → 모노, 선형 보간으로 44.1kHz). 소리 트랙이 없으면 false */
    private fun decodeInto(p: Part, out: ShortArray): Boolean {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(p.path)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return false
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val base = maxOf(0L, ex.sampleTime) + p.startUs
            if (p.startUs > 0) ex.seekTo(base, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var float = false
            val info = MediaCodec.BufferInfo()
            var inEos = false
            var idle = 0
            var wrote = false
            while (true) {
                if (!inEos) {
                    val ii = c.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val sz = ex.readSampleData(c.getInputBuffer(ii)!!, 0)
                        // 장면 길이만큼 지났으면 더 넣지 않는다
                        if (sz < 0 || ex.sampleTime - base > p.len * 1_000_000L / RATE + 200_000) { c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEos = true }
                        else { c.queueInputBuffer(ii, 0, sz, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val oi = c.dequeueOutputBuffer(info, 10_000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = c.outputFormat
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    continue
                }
                if (oi < 0) { if (++idle > 300) break; continue }   // 약 3초 멈추면 거기까지
                idle = 0
                val buf = c.getOutputBuffer(oi)
                if (buf != null && info.size > 0) {
                    buf.position(info.offset); buf.limit(info.offset + info.size)
                    put(buf.order(ByteOrder.nativeOrder()), info.presentationTimeUs - base, rate, maxOf(1, ch), float, p, out)
                    wrote = true
                }
                c.releaseOutputBuffer(oi, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            return wrote
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { ex.release() }
        }
    }

    /** PCM 한 덩어리(시각 us, 시작 지점 기준)를 out 의 장면 자리에 */
    private fun put(b: ByteBuffer, us: Long, rate: Int, ch: Int, float: Boolean, p: Part, out: ShortArray) {
        val frames = b.remaining() / ((if (float) 4 else 2) * ch)
        val mono = FloatArray(frames)
        for (k in 0 until frames) {
            var s = 0f
            for (cc in 0 until ch) s += if (float) b.getFloat() * 32767f else b.getShort().toFloat()
            mono[k] = s / ch
        }
        // 출력 샘플 o 의 원본 위치 = (o×speed/RATE − us) × rate
        val o0 = maxOf(0L, Math.floorDiv((us / p.speed).toLong() * RATE, 1_000_000L))
        val o1 = minOf(p.len.toLong(), Math.floorDiv(((us + frames * 1_000_000L / rate) / p.speed).toLong() * RATE, 1_000_000L))
        for (o in o0 until o1) {
            val x = (o.toDouble() * p.speed / RATE - us / 1e6) * rate
            val i = x.toInt().coerceIn(0, frames - 1)
            val f = (x - i).toFloat().coerceIn(0f, 1f)
            val v = mono[i] + (mono[minOf(i + 1, frames - 1)] - mono[i]) * f
            val at = p.at + o.toInt()
            if (at in out.indices) out[at] = (out[at] + v).toInt().coerceIn(-32768, 32767).toShort()
        }
    }

    /** 모노 PCM → AAC-LC (96kbps). 돌려줌 = (먹서에 넣을 형식, 덩어리들) */
    fun aac(pcm: ShortArray): Pair<MediaFormat, List<Sample>> {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 96_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            c.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            c.start()
            val out = mutableListOf<Sample>()
            var outFmt: MediaFormat? = null
            val info = MediaCodec.BufferInfo()
            var pos = 0
            var inEos = false
            var idle = 0
            while (true) {
                if (!inEos) {
                    val ii = c.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val ib = c.getInputBuffer(ii)!!.order(ByteOrder.nativeOrder())
                        val k = minOf(pcm.size - pos, ib.capacity() / 2, 2048)
                        val us = pos * 1_000_000L / RATE
                        if (k <= 0) { c.queueInputBuffer(ii, 0, 0, us, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEos = true }
                        else { ib.asShortBuffer().put(pcm, pos, k); c.queueInputBuffer(ii, 0, k * 2, us, 0); pos += k }
                    }
                }
                val oi = c.dequeueOutputBuffer(info, 10_000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { outFmt = c.outputFormat; continue }
                if (oi < 0) { if (++idle > 500) throw IllegalStateException("AAC 인코더 멈춤"); continue }
                idle = 0
                val buf = c.getOutputBuffer(oi)
                val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                if (buf != null && info.size > 0 && !config) {
                    buf.position(info.offset); buf.limit(info.offset + info.size)
                    out += Sample(ByteArray(info.size).also { buf.get(it) }, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME)
                }
                c.releaseOutputBuffer(oi, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            return (outFmt ?: throw IllegalStateException("AAC 형식 없음")) to out
        } finally {
            runCatching { c.stop() }
            runCatching { c.release() }
        }
    }
}
