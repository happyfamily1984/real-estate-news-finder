package com.realestatenewsfinder.app

import android.content.Context
import android.content.Intent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.FileProvider
import java.io.File

/**
 * 화면 읽고 기록하기: 켜 두면 스레드·네이버 블로그 앱 화면이 바뀔 때마다 버튼·글칸 이름과 위치를 파일에 적음.
 * 자동 입력이 안 될 때 이 기록을 보내면 어떤 버튼을 눌러야 하는지 찾을 수 있음.
 * (접근성 서비스가 보는 두 앱만 기록. 비밀번호 칸 글자는 적지 않음)
 */
object ScreenLog {
    @Volatile var on: Boolean = false
    private var lastSig = 0
    private var lastAt = 0L
    private const val MAX_BYTES = 150_000L

    fun file(ctx: Context) = File(File(ctx.cacheDir, "export").apply { mkdirs() }, "screen-log.txt")

    fun load(ctx: Context) { on = Prefs(ctx).screenLog }
    fun set(ctx: Context, v: Boolean) { on = v; Prefs(ctx).screenLog = v; if (v) lastSig = 0 }

    fun clear(ctx: Context) { file(ctx).delete(); lastSig = 0 }
    fun size(ctx: Context) = file(ctx).takeIf { it.exists() }?.length() ?: 0L
    fun screens(ctx: Context) = runCatching { file(ctx).useLines { s -> s.count { it.startsWith("=== ") } } }.getOrDefault(0)

    /** 노드 한 줄: 종류 id '글자' {설명} [눌림·글칸·넘김·선택] 위치 */
    fun line(cls: String, id: String?, text: String?, desc: String?, hint: String?, flags: String, b: android.graphics.Rect, depth: Int): String = buildString {
        append("  ".repeat(depth.coerceAtMost(12))).append(cls.substringAfterLast('.'))
        id?.substringAfter(":id/")?.takeIf { it.isNotBlank() }?.let { append(" #").append(it) }
        text?.takeIf { it.isNotBlank() }?.let { append(" '").append(it.replace('\n', '⏎').take(80)).append("'") }
        desc?.takeIf { it.isNotBlank() && it != text }?.let { append(" {").append(it.replace('\n', '⏎').take(60)).append("}") }
        hint?.takeIf { it.isNotBlank() }?.let { append(" <").append(it.take(30)).append(">") }
        if (flags.isNotEmpty()) append(" [").append(flags).append("]")
        append(" ").append(b.left).append(',').append(b.top).append('-').append(b.right).append(',').append(b.bottom)
    }

    /** 지금 화면을 기록 (같은 화면이면 건너뜀, 0.8초에 한 번까지) */
    fun capture(ctx: Context, root: AccessibilityNodeInfo, event: String) {
        if (!on) return
        val now = System.currentTimeMillis()
        if (now - lastAt < 800) return
        val rows = ArrayList<String>(); val sigParts = StringBuilder()
        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (rows.size >= 120) return
            val b = android.graphics.Rect().also { n.getBoundsInScreen(it) }
            val pw = n.isPassword
            val text = if (pw) "(비밀번호)" else n.text?.toString()
            val flags = buildString {
                if (n.isClickable) append("눌림 "); if (n.isLongClickable) append("길게 "); if (n.isEditable) append("글칸 ")
                if (n.isScrollable) append("넘김 "); if (n.isFocused) append("커서 "); if (n.isSelected) append("선택 "); if (n.isCheckable) append(if (n.isChecked) "켬 " else "끔 ")
            }.trim()
            val hint = if (android.os.Build.VERSION.SDK_INT >= 26) n.hintText?.toString() else null
            val hasInfo = !text.isNullOrBlank() || !n.contentDescription.isNullOrBlank() || n.isEditable || n.isScrollable
            if (hasInfo) {
                rows += line(n.className?.toString().orEmpty(), n.viewIdResourceName, text, n.contentDescription?.toString(), hint, flags, b, depth)
                sigParts.append(text).append(n.contentDescription).append(flags).append(b.top / 40)
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, depth + 1) }
        }
        runCatching { walk(root, 0) }
        val sig = sigParts.toString().hashCode()
        if (sig == lastSig) return
        lastSig = sig; lastAt = now
        val f = file(ctx)
        if (f.exists() && f.length() > MAX_BYTES) f.writeText(f.readText().takeLast((MAX_BYTES / 2).toInt()))
        val time = java.time.LocalTime.now(java.time.ZoneId.of("Asia/Seoul")).withNano(0)
        f.appendText("=== $time ${root.packageName} ($event) 요소 ${rows.size}개\n" + rows.joinToString("\n") + "\n\n")
    }

    /** 채팅에 붙여 넣을 글: 머리말 + 자동 입력 기록 + 최근 화면들 (클립보드 한도 때문에 뒤에서부터 약 9만 자) */
    fun text(ctx: Context, limit: Int = 12_000, maxScreens: Int = 3): String {
        // 자동 입력 기록은 마지막 60줄만, 화면은 가장 최근 3개만 (붙여넣기 쉬운 크기)
        val log = ThreadsAuto.log.lines().filter { it.isNotBlank() }.takeLast(60).joinToString("\n").ifBlank { "없음" }
        val head = "부동산뉴스파인더 ${BuildConfig.VERSION_NAME} 화면 기록\n기기: ${android.os.Build.MODEL} (Android ${android.os.Build.VERSION.RELEASE})\n\n[자동 입력 기록]\n$log\n\n[화면 (최근 ${maxScreens}개)]\n"
        val f = file(ctx)
        val blocks = if (f.exists()) f.readText().split("\n\n").filter { it.isNotBlank() && !it.contains("요소 0개") } else emptyList()
        val kept = ArrayList<String>(); var n = head.length
        for (b in blocks.asReversed()) { if (kept.size >= maxScreens) break; val c = b.lines().joinToString("\n") { it.trimStart().let { t -> "  ".repeat(((it.length - t.length) / 2).coerceAtMost(4)) + t } }; if (n + c.length > limit) break; kept += c; n += c.length + 2 }
        return head + (if (kept.isEmpty()) "(화면 기록 없음)" else kept.asReversed().joinToString("\n\n"))
    }

    /** 기록을 복사 (채팅에 붙여넣기만 하면 됨) */
    fun copy(ctx: Context) = ThreadsKit.copy(ctx, "화면 기록", text(ctx))

    /** 기록 파일 + 자동 입력 기록을 공유 (채팅에 첨부해서 보내면 됨) */
    fun share(ctx: Context) {
        val f = file(ctx)
        val head = "부동산뉴스파인더 ${BuildConfig.VERSION_NAME} 화면 기록\n기기: ${android.os.Build.MODEL} (Android ${android.os.Build.VERSION.RELEASE})\n\n[자동 입력 기록]\n${ThreadsAuto.log.ifBlank { "없음" }}\n\n[화면]\n"
        val body = if (f.exists()) f.readText() else "(화면 기록 없음)"
        val out = File(f.parentFile, "screen-log-${System.currentTimeMillis() / 1000}.txt").apply { writeText(head + body) }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", out)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "화면 기록").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, "화면 기록 보내기").apply { if (ctx !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
    }
}
