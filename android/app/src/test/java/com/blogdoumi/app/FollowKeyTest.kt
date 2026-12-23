package com.blogdoumi.app

import com.blogdoumi.app.model.Rules
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 그날 팔로워 칸 이름 (평가 V04): 웹 rules.js 정답과 같고, 31일이 모두 다르며, 계정 저장 규칙(소문자 1~20자)을 지키는지
class FollowKeyTest {
    @Test fun sameAsWeb() {
        val e = JSONObject(String(javaClass.classLoader!!.getResourceAsStream("golden/expected.json")!!.readBytes(), Charsets.UTF_8))
        val cases: JSONArray = e.getJSONObject("sync").getJSONArray("cases")
        val mine = (0 until cases.length()).map { cases.getJSONObject(it) }.filter { it.getString("fn") == "followKey" }
        assertTrue(mine.isNotEmpty())
        mine.forEach { assertEquals(it.getString("want"), Rules.followKey(it.getJSONArray("args").getInt(0))) }
    }

    @Test fun everyDayHasItsOwnKey() {
        val keys = (1..31).map { Rules.followKey(it) }
        assertEquals(31, keys.toSet().size)
        assertTrue(keys.all { Regex("[a-z]{1,20}").matches(it) } && "followers" !in keys)
    }
}
