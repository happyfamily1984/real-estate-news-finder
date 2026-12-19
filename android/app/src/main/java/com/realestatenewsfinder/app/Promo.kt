package com.realestatenewsfinder.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 스레드·블로그 글 끝에 붙이는 오픈톡 방 홍보 문구. 매번 조금씩 다르게 (여는 말 × 방 소개 × 혜택 × 부르는 말 조합).
 * 스레드는 반말, 블로그는 존댓말. 오픈톡에 올릴 때는 붙이지 않음 (이미 그 방이니까).
 */
object Promo {
    const val LINK = "https://open.kakao.com/o/pW1L16Xi"
    const val ROOM = "안양 평촌역·관양동 아파트·오피스텔 시세 정보방"

    private val T_OPEN = listOf("📢", "💬", "🔔", "👉", "📌", "🏠")
    private val T_ROOM = listOf(
        "평촌·관양동 부동산 정보방", "평촌역·관양동 정보 오픈톡", "평촌 아파트·오피스텔 정보방",
        "평촌 사는 사람들 부동산방", "평촌·관양동 오픈톡", "평촌역 부동산 정보방",
    )
    private val T_GIVE = listOf(
        "시세에 재건축·청약·대출 소식까지 한 방에서 다 봐",
        "재건축·리모델링 진행 상황, 방에서 먼저 풀어",
        "청약·분양 일정이랑 경매 물건도 챙겨서 올려",
        "대출·세금·정책 바뀌면 쉽게 정리해줄게",
        "전월세 계약 전에 볼 것, 궁금한 거 물어보면 답해줄게",
        "실거래부터 동네 개발 소식까지 정리해서 올려",
        "여기 다 못 쓴 자세한 자료는 방에서 풀어",
        "집 살 때·구할 때 궁금한 거 편하게 물어봐",
    )
    private val T_CALL = listOf("들어와", "놀러 와", "편하게 들어와", "같이 보자", "익명으로 들어와도 돼", "링크 눌러")

    private val B_HEAD = listOf("📢 오픈톡 정보방 안내", "💬 평촌 부동산 정보방 안내", "🔔 평촌 소식 먼저 받기", "🏠 평촌·관양동 이웃 정보방", "📌 함께 보는 평촌 정보방")
    private val B_GIVE = listOf(
        "시세는 물론 재건축·리모델링, 청약·분양, 대출·세금 소식까지 한곳에서 정리해 드립니다.",
        "재건축·리모델링 진행 상황과 동네 개발 소식을 빠르게 전해 드립니다.",
        "청약·분양 일정과 경매 물건, 바뀌는 대출·세금 정책을 알기 쉽게 정리해 드립니다.",
        "전월세 계약 전에 꼭 확인할 점과 매매 때 챙길 것을 짚어 드립니다.",
        "블로그에 다 싣지 못한 자세한 자료를 정기적으로 공유해 드립니다.",
        "집을 사거나 구하실 때 궁금하신 점을 남겨 주시면 자료를 찾아 답해 드립니다.",
    )
    private val B_CALL = listOf(
        "익명으로 편하게 들어오셔도 됩니다.", "부담 없이 들어와 보세요.", "관심 있으신 분은 편하게 오세요.",
        "아래 링크로 바로 들어오실 수 있습니다.", "평촌에 관심 있는 분이라면 누구나 환영합니다.",
    )

    private fun <T> List<T>.at(seed: Int, salt: Int): T = this[java.util.Random(seed.toLong() * 31L + salt).nextInt(size)]

    /** 스레드용 (반말). 짧은 한 덩어리 */
    fun thread(seed: Int): String =
        "${T_OPEN.at(seed, 1)} ${T_ROOM.at(seed, 2)}: ${T_GIVE.at(seed, 3)}. ${T_CALL.at(seed, 4)} 👇\n$LINK"

