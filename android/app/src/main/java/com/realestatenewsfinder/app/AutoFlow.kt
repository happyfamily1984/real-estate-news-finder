package com.realestatenewsfinder.app

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 새 보고서 자동 올리기 (설정에서 켬, 접근성 자동 입력이 켜져 있어야 함).
 * ① 표지: 첫 이미지 프롬프트를 제미나이에 보내고 → 이미지가 다 만들어지면 → 이미지 '공유'로 이 앱에 받음(CoverReceiveActivity)
 * ② 블로그: 받은 표지 + 카드뉴스로 네이버 블로그 글쓰기 → 제목·본문 넣고 등록 (BlogAuto)
 * ③ 스레드: 같은 표지 + 카드뉴스로 스레드 글쓰기 → 게시 (ThreadsAuto)
 * 화면이 잠겨 있으면 잠금이 풀릴 때 시작. 한 단계라도 막히면 멈추고 알림으로 알려 줌.
 */
object AutoFlow {
    enum class Step(val label: String, val no: Int) { COVER("제미나이로 표지 만들기", 1), BLOG("블로그에 올리기", 2), THREADS("스레드에 올리기", 3) }

    class Run(val reportId: String) {
        var step by mutableStateOf(Step.COVER)
        var stepAt: Long = System.currentTimeMillis()
        var cover: Bitmap? = null
        /** 제미나이에서 이미지를 복사해 둠 → 앱 화면이 클립보드에서 꺼내야 함 (시각) */
        var clipWait by mutableStateOf(0L)
        /** 이 단계의 동작(제미나이 보내기·올리기)을 이미 시작했는지 */
        var started: Boolean = false
    }

    var run by mutableStateOf<Run?>(null)
        private set
    /** 화면이 잠겨 있어 잠금이 풀리길 기다리는 보고서 */
    @Volatile var waiting: String? = null

    /** 단계별 제한 시간: 표지(이미지 생성 포함) 6분, 올리기 4분 */
    private fun limit(s: Step) = if (s == Step.COVER) 6 * 60_000L else 4 * 60_000L

    fun isOn(ctx: Context) = Prefs(ctx).autoPublish && ThreadsAuto.isEnabled(ctx)

    /** 스레드 단계에서 올릴 계정 (그 밖에는 null) */
    fun threadsAccount(ctx: Context): String? = run?.takeIf { it.step == Step.THREADS }?.let { Prefs(ctx).autoThreadsAccount.ifBlank { null } }

