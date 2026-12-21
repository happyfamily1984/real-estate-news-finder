package com.realestatenewsfinder.app

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToLong

/** 실거래 조회 기간 (1개월 → 5년 순서) */
enum class DealPeriod(val months: Int, val label: String) {
    M1(1, "1개월"), M3(3, "3개월"), M6(6, "6개월"), Y1(12, "1년"), Y3(36, "3년"), Y5(60, "5년");

    /** 오늘 기준 시작일 */
    fun since(today: LocalDate): String = today.minusMonths(months.toLong()).toString()

    /** 받아야 하는 달 수 (시작일이 걸친 달까지) */
    val fetchMonths: Int get() = months + 1
}

/**
 * 실거래 자료를 스레드 글로. AI를 쓰지 않고 숫자를 그대로 문장에 끼워 넣어서 숫자가 틀릴 일이 없음.
 * 금액 단위는 국토부 자료와 같은 만원.
 */
object DealText {
    /** 거래의 대표 금액: 매매는 거래가, 전·월세는 보증금 */
    fun value(d: Deal): Long = if (d.type == "trade") d.price else d.deposit

    /** 같은 평형으로 묶는 기준: 전용면적 정수 부분 (84.93·84.99 → 84) */
    fun areaKey(d: Deal): Int = d.area.toInt()

    fun md(date: String): String = date.split('-').let { if (it.size == 3) "${it[1].toInt()}/${it[2].toInt()}" else date }

    /** 16억 5,000만원 */
    fun won(v: Long): String = DealFmt.manwon(v) + "원"

    /** 금액 차이: "5,000만원 높음" / 반말·존댓말 */
    private fun pct(now: Long, base: Long): String {
        if (base <= 0) return ""
        val p = (now - base) * 100.0 / base
        return String.format("%s%.1f%%", if (p > 0) "+" else "", p)
    }

    private fun avg(list: List<Long>): Long = if (list.isEmpty()) 0 else list.average().roundToLong()

    private fun place(regionName: String, umdNm: String) = listOf(regionName.substringAfterLast(' ', regionName), umdNm).filter { it.isNotBlank() }.joinToString(" ")

    private fun one(d: Deal): String = "${areaKey(d)}㎡ ${d.floor}층 ${DealFmt.price(d)}" + (if (d.type == "monthly") "원" else "원")

