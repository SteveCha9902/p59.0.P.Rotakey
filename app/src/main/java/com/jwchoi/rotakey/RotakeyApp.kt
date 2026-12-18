package com.jwchoi.rotakey

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.jwchoi.rotakey.crypto.Argon2KtKdf
import com.jwchoi.rotakey.generator.PasswordGenerator
import com.jwchoi.rotakey.generator.WordList
import com.jwchoi.rotakey.security.AppPrefs
import com.jwchoi.rotakey.vault.LockState
import com.jwchoi.rotakey.vault.VaultCrypto
import com.jwchoi.rotakey.vault.VaultSession
import com.jwchoi.rotakey.vault.VaultStore
import java.io.File

class RotakeyApp : Application() {
    lateinit var session: VaultSession
        private set
    lateinit var prefs: AppPrefs
        private set
    val generator: PasswordGenerator by lazy {
        PasswordGenerator(assets.open("words.txt").use { WordList.load(it) })
    }

    override fun onCreate() {
        super.onCreate()
        prefs = AppPrefs(this)
        // 금고 파일: 앱 내부 저장소(다른 앱 접근 불가). 기기 간 이전 규칙에 이 파일명만 포함되어 있다.
        session = VaultSession(VaultStore(File(filesDir, VAULT_FILE)), VaultCrypto(Argon2KtKdf()))
        ProcessLifecycleOwner.get().lifecycle.addObserver(AutoLock())
        // 자동 백업 폴더가 지정되어 있으면 주 1회 작업이 예약되어 있는지 확인
        com.jwchoi.rotakey.backup.AutoBackup.ensureScheduled(this)
    }

    /**
     * 파일 선택기 등 시스템 화면으로 잠깐 나갈 때 호출.
     * 자동 잠금이 "즉시"여도 바로 잠기지 않게 최소 2분 유예한다(돌아오면 원래 규칙으로 복귀).
     */
    fun expectExternalActivity() {
        externalActivityPending = true
    }

    private var externalActivityPending = false

    /**
     * 자동 잠금: 앱이 백그라운드로 간 뒤 유예 시간(즉시/60초/5분)이 지나면 잠그고 DEK를 지운다.
     * 프로세스가 백그라운드에서 멈춰 타이머가 늦게 돌더라도, 돌아올 때 경과 시간을 다시 확인한다.
     */
    private inner class AutoLock : DefaultLifecycleObserver {
        private val handler = Handler(Looper.getMainLooper())
        private val lockRunnable = Runnable { session.lock() }
        private var backgroundAt = 0L

        override fun onStop(owner: LifecycleOwner) {
            if (session.state.value != LockState.UNLOCKED) return
            backgroundAt = SystemClock.elapsedRealtime()
            var grace = graceSeconds()
            if (externalActivityPending) grace = maxOf(grace, EXTERNAL_GRACE_SECONDS)
            if (grace <= 0) session.lock() else handler.postDelayed(lockRunnable, grace * 1000L)
        }

        override fun onStart(owner: LifecycleOwner) {
            handler.removeCallbacks(lockRunnable)
            if (backgroundAt != 0L && session.state.value == LockState.UNLOCKED) {
                val elapsed = SystemClock.elapsedRealtime() - backgroundAt
                var grace = graceSeconds()
                if (externalActivityPending) grace = maxOf(grace, EXTERNAL_GRACE_SECONDS)
                if (elapsed >= grace * 1000L) session.lock()
            }
            backgroundAt = 0L
            externalActivityPending = false
        }

        private fun graceSeconds(): Int = session.data.value?.settings?.autoLockGraceSeconds ?: 0
    }

    companion object {
        const val VAULT_FILE = "vault.myvt"
        const val EXTERNAL_GRACE_SECONDS = 120
    }
}