    // 올리는 동안 화면이 꺼지지 않게 (꺼지면 잠겨서 누를 수 없음)
    private var wake: PowerManager.WakeLock? = null
    @Suppress("DEPRECATION")
    private fun keepAwake(ctx: Context) {
        runCatching {
            if (wake?.isHeld == true) return
            wake = ctx.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE, "renf:autoflow")
                .apply { acquire(15 * 60_000L) }
        }
    }
    private fun release() { runCatching { wake?.takeIf { it.isHeld }?.release() }; wake = null }

    /** 스레드 단계에서 쓸 워터마크·글 계정: 자동 올리기 계정이 '중개의 신' 계정이면 1, 아니면 0 */
    private var prevMark: Int? = null
    private fun useAccount(ctx: Context) {
        val p = Prefs(ctx)
        val want = p.autoThreadsAccount.removePrefix("@")
        val idx = if (want.isNotBlank() && want.equals(p.mark2Handle.removePrefix("@"), true)) 1 else if (want.equals(p.threadsAccount, true)) 0 else null
        if (idx != null && idx != p.markAccount) { prevMark = p.markAccount; Account.select(ctx, idx) }
    }
    private fun restoreAccount(ctx: Context) { prevMark?.let { Account.select(ctx, it) }; prevMark = null }

    fun stepFor(reportId: String): Step? = run?.takeIf { it.reportId == reportId }?.step
    fun coverFor(cacheId: String): Bitmap? = run?.takeIf { "report-" + it.reportId == cacheId }?.cover

    fun unlocked(ctx: Context): Boolean {
        val km = ctx.getSystemService(KeyguardManager::class.java)
        val pm = ctx.getSystemService(PowerManager::class.java)
        return pm?.isInteractive == true && km?.isKeyguardLocked != true
    }

    // ---------- 못 올린 보고서 다시 올리기: 보고서별로 블로그·스레드 올림 여부와 시도 횟수를 기억 ----------
    private fun sp(ctx: Context) = ctx.getSharedPreferences("autoflow", Context.MODE_PRIVATE)
    private fun done(ctx: Context, id: String, what: String) = sp(ctx).getBoolean("$id:$what", false)
    private fun mark(ctx: Context, id: String, what: String) = sp(ctx).edit().putBoolean("$id:$what", true).apply()
    private fun tries(ctx: Context, id: String) = sp(ctx).getInt("$id:tries", 0)
    private fun coverFile(ctx: Context, id: String) = java.io.File(ctx.filesDir, "auto-cover-${id.hashCode()}.jpg")
    const val MAX_TRIES = 3

    /** 이 보고서의 남은 일 (다 올렸으면 null) */
    fun remaining(ctx: Context, id: String): String? = when {
        !done(ctx, id, "blog") -> "블로그·스레드"
        !done(ctx, id, "threads") -> "스레드"
        else -> null
    }

    /**
     * 보고서 목록을 받을 때마다 (15분마다): 가장 새 보고서를 아직 다 못 올렸으면 올림.
     * 멈췄던 보고서도 다음 확인 때 남은 단계부터 다시 함 (최대 3번, 이틀 지난 보고서는 안 함)
     */
    fun check(ctx: Context, list: List<Report>) {
        if (!isOn(ctx) || run != null || waiting != null) return
        // 오늘 보고서 중 아직 다 못 올린 것을 오래된 것부터 하나씩 (데일리·오전·오후 모두)
        val today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).toString()
        val r = list.filter { it.id.startsWith(today) }.asReversed()
            .firstOrNull { remaining(ctx, it.id) != null && tries(ctx, it.id) < MAX_TRIES } ?: return
        if (tries(ctx, r.id) > 0) ThreadsAuto.note("못 올린 보고서 다시 올리기 (${tries(ctx, r.id) + 1}번째): ${r.id}")
        onNewReport(ctx, r.id)
    }

    /** 직접 올린 것도 기억 (자동 올리기가 같은 글을 또 올리지 않게) */
    fun markSent(ctx: Context, id: String, p: Platform) {
        when (p) { Platform.BLOG -> mark(ctx, id, "blog"); Platform.THREADS -> mark(ctx, id, "threads"); else -> {} }
    }

    // 15분마다 도는 알림 확인이 절전으로 늦어질 때를 대비해, 접근성 서비스에서도 10분마다 보고서함을 확인
    private var lastFetch = 0L
    private fun selfCheck(ctx: Context) {
        val now = System.currentTimeMillis()
        if (now - lastFetch < 10 * 60_000L || !isOn(ctx) || run != null || waiting != null) return
        lastFetch = now
        val app = ctx.applicationContext
        Thread {
            val list = runCatching { kotlinx.coroutines.runBlocking { Reports.fetch(app) } }.getOrNull() ?: return@Thread
            android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { check(app, list) } }
        }.start()
    }

    /** 지금 바로 (설정의 버튼): 시도 횟수와 상관없이 남은 단계부터 */
    /** 처음부터 다시 (표지 이미지 만들기부터): 올린 기록·표지 파일을 지움 */
    fun resetFor(ctx: Context, id: String) {
        sp(ctx).edit().remove("$id:blog").remove("$id:threads").remove("$id:tries").apply()
        coverFile(ctx, id).delete()
    }

    fun startNow(ctx: Context, id: String): String? {
        if (!ThreadsAuto.isEnabled(ctx)) return "접근성에서 '부동산뉴스파인더 · 스레드 자동 입력'을 먼저 켜주세요."
        if (run != null) return "이미 올리는 중이에요."
        if (remaining(ctx, id) == null) return "이 보고서는 블로그·스레드에 이미 다 올렸어요."
        sp(ctx).edit().putInt("$id:tries", 0).apply()
        start(ctx, id); return null
    }

    /** 새 보고서가 올라왔을 때 (ReportWorker) */
    fun onNewReport(ctx: Context, reportId: String) {
        if (!isOn(ctx) || run != null) return
        if (unlocked(ctx)) return start(ctx, reportId)
        waiting = reportId
        // 화면이 꺼져 있으면 켬. 비밀번호·패턴 잠금이 없으면 잠금 화면도 넘김 (있으면 잠금을 풀 때 시작)
        val km = ctx.getSystemService(KeyguardManager::class.java)
        if (km?.isDeviceSecure != true) runCatching {
            ctx.startActivity(Intent(ctx, WakeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        } else ThreadsAuto.note("화면 잠금(비밀번호·패턴)이 있어 잠금을 풀 때 시작해요")
    }

    fun start(ctx: Context, reportId: String) {
        waiting = null
        val r = Run(reportId)
        sp(ctx).edit().putInt("$reportId:tries", tries(ctx, reportId) + 1).apply()
        // 전에 받아 둔 표지가 있으면 다시 만들지 않고, 이미 올린 곳은 건너뜀
        val f = coverFile(ctx, reportId)
        if (f.exists()) r.cover = runCatching { android.graphics.BitmapFactory.decodeFile(f.path) }.getOrNull()
        r.step = when { r.cover == null -> Step.COVER; !done(ctx, reportId, "blog") -> Step.BLOG; else -> Step.THREADS }
        run = r
        if (r.step != Step.COVER) GeminiAuto.pending = null
        keepAwake(ctx)
        ThreadsAuto.log = ""
        if (r.step == Step.THREADS) useAccount(ctx)
        ThreadsAuto.note("자동 올리기 시작 ($reportId) → ${r.step.no}/3 ${r.step.label}")
        open(ctx, reportId)
    }

    /** 앱 화면이 지금 앞에 떠 있는지 (MainActivity onResume/onPause) */
    @Volatile var appVisible = false
    private var lastOpen = 0L
    private var opens = 0

    private fun open(ctx: Context, reportId: String) {
        lastOpen = System.currentTimeMillis(); opens++
        runCatching {
            ctx.startActivity(
                Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_REPORT, reportId)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
        }.onFailure { fail(ctx, "앱을 열지 못했어요: ${it.message}") }
    }

    private fun next(ctx: Context, s: Step) {
        val r = run ?: return
        r.step = s; r.stepAt = System.currentTimeMillis(); r.started = false; opens = 0
        GeminiAuto.pending = null // 표지 단계가 끝났으면 제미나이 일은 남기지 않음
        if (s == Step.THREADS) useAccount(ctx)
        ThreadsAuto.note("자동 올리기 → ${s.no}/3 ${s.label}")
        open(ctx, r.reportId)
    }

    /** 제미나이가 이미지를 클립보드에 복사함 → 앱을 앞으로 (화면이 앞에 있어야 클립보드를 읽을 수 있음) */
    fun fromClipboard(ctx: Context) {
        val r = run?.takeIf { it.step == Step.COVER } ?: return
        r.clipWait = System.currentTimeMillis()
        open(ctx, r.reportId)
    }

    /** 앱 화면에서: 클립보드의 이미지를 읽어 표지로 (못 읽으면 null) */
    fun readClip(ctx: Context): Bitmap? = runCatching {
        val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
        val clip = cm.primaryClip ?: return null
        (0 until clip.itemCount).firstNotNullOfOrNull { i -> clip.getItemAt(i).uri?.let { CoverPrompt.load(ctx, it) } }
    }.getOrNull()

    /** 제미나이에서 만든 표지를 받음 */
    fun onCover(ctx: Context, bmp: Bitmap): Boolean {
        val r = run?.takeIf { it.step == Step.COVER } ?: return false
        r.cover = bmp
        runCatching { coverFile(ctx, r.reportId).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) } }
        GeminiAuto.pending = null
        next(ctx, Step.BLOG)
        return true
    }

    fun blogDone(ctx: Context, ok: Boolean, msg: String) {
        val r = run?.takeIf { it.step == Step.BLOG && it.started } ?: return
        if (ok) mark(ctx, r.reportId, "blog")
        if (ok) next(ctx, Step.THREADS) else fail(ctx, "블로그에서 멈췄어요: $msg")
    }

    fun threadsDone(ctx: Context, ok: Boolean, msg: String) {
        val r = run?.takeIf { it.step == Step.THREADS && it.started } ?: return
        if (ok) mark(ctx, r.reportId, "threads")
        if (ok) finish(ctx) else fail(ctx, "스레드에서 멈췄어요: $msg")
    }

    fun coverFailed(ctx: Context, msg: String) {
        run?.takeIf { it.step == Step.COVER } ?: return
        fail(ctx, "표지 만들기에서 멈췄어요: $msg")
    }

    fun cancel(ctx: Context? = null) { run?.let { r -> ctx?.let { sp(it).edit().putInt("${r.reportId}:tries", MAX_TRIES).apply() } }; run = null; waiting = null; release(); ctx?.let { restoreAccount(it) }; ThreadsAuto.note("자동 올리기 취소") }

    /** 접근성 서비스가 0.25초마다 부름: 잠금이 풀리면 시작, 단계가 너무 오래 걸리면 멈춤 */
    fun tick(ctx: Context) {
        waiting?.let { id -> if (run == null && unlocked(ctx)) start(ctx, id) }
        selfCheck(ctx)
        val r = run ?: return
        // 홈 버튼을 누른 직후 몇 초는 안드로이드가 다른 앱 열기를 막음 → 앱이 안 떠 있으면 6초마다 다시 엶 (최대 6번)
        val now = System.currentTimeMillis()
        val needApp = !r.started || (r.step == Step.COVER && r.clipWait > 0 && r.cover == null)
        if (needApp && !appVisible && now - lastOpen > 6_000 && opens < 6) {
            ThreadsAuto.note("앱이 안 열려 다시 엶 (${opens + 1}번째)")
            open(ctx, r.reportId)
        }
        if (System.currentTimeMillis() - r.stepAt > limit(r.step)) fail(ctx, "${r.step.label}이(가) 너무 오래 걸려 멈췄어요.")
    }

    private fun finish(ctx: Context) {
        run = null; release(); restoreAccount(ctx)
        ThreadsAuto.note("자동 올리기 끝: 블로그·스레드 모두 올림")
        notify(ctx, "✅ 자동 올리기 끝", "새 보고서를 블로그와 스레드에 올렸어요.")
    }

    fun fail(ctx: Context, why: String) {
        val id = run?.reportId
        run = null; release(); restoreAccount(ctx)
        ThreadsAuto.note("자동 올리기 멈춤: $why")
        val left = id?.let { MAX_TRIES - tries(ctx, it) } ?: 0
        notify(ctx, "⚠️ 자동 올리기가 멈췄어요", if (left > 0) "$why\n15분 뒤 멈춘 단계부터 다시 해 볼게요 (남은 횟수 ${left}번)." else "$why\n설정 → 새 보고서 자동 올리기 → '지금 올리기'로 다시 할 수 있어요.", id)
    }

    private fun notify(ctx: Context, title: String, text: String, reportId: String? = null) {
        runCatching { Toast.makeText(ctx, title, Toast.LENGTH_LONG).show() }
        if (!HotPostWorker.canNotify(ctx)) return
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
        nm.createNotificationChannel(android.app.NotificationChannel(ReportWorker.CHANNEL_ID, "새 보고서 알림", android.app.NotificationManager.IMPORTANCE_HIGH))
        val intent = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (reportId != null) intent.putExtra(MainActivity.EXTRA_REPORT, reportId).setData(Uri.parse("renf://auto/$reportId"))
        val open = android.app.PendingIntent.getActivity(ctx, 7401, intent, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        val n = androidx.core.app.NotificationCompat.Builder(ctx, ReportWorker.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify).setColor(0xFF2563EB.toInt())
            .setContentTitle(title).setContentText(text)
            .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open).setAutoCancel(true).build()
        try { androidx.core.app.NotificationManagerCompat.from(ctx).notify(7401, n) } catch (_: SecurityException) {}
    }
}

