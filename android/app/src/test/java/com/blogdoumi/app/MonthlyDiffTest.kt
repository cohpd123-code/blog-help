package com.blogdoumi.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

// 달별 숫자 보낼 칸 (평가V03 P0-4): 다른 기기가 고친 칸을 이 기기의 오래된 값·빈 칸으로 덮지 않는지
class MonthlyDiffTest {
    private fun j(s: String) = JSONObject(s)
    private fun norm(o: JSONObject): Map<String, Any?> = o.keys().asSequence().associateWith { k -> (o.opt(k) as? JSONObject)?.let(::norm) ?: o.opt(k) }.toSortedMap()
    private fun same(want: String, got: JSONObject) = assertEquals(norm(j(want)), norm(got))   // 칸 순서는 상관없이

    @Test fun onlyChangedSinceBase() {
        val base = j("""{"2026-12":{"visit":"100","follow":"5"}}""")
        val mine = j("""{"2026-12":{"visit":"100","follow":"7","post":""}}""")
        val server = j("""{"2026-12":{"visit":"300","follow":"5"}}""")   // 다른 기기가 visit 을 300 으로
        same("""{"2026-12":{"follow":"7"}}""", Sync.monthlyDiff(mine, base, server))
    }

    @Test fun clearedFieldIsSent() {
        val diff = Sync.monthlyDiff(j("""{"2026-12":{"visit":""}}"""), j("""{"2026-12":{"visit":"100"}}"""), j("{}"))
        same("""{"2026-12":{"visit":""}}""", diff)
    }

    @Test fun noBaseFillsOnlyEmptyServerFields() {
        val mine = j("""{"2026-11":{"visit":"9"},"2026-12":{"visit":"100","follow":"","post":"3"}}""")
        val server = j("""{"2026-12":{"visit":"300"}}""")
        same("""{"2026-11":{"visit":"9"},"2026-12":{"post":"3"}}""", Sync.monthlyDiff(mine, null, server))
    }
}
