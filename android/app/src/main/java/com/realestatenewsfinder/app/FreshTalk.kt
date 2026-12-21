package com.realestatenewsfinder.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * 메인 6개 단지에 새 실거래가 뜨면 "오픈톡에 올리기" 알림. 누르면 카카오톡 공유 화면이 글이 담긴 채로 열림
 * 자동 입력(접근성)이 켜져 있으면 오픈톡 방을 골라 보내고 홈으로 나감 (KakaoAuto).
 */
object FreshTalk {
    const val CHANNEL_ID = "fresh-talk"
    private const val NOTIFY_ID = 7301

    /** 이미 알림을 보낸 거래 표시 */
    fun stamp(f: MyFresh) = "${f.complexId}|${f.type}|${f.date}|${f.area}|${f.floor}|${f.price}|${f.deposit}|${f.monthlyRent}|${f.canceled}"

    /** 거래 한 줄: "공작부영 60㎡ 6층 매매 9억8,000만 (11/17)" */
    fun line(f: MyFresh): String {
        val amount = when (f.type) {
            "trade" -> money(f.price)
            "jeonse" -> money(f.deposit)
            else -> "${money(f.deposit)}/월 ${"%,d".format(f.monthlyRent)}만"
        }
        val kind = f.typeLabel + when { f.contractType.contains("갱신") -> "(갱신)"; f.type != "trade" && f.contractType.contains("신규") -> "(신규)"; else -> "" }
        val d = f.date.drop(5).replace('-', '/').trimStart('0').replace("/0", "/")
        val tag = when {
            f.canceled -> " 해제"
            f.high != null -> " 🔺신고가"
            else -> ""
        }
        return "${f.name} ${f.area.toInt()}㎡ ${f.floor}층 $kind $amount ($d)$tag"
    }

    /** 직전 같은 평형과 비교 (짧게). 없으면 null */
    fun sub(f: MyFresh): String? {
        if (f.canceled || f.type == "monthly") return null
        val now = if (f.type == "trade") f.price else f.deposit
        f.high?.let { return "직전 최고 ${money(it)}" }
        val p = f.prevAmount ?: return null
        val g = now - p
        return if (g == 0L) "직전과 같음" else "직전 ${money(p)} ${if (g > 0) "▲" else "▼"}${money(kotlin.math.abs(g))}"
    }

    /** 오픈톡 한 줄: "평촌아크로타워 66㎡ 전세 3억1,950만 (▲450만)" */
    fun short(f: MyFresh): String {
        val amount = when (f.type) {
            "trade" -> money(f.price)
            "jeonse" -> money(f.deposit)
            else -> "${money(f.deposit)}/월${"%,d".format(f.monthlyRent)}만"
        }
        val tail = when {
            f.canceled -> " 해제"
            f.high != null -> " 🔺신고가"
            else -> sub(f)?.let { s -> Regex("[▲▼][^ ]+$").find(s)?.value?.let { " ($it)" } } ?: ""
        }
        return "${f.name} ${f.area.toInt()}㎡ ${f.typeLabel} $amount$tail"
    }

    private fun amt(f: MyFresh) = if (f.type == "trade") f.price else f.deposit

    /**
     * 후킹 한 줄 (가장 센 사실 하나): 신고가 → 직전보다 크게 오르내린 거래 → 매매 → 건수.
     * polite = 오픈톡(존댓말), 아니면 스레드(반말). 숫자는 자료 그대로
     */
    fun hook(list: List<MyFresh>, polite: Boolean): String {
        fun e(c: String, p: String) = if (polite) p else c
        val ok = list.filter { !it.canceled }
        ok.filter { it.high != null && it.type != "monthly" }.maxByOrNull { amt(it) }?.let { f ->
            return "🔥 ${f.name} ${f.area.toInt()}㎡ ${f.typeLabel} 신고가 " + e("떴어", "나왔습니다") + "! ${money(amt(f))}"
        }
        ok.filter { it.type != "monthly" && it.prevAmount != null && amt(it) != it.prevAmount }.maxByOrNull { kotlin.math.abs(amt(it) - it.prevAmount!!) }?.let { f ->
            val g = amt(f) - f.prevAmount!!
            return "🚨 ${f.name} ${f.typeLabel}, 직전보다 ${money(kotlin.math.abs(g))} " + if (g > 0) e("올랐어", "올랐습니다") else e("떨어졌어", "내렸습니다")
        }
        ok.firstOrNull { it.type == "trade" }?.let { f -> return "🏠 ${f.name} ${f.area.toInt()}㎡ ${money(f.price)}에 " + e("팔렸어", "팔렸습니다") }
        return "📢 평촌 새 실거래 ${list.size}건 " + e("올라왔어", "올라왔습니다")
    }

    /** 오픈톡에 올릴 글: 3줄 이하 (머리줄 + 거래 두 줄, 더 있으면 '외 N건') */
    fun text(list: List<MyFresh>, day: String): String = buildString {
        val md = day.drop(5).replace('-', '/').trimStart('0').replace("/0", "/")
        val sorted = list.sortedWith(compareBy({ it.type != "trade" }, { it.name }))
        append(hook(list, polite = true)).append(" ($md 신고 ${list.size}건)")
        sorted.take(2).forEachIndexed { i, f ->
            append("\n• ").append(short(f))
            if (i == 1 && sorted.size > 2) append(" 외 ${sorted.size - 2}건")
        }
    }

