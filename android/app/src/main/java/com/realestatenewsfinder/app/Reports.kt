package com.realestatenewsfinder.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

/**
 * 보고서함의 보고서 하나. 채팅에서 조사를 시키면 저장소의 reports/reports.json에 올라오고, 앱이 그걸 받아 보여줌.
 * 올릴 곳마다 쓸 글이 미리 들어 있음: thread(스레드, 500자 이내) · talk(오픈톡, 짧은 안내) · blog(제목·본문·태그).
 * cards는 카드뉴스 이미지로 그릴 내용 (장마다 제목 + '항목: 내용' 줄들).
 */
data class Report(
    val id: String, val title: String, val date: String, val summary: String,
    val thread: String, val talk: String,
    val blogTitle: String, val blogBody: String, val tags: List<String>,
    val cards: List<Card>, val sources: List<String>,
) {
    data class Card(val title: String, val points: List<String>)

    /** 올릴 곳에 맞는 짧은 글 */
    /** 올릴 곳에 맞는 짧은 글. 오픈톡은 경어체로 카드 내용을 풀어 쓴 글 (talk를 따로 써 뒀으면 그것) */
    fun textFor(p: Platform, account: String = "중개의 신") = if (p == Platform.OPENTALK) talkBrief() else thread

    /** 오픈톡 글: 3줄 이하. 써 둔 talk가 3줄 이하면 그대로, 아니면 카드 핵심으로 */
    fun talkBrief(): String {
        // 블로그 본문의 [3줄 요약]이 있으면: 후킹 제목 한 줄 + 핵심 3줄 (보고서에서 가장 값진 내용)
        summary3().takeIf { it.size >= 2 }?.let { s3 ->
            // 카카오톡 사진 공유의 메시지 칸은 250자 안팎에서 잘림 → 240자 안으로 (길면 줄마다 첫 문장, 그래도 길면 줄마다 줄임)
            val head = TalkText.hookLine(title)
            fun join(ls: List<String>) = (listOf(head) + ls.mapIndexed { i, l -> "${i + 1}. $l" }).joinToString("\n")
            val full = join(s3)
            if (full.length <= TalkText.MAX_CHARS) return full
            // 줄마다 숫자가 가장 많은(정보가 가장 많은) 한 문장만
            fun sentences(l: String) = Regex("[^.]+?[다요]\\.(?=\\s|$)|[^.]+$").findAll(l).map { it.value.trim() }.filter { it.isNotEmpty() }.toList().ifEmpty { listOf(l) }
            val best = s3.map { l -> sentences(l).maxByOrNull { x -> x.count(Char::isDigit) * 100 - x.length.coerceAtMost(99) }!! }
            if (join(best).length <= TalkText.MAX_CHARS) return join(best)
            val firsts = s3.map { l -> sentences(l).first() }
            if (join(firsts).length <= TalkText.MAX_CHARS) return join(firsts)
            val per = (TalkText.MAX_CHARS - head.length - 1) / firsts.size - 4
            return join(firsts.map { TalkText.shorten(it, per) })
        }
        val t = talk.lines().filter { it.isNotBlank() }
        // 새 실거래 글은 거래를 모두 적으므로 줄 수 제한 없이 그대로
        if (t.isNotEmpty() && (t.size <= TalkText.MAX_LINES || t.first().contains(FreshTalk.TALK_HEAD))) return t.joinToString("\n")
        val pts = cards.flatMap { it.points }.ifEmpty { summary.split(" · ") }
        return TalkText.brief(title, pts)
    }

    /** 블로그 본문 맨 위 [3줄 요약]의 세 줄 (줄마다 첫 문장만, 너무 길면 줄임) */
    fun summary3(): List<String> {
        val ls = blogBody.lines()
        val at = ls.indexOfFirst { it.trim().startsWith("[3줄 요약]") }
        if (at < 0) return emptyList()
        return ls.drop(at + 1).map { it.trim() }.takeWhile { it.isEmpty() || Regex("^\\d[.)]\\s*").containsMatchIn(it) }
            .filter { it.isNotEmpty() }.take(3)
            // 줄 전체가 120자 안이면 그대로 (뜻이 끊기지 않게), 길면 첫 문장만
            .map { l -> l.replace(Regex("^\\d[.)]\\s*"), "").let { t -> if (t.length <= 120) t else Regex("^(.+?[다요])\\.(\\s|$)").find(t)?.groupValues?.get(1)?.plus(".") ?: t } }
            .map { TalkText.shorten(it, 120) }
    }

    /** 블로그 본문: 본문 + 참고 자료 + 태그 */
    fun blogFull(): String = listOfNotNull(
        blogBody.trim().ifBlank { thread },
        if (sources.isEmpty()) null else "참고 자료\n" + sources.joinToString("\n") { "- $it" },
        if (tags.isEmpty()) null else tags.joinToString(" ") { "#" + it.removePrefix("#").replace(" ", "") },
    ).joinToString("\n\n")

    val time: Long get() = runCatching { LocalDate.parse(date).atTime(12, 0).atZone(KST).toInstant().toEpochMilli() }.getOrDefault(0L)
}

