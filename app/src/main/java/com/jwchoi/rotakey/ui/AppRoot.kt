package com.jwchoi.rotakey.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import com.jwchoi.rotakey.RotakeyApp
import com.jwchoi.rotakey.security.Biometric
import com.jwchoi.rotakey.security.KeystoreManager
import com.jwchoi.rotakey.vault.LockState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 화면 목록(단순 백스택 내비게이션) */
sealed interface Screen {
    data object Home : Screen
    data class Detail(val id: String) : Screen
    data class Edit(val id: String?) : Screen
    data class Typing(val id: String, val pending: Boolean = false) : Screen
    data class PcChange(val id: String) : Screen
    data class AlreadyChanged(val id: String) : Screen
    data object Generator : Screen
    data object Settings : Screen
    data object Rules : Screen
    data object Backup : Screen
    data object ChangeMaster : Screen
}

/** 화면들이 공유하는 의존성 묶음 */
class AppDeps(
    val app: RotakeyApp,
    val activity: FragmentActivity,
    val scope: CoroutineScope,
    val navigate: (Screen) -> Unit,
    val back: () -> Unit,
) {
    val session get() = app.session
    val prefs get() = app.prefs
    val generator get() = app.generator
}

@Composable
fun AppRoot(app: RotakeyApp, activity: FragmentActivity) {
    val state by app.session.state.collectAsState()
    // 잠금 해제/설정 작업은 화면 전환에 영향받지 않도록 Activity 수명 범위에서 실행한다.
    val scope = rememberCoroutineScope()
    val stack = remember { mutableStateListOf<Screen>(Screen.Home) }
    var enrollRequested by remember { mutableStateOf(false) }
    var importSummary by remember { mutableStateOf<com.jwchoi.rotakey.vault.VaultSession.ImportSummary?>(null) }

    val deps = remember {
        AppDeps(
            app, activity, scope,
            navigate = { stack.add(it) },
            back = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
        )
    }

    // 잠금 해제 직후에는 항상 홈(검색창 포커스)으로 시작
    LaunchedEffect(state) {
        if (state != LockState.UNLOCKED) {
            stack.clear(); stack.add(Screen.Home)
        }
    }

    // 마스터 비밀번호로 연 뒤: 열쇠B(지문)가 없거나 무효면 자동으로 새로 만든다.
    LaunchedEffect(enrollRequested, state) {
        if (enrollRequested && state == LockState.UNLOCKED) {
            enrollRequested = false
            enrollBiometricIfNeeded(deps)
        }
    }

    when (state) {
        LockState.NO_VAULT -> OnboardingFlow(
            deps,
            onCreated = { enrollRequested = true },
            onImported = { importSummary = it; enrollRequested = true },
        )
        LockState.LOCKED -> UnlockScreen(deps, onMasterUnlocked = { enrollRequested = true })
        LockState.UNLOCKED -> {
            BackHandler(enabled = stack.size > 1) { deps.back() }
            when (val s = stack.last()) {
                Screen.Home -> HomeScreen(deps)
                is Screen.Detail -> EntryDetailScreen(deps, s.id)
                is Screen.Edit -> EntryEditScreen(deps, s.id)
                is Screen.Typing -> TypingModeScreen(deps, s.id, s.pending)
                is Screen.PcChange -> PcChangeScreen(deps, s.id)
                is Screen.AlreadyChanged -> AlreadyChangedScreen(deps, s.id)
                Screen.Generator -> StandaloneGeneratorScreen(deps)
                Screen.Settings -> SettingsScreen(deps)
                Screen.Rules -> RulesScreen(deps)
                Screen.Backup -> BackupScreen(deps)
                Screen.ChangeMaster -> ChangeMasterScreen(deps)
            }
            importSummary?.let { ImportDoneDialog(it) { importSummary = null } }
        }
    }
}

/** 열쇠B가 쓸 수 있는 상태인지(파일에 있고 Keystore 키도 유효) */
fun isKeyBUsable(deps: AppDeps): Boolean {
    val kb = deps.session.keyB() ?: return false
    return try {
        KeystoreManager.decryptCipher(kb); true
    } catch (e: Exception) {
        false
    }
}

/**
 * 지문 잠금 해제 켜기: 새 Keystore 키 생성 → 생체인증으로 암호화 권한 획득 → DEK를 감싸 열쇠B로 저장.
 * 사용자가 [나중에]를 누르면 다음 마스터 비밀번호 입력 때 다시 묻는다.
 */
fun enrollBiometricIfNeeded(deps: AppDeps) {
    if (!Biometric.canUse(deps.activity) || isKeyBUsable(deps)) return
    val cipher = try {
        KeystoreManager.newEncryptCipher()
    } catch (e: Exception) {
        return
    }
    Biometric.authenticate(
        deps.activity,
        title = "지문 잠금 해제 켜기",
        subtitle = "다음부터는 지문 한 번으로 엽니다",
        negativeText = "나중에",
        cipher = cipher,
        onSuccess = { c ->
            val dek = deps.session.copyDek() ?: return@authenticate
            try {
                val keyB = KeystoreManager.wrap(c, dek)
                deps.scope.launch { deps.session.setKeyB(keyB) }
            } catch (e: Exception) {
                // 실패해도 마스터 비밀번호로는 계속 쓸 수 있다.
            } finally {
                dek.fill(0)
            }
        },
        onCancel = {},
    )
}
