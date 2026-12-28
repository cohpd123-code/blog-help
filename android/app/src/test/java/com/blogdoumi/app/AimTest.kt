package com.blogdoumi.app

import com.blogdoumi.app.media.Aim
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 릴스 주인공 따라가기: 웹 rules.js 의 aimCols·aimAt·aimPath 와 같은 값인지 (golden expected.json 의 aim, tools/make_golden.js) */
class AimTest {
    private val aim = JSONObject(String(javaClass.classLoader!!.getResourceAsStream("golden/expected.json")!!.readBytes(), Charsets.UTF_8)).getJSONObject("aim")

    @Test fun goldenAim() {
        val imgs = aim.getJSONArray("images")
        for (k in 0 until imgs.length()) {
            val im = imgs.getJSONObject(k)
            val w = im.getInt("w"); val h = im.getInt("h"); val rgba = im.getJSONArray("px")
            val px = IntArray(w * h) { i -> (255 shl 24) or (rgba.getInt(i * 4) shl 16) or (rgba.getInt(i * 4 + 1) shl 8) or rgba.getInt(i * 4 + 2) }
            val cols = Aim.cols(px, w, h)
            val want = im.getJSONArray("cols")
            for (x in 0 until w) assertEquals("${im.getString("name")} 열 $x", want.getDouble(x), cols[x], 1e-9)
            val at = im.getJSONArray("at")
            for (j in 0 until at.length()) {
                val a = at.getJSONObject(j)
                val got = Aim.at(cols, a.getDouble("frac"))
                if (a.isNull("want")) assertNull("${im.getString("name")} ${a.getDouble("frac")}", got)
                else assertEquals("${im.getString("name")} ${a.getDouble("frac")}", a.getDouble("want"), got!!, 1e-9)
            }
            val nr = im.getJSONArray("near")   // AI 가 본 위치 ± 0.08 안에서만
            for (j in 0 until nr.length()) {
                val a = nr.getJSONObject(j)
                val got = Aim.at(cols, a.getDouble("frac"), a.getDouble("near"))
                assertEquals("${im.getString("name")} near ${a.getDouble("near")}", a.getDouble("want"), got!!, 1e-9)
            }
        }
        val paths = aim.getJSONArray("paths")
        for (k in 0 until paths.length()) {
            val c = paths.getJSONObject(k)
            val xs = c.getJSONArray("xs").let { a -> List(a.length()) { if (a.isNull(it)) null else a.getDouble(it) } }
            val got = Aim.path(xs)
            if (c.isNull("want")) { assertNull(got); continue }
            val want: JSONArray = c.getJSONArray("want")
            assertEquals(want.length(), got!!.size)
            for (i in got.indices) assertEquals("path $k 칸 $i", want.getDouble(i), got[i], 1e-9)
        }
        assertEquals(0.5f, Aim.now(listOf(0.4f, 0.6f), 0.1f), 1e-6f)   // 0.2초 칸 사이는 선형
    }

    @Test fun toneMatchesWeb() {
        val list = JSONObject(String(javaClass.classLoader!!.getResourceAsStream("golden/expected.json")!!.readBytes(), Charsets.UTF_8)).getJSONArray("tone")
        assertTrue(list.length() > 0)
        for (k in 0 until list.length()) {
            val o = list.getJSONObject(k); val a = o.getJSONArray("px")
            val px = IntArray(a.length() / 4) { (255 shl 24) or (a.getInt(it * 4) shl 16) or (a.getInt(it * 4 + 1) shl 8) or a.getInt(it * 4 + 2) }
            val got = Aim.tone(px, o.getBoolean("video")); val want = o.optJSONArray("want")
            assertEquals(o.getString("name"), want == null, got == null)
            if (want != null) for (i in 0..1) assertEquals(o.getString("name"), want.getDouble(i), got!![i], 1e-9)
        }
    }
}