    /**
     * 기간 요약 글. deals: 그 단지·유형의 기간 안 거래 (해제 포함 가능, 여기서 뺌)
     */
    fun summary(aptNm: String, regionName: String, umdNm: String, type: String, period: DealPeriod, deals: List<Deal>, casual: Boolean): String {
        fun e(c: String, p: String) = if (casual) c else p
        val label = Molit.TYPES[type] ?: type
        val valid = deals.filter { !it.canceled }.sortedWith(compareByDescending<Deal> { it.date }.thenByDescending { it.floor })
        val lines = mutableListOf<String>()
        lines += "$aptNm 최근 ${period.label} $label 실거래 정리 (${place(regionName, umdNm)})"
        if (valid.isEmpty()) {
            lines += "최근 ${period.label} 동안 신고된 $label 실거래가 없" + e("음", "어요")
            lines += "자료: 국토교통부 실거래가 공개시스템"
            return lines.joinToString("\n\n")
        }
        val vals = valid.map(::value)
        val hi = valid.maxBy(::value); val lo = valid.minBy(::value)
        lines[0] = summaryHook(aptNm, label, period, valid, casual) + "\n" + lines[0]
        if (type == "monthly") {
            lines += "거래 ${valid.size}건, 평균 보증금 ${won(avg(vals))} / 월세 ${"%,d".format(avg(valid.map { it.monthlyRent }))}만원"
        } else {
            lines += "💰 거래 ${valid.size}건, 평균 ${won(avg(vals))}"
            if (valid.size >= 2) lines += "🔺 최고 ${won(value(hi))} (${areaKey(hi)}㎡ ${hi.floor}층, ${md(hi.date)})\n🔻 최저 ${won(value(lo))} (${areaKey(lo)}㎡ ${lo.floor}층, ${md(lo.date)})"
        }
        // 면적별 평균 (거래 많은 순 4개)
        val byArea = valid.groupBy(::areaKey).entries.sortedByDescending { it.value.size }.take(4).sortedBy { it.key }
        if (byArea.size >= 2 || (byArea.size == 1 && valid.size >= 2)) {
            lines += "면적별 평균\n" + byArea.joinToString("\n") { (a, ds) ->
                if (type == "monthly") "${a}㎡ 보증금 ${won(avg(ds.map(::value)))} / 월 ${"%,d".format(avg(ds.map { it.monthlyRent }))}만원 (${ds.size}건)"
                else "${a}㎡ ${won(avg(ds.map(::value)))} (${ds.size}건)"
            }
        }
        // 기간 앞 절반과 뒤 절반 비교 (가장 거래가 많은 면적 기준 → 평형이 섞여 생기는 착시를 줄임)
        if (type != "monthly") {
            val main = valid.groupBy(::areaKey).maxBy { it.value.size }
            val sorted = main.value.sortedBy { it.date }
            if (sorted.size >= 4) {
                val half = sorted.size / 2
                val before = avg(sorted.take(half).map(::value)); val after = avg(sorted.drop(half).map(::value))
                if (before > 0 && after != before) {
                    lines += "${main.key}㎡ 기준, 기간 앞쪽 평균 ${won(before)} → 뒤쪽 평균 ${won(after)} (${pct(after, before)})"
                }
            }
        }
        // 거래량 흐름: 기간을 날짜로 반 나눠 앞쪽과 최근 쪽 건수 비교
        if (valid.size >= 6 && period.months >= 3) {
            val first = java.time.LocalDate.parse(valid.last().date).toEpochDay(); val end = java.time.LocalDate.parse(valid.first().date).toEpochDay()
            val mid = java.time.LocalDate.ofEpochDay((first + end) / 2).toString()
            val early = valid.count { it.date < mid }; val late = valid.size - early
            if (early > 0 && end - first >= 30) {
                val word = when { late >= early * 1.3 -> "거래가 늘어나는 중"; late <= early * 0.7 -> "거래가 줄어드는 중"; else -> "거래량은 비슷" }
                lines += "거래량은 기간 앞쪽 ${early}건 → 최근 쪽 ${late}건 ($word)"
            }
        }
        val last = valid.first()
        var recent = "가장 최근 거래는 ${md(last.date)} ${one(last)}"
        // 최근 거래가 같은 면적 기간 최고가와 얼마나 떨어져 있는지
        if (type != "monthly") {
            val same = valid.filter { areaKey(it) == areaKey(last) }
            val peak = same.maxBy(::value)
            if (same.size >= 3) {
                recent += if (value(last) >= value(peak)) "\n같은 면적 기간 내 최고가" + e("", "예요")
                else "\n같은 면적 최고가 ${won(value(peak))}(${md(peak.date)}) 대비 ${pct(value(last), value(peak))}"
            }
        }
        lines += recent
        lines += e("지금 사? 기다려? 너라면? 👇", "지금 사시겠어요, 기다리시겠어요? 👇")
        lines += "자료: 국토교통부 실거래가 (계약일 기준, 해제 거래 제외)"
        return lines.joinToString("\n\n")
    }

    /**
     * 후킹 두 줄 (스크롤을 멈추게): 가장 센 사실 하나를 세게 앞세움. 숫자는 자료 그대로.
     * 같은 평형 최고·최저 차이 → 없으면 평균
     */
    fun summaryHook(aptNm: String, label: String, period: DealPeriod, valid: List<Deal>, casual: Boolean): String {
        fun e(c: String, p: String) = if (casual) c else p
        val top = valid.filter { it.type != "monthly" }.groupBy(::areaKey).values.filter { it.size >= 2 }.maxByOrNull { ds -> ds.maxOf(::value) - ds.minOf(::value) }
        if (top != null) {
            val gap = top.maxOf(::value) - top.minOf(::value)
            if (gap > 0) return "😱 같은 $aptNm ${areaKey(top[0])}㎡인데 $label ${won(gap)} 차이!\n" +
                e("누구는 비싸게, 누구는 싸게 샀어. 너는 어느 쪽이야?", "누구는 비싸게, 누구는 싸게 샀어요. 어느 쪽이세요?")
        }
        return "👀 $aptNm $label, 최근 ${period.label} ${valid.size}건 " + e("팔렸어", "거래됐어요") + "\n" + e("다들 얼마에 샀는지 알면 놀랄걸?", "다들 얼마에 샀는지 보시면 놀라실 거예요")
    }

