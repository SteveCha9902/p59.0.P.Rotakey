package com.jwchoi.rotakey

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.fragment.app.FragmentActivity
import com.jwchoi.rotakey.ui.AppRoot
import com.jwchoi.rotakey.ui.RotakeyTheme

/** 단일 Activity. BiometricPrompt 사용을 위해 FragmentActivity를 상속한다. */
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 보안: 모든 화면 스크린샷/화면 녹화/최근 앱 미리보기 차단.
        // Compose의 Dialog/Popup은 기본값(SecureFlagPolicy.Inherit)으로 이 설정을 물려받는다.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        val app = application as RotakeyApp
        setContent {
            RotakeyTheme { AppRoot(app, this) }
        }
    }
}