object Reports {
    /** 문자열 목록. {"name","url"} 꼴 출처도 "이름 주소" 글자로 바꿈 (그냥 두면 JSON 글자가 그대로 보임) */
    internal fun strings(a: org.json.JSONArray?) = (0 until (a?.length() ?: 0)).map { i ->
        a!!.optJSONObject(i)?.let { o ->
            listOf(o.optString("name").ifBlank { o.optString("title") }, o.optString("url")).filter { it.isNotBlank() }.joinToString(" ")
        } ?: a.optString(i)
    }.map { it.trim() }.filter { it.isNotBlank() }

    /** 보고서 하나 (보고서함, 내 단지의 단지 분석·경매 글이 같은 꼴을 씀). 제목이 없으면 null */
    fun one(o: JSONObject, fallbackId: String, fallbackDate: String = ""): Report? {
        val title = o.optString("title").trim()
        if (title.isEmpty()) return null
        val blog = o.optJSONObject("blog")
        val cards = o.optJSONArray("cards")
        return Report(
            id = o.optString("id").ifBlank { fallbackId }, title = title, date = o.optString("date").ifBlank { fallbackDate }, summary = o.optString("summary"),
            thread = o.optString("thread"), talk = o.optString("talk"),
            blogTitle = blog?.optString("title").orEmpty().ifBlank { title }, blogBody = blog?.optString("body").orEmpty(), tags = strings(blog?.optJSONArray("tags")),
            cards = (0 until (cards?.length() ?: 0)).mapNotNull { k -> cards!!.optJSONObject(k)?.let { c -> Report.Card(c.optString("title").ifBlank { title }, strings(c.optJSONArray("points"))) } }.filter { it.points.isNotEmpty() },
            sources = strings(o.optJSONArray("sources")),
        )
    }

    fun parse(json: String): List<Report> {
        val arr = JSONObject(json).optJSONArray("reports") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            one(o, "r$i-${o.optString("title").trim().hashCode()}")
        }.sortedByDescending { it.date }
    }

    /**
     * 보고서 주소. 수집 자료(data 브랜치)와 달리 보고서는 저장소 기본 브랜치의 reports/reports.json에 있음.
     * 피드 주소가 깃허브 원본 주소(…/data/posts.json) 꼴이 아니면 같은 자리의 reports.json
     */
    fun urlOf(feedUrl: String): String {
        val m = Regex("^(https://raw\\.githubusercontent\\.com/[^/]+/[^/]+)/[^/]+/posts\\.json$").find(feedUrl.trim())
        return if (m != null) m.groupValues[1] + "/HEAD/reports/reports.json" else feedUrl.substringBeforeLast('/') + "/reports.json"
    }

    private fun cacheFile(ctx: Context) = File(ctx.filesDir, "reports.json")

    suspend fun fetch(ctx: Context): List<Report> = withContext(Dispatchers.IO) {
        val conn = URL("${urlOf(Prefs(ctx).feedUrl)}?t=${System.currentTimeMillis() / 60000}").openConnection() as HttpURLConnection
        conn.connectTimeout = 15000; conn.readTimeout = 20000
        try {
            if (conn.responseCode == 404) return@withContext emptyList()
            if (conn.responseCode != 200) throw Exception("서버 응답 ${conn.responseCode}")
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val list = parse(text)
            cacheFile(ctx).writeText(text)
            list
        } finally {
            conn.disconnect()
        }
    }

    fun cached(ctx: Context): List<Report> = runCatching { parse(cacheFile(ctx).readText()) }.getOrDefault(emptyList())

    /** 카드뉴스 이미지: 표지 + 장마다 핵심 정리 */
    fun render(ctx: Context, r: Report, tag: String = "조사 보고서", source: String = "보고서", design: Int = r.id.hashCode()): List<android.graphics.Bitmap> {
        val meta = CardMaker.Meta(tag, source, r.time.takeIf { it > 0 } ?: System.currentTimeMillis(), Watermark.of(ctx), design)
        return listOf(CardMaker.cover(r.title, meta)) + r.cards.flatMap { CardMaker.pointCards(it.title, it.points, meta) }
    }
}

