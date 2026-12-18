package com.jwchoi.rotakey.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jwchoi.rotakey.generator.PasswordGenerator
import com.jwchoi.rotakey.generator.RuleChecker
import com.jwchoi.rotakey.model.PasswordRule
import com.jwchoi.rotakey.model.PasswordStyle
import com.jwchoi.rotakey.security.ClipboardHelper

/** 생성 결과 + 검증 표시 공통 패널 */
@Composable
private fun GeneratorPanel(
    deps: AppDeps,
    rule: PasswordRule,
    recent: List<String>,
    previous: String?,
    actions: @Composable (String) -> Unit,
) {
    var style by remember { mutableStateOf(rule.style) }
    fun make(s: PasswordStyle): PasswordGenerator.Result? =
        runCatching { deps.generator.generate(rule, recent, previous, s) }.getOrNull()
    var result by remember { mutableStateOf(make(style)) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ChoiceChips("형식", listOf(PasswordStyle.MEMORABLE to "기억형", PasswordStyle.RANDOM to "무작위형"), style) {
            style = it; result = make(it)
        }
        val r = result
        if (r == null) {
            Text("이 규칙으로는 비밀번호를 만들 수 없습니다. 규칙을 확인해 주세요.", color = MaterialTheme.colorScheme.error)
        } else {
            Card(Modifier.fillMaxWidth()) {
                ChunkedPassword(r.password, Modifier.padding(16.dp), fontSizeSp = 26)
            }
            if (r.fellBackToRandom) {
                Text("이 사이트 규칙에는 기억형이 맞지 않아 무작위형으로 만들었습니다.", style = MaterialTheme.typography.bodySmall)
            }
            // 검증 표시: 생성기는 조건을 만족하는 결과만 내놓지만, 사용자가 눈으로 확인할 수 있게 보여 준다.
            Check("규칙 충족", RuleChecker.satisfies(r.password, rule))
            Check("최근 비밀번호 5개와 다름", r.password !in recent)
            if (previous != null) Check("직전 비밀번호와 겹치는 단어 없음", !RuleChecker.sharesWord(r.password, previous))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { result = make(style) }) { Text("다시 생성") }
            r?.let { actions(it.password) }
        }
    }
}

@Composable
private fun Check(label: String, ok: Boolean) {
    Text((if (ok) "✓ " else "✗ ") + label, color = if (ok) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error)
}

@Composable
fun GeneratorDialog(
    deps: AppDeps,
    rule: PasswordRule,
    recent: List<String>,
    previous: String?,
    onUse: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    // Dialog는 기본 securePolicy=Inherit → Activity의 FLAG_SECURE를 물려받는다.
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("비밀번호 생성기 · ${rule.name}", fontWeight = FontWeight.Bold)
                GeneratorPanel(deps, rule, recent, previous) { pw ->
                    Button(onClick = { onUse(pw) }) { Text("이 비밀번호 사용") }
                }
                TextButton(onClick = onDismiss) { Text("닫기") }
            }
        }
    }
}

/** 홈에서 여는 독립 생성기 */
@Composable
fun StandaloneGeneratorScreen(deps: AppDeps) {
    val data by deps.session.data.collectAsState()
    val d = data ?: return
    var ruleId by remember { mutableStateOf(d.rules.first().id) }
    val rule = d.rules.firstOrNull { it.id == ruleId } ?: d.rules.first()
    Scaffold(topBar = { BackTopBar("비밀번호 생성기", deps.back) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)) {
            ChoiceChips("규칙", d.rules.map { it.id to it.name }, ruleId) { ruleId = it }
            androidx.compose.runtime.key(ruleId) {
                GeneratorPanel(deps, rule, emptyList(), null) { pw ->
                    Button(onClick = {
                        ClipboardHelper.copy(deps.activity, pw, true, d.settings.clipboardClearSeconds, "비밀번호")
                    }) { Text("복사") }
                }
            }
        }
    }
}
