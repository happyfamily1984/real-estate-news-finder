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
            "[평촌 새 실거래 12/17 · 3건]\n" +
                "• 공작부영 60㎡ 6층 매매 9억8,000만 (11/7)\n  └ 직전과 같음\n" +
                "• 공작부영 60㎡ 6층 매매 6억6,000만 (11/7) 🔺신고가\n  └ 직전 최고 6억5,000만\n" +
                "• 공작부영 60㎡ 6층 전세(신규) 3억5,000만 (11/7)\n" +
                "자료: 국토교통부 실거래가",
            t,
        )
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
    fun quietHours() {
        assert(FreshTalk.quiet(5)); assert(FreshTalk.quiet(7)); assert(FreshTalk.quiet(20)); assert(FreshTalk.quiet(23))
        assert(!FreshTalk.quiet(8)); assert(!FreshTalk.quiet(19))
    }
}
