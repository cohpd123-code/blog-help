package com.blogdoumi.app.media

import android.content.Context
import android.media.MediaMuxer
import android.media.MediaCodec
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.blogdoumi.app.model.Draft
import com.blogdoumi.app.model.PostVoice
import com.blogdoumi.app.model.Rules
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// 릴스 음성 (웹 app.js '릴스 음성', 2026-12-29 사용자 요청): 글마다 고른다. 처음엔 없음.
// 무엇을 읽을지(who·say·of)는 글에(기기 간 공유), 만든 소리는 이 기기의 voice/ 폴더에만.
object Voice {
    val LIST = listOf("" to "없음", "f" to "여성", "m" to "남성", "me" to "내 목소리")

    /** 읽을 자리 하나 (장면 또는 끝 카드). k = 어느 장면 문장인지 표시 (웹과 글자까지 같아야 다른 기기에서도 이어짐) */
    class Spot(val k: String, val sec: Double, val t: String)

    fun spots(d: Draft): List<Spot> = d.blocks.map { Spot("${it.media}|${it.text}", it.sec?.takeIf { s -> s != 0.0 } ?: 2.0, it.text) } +
        if (!Rules.hasCard(d)) emptyList() else Rules.draftStr(d, "cardHead").let { listOf(Spot("card|${it.orEmpty()}", Rules.cardSec(d), it ?: "가기 전에 저장해 두세요")) }

    /** 지금 장면에 맞는 읽을 문장. 초안을 고쳐 달라진 장면은 null (서버가 그 장면만 새로 쓴다) — 웹 sayOf */
    fun say(d: Draft, v: PostVoice?): List<String?> {
        val old = v?.of.orEmpty().mapIndexed { i, k -> k to v?.say?.getOrNull(i) }.toMutableList()
        return spots(d).map { s -> old.indexOfFirst { it.first == s.k }.let { if (it < 0) null else old.removeAt(it).second } }
    }

    /** 이 소리가 지금 글에 맞는지. 녹음은 문장을 고쳐도 그대로, 장면 길이나 사진 순서가 바뀌면 다시 — 웹 voiceKey */
    fun key(who: String, d: Draft, v: PostVoice?): String = "$who ${spots(d).map { it.sec }} ${if (who == "me") d.blocks.map { it.media }.toString() else say(d, v).toString()}"

    /** 이보다 길면 장면 안에 다 못 읽는다 */
    fun max(sec: Double): Double = max(5.0, floor(sec * 7.8)) * 1.35

    /** 말하는 구간(초)과 소리 크기 배수 — 웹 voiceTalk */
    class Talk(val seg: List<DoubleArray>, val gain: Float)

    fun talk(x: ShortArray): Talk {
        val w = Sound.RATE / 20
        val r = (0 until x.size / w).map { i -> var e = 0.0; for (j in i * w until i * w + w) { val v = x[j] / 32768.0; e += v * v }; sqrt(e / w) }
        val cut = max(.004, (r.maxOrNull() ?: 0.0) * .12)
        val on = r.filter { it > cut }
        val seg = mutableListOf<DoubleArray>()
        r.forEachIndexed { i, v ->
            if (v <= cut) return@forEachIndexed
            val t = i / 20.0
            val l = seg.lastOrNull()
            if (l != null && t - l[1] < .8) l[1] = t + .05 else seg += doubleArrayOf(t, t + .05)
        }
        val gain = if (on.isEmpty()) 1.0 else (.18 / sqrt(on.sumOf { it * it } / on.size)).coerceIn(.5, 8.0)
        return Talk(seg, gain.toFloat())
    }

    /** 말하는 동안 음악·현장음을 0.22배로 (0.15초 전에 내려가고 0.1초 뒤부터 0.3초 동안 올라옴) — 웹 voiceDuck */
    fun duck(out: ShortArray, seg: List<DoubleArray>) {
        for ((a, b) in seg) for (i in max(0, ((a - .15) * Sound.RATE).toInt()) until min(out.size, ((b + .4) * Sound.RATE).toInt())) {
            val t = i.toDouble() / Sound.RATE
            val g = when { t < a -> 1 - .78 * (t - a + .15) / .15; t <= b + .1 -> .22; else -> .22 + .78 * (t - b - .1) / .3 }
            out[i] = (out[i] * g).toInt().toShort()
        }
    }

    /** 말+음악이 겹쳐 넘칠 때 뚝 자르지 않고 둥글게 누른다 (0.8 아래는 그대로) */
    internal fun soft(v: Float): Short {
        val a = kotlin.math.abs(v)
        return ((if (a <= .8f) v else kotlin.math.sign(v) * (.8f + .19f * kotlin.math.tanh((a - .8f) / .19f))) * 32767).toInt().toShort()
    }

