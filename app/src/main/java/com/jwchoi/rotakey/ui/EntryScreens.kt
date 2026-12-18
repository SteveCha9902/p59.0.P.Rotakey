package com.jwchoi.rotakey.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jwchoi.rotakey.model.Entry
import com.jwchoi.rotakey.model.EntryOps
import com.jwchoi.rotakey.model.VaultOps
import com.jwchoi.rotakey.generator.RuleChecker
import com.jwchoi.rotakey.autofill.AutoCategorizer
import kotlinx.coroutines.delay

// ───────────────────────────── 항목 보기 ─────────────────────────────

@Composable
fun EntryDetailScreen(deps: AppDeps, id: String) {
    val data by deps.session.data.collectAsState()
    val d = data ?: return
    val e = d.entries.firstOrNull { it.id == id } ?: run { LaunchedEffect(Unit) { deps.back() }; return }
    val clip = d.settings.clipboardClearSeconds
    var confirmDelete by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }

    Scaffold(topBar = {
        BackTopBar(e.title, deps.back) {
            IconButton(onClick = { deps.session.update { VaultOps.replaceEntry(it, e.copy(favorite = !e.favorite)) } }) {
                Icon(if (e.favorite) Icons.Filled.Star else Icons.Filled.StarBorder, "즐겨찾기")
            }
            IconButton(onClick = { deps.navigate(Screen.Edit(e.id)) }) { Icon(Icons.Filled.Edit, "편집") }
        }
    }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (e.pendingPassword != null) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("비밀번호 변경 진행 중", fontWeight = FontWeight.Bold)
                        Text("새 비밀번호가 대기 중입니다. 현재 비밀번호는 아직 그대로입니다.", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { deps.navigate(Screen.PcChange(e.id)) }) { Text("이어서 하기") }
                            OutlinedButton(onClick = {
                                deps.session.update { VaultOps.replaceEntry(it, EntryOps.cancelPending(e, System.currentTimeMillis())) }
                            }) { Text("변경 취소") }
                        }
                    }
                }
            }

            InfoRow("아이디", e.username) { copyUsername(deps, e, clip) }
            SecretRow("비밀번호", e.password) { copyPassword(deps, e, clip) }

            FlowRowButtons(deps, e)

            if (e.url.isNotBlank()) InfoRow("사이트", e.url, null)
            InfoRow("분류", e.category, null)
            if (e.memo.isNotBlank()) InfoRow("메모", e.memo, null)
            InfoRow("비밀번호 변경일", formatDay(e.passwordChangedAt), null)
            InfoRow("변경 주기", e.changeIntervalDays?.let { "${it}일" } ?: "없음 (유출 의심 시만)", null)

            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("이전 비밀번호 ${e.history.size}개", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                if (e.history.isNotEmpty()) {
                    IconButton(onClick = { showHistory = !showHistory }) {
                        Icon(if (showHistory) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, "펼치기")
                    }
                }
            }
            if (showHistory) {
                e.history.forEach { h ->
                    SecretRow("${formatDay(h.changedAt)}까지 사용", h.password) {
                        copyPassword(deps, e, clip, h.password)
                    }
                }
            }
            HorizontalDivider()
            Text("만든 날 ${formatDate(e.createdAt)} · 수정 ${formatDate(e.updatedAt)}", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { confirmDelete = true }) {
                Icon(Icons.Filled.Delete, null); Text(" 이 항목 삭제", color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("삭제할까요?") },
            text = { Text("'${e.title}' 항목과 이전 비밀번호 기록이 모두 지워집니다.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    deps.session.update { it.copy(entries = it.entries.filter { x -> x.id != e.id }) }
                    deps.back()
                }) { Text("삭제") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("취소") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRowButtons(deps: AppDeps, e: Entry) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = { deps.navigate(Screen.Typing(e.id)) }, enabled = e.password.isNotEmpty()) { Text("크게 보기") }
        FilledTonalButton(onClick = { deps.navigate(Screen.PcChange(e.id)) }) { Text("PC에서 바꾸기") }
        FilledTonalButton(onClick = { deps.navigate(Screen.AlreadyChanged(e.id)) }) { Text("이미 바꿨어요") }
    }
}