/** 보고서함 목록 (통계 탭 > 보고서함). 누르면 올릴 곳에 맞춘 내보내기 화면으로 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportBox(onOpen: (Report) -> Unit, initial: List<Report>? = null) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var reports by remember { mutableStateOf(initial ?: Reports.cached(ctx)) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun refresh() {
        scope.launch {
            loading = true
            try { reports = Reports.fetch(ctx); error = null } catch (e: Exception) { error = e.message ?: "불러오기 실패" }
            loading = false
        }
    }
    LaunchedEffect(Unit) { if (initial == null) refresh(); UploadLog.load(ctx) }
    var autoAsk by remember { mutableStateOf<Report?>(null) }
    autoAsk?.let { ar ->
        val left = AutoFlow.remaining(ctx, ar.id)
        AlertDialog(
            onDismissRequest = { autoAsk = null },
            title = { Text("블로그·스레드 자동 올리기") },
            text = { Text(if (left == null) "이 보고서는 이미 블로그·스레드에 올렸어요.\n표지 이미지부터 처음부터 다시 올릴까요?" else "표지 이미지 만들기(제미나이) → 블로그 → 스레드 순서로 자동으로 올려요.\n남은 단계: $left\n\n처음부터(표지 이미지부터) 할까요, 남은 단계만 할까요?", fontSize = 14.sp, lineHeight = 20.sp) },
            confirmButton = {
                TextButton(onClick = {
                    autoAsk = null; AutoFlow.resetFor(ctx, ar.id)
                    AutoFlow.startNow(ctx, ar.id)?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_LONG).show() }
                }) { Text("처음부터") }
            },
            dismissButton = {
                if (left != null) TextButton(onClick = {
                    autoAsk = null
                    AutoFlow.startNow(ctx, ar.id)?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_LONG).show() }
                }) { Text("남은 단계만") } else TextButton(onClick = { autoAsk = null }) { Text("취소") }
            },
        )
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    PullToRefreshBox(isRefreshing = loading, onRefresh = ::refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
            if (error != null) item { Text("보고서를 받지 못했어요: $error", fontSize = 13.sp, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(6.dp)) }
            if (reports.isEmpty()) item {
                Text(
                    "아직 보고서가 없어요.\n채팅에서 조사를 시키면 보고서가 여기에 올라와요. 아래로 당기면 새로 받아요.",
                    fontSize = 14.sp, lineHeight = 20.sp, color = muted, modifier = Modifier.padding(horizontal = 6.dp, vertical = 24.dp),
                )
            }
            items(reports, key = { it.id }) { r ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable { onOpen(r) }.padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(r.title, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (r.summary.isNotBlank()) Text(r.summary, fontSize = 13.sp, lineHeight = 18.sp, color = muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(listOf(r.date, "카드 ${r.cards.size + 1}장").filter { it.isNotBlank() }.joinToString(" · "), fontSize = 12.sp, color = muted)
                            // 누르면 올림 표시를 넣거나 지움 (잘못 표시됐을 때)
                            val key = "report-" + r.id
                            val up = UploadLog.sent.containsKey(key)
                            Text(
                                if (up) "✓ 올림" else "올림 표시", fontSize = 12.sp, fontWeight = if (up) FontWeight.Bold else FontWeight.Normal,
                                color = if (up) androidx.compose.ui.graphics.Color(0xFF0E7C3E) else muted.copy(alpha = 0.7f),
                                modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(8.dp)).clickable { if (up) UploadLog.clear(ctx, key) else UploadLog.mark(ctx, key) }.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                            // 자동 올리기: 표지 이미지(제미나이) → 블로그 → 스레드
                            Text(
                                if (AutoFlow.run?.reportId == r.id) "🤖 올리는 중" else "🤖 자동 올리기", fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 4.dp).clip(RoundedCornerShape(8.dp)).clickable {
                                    if (AutoFlow.run != null) { android.widget.Toast.makeText(ctx, "이미 올리는 중이에요.", android.widget.Toast.LENGTH_SHORT).show(); return@clickable }
                                    autoAsk = r
                                }.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = muted)
                }
            }
        }
    }
}

/** 보고서 하나를 올릴 곳(스레드·오픈톡·블로그)에 맞춰 내보내기 */
@Composable
fun ReportShareScreen(
    r: Report, onBack: () -> Unit, onSent: () -> Unit,
    hint: String = "조사해서 써 둔 보고서예요. 숫자·날짜는 올리기 전에 참고 자료와 한 번 대조해 주세요.", tag: String = "조사 보고서", source: String = "보고서",
) {
    val ctx = LocalContext.current
    // 자동 올리기 중이면 단계에 맞는 곳(블로그·스레드)으로 글을 만듦
    val auto = AutoFlow.stepFor(r.id)
    val forced = when (auto) { AutoFlow.Step.THREADS -> Platform.THREADS; null -> null; else -> Platform.BLOG }
    val platform = forced ?: remember { Platform.load(ctx); Platform.current }
    Account.load(ctx)
    var text by remember(r.id, Account.current, platform) { mutableStateOf(r.textFor(platform, Watermark.ACCOUNTS.getOrElse(Account.current) { "중개의 신" })) }
    // 카드 디자인: 보고서마다 다르게 시작, '디자인 바꾸기'를 누르면 새로 뽑음
    var design by remember(r.id) { mutableIntStateOf(r.id.hashCode()) }
    ThreadShareScreen(
        title = r.title, cacheId = "report-${r.id}", hint = hint,
        text = text, onText = { text = it },
        renderKey = Triple(r.id, Account.current, design), render = { Reports.render(ctx, if (platform == Platform.OPENTALK) r.copy(cards = TalkText.compactCards(r.cards)) else r, tag, source, design) },
        onRedesign = { design = kotlin.random.Random.nextInt() },
        onBack = onBack, onSent = { UploadLog.sending(ctx, "report-" + r.id) { if (auto == null) AutoFlow.markSent(ctx, r.id, platform) }; onSent() },
        blogTitleText = r.blogTitle, blogBodyText = r.blogFull(), coverFirst = true,
        dataDate = runCatching { LocalDate.parse(r.date) }.getOrNull(),
        forcePlatform = forced, auto = auto,
    )
}


