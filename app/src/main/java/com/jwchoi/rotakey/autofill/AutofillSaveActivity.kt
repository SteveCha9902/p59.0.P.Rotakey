package com.jwchoi.rotakey.autofill

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.jwchoi.rotakey.RotakeyApp
import com.jwchoi.rotakey.model.Entry
import com.jwchoi.rotakey.model.EntryOps
import com.jwchoi.rotakey.model.VaultOps
import com.jwchoi.rotakey.ui.RotakeyTheme
import com.jwchoi.rotakey.ui.newId
import kotlinx.coroutines.delay

/**
 * 자동완성 저장/갱신 제안. [저장] 1번 → (잠겨 있으면) 지문 → 앱이 알아서
 * 새 항목 저장 / 비밀번호 갱신(이전 것은 기록) / 변경 완료 확인 중 맞는 것을 처리한다.
 */
class AutofillSaveActivity : FragmentActivity() {
    companion object {
        const val EXTRA_TOKEN = "token"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        val item = SaveRequestHolder.take(intent.getStringExtra(EXTRA_TOKEN)) ?: run { finish(); return }
        val app = application as RotakeyApp
        setContent { RotakeyTheme { Content(app, item) } }
    }

    private enum class Step { ASK, UNLOCK, CONFIRM_CHANGE, DONE }

    @Composable
    private fun Content(app: RotakeyApp, item: SaveRequestHolder.Item) {
        var step by remember { mutableStateOf(Step.ASK) }
        var message by remember { mutableStateOf("") }
        var pendingTarget by remember { mutableStateOf<String?>(null) }
        val site = DomainUtils.host(item.webDomain).ifEmpty { item.appLabel ?: item.packageName }

        fun apply() {
            val d = app.session.data.value ?: return finish()
            val now = System.currentTimeMillis()
            when (val dec = SaveLogic.decide(d, item.webDomain, item.packageName, item.username, item.password, item.appLabel)) {
                is SaveLogic.Decision.New -> {
                    val host = DomainUtils.host(item.webDomain)
                    val category = AutoCategorizer.categorize(d, item.webDomain, item.packageName)
                    val e = Entry(
                        id = newId(), title = dec.title, username = item.username, password = item.password,
                        url = host, packageName = if (host.isEmpty()) item.packageName else "",
                        category = category, changeIntervalDays = VaultOps.defaultIntervalFor(d, category),
                        createdAt = now, updatedAt = now, lastUsedAt = now, passwordChangedAt = now,
                    )
                    app.session.update { it.copy(entries = it.entries + e) }
                    message = "'${dec.title}' 새 항목으로 저장했습니다 (분류: $category)"
                    step = Step.DONE
                }
                is SaveLogic.Decision.Update -> {
                    app.session.update { cur ->
                        val withUser = cur.entries.first { it.id == dec.entryId }.let { e ->
                            if (e.username.isEmpty() && item.username.isNotEmpty()) VaultOps.replaceEntry(cur, e.copy(username = item.username)) else cur
                        }
                        VaultOps.commitWithGroup(withUser, dec.entryId, item.password, now)
                    }
                    message = "비밀번호를 새로 저장했습니다. 이전 비밀번호는 기록에 보관됩니다."
                    step = Step.DONE
                }
                is SaveLogic.Decision.CompletePending -> {
                    pendingTarget = dec.entryId
                    step = Step.CONFIRM_CHANGE
                }
                is SaveLogic.Decision.AlreadySaved -> {
                    val e = d.entries.first { it.id == dec.entryId }
                    if (e.username.isEmpty() && item.username.isNotEmpty()) {
                        app.session.update { VaultOps.replaceEntry(it, e.copy(username = item.username, updatedAt = now)) }
                        message = "아이디를 저장했습니다."
                    } else {
                        message = "이미 저장된 비밀번호입니다."
                    }
                    step = Step.DONE
                }
            }
        }

        BottomSheetFrame(onDismiss = { finish() }) {
            when (step) {
                Step.ASK -> {
                    Text("Rotakey에 저장할까요?", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Text("사이트: $site")
                    Text("아이디: ${item.username.ifEmpty { "(없음)" }}")
                    Text("새 항목이면 추가하고, 이미 있으면 비밀번호를 갱신합니다.", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { step = Step.UNLOCK }, modifier = Modifier.weight(1f)) { Text("저장") }
                        OutlinedButton(onClick = { finish() }) { Text("안 함") }
                    }
                }
                Step.UNLOCK -> UnlockGate(this@AutofillSaveActivity, app, requireAuth = false, title = "Rotakey에 저장",
                    onReady = { apply() }, onCancel = { finish() })
                Step.CONFIRM_CHANGE -> {
                    Text("비밀번호 변경이 완료되었나요?", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Text("사이트에서 '변경 완료' 화면을 확인했다면 [완료]를 누르세요. 실패했다면 현재 비밀번호를 그대로 유지합니다.",
                        style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val id = pendingTarget ?: return@Button finish()
                            app.session.update { VaultOps.completePending(it, id, System.currentTimeMillis()) }
                            message = "새 비밀번호로 바꿔 저장했습니다. 이전 비밀번호는 기록에 보관됩니다."
                            step = Step.DONE
                        }, modifier = Modifier.weight(1f)) { Text("완료") }
                        OutlinedButton(onClick = {
                            val id = pendingTarget ?: return@OutlinedButton finish()
                            app.session.update { cur ->
                                val e = cur.entries.first { it.id == id }
                                VaultOps.replaceEntry(cur, EntryOps.cancelPending(e, System.currentTimeMillis()))
                            }
                            message = "현재 비밀번호를 그대로 유지합니다."
                            step = Step.DONE
                        }) { Text("실패") }
                    }
                    TextButton(onClick = { finish() }) { Text("나중에") }
                }
                Step.DONE -> {
                    Text(message)
                    LaunchedEffect(Unit) { delay(1500); finish() }
                }
            }
        }
    }
}
