package com.jwchoi.rotakey.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jwchoi.rotakey.model.PasswordRule
import com.jwchoi.rotakey.model.PasswordStyle
import com.jwchoi.rotakey.model.Settings

@Composable
fun SettingsScreen(deps: AppDeps) {
    val data by deps.session.data.collectAsState()
    val d = data ?: return
    val s = d.settings
    var newCategory by remember { mutableStateOf("") }
    var specials by remember { mutableStateOf(s.defaultSpecials) }

    fun set(transform: (Settings) -> Settings) {
        val ns = transform(s)
        deps.prefs.masterRecheckDays = ns.masterRecheckDays // 잠금 해제 전에 필요한 값의 사본
        deps.session.update { it.copy(settings = ns) }
    }

    Scaffold(topBar = { BackTopBar("설정", deps.back) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Section("잠금")
            ChoiceChips("마스터 비밀번호 재확인", listOf(7 to "7일", 14 to "14일", 30 to "30일"), s.masterRecheckDays) { v ->
                set { it.copy(masterRecheckDays = v) }
            }
            ChoiceChips("앱을 나간 뒤 자동 잠금", listOf(0 to "즉시", 60 to "60초", 300 to "5분"), s.autoLockGraceSeconds) { v ->
                set { it.copy(autoLockGraceSeconds = v) }
            }
            ChoiceChips("복사한 내용 자동 삭제", listOf(30 to "30초", 60 to "60초", 120 to "120초"), s.clipboardClearSeconds) { v ->
                set { it.copy(clipboardClearSeconds = v) }
            }
            Button(onClick = { deps.session.lock() }) { Text("지금 잠그기") }

            HorizontalDivider(); Section("자동완성")
            val autofillOn = remember { isAutofillEnabled(deps.activity) }
            Text(
                if (autofillOn) "켜짐 — 다른 앱/웹의 로그인 칸에서 'Rotakey로 입력'을 누르면 지문 확인 후 입력됩니다."
                else "꺼짐 — 켜면 로그인 칸에 자동으로 입력하고, 새로 가입하거나 바꾼 비밀번호를 저장해 줍니다.",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = { deps.app.expectExternalActivity(); openAutofillSettings(deps.activity) }, Modifier.fillMaxWidth()) {
                Text(if (autofillOn) "자동완성 서비스 설정 열기" else "자동완성 켜기 (Rotakey 선택)")
            }
            if (s.autoCategoryRules.isNotEmpty()) {
                Text("자동 분류 규칙 (직접 고친 분류를 기억한 것)", style = MaterialTheme.typography.labelLarge)
                s.autoCategoryRules.forEach { r ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${r.pattern} → ${r.category}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { set { it.copy(autoCategoryRules = it.autoCategoryRules - r) } }) { Text("삭제") }
                    }
                }
            }

            HorizontalDivider(); Section("백업과 마스터 비밀번호")
            OutlinedButton(onClick = { deps.navigate(Screen.Backup) }, Modifier.fillMaxWidth()) { Text("백업과 새 폰 이전") }
            OutlinedButton(onClick = { deps.navigate(Screen.ChangeMaster) }, Modifier.fillMaxWidth()) { Text("마스터 비밀번호 변경") }

            HorizontalDivider(); Section("비밀번호 만들기")
            OutlinedButton(onClick = { deps.navigate(Screen.Rules) }, Modifier.fillMaxWidth()) { Text("비밀번호 규칙 관리 (사이트별 조건)") }
            OutlinedTextField(
                specials, { specials = it.filter { c -> !c.isLetterOrDigit() && !c.isWhitespace() } },
                label = { Text("기본 특수문자") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            )
            if (specials != s.defaultSpecials && specials.isNotEmpty()) {
                TextButton(onClick = {
                    // 기본 특수문자를 바꾸면 기본 규칙 2개에도 반영
                    deps.session.update { cur ->
                        cur.copy(
                            settings = cur.settings.copy(defaultSpecials = specials),
                            rules = cur.rules.map { r ->
                                if (r.id == PasswordRule.ID_MEMORABLE || r.id == PasswordRule.ID_RANDOM) r.copy(allowedSpecials = specials) else r
                            },
                        )
                    }
                }) { Text("기본 특수문자 저장") }
            }

            HorizontalDivider(); Section("분류와 기본 변경 주기")
            Text("새 항목을 만들 때 분류에 따라 변경 주기가 자동으로 정해집니다.", style = MaterialTheme.typography.bodySmall)
            d.categories.forEach { c ->
                ChoiceChips(
                    c,
                    listOf<Pair<Int?, String>>(null to "없음", 30 to "30일", 90 to "90일", 180 to "180일", 365 to "1년"),
                    s.categoryIntervals[c],
                ) { v -> set { it.copy(categoryIntervals = it.categoryIntervals + (c to v)) } }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(newCategory, { newCategory = it }, label = { Text("새 분류 이름") }, singleLine = true, modifier = Modifier.weight(1f))
                Button(onClick = {
                    val n = newCategory.trim()
                    if (n.isNotEmpty() && n !in d.categories) deps.session.update { it.copy(categories = it.categories + n) }
                    newCategory = ""
                }) { Text("추가") }
            }

            HorizontalDivider(); Section("정보")
            Text("Rotakey 0.3.0 (3단계)\n데이터는 이 휴대폰 안에만 암호화되어 저장됩니다. 인터넷을 사용하지 않습니다.",
                style = MaterialTheme.typography.bodySmall)
            Text("기억형 단어 목록: EFF Short Wordlist (Electronic Frontier Foundation, CC BY 3.0)",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

// ───────────────────────────── 규칙 프리셋 ─────────────────────────────

@Composable
fun RulesScreen(deps: AppDeps) {
    val data by deps.session.data.collectAsState()
    val d = data ?: return
    var editing by remember { mutableStateOf<PasswordRule?>(null) }

    Scaffold(
        topBar = { BackTopBar("비밀번호 규칙", deps.back) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { editing = PasswordRule(id = newId(), name = "새 규칙", allowedSpecials = d.settings.defaultSpecials) },
                icon = { Icon(Icons.Filled.Add, null) }, text = { Text("규칙 추가") },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("사이트가 요구하는 조건(길이, 쓸 수 있는 특수문자 등)을 규칙으로 저장해 두고 여러 항목에서 함께 씁니다.",
                style = MaterialTheme.typography.bodySmall)
            d.rules.forEach { r ->
                Card(Modifier.fillMaxWidth().clickable { editing = r }) {
                    Column(Modifier.padding(12.dp)) {
                        Text(r.name, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${if (r.style == PasswordStyle.MEMORABLE) "기억형" else "무작위형 ${r.randomLength}자"} · " +
                                "${r.minLength}~${r.maxLength}자 · 특수문자 ${r.allowedSpecials.ifEmpty { "없음" }}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }

    editing?.let { r ->
        RuleEditDialog(
            rule = r,
            canDelete = r.id != PasswordRule.ID_MEMORABLE && r.id != PasswordRule.ID_RANDOM && d.rules.any { it.id == r.id },
            onSave = { nr ->
                deps.session.update { cur ->
                    if (cur.rules.any { it.id == nr.id }) cur.copy(rules = cur.rules.map { if (it.id == nr.id) nr else it })
                    else cur.copy(rules = cur.rules + nr)
                }
                editing = null
            },
            onDelete = {
                deps.session.update { cur ->
                    cur.copy(
                        rules = cur.rules.filter { it.id != r.id },
                        entries = cur.entries.map { if (it.ruleId == r.id) it.copy(ruleId = null) else it },
                    )
                }
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun RuleEditDialog(
    rule: PasswordRule,
    canDelete: Boolean,
    onSave: (PasswordRule) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var r by remember { mutableStateOf(rule) }
    var minText by remember { mutableStateOf(rule.minLength.toString()) }
    var maxText by remember { mutableStateOf(rule.maxLength.toString()) }
    val minV = minText.toIntOrNull()
    val maxV = maxText.toIntOrNull()
    val valid = r.name.isNotBlank() && minV != null && maxV != null && minV in 4..128 && maxV in minV..128

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("규칙 편집") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(r.name, { r = r.copy(name = it) }, label = { Text("이름") }, singleLine = true)
                ChoiceChips("형식", listOf(PasswordStyle.MEMORABLE to "기억형", PasswordStyle.RANDOM to "무작위형"), r.style) {
                    r = r.copy(style = it)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(minText, { minText = it.filter(Char::isDigit) }, label = { Text("최소 길이") },
                        singleLine = true, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(maxText, { maxText = it.filter(Char::isDigit) }, label = { Text("최대 길이") },
                        singleLine = true, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                OutlinedTextField(r.allowedSpecials, { v -> r = r.copy(allowedSpecials = v.filter { !it.isLetterOrDigit() && !it.isWhitespace() }) },
                    label = { Text("쓸 수 있는 특수문자") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
                OutlinedTextField(r.forbiddenChars, { r = r.copy(forbiddenChars = it) }, label = { Text("쓰면 안 되는 문자") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
                CheckRow("대문자 필수", r.requireUpper) { r = r.copy(requireUpper = it) }
                CheckRow("소문자 필수", r.requireLower) { r = r.copy(requireLower = it) }
                CheckRow("숫자 필수", r.requireDigit) { r = r.copy(requireDigit = it) }
                CheckRow("특수문자 필수", r.requireSpecial) { r = r.copy(requireSpecial = it) }
                CheckRow("같은 문자 3번 연속 금지", r.noTripleRepeat) { r = r.copy(noTripleRepeat = it) }
                if (r.style == PasswordStyle.RANDOM) {
                    ChoiceChips("무작위형 길이", listOf(16 to "16", 20 to "20", 24 to "24", 32 to "32"), r.randomLength) {
                        r = r.copy(randomLength = it)
                    }
                    CheckRow("헷갈리는 문자(0 O l 1 I) 빼기", r.excludeAmbiguous) { r = r.copy(excludeAmbiguous = it) }
                }
                if (canDelete) TextButton(onClick = onDelete) { Text("이 규칙 삭제", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onSave(r.copy(minLength = minV!!, maxLength = maxV!!)) }) { Text("저장") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }) {
        Checkbox(checked, onChange)
        Text(label)
    }
}