    /** 새 실거래 후킹 두 줄: 신고가 → 평균보다 크게 벌어진 값 → 금액 */
    fun freshHook(aptNm: String, news: List<Deal>, history: List<Deal>, keys: Set<String>, casual: Boolean): String {
        fun e(c: String, p: String) = if (casual) c else p
        val cs = news.map { compare(it, history, keys) }
        cs.filter { it.isRecordHigh && it.deal.type != "monthly" }.maxByOrNull { value(it.deal) - it.prevMax }?.let { c ->
            return "🔥[속보] $aptNm ${areaKey(c.deal)}㎡ 신고가 " + e("터졌다", "터졌어요") + "! ${DealFmt.price(c.deal)}원\n" +
                "기존 최고 ${won(c.prevMax)} 깨고 ${won(value(c.deal) - c.prevMax)} 더 " + e("줬어. 또 오르는 거야?", "줬어요. 또 오를까요?")
        }
        cs.filter { it.count > 0 && it.deal.type != "monthly" && it.diff != 0L }.maxByOrNull { abs(it.diff) }?.let { c ->
            val lb = Molit.TYPES[c.deal.type] ?: c.deal.type
            return if (c.diff > 0) "🚨 $aptNm ${areaKey(c.deal)}㎡ $lb, 평균보다 ${won(c.diff)} 비싸게 " + e("샀다", "샀어요") + "!\n" + e("이 값 주고 산 이유가 뭘까?", "이 값을 주고 산 이유, 뭘까요?")
            else "😱 $aptNm ${areaKey(c.deal)}㎡ $lb, 평균보다 ${won(-c.diff)} 싸게 " + e("나왔다", "나왔어요") + "!\n" + e("급매였을까? 이 값이면 들어가?", "급매였을까요? 이 값이면 들어가시겠어요?")
        }
        val d = news.first()
        return "🏠 방금 신고! $aptNm ${areaKey(d)}㎡ ${Molit.TYPES[d.type] ?: d.type} ${DealFmt.price(d)}원\n" + e("이 가격 싸다 vs 비싸다?", "이 가격, 싸다고 보세요 비싸다고 보세요?")
    }

    /** 새 거래 하나를 같은 면적의 이전 거래와 비교한 결과 */
    data class Compare(
        val deal: Deal,
        /** 같은 면적의 이전 거래 수 */
        val count: Int,
        val prevAvg: Long, val prevMax: Long, val prevMin: Long,
        /** 직전 거래 (계약일이 가장 가까운 이전 거래) */
        val last: Deal?,
    ) {
        val diff: Long get() = DealText.value(deal) - prevAvg
        val diffPct: Double? get() = if (prevAvg > 0) diff * 100.0 / prevAvg else null
        val isRecordHigh: Boolean get() = count > 0 && DealText.value(deal) > prevMax
        val isRecordLow: Boolean get() = count > 0 && DealText.value(deal) < prevMin
    }

    /** 새 거래를 기간 안의 같은 유형·같은 면적 거래(새 거래와 해제 거래 제외)와 비교 */
    fun compare(fresh: Deal, history: List<Deal>, freshKeys: Set<String>): Compare {
        val prev = history.filter { !it.canceled && it.type == fresh.type && it.key !in freshKeys && it.key != fresh.key && areaKey(it) == areaKey(fresh) }
        val vals = prev.map(::value)
        return Compare(
            fresh, prev.size, avg(vals), vals.maxOrNull() ?: 0, vals.minOrNull() ?: 0,
            prev.filter { it.date <= fresh.date }.maxWithOrNull(compareBy<Deal> { it.date }.thenBy { it.floor }) ?: prev.maxByOrNull { it.date },
        )
    }

