package com.realestatenewsfinder.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TalkTextTest {
    @Test
    fun politeSentences() {
        assertEquals("전세는 2억4,000만 (3건)입니다.", TalkText.polite("전세: 2억4,000만 (3건)"))
        assertEquals("월세 1년은 1,080만원입니다.", TalkText.polite("월세 1년: 1,080만원"))
        assertEquals("전환율은 4.7%입니다.", TalkText.polite("전환율: 4.7%"))
        assertEquals("공작 38㎡는 4.7%입니다.", TalkText.polite("공작 38㎡: 4.7%"))
        assertEquals("A-2 + A-5 = 4,840", TalkText.polite("A-2 + A-5 = 4,840"))
        assertEquals("대출 금리 vs 전환율", TalkText.polite("대출 금리 vs 전환율"))
        assertEquals("차이: 집 상태", TalkText.polite("차이: 집 상태"))
        assertEquals("오른 값이 큽니다.", TalkText.polite("오른 값이 큽니다"))
    }

    @Test
    fun buildsCardByCard() {
        val t = TalkText.build("공작부영 38㎡ 전세 vs 월세", listOf("38㎡ 새 계약" to listOf("전세: 2억4,000만", "전환율: 4.7%"), "계약 전에 볼 것" to listOf("등기부 선순위 대출")), "2026.12.12", "자료 출처: 국토교통부", "중개의 신")
        assertTrue(t.startsWith("안녕하세요, 중개의 신입니다.\n오늘은 「공작부영 38㎡ 전세 vs 월세」 내용을 카드뉴스 3장으로 정리해 드립니다. (2026.12.12 기준)"))
        assertTrue(t.contains("📌 2장 · 38㎡ 새 계약\n- 전세는 2억4,000만입니다.\n- 전환율은 4.7%입니다."))
        assertTrue(t.contains("📌 3장 · 계약 전에 볼 것\n아래 내용을 함께 살펴보시면 좋습니다.\n- 등기부 선순위 대출"))
        assertTrue(t.trimEnd().endsWith("감사합니다."))
        assertTrue(!t.contains("해봤어") && !t.contains("확인해."))
    }

    @Test
    fun sourceNames() {
        assertEquals("국토교통부 보도자료", TalkText.sourceName("국토교통부 보도자료 '공동주택 리모델링' (정책브리핑 2026-11-17) — https://x"))
        assertEquals("자료 출처: 국토교통부 실거래가 공개시스템 아파트 매매, 네이버 부동산 매물", TalkText.sourceLine(listOf("국토교통부 실거래가 공개시스템 아파트 매매 (관양동, 2026-12-12 받음)", "네이버 부동산 매물 (2026-12-12 기준)")))
    }

    @Test
    fun objectSources() {
        val a = org.json.JSONArray("""[{"name":"데일리하우징 (12/1)","url":"https://x"},"국토교통부 실거래가 (12/17 받음)"]""")
        val s = Reports.strings(a)
        assertEquals(listOf("데일리하우징 (12/1) https://x", "국토교통부 실거래가 (12/17 받음)"), s)
        assertEquals("자료 출처: 데일리하우징, 국토교통부 실거래가", TalkText.sourceLine(s))
    }

    @Test
    fun linkHtml() {
        val h = ThreadsKit.linkHtml("방 안내\n\n👉 https://open.kakao.com/o/pW1L16Xi.")
        assertEquals("<p>방 안내</p><p><br></p><p>👉 <a href=\"https://open.kakao.com/o/pW1L16Xi\">https://open.kakao.com/o/pW1L16Xi</a>.</p>", h)
    }
}
