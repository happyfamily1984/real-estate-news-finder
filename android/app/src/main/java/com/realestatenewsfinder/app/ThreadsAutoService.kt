package com.realestatenewsfinder.app

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

/** 스레드 자동 입력 작업 (내보내기 화면에서 '스레드에 올리기'를 누르면 30초 동안 유효, 한 번만 입력) */
object ThreadsAuto {
    /** comment: 본문 다음 칸('스레드에 추가')에 넣을 첫 댓글. stage 0 본문 전, 1 '스레드에 추가' 누를 차례, 2 둘째 칸에 넣을 차례 */
    class Job(val text: String, val startedAt: Long = System.currentTimeMillis(), var composeClicked: Boolean = false, val comment: String? = null, var stage: Int = 0, var addAt: Long = 0, var postAt: Long = 0, var postTries: Int = 0)

    /**
     * 계정 확인·전환 작업: 스레드가 target 계정이면 아무것도 하지 않고, 다른 계정이면 로그아웃 후 target으로 로그인.
     * files·text가 있으면 끝난 뒤 그 글을 스레드로 보냄.
     */
    class Switch(
        val target: String, val files: List<java.io.File>? = null, val text: String? = null,
        val startedAt: Long = System.currentTimeMillis(), var lastActionAt: Long = 0, var steps: Int = 0,
        var loginClicked: Boolean = false, var sawOther: Boolean = false, var misses: Int = 0,
        /** 마지막으로 무언가를 실제로 누른 시각 (0이면 아직 없음) */
        var lastOkAt: Long = 0,
        /** 로그아웃 확인을 누른 뒤 계정 목록 화면이 뜨기를 기다리는 중 */
        var loggingOut: Boolean = false,
        /** 직전 확인 때 누르려던 대상과 그 위치 (화면이 움직이는 중인지 판단) */
        var steadySig: String = "",
        /** 지금 누르려는 대상 / 마지막으로 누른 대상 (같은 것을 연달아 누르지 않게) */
        var curKey: String = "", var lastKey: String = "",
        /** 빈 화면이거나 '…하는 중' 화면 (스레드가 다시 켜지는 중) */
        var loading: Boolean = false,
        /** 로그인(계정 목록) 화면을 처음 본 시각 */
        var loginSeenAt: Long = 0,
        /** 탭이 없는 화면에서 뒤로 나간 횟수 */
        var backs: Int = 0,
    )

    @Volatile var pending: Job? = null
    @Volatile var switching: Switch? = null

    /** 다음 스레드 올리기 때 첫 댓글로 넣을 글 (start에서 한 번 쓰고 비움) */
    @Volatile var nextComment: String? = null

    fun start(text: String) { pending = Job(text, comment = nextComment?.takeIf { it.isNotBlank() }); nextComment = null }

    /** '스레드에 추가' 버튼 이름 */
    val addLabels = listOf("스레드에 추가", "Add to thread", "답글 또 달기")

    /** 스레드 앱을 열고 계정 확인·전환을 시작. 스레드를 열 수 없으면 false */
    fun startSwitch(ctx: Context, target: String, files: List<java.io.File>? = null, text: String? = null): Boolean {
        val launch = ctx.packageManager.getLaunchIntentForPackage(ThreadsKit.THREADS_PACKAGE) ?: return false
        switching = Switch(target.trim().removePrefix("@"), files, text)
        log = ""
        ctx.startActivity(launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    fun isEnabled(ctx: Context): Boolean {
        val me = ComponentName(ctx, ThreadsAutoService::class.java).flattenToString()
        val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return list.split(':').any { it.equals(me, ignoreCase = true) }
    }

    /** 화면에 보이는 글자들로 지금 어느 화면인지 판단 (테스트할 수 있게 분리) */
    enum class Screen { LOGIN, LOGOUT_DIALOG, PROFILE, SETTINGS, COMPOSE, OTHER }

    /** hasEditable: 화면에 글자 입력칸이 있는지 (글쓰기·답글 화면 판단용. 홈 화면에는 입력칸이 없음) */
    fun screenOf(labels: List<String>, hasEditable: Boolean = false): Screen {
        fun has(vararg keys: String) = labels.any { l -> keys.any { l.contains(it, ignoreCase = true) } }
        return when {
            has("로그인 또는 가입하기", "다른 프로필 사용하기", "Log in or sign up", "Use another profile") -> Screen.LOGIN
            has("로그아웃하시겠어요", "Log out of your account", "Log out of") -> Screen.LOGOUT_DIALOG
            has("프로필 편집", "Edit profile") -> Screen.PROFILE
            has("Meta 계정", "Meta account") || (has("개인정보 보호", "Privacy") && has("콘텐츠 기본 설정", "Content preferences")) -> Screen.SETTINGS
            // 글쓰기·답글 화면에 잘못 들어온 경우 (뒤로 나가야 함).
            // 홈 화면의 버튼 이름(새 스레드, 답글 등)과 헷갈리지 않도록 입력칸이 있을 때만 글쓰기 화면으로 봄
            hasEditable && (has("답글 또 달기", "스레드에 추가", "Add to thread") || labels.any { it.trim() == "게시" || it.trim().equals("Post", true) }) -> Screen.COMPOSE
            else -> Screen.OTHER
        }
    }

    fun isAccount(label: String, target: String) = label.trim().removePrefix("@").equals(target, ignoreCase = true)

    /** 마지막 계정 전환 과정 기록 (안 될 때 원인을 찾기 위한 것. 설정 화면에서 볼 수 있음) */
    @Volatile var log: String = ""
        set(v) { field = v; runCatching { logFile?.writeText(v) } }
    private var lastNote = ""
    /** 기록을 파일에도 남겨 앱이 다시 켜져도 남게 함 (자동 올리기가 밤에 돌았는지 확인용) */
    private var logFile: java.io.File? = null
    fun keepLog(ctx: android.content.Context) {
        if (logFile != null) return
        val f = java.io.File(ctx.filesDir, "auto-log.txt"); logFile = f
        if (log.isBlank()) runCatching { if (f.exists()) log = f.readText() }
    }
    fun note(line: String) {
        if (line == lastNote) return // 같은 줄이 반복되면 한 번만 남김
        lastNote = line
        val time = java.time.LocalTime.now(java.time.ZoneId.of("Asia/Seoul")).withNano(0).toString().take(5)
        log = (log + time + " " + line + "\n").takeLast(4000)
    }
}

/** 제미나이에 이미지 프롬프트 보내기: 공유 승인 → (프롬프트가 입력칸에 들어간 걸 확인) → 보내기 */
object GeminiAuto {
    const val PACKAGE = "com.google.android.apps.bard"
    val packages = setOf(PACKAGE, "com.google.android.googlequicksearchbox")
    class Job(val prompt: String, val startedAt: Long = System.currentTimeMillis(), var lastAt: Long = 0, var stage: Int = 0, var approved: Int = 0, var pasted: Boolean = false, var sentAt: Long = 0, var tries: Int = 0,
              var picked: Int = 0, var pickedAt: Long = 0,
              /** 자동 올리기: 보낸 뒤 이미지가 다 만들어질 때까지 기다렸다가 이미지를 열어 '공유' → 이 앱(표지)으로 보냄 */
              val auto: Boolean = false, var doneAt: Long = 0, var opened: Int = 0, var openedAt: Long = 0, var shares: Int = 0, var shareAt: Long = 0, var mine: Int = 0, var scrolls: Int = 0, var mores: Int = 0, var moreAt: Long = 0, var copies: Int = 0)
    /** 이미지가 아직 만들어지는 중임을 뜻하는 말 */
    val busyWords = listOf("생성 중", "만드는 중", "생성하는 중", "대답 생성 중지", "응답 중지", "Stop response", "Generating", "사고하는 중")
    val shareWords = listOf("공유", "공유하기", "이미지 공유", "Share", "Share image")
    val moreWords = listOf("더보기", "옵션 더보기", "더 보기", "More", "More options", "메뉴")
    /** 공유 목록에서 이 앱(표지 받기) 이름 */
    const val MY_TARGET = "부동산뉴스파인더 표지"
    /** 앱 고르는 창(공유 시트)에서 누를 이름 */
    fun isGeminiLabel(l: String) = l.trim().let { it.equals("Gemini", true) || it.startsWith("Gemini", true) && it.length <= 20 }
    /** 공유 시트 화면에 흔히 보이는 말 (런처 등 다른 화면에서 'Gemini' 아이콘을 잘못 누르지 않게) */
    /** 제미나이 '공유하시겠습니까?' 확인 창의 글 */
    val dialogHints = listOf("공유하시겠습니까", "자동으로 추가", "Share with Gemini", "added automatically", "공유할까요")
    val sheetHints = listOf("공유", "보낼 앱", "Share", "다음으로", "앱 선택", "Nearby", "Quick Share", "링크 복사", "복사")
    @Volatile var pending: Job? = null
    fun start(prompt: String, auto: Boolean = false) { pending = Job(prompt, auto = auto); if (!auto) ThreadsAuto.log = ""; ThreadsAuto.note("제미나이 자동 보내기 시작" + if (auto) " (표지 받기까지)" else "") }
    /** 공유를 허락하는 버튼 이름 (정확히 같을 때만) */
    val approveLabels = listOf("공유 승인", "승인", "공유", "공유하기", "허용", "계속", "동의", "확인", "Share", "Allow", "Continue", "Approve", "OK")
    /** 보내기 버튼 이름 (일부만 같아도 됨) */
    val sendLabels = listOf("보내기", "전송", "제출", "Send", "Submit")
}

/** 새 실거래 알림을 누르면: 카카오톡 공유 화면에서 오픈톡 방을 골라 보내고 홈으로 */
object KakaoAuto {
    const val PACKAGE = "com.kakao.talk"
    /** 올릴 방 이름 (방 소개 글에도 '평촌역·관양동 … 정보방'이 있어서 '시세 정보방'까지 맞춤) */
    const val ROOM = "평촌역·관양동 아파트·오피스텔 시세 정보방"
    const val SEARCH = "평촌역"
    fun isRoom(label: String) = label.contains(ROOM)
    /** 보내기 버튼: '보내기', '1 보내기', '확인 1' 꼴 */
    private val confirmRe = Regex("^(\\d+\\s*)?(보내기|전송|확인)(\\s*\\(?\\d+\\)?)?$")
    fun isConfirm(label: String) = confirmRe.matches(label.trim())
    class Job(val text: String, val startedAt: Long = System.currentTimeMillis(), var lastAt: Long = 0, var stage: Int = 0, var pickedAt: Long = 0, var picks: Int = 0,
              var searched: Int = 0, var scrolls: Int = 0, var okAt: Long = 0, var oks: Int = 0, var goneAt: Long = 0, var tries: Int = 0,
              /** 사진과 함께 보낼 때: 공유 화면 아래 '메시지' 칸에 글을 넣어 같이 보냄 */
              val withMessage: Boolean = false, var messaged: Int = 0)
    @Volatile var pending: Job? = null
    fun start(text: String, withMessage: Boolean = false) { pending = Job(text, withMessage = withMessage); ThreadsAuto.log = ""; ThreadsAuto.note("오픈톡 자동 보내기 시작" + if (withMessage) " (사진 + 글)" else "") }
}

/** 네이버 블로그 글쓰기 화면에 제목·본문 넣기 ('블로그에 올리기'를 누르면 40초 동안 유효, 한 번만 입력) */
object BlogAuto {
    const val PACKAGE = "com.nhn.android.blog"
    class Job(
        val title: String, val body: String, val startedAt: Long = System.currentTimeMillis(),
        var titleDone: Boolean = false, var titleTries: Int = 0, var titleClicked: Boolean = false, var titleUps: Int = 0,
        var bodyTries: Int = 0, var bodyClicked: Boolean = false, var stage: Int = 0, var scrolls: Int = 0, var linkStage: Int = 0, var linkTries: Int = 0, var entered: Boolean = false, var okRect: android.graphics.Rect? = null, var okTries: Int = 0, var pubTries: Int = 0, var lastAt: Long = 0, var logged: Boolean = false, var asked: Boolean = false,
        /** 제목 칸의 위치·id: 제목을 넣은 뒤 그 칸이 '제목'으로 안 보여도 본문을 거기에 넣지 않게 기억해 둠 */
        var titleRect: android.graphics.Rect? = null, var titleId: String? = null,
        /** 예전 글이 열려 있었을 때: 취소 → 저장 안 함 → 처음 화면 → 다시 올리기 (한 번만) */
        var waitNoteAt: Long = 0, var relaunches: Int = 0, var relaunchAt: Long = 0,
        var oldChecked: Boolean = false, var discard: Int = 0, var discardAt: Long = 0, var discardTries: Int = 0, val retried: Boolean = false,
    )
    /** 블로그 글쓰기를 다시 여는 방법 (사진·글 그대로) — 예전 글이 열려 있었을 때 씀 */
    @Volatile var resend: (() -> Unit)? = null
    /** 뒤에 켜져 있는 블로그 앱을 닫음 (앞에 떠 있으면 닫히지 않음) */
    fun killApp(ctx: android.content.Context) { runCatching { (ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).killBackgroundProcesses(PACKAGE) } }
    @Volatile var pending: Job? = null
    fun start(title: String, body: String) { pending = Job(title.trim(), body); ThreadsAuto.log = ""; ThreadsAuto.note("블로그 자동 입력 시작") }

    /** 입력칸이 제목 칸인지: 안내 글자(또는 비어 있을 때 보이는 글자)가 '제목' */
    /** 본문에 든 오픈톡 주소 (링크로 바꿀 대상) */
    fun linkUrl(body: String): String? = Regex("https://open\\.kakao\\.com/o/[A-Za-z0-9]+").find(body)?.value

    fun isTitleField(hint: String, text: String, showingHint: Boolean) = hint.trim() == "제목" || (showingHint && text.trim() == "제목") || hint.contains("제목을")
}

/**
 * 스레드 앱 화면에서만 동작하는 접근성 서비스.
 * - 계정 확인·전환: 올릴 계정이 아니면 로그아웃하고 저장된 계정 목록에서 올릴 계정을 선택 (설정에서 켠 경우)
 * - 글쓰기 화면이 아니면 '새 스레드/만들기' 버튼을 눌러 글쓰기 화면을 엶
 * - 본문 입력칸에 본문을 한 번 붙여넣음
 * - 스레드는 본문(과 첫 댓글)을 넣은 뒤 게시를 누르고 홈 화면으로 나감. 블로그는 본문·링크를 넣은 뒤 등록을 누르고 홈 화면으로 나감
 */
class ThreadsAutoService : AccessibilityService() {
    private val composeLabels = listOf("새 스레드", "새로운 스레드", "만들기", "작성", "New thread", "Create", "Compose")

    // 화면이 멈춰 있으면 접근성 알림이 오지 않아 다음 동작으로 못 넘어감 → 계정 전환 중에는 0.25초마다 직접 화면을 확인
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            runCatching { AutoFlow.tick(this@ThreadsAutoService) }
            runCatching { keepScreen(AutoFlow.run != null) }
            ThreadsAuto.switching?.let { runCatching { runSwitch(it) } }
            BlogAuto.pending?.let { runCatching { runBlog(it) } }
            if (!onPostApp()) GeminiAuto.pending?.let { runCatching { runGemini(it) } }
            KakaoAuto.pending?.let { runCatching { runKakao(it) } }
            ThreadsAuto.pending?.takeIf { it.stage >= 3 }?.let { runCatching { runPost(it) } }
            handler.postDelayed(this, 250)
        }
    }

