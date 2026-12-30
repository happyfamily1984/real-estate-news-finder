package com.realestatenewsfinder.app

/**
 * 오픈톡에 붙일 글: 정중한 경어체로 카드뉴스 장마다 담긴 내용을 풀어서 설명함.
 * 1장은 표지(제목), 2장부터 정리 카드. "항목: 내용" 줄은 "항목은 내용입니다." 꼴의 문장으로 바꿈.
 */
object TalkText {
    /** 오픈톡은 짧게: 카드뉴스 최대 2장(표지 + 핵심 1장), 카드 핵심 최대 3줄, 글 최대 3줄 */
    const val MAX_CARDS = 2
    const val MAX_POINTS = 3
    const val MAX_LINES = 3
    /** 사진과 같이 보내는 오픈톡 글의 최대 글자 수 (카카오톡 메시지 칸이 250자 안팎에서 자름) */
    const val MAX_CHARS = 240

    /** 한 줄을 짧게: 앞 기호·긴 괄호 설명을 빼고 48자 안으로 (낱말 중간에서 자르지 않음) */
    fun shorten(line: String, max: Int = 48): String {
        var t = line.trim().trimStart('-', '•', '·', '*', '▪', '◆', '■', '□', '→', ' ').trim()
        t = t.replace(Regex("\\s*\\([^)]{13,}\\)"), "").replace(Regex("\\s+"), " ").trim()
        if (t.length <= max) return t
        val cut = t.take(max)
        val sp = cut.lastIndexOf(' ')
        return (if (sp > max / 2) cut.take(sp) else cut).trimEnd(',', '·', ' ') + "…"
    }

    /** 숫자가 든 줄을 먼저 (같으면 원래 순서) 골라 n줄 */
    fun pick(points: List<String>, n: Int): List<String> {
        val ps = points.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val withNum = ps.filter { it.any(Char::isDigit) }
        return (withNum + ps.filter { it !in withNum }).take(n).sortedBy { ps.indexOf(it) }
    }

    /** 오픈톡 글: 제목 한 줄 + 핵심 두 줄 (모두 3줄 이하) */
    fun brief(title: String, points: List<String>, hook: String? = null): String {
        val ps = pick(points.map { shorten(it) }, MAX_LINES - 1)
        return (listOf(hookLine(hook?.takeIf { it.isNotBlank() } ?: title, ps)) + ps.map { "• $it" }).joinToString("\n")
    }

    /** 첫 줄 후킹: 센 말(신고가·급등·폭락·역대·막힌다…)이면 🔥, 숫자가 있으면 🚨, 아니면 📢 + 짧게 */
    fun hookLine(head: String, points: List<String> = emptyList()): String {
        val h = shorten(head.replace(Regex("^[📌🔥🚨📢⚡]\\s*"), ""), 40)
        val all = h + " " + points.joinToString(" ")
        if (Regex("^\\p{So}").containsMatchIn(head.trim()) && !head.trim().startsWith("📌")) return shorten(head.trim(), 44) // AI가 이미 이모지로 시작한 후킹이면 그대로
        val strong = Regex("신고가|최고|역대|급등|폭등|폭락|급락|막힌|막혀|끝나|D-\\d|마감|첫|처음|속보|충격|비상").containsMatchIn(all)
        val icon = when { strong -> "🔥"; all.any(Char::isDigit) -> "🚨"; else -> "⚡" }
        val end = if (h.lastOrNull() in listOf('!', '?', '.', '…')) "" else "!"
        return "$icon $h$end"
    }

    /** 이미 써 둔 긴 글을 3줄로: 인사·출처·태그·주소·빈 줄을 빼고 첫 줄 + 숫자 든 줄 */
    fun compress(text: String): String {
        val skip = Regex("^(안녕하세요|감사합니다|궁금하신|자료|출처|참고|기준일|#|https?://|원문|※)")
        val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() && !skip.containsMatchIn(it.replace("📌", "").trimStart('-', '•', '·', ' ')) }
        if (lines.size <= MAX_LINES && lines.all { it.length <= 60 }) return lines.joinToString("\n")
        // 앱이 이미 만든 오픈톡 글(후킹 + 3줄 요약 / 새 실거래 전부)은 줄이지 않음
        if (lines.firstOrNull()?.contains(FreshTalk.TALK_HEAD) == true) return lines.joinToString("\n")
        if (lines.size <= MAX_LINES + 1 && lines.drop(1).all { Regex("^\\d\\. ").containsMatchIn(it) && it.length <= 125 }) return lines.joinToString("\n")
        if (lines.isEmpty()) return text.trim().take(120)
        return brief(lines.first().replace("📌", "").trim('[', ']', '「', '」', ' '), lines.drop(1))
    }

    /** 보고서 카드를 오픈톡용 한 장으로: 여러 장의 핵심 줄에서 3줄만 */
    fun compactCards(cards: List<Report.Card>): List<Report.Card> {
        if (cards.isEmpty()) return cards
        val head = cards.first().title.ifBlank { "핵심 정리" }
        return listOf(Report.Card(head, pick(cards.flatMap { it.points }, MAX_POINTS)))
    }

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
