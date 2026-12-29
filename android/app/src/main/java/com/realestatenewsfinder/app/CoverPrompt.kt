package com.realestatenewsfinder.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * 첫 이미지(표지)를 외부 AI(ChatGPT·Gemini 등)로 만들기 위한 프롬프트.
 * 앱이 규칙으로 만듦(AI 키 필요 없음): 글의 주제·지역·핵심 숫자는 그대로 넣고,
 * 그림 꼴·색·구도·장면은 날짜·글·계정·'다른 프롬프트'에 따라 바뀌어 표지가 매번 달라짐.
 */
object CoverPrompt {
    private val EMOJI = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{FE0F}]")

    val STYLES = listOf(
        "부드러운 조명의 3D 아이소메트릭 일러스트", "잡지 표지 같은 고급스러운 사진풍", "깔끔한 플랫 벡터 인포그래픽",
        "맑은 수채화풍 도시 풍경", "굵은 글자가 주인공인 미니멀 타이포 포스터", "해 질 녘 도시 야경 사진풍",
        "종이를 오려 붙인 콜라주", "말랑한 클레이 3D 미니어처", "레트로 1980년대 포스터", "스위스 스타일 그리드 포스터",
        "네온사인이 빛나는 사이버 도시 일러스트", "연필 스케치 위에 색을 살짝 칠한 그림", "유리처럼 반투명한 글래스모피즘 그래픽",
        "두 가지 색만 쓴 리소그래프 인쇄 느낌", "항공 사진처럼 위에서 내려다본 실사풍", "동화책 같은 따뜻한 일러스트",
        "신문 1면 같은 흑백 사진과 굵은 헤드라인", "아이소메트릭 픽셀 아트", "건축 도면과 설계도 느낌", "팝아트 만화 컷",
        "고급 부동산 브로슈어 사진풍", "새벽 안개 낀 도시의 시네마틱 사진", "유화 붓 터치 풍경화", "기하학 도형으로 만든 추상 포스터",
    )
    val PALETTES = listOf(
        "남색과 금색", "하늘색과 흰색", "짙은 초록과 크림색", "주황과 남색 대비", "연한 회색과 빨간 포인트", "보라와 민트",
        "검정과 형광 노랑", "베이지와 테라코타", "청록과 산호색", "버건디와 아이보리", "파스텔 분홍과 하늘색", "숲 초록과 황토색",
        "흑백에 빨간 포인트 하나", "노을빛 주황과 보라", "차콜과 은색", "올리브와 머스터드",
    )
    val LAYOUTS = listOf(
        "큰 제목은 위쪽 3분의 1에, 그림은 아래쪽에", "왼쪽에 큰 제목을 왼쪽 정렬, 오른쪽에 그림",
        "가운데에 핵심 숫자를 아주 크게, 제목은 그 위에", "그림을 화면 가득 깔고, 아래쪽 반투명 띠 위에 제목",
        "화면을 대각선으로 나눠 한쪽에 제목, 다른 쪽에 그림", "위아래 두 칸으로 나눠 위에는 그림, 아래 색 띠에 제목과 숫자",
        "가운데 큰 원 안에 그림, 원 둘레를 따라 제목", "잡지 표지처럼 맨 위에 제목, 인물 대신 건물이 가운데",
        "카드 세 장을 겹쳐 놓은 듯한 구성, 맨 앞 카드에 제목", "포스터 가장자리를 두꺼운 테두리로 두르고 안쪽에 제목과 그림",
    )
    val MOODS = listOf(
        "차분하고 믿음직한", "밝고 경쾌한", "고급스럽고 묵직한", "따뜻하고 친근한", "선명하고 대담한",
        "깔끔하고 세련된", "희망찬 아침 같은", "조용한 밤 같은", "활기찬 주말 같은", "담백하고 정돈된",
    )
    val LIGHTS = listOf(
        "부드러운 아침 햇살", "해 질 녘 금빛 역광", "흐린 날의 부드러운 확산광", "밤의 도시 불빛", "스튜디오 조명처럼 또렷한 빛",
        "창으로 들어오는 오후 햇살", "푸른 새벽빛", "네온 반사광",
    )
    val VIEWS = listOf(
        "눈높이에서 정면으로", "아래에서 올려다본", "높은 곳에서 내려다본", "약간 비스듬한 3/4 각도", "멀리서 넓게 잡은", "가까이 다가간",
    )
    val FONTS = listOf(
        "굵고 각진 고딕", "둥근 고딕", "명조 계열의 단정한 글씨", "손글씨 느낌의 붓글씨", "좁고 높은 콘덴스 고딕",
        "두꺼운 외곽선이 있는 글씨", "형광펜으로 밑줄 친 듯한 글씨", "신문 헤드라인 같은 글씨",
    )
    val EXTRAS = listOf(
        "작은 그래프 아이콘 몇 개", "점선 화살표", "종이 질감", "가벼운 그림자", "작은 나무와 공원", "하늘에 뜬 구름 몇 점",
        "도시 지도 무늬 배경", "반짝이는 작은 점들", "격자무늬 배경", "아무 장식 없이 여백 넉넉하게",
    )
    /** 후킹: 스크롤을 멈추게 하는 강한 연출 (하나를 골라 그림 전체에 입힘) */
    val HOOKS = listOf(
        "유튜브 썸네일처럼 강렬한 대비와 큰 글씨", "속보 뉴스 화면처럼 빨간 띠와 긴박한 느낌", "숫자가 화면 밖으로 튀어나올 듯한 입체 강조",
        "스포트라이트 하나가 핵심 숫자만 비추는 어두운 무대", "경고 테이프처럼 노랑·검정 사선 띠를 두른 구성", "폭발하듯 퍼지는 방사형 빛줄기 배경",
        "로켓처럼 위로 치솟는 굵은 화살표가 화면을 가로지름", "형광펜으로 핵심 숫자에 굵게 줄을 그은 듯한 강조", "잡지 표지 특종처럼 큰 제목이 화면을 꽉 채움",
        "온도계가 끝까지 올라간 듯한 뜨거운 빨강 그라데이션", "타임스퀘어 전광판처럼 빛나는 숫자", "번개 같은 사선 구도로 시선이 숫자에 꽂힘",
    )
    /** 글에 실제로 있는 말만 배지로 씀 (지어낸 말 금지) */
    private val BADGES = listOf("신고가", "최고가", "역대 최고", "3년 중 최고", "반전", "주의", "급등", "하루 만에", "0건", "1건뿐")

    /** 카메라·렌즈 (사진풍일 때 실제 촬영처럼, 그림풍이면 시점 참고) */
    val LENSES = listOf(
        "24mm 광각 렌즈로 건물이 웅장하게 솟아 보이게", "35mm 렌즈의 자연스러운 다큐멘터리 시선", "85mm 망원으로 배경을 압축해 건물이 겹겹이 쌓여 보이게",
        "틸트시프트 렌즈로 도시가 정교한 미니어처처럼", "드론으로 120m 상공에서 내려다본 항공 촬영", "50mm 렌즈, 조리개 f/1.8의 얕은 심도로 숫자 판에 초점",
        "초광각 16mm로 하늘까지 크게 담은 시원한 구도", "100mm 매크로로 열쇠·서류 같은 소품 질감을 아주 가까이",
    )
    /** 색보정 (시네마 컬러 그레이딩) */
    val GRADES = listOf(
        "시네마틱 틸 앤 오렌지 색보정", "고급 잡지 화보 같은 깨끗하고 밝은 톤", "넷플릭스 다큐멘터리 같은 깊고 차분한 톤",
        "코닥 포트라 필름 느낌의 따뜻한 톤과 은은한 그레인", "고대비 흑백에 한 가지 색만 살린 컬러 스플래시", "애플 광고 같은 미니멀하고 정갈한 톤",
        "블레이드 러너 같은 네온 사이버 톤", "골든아워의 꿀빛 따뜻한 톤",
    )

    val OPENINGS = listOf(
        "부동산 정보 계정에 올릴 표지 이미지 1장을 만들어 줘.", "SNS에 올릴 부동산 정보 표지 이미지를 1장 그려 줘.",
        "아래 조건으로 부동산 시세 글의 첫 이미지를 만들어 줘.", "스레드·블로그용 부동산 표지 이미지 1장 부탁해.",
        "부동산 데이터 글에 쓸 눈에 띄는 표지 1장을 만들어 줘.",
    )

    /** 주제별 장면 (여러 가지 중 하나를 고름) */
    private fun scenes(all: String): List<String> = when {
        "경매" in all -> listOf(
            "법원 경매 나무 망치 옆에 놓인 작은 아파트 모형과 서류 봉투", "법원 건물 계단 앞에서 올려다본 아파트 단지, 앞쪽에 경매 망치",
            "경매 입찰표와 돋보기, 뒤로 흐릿한 아파트", "저울 위에 아파트 모형, 옆에 경매 망치", "경매 번호표를 든 손과 멀리 보이는 아파트 단지",
            "사건 서류철이 쌓인 책상 위 경매 망치와 아파트 열쇠")
        Regex("월세|전세|전월세|임대|임차").containsMatchIn(all) -> listOf(
            "열쇠 꾸러미와 달력이 놓인 밝은 오피스텔 창가", "현관문 앞에 걸린 열쇠와 집 모양 열쇠고리, 뒤로 고층 건물",
            "이삿짐 상자 몇 개와 햇살 드는 빈 거실 창가", "계약서와 열쇠가 놓인 탁자, 창밖으로 도시", "창문마다 불이 켜진 오피스텔 건물을 밖에서 본 장면",
            "현관 도어록과 집 열쇠, 신발장 위 작은 화분")
        Regex("분양|청약").containsMatchIn(all) -> listOf(
            "모델하우스 단지 모형과 청약 신청서", "공사 중인 고층 건물 위로 뜬 크레인과 새 아파트 조감도", "새 아파트 단지 조감도를 펼친 테이블",
            "타워크레인 여러 대가 선 공사 현장의 아침", "당첨 번호표와 새집 열쇠")
        Regex("재건축|리모델링|정비").containsMatchIn(all) -> listOf(
            "낡은 아파트와 그 위로 겹쳐 보이는 새 아파트 조감도", "타워크레인과 오래된 아파트가 함께 있는 풍경", "설계도 위에 놓인 아파트 모형과 안전모",
            "옛 아파트 사진에서 새 아파트 그림으로 넘어가는 반반 구성", "높아지는 계단 모양의 건물 실루엣", "오래된 단지 위로 떠오르는 새 스카이라인")
        Regex("자금|대출|얼마|예산|금리").containsMatchIn(all) -> listOf(
            "계산기와 지폐·동전 더미 옆의 작은 집 모형", "저울 한쪽에 집, 다른 쪽에 동전 더미", "통장과 계산기, 집 열쇠가 놓인 책상",
            "동전을 쌓아 만든 계단 위의 작은 집", "돼지 저금통과 아파트 모형")
        Regex("오픈채팅|정보방|오픈톡").containsMatchIn(all) -> listOf(
            "스마트폰 채팅 화면에서 튀어나오는 집과 그래프 아이콘들", "여러 사람의 말풍선이 도시 위로 모이는 장면", "휴대폰을 든 손과 화면 속 아파트 지도",
            "동네 지도 위에 핀이 꽂히고 말풍선이 뜬 장면", "커피잔 옆 휴대폰에 뜬 부동산 소식")
        Regex("변동률|지수|통계|지역별|전국|시도").containsMatchIn(all) -> listOf(
            "한국 지도 윤곽 위로 솟은 막대그래프", "여러 도시 스카이라인 위에 겹쳐진 선 그래프", "온도계처럼 오르내리는 그래프와 아파트",
            "지역별 색이 다른 한국 지도와 화살표", "대시보드 화면처럼 정리된 숫자 판과 도시")
        else -> listOf(
            "고층 아파트 단지와 위아래로 움직이는 화살표 그래프", "돋보기로 들여다본 아파트 단지와 가격표", "아파트 단지 위로 그려진 상승 곡선",
            "가격표가 붙은 아파트 모형들이 나란히 선 장면", "창문 불빛이 켜진 아파트와 떠 있는 숫자 말풍선", "공원 너머로 보이는 아파트 단지의 오후")
    }

    /**
     * 제목이 말하는 내용을 그림 하나로 보여주는 비유 장면 (제목의 낱말로 고름, 앞에 나온 주제가 먼저).
     * 그냥 건물·집 사진이 아니라 '무엇이 어떻게 됐는지'가 그림의 주인공이 되게.
     */
    private val METAPHORS: List<Pair<Regex, List<String>>> = listOf(
        Regex("양도세|세금|비과세|취득세|보유세|종부세|재산세|과세") to listOf(
            "같은 크기의 돈다발 두 개: 한쪽은 그대로, 다른 쪽은 세금 고지서 모양의 큰 가위에 크게 잘려 나가는 장면",
            "'0원' 영수증과 두툼한 세금 고지서가 저울 양쪽에 올라 한쪽으로 확 기운 장면",
            "집 모양 돼지 저금통에서 동전이 세금 깔때기로 빠져나가는 장면, 옆에는 마개를 꽉 막은 저금통",
            "달력의 '2년 거주' 칸에 빨간 동그라미, 그 칸을 채우면 세금 고지서가 찢겨 날아가는 장면"),
        Regex("분담금|추가 ?부담|부담금") to listOf(
            "새 아파트 열쇠를 받으려고 무거운 돈 가방을 들어 올리는 손, 가방에 붙은 큰 가격표",
            "저울 한쪽에 새 아파트 모형, 다른 쪽에 쌓아 올린 돈 상자"),
        Regex("이주|이사|비우는") to listOf(
            "오래된 단지에서 길게 줄지어 나가는 이삿짐 트럭 행렬, 창문 불이 하나둘 꺼지는 단지",
            "빈 집 현관 앞에 쌓인 이삿짐 상자와 '이주' 달력, 멀리 새 단지 조감도"),
        Regex("입주|새집|몰린") to listOf(
            "커다란 달력의 한 달 칸에 새집 열쇠가 수북이 몰려 쌓인 장면",
            "새 아파트 현관문 앞에 길게 늘어선 이삿짐 상자들"),
        Regex("순서|일정|앞당|당겨|늦어|밀려|D-\\d|고시|지정") to listOf(
            "커다란 순서표 판에서 블록들이 앞 칸으로 확 당겨지는 장면, 움직이는 방향을 굵은 화살표로",
            "벽시계와 달력 앞에 놓인 재건축 단지 모형, 달력 장이 빠르게 넘어가는 장면"),
        Regex("빠졌|내렸|하락|떨어|낮[다아]|급락|▼|−\\d|-\\d") to listOf(
            "가격표가 달린 아파트 모형이 계단 아래로 굴러 내려가는 장면",
            "아파트 위로 굵은 빨간 화살표가 아래로 꺾여 꽂히는 장면"),
        Regex("신고가|최고가|올랐|뛰었|상승|급등|▲|\\+\\d") to listOf(
            "가격표를 단 아파트가 로켓처럼 위로 치솟는 장면, 아래로 이전 가격표가 작게 남음",
            "아파트 모형이 계단을 한 번에 여러 칸 뛰어오르는 장면"),
        Regex("대출|금리|이자|DSR|LTV") to listOf(
            "집 열쇠에 무거운 쇠사슬과 이자 계산기가 매달린 장면",
            "은행 창구 앞에서 점점 좁아지는 대출 문, 그 너머의 작은 집"),
        Regex("주의|조심|함정|놓치|손해|날린") to listOf(
            "계약서 위에 찍힌 큰 빨간 경고 도장과 돋보기로 확대된 작은 글씨",
            "집 열쇠를 집으려는 손 바로 앞에 숨어 있는 쥐덫"),
        Regex("전세|월세|보증금|임대") to listOf(
            "보증금 돈다발을 금고처럼 지키는 집 모양 방패",
            "계약서와 집 열쇠, 그 위에 우산처럼 씌워진 보호막"),
    )
    /** moves = false면 오름·내림 그림은 빼고 고름 (여러 대상을 비교하는 글은 비교 그림이 더 맞음) */
    fun metaphors(title: String, moves: Boolean = true): List<String> {
        val hits = METAPHORS.filter { moves || (it.second.none { s -> "화살표가 아래로" in s || "로켓처럼" in s }) }
            .mapNotNull { (re, l) -> re.find(title)?.let { it.range.first to l } }.sortedBy { it.first }
        return hits.firstOrNull()?.second.orEmpty()
    }

    /** 비교 글이면 그림 자체가 대비가 되게 (반반 화면, 높이가 다른 건물 막대, 시상대…) */
    val COMPARE_SCENES = listOf(
        "화면을 세로로 반 갈라 한쪽은 밝고 활기찬 아파트, 다른 쪽은 어둡고 가라앉은 아파트로 정반대 분위기",
        "높이가 서로 다른 아파트 건물들이 막대그래프처럼 나란히 서서, 건물 높이가 곧 숫자 크기",
        "1·2·3등 시상대 위에 각각 아파트 모형이 올라선 장면, 꼴찌는 시상대 아래 바닥에",
        "커다란 저울 양쪽에 아파트 모형, 한쪽으로 확 기운 저울",
        "결승선을 먼저 통과하는 아파트와 한참 뒤처진 아파트의 달리기 경주",
        "같은 출발선에서 하나는 로켓처럼 치솟고 하나는 아래로 꺾이는 두 개의 굵은 화살표",
        "엘리베이터 층수 표시판처럼 대상마다 다른 층에 멈춘 숫자판이 나란히",
    )

    val COMPARE_LAYOUTS = listOf(
        "맨 위에 제목, 그 아래 화면 전체를 비교 그림으로 (대상들이 가로로 나란히)",
        "가운데 굵은 'VS' 선으로 좌우를 가르고 제목은 맨 위 띠에",
        "왼쪽에서 오른쪽으로 순위대로 늘어선 비교 그림, 제목은 위쪽 3분의 1",
        "위쪽 절반은 제목과 강조 숫자, 아래쪽 절반은 대상들을 한 줄로 세운 비교 그림",
    )

    /** 글에서 비교 대상과 숫자를 뽑음: '- 평촌 3.3㎡당: 3,524만 → 5,017만 (+42.4%)' → "평촌 +42%". 제목의 'A vs B'도 */
    fun compares(title: String, text: String): List<String> {
        val out = linkedMapOf<String, String>()
        val line = Regex("^[-·•]?\\s*([가-힣A-Za-z]{2,6})(?:\\s+[^:]{0,10})?:[^\\n]*?\\(([+\\-−]?\\d[\\d.]*)%\\)")
        for (raw in text.lines()) {
            val m = line.find(raw.trim()) ?: continue
            val name = m.groupValues[1]
            if (name in out) break // 같은 이름이 다시 나오면 다음 표가 시작된 것
            val v = m.groupValues[2].replace('−', '-').toDoubleOrNull() ?: continue
            out[name] = (if (v > 0) "+" else if (v < 0) "−" else "") + "%.0f".format(kotlin.math.abs(v)) + "%"
        }
        if (out.size >= 2) {
            val l = out.entries.toList()
            val pick = if (l.size <= 3) l else listOf(l[0], l[1], l.last())
            return pick.map { "${it.key} ${it.value}" }
        }
        val vs = title.replace(EMOJI, "").split(Regex("\\s+(vs|VS|대)\\s+"))
        return if (vs.size == 2) vs.map { it.substringAfter(':').replace(Regex("\\(.*?\\)"), "").trim().take(14).trim() } else emptyList()
    }

    /** 지역이 드러나는 배경 (실제 건물을 똑같이 그리지는 않게) */
    private fun place(all: String): String = when {
        Regex("평촌|관양|안양|한가람|공작부영|아크로타워|더퍼스트").containsMatchIn(all) -> "안양 평촌역 일대 고층 아파트·오피스텔이 있는 도시 풍경 (실제 건물을 똑같이 그리지 말고 분위기만)"
        else -> "한국 수도권 도시 풍경 (특정 건물을 똑같이 그리지 말 것)"
    }

    private val REGION_WORD = Regex("^(서울|경기|인천|부산|대구|대전|광주|울산|세종|강원|충북|충남|전북|전남|경북|경남|제주|[가-힣]+(특별시|광역시|도|시|군|구|동|읍|면))$")

    /** 표지 큰 제목: 단지 이름·주제가 주인공. 앞에 붙은 지역 이름(시·구·동)은 빼고, 26자를 넘으면 낱말 단위로 자름(끝에 'vs'·'와' 같은 잇는 말은 남기지 않음) */
    fun headline(name: String): String {
        var t = name.replace(EMOJI, "").replace(Regex("\\(.*?\\)"), "").replace("·", " ").replace("|", " ").replace(Regex("\\s+"), " ").trim()
        val words = t.split(" ")
        val lead = words.takeWhile { REGION_WORD.matches(it) }.size
        if (lead in 1 until words.size) t = words.drop(lead).joinToString(" ")
        if (t.length <= MAX_HEAD) return t
        val out = mutableListOf<String>()
        for (w in t.split(" ")) { if (out.sumOf { it.length + 1 } + w.length > MAX_HEAD && out.isNotEmpty()) break; out += w }
        while (out.size > 1 && out.last().lowercase() in setOf("vs", "와", "과", "및", "대비", "그리고")) out.removeAt(out.size - 1)
        return out.joinToString(" ").ifBlank { t.take(MAX_HEAD) }
    }

    const val MAX_HEAD = 26

    /** 숫자 + 단위. '216~270만'처럼 범위도 하나로 */
    private val NUM = Regex("[+\\-−]?\\d[\\d,.]*(~\\d[\\d,.]*)?\\s*(억(\\s*\\d[\\d,]*만)?|만원?|%|건|곳|배)")

    const val MAX_FIG = 34

    /** 글에 적힌 자료 기준일: '2026-11-22', '2026.11.22', '2026년 11월 22일', '(11/22)' 꼴. 없으면 null */
    fun asOf(text: String, today: LocalDate): LocalDate? {
        Regex("(20\\d{2})[-.](\\d{1,2})[-.](\\d{1,2})").findAll(text).mapNotNull { m -> runCatching { LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull() }.filter { !it.isAfter(today) }.maxOrNull()?.let { return it }
        Regex("(20\\d{2})년 (\\d{1,2})월 (\\d{1,2})일").findAll(text).mapNotNull { m -> runCatching { LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull() }.filter { !it.isAfter(today) }.maxOrNull()?.let { return it }
        Regex("(?<![\\d/])(\\d{1,2})/(\\d{1,2})(?![\\d/])").findAll(text).mapNotNull { m -> runCatching { LocalDate.of(today.year, m.groupValues[1].toInt(), m.groupValues[2].toInt()).let { d -> if (d.isAfter(today)) d.minusYears(1) else d } }.getOrNull() }.maxOrNull()?.let { return it }
        return null
    }

    /** 글에서 표지에 넣을 핵심 숫자 줄 (최대 2개, 줄마다 22자 안팎). 목록 줄(·, -)과 %·금액이 든 줄을 먼저 씀 */
    fun figures(text: String, title: String = "", skip: Set<String> = emptySet()): List<String> {
        val inTitle = nums(title)
        data class Line(val text: String, val listed: Boolean)
        val lines = text.replace(EMOJI, "").lines().map { raw ->
            val t = raw.trim()
            Line(t.trimStart('·', '-', '•', '✔', '■', '▶', '◆', '▣', '→', ' ').trim(), t.isNotEmpty() && t[0] in "·-•✔")
        }.filter { it.text.isNotEmpty() && NUM.containsMatchIn(it.text) && !GLOSS.containsMatchIn(it.text) && !it.text.startsWith("자료") && !it.text.startsWith("#") && !it.text.startsWith("http") && !it.text.startsWith("※") }
        fun short(l: String): String {
            // "라벨: 처음 값 → … → 마지막 값 (+14%)" 꼴은 라벨 + '처음 → 마지막' + 괄호 속 %. 비교(실거래 → 호가)가 둘 다 남게
            val label = l.substringBefore(':', "").replace(Regex("\\(.*?\\)"), "").replace(Regex("\\s+"), " ").trim().takeIf { ':' in l && it.length in 1..16 }
            val rest = if (label != null) l.substringAfter(':') else l
            val pct = Regex("\\(([^)]*%[^)]*)\\)").find(rest)?.groupValues?.get(1)?.let { Regex("[+\\-−]?\\d[\\d.]*(~\\d[\\d.]*)?%").find(it)?.value }
            val plain = rest.replace(Regex("\\(.*?\\)"), "")
            // 화살표 바로 앞 숫자가 '처음 값' (앞쪽 숫자는 오늘 값일 수 있음: "5억3,000만원. 직전 5억6,000만원 → 5억3,000만원")
            val segs = plain.split('→')
            val steps = segs.mapIndexed { i, seg -> (if (i == 0) NUM.findAll(seg).lastOrNull() else NUM.find(seg))?.value?.trim() }
                .let { st -> if (st.size >= 2 && st.first() != null && st.first() == st.last()) listOf(st.last()) else st }
            // 월세는 '보증금/월세'가 같이 보여야 뜻이 통함
            val rent = Regex("월\\s*(\\d[\\d,]*만)").find(plain)?.groupValues?.get(1)
            val value = if (steps.size >= 2 && steps.first() != null && steps.last() != null) "${steps.first()} → ${steps.last()}"
                else NUM.find(plain)?.value?.trim()?.let { v -> if (rent != null && !v.endsWith(rent)) "$v/월 $rent" else v } ?: plain.trim().take(10)
            if (label != null) return listOfNotNull(label, value, pct?.let { "($it)" }).joinToString(" ").take(MAX_FIG)
            if (steps.size >= 2 && steps.first() != null && steps.last() != null) return "$value${pct?.let { " ($it)" }.orEmpty()}"
            if (l.length <= 22) return l
            // 쉼표·마침표로 자르되 숫자 속 점·쉼표(6.3억, 3,000만)는 자르지 않음
            val clause = l.split(Regex("(?<!\\d)[,.]|[,.](?!\\d)")).firstOrNull { NUM.containsMatchIn(it) }?.trim().orEmpty()
            if (clause.length in 1..22) return clause
            val m = NUM.find(plain) ?: return plain.trim().take(22)
            val before = plain.substring(0, m.range.first).split(Regex("[\\s,:(]+")).filter { it.isNotBlank() }.takeLast(3).joinToString(" ")
            return "$before ${m.value.trim()}".trim().take(24)
        }
        // 변화를 말하는 줄(→, 올랐다, 차이…)과 %가 든 줄이 먼저. 점수가 같으면 뒤쪽(최근) 줄이 먼저
        val change = Regex("→|올|오른|내렸|내린|떨어|벌어|차이|보다|상승|하락|증가|감소|뛰")
        // 제목에 나온 숫자가 든 줄이 가장 먼저 (제목의 후킹을 표지 숫자가 받쳐 줌)
        fun score(l: Line) = (if (inTitle.isNotEmpty() && nums(l.text).any { it in inTitle }) 5 else 0) + (if (change.containsMatchIn(l.text)) 3 else 0) + (if ("%" in l.text) 2 else 0) + (if ("억" in l.text || "만" in l.text) 1 else 0) + (if (l.listed) 1 else 0) - (if ("보증금" in l.text && Regex("월\\s*\\d").containsMatchIn(l.text)) 2 else 0)
        val ranked = lines.withIndex().sortedWith(compareByDescending<IndexedValue<Line>> { score(it.value) }.thenByDescending { it.index }).map { it.value }
        return ranked.map { short(it.text).trimEnd('.', '!', '?', ' ') }.distinct().filter { f -> val n = nums(f); n.isEmpty() || !skip.containsAll(n) }.take(2)
    }

    /** 용어 풀이 줄 ("식: 대출 한도 = …", "내 돈: …", "뜻: …"). 표지에 "식 6억"처럼 뜻 없는 숫자가 나오지 않게 뺌 */
    private val GLOSS = Regex("^(뜻|식|계산식|공식|예|예시|내 돈|의미|주의)\\s*:")

    /** 긴 제목의 쉼표 뒤 (후킹 부분): "평촌 리모델링 한가람세경 8억4천, 연봉 5천이면 현금 6억4천" → 큰 제목은 앞, 이건 강조 숫자로 */
    fun rest(title: String): String? {
        val clean = title.replace(EMOJI, "").replace(Regex("\\(.*?\\)"), "").replace(Regex("\\s+"), " ").trim()
        if (':' in clean || clean.length <= MAX_HEAD) return null
        val i = Regex("(?<!\\d),|,(?!\\d)").find(clean)?.range?.first ?: return null
        val head = clean.substring(0, i).trim(); val tail = clean.substring(i + 1).trim()
        return tail.takeIf { head.length in 6..MAX_HEAD && tail.isNotBlank() && tail.length <= MAX_FIG }
    }

    private fun nums(t: String) = NUM.findAll(t).map { it.value.replace(Regex("[\\s원]"), "") }.toSet()

    /** 긴 '머리말: 핵심' 제목은 핵심을 큰 제목으로, 머리말은 작은 윗줄로 */
    fun split(title: String): Pair<String?, String> {
        val clean = title.replace(EMOJI, "").trim()
        val i = clean.indexOf(':')
        if (i <= 0 && rest(clean) != null) return null to headline(clean.substring(0, Regex("(?<!\\d),|,(?!\\d)").find(clean)!!.range.first))
        if (i <= 0 || clean.length <= MAX_HEAD) return null to headline(clean)
        val tail = headline(clean.substring(i + 1))
        val kick = clean.substring(0, i).trim()
        return if (tail.isNotBlank() && kick.isNotBlank()) kick to tail else null to headline(clean)
    }

    /** 표지 프롬프트. seed가 바뀌면 그림 꼴·색·구도·장면이 바뀜 */
    /** title: 표지 큰 제목이 될 글 제목(단지 이름·주제). context: 지역 등 배경을 고를 때만 쓰는 글 이름 */
    /** asOf: 자료 기준일. 시세 정보는 기준일이 가장 중요해서 작게라도 꼭 넣음 */
    fun build(title: String, text: String, seed: Int, context: String = "", asOf: LocalDate? = null): String {
        val all = "$title\n$context\n$text"
        // seed로 모든 요소를 따로따로 고름 → 조합이 수십만 가지라 매번 다르게 나옴
        val r = java.util.Random(seed.toLong() * 2654435761L)
        fun <T> pick(l: List<T>) = l[r.nextInt(l.size)]
        val opening = pick(OPENINGS)
        val style = pick(STYLES); val palette = pick(PALETTES); val layout0 = pick(LAYOUTS)
        val mood = pick(MOODS); val light = pick(LIGHTS); val view = pick(VIEWS); val font = pick(FONTS); val extra = pick(EXTRAS)
        val versus = compares(title, text)
        val cmpScene = pick(COMPARE_SCENES)
        val cmpLayout = pick(COMPARE_LAYOUTS)
        val meaning = metaphors(title, moves = versus.isEmpty())
        val scene = when { meaning.isNotEmpty() -> pick(meaning); versus.isNotEmpty() -> cmpScene; else -> pick(scenes(all)) }
        val layout = if (versus.isNotEmpty()) cmpLayout else layout0
        val hook = pick(HOOKS)
        val lens = pick(LENSES); val grade = pick(GRADES)
        val badge = BADGES.filter { b -> Regex("(?<![\\d,.가-힣])" + Regex.escape(b)).containsMatchIn(all) }.let { if (it.isEmpty()) null else it[r.nextInt(it.size)] }
        val (kicker, head) = split(title)
        val headNums = nums(head)
        // 큰 제목에 이미 있는 숫자만 되풀이하는 줄은 빼고, 다음으로 센 숫자를 강조
        val nums = (listOfNotNull(rest(title)) + figures(text, title, skip = headNums + rest(title)?.let { nums(it) }.orEmpty())).distinct().take(2)
        val date = asOf?.let { "${it.year}.${"%02d".format(it.monthValue)}.${"%02d".format(it.dayOfMonth)} 기준" }
        return buildString {
            appendLine(opening)
            appendLine("너는 부동산 전문 매체와 대형 광고 대행사에서 일하는 수석 아트 디렉터야. 보는 순간 '우와' 소리가 나올 만큼 완성도 높은, 실제 광고 캠페인 수준의 한 장을 만들어 줘.")
            appendLine()
            appendLine("[크기와 화질] 세로 4:5 비율, 가능한 가장 높은 해상도(4K급)로. 가장자리까지 선명하고, 노이즈·뭉개짐·이상한 손가락이나 왜곡된 건물이 없게.")
            appendLine("[그림 꼴] $style, $mood 분위기. 대충 그린 일러스트가 아니라 최상급 상업 작업물의 디테일과 질감으로.")
            appendLine("[의미] 이 그림은 제목 \"${title.replace(EMOJI, "").trim()}\"이 말하는 내용(무엇이 어떻게 됐는지)을 한눈에 보여주는 비유 장면이어야 해. 그냥 건물·집 사진처럼 만들지 말고, 제목의 핵심 대상과 변화(오름·내림·차이·세금·일정·위험 등)가 그림의 주인공이 되게. 글자를 가려도 그림만 보고 제목의 뜻이 짐작되게.")
            appendLine("[장면] $scene. 배경은 ${place(all)}. 재질(유리, 콘크리트, 나무, 금속)의 질감과 반사가 실제처럼 살아 있게.")
            appendLine("[카메라] $lens, $view 시점.")
            appendLine("[빛] $light. 빛의 방향과 그림자가 자연스럽고, 주인공(제목·숫자) 쪽으로 시선이 모이게.")
            appendLine("[색] $palette 중심, $grade.")
            appendLine("[구도] $layout. 여백과 정렬을 그리드에 맞춰 정돈하고, 시선이 제목 → 강조 숫자 → 기준일 순으로 흐르게.")
            appendLine("[후킹] $hook. 피드를 넘기다 손가락이 멈추는 첫 이미지로, 점잖은 보고서 표지가 아니라 눈에 확 띄게.")
            appendLine("[곁들일 것] $extra")
            if (versus.isNotEmpty()) {
                appendLine("[비교] 비교하는 글이라 글씨가 아니라 그림만 봐도 대비가 한눈에 보여야 해. 대상마다 크기·높이·색을 숫자 크기 순서대로 확실히 다르게, 마이너스는 아래로 꺾이게. 같은 모양을 나란히 놓아 차이가 바로 보이게.")
            }
            appendLine()
            appendLine("[이미지 안 글자] 아래 줄만, 한글 맞춤법·띄어쓰기·숫자·쉼표까지 한 글자도 틀리지 않게 그대로 넣어 줘.")
            if (kicker != null) appendLine("- 윗줄 (제목 위에 작게): \"$kicker\"")
            appendLine("- 큰 제목 (가장 크게, 이미지의 주인공): \"$head\"")
            nums.firstOrNull()?.let { appendLine("- 강조 숫자 (제목 다음으로 크게, 빨강·노랑 같은 강한 색이나 박스로 튀게): \"$it\"") }
            nums.drop(1).forEach { appendLine("- 작은 글씨: \"$it\"") }
            if (versus.isNotEmpty()) appendLine("- 비교 이름표 (그림 속 각 대상 바로 옆이나 위에 하나씩): " + versus.joinToString(", ") { "\"$it\"" })
            if (badge != null) appendLine("- 배지 (도장·스티커처럼 살짝 기울여 붙이기): \"$badge\"")
            if (date != null) appendLine("- 기준일 (작게, 한쪽 구석에 꼭): \"$date\"")
            appendLine("[글씨체] 제목은 $font. 글자는 또렷한 벡터 품질로, 획이 번지거나 깨지지 않게. 글자 뒤에 대비가 충분해 작은 화면에서도 바로 읽히게.")
            appendLine("그 밖의 글자, 영어, 지어낸 숫자, 로고, 워터마크는 넣지 마. 위에 적지 않은 지역 이름(시·구·동)도 글자로 넣지 마.")
            appendLine()
            appendLine("[지킬 것]")
            appendLine("- 네이버 블로그 목록에서는 이 그림의 가운데 정사각형만 보여(위·아래 10%씩 잘림). 제목·숫자·이름표·배지는 모두 위·아래 끝에서 12% 안쪽에 넣고, 위·아래 10%에는 하늘·바닥 같은 배경 그림만 둬.")
            appendLine("- 아래 끝에서 12~22% 높이의 오른쪽 40%는 비워 둬. 계정 표시가 들어가.")
            appendLine("- 휴대폰 화면에서 작게 봐도 제목이 바로 읽히게 크게.")
            if (date != null) appendLine("- 기준일은 작아도 빠뜨리지 마. 시세 정보는 언제 기준인지가 가장 중요해.")
            if (nums.any { "→" in it }) appendLine("- '→' 앞뒤 숫자는 둘 다 넣어 비교가 보이게 해 줘.")
            appendLine("- 자극적이어도 사실만: 위에 적은 글자 말고 '폭등', '무조건' 같은 말이나 지어낸 숫자는 넣지 마. 실존 회사 로고, 실제 사람 얼굴도 쓰지 마.")
        }.trim()
    }

    fun seed(key: String, account: Int, day: LocalDate, shift: Int) = key.hashCode() + day.toEpochDay().toInt() * 31 + account * 17 + shift * 101

    // 고화질 AI 이미지를 살리려고 첨부 이미지는 2160×2700(4:5)까지 유지
    const val W = 2160
    const val H = 2700

    /** 첨부한 이미지를 4:5로 가운데 맞춰 자르고 1080×1350으로 줄임 (휴대폰 사진 방향 반영) */
    fun load(ctx: Context, uri: Uri): Bitmap? = runCatching {
        val src = if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
            val big = maxOf(info.size.width, info.size.height)
            if (big > 4400) d.setTargetSampleSize(big / 2800)
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        } else ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }
        fit(src)
    }.getOrNull()

    fun fit(src: Bitmap): Bitmap {
        val want = W.toFloat() / H
        val have = src.width.toFloat() / src.height
        val crop = if (have > want) { val w = (src.height * want).toInt(); Rect((src.width - w) / 2, 0, (src.width + w) / 2, src.height) }
            else { val h = (src.width / want).toInt(); Rect(0, (src.height - h) / 2, src.width, (src.height + h) / 2) }
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, crop, Rect(0, 0, W, H), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /** 첨부 이미지에 계정 표시를 얹음 (원본은 그대로 두고 새 그림으로) */
    /** 4:5 그림에서 네이버 목록(정사각형)으로 잘리는 위·아래 몫 */
    const val SAFE = 0.1f

    fun withMark(img: Bitmap, mark: Watermark.Mark): Bitmap {
        val out = img.copy(Bitmap.Config.ARGB_8888, true)
        // 네이버 블로그 목록은 가운데 정사각형만 보여 줌 → 계정 표시를 그 안쪽에
        Watermark.corner(Canvas(out), mark, out.width, out.height, bottom = SAFE * out.height + 24f)
        return out
    }

    /** 프롬프트를 다른 앱(ChatGPT·Gemini 등)으로 보내기 */
    fun share(ctx: Context, prompt: String, auto: Boolean = false) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, prompt)
        // 제미나이가 있으면 고르는 창 없이 바로 보내고, 자동 입력(접근성)이 켜져 있으면 공유 승인·보내기까지 누름
        val gemini = runCatching {
            ctx.packageManager.queryIntentActivities(send, 0).firstOrNull { it.loadLabel(ctx.packageManager).toString().contains("Gemini", true) || it.activityInfo.packageName == GeminiAuto.PACKAGE }
        }.getOrNull()
        if (gemini != null) {
            ThreadsKit.copy(ctx, "프롬프트", prompt)
            if (ThreadsAuto.isEnabled(ctx)) GeminiAuto.start(prompt, auto)
            val direct = Intent(send).setClassName(gemini.activityInfo.packageName, gemini.activityInfo.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { ctx.startActivity(direct) }.isSuccess) {
                if (!ThreadsAuto.isEnabled(ctx)) Toast.makeText(ctx, "제미나이로 보냈어요. 자동 누르기는 설정에서 자동 입력을 켜면 돼요.", Toast.LENGTH_LONG).show()
                return
            }
            GeminiAuto.pending = null
        }
        if (ThreadsAuto.isEnabled(ctx)) GeminiAuto.start(prompt, auto) // 고르는 창에서 Gemini를 골라 이어 감
        runCatching { ctx.startActivity(Intent.createChooser(send, "프롬프트 보낼 앱 고르기")) }
            .onFailure { Toast.makeText(ctx, "보낼 앱을 열지 못했어요. 복사해서 붙여넣기 하세요.", Toast.LENGTH_SHORT).show() }
    }
}