    /** 500자가 넘으면 쓰는 가장 짧은 꼴 */
    fun threadShort(): String = "📢 평촌 부동산 정보방 👉 $LINK"

    /** 블로그용 (존댓말) */
    fun blog(seed: Int): String =
        "${B_HEAD.at(seed, 5)}\n'$ROOM'에서 ${B_GIVE.at(seed, 6)}\n${B_CALL.at(seed, 7)}\n👉 $LINK"

    /** 스레드 글 끝에 붙임. 이미 링크가 있으면 그대로, 500자를 넘으면 짧은 꼴 */
    fun withThread(text: String, seed: Int, limit: Int = 500): String {
        val t = text.trimEnd()
        if (t.contains("open.kakao.com")) return t
        val full = "$t\n\n${thread(seed)}"
        return if (full.length <= limit) full else "$t\n\n${threadShort()}"
    }

    /** 블로그 본문에 붙임: 맨 끝이 태그(#…) 단락이면 그 앞에 */
    fun withBlog(body: String, seed: Int): String {
        val b = body.trimEnd()
        if (b.contains("open.kakao.com")) return b
        val paras = b.split("\n\n")
        val promo = blog(seed)
        return if (paras.size > 1 && paras.last().trimStart().startsWith("#"))
            (paras.dropLast(1) + promo + paras.last()).joinToString("\n\n")
        else "$b\n\n$promo"
    }

    /** 설정에서 고른 올릴 곳별 켜기 */
    fun isOn(prefs: Prefs, p: Platform) = when (p) { Platform.THREADS -> prefs.threadPromo; Platform.BLOG -> prefs.blogPromo; else -> false }
    fun setOn(prefs: Prefs, p: Platform, v: Boolean) { when (p) { Platform.THREADS -> prefs.threadPromo = v; Platform.BLOG -> prefs.blogPromo = v; else -> {} } }

    /** 스레드 링크를 첫 댓글로 넣는지 */
    fun asComment(prefs: Prefs, p: Platform, on: Boolean) = on && p == Platform.THREADS && prefs.threadPromoComment

    /** 본문 (첫 댓글 방식이면 본문에는 안 붙임) */
    fun body(prefs: Prefs, p: Platform, text: String, seed: Int, on: Boolean) = if (!on || asComment(prefs, p, on)) text else apply(p, text, seed)

    /** 첫 댓글로 넣을 홍보 문구 (첫 댓글 방식이 아니면 null) */
    fun comment(prefs: Prefs, p: Platform, text: String, seed: Int, on: Boolean) =
        if (asComment(prefs, p, on) && !text.contains("open.kakao.com")) thread(seed) else null

    /** 올릴 곳에 맞춰 붙임 (오픈톡은 그대로) */
    fun apply(p: Platform, text: String, seed: Int): String = when (p) {
        Platform.THREADS -> withThread(text, seed)
        Platform.BLOG -> withBlog(text, seed)
        else -> text
    }
}

/** 글 칸 아래: 오픈톡 홍보 문구 켜고 끄기 + 지금 붙을 문구 + '다른 문구' */
@Composable
fun PromoRow(platform: Platform, on: Boolean, onToggle: (Boolean) -> Unit, seed: Int, onNext: () -> Unit, asComment: Boolean = false) {
    if (platform == Platform.OPENTALK) return
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if (on && asComment) "오픈톡 방 홍보 넣기 (첫 댓글로)" else "오픈톡 방 홍보 넣기", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(if (on) (if (platform == Platform.BLOG) Promo.blog(seed) else (if (asComment) "첫 댓글: " else "") + Promo.thread(seed)) else "글 끝에 오픈톡 방 홍보를 붙이지 않아요", fontSize = 12.sp, lineHeight = 17.sp, color = muted)
        }
        Switch(checked = on, onCheckedChange = onToggle)
    }
    if (on) TextButton(onClick = onNext) { Text("다른 홍보 문구") }
}
