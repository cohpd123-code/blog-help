package com.blogdoumi.app.media

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 릴스 '주인공 따라가기' 계산 (웹 static/rules.js 의 aimCols·aimAt·aimPath 와 같게, golden aim.json 으로 검사. 2026-12-20).
 * 가로 사진·영상을 세로 화면에 담을 때, 줄마다 흔한 색(물·하늘·바닥)을 빼고 튀는 것(사람·물고기)의 가로 위치를 가운데에 둔다.
 * 안드로이드 그림 클래스를 쓰지 않아 단위 시험에서 바로 돈다. 픽셀 읽기는 Reel.aimSee.
 */
object Aim {
    const val DT = 0.2f

    /** px = ARGB (w×h) → 열마다 '튀는 정도' 합 */
    fun cols(px: IntArray, w: Int, h: Int): DoubleArray {
        val cols = DoubleArray(w)
        val r = IntArray(w); val g = IntArray(w); val b = IntArray(w)
        for (y in 0 until h) {
            for (x in 0 until w) { val v = px[y * w + x]; r[x] = (v shr 16) and 255; g[x] = (v shr 8) and 255; b[x] = v and 255 }
            val mr = r.sorted()[w shr 1]; val mg = g.sorted()[w shr 1]; val mb = b.sorted()[w shr 1]
            for (x in 0 until w) cols[x] += max(0, abs(r[x] - mr) + abs(g[x] - mg) + abs(b[x] - mb) - 40).toDouble()
        }
        return cols
    }

    /** AI 가 본 주인공 위치(near) ± 이만큼만 화면이 보정 (웹 AIM_NEAR) */
    const val NEAR = 0.08

    /** 화면 폭(원본의 frac)만한 창 중 가장 튀는 곳의 무게중심 0~1. 고르게 퍼진 풍경이면 null.
     *  near(0~1, 장면의 x): 있으면 그 ±NEAR 안에서만 찾고 결과도 그 안으로, 못 찾으면 near 그대로 (산호·수면 반짝임에 끌려가지 않게) */
    fun at(cols: DoubleArray, frac: Double, near: Double? = null): Double? {
        val n = cols.size
        val win = max(1L, Math.round(frac * n)).toInt()   // Math.round = JS Math.round (반올림 .5 는 위로)
        val total = cols.sum()
        val hint = near != null && near >= 0 && near <= 1
        if (frac >= 0.95) return null
        if (total < n * 4) return if (hint) near else null
        val lo = if (hint) max(0L, Math.round((near!! - NEAR) * n - win / 2.0)).toInt() else 0
        val hi = if (hint) max(lo.toLong(), min((n - win).toLong(), Math.round((near!! + NEAR) * n - win / 2.0))).toInt() else n - win
        var sum = 0.0; var best = -1.0; var at = lo
        for (x in 0 until n) {
            sum += cols[x] - (if (x >= win) cols[x - win] else 0.0)
            val a = x - win + 1
            if (a in lo..hi && sum > best) { best = sum; at = a }
        }
        if (!hint && best / total < min(0.9, frac * 1.4)) return null
        if (hint && best <= 0) return near
        var m = 0.0; var s = 0.0
        for (x in at until at + win) { m += (x + 0.5) * cols[x]; s += cols[x] }
        return if (hint) min(near!! + NEAR, max(near - NEAR, m / s / n)) else m / s / n
    }

    /** 영상: 0.2초마다 잡은 위치를 잇는다 (빈 칸은 가까운 값, 앞뒤 같은 칸 수(최대 r) 평균 두 번) */
    fun path(xs: List<Double?>, r: Int = 3): List<Double>? {
        if (xs.all { it == null }) return null
        var v = xs.indices.map { i ->
            xs[i] ?: run { var d = 1; while (true) { xs.getOrNull(i - d)?.let { return@run it }; xs.getOrNull(i + d)?.let { return@run it }; d++ }; 0.0 }
        }
        // 끝은 끝 값을 이어 붙여 같은 폭으로 평균 (웹 aimPath, 릴스구도점검_V01: 폭을 줄이면 첫·끝 0.2초가 휙 움직임)
        repeat(2) { val u = v; v = u.indices.map { i -> (-r..r).sumOf { d -> u[(i + d).coerceIn(0, u.size - 1)] } / (2 * r + 1) } }
        return v
    }

    /** 영상 장면 시작 후 t초의 위치 (0.2초 칸 사이는 선형으로) */
    fun now(xs: List<Float>, t: Float): Float {
        val f = max(0f, t / DT)
        val j = min(xs.size - 1, f.toInt())
        val a = xs[j]
        return a + ((xs.getOrNull(j + 1) ?: a) - a) * min(1f, f - j)
    }

    /** 명암 펴기 (웹 rules.js toneOf 와 같게, golden tone): px = ARGB → [b, g], 화소마다 (x - b) × g. 이미 또렷하면 null */
    fun tone(px: IntArray, video: Boolean): DoubleArray? {
        val n = px.size
        if (n == 0) return null
        val lo = IntArray(256); val hi = IntArray(256)
        for (v in px) {
            val r = (v shr 16) and 255; val g = (v shr 8) and 255; val b = v and 255
            lo[(r * 77 + g * 150 + b * 29) shr 8]++; hi[max(r, max(g, b))]++
        }
        fun at(h: IntArray, q: Double): Int { var s = 0; for (v in 0..255) { s += h[v]; if (s >= q * n) return v }; return 255 }
        val b = min(at(lo, 0.02), 46) * 0.7
        val w = 255 - (255 - max(at(hi, 0.99), 185)) * 0.7
        val g = min(if (video) 1.25 else 1.35, 255 / (w - b))
        return if (g >= 1.08) doubleArrayOf(b, g) else null
    }
}
