package com.jwchoi.rotakey.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jwchoi.rotakey.model.EntryOps
import com.jwchoi.rotakey.model.VaultOps
import kotlinx.coroutines.delay

/** 덩어리 나누기: 영문 단어 / 숫자 / 특수문자 */
fun chunks(pw: String): List<String> {
    val out = mutableListOf<String>()
    val sb = StringBuilder()
    fun kind(c: Char) = when { c.isLetter() -> 0; c.isDigit() -> 1; else -> 2 }
    for (c in pw) {
        if (sb.isNotEmpty() && (kind(sb.last()) != kind(c) || kind(c) == 2)) { out += sb.toString(); sb.clear() }
        sb.append(c)
    }
    if (sb.isNotEmpty()) out += sb.toString()
    return out
}

/**
 * 타이핑용 표시: 큰 고정폭 글꼴, 덩어리 사이 띄움,
 * 대문자(파랑)·숫자(초록)·특수문자(주황) 색 구분 → 다른 기기에서 따라 치기 쉽게.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChunkedPassword(pw: String, modifier: Modifier = Modifier, fontSizeSp: Int = 40) {
    val upper = Color(0xFF1565C0)
    val digit = Color(0xFF2E7D32)
    val special = Color(0xFFE65100)
    val normal = MaterialTheme.colorScheme.onSurface
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        chunks(pw).forEach { chunk ->
            Text(
                buildAnnotatedString {
                    chunk.forEach { c ->
                        val color = when {
                            c.isUpperCase() -> upper
                            c.isDigit() -> digit
                            !c.isLetterOrDigit() -> special
                            else -> normal
                        }
                        withStyle(SpanStyle(color = color, fontWeight = if (c.isUpperCase()) FontWeight.Black else FontWeight.Normal)) {
                            append(c)
                        }
                    }
                },
                fontFamily = FontFamily.Monospace,
                fontSize = fontSizeSp.sp,
            )
        }
    }
}

@Composable
private fun ColorLegend() {
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = Color(0xFF1565C0), fontWeight = FontWeight.Black)) { append("대문자 ") }
            append("· 소문자 · ")
            withStyle(SpanStyle(color = Color(0xFF2E7D32))) { append("숫자 ") }
            append("· ")
            withStyle(SpanStyle(color = Color(0xFFE65100))) { append("특수문자") }
        },
        style = MaterialTheme.typography.bodySmall,
    )
}

/** 화면 켜짐 유지 + 자동 닫힘 타이머. 남은 초를 돌려준다. */
@Composable
private fun keepScreenOnWithTimeout(seconds: Int, resetKey: Any?, onTimeout: () -> Unit): Int {
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    var left by remember { mutableIntStateOf(seconds) }
    LaunchedEffect(resetKey) {
        left = seconds
        while (left > 0) { delay(1000); left-- }
        onTimeout()
    }
    return left
}

// ───────────────────────────── 크게 보기(타이핑 모드) ─────────────────────────────

@Composable
fun TypingModeScreen(deps: AppDeps, id: String, pending: Boolean) {
    val data by deps.session.data.collectAsState()
    val e = data?.entries?.firstOrNull { it.id == id } ?: return
    val pw = if (pending) e.pendingPassword ?: e.password else e.password
    var extend by remember { mutableIntStateOf(0) }
    val left = keepScreenOnWithTimeout(60, extend) { deps.back() }
    Scaffold(topBar = { BackTopBar("${e.title} · 크게 보기", deps.back) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (e.username.isNotEmpty()) {
                Text("아이디", style = MaterialTheme.typography.labelLarge)
                Text(e.username, fontFamily = FontFamily.Monospace, fontSize = 24.sp)
            }
            Text("비밀번호 (${pw.length}자)", style = MaterialTheme.typography.labelLarge)
            ChunkedPassword(pw)
            ColorLegend()
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${left}초 후 자동으로 닫힙니다", Modifier.weight(1f).padding(top = 12.dp))
                OutlinedButton(onClick = { extend++ }) { Text("+60초") }
            }
        }
    }
}

// ───────────────────────────── PC에서 바꾸기 (결정 D10-A) ─────────────────────────────

/**
 * 1) 앱이 새 비밀번호를 만들어 pending으로 저장(현재 비밀번호는 그대로)
 * 2) ①현재 → ②새 비밀번호를 크게 보여 줌 (PC에서 따라 치기)
 * 3) [완료] → pending이 현재로, 기존은 이전 기록으로. [안 됐어요] → 현재 유지.
 */
