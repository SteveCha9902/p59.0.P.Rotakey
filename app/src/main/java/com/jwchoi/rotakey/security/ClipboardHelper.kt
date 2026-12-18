package com.jwchoi.rotakey.security

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.widget.Toast

/**
 * 클립보드 복사 + 자동 삭제.
 * - Android 13+: EXTRA_IS_SENSITIVE 표시 → 시스템 복사 미리보기에서 값이 가려진다.
 * - 설정한 시간(30/60/120초) 뒤 클립보드를 비운다.
 * 한계(결정 D7): 앱 프로세스가 강제 종료되면 삭제가 실행되지 않을 수 있다.
 */
object ClipboardHelper {
    private const val LABEL = "Rotakey"
    private const val EXTRA_IS_SENSITIVE_COMPAT = "android.content.extra.IS_SENSITIVE"
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    fun copy(context: Context, text: String, sensitive: Boolean, clearAfterSeconds: Int, what: String) {
        val app = context.applicationContext
        val cm = app.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText(LABEL, text)
        if (sensitive) {
            val key = if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else EXTRA_IS_SENSITIVE_COMPAT
            clip.description.extras = PersistableBundle().apply { putBoolean(key, true) }
        }
        cm.setPrimaryClip(clip)

        pending?.let { handler.removeCallbacks(it) }
        val r = Runnable { clear(app) }
        pending = r
        handler.postDelayed(r, clearAfterSeconds * 1000L)

        // Android 13+는 시스템이 복사 알림을 띄우므로 중복 안내를 하지 않는다.
        if (Build.VERSION.SDK_INT < 33) {
            Toast.makeText(app, "$what 복사됨 · ${clearAfterSeconds}초 후 지워집니다", Toast.LENGTH_SHORT).show()
        }
    }

    fun clear(context: Context) {
        val cm = context.applicationContext.getSystemService(ClipboardManager::class.java) ?: return
        // 앞에 있으면 우리가 넣은 값인지 확인할 수 있다. 백그라운드에서는 확인 불가(null) → 그냥 비운다.
        val desc = runCatching { cm.primaryClipDescription }.getOrNull()
        if (desc != null && desc.label != LABEL) return
        if (Build.VERSION.SDK_INT >= 28) {
            runCatching { cm.clearPrimaryClip() }
        } else {
            runCatching { cm.setPrimaryClip(ClipData.newPlainText("", "")) }
        }
        pending = null
    }
}
