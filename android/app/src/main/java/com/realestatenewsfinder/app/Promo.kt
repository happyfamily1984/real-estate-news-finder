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
        "평촌·관양동 시세 정보방", "평촌역·관양동 아파트 시세방", "평촌 아파트·오피스텔 시세 정보방",
        "관양동 실거래 정보방", "평촌 재건축·시세 오픈톡", "평촌역 시세 정보방",
    )
    private val T_GIVE = listOf(
        "새 실거래 뜨면 제일 먼저 알려줘", "여기 못 올리는 자세한 자료는 방에서 풀어", "재건축 소식이랑 실거래 정리해서 올려",
        "단지별 실거래·호가 정리 받아봐", "궁금한 단지 물어보면 답해줄게", "신고가·전세 흐름 바로바로 공유해",
    )
    private val T_CALL = listOf("들어와", "놀러 와", "편하게 들어와", "같이 보자", "익명으로 들어와도 돼", "링크 눌러")

    private val B_HEAD = listOf("📢 오픈톡 정보방 안내", "💬 평촌 시세 정보방 안내", "🔔 실거래 소식 먼저 받기", "🏠 평촌·관양동 이웃 정보방", "📌 함께 보는 시세 정보방")
    private val B_GIVE = listOf(
        "새로 신고된 실거래가와 매물 흐름을 정리해 먼저 알려 드립니다.",
        "블로그에 다 싣지 못한 단지별 자료를 정기적으로 공유해 드립니다.",
        "재건축·리모델링 진행 소식과 실거래 정리를 꾸준히 올려 드립니다.",
        "평촌역·관양동 아파트와 오피스텔의 실거래·호가 흐름을 정리해 드립니다.",
        "궁금하신 단지를 남겨 주시면 자료를 찾아 답해 드립니다.",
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
    fun threadShort(): String = "📢 평촌 시세 정보방 👉 $LINK"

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

    /** 올릴 곳에 맞춰 붙임 (오픈톡은 그대로) */
    fun apply(p: Platform, text: String, seed: Int): String = when (p) {
        Platform.THREADS -> withThread(text, seed)
        Platform.BLOG -> withBlog(text, seed)
        else -> text
    }
}

/** 글 칸 아래: 오픈톡 홍보 문구 켜고 끄기 + 지금 붙을 문구 + '다른 문구' */
@Composable
fun PromoRow(platform: Platform, on: Boolean, onToggle: (Boolean) -> Unit, seed: Int, onNext: () -> Unit) {
    if (platform == Platform.OPENTALK) return
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("오픈톡 방 홍보 넣기", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(if (on) (if (platform == Platform.BLOG) Promo.blog(seed) else Promo.thread(seed)) else "글 끝에 오픈톡 방 홍보를 붙이지 않아요", fontSize = 12.sp, lineHeight = 17.sp, color = muted)
        }
        Switch(checked = on, onCheckedChange = onToggle)
    }
    if (on) TextButton(onClick = onNext) { Text("다른 홍보 문구") }
}