/**
 * 첫 이미지 만들기 칸: 프롬프트(누르면 복사) → 외부 AI에서 만든 이미지 첨부.
 * 첨부하면 그 이미지가 1번이 되고, 계정 표시가 오른쪽 아래에 얹힘.
 */
@Composable
fun CoverBox(prompt: String, attached: Bitmap?, onAttach: (Bitmap) -> Unit, onClear: () -> Unit, onNext: () -> Unit, replaces: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var loading by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            loading = true
            val b = withContext(Dispatchers.IO) { CoverPrompt.load(ctx, uri) }
            loading = false
            if (b != null) onAttach(b) else Toast.makeText(ctx, "이미지를 읽지 못했어요", Toast.LENGTH_SHORT).show()
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text("첫 이미지 직접 만들기", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
        Text("'AI 앱으로 보내기'나 복사로 ChatGPT·Gemini에 넣어 만든 뒤 '이미지 첨부'로 넣으세요.", fontSize = 12.sp, lineHeight = 17.sp, color = muted)
        Spacer(Modifier.height(8.dp))
        // 프롬프트는 길어서 접어 둠 → '보기'를 누를 때만 펼침 (뒤로가기로 다시 접힘)
        var open by remember { mutableStateOf(false) }
        androidx.activity.compose.BackHandler(enabled = open) { open = false }
        val copy = { ThreadsKit.copy(ctx, "프롬프트", prompt); if (Build.VERSION.SDK_INT >= 33) Toast.makeText(ctx, "프롬프트를 복사했어요", Toast.LENGTH_SHORT).show() }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("프롬프트 준비됨 · ${prompt.length}자", fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = copy) { Text("복사", fontSize = 13.sp) }
            TextButton(onClick = { open = !open }) { Text(if (open) "접기" else "보기", fontSize = 13.sp) }
        }
        if (open) {
            Spacer(Modifier.height(6.dp))
            Text(
                prompt, fontSize = 13.sp, lineHeight = 19.sp,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { copy() }.padding(12.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onNext) { Text("다른 프롬프트", fontSize = 13.sp) }
            TextButton(onClick = { CoverPrompt.share(ctx, prompt) }) { Text("AI 앱으로 보내기", fontSize = 13.sp) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(enabled = !loading, onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                Text(if (loading) "읽는 중…" else if (attached == null) "이미지 첨부" else "다른 이미지로")
            }
            if (attached != null) OutlinedButton(onClick = onClear) { Text("첨부 빼기") }
        }
        Text(
            if (attached != null) "첨부한 이미지가 1번이에요 (4:5로 맞추고 계정 표시를 얹었어요)." + if (replaces) " 앱이 만든 표지는 뺐어요." else ""
            else "첨부하면 1번 이미지가 돼요." + if (replaces) " 앱이 만든 표지는 빠져요." else " 앱이 만든 이미지는 그 뒤에 그대로 붙어요.",
            fontSize = 12.sp, lineHeight = 17.sp, color = muted, modifier = Modifier.padding(top = 4.dp),
        )
    }
}
