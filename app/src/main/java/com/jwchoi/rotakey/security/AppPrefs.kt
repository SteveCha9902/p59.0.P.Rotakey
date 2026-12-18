package com.jwchoi.rotakey.security

import android.content.Context

/**
 * 잠금 해제 "전"에 필요한 비밀이 아닌 값만 보관한다(결정 D7).
 * 비밀번호·아이디·DEK 등은 절대 여기에 저장하지 않는다.
 */
class AppPrefs(context: Context) {
    private val sp = context.getSharedPreferences("rotakey_prefs", Context.MODE_PRIVATE)

    /** 마지막으로 마스터 비밀번호를 확인한 시각(ms) */
    var lastMasterVerifiedAt: Long
        get() = sp.getLong("last_master_at", 0L)
        set(v) = sp.edit().putLong("last_master_at", v).apply()

    /** 마스터 비밀번호 재확인 주기(일) — 금고 Settings의 사본 */
    var masterRecheckDays: Int
        get() = sp.getInt("master_recheck_days", 14)
        set(v) = sp.edit().putInt("master_recheck_days", v).apply()

    fun isMasterRecheckDue(now: Long = System.currentTimeMillis()): Boolean {
        val last = lastMasterVerifiedAt
        return last == 0L || now - last >= masterRecheckDays * 24L * 60 * 60 * 1000 || now < last
    }
}