@Composable
private fun InfoRow(label: String, value: String, onCopy: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(value.ifEmpty { "-" })
        }
        if (onCopy != null && value.isNotEmpty()) IconButton(onClick = onCopy) { Icon(Icons.Filled.ContentCopy, "$label 복사") }
    }
}

/** 기본 가림 표시, 눈 아이콘으로 10초간 보기 */
@Composable
fun SecretRow(label: String, value: String, onCopy: () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    if (visible) LaunchedEffect(Unit) { delay(10_000); visible = false }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(if (visible) value else "•".repeat(value.length.coerceIn(8, 16)), fontFamily = FontFamily.Monospace)
        }
        IconButton(onClick = { visible = !visible }) {
            Icon(if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, if (visible) "가리기" else "보기")
        }
        IconButton(onClick = onCopy, enabled = value.isNotEmpty()) { Icon(Icons.Filled.ContentCopy, "$label 복사") }
    }
}

// ───────────────────────────── 항목 추가/편집 ─────────────────────────────

@Composable
fun EntryEditScreen(deps: AppDeps, id: String?) {
    val data by deps.session.data.collectAsState()
    val d = data ?: return
    val original = remember(id) { id?.let { i -> d.entries.firstOrNull { it.id == i } } }
    val isNew = original == null

    var title by remember { mutableStateOf(original?.title ?: "") }
    var username by remember { mutableStateOf(original?.username ?: "") }
    var url by remember { mutableStateOf(original?.url ?: "") }
    var category by remember { mutableStateOf(original?.category ?: d.categories.firstOrNull { it == "개인" } ?: d.categories.first()) }
    var memo by remember { mutableStateOf(original?.memo ?: "") }
    var favorite by remember { mutableStateOf(original?.favorite ?: false) }
    var packageName by remember { mutableStateOf(original?.packageName ?: "") }
    var changeUrl by remember { mutableStateOf(original?.changePasswordUrl ?: "") }
    var ruleId by remember { mutableStateOf(original?.ruleId ?: d.rules.first().id) }
    var interval by remember { mutableStateOf(original?.changeIntervalDays ?: VaultOps.defaultIntervalFor(d, category)) }
    var intervalTouched by remember { mutableStateOf(!isNew) }
    // 새 항목: 사용자가 분류를 직접 고르기 전까지는 사이트 주소로 자동 분류
    var categoryTouched by remember { mutableStateOf(!isNew) }
    // 새 항목: 비밀번호를 미리 자동 생성해 둔다(사용자가 고민할 필요 없음)
    var password by remember {
        mutableStateOf(
            original?.password ?: runCatching { deps.generator.generate(d.rules.first { it.id == ruleId }).password }.getOrDefault("")
        )
    }
    var advanced by remember { mutableStateOf(false) }
    var showGenerator by remember { mutableStateOf(false) }
    var reuseWarning by remember { mutableStateOf(false) }
    var titleError by remember { mutableStateOf(false) }

    val rule = d.rules.firstOrNull { it.id == ruleId } ?: d.rules.first()
    val violations = if (password.isEmpty()) emptyList() else RuleChecker.violations(password, rule)

    fun doSave() {
        val now = System.currentTimeMillis()
        val base = original ?: Entry(id = newId(), title = "", createdAt = now, updatedAt = now, passwordChangedAt = now)
        var e = base.copy(
            title = title.trim(), username = username.trim(), url = url.trim(), category = category, memo = memo,
            favorite = favorite, packageName = packageName.trim(), changePasswordUrl = changeUrl.trim(),
            ruleId = ruleId, changeIntervalDays = interval, updatedAt = now,
        )
        e = if (isNew) e.copy(password = password) else EntryOps.commitPassword(e, password, now)
        deps.session.update { cur ->
            var next = if (isNew) cur.copy(entries = cur.entries + e) else VaultOps.replaceEntry(cur, e)
            // 사용자가 분류를 직접 고쳤으면 그 사이트/앱의 자동 분류 규칙으로 기억(이후 자동 적용)
            val key = AutoCategorizer.keyFor(e.url, e.packageName)
            if (categoryTouched && key.isNotEmpty() && (isNew || original?.category != e.category) &&
                AutoCategorizer.categorize(cur, e.url, e.packageName) != e.category
            ) next = AutoCategorizer.learn(next, key, e.category)
            next
        }
        deps.back()
    }

    Scaffold(topBar = { BackTopBar(if (isNew) "새 항목" else "편집", deps.back) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(title, { title = it; titleError = false }, label = { Text("이름 (예: 네이버, 회사 메일)") },
                singleLine = true, isError = titleError, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(username, { username = it }, label = { Text("아이디") }, singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth())
            PasswordField(password, { password = it }, "비밀번호",
                supportingText = when {
                    isNew && violations.isEmpty() -> "자동으로 만들어 두었습니다. 그대로 쓰면 됩니다."
                    violations.isNotEmpty() -> "규칙과 다름: " + violations.joinToString(", ")
                    else -> null
                })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    runCatching {
                        deps.generator.generate(rule, recent = original?.let { EntryOps.recentPasswords(it) } ?: emptyList(),
                            previous = original?.password).password
                    }.onSuccess { password = it }
                }) { Text("다시 만들기") }
                OutlinedButton(onClick = { showGenerator = true }) { Text("생성기 열기") }
            }
            OutlinedTextField(url, { v ->
                url = v
                if (!categoryTouched) {
                    val c = AutoCategorizer.categorize(d, v, packageName)
                    category = c
                    if (!intervalTouched) interval = VaultOps.defaultIntervalFor(d, c)
                }
            }, label = { Text("사이트 주소 (예: naver.com)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth())
            ChoiceChips("분류", d.categories.map { it to it }, category) {
                category = it
                categoryTouched = true
                // 새 항목은 분류별 기본 변경 주기를 자동 적용(사용자가 직접 바꾸기 전까지)
                if (!intervalTouched) interval = VaultOps.defaultIntervalFor(d, it)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("즐겨찾기", Modifier.weight(1f))
                IconButton(onClick = { favorite = !favorite }) { Icon(if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder, "즐겨찾기") }
            }
            OutlinedTextField(memo, { memo = it }, label = { Text("메모") }, modifier = Modifier.fillMaxWidth(), minLines = 2)

            TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "고급 설정 접기 ▲" else "고급 설정 ▼ (규칙, 변경 주기 등)") }
            if (advanced) {
                ChoiceChips("비밀번호 규칙", d.rules.map { it.id to it.name }, ruleId) { ruleId = it }
                ChoiceChips(
                    "변경 주기",
                    listOf<Pair<Int?, String>>(null to "없음", 30 to "30일", 90 to "90일", 180 to "180일", 365 to "1년"),
                    interval,
                ) { interval = it; intervalTouched = true }
                OutlinedTextField(changeUrl, { changeUrl = it }, label = { Text("비밀번호 변경 페이지 주소 (선택)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(packageName, { packageName = it }, label = { Text("앱 패키지명 (선택, 자동완성용)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
            }

            Button(
                onClick = {
                    if (title.isBlank()) { titleError = true; return@Button }
                    if (original != null && password != original.password && EntryOps.isReused(original, password)) {
                        reuseWarning = true
                    } else doSave()
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("저장") }
        }
    }

    if (showGenerator) {
        GeneratorDialog(
            deps = deps, rule = rule,
            recent = original?.let { EntryOps.recentPasswords(it) } ?: emptyList(),
            previous = original?.password,
            onUse = { password = it; showGenerator = false },
            onDismiss = { showGenerator = false },
        )
    }
    if (reuseWarning) {
        AlertDialog(
            onDismissRequest = { reuseWarning = false },
            title = { Text("예전에 쓴 비밀번호입니다") },
            text = { Text("최근 5개 중 하나와 같습니다. 새 비밀번호를 쓰는 것이 안전합니다. 그래도 저장할까요?") },
            confirmButton = { TextButton(onClick = { reuseWarning = false; doSave() }) { Text("그래도 저장") } },
            dismissButton = { TextButton(onClick = { reuseWarning = false }) { Text("돌아가기") } },
        )
    }
}
