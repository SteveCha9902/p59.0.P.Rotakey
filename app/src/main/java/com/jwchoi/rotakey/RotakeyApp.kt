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
    }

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
            val grace = graceSeconds()
            if (grace <= 0) session.lock() else handler.postDelayed(lockRunnable, grace * 1000L)
        }

        override fun onStart(owner: LifecycleOwner) {
            handler.removeCallbacks(lockRunnable)
            if (backgroundAt != 0L && session.state.value == LockState.UNLOCKED) {
                val elapsed = SystemClock.elapsedRealtime() - backgroundAt
                if (elapsed >= graceSeconds() * 1000L) session.lock()
            }
            backgroundAt = 0L
        }

        private fun graceSeconds(): Int = session.data.value?.settings?.autoLockGraceSeconds ?: 0
    }

    companion object {
        const val VAULT_FILE = "vault.myvt"
    }
}
