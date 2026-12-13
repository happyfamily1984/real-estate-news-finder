package com.realestatenewsfinder.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PromoTest {
    @Test
    fun variesAndKeepsLink() {
        val threads = (0 until 40).map { Promo.thread(it) }.toSet()
        assertTrue(threads.size > 20) // 매번 조금씩 다름
        threads.forEach { assertTrue(it.endsWith(Promo.LINK)); assertTrue(it.length < 120) }
        (0 until 20).forEach { assertTrue(Promo.blog(it).contains(Promo.ROOM)) }
    }

    @Test
    fun appliesPerPlatform() {
        val t = Promo.withThread("관양동 전세 신고가 나왔어.", 3)
        assertTrue(t.startsWith("관양동 전세 신고가 나왔어.\n\n")); assertTrue(t.endsWith(Promo.LINK))
        // 500자를 넘으면 짧은 꼴
        val long = "가".repeat(440)
        assertEquals("$long\n\n${Promo.threadShort()}", Promo.withThread(long, 3))
        // 이미 링크가 있으면 그대로
        assertEquals("x ${Promo.LINK}", Promo.withThread("x ${Promo.LINK}", 1))
        // 블로그: 태그 단락 앞에
        val b = Promo.withBlog("본문\n\n마무리\n\n#평촌 #관양동", 2)
        assertTrue(b.endsWith("\n\n#평촌 #관양동")); assertTrue(b.contains("마무리\n\n" + Promo.blog(2)))
        assertEquals("오픈톡 글", Promo.apply(Platform.OPENTALK, "오픈톡 글", 1))
    }
}