    /** 스레드용 한 거래: 두 줄 (단지·평형·층 / 종류·금액·직전 비교) */
    fun threadBlock(f: MyFresh): String {
        val amount = when (f.type) {
            "trade" -> money(f.price)
            "jeonse" -> money(f.deposit)
            else -> "${money(f.deposit)} / 월 ${"%,d".format(f.monthlyRent)}만"
        }
        val kind = f.typeLabel + when { f.contractType.contains("갱신") -> " 갱신"; f.type != "trade" && f.contractType.contains("신규") -> " 신규"; else -> "" }
        val d = f.date.drop(5).replace('-', '/').trimStart('0').replace("/0", "/")
        val tail = when {
            f.canceled -> " (계약 해제)"
            f.high != null -> " 🔺신고가"
            else -> sub(f)?.let { s -> Regex("[▲▼][^ ]+$").find(s)?.value?.let { " ($it)" } ?: if (s == "직전과 같음") " (직전과 같음)" else "" } ?: ""
        }
        return "📍 ${f.name} ${f.area.toInt()}㎡ ${f.floor}층\n$kind $amount$tail · $d 계약"
    }

    /** 스레드용 글: 거래마다 빈 줄로 나눠 한눈에. 500자를 넘으면 매매 먼저 남기고 나머지는 '외 N건' */
    fun threadText(list: List<MyFresh>, day: String, max: Int = 500): String {
        val md = day.drop(5).replace('-', '/').trimStart('0').replace("/0", "/")
        val sorted = list.sortedWith(compareBy({ it.type != "trade" }, { it.name }))
        fun build(n: Int) = buildString {
            append(hook(list, polite = false)).append("\n평촌 새 실거래 ${sorted.size}건 ($md 신고)\n\n")
            sorted.take(n).forEach { append(threadBlock(it)).append("\n\n") }
            if (n < sorted.size) append("외 ${sorted.size - n}건\n\n")
            append("자료: 국토교통부 실거래가")
        }
        for (n in sorted.size downTo 1) build(n).let { if (it.length <= max) return it }
        return build(1).take(max)
    }

    /** "9억8,000만" 꼴 (표지·글과 같은 꼴) */
    fun money(v: Long): String {
        val eok = v / 10000; val rest = v % 10000
        return when { eok > 0 && rest > 0 -> "${eok}억${"%,d".format(rest)}만"; eok > 0 -> "${eok}억"; else -> "${"%,d".format(rest)}만" }
    }

    /** 카카오톡 공유 화면 (카카오톡이 없으면 일반 공유 창) */
    fun shareIntent(ctx: Context, text: String): Intent {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        val kakao = Intent(send).setPackage(Platform.OPENTALK.pkg)
        val ok = runCatching { ctx.packageManager.getLaunchIntentForPackage(Platform.OPENTALK.pkg) != null }.getOrDefault(false)
        return (if (ok) kakao else Intent.createChooser(send, "오픈톡에 올리기")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** 새로 뜬 거래를 찾아 알림. 처음 실행 때는 표시만 하고 알림은 안 보냄 */
    /** 알림 보내는 시간: 오전 8시 ~ 저녁 8시 (한국 시각). 그 밖에 뜬 거래는 모아 두었다가 8시 이후 첫 확인 때 한 번에 */
    fun quiet(hour: Int) = hour < 8 || hour >= 20

    fun check(ctx: Context, data: MyData, hour: Int = java.time.ZonedDateTime.now(java.time.ZoneId.of("Asia/Seoul")).hour): List<MyFresh> {
        val prefs = Prefs(ctx)
        val seen = prefs.freshSeen
        // 조용한 시간에는 '본 것'으로 표시하지 않음 → 아침에 알림으로 나감 (처음 실행 때만 표시)
        if (seen != null && quiet(hour)) return emptyList()
        // 지금 자료에 있는 거래만 기억 (목록에서 빠진 옛 거래 표시는 버림 → 크기가 자료 크기를 넘지 않음)
        prefs.freshSeen = data.fresh.map { stamp(it) }.toSet()
        if (seen == null || !prefs.freshTalk) return emptyList()
        val news = data.fresh.filter { stamp(it) !in seen }
        if (news.isEmpty() || !HotPostWorker.canNotify(ctx)) return news
        val day = news.maxOf { it.firstSeen }.ifBlank { data.today }
        val text = text(news, day)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "새 실거래 오픈톡 알림", NotificationManager.IMPORTANCE_HIGH))
        val tap = PendingIntent.getActivity(ctx, NOTIFY_ID, Intent(ctx, FreshSendActivity::class.java).putExtra(FreshSendActivity.TEXT, text), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify).setColor(0xFFFEE500.toInt())
            .setContentTitle("새 실거래 ${news.size}건 · 눌러서 오픈톡에 올리기")
            .setContentText(line(news.first()))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(tap).setAutoCancel(true).build()
        try { NotificationManagerCompat.from(ctx).notify(NOTIFY_ID, n) } catch (_: SecurityException) {}
        return news
    }
}