    override fun onServiceConnected() {
        ScreenLog.load(this)
        ThreadsAuto.keepLog(applicationContext)
        super.onServiceConnected()
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 250)
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }

    // 자동 올리기 중에는 화면이 꺼지지 않게: 접근성 겹침 창(1×1, 보이지 않음)에 '화면 켜 두기'를 걸어 둠
    // (잠금 화면이 되면 제미나이 이미지를 기다리는 동안 아무것도 누를 수 없음)
    private var awake: android.view.View? = null
    private fun keepScreen(on: Boolean) {
        val wm = getSystemService(android.view.WindowManager::class.java) ?: return
        if (on && awake == null) {
            val v = android.view.View(this).apply { keepScreenOn = true }
            val lp = android.view.WindowManager.LayoutParams(1, 1, android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                android.graphics.PixelFormat.TRANSLUCENT).apply { gravity = android.view.Gravity.TOP or android.view.Gravity.START }
            if (runCatching { wm.addView(v, lp) }.isSuccess) { awake = v; ThreadsAuto.note("화면 켜 두기 시작") }
        } else if (!on && awake != null) {
            runCatching { wm.removeView(awake) }; awake = null
        }
    }

    private fun onPostApp() = rootInActiveWindow?.packageName?.toString().let { it == ThreadsKit.THREADS_PACKAGE || it == BlogAuto.PACKAGE }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (ScreenLog.on) runCatching { rootInActiveWindow?.let { ScreenLog.capture(this, it, if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) "새 화면" else "바뀜") } }
        ThreadsAuto.switching?.let { runSwitch(it); return }
        BlogAuto.pending?.let { runCatching { runBlog(it) }; return }
        // 스레드·블로그 화면에서는 제미나이 일이 남아 있어도 막지 않음 (남은 제미나이 일 때문에 스레드 게시가 멈추던 문제)
        if (!onPostApp()) GeminiAuto.pending?.let { runCatching { runGemini(it) }; return }
        KakaoAuto.pending?.let { runCatching { runKakao(it) }; return }
        val job = ThreadsAuto.pending ?: return
        val elapsed = System.currentTimeMillis() - job.startedAt
        if (job.stage >= 3) { runPost(job); return }
        if (elapsed > (if (job.stage > 0) 45_000 else 30_000)) {
            ThreadsAuto.pending = null
            ThreadsAuto.note(if (job.stage > 0) "끝: 첫 댓글 칸을 못 찾음" else "끝: 30초 안에 스레드 글쓰기 칸을 찾지 못함")
            if (job.stage > 0) { job.comment?.let { ThreadsKit.copy(this, "첫 댓글", it) }; Toast.makeText(this, "첫 댓글 칸을 못 찾았어요. 링크 문구를 복사해 뒀으니 '스레드에 추가'에 붙여 주세요.", Toast.LENGTH_LONG).show() }
            return
        }
        val root = rootInActiveWindow ?: return
        if (root.packageName != ThreadsKit.THREADS_PACKAGE) return

        // 첫 댓글: 본문을 넣은 뒤 '스레드에 추가'를 눌러 둘째 칸을 열고 링크 문구를 넣음 (그다음 게시까지 자동)
        if (job.stage == 1) {
            val btn = find(root) { n -> val l = label(n).trim(); l.isNotEmpty() && ThreadsAuto.addLabels.any { l.equals(it, true) || l.startsWith(it, true) } }
            var t = btn; while (t != null && !t.isClickable) t = t.parent
            if (t?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) { job.stage = 2; job.addAt = System.currentTimeMillis(); ThreadsAuto.note("스레드에 추가 → 누름") }
            return
        }
        if (job.stage == 2) {
            val edits = all(root).filter { it.isEditable }
            val second = edits.drop(1).lastOrNull { it.isShowingHintText || it.text.isNullOrBlank() } ?: return
            val c = job.comment.orEmpty()
            second.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            ThreadsKit.copy(this, "첫 댓글", c)
            val ok = setText(second, c) || second.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            ThreadsAuto.note("첫 댓글 넣기 → ${if (ok) "됨" else "실패"}")
            if (ok) { startPost(job); return }
            ThreadsAuto.pending = null
            Toast.makeText(this, "첫 댓글을 못 넣었어요. 복사해 뒀으니 붙여 주세요.", Toast.LENGTH_LONG).show()
            return
        }

        val input = find(root) { it.isEditable }
        if (input != null) {
            // 딱 한 번만 넣음. 계속 다시 넣으면 사용자가 고친 내용·줄바꿈이 덮어써져서 수정이 안 먹는 것처럼 보임
            ThreadsAuto.pending = null
            val current = if (input.isShowingHintText) "" else input.text?.toString().orEmpty()
            if (current.contains(job.text.take(15))) { // 스레드가 이미 본문을 받아 넣은 경우
                // 글만 공유하면 스레드가 줄바꿈을 빼고 넣음 → 전체를 골라 줄바꿈 있는 본문으로 다시 붙여넣기
                if (job.text.contains('\n') && !current.contains('\n')) {
                    ThreadsKit.copy(this, "본문", job.text)
                    input.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    input.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, current.length)
                    })
                    val ok = input.performAction(AccessibilityNodeInfo.ACTION_PASTE) || setText(input, job.text)
                    ThreadsAuto.note("줄바꿈 살려 다시 넣기 → ${if (ok) "됨" else "실패"}")
                }
                if (job.comment != null) { job.stage = 1; ThreadsAuto.pending = job } else startPost(job)
                return
            }
            input.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            ThreadsAuto.note("글쓰기 칸 찾음 (${elapsed / 100 / 10.0}초, 사진 ${all(root).count { it.className?.toString()?.contains("Image") == true }}개 요소)")
            // 붙여넣기로 입력 (본문은 올리기 직전에 클립보드에 복사해 둠).
            // 글자를 강제로 바꿔 넣는 방식(SET_TEXT)은 스레드 입력창 내부 상태와 어긋나 이후 줄바꿈·수정이 꼬일 수 있음
            val ok = input.performAction(AccessibilityNodeInfo.ACTION_PASTE) || run {
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, if (current.isBlank()) job.text else current + "\n" + job.text)
                }
                input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            }
            ThreadsAuto.note("본문 넣기 → ${if (ok) "됨" else "실패"}")
            if (ok && job.comment != null) { job.stage = 1; ThreadsAuto.pending = job; return }
            if (ok) startPost(job)
            return
        }
        // 글쓰기 화면이 아직 아니면 (공유로 바로 안 열렸을 때) 새 글 버튼을 한 번 누름
        if (!job.composeClicked && elapsed > 2500) {
            val btn = find(root) { n ->
                val label = (n.contentDescription ?: n.text)?.toString().orEmpty()
                label.isNotEmpty() && composeLabels.any { label.equals(it, true) || label.startsWith(it, true) }
            }
            var target = btn
            while (target != null && !target.isClickable) target = target.parent
            if (target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) job.composeClicked = true
            ThreadsAuto.note("글쓰기 화면이 안 열려서 새 스레드 버튼 → ${if (job.composeClicked) "누름" else "없음"} (사진은 안 붙음)")
        }
    }

    // ---------- 네이버 블로그: 제목 · 본문 넣기 ----------

    private fun setText(n: AccessibilityNodeInfo, text: String): Boolean {
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) })
    }

    /** 제목을 클립보드에 잠깐 넣고 붙여넣기. 끝나면 본문을 다시 복사해 둠 (본문 붙여넣기 안내가 맞도록) */
    private fun pasteTitle(n: AccessibilityNodeInfo, job: BlogAuto.Job): Boolean {
        val cm = getSystemService(android.content.ClipboardManager::class.java)
        cm.setPrimaryClip(android.content.ClipData.newPlainText("제목", job.title))
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val ok = n.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        cm.setPrimaryClip(android.content.ClipData.newPlainText("본문", job.body))
        return ok
    }

    private fun hintOf(n: AccessibilityNodeInfo) = (if (android.os.Build.VERSION.SDK_INT >= 26) n.hintText?.toString() else null).orEmpty()

    /**
     * 한 번에 한 동작씩: ① 제목 칸에 제목 넣기 ② 본문 칸에 본문 넣기 (본문 칸이 없으면 '텍스트' 버튼을 한 번 눌러 만듦).
     * '위치 추가'나 '등록'은 누르지 않음. 못 넣으면 그만두고 붙여넣기 안내 (본문은 복사돼 있음).
     */
    private fun runBlog(job: BlogAuto.Job) {
        val now = System.currentTimeMillis()
        fun end(message: String) { BlogAuto.pending = null; ThreadsAuto.note("끝: $message"); Toast.makeText(this, message, Toast.LENGTH_LONG).show(); UploadLog.finished(applicationContext, message == "블로그에 등록했어요."); AutoFlow.blogDone(this, message == "블로그에 등록했어요.", message) }
        if (now - maxOf(job.startedAt, job.relaunchAt) > (if (job.linkStage > 0) 150_000 else 75_000)) { end("블로그에 글을 넣지 못했어요. 본문은 복사돼 있으니 붙여넣기 해주세요."); return }
        if (now - job.lastAt < 700) return
        // 블로그 앱 창을 직접 찾음 (위에 다른 창이 잠깐 떠 있어도 됨)
        val active = rootInActiveWindow
        val root = active?.takeIf { it.packageName == BlogAuto.PACKAGE }
            ?: runCatching { windows.mapNotNull { it.root }.firstOrNull { it.packageName == BlogAuto.PACKAGE } }.getOrNull()
        if (root == null) {
            // 블로그 앱이 안 떠 있음 → 무엇이 떠 있는지 기록하고, 블로그 글쓰기를 다시 엶 (최대 2번)
            if (now - job.waitNoteAt > 10_000) { job.waitNoteAt = now; ThreadsAuto.note("  블로그 앱이 안 보임 (앞 화면: ${active?.packageName ?: "못 읽음(화면 꺼짐·잠금?)"})") }
            if (now - job.startedAt > 12_000 && job.relaunches < 2 && now - job.relaunchAt > 15_000 && BlogAuto.resend != null) {
                job.relaunches++; job.relaunchAt = now; ThreadsAuto.note("블로그 앱 닫고 글쓰기 다시 열기 (${job.relaunches}번째)"); BlogAuto.killApp(applicationContext); handler.postDelayed({ BlogAuto.resend?.invoke() }, 1_200)
            }
            return
        }
        val nodes = all(root)
        val edits = nodes.filter { it.isEditable }
        if (job.linkStage > 0) { job.lastAt = now; runLink(job, nodes, edits, ::end); return }
        if (job.discard > 0) { runOldDraft(job, nodes, edits, now, ::end); return }
        // 글쓰기 화면인지: 위쪽 '등록'(write.editor.publish)이나 아래 도구 줄이 보이면 글쓰기 화면.
        // (사진이 많아 제목·본문 칸이 둘 다 화면 밖이면 입력칸이 하나도 안 보임 → 그래도 아래로 넘겨야 함)
        val inEditor = nodes.any { isId(it, "write.editor.publish") || label(it).trim() == "사진, 동영상, 버튼" }
        if (!inEditor && edits.isEmpty() && nodes.none { label(it).trim() == "제목" }) {
            // 쓰던 글이 있다고 묻는 창이 뜨면 새 글로 시작 (창의 글자는 기록에 남김)
            val labels = nodes.map { label(it).trim() }.filter { it.isNotEmpty() }
            if (!job.asked && labels.any { it.contains("작성 중") || it.contains("작성중") || it.contains("작성하던") || it.contains("임시저장") || it.contains("이어서") || it.contains("이어 쓰") }) {
                job.asked = true; job.lastAt = now
                ThreadsAuto.note("  묻는 창: " + labels.distinct().take(12).joinToString(" | ") { it.take(16) })
                val fresh = nodes.firstOrNull { n -> label(n).trim().let { it == "새로 작성" || it == "새로작성" || it == "새 글 작성" || it == "새글 작성" || it == "새로 쓰기" || it == "새로쓰기" } }
                    // '앱에서 작성하던 글이 있습니다. 이어 쓰시겠습니까? [취소] [이어쓰기]' → 취소(새 글로)
                    ?: nodes.firstOrNull { n -> label(n).trim() == "취소" && n.isEnabled }
                val pr = fresh != null && (click(fresh) || touch(fresh)); ThreadsAuto.note("새로 작성(${fresh?.let { label(it).trim() } ?: ""}) → ${if (pr) "누름" else "없음"}"); if (!pr) job.asked = false
            }
            // 블로그 홈 화면(이웃새글·기록을 시작해 보세요)에 머물러 있으면 글쓰기를 다시 엶 (앱이 막 켜질 때 공유를 놓치는 일이 있음)
            if (now - maxOf(job.startedAt, job.relaunchAt) > 8_000 && job.relaunches < 3 && BlogAuto.resend != null) {
                // 앞에 떠 있는 블로그 앱은 공유를 다시 받지 못함 → 홈으로 나가 블로그 앱을 닫고, 6초 뒤(홈 직후 앱 열기 막힘) 다시 공유
                job.relaunches++; job.relaunchAt = now + 6_000; job.asked = false
                ThreadsAuto.note("블로그 홈에 머묾 → 블로그 앱 닫고 다시 열기 (${job.relaunches}번째)")
                performGlobalAction(GLOBAL_ACTION_HOME)
                handler.postDelayed({ BlogAuto.killApp(applicationContext) }, 1_500)
                handler.postDelayed({ BlogAuto.resend?.invoke() }, 6_000)
                return
            }
            if (now - job.waitNoteAt > 10_000) { job.waitNoteAt = now; ThreadsAuto.note("  글쓰기 화면 기다림: " + labels.distinct().take(10).joinToString(" | ") { it.take(12) }) }
            return // 아직 글쓰기 화면이 아님
        }
        job.lastAt = now
        if (!job.logged) {
            job.logged = true
            ThreadsAuto.note("  입력칸 ${edits.size}개: " + edits.take(6).joinToString(" | ") { "힌트[${hintOf(it).take(10)}] 글[${it.text?.toString().orEmpty().take(10)}]${if (it.isShowingHintText) "h" else ""} ${it.className?.toString()?.substringAfterLast('.')}" })
            ThreadsAuto.note("  보이는 글자: " + nodes.map { label(it) }.filter { it.isNotEmpty() }.distinct().take(25).joinToString(" | ") { it.take(12) })
        }
        // 예전에 쓰던 글이 열려 있으면(제목·본문에 우리 글이 아닌 글자): 취소 → 저장 안 함 → 처음 화면에서 다시 올리기
        if (runOldDraft(job, nodes, edits, now, ::end)) return
        // 제목 칸 알아보기: 안내 글자, 넣은 제목과 같은 글자, 처음에 기억해 둔 위치·id, 그리고 화면의 맨 위 입력칸(사진보다 위)
        val topEdit = edits.minByOrNull { bounds(it).top }
        fun isTitle(n: AccessibilityNodeInfo): Boolean {
            // 네이버 블로그 편집기의 제목 칸 id (안내 글자 '제목'은 따로 있는 0크기 글자라 칸에서 안 보임)
            if (n.viewIdResourceName?.endsWith("document_title") == true) return true
            if (BlogAuto.isTitleField(hintOf(n), n.text?.toString().orEmpty(), n.isShowingHintText) || n.text?.toString() == job.title) return true
            val b = bounds(n)
            if (job.titleRect?.let { Math.abs(it.top - b.top) < 12 && Math.abs(it.left - b.left) < 12 } == true) return true
            if (job.titleId != null && n.viewIdResourceName == job.titleId) return true
            // 제목 칸을 찾았던 적이 없으면, 맨 위 입력칸은 제목 칸으로 보고 본문을 넣지 않음
            return job.titleRect == null && job.titleId == null && topEdit != null && edits.size > 1 && Math.abs(bounds(topEdit).top - b.top) < 12
        }
        fun remember(n: AccessibilityNodeInfo) { job.titleRect = bounds(n); job.titleId = n.viewIdResourceName }
        if (!job.titleDone) {
            if (job.title.isBlank()) { job.titleDone = true; return }
            val t = edits.firstOrNull { isTitle(it) }
            if (t != null) {
                remember(t)
                // 글자 넣기가 안 먹는 편집기면 제목을 잠깐 복사해 붙여넣고, 다시 본문을 복사해 둠
                val ok = setText(t, job.title) || pasteTitle(t, job)
                ThreadsAuto.note("제목 넣기 → ${if (ok) "됨" else "실패"}")
                if (ok || ++job.titleTries >= 3) job.titleDone = true
            } else if (job.titleUps < 8 && nodes.none { label(it).trim() == "제목" }) {
                // 사진이 많으면 화면이 아래로 내려가 있어 제목 칸이 안 보임 → 맨 위로 올림
                val sc = nodes.filter { it.isScrollable }.maxByOrNull { bounds(it).let { b -> b.width().toLong() * b.height() } }
                val ok = sc?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) == true
                job.titleUps = if (ok) job.titleUps + 1 else 8
                if (job.titleUps == 1 || !ok) ThreadsAuto.note("제목 칸 찾으러 위로 올리기 → ${if (ok) "됨" else "끝"}")
            } else if (!job.titleClicked) {
                // 제목 칸이 입력칸으로 안 보이면 '제목' 글자 자리를 한 번 눌러 입력칸을 엶
                job.titleClicked = true
                ThreadsAuto.note("제목 자리 누르기 → ${if (tapTitleArea(nodes)) "누름" else "없음"}")
            } else {
                // 눌렀는데도 입력칸으로 안 잡히면 커서가 놓인 자리(제목 칸)에 붙여넣기
                val f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (f == null && job.titleTries < 2) { job.titleTries++; ThreadsAuto.note("커서 없음 → 제목 자리 다시 누르기 ${if (tapTitleArea(nodes)) "누름" else "없음"}"); return }
                f?.let { remember(it) }
                val ok = f != null && (setText(f, job.title) || pasteTitle(f, job))
                ThreadsAuto.note("커서 자리에 제목 넣기(${f?.className?.toString()?.substringAfterLast('.') ?: "커서 없음"}) → ${if (ok) "됨" else "실패"}")
                if (ok) job.titleDone = true
                else if (++job.titleTries >= 4) { job.titleDone = true; ThreadsAuto.note("제목 칸을 찾지 못함"); Toast.makeText(this, "제목은 직접 넣어 주세요. 앱의 '제목 복사'를 쓰면 돼요.", Toast.LENGTH_LONG).show() }
            }
            return
        }
        val body = edits.firstOrNull { !isTitle(it) }
        if (body != null) {
            val current = if (body.isShowingHintText) "" else body.text?.toString().orEmpty()
            if (current.contains(job.body.take(15))) { bodyDone(job, ::end); return }
            // 링크가 있으면 붙여넣기 먼저 (복사본에 하이퍼링크가 담겨 있음). 글자 바꿔 넣기는 링크가 그냥 글자가 됨
            val hasLink = job.body.contains("http")
            val ok = if (hasLink && current.isBlank()) body.performAction(AccessibilityNodeInfo.ACTION_PASTE) || setText(body, job.body)
                else setText(body, if (current.isBlank()) job.body else current + "\n" + job.body) || body.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            ThreadsAuto.note("본문 넣기 → ${if (ok) "됨" else "실패"}")
            if (ok) bodyDone(job, ::end)
            else if (++job.bodyTries >= 3) end("본문 칸에 넣지 못했어요. 본문은 복사돼 있으니 붙여넣기 해주세요.")
            return
        }
        // 본문 칸이 입력칸으로 안 잡히는 경우(블로그 편집기): 커서가 놓인 곳(제목 칸이 아닌 곳)에 붙여넣기. 본문은 복사돼 있음
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null && !isTitle(focused) && (focused.isEditable || focused.className?.toString()?.contains("EditText") == true)) {
            val ok = focused.performAction(AccessibilityNodeInfo.ACTION_PASTE) || setText(focused, job.body)
            ThreadsAuto.note("커서 자리(${focused.className?.toString()?.substringAfterLast('.')})에 붙여넣기 → ${if (ok) "됨" else "실패"}")
            if (ok) { bodyDone(job, ::end); return }
            if (++job.bodyTries >= 5) {
                ThreadsAuto.note("  화면 요소: " + nodes.mapNotNull { it.className?.toString()?.substringAfterLast('.') }.groupingBy { it }.eachCount().entries.joinToString(" ") { "${it.key}×${it.value}" }.take(400))
                end("본문을 넣지 못했어요. 커서 자리를 길게 눌러 붙여넣기 해주세요.")
            }
            return
        }
        // 본문 자리에 커서가 없음 (사진만 있고 글 칸이 아직 없음) → 한 번에 한 가지씩 시도해서 사진 아래에 커서를 놓음
        val win = bounds(root).takeIf { it.height() > 0 } ?: resources.displayMetrics.let { android.graphics.Rect(0, 0, it.widthPixels, it.heightPixels) }
        // ③ 사진이 많으면 글 칸이 한참 아래 → 더 안 내려갈 때까지(최대 25번) 넘긴 뒤 다음 단계로
        if (job.stage == 2) {
            val sc = nodes.filter { it.isScrollable }.maxByOrNull { bounds(it).let { b -> b.width().toLong() * b.height() } }
            val ok = sc?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == true
            job.scrolls++
            if (job.scrolls == 1 || !ok || job.scrolls % 5 == 0) ThreadsAuto.note("아래로 넘기기 ${job.scrolls}번 → ${if (ok) "됨" else "끝"}")
            if (!ok || job.scrolls >= 25) job.stage = 5
            return
        }
        when (job.stage++) {
            0 -> {
                // ① 제목 칸에서 '다음/엔터' → 본문으로 넘어감
                val t = edits.firstOrNull { isTitle(it) }
                val ok = t != null && android.os.Build.VERSION.SDK_INT >= 30 && t.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                ThreadsAuto.note("제목 칸에서 엔터 → ${if (ok) "됨" else "안 됨"}")
            }
            1 -> {
                // ② 아래 도구 줄의 글자(T) 버튼: 이름으로 찾고, 없으면 도구 줄(화면 맨 아래 띠)의 왼쪽에서 두 번째 버튼
                val bar = nodes.filter { n -> val bb = bounds(n); n.isClickable && bb.height() > 0 && bb.top > win.top + win.height() * 0.85f && bb.width() < win.width() * 0.3f }.sortedBy { bounds(it).left }
                ThreadsAuto.note("  도구 줄: " + bar.take(8).joinToString(" | ") { "${label(it).take(8)}@${bounds(it).centerX() * 100 / win.width().coerceAtLeast(1)}%" })
                val btn = nodes.firstOrNull { n -> label(n).trim().let { it == "텍스트" || it == "텍스트 추가" || it == "글" || it == "글쓰기" || it.equals("Text", true) } } ?: bar.getOrNull(1)
                ThreadsAuto.note("글자 버튼 → ${if (btn != null && click(btn)) "누름" else "없음"}")
            }
            5 -> {
                // ④ 도구 줄 바로 위 빈 자리를 눌러 커서를 놓음 ('등록'·'위치 추가'와는 먼 곳)
                val barTop = nodes.filter { label(it).trim() == "저장" }.maxOfOrNull { bounds(it).top } ?: (win.bottom - (win.height() * 0.07f).toInt())
                val y = barTop - win.height() * 0.035f
                ThreadsAuto.note("사진 아래 빈 자리 누르기(y ${(y * 100 / win.height()).toInt()}%) → ${if (tapAt(win.exactCenterX(), y)) "누름" else "실패"}")
            }
            6, 7, 8 -> {} // 커서가 놓이기를 기다림
            else -> {
                ThreadsAuto.note("  화면 요소: " + nodes.mapNotNull { it.className?.toString()?.substringAfterLast('.') }.groupingBy { it }.eachCount().entries.joinToString(" ") { "${it.key}×${it.value}" }.take(400))
                end("본문 칸을 찾지 못했어요. 사진 아래를 누르고 붙여넣기 해주세요.")
            }
        }
    }

    private fun runOldDraft(job: BlogAuto.Job, nodes: List<AccessibilityNodeInfo>, edits: List<AccessibilityNodeInfo>, now: Long, end: (String) -> Unit): Boolean {
        if (job.discard == 0) {
            if (job.oldChecked || job.titleDone) return false
            job.oldChecked = true
            val mine = job.body.trim().take(15)
            // 본문 칸은 입력칸으로 안 잡히는 때가 많아 글쓰기 영역(document_view) 안의 글자도 봄
            val doc = nodes.firstOrNull { isId(it, "document_view") }?.let { bounds(it) }
            val skip = setOf("제목", "위치 추가", "대표", "사진 설명을 입력하세요.", "사진 설명을 입력하세요")
            val docTexts = if (doc == null) emptyList() else nodes.filter { n -> !n.isEditable && n.text != null && bounds(n).let { b -> b.height() > 0 && doc.contains(b.centerX(), b.centerY()) } }
                .map { it.text.toString().trim() }.filter { it.length >= 2 && it !in skip }
            val foreign = (edits.map { if (it.isShowingHintText) "" else it.text?.toString().orEmpty().trim() } + docTexts)
                .filter { it.isNotEmpty() && it != "제목" }
                .firstOrNull { t -> t != job.title && !(mine.isNotEmpty() && t.contains(mine)) && !job.title.startsWith(t) }
            if (foreign == null) return false
            if (job.retried || BlogAuto.resend == null) { ThreadsAuto.note("  예전 글이 열려 있음('${foreign.take(12)}') → 다시 하기 못 함, 그대로 진행"); return false }
            ThreadsAuto.note("예전 글이 열려 있음('${foreign.take(12)}') → 취소하고 다시 올림")
            job.discard = 1
        }
        if (now - job.discardAt < 1_000) return true
        job.discardAt = now
        if (++job.discardTries > 15) { end("예전 글을 닫지 못했어요. 블로그 글쓰기를 닫고 다시 올려 주세요."); return true }
        val inEditor = nodes.any { isId(it, "write.editor.publish") || label(it).trim() == "사진, 동영상, 버튼" }
        when (job.discard) {
            1 -> { // 왼쪽 위 '취소'
                val c = nodes.filter { label(it).trim() == "취소" }.minByOrNull { bounds(it).top }
                if (c != null) { val r = click(c) || touch(c); ThreadsAuto.note("취소 → ${if (r) "누름" else "실패"}"); if (r) job.discard = 2 }
            }
            2 -> { // '저장 안 함' (창이 안 뜨고 바로 닫히면 다음으로)
                val no = nodes.firstOrNull { label(it).trim().replace(" ", "").let { l -> l == "작성취소" || l == "저장안함" || l == "저장하지않음" || l == "저장안하기" || l == "삭제" } }
                if (no != null) { val r = click(no) || touch(no); ThreadsAuto.note("저장 안 함 → ${if (r) "누름" else "실패"}"); if (r) job.discard = 3 }
                else if (!inEditor) job.discard = 3
            }
            else -> { // 글쓰기 화면이 닫히면 처음부터 다시 올림
                if (inEditor) return true
                ThreadsAuto.note("처음 화면 → 다시 올리기")
                BlogAuto.pending = BlogAuto.Job(job.title, job.body, retried = true)
                BlogAuto.resend?.invoke()
            }
        }
        return true
    }

    /** 본문을 넣은 뒤: 오픈톡 주소가 있으면 그 글자를 링크로 바꾸는 단계로, 없으면 끝 */
    private fun bodyDone(job: BlogAuto.Job, end: (String) -> Unit) {
        if (BlogAuto.linkUrl(job.body) != null) { job.linkStage = 1; job.lastAt = System.currentTimeMillis(); ThreadsAuto.note("링크 걸기 시작") }
        else { job.linkStage = PUBLISH; job.lastAt = System.currentTimeMillis() }
    }

    private val PUBLISH = 20
    /** 버튼 자리를 손가락처럼 직접 터치 */
    /** 제목 자리 누르기: '제목' 글자가 보이면 그 자리, 아니면 위쪽 막대('취소')와 '위치 추가' 사이 가운데를 손가락처럼 누름 */
    private fun tapTitleArea(nodes: List<AccessibilityNodeInfo>): Boolean {
        val lbl = nodes.firstOrNull { label(it).trim() == "제목" && bounds(it).let { b -> b.width() > 0 && b.height() > 0 } }
        if (lbl != null) return touch(lbl) || press(lbl)
        val h = resources.displayMetrics.heightPixels; val w = resources.displayMetrics.widthPixels
        val bar = nodes.filter { label(it).trim() == "취소" }.map { bounds(it) }.filter { it.top < h / 6 }.minByOrNull { it.top }?.bottom ?: (h * 0.07f).toInt()
        val loc = nodes.firstOrNull { label(it).trim() == "위치 추가" }?.let { bounds(it).top }?.takeIf { it > bar } ?: (bar + h * 0.1f).toInt()
        return tapAt(w * 0.35f, (bar + loc) / 2f)
    }

    private fun touch(n: AccessibilityNodeInfo): Boolean { val b = bounds(n); return b.width() > 0 && b.height() > 0 && tapAt(b.exactCenterX(), b.exactCenterY()) }
    private fun isId(n: AccessibilityNodeInfo, id: String) = n.viewIdResourceName?.endsWith(id) == true

    /**
     * 본문 속 오픈톡 주소를 하이퍼링크로: ① 주소 글자 선택 ② 아래 도구 줄 '더보기' ③ '링크' ④ 주소 칸에 주소 ⑤ '확인'.
     * (화면 기록으로 확인한 네이버 블로그 편집기 버튼 이름 기준)
     */
    private fun runLink(job: BlogAuto.Job, nodes: List<AccessibilityNodeInfo>, edits: List<AccessibilityNodeInfo>, end: (String) -> Unit) {
        // ⑥ 등록 누르기 → ⑦ 글이 올라가면 홈으로
        if (job.linkStage >= PUBLISH) {
            if (nodes.any { isId(it, "post.home.screen") || isId(it, "write.publish_dialog.screen") }) {
                if (nodes.any { isId(it, "write.publish_dialog.screen") }) return // 등록 중
                ThreadsAuto.note("등록 끝 → 홈으로")
                performGlobalAction(GLOBAL_ACTION_HOME)
                return end("블로그에 등록했어요.")
            }
            if (job.linkStage > PUBLISH && ++job.pubTries < 10) return // 눌렀으니 잠깐 기다림
            val pub = nodes.firstOrNull { isId(it, "write.editor.publish") } ?: nodes.firstOrNull { label(it).trim() == "등록" }
            // 편집기는 접근성 '누르기'를 받고도 무시함 → 버튼 자리를 직접 터치
            val ok = pub != null && touch(pub)
            ThreadsAuto.note("등록 → ${if (ok) "누름" else "없음"}")
            if (ok) { job.linkStage = PUBLISH + 1; job.pubTries = 0 }
            else if (++job.linkTries > 40) end("본문을 넣었어요. 등록 버튼을 못 찾았으니 직접 눌러주세요.")
            return
        }
        val url = BlogAuto.linkUrl(job.body) ?: return run { job.linkStage = PUBLISH }
        // 링크를 못 걸어도 글은 등록함 (붙여넣은 본문에 이미 링크가 걸려 있어 주소 글자가 안 보이는 경우도 많음)
        fun fail(why: String) { ThreadsAuto.note("링크 걸기 건너뜀: $why → 등록으로"); job.linkStage = PUBLISH; job.linkTries = 0 }
        fun linkDone() { ThreadsAuto.note("링크 걸기 됨"); job.linkStage = PUBLISH }
        if (++job.linkTries > 30) return fail("시간 초과")
        // 주소 입력 창이 떠 있으면 ④ 주소 ⑤ 입력(엔터: 미리보기) ⑥ 확인
        val urlBox = edits.firstOrNull { hintOf(it).contains("URL") || label(it).contains("URL을 입력") }
        if (urlBox != null) {
            val cur = if (urlBox.isShowingHintText) "" else urlBox.text?.toString().orEmpty()
            if (cur.trim() != url) { ThreadsAuto.note("주소 넣기 → ${if (setText(urlBox, url)) "됨" else "실패"}"); return }
            val preview = nodes.any { label(it).trim() == "open.kakao.com" }
            if (!preview && !job.entered) {
                job.entered = true
                val ok = android.os.Build.VERSION.SDK_INT >= 30 && urlBox.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                ThreadsAuto.note("입력(엔터) → ${if (ok) "누름" else "안 됨"}")
                return
            }
            if (!preview && ++job.okTries < 5) return // 미리보기가 뜰 때까지 조금 기다림
            val okBtn = nodes.lastOrNull { label(it).trim() == "확인" } ?: return
            // 미리보기가 뜨면 창이 움직이므로 같은 자리에 멈춘 뒤 직접 터치
            val r = bounds(okBtn)
            if (r != job.okRect) { job.okRect = r; return }
            val ok = touch(okBtn)
            ThreadsAuto.note("확인 → ${if (ok) "누름" else "없음"}${if (preview) "" else " (미리보기 없음)"}")
            if (ok) job.linkStage = 5
            return
        }
        if (job.linkStage == 5) return linkDone() // 주소 창이 닫힘
        when (job.linkStage) {
            1 -> {
                val body = edits.lastOrNull { it.text?.toString()?.contains(url) == true } ?: return run { if (job.linkTries > 6) fail("본문 칸에서 주소를 못 찾음") }
                val t = body.text.toString(); val i = t.lastIndexOf(url)
                body.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                val ok = body.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, i); putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, i + url.length)
                })
                ThreadsAuto.note("주소 글자 선택 → ${if (ok) "됨" else "실패"}")
                job.linkStage = 2
            }
            2 -> {
                // 링크 버튼이 이미 보이면 바로 ③
                if (nodes.any { label(it).trim().let { l -> l == "링크" || l.startsWith("링크,") } }) { job.linkStage = 3; return }
                val more = nodes.firstOrNull { label(it).let { l -> l.contains("더보기, 버튼") } }
                val ok = more != null && click(more)
                ThreadsAuto.note("더보기 → ${if (ok) "누름" else "없음"}")
                if (ok) job.linkStage = 3 else if (job.linkTries > 8) fail("더보기 버튼 없음")
            }
            3 -> {
                val link = nodes.firstOrNull { label(it).trim().let { l -> l == "링크, 버튼" || l == "링크" } }
                val ok = link != null && press(link)
                ThreadsAuto.note("링크 → ${if (ok) "누름" else "없음"}")
                if (ok) job.linkStage = 4 else if (job.linkTries > 12) fail("링크 버튼 없음")
            }
            else -> if (job.linkTries > 20) fail("주소 입력 창이 안 뜸")
        }
    }

    // ---------- 계정 확인 · 전환 ----------

    private fun label(n: AccessibilityNodeInfo) = (n.text ?: n.contentDescription)?.toString().orEmpty()

    private fun all(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        while (queue.isNotEmpty() && out.size < 1500) {
            val n = queue.removeFirst()
            out += n
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return out
    }

    private fun click(n: AccessibilityNodeInfo?): Boolean {
        var t = n
        while (t != null && !t.isClickable) t = t.parent
        return t?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private fun bounds(n: AccessibilityNodeInfo) = android.graphics.Rect().also { n.getBoundsInScreen(it) }

    private fun endSwitch(message: String) {
        ThreadsAuto.switching = null
        ThreadsAuto.note("끝: $message")
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    /** 계정이 맞는 것을 확인했거나 전환을 마쳤을 때: 보낼 글이 있으면 이어서 스레드로 보냄 */
    private fun switchDone(job: ThreadsAuto.Switch, message: String) {
        ThreadsAuto.switching = null
        ThreadsAuto.note("끝: $message")
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        val files = job.files; val text = job.text
        if (files != null && text != null) {
            ThreadsAuto.start(text)
            val r = runCatching { ThreadsKit.shareToThreads(this, files, text) }
            ThreadsAuto.note("사진 ${files.size}장·글 보내기 → ${r.exceptionOrNull()?.let { "실패: ${it.javaClass.simpleName} ${it.message?.take(60)}" } ?: "보냄"}")
        }
    }

    /** 화면 아래 시스템 내비게이션 바(뒤로·홈·최근 앱 버튼) 높이. 이 영역은 건드리지 않음 */
    private fun navInset(): Int = runCatching {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getSystemService(android.view.WindowManager::class.java).currentWindowMetrics.windowInsets
                .getInsetsIgnoringVisibility(android.view.WindowInsets.Type.navigationBars()).bottom
        } else {
            val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
            if (id > 0) resources.getDimensionPixelSize(id) else 0
        }
    }.getOrDefault(0)

    /**
     * 누를 대상이 화면 안에 있고, 직전 확인 때와 같은 자리에 그대로 있을 때만 true.
     * 목록이 넘어가는 중이거나 창이 뜨는 중에 누르면 엉뚱한 곳이 눌리기 때문에, 자리가 멈춘 뒤에 누름.
     */
    private fun steady(job: ThreadsAuto.Switch, key: String, n: AccessibilityNodeInfo?, win: android.graphics.Rect): Boolean {
        if (n == null) { job.steadySig = ""; return false }
        job.curKey = key
        // 방금 누른 것과 같은 대상은 화면이 바뀔 시간을 주고(2.5초) 그래도 그대로일 때만 다시 누름
        if (key == job.lastKey && System.currentTimeMillis() - job.lastOkAt < 2500) return false
        val b = bounds(n)
        val sig = "$key:${b.flattenToString()}"
        val inside = b.width() > 0 && b.height() > 0 && b.top >= win.top && b.bottom <= win.bottom && b.left >= win.left && b.right <= win.right
        val ok = inside && job.steadySig == sig
        job.steadySig = sig
        return ok
    }

    /** 화면의 한 점을 손가락으로 누르듯 누름 (버튼이 접근성 누르기를 받지 않을 때) */
    private fun tapAt(x: Float, y: Float): Boolean = runCatching {
        val path = android.graphics.Path().apply { moveTo(x, y) }
        val gesture = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 70)).build()
        dispatchGesture(gesture, null, null)
    }.getOrDefault(false)

    /** 접근성 누르기를 먼저 해보고, 안 되면 그 요소의 가운데를 직접 누름 */
    private fun press(n: AccessibilityNodeInfo?): Boolean {
        if (n == null) return false
        // 누를 수 있는 윗요소가 줄 하나 크기일 때만 접근성 누르기를 씀.
        // (목록 전체 같은 큰 요소를 누르면 엉뚱한 항목이 눌릴 수 있음 → 그럴 땐 글자 자리를 직접 터치)
        var t: AccessibilityNodeInfo? = n
        while (t != null && !t.isClickable) t = t.parent
        if (t != null && bounds(t).height() < resources.displayMetrics.heightPixels * 0.2f && t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        val b = bounds(n)
        return b.width() > 0 && b.height() > 0 && tapAt(b.exactCenterX(), b.exactCenterY())
    }

    /**
     * 하단 탭의 프로필 버튼 누르기. 피드 글의 버튼(답글·공유 등)이나 시스템 버튼을 잘못 누르지 않도록
     * 스레드 탭 줄(시스템 내비게이션 바 바로 위, 화면 높이의 약 7.5%) 안에서만 찾음.
     * 탭이 접근성 정보에 안 나오면 탭 줄의 맨 오른쪽 자리(가로 87%)를 직접 누름.
     */
    private fun findProfileTab(nodes: List<AccessibilityNodeInfo>, win: android.graphics.Rect): AccessibilityNodeInfo? {
        val screenH = resources.displayMetrics.heightPixels.coerceAtLeast(win.bottom)
        val barBottom = minOf(win.bottom, screenH - navInset()).toFloat()
        val barTop = barBottom - screenH * 0.075f
        val zone = nodes.filter { n ->
            val b = bounds(n)
            b.width() > 0 && b.height() > 0 && b.centerY() > barTop && b.centerY() < barBottom && b.width() < win.width() * 0.4f && b.height() < screenH * 0.12f
        }
        ThreadsAuto.note("  탭 줄 ${barTop.toInt()}~${barBottom.toInt()}/${screenH} 후보: " + zone.take(12).joinToString(" | ") { "${label(it).take(12)}@${bounds(it).centerX() * 100 / win.width().coerceAtLeast(1)}%${if (it.isClickable) "c" else ""}" })
        // 하단 탭이 있는 화면인지 확인: 탭 이름(피드·메시지·만들기·활동·프로필) 중 둘 이상이 탭 줄에 보여야 함.
        // 탭이 없는 화면(설정 하위 화면, 글쓰기 등)에서는 아무 데나 누르지 않음
        val tabNames = listOf("피드", "홈", "메시지", "검색", "만들기", "활동", "프로필", "Home", "Search", "Create", "Activity", "Profile")
        if (zone.count { n -> tabNames.any { label(n).contains(it, true) } } < 2) return null
        return zone.firstOrNull { n -> label(n).let { it.contains("프로필") || it.contains("Profile", true) } }
            ?: zone.filter { bounds(it).centerX() > win.left + win.width() * 0.75f }.maxByOrNull { bounds(it).centerX() }
    }

    /** node 또는 그 위의 누를 수 있는 요소를 누름. 단, 너무 큰 요소(화면 일부가 아니라 목록 전체 등)는 누르지 않음 */
    private fun clickSmall(n: AccessibilityNodeInfo?, win: android.graphics.Rect): Boolean {
        var t = n
        while (t != null && !t.isClickable) t = t.parent
        if (t == null) return false
        val b = bounds(t)
        if (b.height() > win.height() * 0.2f || b.width() > win.width() * 0.6f) return false
        return t.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    /**
     * 한 번에 한 동작씩: 프로필 탭 → (다른 계정이면) 설정 → 맨 아래 로그아웃 → 확인 → 계정 목록에서 target 선택.
     * 프로필에서 target 계정이면 아무것도 누르지 않고 끝냄.
     */
    private fun runSwitch(job: ThreadsAuto.Switch) {
        val now = System.currentTimeMillis()
        if (now - job.startedAt > 120_000 || job.steps > 30) { endSwitch("계정 전환을 끝내지 못했어요. 스레드에서 직접 전환해 주세요."); return }
        // 멈춤 규칙: 앞 동작 뒤 4초 안에 다음 동작이 이어지지 않으면 중단.
        // 예외(화면이 뜨기를 기다리는 시간): 스레드가 처음 열릴 때 12초, 로그아웃·로그인 처리 중이거나 빈 화면(불러오는 중)일 때 45초
        val waiting = job.loggingOut || job.loginClicked || job.loading
        val idle = now - (if (job.lastOkAt > 0) job.lastOkAt else job.startedAt)
        val limit = when { job.lastOkAt == 0L -> 12_000L; waiting -> 45_000L; else -> 4000L }
        if (idle > limit) {
            endSwitch(if (job.lastOkAt == 0L) "스레드 화면을 찾지 못해 멈췄어요." else "다음 동작이 이어지지 않아 멈췄어요. 설정의 '전환 기록'을 확인해 주세요.")
            return
        }
        if (now - job.lastActionAt < 450) return
        if (job.lastOkAt > 0 && now - job.lastOkAt < 1100) return // 누른 뒤에는 화면이 바뀔 시간을 줌
        val root = rootInActiveWindow ?: return
        if (root.packageName != ThreadsKit.THREADS_PACKAGE) return
        val nodes = all(root)
        val labels = nodes.map { label(it) }.filter { it.isNotEmpty() }
        val win = bounds(root).takeIf { it.height() > 0 } ?: resources.displayMetrics.let { android.graphics.Rect(0, 0, it.widthPixels, it.heightPixels) }
        val screen = ThreadsAuto.screenOf(labels, hasEditable = nodes.any { it.isEditable })
        fun acted(what: String, ok: Boolean) {
            ThreadsAuto.note("$screen: $what → ${if (ok) "누름" else "실패"}")
            if (ok) { job.steps++; job.lastOkAt = now; job.loading = false; job.lastKey = job.curKey }
            job.curKey = ""
            job.lastActionAt = now // 실패해도 잠깐 쉬었다가 다시 봄 (기록이 넘치지 않게)
            if (!ok) job.misses++
        }

        when (screen) {
            ThreadsAuto.Screen.LOGIN -> {
                val account = nodes.firstOrNull { ThreadsAuto.isAccount(label(it), job.target) }
                if (account == null) {
                    // 계정 목록이 늦게 뜨는 경우가 있어 바로 실패로 보지 않고 20초까지 기다림
                    if (job.loginSeenAt == 0L) { job.loginSeenAt = now; ThreadsAuto.note("  계정 목록이 뜨기를 기다리는 중") }
                    job.loading = true
                    if (now - job.loginSeenAt > 20_000) endSwitch("스레드 로그인 목록에 @${job.target} 계정이 없어요. 직접 로그인해 주세요.")
                    return
                }
                job.loggingOut = false
                if (!steady(job, "account", account, win)) return
                val ok = press(account)
                if (ok) job.loginClicked = true
                acted("계정 ${job.target}", ok)
            }
            ThreadsAuto.Screen.LOGOUT_DIALOG -> {
                // 확인 창의 '로그아웃' 버튼: 뒤에 깔린 설정 목록의 '로그아웃' 줄(화면 맨 아래)이 아니라 더 위에 있는 것
                val buttons = nodes.filter { label(it).trim().let { l -> l == "로그아웃" || l.equals("Log out", true) } }
                ThreadsAuto.note("  로그아웃 버튼: " + buttons.joinToString(" | ") { "y${bounds(it).centerY() * 100 / win.height().coerceAtLeast(1)}%${if (it.isClickable) "c" else ""}" })
                val confirm = buttons.minByOrNull { bounds(it).centerY() }
                if (!steady(job, "confirm", confirm, win)) return // 확인 창이 다 뜰 때까지 기다림
                val ok = press(confirm)
                if (ok) job.loggingOut = true
                acted("로그아웃 확인", ok)
            }
            ThreadsAuto.Screen.COMPOSE -> acted("글쓰기 화면에서 뒤로", performGlobalAction(GLOBAL_ACTION_BACK))
            ThreadsAuto.Screen.PROFILE -> {
                if (job.loginClicked) { switchDone(job, "@${job.target} 계정으로 전환했어요."); return }
                if (nodes.any { ThreadsAuto.isAccount(label(it), job.target) }) { switchDone(job, "이미 @${job.target} 계정이에요."); return }
                job.sawOther = true
                // 오른쪽 위 설정(톱니바퀴): 이름으로 찾고, 없으면 맨 위 줄에서 가장 오른쪽에 있는 작은 버튼
                val top = nodes.filter { n -> val b = bounds(n); b.width() > 0 && b.centerY() < win.top + win.height() * 0.09f && b.width() < win.width() * 0.25f }
                ThreadsAuto.note("  상단 후보: " + top.take(10).joinToString(" | ") { "${label(it).take(12)}@${bounds(it).centerX() * 100 / win.width().coerceAtLeast(1)}%${if (it.isClickable) "c" else ""}" })
                val gear = top.firstOrNull { n -> label(n).let { it.contains("설정") || it.contains("Settings", true) } }
                    ?: top.filter { bounds(it).centerX() > win.left + win.width() * 0.8f }.maxByOrNull { bounds(it).centerX() }
                if (!steady(job, "gear", gear, win)) return
                acted("설정 버튼", clickSmall(gear, win))
            }
            ThreadsAuto.Screen.SETTINGS -> {
                if (!job.sawOther) { // 프로필을 거치지 않고 설정 화면이 열려 있던 경우: 계정을 확인할 수 없으니 뒤로
                    acted("설정 화면에서 뒤로", performGlobalAction(GLOBAL_ACTION_BACK)); return
                }
                if (job.loggingOut) return // 로그아웃 확인을 이미 눌렀음: 처리될 때까지 기다림
                val logout = nodes.firstOrNull { label(it).trim().let { l -> l == "로그아웃" || l.equals("Log out", true) } }
                if (logout != null && bounds(logout).bottom <= win.bottom) {
                    // 목록이 넘어가는 중에 누르면 다른 줄이 눌림 → '로그아웃' 줄이 멈춘 뒤에 누름
                    if (steady(job, "logout", logout, win)) acted("로그아웃", press(logout))
                } else if (now - job.lastOkAt > 700) acted("아래로 넘기기", nodes.firstOrNull { it.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == true)
            }
            ThreadsAuto.Screen.OTHER -> {
                if (job.loginClicked) {
                    // 로그인 뒤 홈 화면이 뜸: 맨 위에 내 계정 이름이 보이거나 6초가 지나면 끝
                    if (now - job.lastOkAt > 2000 && (nodes.any { ThreadsAuto.isAccount(label(it), job.target) } || now - job.lastOkAt > 6000)) switchDone(job, "@${job.target} 계정으로 전환했어요.")
                    return
                }
                // 홈 화면 맨 위 '새로운 소식을 전하세요' 바로 위에 지금 계정 이름이 나옴 → 이미 맞는 계정이면 프로필까지 갈 필요 없음
                val prompt = nodes.firstOrNull { label(it).let { l -> l.contains("새로운 소식을 전하세요") || l.contains("What's new", true) } }
                if (prompt != null) {
                    val pb = bounds(prompt)
                    val mine = nodes.filter { n -> val b = bounds(n); label(n).isNotEmpty() && n !== prompt && b.bottom <= pb.top + 8 && pb.top - b.bottom < win.height() * 0.05f && Math.abs(b.left - pb.left) < win.width() * 0.08f }
                    ThreadsAuto.note("  홈 계정: " + mine.joinToString(",") { label(it).take(20) })
                    if (mine.any { ThreadsAuto.isAccount(label(it), job.target) }) { switchDone(job, "이미 @${job.target} 계정이에요."); return }
                }
                val tab = findProfileTab(nodes, win)
                if (tab != null) {
                    if (steady(job, "tab", tab, win)) acted("프로필 탭", clickSmall(tab, win) || bounds(tab).let { tapAt(it.exactCenterX(), it.exactCenterY()) })
                } else if (job.loggingOut || labels.isEmpty() || labels.any { it.contains("하는 중") || it.contains("불러오는") || it.contains("Loading", true) }) {
                    // 로그아웃 처리 중이거나 스레드가 다시 켜지는 중(빈 화면): 아무것도 누르지 않고 기다림
                    if (!job.loading) ThreadsAuto.note("  화면이 뜨기를 기다리는 중: " + labels.take(3).joinToString(" | ") { it.take(14) })
                    job.loading = true
                } else {
                    // 하단 탭이 없는 화면(글쓰기, 설정 하위 화면 등): 뒤로 나가서 탭이 있는 화면까지 돌아감
                    ThreadsAuto.note("  보이는 글자: " + labels.take(8).joinToString(" | ") { it.take(14) })
                    job.backs++
                    if (job.backs > 6) { endSwitch("스레드 첫 화면으로 돌아가지 못해 멈췄어요."); return }
                    acted("탭 없는 화면에서 뒤로", performGlobalAction(GLOBAL_ACTION_BACK))
                }
            }
        }
    }

    // ---------- 카카오톡: 공유 화면에서 오픈톡 방 고르기 → 확인 → 홈 ----------
    private fun runKakao(job: KakaoAuto.Job) {
        val now = System.currentTimeMillis()
        fun end(msg: String) { KakaoAuto.pending = null; ThreadsAuto.note("끝: $msg"); Toast.makeText(this, msg, Toast.LENGTH_LONG).show(); UploadLog.finished(applicationContext, msg == "오픈톡에 새 실거래를 올렸어요.") }
        fun seen(nodes: List<AccessibilityNodeInfo>) = nodes.map { label(it).trim() }.filter { it.isNotEmpty() }.distinct().take(25).joinToString(" | ") { it.take(16) }
        if (now - job.startedAt > 45_000) return end("오픈톡에 못 보냈어요. 글은 복사돼 있으니 직접 보내 주세요.")
        if (now - job.lastAt < 600) return
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != KakaoAuto.PACKAGE) {
            // 보내기를 누른 뒤 카카오톡을 벗어났으면 보내진 것
            if (job.stage == 2 && now - job.okAt > 1_000) { ThreadsAuto.note("보내기 끝 (카카오톡 닫힘)"); end("오픈톡에 새 실거래를 올렸어요.") }
            return
        }
        job.lastAt = now
        val nodes = all(root)
        val head = job.text.lineSequence().first().trim().take(14)
        fun pressable(n: AccessibilityNodeInfo) = n.isEnabled && (n.isClickable || n.parent?.isClickable == true)
        val confirm = nodes.filter { KakaoAuto.isConfirm(label(it)) && pressable(it) }.maxByOrNull { bounds(it).bottom }
        val rows = nodes.filter { KakaoAuto.isRoom(label(it)) && !it.isEditable }
        val selected = rows.any { label(it).trim().startsWith("선택함") }
        // 대화방 입력칸에 글이 들어가 있으면 전송 버튼을 누름
        // 공유 화면(방 고르기)인지: 줄마다 '선택함/선택안함'이 붙어 있음
        val picker = nodes.any { label(it).trim().let { l -> l.startsWith("선택함") || l.startsWith("선택안함") } }
        val box = if (picker) null else nodes.firstOrNull { it.isEditable && !it.isShowingHintText && it.text?.toString()?.contains(head) == true }
        if (box != null) {
            val send = nodes.filter { n -> label(n).trim().let { it == "전송" || it == "보내기" || it.equals("Send", true) } && pressable(n) }.maxByOrNull { bounds(it).bottom }
            if (send != null && now - job.okAt > 2_000) { val r = click(send) || touch(send); job.okAt = now; job.stage = 2; ThreadsAuto.note("입력칸 글 전송 → ${if (r) "누름" else "실패"}") }
            else if (send == null && job.tries++ == 4) ThreadsAuto.note("  전송 버튼 없음: " + seen(nodes))
            return
        }
        if (job.stage == 2) {
            // 확인을 눌렀음: 확인·전송 버튼이 사라지면 보내진 것
            if (confirm == null) {
                if (job.goneAt == 0L) job.goneAt = now
                if (now - job.goneAt < 1_200) return
                ThreadsAuto.note("보내기 끝 → 홈으로"); performGlobalAction(GLOBAL_ACTION_HOME)
                return end("오픈톡에 새 실거래를 올렸어요.")
            }
            job.goneAt = 0
            if (now - job.okAt < 2_500) return
            if (job.oks >= 4) return end("확인 버튼을 못 눌렀어요. 직접 눌러 주세요.")
        }
        if (selected) {
            // 방이 골라졌으면 보내기 (두 번째부터는 직접 터치)
            if (confirm == null || now - job.pickedAt < 600) return
            // 사진과 함께 보낼 때: 아래 '메시지' 칸에 글을 한 번 넣음 (넣은 뒤 0.6초 기다렸다가 보내기)
            if (job.withMessage && job.messaged < 2) {
                val msg = nodes.filter { it.isEditable && (label(it).contains("메시지") || it.hintText?.toString()?.contains("메시지") == true || it.text?.toString()?.contains(head) == true) }.maxByOrNull { bounds(it).bottom }
                val has = msg?.let { !it.isShowingHintText && it.text?.toString()?.contains(head) == true } == true
                if (msg != null && !has) {
                    job.messaged++
                    ThreadsKit.copy(this, "본문", job.text)
                    val r = setText(msg, job.text) || msg.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                    ThreadsAuto.note("메시지 칸에 글 넣기 → ${if (r) "됨" else "실패"}")
                    job.pickedAt = now; return
                }
                if (msg == null && job.messaged == 0) { job.messaged = 2; ThreadsAuto.note("  메시지 칸 없음: 글은 복사돼 있어요") }
                if (has) job.messaged = 2
            }
            val r = if (job.oks == 0) click(confirm) || touch(confirm) else touch(confirm)
            job.oks++; job.okAt = now; job.stage = 2; job.goneAt = 0
            ThreadsAuto.note("${label(confirm).trim()} → ${if (r) "누름" else "실패"}")
            return
        }
        if (job.stage == 1) {
            if (now - job.pickedAt < 2_500) return
            if (job.picks >= 3) { ThreadsAuto.note("  방 선택 안 됨: " + seen(nodes)); return end("방을 고르지 못했어요. 직접 골라 보내 주세요.") }
            job.stage = 0 // 선택 표시가 없으면 다시 골라 봄
        }
        // ① 방 고르기: 체크 안 된 줄 → 없으면 방 이름이 든 가장 큰 줄
        val room = rows.firstOrNull { label(it).trim().startsWith("선택안함") } ?: rows.maxByOrNull { bounds(it).let { b -> b.width() * b.height() } }
        if (room != null) {
            val r = if (job.picks == 0) click(room) || touch(room) else touch(room)
            job.picks++; job.pickedAt = now; job.stage = 1
            ThreadsAuto.note("방 고르기 → ${if (r) "누름" else "실패"}")
            return
        }
        // ② 안 보이면 검색 → 아래로 넘기기
        val edit = nodes.firstOrNull { it.isEditable }
        if (edit != null && job.searched < 1) {
            job.searched = 1
            val r = setText(edit, KakaoAuto.SEARCH)
            ThreadsAuto.note("방 검색 → ${if (r) "됨" else "실패"}"); return
        }
        if (edit == null && job.searched == 0) {
            val search = nodes.firstOrNull { label(it).trim().let { l -> l == "검색" || l.equals("Search", true) } && pressable(it) }
            if (search != null) { job.searched = -1; ThreadsAuto.note("검색 열기 → ${if (click(search) || touch(search)) "누름" else "실패"}"); return }
        }
        if (job.scrolls < 8) {
            val sc = nodes.firstOrNull { it.isScrollable }
            if (sc != null) { job.scrolls++; sc.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD); return }
        }
        if (job.tries++ == 4) ThreadsAuto.note("  방을 못 찾음: " + seen(nodes))
    }

    // ---------- 제미나이: 공유 승인 → 보내기 ----------
    private fun runGemini(job: GeminiAuto.Job) {
        val now = System.currentTimeMillis()
        fun end(msg: String) { GeminiAuto.pending = null; ThreadsAuto.note("끝: $msg"); Toast.makeText(this, msg, Toast.LENGTH_LONG).show(); if (job.auto) AutoFlow.coverFailed(this, msg) }
        if (job.stage >= 2) return runGeminiImage(job, now, ::end)
        if (now - job.startedAt > 60_000) return end("제미나이에서 보내기를 못 눌렀어요. 프롬프트는 복사돼 있으니 직접 보내 주세요.")
        if (now - job.lastAt < 700) return
        val root = rootInActiveWindow ?: return
        val pkg = root.packageName?.toString().orEmpty()
        // ⓪ '이 콘텐츠는 다른 앱에서 자동으로 추가되었습니다. Gemini와 공유하시겠습니까? [나중에] [공유]' 창:
        //    떠 있는 동안은 다른 건 하지 않고 '공유'만 누름 (누르는 방법을 바꿔 가며 최대 10번)
        val dlgRoots = (runCatching { windows }.getOrNull().orEmpty().mapNotNull { it.root } + root)
            .filter { it.packageName?.toString() != packageName }
        val dlgRoot = dlgRoots.firstOrNull { r -> all(r).any { n -> label(n).let { l -> GeminiAuto.dialogHints.any { l.contains(it, true) } } } }
        if (dlgRoot != null) {
            job.lastAt = now
            val btns = all(dlgRoot).filter { n -> label(n).trim().let { l -> GeminiAuto.approveLabels.any { l.equals(it, true) } } && n.isEnabled }
            val btn = btns.maxByOrNull { bounds(it).right + bounds(it).bottom } // '나중에' 오른쪽의 '공유'
            if (btn == null) { if (job.approved++ % 4 == 0) ThreadsAuto.note("  공유 창은 있는데 버튼 못 찾음: " + all(dlgRoot).map { label(it).trim() }.filter { it.isNotEmpty() }.take(12).joinToString(" | ")); return }
            if (job.approved >= 10) return end("제미나이의 '공유' 버튼을 눌러도 창이 닫히지 않았어요. 직접 눌러 주세요.")
            val r = when (job.approved % 3) {
                0 -> { var t: AccessibilityNodeInfo? = btn; while (t != null && !t.isClickable) t = t.parent; t != null && bounds(t).height() < 400 && t.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
                1 -> touch(btn)
                else -> btn.performAction(AccessibilityNodeInfo.ACTION_CLICK) || touch(btn)
            }
            job.approved++; ThreadsAuto.note("공유하시겠습니까 → '${label(btn).trim()}' ${job.approved}번째 ${if (r) "누름" else "실패"}"); return
        }
        if (pkg !in GeminiAuto.packages) {
            // ⓐ 앱 고르는 창(공유 시트): 'Gemini'를 누름. 런처·우리 앱 화면은 건드리지 않음
            if (pkg == packageName || pkg.contains("launcher", true) || job.picked >= 3 || now - job.pickedAt < 1_500) return
            val ns = all(root)
            val g = ns.firstOrNull { GeminiAuto.isGeminiLabel(label(it)) } ?: return
            if (ns.none { n -> label(n).let { l -> GeminiAuto.sheetHints.any { l.contains(it, true) } } }) return
            job.lastAt = now; job.pickedAt = now
            val r = if (job.picked == 0) click(g) || touch(g) else touch(g)
            job.picked++; ThreadsAuto.note("앱 고르기: Gemini → ${if (r) "누름" else "실패"}")
            return
        }
        job.lastAt = now
        val nodes = all(root)
        val head = job.prompt.trim().take(12)
        val edits = nodes.filter { it.isEditable }
        val box = edits.firstOrNull { !it.isShowingHintText && it.text?.toString()?.contains(head) == true }
        if (job.stage == 1) {
            // 보냈음: 입력칸에서 프롬프트가 빠지면 생성이 시작된 것
            if (box == null) {
                if (!job.auto) return end("제미나이에 프롬프트를 보냈어요. 이미지가 생성되는 중이에요.")
                job.stage = 2; job.sentAt = now; ThreadsAuto.note("보냄 → 이미지 만들어지길 기다림"); return
            }
            if (now - job.sentAt < 3_000) return
            job.stage = 0 // 아직 그대로면 다시 누름
        }
        if (box == null) {
            // ① 공유 승인 창 (입력칸이 아직 없음)
            val ok = nodes.firstOrNull { n -> label(n).trim().let { l -> GeminiAuto.approveLabels.any { l.equals(it, true) } } && n.isEnabled }
            if (ok != null && job.approved < 4) { val r = if (job.approved == 0) click(ok) || touch(ok) else touch(ok); job.approved++; ThreadsAuto.note("공유 승인(${label(ok).trim()}) → ${if (r) "누름" else "실패"}"); return }
            // ② 입력칸이 비어 있으면 프롬프트 붙여넣기 (복사돼 있음)
            val empty = edits.firstOrNull()
            if (empty != null && !job.pasted && now - job.startedAt > 3_000) {
                job.pasted = true
                val r = empty.performAction(AccessibilityNodeInfo.ACTION_PASTE) || setText(empty, job.prompt)
                ThreadsAuto.note("입력칸에 프롬프트 넣기 → ${if (r) "됨" else "실패"}")
                return
            }
            if (job.tries++ == 4) ThreadsAuto.note("  보이는 글자: " + nodes.map { label(it).trim() }.filter { it.isNotEmpty() }.distinct().take(25).joinToString(" | ") { it.take(14) })
            return
        }
        // ③ 보내기
        val send = nodes.filter { n -> label(n).trim().let { l -> l.length <= 20 && GeminiAuto.sendLabels.any { l.contains(it, true) } } && n.isEnabled }
            .maxByOrNull { bounds(it).bottom }
        if (send == null) { if (job.tries++ == 4) ThreadsAuto.note("  보내기 버튼 없음: " + nodes.map { label(it).trim() }.filter { it.isNotEmpty() }.distinct().take(25).joinToString(" | ") { it.take(14) }); return }
        val r = if (job.stage == 0 && job.sentAt == 0L) click(send) || touch(send) else touch(send)
        ThreadsAuto.note("보내기(${label(send).trim()}) → ${if (r) "누름" else "실패"}")
        if (r) { job.stage = 1; job.sentAt = now }
    }

    /**
     * 자동 올리기의 표지 받기: ② 이미지가 다 만들어지면(‘생성 중’이 사라지면) 가장 아래 큰 이미지를 눌러 크게 엶
     * → ③ '공유' 누름 → ④ 공유 목록에서 '부동산뉴스파인더 표지'를 누름 → CoverReceiveActivity가 받음
     */
    private fun runGeminiImage(job: GeminiAuto.Job, now: Long, end: (String) -> Unit) {
        if (now - job.sentAt > 240_000) return end(if (job.stage >= 3) "이미지를 열었지만 4분 안에 복사·공유를 못 눌렀어요." else "4분 안에 이미지가 만들어지지 않았어요.")
        if (now - job.lastAt < 700) return
        val root = rootInActiveWindow ?: run { if (now - job.lastAt > 20_000) { job.lastAt = now; ThreadsAuto.note("  화면을 못 읽음 (꺼짐·잠금?) → 기다림") }; return }
        val pkg = root.packageName?.toString().orEmpty()
        val nodes = all(root)
        fun seen() = nodes.map { label(it).trim() }.filter { it.isNotEmpty() }.distinct().take(25).joinToString(" | ") { it.take(14) }
        // ④ 공유 목록 (제미나이 밖): 이 앱 이름을 찾아 누름, 안 보이면 옆으로·아래로 넘겨 봄
        if (pkg !in GeminiAuto.packages) {
            if (job.stage < 4 && now - job.lastAt > 20_000) { job.lastAt = now; ThreadsAuto.note("  제미나이 화면이 아님 (${pkg.ifBlank { "화면 꺼짐" }}) → 기다림") }
            if (job.stage < 4 || pkg == packageName || pkg.contains("launcher", true)) return
            job.lastAt = now
            val mine = nodes.firstOrNull { label(it).trim().let { l -> l == GeminiAuto.MY_TARGET || l.startsWith("부동산뉴스파인더") } }
            if (mine != null) {
                if (job.mine >= 3) return end("공유 목록에서 이 앱을 눌러도 넘어오지 않았어요.")
                val r = if (job.mine == 0) click(mine) || touch(mine) else touch(mine)
                job.mine++; ThreadsAuto.note("공유 목록: ${label(mine).trim()} → ${if (r) "누름" else "실패"}"); return
            }
            val more = nodes.firstOrNull { label(it).trim().let { l -> l == "더보기" || l == "More" || l == "앱 더보기" } }
            if (more != null && job.scrolls == 0) { job.scrolls++; click(more) || touch(more); ThreadsAuto.note("공유 목록: 더보기 → 누름"); return }
            val sc = nodes.firstOrNull { it.isScrollable }
            if (sc != null && job.scrolls < 6) { job.scrolls++; sc.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD); if (job.scrolls == 3) ThreadsAuto.note("  공유 목록에 이 앱이 안 보임: " + seen()); return }
            if (job.scrolls >= 6) return end("공유 목록에서 '부동산뉴스파인더 표지'를 못 찾았어요.")
            return
        }
        job.lastAt = now
        // ② 아직 만드는 중이면 기다림
        val busy = nodes.any { n -> bounds(n).width() > 10 && label(n).let { l -> GeminiAuto.busyWords.any { l.contains(it, true) } } }
        if (job.stage == 2) {
            if (busy) { job.doneAt = 0; return }
            if (job.doneAt == 0L) { job.doneAt = now; return }
            if (now - job.doneAt < 2_000) return // 끝난 뒤 화면이 자리 잡길 기다림
            val imgs = nodes.filter { n -> val b = bounds(n); b.width() > 400 && b.height() > 400 && !n.isEditable && (n.className?.toString()?.contains("Image") == true || label(n).contains("이미지") || label(n).contains("Image", true)) }
            val img = imgs.maxByOrNull { bounds(it).bottom }
            if (img == null) { if (job.tries++ % 8 == 4) ThreadsAuto.note("  만든 이미지가 안 보임: " + seen()); return }
            // 대화 화면의 이미지 오른쪽 위에 붙은 '⋯'(✏️ 옆)를 바로 누름 → 메뉴에서 복사 (크게 열 필요 없음, 화면 크기와 상관없이 이미지 안에서 찾음)
            val ib = bounds(img)
            val dots = nodes.filter { n -> val b = bounds(n); b.width() in 1..300 && ib.contains(b.centerX(), b.centerY()) && b.centerY() < ib.top + ib.height() / 3 &&
                label(n).trim().let { l -> GeminiAuto.moreWords.any { l.equals(it, true) || l.contains(it, true) } } }.maxByOrNull { bounds(it).right }
            if (dots != null) {
                val r = click(dots) || touch(dots)
                ThreadsAuto.note("이미지 다 만들어짐 → 이미지의 '${label(dots).trim()}' ${if (r) "누름" else "실패"}")
                job.stage = 3; job.openedAt = now - 1_000; job.opened++; job.mores = 1; job.moreAt = now; return
            }
            ThreadsAuto.note("  이미지 안 ⋯ 못 찾음: " + nodes.filter { n -> ib.contains(bounds(n).centerX(), bounds(n).centerY()) }.map { label(it).trim() }.filter { it.isNotEmpty() }.take(8).joinToString(" | "))
            val r = touch(img)
            ThreadsAuto.note("이미지 다 만들어짐 → 크게 열기 ${if (r) "누름" else "실패"}")
            job.stage = 3; job.openedAt = now; job.opened++; return
        }
        // ③ 크게 연 화면에서 '공유'
        if (job.stage == 3) {
            if (now - job.openedAt < 1_500) return
            // 크게 연 화면(← ↶ ↷ ⋯ / 설명·스타일 변경·선택·크기 조절)에는 공유가 '⋯' 메뉴 안에 있음 → 메뉴(따로 뜬 창 포함)에서 찾음
            val menuNodes = runCatching { windows }.getOrNull().orEmpty().mapNotNull { it.root }.filter { it.packageName?.toString() in GeminiAuto.packages }.flatMap { all(it) }.ifEmpty { nodes }
            // ⋯ 메뉴의 '복사'로 이미지를 클립보드에 넣고 → 이 앱을 열어 클립보드에서 표지를 꺼냄 (공유 목록을 안 거침)
            if (job.mores > 0 && job.copies < 3) {
                val copy = menuNodes.filter { n -> label(n).trim().let { l -> l == "복사" || l == "이미지 복사" || l.equals("Copy", true) || l.equals("Copy image", true) } && n.isEnabled }.minByOrNull { bounds(it).top }
                if (copy != null) {
                    val r = if (job.copies == 0) click(copy) || touch(copy) else touch(copy)
                    job.copies++; ThreadsAuto.note("이미지 복사 → ${if (r) "누름" else "실패"}")
                    if (r) { job.stage = 5; job.shareAt = now }
                    return
                }
            }
            val share = menuNodes.filter { n -> label(n).trim().let { l -> l.length <= 10 && GeminiAuto.shareWords.any { l.equals(it, true) } } && n.isEnabled }.maxByOrNull { bounds(it).bottom }
            if (share != null) {
                val r = if (job.shares == 0) click(share) || touch(share) else touch(share)
                job.shares++; job.shareAt = now; ThreadsAuto.note("이미지 공유(${label(share).trim()}) → ${if (r) "누름" else "실패"}")
                if (r) job.stage = 4
                return
            }
            // 공유가 안 보이면 오른쪽 위 '⋯'(더보기)를 눌러 메뉴를 엶
            if (job.mores < 3 && now - job.moreAt > 2_000) {
                val h = bounds(root).height()
                val more = nodes.filter { n -> bounds(n).let { b -> b.top < h * 0.2 && b.width() in 1..300 } && label(n).trim().let { l -> GeminiAuto.moreWords.any { l.equals(it, true) || l.contains(it, true) } } }
                    .maxByOrNull { bounds(it).right }
                if (more != null) {
                    val r = if (job.mores == 0) click(more) || touch(more) else touch(more)
                    job.mores++; job.moreAt = now; job.openedAt = now - 1_000
                    ThreadsAuto.note("이미지 화면 '${label(more).trim()}' → ${if (r) "누름" else "실패"}"); return
                }
                if (job.mores == 0 && now - job.openedAt > 3_000) ThreadsAuto.note("  더보기(⋯) 못 찾음: " + seen())
            }
            if (job.mores > 0 && now - job.moreAt < 6_000) return
            if (now - job.openedAt > 6_000 && job.opened < 3) { // 크게 열리지 않았으면 다시 눌러 봄
                ThreadsAuto.note("  공유 버튼 없음: " + seen()); job.stage = 2; job.doneAt = now - 2_000; return
            }
            if (job.opened >= 3 && now - job.openedAt > 6_000) return end("이미지의 공유 버튼을 못 찾았어요. 이미지를 길게 눌러 저장한 뒤 '이미지 첨부'로 넣어 주세요.")
            return
        }
        // ⑤ 복사했으면 잠깐 뒤 이 앱을 열어 클립보드에서 꺼냄
        if (job.stage == 5) {
            if (now - job.shareAt < 1_500) return
            GeminiAuto.pending = null
            ThreadsAuto.note("복사됨 → 앱 열어 클립보드에서 표지 꺼내기")
            AutoFlow.fromClipboard(this)
            return
        }
        // ④인데 아직 제미나이 화면: 공유 목록이 안 떴으면 다시 '공유'
        if (job.stage == 4 && now - job.shareAt > 4_000) { if (job.shares >= 3) return end("공유 목록이 열리지 않았어요."); job.stage = 3 }
    }

    /** 본문(과 첫 댓글)을 다 넣은 뒤: 잠깐 기다렸다가 '게시'를 누르고, 글쓰기 화면이 닫히면 홈 화면으로 */
    private fun startPost(job: ThreadsAuto.Job) { job.stage = 3; job.postAt = System.currentTimeMillis(); ThreadsAuto.pending = job }

    private val postLabels = listOf("게시", "Post")
    private fun runPost(job: ThreadsAuto.Job) {
        val now = System.currentTimeMillis()
        fun end(msg: String) { ThreadsAuto.pending = null; ThreadsAuto.note("끝: $msg"); Toast.makeText(this, msg, Toast.LENGTH_LONG).show(); UploadLog.finished(applicationContext, msg == "스레드에 게시했어요."); AutoFlow.threadsDone(this, msg == "스레드에 게시했어요.", msg) }
        if (now - job.postAt > 40_000) return end("게시 버튼을 못 눌렀어요. 직접 게시를 눌러주세요.")
        val root = rootInActiveWindow ?: return
        val inThreads = root.packageName == ThreadsKit.THREADS_PACKAGE
        val nodes = if (inThreads) all(root) else emptyList()
        val composing = inThreads && nodes.any { it.isEditable }
        if (job.stage == 4) {
            if (!composing) { ThreadsAuto.note("게시 끝 → 홈으로"); performGlobalAction(GLOBAL_ACTION_HOME); return end("스레드에 게시했어요.") }
            if (now - job.addAt < 5_000) return // 눌렀으니 글쓰기 화면이 닫히길 기다림
            job.stage = 3; job.postTries++ // 안 닫혔으면 다시 (이번엔 직접 터치)
        }
        if (!inThreads || now - job.postAt < 1_500) return // 사진·글이 다 붙을 때까지 잠깐
        if (now - job.addAt < 800) return
        val btn = nodes.firstOrNull { n -> label(n).trim().let { l -> postLabels.any { l.equals(it, true) } } && (n.isEnabled) }
        if (btn == null) { job.addAt = now; return }
        val ok = if (job.postTries == 0) click(btn) || touch(btn) else touch(btn)
        ThreadsAuto.note("게시 → ${if (ok) "누름" else "실패"}")
        job.addAt = now
        if (ok) job.stage = 4 else if (++job.postTries > 5) end("게시 버튼을 못 눌렀어요. 직접 게시를 눌러주세요.")
    }

    private fun find(root: AccessibilityNodeInfo, match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        var visited = 0
        while (queue.isNotEmpty() && visited++ < 3000) {
            val n = queue.removeFirst()
            if (match(n)) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return null
    }

    override fun onInterrupt() {}
}
