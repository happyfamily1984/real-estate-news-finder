package com.realestatenewsfinder.app

import android.content.Context

class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var notifyEnabled: Boolean
        get() = sp.getBoolean("notify", false)
        set(v) = sp.edit().putBoolean("notify", v).apply()

    var minScore: Int
        get() = sp.getInt("minScore", 55)
        set(v) = sp.edit().putInt("minScore", v).apply()

    var keywordsText: String
        get() = sp.getString("keywords", "") ?: ""
        set(v) = sp.edit().putString("keywords", v).apply()

    val keywords: List<String>
        get() = keywordsText.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** 알림을 받지 않을 소스 (기본: 전부 받음) */
    var mutedSources: Set<String>
        get() = sp.getStringSet("muted", emptySet()) ?: emptySet()
        set(v) = sp.edit().putStringSet("muted", v).apply()

    var intervalMin: Int
        get() = sp.getInt("interval", 30)
        set(v) = sp.edit().putInt("interval", v).apply()

    /** 요약용 Gemini API 키 (사용자가 구글 AI Studio에서 무료 발급) */
    var geminiKey: String
        get() = sp.getString("geminiKey", "") ?: ""
        set(v) { sp.edit().putString("geminiKey", v.trim()).putString("geminiModel", "").putString("geminiModels", "").putLong("geminiCooldown", 0).apply() }

    /** 시도할 Gemini 모델 후보 (쉼표 구분) */
    var geminiModels: String
        get() = sp.getString("geminiModels", "") ?: ""
        set(v) = sp.edit().putString("geminiModels", v).apply()

    var geminiModel: String
        get() = sp.getString("geminiModel", "") ?: ""
        set(v) = sp.edit().putString("geminiModel", v).apply()

    var geminiCooldownUntil: Long
        get() = sp.getLong("geminiCooldown", 0)
        set(v) = sp.edit().putLong("geminiCooldown", v).apply()

    /** 요약용 Groq API 키 (무료 발급). Gemini 다음 순서로 사용 */
    var groqKey: String
        get() = sp.getString("groqKey", "") ?: ""
        set(v) { sp.edit().putString("groqKey", v.trim()).putString("groqModel", "").putLong("groqCooldown", 0).apply() }

    var groqModel: String
        get() = sp.getString("groqModel", "") ?: ""
        set(v) = sp.edit().putString("groqModel", v).apply()

    var groqCooldownUntil: Long
        get() = sp.getLong("groqCooldown", 0)
        set(v) = sp.edit().putLong("groqCooldown", v).apply()

    // 예비 요약 AI (ExtraAi: openrouter) — 키를 바꾸면 모델·쉬는 시간 초기화
    fun aiKey(id: String): String = sp.getString("ai.$id.key", "") ?: ""
    fun setAiKey(id: String, v: String) = sp.edit().putString("ai.$id.key", v.trim()).putString("ai.$id.model", "").putString("ai.$id.models", "").putLong("ai.$id.cooldown", 0).apply()
    fun aiModel(id: String): String = sp.getString("ai.$id.model", "") ?: ""
    fun setAiModel(id: String, v: String) = sp.edit().putString("ai.$id.model", v).apply()
    fun aiModels(id: String): String = sp.getString("ai.$id.models", "") ?: ""
    fun setAiModels(id: String, v: String) = sp.edit().putString("ai.$id.models", v).apply()
    fun aiCooldown(id: String): Long = sp.getLong("ai.$id.cooldown", 0)
    fun setAiCooldown(id: String, v: Long) = sp.edit().putLong("ai.$id.cooldown", v).apply()

    /** 스레드 글 말투: true = 반말(기본, 스레드에서 흔한 말투), false = 존댓말 */
    var casualTone: Boolean
        get() = sp.getBoolean("casualTone", true)
        set(v) = sp.edit().putBoolean("casualTone", v).apply()

    /** 워터마크 둘째 줄: 내 계정 이름. 비우면 표시 안 함 */
    var cardHandle: String
        get() = sp.getString("cardHandle", "@buals_zip") ?: ""
        set(v) = sp.edit().putString("cardHandle", v.trim()).apply()

    /** 올릴 곳: threads / opentalk / blog */
    var platform: String
        get() = sp.getString("platform", "threads") ?: "threads"
        set(v) = sp.edit().putString("platform", v).apply()

    /** 지금 만들 글의 말투가 반말인지: 블로그는 늘 존댓말 */
    val casualNow: Boolean get() = casualTone && platform != "blog"

    /** 뉴스·정부 글을 스레드로 보낼 때 본문 끝에 원문 링크를 넣을지 */
    /** 스레드·블로그 글 끝에 오픈톡 방 홍보 문구 붙이기 */
    var promoOn: Boolean
        get() = sp.getBoolean("promoOn", true)
        set(v) = sp.edit().putBoolean("promoOn", v).apply()
    /** 스레드에 오픈톡 링크 넣기 (기본: 예전 설정 따라감) */
    var threadPromo: Boolean
        get() = sp.getBoolean("threadPromo", promoOn)
        set(v) = sp.edit().putBoolean("threadPromo", v).apply()
    /** 스레드 링크를 본문 대신 첫 댓글(스레드에 추가)로 넣기. 본문 링크는 노출에 불리하다는 말이 있어 기본 켬 */
    var threadPromoComment: Boolean
        get() = sp.getBoolean("threadPromoComment", true)
        set(v) = sp.edit().putBoolean("threadPromoComment", v).apply()
    /** 블로그에 오픈톡 링크 넣기 */
    var blogPromo: Boolean
        get() = sp.getBoolean("blogPromo", promoOn)
        set(v) = sp.edit().putBoolean("blogPromo", v).apply()

    var includeLink: Boolean
        get() = sp.getBoolean("includeLink", true)
        set(v) = sp.edit().putBoolean("includeLink", v).apply()

    /** 워터마크 계정: 0 = 부동산 알려주는 스레드(남색 알약), 1 = 중개의 신(로고 + 금색) */
    var markAccount: Int
        get() = sp.getInt("markAccount", 0)
        set(v) = sp.edit().putInt("markAccount", v).apply()

    /** 지금 고른 계정으로 올릴 스레드 계정 이름 (@ 없이): 부알스는 설정의 스레드 계정, 중개의 신은 그 계정 이름 */
    val uploadAccount: String get() = (if (markAccount == 1) mark2Handle else threadsAccount).trim().removePrefix("@")

    /** 두 번째 워터마크 계정(중개의 신)의 문구와 계정 이름 */
    var mark2Tagline: String
        get() = sp.getString("mark2Tagline", "중개의 신") ?: ""
        set(v) = sp.edit().putString("mark2Tagline", v.trim()).apply()
    var mark2Handle: String
        get() = sp.getString("mark2Handle", "@dawn.realtor") ?: ""
        set(v) = sp.edit().putString("mark2Handle", v.trim()).apply()

    /** 워터마크 첫 줄 문구. 비우면 표시 안 함 */
    var cardTagline: String
        get() = sp.getString("cardTagline", "부동산 알려주는 스레드") ?: ""
        set(v) = sp.edit().putString("cardTagline", v.trim()).apply()

    /** 스레드에 올릴 계정 이름 (@ 없이). 다른 계정으로 로그인돼 있으면 이 계정으로 전환 */
    var threadsAccount: String
        get() = sp.getString("threadsAccount", "buals_zip") ?: ""
        set(v) = sp.edit().putString("threadsAccount", v.trim().removePrefix("@")).apply()

    /** 스레드에 올리기 전에 계정을 확인하고 다르면 전환할지 (접근성 자동 입력이 켜져 있어야 동작) */
    var autoSwitchAccount: Boolean
        get() = sp.getBoolean("autoSwitchAccount", true)
        set(v) = sp.edit().putBoolean("autoSwitchAccount", v).apply()

    // ----- 실거래 -----
    /** 공공데이터포털 개인 인증키 (선택). 있으면 국토부를 직접 호출, 없으면 중계 서버 사용 */
    var molitKey: String
        get() = sp.getString("molitKey", "") ?: ""
        set(v) = sp.edit().putString("molitKey", v.trim()).apply()

    /** 실거래 중계 서버 주소. 비우면 앱에 들어 있는 기본 주소 */
    var dealProxyUrl: String
        get() = sp.getString("dealProxyUrl", null)?.takeIf { it.isNotBlank() } ?: BuildConfig.DEAL_PROXY_URL
        set(v) = sp.edit().putString("dealProxyUrl", v.trim()).apply()

    /** 새 실거래 확인 주기(분) */
    var dealPollMin: Int
        get() = sp.getInt("dealPollMin", 180)
        set(v) = sp.edit().putInt("dealPollMin", v).apply()

    /** 마지막으로 고른 시도·시군구 코드 */
    var dealSido: String
        get() = sp.getString("dealSido", "") ?: ""
        set(v) = sp.edit().putString("dealSido", v).apply()
    var dealRecent: List<String>
        get() = (sp.getString("dealRecent", "") ?: "").split(',').filter { it.isNotBlank() }
        set(v) = sp.edit().putString("dealRecent", v.take(6).joinToString(",")).apply()

    /** 실거래 활용 화면에서 마지막으로 고른 지역: 시군구 코드 또는 "ALL:시도이름" */
    var dealArea: String
        get() = sp.getString("dealArea", "") ?: ""
        set(v) = sp.edit().putString("dealArea", v).apply()

    /** 단지 목록 정렬: true = 최근 매매 실거래가 높은 순, false = 가나다순 */
    var dealSortByPrice: Boolean
        get() = sp.getBoolean("dealSortByPrice", false)
        set(v) = sp.edit().putBoolean("dealSortByPrice", v).apply()

    /** 통계 '지역별'에서 마지막으로 고른 시도 */
    var statSido: String
        get() = sp.getString("statSido", "서울") ?: "서울"
        set(v) = sp.edit().putString("statSido", v).apply()

    var onboardingDone: Boolean
        get() = sp.getBoolean("onboardingDone", false)
        set(v) = sp.edit().putBoolean("onboardingDone", v).apply()

    var feedUrl: String
        get() = sp.getString("feedUrl", null)?.takeIf { it.isNotBlank() } ?: BuildConfig.FEED_URL
        set(v) = sp.edit().putString("feedUrl", v.trim()).apply()

    /** 이미 확인한 글 id. null이면 아직 기준점을 잡지 않은 상태 */
    var seenIds: Set<String>?
        get() = sp.getStringSet("seen", null)
        set(v) = sp.edit().putStringSet("seen", v).apply()

    /** 이미 알림을 보낸 경매 물건 표시 (물건|최저가|매각기일). null이면 아직 한 번도 받아 보지 않음 */
    /** 이미 본 보고서 id (새 보고서 알림용). null이면 처음 */
    var reportSeen: Set<String>?
        get() = sp.getStringSet("reportSeen", null)
        set(v) = sp.edit().putStringSet("reportSeen", v).apply()
    /** 오픈톡 알림을 보낸 새 실거래 표시. null이면 처음 */
    var freshSeen: Set<String>?
        get() = sp.getStringSet("freshSeen", null)
        set(v) = sp.edit().putStringSet("freshSeen", v).apply()
    /** 새 실거래 오픈톡 알림 켜기 (기본 켬) */
    var screenLog: Boolean
        get() = sp.getBoolean("screenLog", false)
        set(v) = sp.edit().putBoolean("screenLog", v).apply()
    /** 새 보고서 자동 올리기: 제미나이 표지 → 블로그 → 스레드 (기본 끔) */
    var autoPublish: Boolean
        get() = sp.getBoolean("autoPublish", false)
        set(v) = sp.edit().putBoolean("autoPublish", v).apply()
    /** 자동 올리기 때 스레드에 올릴 계정 (@ 없이). 다른 계정이면 이 계정으로 바꾼 뒤 올림 */
    var autoThreadsAccount: String
        get() = (sp.getString("autoThreadsAccount", null) ?: mark2Handle).trim().removePrefix("@")
        set(v) = sp.edit().putString("autoThreadsAccount", v.trim().removePrefix("@")).apply()
    var freshTalk: Boolean
        get() = sp.getBoolean("freshTalk", true)
        set(v) = sp.edit().putBoolean("freshTalk", v).apply()
    var auctionSeen: Set<String>?
        get() = sp.getStringSet("auctionSeen", null)
        set(v) = sp.edit().putStringSet("auctionSeen", v).apply()
}
