package com.realestatenewsfinder.app

/**
 * 오픈톡에 붙일 글: 정중한 경어체로 카드뉴스 장마다 담긴 내용을 풀어서 설명함.
 * 1장은 표지(제목), 2장부터 정리 카드. "항목: 내용" 줄은 "항목은 내용입니다." 꼴의 문장으로 바꿈.
 */
object TalkText {
    /** 받침이 있으면 true, 없으면 false, 알 수 없으면 null (숫자·영문 등) */
    private fun batchim(ch: Char): Boolean? = when {
        ch in '가'..'힣' -> (ch - '가') % 28 != 0
        ch in "013678" -> true // 영 일 삼 육 칠 팔
        ch in "2459" -> false // 이 사 오 구
        ch == '㎡' -> false // 제곱미터
        ch == '%' -> false // 퍼센트
        else -> null
    }

    /** 숫자·금액·단위로 끝나는 내용만 "~입니다"를 붙임 (동사로 끝나거나 애매하면 그대로 둠) */
    private val NOUN_END = Regex("[0-9%㎡만원억건곳층대호년월일배점세]\\)?$|\\)$")

    /** 줄 하나를 경어체 문장으로. 바꿀 수 없으면 그대로 */
    fun polite(line: String): String {
        val raw = line.trim().trimEnd('.', '。')
        if (raw.isEmpty()) return raw
        if (Regex("(니다|세요|어요|아요|해요|에요|예요)$").containsMatchIn(raw)) return "$raw."
        val (k, v) = CardMaker.splitPoint(raw)
        if (k == null) return raw
        if (!NOUN_END.containsMatchIn(v)) return "$k: $v"
        val josa = when (batchim(k.trimEnd(')', ' ').lastOrNull() ?: ' ')) { true -> "은"; false -> "는"; null -> return "$k: ${v}입니다." }
        return "$k$josa ${v}입니다."
    }

    /**
     * title: 표지 제목, cards: 2장부터 (장 제목, 줄들), asOf: 기준일 글 ("12/13" 등), closing: 맺음말 앞에 붙일 출처 안내
     */
    fun build(title: String, cards: List<Pair<String, List<String>>>, asOf: String?, closing: String, account: String = "중개의 신"): String {
        val out = StringBuilder()
        out.append("안녕하세요, ${account}입니다.\n")
        out.append("오늘은 「${title.trim()}」 내용을 카드뉴스 ${cards.size + 1}장으로 정리해 드립니다.")
        if (!asOf.isNullOrBlank()) out.append(" (${asOf} 기준)")
        out.append("\n")
        cards.forEachIndexed { i, (head, lines) ->
            val ls = lines.map { polite(it) }.filter { it.isNotBlank() }
            if (ls.isEmpty()) return@forEachIndexed
            out.append("\n📌 ${i + 2}장 · ${head.trim()}\n")
            // 문장으로 바꾼 줄이 하나도 없으면(점검 목록 등) 안내 문장을 앞에 붙임
            if (ls.none { it.endsWith("니다.") }) out.append("아래 내용을 함께 살펴보시면 좋습니다.\n")
            ls.forEach { out.append("- ").append(it).append('\n') }
        }
        out.append('\n')
        if (closing.isNotBlank()) out.append(closing.trim()).append('\n')
        out.append("궁금하신 단지나 더 알고 싶으신 내용이 있으시면 편하게 말씀해 주세요. 감사합니다.")
        return out.toString()
    }

    /** 보고서용 */
    fun report(r: Report, account: String = "중개의 신"): String = build(
        // 카드가 없으면 요약(" · "로 나눈 것)을 한 장처럼 설명
        r.title, r.cards.map { it.title to it.points }.ifEmpty { r.summary.split(" · ").map { it.trim() }.filter { it.isNotEmpty() }.let { if (it.isEmpty()) emptyList() else listOf("핵심 요약" to it) } },
        r.date.takeIf { it.length >= 10 }?.let { d -> runCatching { java.time.LocalDate.parse(d) }.getOrNull()?.let { "${it.year}.${it.monthValue}.${it.dayOfMonth}" } },
        sourceLine(r.sources),
        account,
    )

    /** 출처 이름만 짧게 ("국토교통부 보도자료 '…' (…) — 주소" → "국토교통부 보도자료") */
    fun sourceName(s: String): String = s.substringBefore(" —").substringBefore(" http").substringBefore(" '").substringBefore(" (").substringBefore(" 20").trim().let { if (it.length > 26) it.take(26) + "…" else it }

    fun sourceLine(sources: List<String>): String {
        val names = sources.map { sourceName(it) }.filter { it.isNotBlank() }.distinct()
        if (names.isEmpty()) return "숫자는 국토교통부 실거래가 공개 자료를 바탕으로 정리했습니다."
        return "자료 출처: " + names.take(3).joinToString(", ") + (if (names.size > 3) " 등" else "")
    }

    /** 뉴스·정부 글용: 핵심 정리 줄을 6줄씩 나눠 장으로 */
    fun news(headline: String, title: String, points: List<String>, sourceName: String, date: String?, account: String = "중개의 신"): String {
        val chunks = points.filter { it.isNotBlank() }.chunked(6)
        return build(
            headline.ifBlank { title },
            chunks.mapIndexed { i, ps -> (if (chunks.size > 1) "핵심 정리 ${i + 1}" else "핵심 정리") to ps },
            date, "자세한 내용은 $sourceName 원문을 참고해 주세요.", account,
        )
    }
}