    /** 음성 파일을 out 에 섞는다. 못 읽으면 false */
    fun into(f: File, out: ShortArray): Boolean {
        val x = Sound.mix(listOf(Sound.Part(f.path, 0, 0, out.size)), out.size) ?: return false
        val t = talk(x)
        duck(out, t.seg)
        for (i in out.indices) out[i] = soft((out[i] + x[i] * t.gain) / 32768f)
        return true
    }

    /** 말소리가 들어 있는가 (녹음이 비었는지 확인) */
    fun heard(f: File, sec: Double): Boolean = runCatching {
        val n = (sec * Sound.RATE).toInt()
        Sound.mix(listOf(Sound.Part(f.path, 0, 0, n)), n)?.let { talk(it).seg.isNotEmpty() } ?: false
    }.getOrDefault(false)

    internal fun save(pcm: ShortArray, out: File) {
        val (fmt, list) = Sound.aac(pcm)
        val mux = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val t = mux.addTrack(fmt)
            mux.start()
            for (s in list) mux.writeSampleData(t, ByteBuffer.wrap(s.data), MediaCodec.BufferInfo().apply { set(0, s.data.size, s.us, s.flags) })
            mux.stop()
        } finally { mux.release() }
    }

    /** 오늘 무료 음성을 다 썼을 때: 폰에 들어 있는 한국어 음성으로 장면마다 읽어 같은 길이의 파일로. 한국어 음성이 없으면 null, 끝까지 못 읽고 잘리면 true */
    suspend fun device(ctx: Context, d: Draft, say: List<String?>, who: String, out: File): Boolean? {
        val ready = CompletableDeferred<Boolean>()
        val tts = withContext(Dispatchers.Main) { TextToSpeech(ctx) { ready.complete(it == TextToSpeech.SUCCESS) } }
        val made = mutableListOf<File>()
        try {
            if (withTimeoutOrNull(10_000) { ready.await() } != true || tts.setLanguage(Locale.KOREA) < 0) return null
            tts.setPitch(if (who == "m") .9f else 1.15f)
            val waits = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { waits[id]?.complete(true) }
                @Deprecated("Deprecated in Java") override fun onError(id: String?) { waits[id]?.complete(false) }
                override fun onError(id: String?, code: Int) { waits[id]?.complete(false) }
            })
            suspend fun read(text: String, id: String, rate: Float): Pair<File, Double>? {
                val f = File(ctx.cacheDir, "tts_$id.wav").also { made += it }
                val w = CompletableDeferred<Boolean>().also { waits[id] = it }
                tts.setSpeechRate(rate)
                if (tts.synthesizeToFile(text, Bundle(), f, id) != TextToSpeech.SUCCESS || withTimeoutOrNull(20_000) { w.await() } != true) return null
                val r = android.media.MediaMetadataRetriever()
                val sec = try { r.setDataSource(f.path); (r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0 } catch (e: Exception) { 0.0 } finally { r.release() }
                return if (sec > 0) f to sec else null
            }
            val spots = spots(d)
            val total = spots.sumOf { it.sec }
            val n = (total * Sound.RATE).toInt()
            val parts = mutableListOf<Sound.Part>()
            var at = 0.0
            var free = 0.0   // 앞 문장이 끝난 때: 길면 다음 문장을 밀어 겹치지 않게
            for ((i, s) in spots.withIndex()) {
                val text = say.getOrNull(i).orEmpty()
                if (text.isNotEmpty()) {
                    val t = max(at + .12, free)
                    val next = (i + 1 until spots.size).firstOrNull { !say.getOrNull(it).isNullOrEmpty() }
                    val room = max(.3, (if (next == null) total else spots.take(next).sumOf { it.sec } + .12) - t - .05)   // 앞 문장이 길어 밀렸으면 남은 시간에 맞춰 더 빨리
                    var got = read(text, "$i", 1.25f) ?: return null
                    if (got.second > room) got = read(text, "${i}b", (1.25 * got.second / room).coerceAtMost(1.8).toFloat()) ?: got
                    free = t + got.second
                    val from = (t * Sound.RATE).toInt()
                    if (from < n) parts += Sound.Part(got.first.path, 0, from, min(n - from, ((got.second + .1) * Sound.RATE).toInt()))
                }
                at += s.sec
            }
            if (!withContext(Dispatchers.Default) { Sound.mix(parts, n)?.let { save(it, out) } != null }) return null
            return free > total + .15
        } finally {
            tts.shutdown()
            made.forEach { it.delete() }
        }
    }
}