/** 제미나이 등에서 '공유'한 이미지를 받아 자동 올리기의 표지로 씀 (공유 목록 이름: 부동산뉴스파인더 표지) */
class CoverReceiveActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        val uri: Uri? = if (android.os.Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent?.getParcelableExtra(Intent.EXTRA_STREAM)
        val bmp = uri?.let { CoverPrompt.load(this, it) }
        when {
            bmp == null -> Toast.makeText(this, "이미지를 읽지 못했어요", Toast.LENGTH_SHORT).show()
            AutoFlow.onCover(applicationContext, bmp) -> { ThreadsAuto.note("표지 받음 (${bmp.width}×${bmp.height})"); Toast.makeText(this, "표지를 받았어요. 블로그에 올릴게요.", Toast.LENGTH_SHORT).show() }
            else -> Toast.makeText(this, "자동 올리기 중이 아니에요. 올리기 화면의 '이미지 첨부'로 넣어 주세요.", Toast.LENGTH_LONG).show()
        }
        finish()
    }
}

/** 화면이 꺼져 있을 때 자동 올리기를 시작하려고 화면을 켜고 (보안 잠금이 없으면) 잠금 화면을 넘김 */
class WakeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        @Suppress("DEPRECATION")
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        val km = getSystemService(KeyguardManager::class.java)
        if (android.os.Build.VERSION.SDK_INT >= 26 && km != null && km.isKeyguardLocked) {
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() { go() }
                override fun onDismissCancelled() { finish() }
                override fun onDismissError() { finish() }
            })
        } else go()
    }
    private fun go() { AutoFlow.waiting?.let { if (AutoFlow.run == null) AutoFlow.start(applicationContext, it) }; finish() }
}
