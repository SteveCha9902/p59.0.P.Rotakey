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

    /**
     * 자동 백업 폴더(SAF 트리 URI). 백그라운드 백업은 금고를 열지 않으므로(결정 D3)
     * 잠긴 상태에서도 읽을 수 있게 여기에 둔다. 폴더 위치는 비밀 값이 아니다.
     */
    var backupFolderUri: String?
        get() = sp.getString("backup_folder_uri", null)
        set(v) = sp.edit().putString("backup_folder_uri", v).apply()

    /** 마지막 백업 성공 시각(ms). 0 = 없음 */
    var lastBackupAt: Long
        get() = sp.getLong("last_backup_at", 0L)
        set(v) = sp.edit().putLong("last_backup_at", v).apply()

    /** 마지막 자동 백업이 실패했는지(폴더 권한 상실 등) → 홈 배너로 재지정 안내 */
    var backupFailed: Boolean
        get() = sp.getBoolean("backup_failed", false)
        set(v) = sp.edit().putBoolean("backup_failed", v).apply()

    /** 백업 권장 배너: 마지막 백업 후 30일 경과(또는 한 번도 없음) */
    fun isBackupOverdue(now: Long = System.currentTimeMillis()): Boolean {
        val last = lastBackupAt
        return last == 0L || now - last >= 30L * 24 * 60 * 60 * 1000
    }

    /** 홈의 "자동완성 켜기" 안내를 닫았는지 */
    var autofillHintDismissed: Boolean
        get() = sp.getBoolean("autofill_hint_dismissed", false)
        set(v) = sp.edit().putBoolean("autofill_hint_dismissed", v).apply()

    fun isMasterRecheckDue(now: Long = System.currentTimeMillis()): Boolean {
        val last = lastMasterVerifiedAt
        return last == 0L || now - last >= masterRecheckDays * 24L * 60 * 60 * 1000 || now < last
    }
}
