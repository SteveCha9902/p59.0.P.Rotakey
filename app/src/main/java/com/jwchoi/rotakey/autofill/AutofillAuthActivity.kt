package com.jwchoi.rotakey.autofill

import android.app.Activity
import android.app.assist.AssistStructure
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.autofill.Dataset
import android.view.WindowManager
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.jwchoi.rotakey.RotakeyApp
import com.jwchoi.rotakey.model.Entry
import com.jwchoi.rotakey.model.EntryOps
import com.jwchoi.rotakey.model.VaultData
import com.jwchoi.rotakey.model.VaultOps
import com.jwchoi.rotakey.ui.RotakeyTheme
import com.jwchoi.rotakey.ui.newId

/**
 * "Rotakey로 입력" 추천을 눌렀을 때 뜨는 화면.
 * 생체인증 → 이 사이트/앱과 일치하는 항목 찾기 → 1개면 바로 입력, 여러 개면 고르기.
 * - 로그인 폼: 아이디·비밀번호
 * - 변경 폼: 현재 칸 ← 현재 비밀번호, 새 칸·확인 칸 ← 변경 대기 비밀번호(없으면 규칙에 맞게 만들어 대기로 저장)
 * - 새 비밀번호만 있는 폼(가입): 새 비밀번호를 만들어 즉시 새 항목으로 저장한 뒤 입력(유실 방지)
 */
