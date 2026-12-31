package com.blogdoumi.app

import com.blogdoumi.app.data.Json
import com.blogdoumi.app.media.Sound
import com.blogdoumi.app.media.Voice
import com.blogdoumi.app.model.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

/** 릴스 음성 계산 (웹 sayOf·voiceKey·voiceTalk·voiceDuck 과 같게) */
class VoiceTest {
    private fun d(vararg t: String) = Draft(kind = "reels", title = "", blocks = t.mapIndexed { i, s -> Block(i + 1, s, 2.0) }, card = listOf(listOf("주차", "무료")))

    @Test fun sayFollowsScenes() {
        val a = d("훅", "국밥", "국밥")
        assertEquals(listOf("1|훅", "2|국밥", "3|국밥", "card|"), Voice.spots(a).map { it.k })
        val v = PostVoice("f", listOf("하나", "둘", null, "끝"), Voice.spots(a).map { it.k })
        assertEquals(listOf("하나", "둘", null, "끝"), Voice.say(a, v))
        val b = a.copy(blocks = listOf(a.blocks[1], a.blocks[0].copy(text = "바뀜")))   // 순서가 바뀌고 한 장면은 새 글
        assertEquals(listOf("둘", null, "끝"), Voice.say(b, v))
        assertNotEquals(Voice.key("f", a, v), Voice.key("f", b, v))
        assertNotEquals(Voice.key("f", a, v), Voice.key("f", a, v.copy(say = listOf("하나", "고침", null, "끝"))))
        assertEquals(Voice.key("me", a, v), Voice.key("me", a, v.copy(say = listOf("하나", "고침", null, "끝"))))   // 녹음은 문장을 고쳐도 그대로
        assertNotEquals(Voice.key("me", a, v), Voice.key("me", b, v))
    }

    @Test fun jsonKeepsNullLines() {
        val v = PostVoice("me", listOf("하나", null, ""), listOf("1|a", "2|b", "card|"))
        val p = Post(id = "a", created = 1, updated = 1, info = emptyMap(), voice = v)
        assertEquals(v, Json.postFromJson(Json.postToJson(p))!!.voice)
        assertNull(Json.postFromJson(Json.postToJson(p.copy(voice = null)))!!.voice)
    }

    @Test fun duckOnlyWhileTalking() {
        val n = Sound.RATE * 5
        val x = ShortArray(n) { i -> val t = i.toDouble() / Sound.RATE; if (t in 1.0..1.5 || t in 2.0..2.5) (3000 * sin(t * 2764)).toInt().toShort() else 0 }
        val t = Voice.talk(x)
        assertEquals("0.8초보다 짧은 쉼은 이어진 말", 1, t.seg.size)
        assertTrue(abs(t.seg[0][0] - 1.0) < .06 && abs(t.seg[0][1] - 2.5) < .1)
        assertTrue("넘치는 소리는 둥글게, 나머지는 그대로", Voice.soft(.5f).toInt() == 16383 && Voice.soft(1.4f) in 31000..32600 && Voice.soft(-1.4f) in -32600..-31000 && Voice.soft(.9f) < Voice.soft(1.1f))
        assertTrue("작은 소리는 키운다", t.gain in 2f..3f)
        val bed = ShortArray(n) { 10000 }
        Voice.duck(bed, t.seg)
        assertEquals(10000, bed[(0.5 * Sound.RATE).toInt()].toInt()); assertEquals(2200, bed[(1.7 * Sound.RATE).toInt()].toInt()); assertEquals(10000, bed[(4 * Sound.RATE)].toInt())
        assertTrue(Voice.talk(ShortArray(n)).seg.isEmpty())
    }
}