@Composable
fun PcChangeScreen(deps: AppDeps, id: String) {
    val data by deps.session.data.collectAsState()
    val d = data ?: return
    val e = d.entries.firstOrNull { it.id == id } ?: return
    var step by remember { mutableIntStateOf(if (e.pendingPassword != null) 1 else 0) }
    var interaction by remember { mutableIntStateOf(0) }
    var askFailure by remember { mutableStateOf(false) }

    // 시작 시 새 비밀번호가 없으면 자동 생성해 pending에 저장(앱이 꺼져도 남는다)
    LaunchedEffect(id) {
        if (e.pendingPassword == null) {
            val rule = d.ruleFor(e)
            runCatching {
                deps.generator.generate(rule, EntryOps.recentPasswords(e), e.password.ifEmpty { null }).password
            }.onSuccess { np ->
                deps.session.update { VaultOps.replaceEntry(it, EntryOps.startPending(e, np, System.currentTimeMillis())) }
            }
        }
    }
    // 화면 켜짐 유지, 5분간 아무 조작이 없으면 닫기(대기 비밀번호는 남아 있음)
    keepScreenOnWithTimeout(300, interaction) { deps.back() }

    val pending = e.pendingPassword
    Scaffold(topBar = { BackTopBar("${e.title} · PC에서 바꾸기", deps.back) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "PC에서 비밀번호 변경 화면을 열고, 아래 순서대로 따라 입력하세요.\n중간에 앱을 닫아도 새 비밀번호는 보관됩니다.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (e.username.isNotEmpty()) Text("아이디: ${e.username}", fontFamily = FontFamily.Monospace)

            StepCard("① 현재 비밀번호", active = step == 0) {
                if (e.password.isEmpty()) Text("(저장된 현재 비밀번호 없음)") else ChunkedPassword(e.password, fontSizeSp = 30)
            }
            if (step == 0) {
                Button(onClick = { step = 1; interaction++ }, Modifier.fillMaxWidth()) { Text("입력했어요 → 새 비밀번호 보기") }
            }

            if (step >= 1) {
                StepCard("② 새 비밀번호 (새 비밀번호·확인 칸에 두 번)", active = step == 1) {
                    if (pending == null) Text("새 비밀번호를 만드는 중…") else ChunkedPassword(pending, fontSizeSp = 30)
                }
                if (pending != null) ColorLegend()
                if (step == 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { step = 2; interaction++ }, Modifier.weight(1f), enabled = pending != null) { Text("입력하고 저장했어요") }
                        OutlinedButton(onClick = {
                            interaction++
                            runCatching {
                                deps.generator.generate(d.ruleFor(e), EntryOps.recentPasswords(e) + listOfNotNull(pending), e.password.ifEmpty { null }).password
                            }.onSuccess { np ->
                                deps.session.update { VaultOps.replaceEntry(it, EntryOps.startPending(e, np, System.currentTimeMillis())) }
                            }
                        }) { Text("다른 비밀번호") }
                    }
                }
            }

            if (step >= 2) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("③ PC에서 변경이 완료되었나요?", fontWeight = FontWeight.Bold)
                        Button(onClick = {
                            deps.session.update { VaultOps.completePending(it, e.id, System.currentTimeMillis()) }
                            deps.back()
                        }, Modifier.fillMaxWidth().height(52.dp)) { Text("완료 — 새 비밀번호로 바꿔 저장") }
                        OutlinedButton(onClick = { askFailure = true }, Modifier.fillMaxWidth()) { Text("안 됐어요") }
                        TextButton(onClick = { deps.back() }) { Text("나중에 확인 (새 비밀번호는 대기로 보관)") }
                    }
                }
            }
        }
    }

    if (askFailure) {
        AlertDialog(
            onDismissRequest = { askFailure = false },
            title = { Text("변경이 안 되었나요?") },
            text = { Text("현재 비밀번호는 그대로 유지됩니다. 사이트가 거절했다면 [다른 비밀번호]로 다시 시도할 수 있습니다.") },
            confirmButton = {
                TextButton(onClick = {
                    askFailure = false
                    deps.session.update { VaultOps.replaceEntry(it, EntryOps.cancelPending(e, System.currentTimeMillis())) }
                    deps.back()
                }) { Text("변경 취소") }
            },
            dismissButton = {
                TextButton(onClick = { askFailure = false; step = 1 }) { Text("다시 시도") }
            },
        )
    }
}

@Composable
private fun StepCard(title: String, active: Boolean, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

// ───────────────────────────── 이미 바꿨어요 (결정 D10-B) ─────────────────────────────

@Composable
fun AlreadyChangedScreen(deps: AppDeps, id: String) {
    val data by deps.session.data.collectAsState()
    val d = data ?: return
    val e = d.entries.firstOrNull { it.id == id } ?: return
    var pw by remember { mutableStateOf("") }
    var reuse by remember { mutableStateOf(false) }

    fun save() {
        deps.session.update { VaultOps.commitWithGroup(it, e.id, pw, System.currentTimeMillis()) }
        deps.back()
    }

    Scaffold(topBar = { BackTopBar("${e.title} · 새 비밀번호 등록", deps.back) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("PC나 다른 기기에서 이미 바꾼 비밀번호를 입력하거나 붙여넣으세요.\n지금 비밀번호는 '이전 비밀번호' 기록에 자동 보관됩니다.")
            // 오타 확인이 쉽도록 처음부터 보이게 둔다(화면은 FLAG_SECURE로 캡처 차단).
            PasswordField(pw, { pw = it }, "새 비밀번호", initiallyVisible = true,
                supportingText = if (pw.isNotEmpty() && pw == e.password) "현재 비밀번호와 같습니다" else null)
            if (pw.isNotEmpty()) {
                Card(Modifier.fillMaxWidth()) { ChunkedPassword(pw, Modifier.padding(12.dp), fontSizeSp = 24) }
                Text("한 글자씩 확인해 보세요. 색: 대문자 파랑 · 숫자 초록 · 특수문자 주황", style = MaterialTheme.typography.bodySmall)
            }
            Button(
                onClick = { if (EntryOps.isReused(e, pw)) reuse = true else save() },
                enabled = pw.isNotEmpty() && pw != e.password,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("저장") }
        }
    }
    if (reuse) {
        AlertDialog(
            onDismissRequest = { reuse = false },
            title = { Text("예전에 쓴 비밀번호입니다") },
            text = { Text("최근 5개 중 하나와 같습니다. 그래도 저장할까요?") },
            confirmButton = { TextButton(onClick = { reuse = false; save() }) { Text("그래도 저장") } },
            dismissButton = { TextButton(onClick = { reuse = false }) { Text("돌아가기") } },
        )
    }
}
