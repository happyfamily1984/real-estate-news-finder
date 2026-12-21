package com.realestatenewsfinder.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsTest {
    private val sido = listOf("서울", "부산", "대구", "인천", "세종", "제주")
    private val json = """{"version":1,"updatedAt":1794700000000,"checkedAt":1794700000000,"sido":["서울","부산","대구","인천","세종","제주"],
      "series":[{"id":"kb-sale-wk","title":"아파트 매매가격 주간 변동률","short":"매매가","unit":"%","digits":2,"cycle":"주간","kind":"change","desc":"설명","source":"KB부동산",
        "date":"2026-11-09","dates":["2026-11-02","2026-11-09"],
        "regions":[{"name":"전국","values":[0.09,0.07]},{"name":"서울","values":[0.12,0.1]},{"name":"수도권","values":[0.1,0.08]},
                   {"name":"부산","values":[0.01,-0.02]},{"name":"대구","values":[-0.03,-0.05]},{"name":"인천","values":[0.02,0.03]},{"name":"세종","values":[0.2,0.25]},{"name":"제주","values":[0.0,0.0]}]},
       {"id":"kb-buyer-wk","title":"매수우위지수","short":"매수우위","unit":"","digits":1,"cycle":"주간","kind":"level","base":100,"desc":"100보다 크면 사려는 사람이 많음","source":"KB부동산",
        "date":"2026-11-09","dates":["2026-11-02","2026-11-09"],"regions":[{"name":"전국","values":[41.1,39.5]},{"name":"서울","values":[60.2,54.9]}]},
       {"id":"kb-pir","title":"PIR (소득 대비 집값)","short":"PIR","unit":"배","digits":1,"cycle":"분기","kind":"level","desc":"설명","source":"KB부동산",
        "date":"2026-06","dates":["2026-05","2026-06"],"regions":[{"name":"서울","values":[10.4,null]}]}]}"""

    @Test
    fun parsesAndFormats() {
        val st = Stats.parse(json)
        assertEquals(3, st.series.size)
        val s = st.series[0]
        assertEquals("11/9", s.dateLabel)
        assertEquals("+0.07%", s.fmt(s.region("전국")!!.latest))
        assertEquals("-0.05%", s.fmt(-0.05))
        assertEquals("0.00%", s.fmt(-0.001))
        assertEquals(0.09, s.region("전국")!!.prev!!, 1e-9)
        assertEquals("2026년 6월", st.series[2].dateLabel)
        assertEquals(null, st.series[2].region("서울")!!.latest)
        assertEquals("https://raw.githubusercontent.com/o/r/data/stats.json", StatsRepository.urlOf("https://raw.githubusercontent.com/o/r/data/posts.json"))
    }

    @Test
    fun changeRateThreadIsWeeklyDigest() {
        val s = Stats.parse(json).series[0]
        val t = StatText.thread(s, sido, casual = true)
        assertEquals(
            listOf(
                "📈 11/9 주간 아파트 매매가격 흐름 요약 (KB부동산)",
                "상승률 TOP\n• 세종: +0.25%\n• 서울: +0.10%\n• 인천: +0.03%",
                "흐름 포인트\n• 전국 +0.07%, 2주 넘게 연속 상승\n• 상승폭은 지난주(+0.09%)보다 줄어듦\n• 서울 +0.10%, 전국보다 0.03%p 높음\n• 6개 시도 중 오른 곳 3곳, 내린 곳 2곳",
                "한 줄 정리\n✔ 전국 오름세가 약해지는 중, 지역별로는 오르는 곳과 내리는 곳이 갈리는 모습",
                "다음 주에도 정리해서 올릴게. 팔로우해두면 놓치지 않아.",
            ),
            t.split("\n\n"),
        )
        assertTrue(StatText.thread(s, sido, casual = false).endsWith("팔로우해두면 놓치지 않아요."))
    }

    @Test
    fun levelThreadExplainsIndex() {
        val s = Stats.parse(json).series[1]
        val t = StatText.thread(s, sido, casual = true).split("\n\n")
        assertEquals("매수우위지수, 전국 39.5 (KB부동산 11/9 기준)", t[0])
        assertEquals("기준선 100보다 60.5 낮음 → 기준선을 크게 밑도는 상태\n(100보다 크면 사려는 사람이 많음)", t[1])
        assertEquals("전국은 지난주(41.1)보다 1.6 내렸음", t[2])
        assertEquals("서울 54.9\n서울이 전국보다 15.4 높음", t[3])
    }

    @Test
    fun insightAndPir() {
        assertEquals(3, Insight.signStreak(listOf(-0.1, 0.1, 0.2, 0.05)))
        assertEquals(-2, Insight.signStreak(listOf(0.1, -0.1, -0.2)))
        assertEquals(0, Insight.signStreak(listOf(0.1, 0.0)))
        assertEquals(-2, Insight.moveStreak(listOf(100.0, 101.0, 100.5, 100.1)))
        assertEquals(1, Insight.extreme(listOf(1.0, 2.0, 1.5, 3.0)))
        assertEquals(0, Insight.extreme(listOf(1.0, 3.0, 1.5, 3.0)))
        assertEquals(1.5, Insight.prevAvg(listOf(1.0, 2.0, 9.0), 2)!!, 1e-9)
        val pir = StatSeries("kb-pir", "PIR (소득 대비 집값)", "PIR", "배", 1, "분기", "level", null, "중간 소득 가구가 연소득을 한 푼도 안 쓰고 모아야 중간 가격 집을 살 수 있는 햇수", "KB부동산", "KB부동산", "2026-06",
            listOf("2026-03", "2026-04", "2026-05", "2026-06"), listOf(StatRegion("전국", listOf(4.3, 4.3, 4.3, 4.4)), StatRegion("서울", listOf(10.1, 10.3, 10.4, 10.4))))
        val t = StatText.thread(pir, sido, casual = true).split("\n\n")
        assertEquals("PIR (소득 대비 집값), 전국 4.4배 · 서울 10.4배 (KB부동산 2026년 6월 기준)", t[0])
        assertEquals("소득의 절반을 저축한다고 치면 전국 약 9년, 서울 약 21년\n서울은 전국의 2.4배 수준", t[2])
        assertEquals("전국은 3개월 전(4.3배)보다 0.1배 올랐음\n서울은 3개월 전(10.1배)보다 0.3배 올랐음", t[3])
        assertEquals("정리: 소득이 느는 속도보다 집값이 더 빨리 올라 내 집 마련 부담이 커지는 흐름", t[4])
    }

    @Test
    fun regionsWithParents() {
        val j = """{"version":2,"updatedAt":1,"sido":["서울","경기"],
          "parents":{"서울 강남구":["서울 동남권","서울 강남","서울"],"서울 서초구":["서울 동남권","서울 강남","서울"],"서울 동남권":["서울 강남","서울"],"서울 강남":["서울"],"경기 성남시":["경기 경부1권","경기"],"경기 성남시 분당구":["경기 성남시","경기 경부1권","경기"]},
          "series":[{"id":"reb-sale-wk","title":"아파트 매매가격 주간 변동률","short":"매매가","unit":"%","digits":2,"cycle":"주간","kind":"change","desc":"","source":"한국부동산원",
            "date":"2026-11-09","dates":["2026-10-19","2026-10-26","2026-11-02","2026-11-09"],
            "regions":[{"name":"전국","values":[0.05,0.06,0.07,0.07]},{"name":"서울","values":[0.1,0.1,0.1,0.1]},{"name":"서울 강남구","values":[0.2,0.2,0.3,0.25]},{"name":"서울 서초구","values":[0.1,0.1,0.1,0.15]},{"name":"서울 동남권","values":[0.1,0.1,0.2,0.2]}]},
           {"id":"reb-buy-supply-wk","title":"매매수급지수","short":"매매수급","unit":"","digits":1,"cycle":"주간","kind":"level","base":100,"desc":"","source":"한국부동산원",
            "date":"2026-11-09","dates":["2026-11-02","2026-11-09"],"regions":[{"name":"전국","values":[99.6,99.5]},{"name":"서울","values":[109.4,109.2]},{"name":"서울 동남권","values":[111.0,112.5]}]}]}"""
        val st = Stats.parse(j)
        assertEquals(listOf("서울 강남구", "서울 서초구", "서울 강남", "서울 동남권"), st.childrenOf("서울"))
        assertEquals("서울", st.sidoOf("서울 강남구"))
        assertEquals("강남구", st.shortName("서울 강남구"))
        assertEquals(listOf("서울 강남구", "서울 서초구"), st.siblings("서울 강남구"))
        assertEquals(listOf("경기 성남시"), st.siblings("경기 성남시 분당구")) // 구가 딸린 시의 구는 순위에서 뺌
        // 강남구 단위 자료가 없는 지표는 가장 가까운 상위 지역(동남권) 값
        assertEquals(listOf("reb-sale-wk" to "서울 강남구", "reb-buy-supply-wk" to "서울 동남권"), st.seriesFor("서울 강남구").map { it.first.id to it.second })
        assertEquals(0.9527, RegionText.cumulative(listOf(0.2, 0.2, 0.3, 0.25), 4)!!, 1e-3)
        val t = RegionText.thread(st, "서울 강남구", st.series, casual = true)
        assertTrue(t, t.startsWith("📈 서울 강남구 집값 흐름 요약 (11/9 기준)"))
        assertTrue(t, t.contains("한국부동산원 매매가 +0.25% · 4주 넘게 연속 상승 (서울 +0.10%, 전국 +0.07%)\n서울 평균보다 0.15%p 높음"))
        assertTrue(t, t.contains("누적 최근 4주 +0.95%"))
        assertTrue(t, t.contains("한국부동산원 매매수급 (서울 동남권 기준) 112.5 (서울 109.2, 전국 99.5)\n서울 평균보다 3.3 높음"))
        assertTrue(t, t.contains("직전보다 1.5 올랐음"))
        // 예전 형식(parents 없음)도 그대로 읽힘
        assertTrue(Stats.parse(json).parents.isEmpty())
    }

    // ----- (실험실) 타이밍 신호 -----
    @Test
    fun timingSignals() {
        val (text, used) = StatText.signals(Stats.parse(json), casual = true, year = 2026)
        assertEquals(listOf("kb-sale-wk", "kb-buyer-wk"), used.map { it.id })
        assertTrue(text.startsWith("2026년 내 집 마련 타이밍.\n가격은 오르는데 사려는 사람은 많지 않아."))
        assertTrue(text.contains("지금 봐야 할 신호 2가지\n1. 매매가: 전국 +0.07%") && text.contains("(서울 +0.10%)"))
        assertTrue(text.contains("2. 매수 심리: 매수우위지수 39.5") && text.contains("100 아래라 팔려는 사람이 더 많음"))
        assertTrue(text.endsWith("너는 지금 사야 한다고 봐, 기다려야 한다고 봐?"))
        assertTrue(StatText.signals(Stats.parse("""{"version":1,"sido":[],"series":[]}"""), true, 2026).second.isEmpty())
    }

    // ----- 보고서함 -----
    private val reportJson = """{"version":1,"reports":[
      {"id":"a","title":"옛 보고서","date":"2026-11-01","thread":"옛 글"},
      {"id":"b","title":"수도권 전세 흐름 정리","date":"2026-11-21","summary":"한 줄","thread":"스레드 글","talk":"오픈톡 글",
       "blog":{"title":"수도권 전세 흐름","body":"본문입니다.","tags":["전세","수도권 아파트"]},
       "cards":[{"title":"핵심","points":["전세: 상승","매매: 보합"]},{"title":"빈 카드","points":[]}],"sources":["한국부동산원 — https://example.com"]},
      {"title":""}]}"""

    @Test
    fun reports() {
        val list = Reports.parse(reportJson)
        assertEquals(listOf("b", "a"), list.map { it.id }) // 최근 것이 먼저, 제목 없는 것은 뺌
        val r = list[0]
        assertEquals("스레드 글", r.textFor(Platform.THREADS)); assertEquals("오픈톡 글", r.textFor(Platform.OPENTALK)); assertTrue(list[1].textFor(Platform.OPENTALK).let { Regex("^(🔥|🚨|⚡|😱|⚠️|👀) 옛 보고서").containsMatchIn(it) && it.lines().size <= 3 })
        assertEquals(1, r.cards.size)
        assertEquals("본문입니다.\n\n참고 자료\n- 한국부동산원 — https://example.com\n\n#전세 #수도권아파트", r.blogFull())
        assertEquals("옛 보고서", list[1].blogTitle); assertEquals("옛 글", list[1].blogFull())
        assertTrue(Reports.parse("""{"version":1,"reports":[]}""").isEmpty())
        assertEquals("https://raw.githubusercontent.com/o/r/HEAD/reports/reports.json", Reports.urlOf("https://raw.githubusercontent.com/o/r/data/posts.json"))
        assertEquals("https://x.test/a/reports.json", Reports.urlOf("https://x.test/a/posts.json"))
    }

    @Test
    fun reportAlert() {
        fun r(id: String) = Report(id, "t$id", "2026-12-13", "", "", "", "", "", emptyList(), emptyList(), emptyList())
        val list = listOf(r("a"), r("b"), r("c"))
        assertTrue(ReportWorker.fresh(list, null).isEmpty()) // 처음 설치: 있는 것은 알리지 않음
        assertEquals(listOf("c"), ReportWorker.fresh(list, setOf("a", "b")).map { it.id })
        assertTrue(ReportWorker.fresh(list, setOf("a", "b", "c")).isEmpty())
    }
}
