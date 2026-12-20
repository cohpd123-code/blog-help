package com.blogdoumi.app

import com.blogdoumi.app.model.parsePerf
import org.junit.Assert.assertEquals
import org.junit.Test

/** 성과 보기: rules.js perf 결과(아래 글자는 node 로 실제 실행해 얻은 값)를 앱이 그대로 읽는지 */
class PerfParseTest {
    private val js = """{"kind":"all","months":[{"ym":"2026-07","n":0,"blog":0,"reels":0,"views":0,"counted":0,"noViews":0,"picked":0,"reach":0,"saved":0,"shares":0,"apply":0,"coupang":0,"adpost":0,"income":0,"avg":0,"rate":null},{"ym":"2026-08","n":0,"blog":0,"reels":0,"views":0,"counted":0,"noViews":0,"picked":0,"reach":0,"saved":0,"shares":0,"apply":0,"coupang":0,"adpost":0,"income":0,"avg":0,"rate":null},{"ym":"2026-09","n":0,"blog":0,"reels":0,"views":0,"counted":0,"noViews":0,"picked":0,"reach":0,"saved":0,"shares":0,"apply":0,"coupang":0,"adpost":0,"income":0,"avg":0,"rate":null},{"ym":"2026-10","n":0,"blog":0,"reels":0,"views":0,"counted":0,"noViews":0,"picked":0,"reach":0,"saved":0,"shares":0,"apply":0,"coupang":0,"adpost":0,"income":0,"avg":0,"rate":null},{"ym":"2026-11","n":1,"blog":1,"reels":0,"views":500,"counted":1,"noViews":0,"picked":1,"reach":0,"saved":0,"shares":0,"apply":0,"coupang":0,"adpost":0,"income":0,"avg":500,"rate":null},{"ym":"2026-12","n":3,"blog":2,"reels":1,"views":400,"counted":2,"noViews":1,"picked":3,"reach":9,"saved":0,"shares":0,"apply":0,"coupang":1000,"adpost":0,"income":1000,"avg":200,"rate":null}],"areas":[{"area":"맛집","n":4,"views":900,"counted":3,"avg":300}],"posts":[{"id":"d","title":"d","area":"맛집","type":"체험단","kind":"blog","date":"2026-11-04","url":"u","views":500,"reach":null,"saved":null,"shares":null,"rank":1,"x":1.7,"hot":true},{"id":"a","title":"a","area":"맛집","type":"체험단","kind":"blog","date":"2026-12-02","url":"u","views":300,"reach":null,"saved":null,"shares":null,"rank":2,"x":1,"hot":false},{"id":"b","title":"b","area":"맛집","type":"체험단","kind":"reels","date":"2026-12-03","url":"u","views":100,"reach":9,"saved":null,"shares":null,"rank":3,"x":0.3,"hot":false},{"id":"c","title":"c","area":"맛집","type":"체험단","kind":"blog","date":"2026-12-04","url":"u","views":null,"reach":null,"saved":null,"shares":null,"rank":null,"x":null,"hot":false}],"typical":300,"tips":["이번 달 글 3편 발행 (지난달 1편). 월 8편(주 2편) 목표까지 5편 남았어요","가장 잘 된 글: 'd' 500회 (평소의 1.7배)","조회수 상위 3편 중 3편이 '맛집' 분야예요. 잘 되는 주제를 이어 가세요","이번 달 글당 조회수 200회 — 지난달(500회)보다 60% 줄었어요","글당 조회수: 블로그 400회 · 릴스 100회","릴스 1편당 저장 0 · 보내기 0. 저장·보내기가 많을수록 추천에 더 잘 떠요","체험단 신청 수를 적으면 선정률을 계산해 드려요 (선정 4건은 자동으로 셌어요)","6개월 수익 1,000원 · 가장 많이 번 달 12월 1,000원","조회수를 안 적은 글이 1편 있어요. 발행 7일 뒤 적어 두면 분석이 정확해져요"]}"""

    @Test fun parse() {
        val r = parsePerf(js)
        assertEquals("all", r.kind)
        assertEquals(6, r.months.size)
        val m = r.months.last()
        assertEquals(3, m.n); assertEquals(400L, m.views); assertEquals(1000L, m.income); assertEquals(null, m.rate)
        assertEquals(listOf("d", "a", "b", "c"), r.posts.map { it.id })   // 조회수 많은 순, 안 적은 글은 끝
        assertEquals(1, r.posts[0].rank); assertEquals(null, r.posts[3].rank); assertEquals(null, r.posts[3].views)
        assertEquals(300L, r.typical)
        assertEquals(9L, r.posts[2].reach)
    }
}
