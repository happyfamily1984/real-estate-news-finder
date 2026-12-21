package com.realestatenewsfinder.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class FreshTalkTest {
    private fun f(type: String, price: Long = 0, deposit: Long = 0, rent: Long = 0, prev: Long? = null, high: Long? = null, ct: String = "") =
        MyFresh("gongjak-buyoung", "공작부영", "apt", "2026-12-17", type, "2026-11-07", 60.0, 6, price, deposit, rent, false, ct, "2026-11-02", 12, prev, high)

    @Test
    fun shortText() {
        val t = FreshTalk.text(listOf(f("jeonse", deposit = 35000, ct = "신규"), f("trade", price = 98000, prev = 98000), f("trade", price = 66000, high = 65000)), "2026-12-17")
        assertEquals(
            "[평촌 새 실거래 12/17 · 3건 · 국토부]\n" +
                "• 공작부영 60㎡ 매매 9억8,000만\n" +
                "• 공작부영 60㎡ 매매 6억6,000만 🔺신고가 외 1건",
            t,
        )
        assert(t.lines().size <= 3)
        assertFalse(t.contains("습니다"))
        assertEquals("공작부영 60㎡ 6층 월세 5,000만/월 85만 (11/7)", FreshTalk.line(f("monthly", deposit = 5000, rent = 85)))
    }

    @Test
    fun threadText() {
        val t = FreshTalk.threadText(listOf(f("jeonse", deposit = 31950, prev = 31500, ct = "갱신"), f("trade", price = 66000, high = 65000)), "2026-12-21")
        assertEquals(
            "평촌 새 실거래 2건 (12/21 신고)\n\n" +
                "📍 공작부영 60㎡ 6층\n매매 6억6,000만 🔺신고가 · 11/7 계약\n\n" +
                "📍 공작부영 60㎡ 6층\n전세 갱신 3억1,950만 (▲450만) · 11/7 계약\n\n" +
                "자료: 국토교통부 실거래가",
            t,
        )
        val many = FreshTalk.threadText((1..20).map { f("jeonse", deposit = 30000L + it, prev = 30000) }, "2026-12-21")
        assert(many.length <= 500 && many.contains("외 ") && many.startsWith("평촌 새 실거래 20건"))
    }

    @Test
    fun talkBrief() {
        val t = TalkText.brief("평촌 토허구역 6개월 연장", listOf("지정 기간: 2027년 6월 30일까지 (국토교통부 12월 18일 발표 자료 기준)", "대상: 동안구 아파트", "1년 동안 동안구 37% 상승", "실거주 2년"))
        assertEquals("📌 평촌 토허구역 6개월 연장\n• 지정 기간: 2027년 6월 30일까지\n• 1년 동안 동안구 37% 상승", t)
        val c = TalkText.compress("안녕하세요, 중개의 신입니다.\n오늘은 토허 연장 소식입니다.\n\n📌 2장 · 핵심\n- 기간은 6개월입니다.\n- 대상은 동안구입니다.\n- 상승률은 37%입니다.\n자료 출처: 국토교통부")
        assert(c.lines().size <= 3) { c }
    }

    @Test
    fun threadText() {
        val t = FreshTalk.threadText(listOf(f("jeonse", deposit = 31950, prev = 31500, ct = "갱신"), f("trade", price = 66000, high = 65000)), "2026-12-21")
        assertEquals(
            "평촌 새 실거래 2건 (12/21 신고)\n\n" +
                "📍 공작부영 60㎡ 6층\n매매 6억6,000만 🔺신고가 · 11/7 계약\n\n" +
                "📍 공작부영 60㎡ 6층\n전세 갱신 3억1,950만 (▲450만) · 11/7 계약\n\n" +
                "자료: 국토교통부 실거래가",
            t,
        )
        val many = FreshTalk.threadText((1..20).map { f("jeonse", deposit = 30000L + it, prev = 30000) }, "2026-12-21")
        assert(many.length <= 500 && many.contains("외 ") && many.startsWith("평촌 새 실거래 20건"))
    }

    @Test
    fun quietHours() {
        assert(FreshTalk.quiet(5)); assert(FreshTalk.quiet(7)); assert(FreshTalk.quiet(20)); assert(FreshTalk.quiet(23))
        assert(!FreshTalk.quiet(8)); assert(!FreshTalk.quiet(19))
    }
}
