package com.jwchoi.rotakey.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jwchoi.rotakey.model.VaultData
import com.jwchoi.rotakey.security.Biometric
import com.jwchoi.rotakey.security.KeystoreManager
import kotlinx.coroutines.launch

@Composable
fun OnboardingFlow(
    deps: AppDeps,
    onCreated: () -> Unit,
    onImported: (com.jwchoi.rotakey.vault.VaultSession.ImportSummary) -> Unit,
) {
    var step by remember { mutableStateOf(0) }
    when (step) {
        0 -> WelcomeScreen(onNew = { step = 1 }, onImport = { step = 2 })
        1 -> SetupMasterScreen(deps, onBack = { step = 0 }, onCreated = onCreated)
        else -> ImportScreen(deps, onBack = { step = 0 }, onImported = onImported)
    }
}

@Composable
private fun WelcomeScreen(onNew: () -> Unit, onImport: () -> Unit) {
    Column(
        Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.Key, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("Rotakey", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "비밀번호는 앱이 만들고 기억합니다.\n당신은 마스터 비밀번호 하나만 기억하세요.",
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(40.dp))
        Button(onClick = onNew, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("새로 시작") }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Text("기존 데이터 가져오기")
        }
        Text("예전 폰의 백업(이전용) 파일이 있으면 가져오기를 누르세요.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SetupMasterScreen(deps: AppDeps, onBack: () -> Unit, onCreated: () -> Unit) {
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var wroteDown by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var suggestion by remember { mutableStateOf<String?>(null) }

    val tooShort = pw.length < 10
    val mismatch = pw2.isNotEmpty() && pw != pw2
    val canCreate = !tooShort && pw == pw2 && wroteDown && !busy

    Column(
        Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("마스터 비밀번호 만들기", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("외워야 하는 비밀번호는 이것 하나뿐입니다. 평소에는 지문으로 열고, 2주에 한 번 정도만 입력합니다.")

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("외우기 쉬운 추천", fontWeight = FontWeight.SemiBold)
                Text("단어 4개를 이어 만든 비밀번호는 길지만 외우기 쉽습니다.", style = MaterialTheme.typography.bodySmall)
                suggestion?.let {
                    Text(it, fontFamily = FontFamily.Monospace, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { suggestion = deps.generator.masterSuggestion() }) {
                        Text(if (suggestion == null) "추천 받기" else "다른 추천")
                    }
                    suggestion?.let { s ->
                        Button(onClick = { pw = s; pw2 = "" }) { Text("이걸로 쓰기") }
                    }
                }
            }
        }

        PasswordField(pw, { pw = it }, "마스터 비밀번호 (10자 이상)",
            initiallyVisible = suggestion != null && pw == suggestion,
            supportingText = if (pw.isNotEmpty() && tooShort) "10자 이상으로 만들어 주세요" else null)
        PasswordField(pw2, { pw2 = it }, "한 번 더 입력",
            supportingText = if (mismatch) "위와 같지 않습니다" else null)

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = wroteDown, onCheckedChange = { wroteDown = it })
                Text("이 비밀번호를 잊으면 누구도(개발자도) 복구할 수 없습니다. 종이에 적어 안전한 곳에 보관했습니다.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }

        Button(
            onClick = {
                busy = true
                val chars = pw.toCharArray()
                deps.scope.launch {
                    try {
                        deps.session.createNew(chars, VaultData())
                        deps.prefs.lastMasterVerifiedAt = System.currentTimeMillis()
                        deps.prefs.masterRecheckDays = 14
                        onCreated()
                    } finally {
                        chars.fill('\u0000')
                        busy = false
                    }
                }
            },
            enabled = canCreate,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(24.dp)) else Text("금고 만들기")
        }
        TextButton(onClick = onBack, enabled = !busy) { Text("뒤로") }
    }
}

@Composable
fun UnlockScreen(deps: AppDeps, onMasterUnlocked: () -> Unit) {
    val keyB = remember { deps.session.keyB() }
    val recheckDue = remember { deps.prefs.isMasterRecheckDue() }
    val bioAvailable = remember { keyB != null && Biometric.canUse(deps.activity) }
    var message by remember {
        mutableStateOf(
            when {
                bioAvailable && recheckDue -> "보안을 위해 주기적으로 마스터 비밀번호를 확인합니다."
                else -> null
            }
        )
    }
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val useBio = bioAvailable && !recheckDue

    fun tryBiometric() {
        val kb = keyB ?: return
        val cipher = try {
            KeystoreManager.decryptCipher(kb)
        } catch (e: KeystoreManager.KeyUnavailableException) {
            // 새 지문 등록/기기 이전 등으로 키가 무효 → 열쇠B 정리 후 마스터 비밀번호로 전환
            deps.scope.launch { deps.session.setKeyB(null) }
            message = "지문 정보가 바뀌어 마스터 비밀번호가 한 번 필요합니다."
            return
        }
        Biometric.authenticate(
            deps.activity, "Rotakey 열기", "지문으로 잠금 해제", "마스터 비밀번호 사용", cipher,
            onSuccess = { c ->
                val dek = try { KeystoreManager.unwrap(c, kb) } catch (e: Exception) { null }
                if (dek == null) {
                    message = "열 수 없습니다"
                } else {
                    deps.scope.launch { if (!deps.session.unlockWithDek(dek)) message = "열 수 없습니다" }
                }
            },
            onCancel = { runCatching { focus.requestFocus() } },
        )
    }

    fun tryMaster() {
        if (pw.isEmpty() || busy) return
        busy = true; error = false
        val chars = pw.toCharArray()
        deps.scope.launch {
            val ok = try { deps.session.unlockWithPassword(chars) } finally { chars.fill('\u0000') }
            busy = false
            if (ok) {
                deps.prefs.lastMasterVerifiedAt = System.currentTimeMillis()
                onMasterUnlocked()
            } else {
                error = true; pw = ""
            }
        }
    }

    LaunchedEffect(Unit) { if (useBio) tryBiometric() else runCatching { focus.requestFocus() } }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.Key, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text("Rotakey 잠김", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(24.dp))
        if (useBio) {
            Button(onClick = { tryBiometric() }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Icon(Icons.Filled.Fingerprint, null); Spacer(Modifier.size(8.dp)); Text("지문으로 열기")
            }
            Spacer(Modifier.height(24.dp))
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center); Spacer(Modifier.height(8.dp)) }
        OutlinedTextField(
            value = pw,
            onValueChange = { pw = it; error = false },
            label = { Text("마스터 비밀번호") },
            singleLine = true,
            isError = error,
            supportingText = if (error) { { Text("열 수 없습니다") } } else null,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { tryMaster() }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
        Spacer(Modifier.height(12.dp))
        Button(onClick = { tryMaster() }, enabled = pw.isNotEmpty() && !busy, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(24.dp)) else Text("열기")
        }
    }
}
