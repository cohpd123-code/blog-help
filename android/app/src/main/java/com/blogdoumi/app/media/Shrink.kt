package com.blogdoumi.app.media

import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

// 영상 720p 사본 (영상공유설계안_V01): 다른 기기(웹·아이폰)에서도 릴스를 만들 수 있게 내 계정에 올릴 작은 mp4.
// 긴 변 1280 이하(늘리지 않음)·30fps·H.264 약 2.5Mbps·현장음 AAC 96k, from 초부터 최대 60초. 위치 등 메타데이터는 넣지 않는다(먹서에 setLocation 안 함).
// 그림은 Clip.decode(30fps, 회전 처리)로 받아 인코더 입력 Surface 에 그리고, 소리는 Sound 로 (Reel.encode 와 같은 방식).
object Shrink {
    const val MAX_SEC = 60.0
    const val MAX_BYTES = 25L * 1024 * 1024   // 보관함 파일 하나 한도 (supabase_setup_v6.sql, 서버 SHRINK_MAX)
    private const val MIME = "video/avc"
    private const val FPS = Clip.FPS

    /** 영상 길이 초 (못 읽으면 0) */
    fun duration(path: String): Double {
        val r = MediaMetadataRetriever()
        return try { r.setDataSource(path); (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0 }
        catch (e: Exception) { 0.0 } finally { r.release() }
    }

    /** path 영상을 from 초부터 줄여 out 에. 실패하면 예외 (out 은 지움) */
    suspend fun make(path: String, from: Double, out: File) = withContext(Dispatchers.Default) {
        val r = MediaMetadataRetriever()
        val (dur, rot, size) = try {
            r.setDataSource(path)
            fun num(k: Int) = r.extractMetadata(k)?.toIntOrNull() ?: 0
            Triple((r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0,
                num(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION), num(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH) to num(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT))
        } finally { r.release() }
        val sec = minOf(MAX_SEC, dur - from)
        if (sec <= 0.1 || size.first <= 0 || size.second <= 0) throw IllegalStateException("영상을 읽지 못함")
        val n = (sec * FPS).roundToInt()
        val sound = runCatching {
            Sound.mix(listOf(Sound.Part(path, (from * 1_000_000).toLong(), 0, (n.toLong() * Sound.RATE / FPS).toInt())), (n.toLong() * Sound.RATE / FPS).toInt())?.let { Sound.aac(it) }
        }.getOrNull()
        // 빨리 그리면 HWUI 가 프레임을 버린다 (Reel 과 같음) → 많이 버렸으면 천천히 한 번 더.
        // 그래도 안 되면(실기 S23+ 2026-12-20: 같은 영상이 한 번 실패 후 다시 안 올라감) 960·1.5Mbps 로 한 번 더. 실패 이유는 모아서 던진다 (Sync 가 기록 창에 남김)
        val why = mutableListOf<String>()
        for ((side, rate, safe) in listOf(Triple(1280, 2_500_000, false), Triple(1280, 2_500_000, true), Triple(960, 1_500_000, true))) {
            val (fw, fh) = Clip.fit(size.first, size.second, side)
            val (w, h) = (if (rot % 180 != 0) fh to fw else fw to fh).let { (a, b) -> maxOf(2, a and 1.inv()) to maxOf(2, b and 1.inv()) }   // 인코더는 짝수 크기
            out.delete()
            try {
                val got = encode(path, from, rot, w, h, n, sound, out, safe, side, rate)
                when {
                    abs(got - n) > 6 -> why += "${side}: 프레임 $got/$n"
                    out.length() > MAX_BYTES -> why += "${side}: ${out.length() / 1_048_576}MB"
                    else -> return@withContext
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                out.delete(); throw e
            } catch (e: Exception) {
                why += "${side}${if (safe) "s" else ""}: ${e.javaClass.simpleName} ${e.message ?: ""}"
            }
        }
        out.delete()
        throw IllegalStateException("영상 줄이기 실패 (${size.first}×${size.second} 회전$rot ${"%.1f".format(dur)}초) — ${why.joinToString(" / ")}")
    }

    /** 돌려줌 = 먹서에 쓴 프레임 수 */
    private suspend fun encode(path: String, from: Double, rot: Int, w: Int, h: Int, n: Int, sound: Pair<MediaFormat, List<Sound.Sample>>?, out: File, safe: Boolean, side: Int, rate: Int): Int {
        val enc = MediaCodec.createEncoderByType(MIME)
        val fmt = MediaFormat.createVideoFormat(MIME, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, rate)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        }
        val surface = try { enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); enc.createInputSurface().also { enc.start() } }
            catch (e: Exception) { enc.release(); throw e }
        val mux = try { MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4) } catch (e: Exception) { surface.release(); enc.release(); throw e }
        var started = false
        var track = -1
        var done = 0
        var lag = 0
        val info = MediaCodec.BufferInfo()
        // 인코더 출력을 먹서로 (Reel.encode drain 과 같음: 출력 번호로 시각을 다시 매겨 정확히 30fps)
        fun drain(eos: Boolean, until: Int) {
            var idle = 0
            while (eos || done < until) {
                val idx = enc.dequeueOutputBuffer(info, 10_000L)
                when {
                    idx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (++idle > (if (eos) 1000 else 100)) { if (eos) throw IllegalStateException("인코더 멈춤") else { if (done > 0 && lag < 3) lag++; return } }
                    idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = mux.addTrack(enc.outputFormat)
                        val at = sound?.let { mux.addTrack(it.first) }
                        mux.start()
                        started = true
                        if (at != null) {
                            val ai = MediaCodec.BufferInfo()
                            for (s in sound.second) { ai.set(0, s.data.size, s.us, s.flags); mux.writeSampleData(at, java.nio.ByteBuffer.wrap(s.data), ai) }
                        }
                    }
                    idx >= 0 -> {
                        idle = 0
                        val buf = enc.getOutputBuffer(idx)
                        if (buf != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            if (!started) throw IllegalStateException("먹서 시작 전 출력")
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            info.presentationTimeUs = done.toLong() * 1_000_000L / FPS
                            mux.writeSampleData(track, buf, info)
                            done++
                        }
                        val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        enc.releaseOutputBuffer(idx, false)
                        if (end) return
                    }
                }
            }
        }
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val dst = RectF(0f, 0f, w.toFloat(), h.toFloat())
        var f = 0
        var posted = 0L
        try {
            Clip.decode(path, n, rot, (from * 1_000_000).toLong(), 1.0, side) { b ->
                currentCoroutineContext().ensureActive()
                val c = surface.lockHardwareCanvas()
                try { if (b != null && !b.isRecycled) c.drawBitmap(b, null, dst, paint) }
                finally {
                    val gap = (if (safe) 20_000_000L else 4_000_000L) - (System.nanoTime() - posted)
                    if (gap > 0) Thread.sleep(gap / 1_000_000, (gap % 1_000_000).toInt())
                    surface.unlockCanvasAndPost(c)
                    posted = System.nanoTime()
                }
                drain(false, f - lag)
                f++
            }
            enc.signalEndOfInputStream()
            drain(true, 0)
            return done
        } finally {
            runCatching { enc.stop() }
            runCatching { enc.release() }
            runCatching { surface.release() }
            if (started) runCatching { mux.stop() }
            runCatching { mux.release() }
        }
    }
}