/** 15분마다 보고서함을 확인해 새 보고서가 올라오면 알림 (자동 작성된 블로그 초안이 준비됐을 때 바로 알 수 있게) */
class ReportWorker(ctx: Context, params: androidx.work.WorkerParameters) : androidx.work.CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val list = try { Reports.fetch(applicationContext) } catch (e: Exception) { return Result.retry() }
        check(applicationContext, list)
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "report-check"
        const val CHANNEL_ID = "report"

        fun schedule(ctx: Context) {
            val req = androidx.work.PeriodicWorkRequestBuilder<ReportWorker>(15, java.util.concurrent.TimeUnit.MINUTES)
                .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build())
                .build()
            androidx.work.WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(WORK_NAME, androidx.work.ExistingPeriodicWorkPolicy.UPDATE, req)
        }

        /** 처음 보는 보고서 id만 골라 냄. seen이 null(처음 설치)이면 지금 있는 것은 모두 본 것으로 침 */
        fun fresh(list: List<Report>, seen: Set<String>?): List<Report> = if (seen == null) emptyList() else list.filter { it.id !in seen }

        fun check(ctx: Context, list: List<Report>) {
            val prefs = Prefs(ctx)
            val news = fresh(list, prefs.reportSeen)
            prefs.reportSeen = list.map { it.id }.toSet()
            // 자동 올리기가 켜져 있으면 가장 새 보고서 하나를 표지 → 블로그 → 스레드로 올림
            runCatching { AutoFlow.check(ctx, list) }
            if (news.isEmpty() || !HotPostWorker.canNotify(ctx)) return
            val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
            nm.createNotificationChannel(android.app.NotificationChannel(CHANNEL_ID, "새 보고서 알림", android.app.NotificationManager.IMPORTANCE_HIGH))
            news.take(3).forEach { r ->
                val open = android.app.PendingIntent.getActivity(
                    ctx, r.id.hashCode(),
                    android.content.Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_REPORT, r.id)
                        .setData(android.net.Uri.parse("renf://report/${r.id}")).addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
                )
                val n = androidx.core.app.NotificationCompat.Builder(ctx, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notify).setColor(0xFF2563EB.toInt())
                    .setContentTitle("📝 새 보고서: ${r.title}").setContentText(r.summary.ifBlank { "보고서함에서 확인하고 올려 주세요." })
                    .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(r.summary + "\n누르면 바로 올리기 화면이 열려요."))
                    .setContentIntent(open).setAutoCancel(true).build()
                try { androidx.core.app.NotificationManagerCompat.from(ctx).notify(r.id.hashCode(), n) } catch (_: SecurityException) {}
            }
        }
    }
}
