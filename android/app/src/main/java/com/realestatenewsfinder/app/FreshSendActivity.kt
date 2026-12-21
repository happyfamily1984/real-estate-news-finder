package com.realestatenewsfinder.app

import android.app.Activity
import android.os.Bundle

/** 새 실거래 알림을 누르면 거치는 투명 화면: 자동 보내기를 준비하고 카카오톡 공유 화면을 연 뒤 바로 닫힘 */
class FreshSendActivity : Activity() {
    companion object { const val TEXT = "text" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getStringExtra(TEXT).orEmpty()
        if (text.isNotBlank()) {
            runCatching { ThreadsKit.copy(this, "새 실거래", text) }
            if (ThreadsAuto.isEnabled(this)) KakaoAuto.start(text)
            runCatching { startActivity(FreshTalk.shareIntent(this, text)) }
        }
        finish()
    }
}