class AutofillAuthActivity : FragmentActivity() {
    private lateinit var parsed: ParsedStructure

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        val structure: AssistStructure? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(AutofillManager.EXTRA_ASSIST_STRUCTURE, AssistStructure::class.java)
        } else {
            @Suppress("DEPRECATION") intent.getParcelableExtra(AutofillManager.EXTRA_ASSIST_STRUCTURE)
        }
        if (structure == null) { cancel(); return }
        parsed = StructureParser.parse(structure)
        if (parsed.form == null) { cancel(); return }
        val app = application as RotakeyApp
        setContent { RotakeyTheme { Content(app) } }
    }

    private fun cancel() {
        setResult(Activity.RESULT_CANCELED)
        finish()
    }

    @Composable
    private fun Content(app: RotakeyApp) {
        var ready by remember { mutableStateOf(false) }
        BottomSheetFrame(onDismiss = { cancel() }) {
            if (!ready) {
                UnlockGate(this@AutofillAuthActivity, app, requireAuth = true, title = "Rotakey로 입력", onReady = { ready = true }, onCancel = { cancel() })
            } else {
                Picker(app)
            }
        }
    }

    @Composable
    private fun Picker(app: RotakeyApp) {
        val data by app.session.data.collectAsState()
        val d = data ?: return
        val form = parsed.form!!
        val host = DomainUtils.host(parsed.webDomain)
        val matches = remember { EntryMatcher.find(d.entries, parsed.webDomain, parsed.packageName) }
        var query by remember { mutableStateOf("") }
        var confirmOther by remember { mutableStateOf<Entry?>(null) }

        // 일치 항목이 하나면 고를 필요 없이 바로 입력
        LaunchedEffect(Unit) { if (matches.size == 1) fillWith(app, d, matches.first()) }
        if (matches.size == 1) { Text("입력 중…"); return }

        val siteLabel = host.ifEmpty { SaveLogic.titleFor(null, parsed.packageName, null) }
        Text(if (matches.isEmpty()) "'$siteLabel'에 저장된 항목이 없습니다" else "'$siteLabel' 계정 선택", fontWeight = FontWeight.Bold)
        if (matches.isEmpty() && form.kind == FormKind.NEW_ONLY) {
            Button(onClick = { createAndFill(app, d) }, modifier = Modifier.fillMaxWidth()) {
                Text("새 비밀번호 만들어 입력 (새 항목으로 저장)")
            }
        }
        val others = d.entries.filter { it !in matches && (query.isNotBlank() && listOf(it.title, it.username, it.url).any { f -> f.contains(query, true) }) }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
            items(matches, key = { it.id }) { e -> EntryRow(e) { fillWith(app, d, e) } }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (matches.isNotEmpty()) HorizontalDivider()
                    OutlinedTextField(query, { query = it }, label = { Text("다른 항목 검색") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false), modifier = Modifier.fillMaxWidth())
                }
            }
            items(others, key = { "o" + it.id }) { e -> EntryRow(e) { confirmOther = e } }
        }
        TextButton(onClick = { cancel() }) { Text("취소") }

        confirmOther?.let { e ->
            if (host.isEmpty()) {
                // 앱: 고른 항목에 이 앱을 기억 → 다음부터 자동으로 찾는다
                LaunchedEffect(e.id) {
                    val remembered = if (e.packageName.isEmpty()) e.copy(packageName = parsed.packageName) else e
                    if (remembered !== e) app.session.update { VaultOps.replaceEntry(it, remembered) }
                    fillWith(app, d, remembered)
                }
            } else {
                // 웹: 다른 도메인에 입력하는 것은 피싱일 수 있으므로 한 번 더 확인(기억하지 않음)
                AlertDialog(
                    onDismissRequest = { confirmOther = null },
                    title = { Text("다른 사이트입니다") },
                    text = {
                        Text("지금 사이트: $host\n'${e.title}'의 사이트: ${DomainUtils.host(e.url).ifEmpty { "(없음)" }}\n\n" +
                            "가짜(피싱) 사이트일 수 있습니다. 주소가 맞는지 확인한 뒤에만 입력하세요.")
                    },
                    confirmButton = { TextButton(onClick = { confirmOther = null; fillWith(app, d, e) }) { Text("그래도 입력") } },
                    dismissButton = { TextButton(onClick = { confirmOther = null }) { Text("취소") } },
                )
            }
        }
    }

    @Composable
    private fun EntryRow(e: Entry, onClick: () -> Unit) {
        ListItem(
            headlineContent = { Text(e.title) },
            supportingContent = { Text(listOf(e.username, e.url).filter { it.isNotBlank() }.joinToString(" · ")) },
            modifier = Modifier.clickable(onClick = onClick),
        )
    }

    /** 항목으로 폼 채우기 */
    private fun fillWith(app: RotakeyApp, d: VaultData, entry: Entry) {
        val form = parsed.form ?: return cancel()
        val now = System.currentTimeMillis()
        var e = entry.copy(lastUsedAt = now)
        val values = mutableMapOf<AutofillId, String>()
        form.username?.let { if (e.username.isNotEmpty()) values[it.id] = e.username }
        form.currentPassword.forEach { if (e.password.isNotEmpty()) values[it.id] = e.password }
        if (form.newPasswords.isNotEmpty()) {
            // 변경: 새 비밀번호는 먼저 "대기"로 저장(현재 비밀번호 유지) → 사이트 변경 실패해도 유실 없음
            if (e.pendingPassword == null) {
                val np = runCatching {
                    app.generator.generate(d.ruleFor(e), EntryOps.recentPasswords(e), e.password.ifEmpty { null }).password
                }.getOrNull() ?: return cancel()
                e = EntryOps.startPending(e, np, now)
            }
            form.newPasswords.forEach { values[it.id] = e.pendingPassword!! }
        }
        app.session.update { VaultOps.replaceEntry(it, e) }
        finishWith(e.title, values)
    }

    /** 가입 폼: 새 항목을 만들어 저장한 뒤 입력 */
    private fun createAndFill(app: RotakeyApp, d: VaultData) {
        val form = parsed.form ?: return cancel()
        val now = System.currentTimeMillis()
        val host = DomainUtils.host(parsed.webDomain)
        val category = AutoCategorizer.categorize(d, parsed.webDomain, parsed.packageName)
        val rule = d.ruleFor(null)
        val pw = runCatching { app.generator.generate(rule).password }.getOrNull() ?: return cancel()
        val e = Entry(
            id = newId(),
            title = SaveLogic.titleFor(parsed.webDomain, parsed.packageName, null),
            password = pw,
            url = host,
            packageName = if (host.isEmpty()) parsed.packageName else "",
            category = category,
            changeIntervalDays = VaultOps.defaultIntervalFor(d, category),
            memo = "자동완성으로 가입할 때 만든 비밀번호",
            createdAt = now, updatedAt = now, lastUsedAt = now, passwordChangedAt = now,
        )
        app.session.update { it.copy(entries = it.entries + e) }
        finishWith(e.title, form.newPasswords.associate { it.id to pw })
    }

    private fun finishWith(title: String, values: Map<AutofillId, String>) {
        if (values.isEmpty()) return cancel()
        val presentation = RotakeyAutofillService.presentation(this, title)
        val ds = Dataset.Builder(presentation).apply {
            values.forEach { (id, v) -> @Suppress("DEPRECATION") setValue(id, AutofillValue.forText(v)) }
        }.build()
        setResult(Activity.RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, ds))
        finish()
    }
}
