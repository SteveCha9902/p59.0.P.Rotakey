package com.jwchoi.rotakey.autofill

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.jwchoi.rotakey.RotakeyApp
import com.jwchoi.rotakey.security.Biometric
import com.jwchoi.rotakey.security.KeystoreManager
import com.jwchoi.rotakey.ui.PasswordField
import com.jwchoi.rotakey.vault.LockState
import kotlinx.coroutines.launch

/** 다른 앱 위에 아래쪽 카드로 뜨는 반투명 화면 틀. 바깥을 누르면 취소. */
@Composable
fun BottomSheetFrame(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color(0x66000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Card(
            Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(8.dp)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        }
    }
}

/**
 * 자동완성용 잠금 해제.
 * - [requireAuth]=true(입력): 이미 열려 있어도 생체인증을 다시 받는다(명세: 추천 선택 시 생체인증 후 입력).
 * - 지문을 쓸 수 없거나 재확인 주기가 되었으면 마스터 비밀번호.
 */
@Composable
fun UnlockGate(activity: FragmentActivity, app: RotakeyApp, requireAuth: Boolean, title: String, onReady: () -> Unit, onCancel: () -> Unit) {
    val session = app.session
    val scope = rememberCoroutineScope()
    val keyB = remember { session.keyB() }
    val recheckDue = remember { app.prefs.isMasterRecheckDue() }
    var showMaster by remember { mutableStateOf(false) }
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }

    fun tryBiometric() {
        val kb = keyB
        if (kb == null || recheckDue || !Biometric.canUse(activity)) {
            if (session.state.value == LockState.UNLOCKED && !recheckDue && keyB == null) onReady() else showMaster = true
            return
        }
        val cipher = try {
            KeystoreManager.decryptCipher(kb)
        } catch (e: Exception) {
            scope.launch { session.setKeyB(null) }
            showMaster = true
            return
        }
        Biometric.authenticate(activity, title, "지문으로 확인", "마스터 비밀번호 사용", cipher,
            onSuccess = { c ->
                val dek = runCatching { KeystoreManager.unwrap(c, kb) }.getOrNull()
                if (dek == null) { showMaster = true; return@authenticate }
                if (session.state.value == LockState.UNLOCKED) {
                    dek.fill(0); onReady()
                } else {
                    scope.launch { if (session.unlockWithDek(dek)) onReady() else showMaster = true }
                }
            },
            onCancel = { showMaster = true },
        )
    }

    LaunchedEffect(Unit) {
        if (!requireAuth && session.state.value == LockState.UNLOCKED) onReady() else tryBiometric()
    }

    if (showMaster) {
        Text("마스터 비밀번호로 확인", fontWeight = FontWeight.Bold)
        PasswordField(pw, { pw = it; error = false }, "마스터 비밀번호", supportingText = if (error) "열 수 없습니다" else null)
        Button(
            enabled = pw.isNotEmpty() && !busy,
            onClick = {
                busy = true
                val chars = pw.toCharArray()
                scope.launch {
                    val ok = try {
                        if (session.state.value == LockState.UNLOCKED) session.verifyMaster(chars) else session.unlockWithPassword(chars)
                    } finally { chars.fill('\u0000') }
                    busy = false
                    if (ok) { app.prefs.lastMasterVerifiedAt = System.currentTimeMillis(); onReady() } else { error = true; pw = "" }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { if (busy) CircularProgressIndicator(Modifier.size(20.dp)) else Text("확인") }
        TextButton(onClick = onCancel) { Text("취소") }
    } else {
        Text("확인 중…", style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { showMaster = true }) { Text("마스터 비밀번호로 열기") }
    }
}
