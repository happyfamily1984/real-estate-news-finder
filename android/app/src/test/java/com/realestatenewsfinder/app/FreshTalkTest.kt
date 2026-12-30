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
            "📍 평촌 새 실거래 3건 (12/17 신고)\n" +
                "• 공작부영 60㎡ 6층 매매 9억8,000만 (직전과 같음)\n" +
                "• 공작부영 60㎡ 6층 매매 6억6,000만 (신고가, 직전 최고 6억5,000만)\n" +
                "• 공작부영 60㎡ 6층 전세 3억5,000만",
            t,
        )
        assertEquals("공작부영 60㎡ 6층 월세 5,000만/월 85만 (11/7)", FreshTalk.line(f("monthly", deposit = 5000, rent = 85)))
    }

    @Test
    fun threadText() {
        val t = FreshTalk.threadText(listOf(f("jeonse", deposit = 31950, prev = 31500, ct = "갱신"), f("trade", price = 66000, high = 65000)), "2026-12-21")
        assertEquals(
            "🔥[속보] 공작부영 60㎡ 신고가 터졌다! 6억6,000만\n직전 최고 6억5,000만보다 1,000만 더 주고 샀어. 평촌 다시 불붙는 거야?\n\n" +
                "📍 공작부영 60㎡ 6층\n매매 6억6,000만 🔺신고가 · 11/7 계약\n\n" +
                "📍 공작부영 60㎡ 6층\n전세 갱신 3억1,950만 (▲450만) · 11/7 계약\n\n" +
                "평촌 사는 사람, 체감 어때? 👇\n자료: 국토부 실거래가 (12/21 신고 2건)",
            t,
        )
        val many = FreshTalk.threadText((1..20).map { f("jeonse", deposit = 30000L + it, prev = 30000) }, "2026-12-21")
        assert(many.length <= 500 && many.contains("외 ") && many.startsWith("🚨 공작부영 60㎡ 전세, 20만 뛰었다!") && many.contains("외 "))
    }

    @Test
    fun talkBrief() {
        val t = TalkText.brief("평촌 토허구역 6개월 연장", listOf("지정 기간: 2027년 6월 30일까지 (국토교통부 12월 18일 발표 자료 기준)", "대상: 동안구 아파트", "1년 동안 동안구 37% 상승", "실거주 2년"))
        assertEquals("🚨 평촌 토허구역 6개월 연장!\n• 지정 기간: 2027년 6월 30일까지\n• 1년 동안 동안구 37% 상승", t)
        val c = TalkText.compress("안녕하세요, 중개의 신입니다.\n오늘은 토허 연장 소식입니다.\n\n📌 2장 · 핵심\n- 기간은 6개월입니다.\n- 대상은 동안구입니다.\n- 상승률은 37%입니다.\n자료 출처: 국토교통부")
        assert(c.lines().size <= 3) { c }
        assertEquals("🔥 신고가 떴다!", TalkText.hookLine("📌 신고가 떴다"))
        assertEquals("⚡ 토허 소식!", TalkText.hookLine("토허 소식"))
        assertEquals("😱 대출 막혀", TalkText.hookLine("😱 대출 막혀"))
        assertEquals("🔥 다음 달부터 대출 막혀!", TalkText.brief("토허", emptyList(), "다음 달부터 대출 막혀"))
    }

    @Test
    fun talkFromSummary3() {
        val body = "[3줄 요약]\n1. 2027년 평촌 리모델링 이주는 2,704세대입니다. 같은 해 입주는 2,883세대입니다.\n2. 새집은 12월에 몰립니다.\n3. 세입자는 11월 전에 집을 구하세요.\n\n기준: 12/28"
        val r = Report("x", "평촌 리모델링 이주 2,704세대", "2026-12-28", "", "", "", "", body, emptyList(), emptyList(), emptyList())
        assertEquals(listOf("2027년 평촌 리모델링 이주는 2,704세대입니다. 같은 해 입주는 2,883세대입니다.", "새집은 12월에 몰립니다.", "세입자는 11월 전에 집을 구하세요."), r.summary3())
        assertEquals("🚨 평촌 리모델링 이주 2,704세대!\n1. 2027년 평촌 리모델링 이주는 2,704세대입니다. 같은 해 입주는 2,883세대입니다.\n2. 새집은 12월에 몰립니다.\n3. 세입자는 11월 전에 집을 구하세요.", r.talkBrief())
        assertEquals(r.talkBrief(), TalkText.compress(r.talkBrief()))
        val long = "[3줄 요약]\n1. 평촌 재건축 2차 후보 6곳이 12월 30일 모두 특별정비구역으로 지정됐습니다. 한가람한양이 있는 A-5의 41㎡ 소유자가 새 84㎡를 받으려면 약 7억5,186만원을 더 내는 것으로 추산됐습니다.\n2. 이유는 집값을 쳐주는 금액입니다. 11월에 6억7,500만원에 팔린 41㎡를 고시문 표는 평균 약 4억4,814만원으로 계산했습니다.\n3. 내 구역 고시문의 '분담금 추산액' 표부터 찾아보세요. 받을 면적만 줄여도 부담이 2억원 넘게 달라집니다."
        val lr = r.copy(title = "평촌 재건축 6곳 지정, 41㎡가 새 84㎡ 받으면 7억5천 더", blogBody = long).talkBrief()
        assert(lr.length <= TalkText.MAX_CHARS && lr.lines().size == 4 && lr.lines()[3].startsWith("3. ")) { lr }
        println(lr)
    }

    @Test
    fun quietHours() {
        assert(FreshTalk.quiet(5)); assert(FreshTalk.quiet(7)); assert(FreshTalk.quiet(20)); assert(FreshTalk.quiet(23))
        assert(!FreshTalk.quiet(8)); assert(!FreshTalk.quiet(19))
    }
}