    /**
     * 새 실거래 분석 글: "최근 OO단지 실거래 발생" + 이전 평균·최고가와 비교.
     * fresh: 새로 신고된 거래, history: 비교에 쓸 기간 안 전체 거래 (모든 유형 섞여 있어도 됨)
     */
    fun fresh(aptNm: String, regionName: String, umdNm: String, fresh: List<Deal>, history: List<Deal>, period: DealPeriod, casual: Boolean): String {
        fun e(c: String, p: String) = if (casual) c else p
        val keys = fresh.map { it.key }.toSet()
        val news = fresh.filter { !it.canceled }.sortedWith(compareByDescending<Deal> { it.date }.thenByDescending { value(it) })
        val lines = mutableListOf<String>()
        lines += "최근 $aptNm 실거래 발생 (${place(regionName, umdNm)})"
        if (news.isEmpty()) {
            val c = fresh.filter { it.canceled }
            lines += if (c.isNotEmpty()) "거래 해제 ${c.size}건: " + c.take(3).joinToString(", ") { "${md(it.date)} ${one(it)}" } else "새로 신고된 거래가 없" + e("음", "어요")
            return lines.joinToString("\n\n")
        }
        lines[0] = freshHook(aptNm, news, history, keys, casual) + "\n" + lines[0]
        for (d in news.take(2)) { // 스레드 500자 안에 들어가게 두 건까지 자세히
            val c = compare(d, history, keys)
            val label = Molit.TYPES[d.type] ?: d.type
            val sb = StringBuilder("[$label] ${areaKey(d)}㎡ ${d.floor}층 ${DealFmt.price(d)}원 (계약 ${md(d.date)})")
            if (d.type == "trade" && d.dealingGbn == "직거래") sb.append(" · 직거래")
            if (d.type != "trade" && d.contractType.isNotBlank()) sb.append(" · ${d.contractType}")
            if (c.count == 0) {
                sb.append("\n최근 ${period.label} 동안 같은 면적 $label 거래가 없어서 비교할 값이 없" + e("음", "어요"))
            } else if (d.type == "monthly") {
                val same = history.filter { !it.canceled && it.type == "monthly" && it.key !in keys && areaKey(it) == areaKey(d) }
                sb.append("\n같은 면적 최근 ${period.label} 평균(${c.count}건)은 보증금 ${won(c.prevAvg)} / 월 ${"%,d".format(avg(same.map { it.monthlyRent }))}만원")
            } else {
                val v = value(d)
                sb.append("\n👉 최근 ${period.label} 평균 ${won(c.prevAvg)}(${c.count}건)")
                sb.append(
                    when {
                        c.diff == 0L -> "이랑 딱 같은 값"
                        c.diff > 0 -> "보다 ${won(c.diff)} 비싸게 샀" + e("어", "어요") + " (${pct(v, c.prevAvg)})"
                        else -> "보다 ${won(abs(c.diff))} 싸게 샀" + e("어", "어요") + " (${pct(v, c.prevAvg)})"
                    },
                )
                sb.append(
                    when {
                        c.isRecordHigh -> "\n🔺 기존 최고가 ${won(c.prevMax)} 깨고 신고가" + e("", "예요")
                        c.isRecordLow -> "\n🔻 기존 최저가 ${won(c.prevMin)}보다 더 싸게 나온 거래" + e("", "예요")
                        else -> "\n기간 내 최고 ${won(c.prevMax)}, 최저 ${won(c.prevMin)} 사이"
                    },
                )
                c.last?.let { p ->
                    val dv = v - value(p)
                    sb.append("\n👉 직전(${md(p.date)} ${p.floor}층 ${won(value(p))})보다 ")
                    sb.append(if (dv == 0L) "같은 가격" else "${won(abs(dv))} " + (if (dv > 0) "올랐" else "빠졌") + e("어", "어요"))
                }
            }
            lines += sb.toString()
        }
        if (news.size > 2) lines += "외 ${news.size - 2}건: " + news.drop(2).take(3).joinToString(", ") { "${areaKey(it)}㎡ ${DealFmt.price(it)}원" }
        val canceled = fresh.count { it.canceled }
        if (canceled > 0) lines += "거래 해제 ${canceled}건도 있" + e("음", "어요")
        lines += e("여기 사는 사람, 이 가격 어떻게 봐? 👇", "이 가격, 어떻게 보세요? 👇")
        lines += "자료: 국토교통부 실거래가 (층·동·향에 따라 가격 차이가 있을 수 있음)"
        return lines.joinToString("\n\n")
    }
}
