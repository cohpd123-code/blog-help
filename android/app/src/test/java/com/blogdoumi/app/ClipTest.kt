package com.blogdoumi.app

import com.blogdoumi.app.media.Clip
import org.junit.Assert.assertEquals
import org.junit.Test

// B-06 영상 클립 30fps: 어떤 원본 프레임을 어느 출력 프레임에 쓰는지 · YUV→ARGB 색과 회전
class ClipTest {
    /** 원본 프레임 시각(µs) 목록으로 출력 n 프레임마다 쓴 원본 번호를 돌려준다 (Clip.decode 와 같은 순서) */
    private fun run(pts: List<Long>, n: Int): Pair<List<Int>, Int> {
        val pick = Clip.Picker(n)
        val out = mutableListOf<Int>()
        var cur = -1
        var converted = 0
        for ((k, p) in pts.withIndex()) {
            if (pick.left == 0) break
            val (emit, need) = pick.frame(p)
            repeat(emit) { out += cur }
            if (need) { cur = k; converted++ }
        }
        repeat(pick.left) { out += cur }   // 영상이 짧으면 마지막 그림 유지
        return out to converted
    }

    @Test fun thirtyFpsUsesEveryFrame() {
        val (out, conv) = run((0 until 10).map { it * 1_000_000L / 30 }, 6)
        assertEquals(listOf(0, 1, 2, 3, 4, 5), out)   // 예전 15fps 는 0,0,2,2,4,4
        assertEquals(6, conv)
    }

    @Test fun twentyFourFpsRepeatsFrames() {
        val (out, _) = run((0 until 10).map { it * 1_000_000L / 24 }, 5)
        assertEquals(listOf(0, 0, 1, 2, 3), out)   // 0, 33.3, 66.7, 100, 133.3ms 에 화면에 있던 원본 프레임
    }

    @Test fun sixtyFpsSkipsUnusedConversions() {
        val (out, conv) = run((0 until 20).map { it * 1_000_000L / 60 }, 4)
        assertEquals(4, out.size)
        assertEquals(0, out[0])
        assertEquals(true, out.zipWithNext().all { (a, b) -> b - a in 1..3 })   // 출력 한 장마다 원본 2장쯤 앞으로
        assertEquals(true, conv < 10)   // 쓰지 않을 프레임은 그림으로 바꾸지 않음
    }

    @Test fun shortClipHoldsLastFrame() {
        val (out, _) = run(listOf(0L, 33_333L), 5)
        assertEquals(listOf(0, 1, 1, 1, 1), out)
    }

    @Test fun yuvColorsAndRotation() {
        // 2×1 회색: 왼쪽 검정(Y16), 오른쪽 거의 흰색(Y235). 색차 128 = 무채색
        val y = byteArrayOf(16, 235.toByte())
        val c = byteArrayOf(128.toByte())
        val out = IntArray(2)
        assertEquals(2 to 1, Clip.yuvToArgb(y, 2, c, c, 1, 1, 0, 0, 2, 1, 2, 1, 0, out))
        assertEquals(0xFF000000.toInt(), out[0])
        assertEquals(0xFFFEFEFE.toInt(), out[1])
        // 시계 방향 90도: 가로 [검정 흰] → 세로 위 검정, 아래 흰
        assertEquals(1 to 2, Clip.yuvToArgb(y, 2, c, c, 1, 1, 0, 0, 2, 1, 2, 1, 90, out))
        assertEquals(0xFF000000.toInt(), out[0])
        assertEquals(0xFFFEFEFE.toInt(), out[1])
        // 270도: 위 흰, 아래 검정
        Clip.yuvToArgb(y, 2, c, c, 1, 1, 0, 0, 2, 1, 2, 1, 270, out)
        assertEquals(0xFFFEFEFE.toInt(), out[0])
        // 빨강 쪽 색차(V 높음)
        val red = IntArray(1)
        Clip.yuvToArgb(byteArrayOf(82), 1, byteArrayOf(90), byteArrayOf(240.toByte()), 1, 1, 0, 0, 1, 1, 1, 1, 0, red)
        assertEquals(true, (red[0] shr 16 and 0xFF) > 200 && (red[0] shr 8 and 0xFF) < 40)
        // 2×2 → 1×1 로 줄이기: 넓이 평균 (예전 '왼쪽 위 점'은 계단·반짝임의 원인, 화질 회의 A) → (16+235×3)/4 = 180 → 회색 190
        val g4 = byteArrayOf(16, 235.toByte(), 235.toByte(), 235.toByte())
        val one = IntArray(1)
        assertEquals(1 to 1, Clip.yuvToArgb(g4, 2, c, c, 1, 1, 0, 0, 2, 2, 1, 1, 0, one))
        assertEquals(0xFFBEBEBE.toInt(), one[0])
        // 3→2 줄이기(쌍선형): 가운데 값이 양 끝 사이 / BT.709 계수: 같은 V 에서 빨강이 601 보다 강하다
        val ramp = IntArray(2)
        Clip.yuvToArgb(byteArrayOf(16, 126, 235.toByte()), 3, c, c, 1, 1, 0, 0, 3, 1, 2, 1, 0, ramp)
        assertEquals(true, (ramp[0] and 0xFF) in 30..120 && (ramp[1] and 0xFF) in 140..230)
        val r709 = IntArray(1)
        Clip.yuvToArgb(byteArrayOf(82), 1, byteArrayOf(128.toByte()), byteArrayOf(200.toByte()), 1, 1, 0, 0, 1, 1, 1, 1, 0, r709, Clip.BT709)
        Clip.yuvToArgb(byteArrayOf(82), 1, byteArrayOf(128.toByte()), byteArrayOf(200.toByte()), 1, 1, 0, 0, 1, 1, 1, 1, 0, red)
        assertEquals(true, (r709[0] shr 16 and 0xFF) > (red[0] shr 16 and 0xFF))
        val two = IntArray(2)
        Clip.yuvToArgb(y, 2, c, c, 1, 1, 0, 0, 2, 1, 2, 1, 180, two)
        assertEquals(0xFFFEFEFE.toInt(), two[0])
    }

    @Test fun fitKeepsRatio() {
        assertEquals(720 to 1280, Clip.fit(1080, 1920))
        assertEquals(1280 to 720, Clip.fit(3840, 2160))
        assertEquals(480 to 640, Clip.fit(480, 640))   // 작은 영상은 그대로
    }
}
