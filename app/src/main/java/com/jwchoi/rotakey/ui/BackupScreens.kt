package com.jwchoi.rotakey.ui

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jwchoi.rotakey.backup.AutoBackup
import com.jwchoi.rotakey.backup.BackupFiles
import com.jwchoi.rotakey.vault.VaultFile
import com.jwchoi.rotakey.vault.VaultSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ───────────────────────────── 백업과 새 폰 이전 ─────────────────────────────

@Composable
fun BackupScreen(deps: AppDeps) {
    val ctx = deps.activity
    // prefs 값은 화면 안에서 바뀌므로 갱신용 카운터로 다시 읽는다.
    var refresh by remember { mutableIntStateOf(0) }
    val lastBackup = remember(refresh) { deps.prefs.lastBackupAt }
    val folder = remember(refresh) { AutoBackup.folderName(ctx) }
    val failed = remember(refresh) { deps.prefs.backupFailed }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmFor by remember { mutableStateOf<String?>(null) } // "export" | "transfer"
    var showTransferDone by remember { mutableStateOf(false) }
    var exportIsTransfer by remember { mutableStateOf(false) }

    val treeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            runCatching { AutoBackup.setFolder(ctx, uri) }
                .onSuccess { message = "자동 백업을 켰습니다. 첫 백업을 지금 저장합니다." }
                .onFailure { message = "이 폴더는 사용할 수 없습니다. 다른 폴더를 골라 주세요." }
            refresh++
        }
    }
    val notiLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // 허용 여부와 관계없이 폴더 선택으로 진행(거부 시 실패 안내는 홈 배너로만)
        deps.app.expectExternalActivity()
        treeLauncher.launch(null)
    }
    val createLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BackupFiles.MIME)) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        deps.scope.launch {
            val ok = runCatching {
                val bytes = deps.session.backupBytes()
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(uri, "w")?.use { it.write(bytes) } ?: error("open")
                }
            }.isSuccess
            busy = false
            if (ok) {
                deps.prefs.lastBackupAt = System.currentTimeMillis()
                refresh++
                if (exportIsTransfer) showTransferDone = true else message = "백업 파일을 저장했습니다."
            } else {
                message = "저장하지 못했습니다. 다른 위치를 골라 주세요."
            }
        }
    }

    fun startAutoBackupSetup() {
        if (Build.VERSION.SDK_INT >= 33) {
            notiLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            deps.app.expectExternalActivity()
            treeLauncher.launch(null)
        }
    }

    fun launchExport(transfer: Boolean) {
        exportIsTransfer = transfer
        deps.app.expectExternalActivity()
        createLauncher.launch(BackupFiles.fileName(System.currentTimeMillis()))
    }

    Scaffold(topBar = { BackTopBar("백업과 새 폰 이전", deps.back) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("마지막 백업: " + if (lastBackup == 0L) "아직 없음" else formatDate(lastBackup), fontWeight = FontWeight.Bold)
                    Text("자동 백업: " + if (folder == null) "꺼짐" else "켜짐 · 매주 · 폴더 '$folder' · 최근 5개 보관")
                    if (failed) Text("최근 자동 백업이 실패했습니다. 폴더를 다시 지정해 주세요.", color = MaterialTheme.colorScheme.error)
                }
            }
            message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }

            // 1) 자동 백업 (권장): 한 번만 설정하면 끝
            Text("자동 백업 (권장)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "폴더를 한 번만 고르면 매주 알아서 저장합니다. 구글 드라이브처럼 폰 밖으로 동기화되는 폴더를 고르면 " +
                    "폰을 잃어버려도 복원할 수 있습니다. 파일은 암호화되어 있어 마스터 비밀번호 없이는 열 수 없습니다.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (folder == null || failed) {
                Button(onClick = { startAutoBackupSetup() }, Modifier.fillMaxWidth().height(52.dp)) {
                    Text(if (folder == null) "자동 백업 켜기 (폴더 고르기)" else "폴더 다시 지정하기")
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        busy = true
                        deps.scope.launch {
                            deps.session.flush()
                            val r = withContext(Dispatchers.IO) { AutoBackup.backupToFolder(ctx) }
                            busy = false; refresh++
                            message = if (r == AutoBackup.Result.OK) "백업했습니다." else "백업하지 못했습니다. 폴더를 다시 지정해 주세요."
                        }
                    }, enabled = !busy) { Text("지금 백업") }
                    OutlinedButton(onClick = { startAutoBackupSetup() }) { Text("폴더 바꾸기") }
                }
                TextButton(onClick = {
                    AutoBackup.cancel(ctx); deps.prefs.backupFolderUri = null; deps.prefs.backupFailed = false; refresh++
                    message = "자동 백업을 껐습니다."
                }) { Text("자동 백업 끄기") }
            }

            HorizontalDivider()
            Text("새 폰으로 옮기기", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "① 아래 버튼으로 이전용 파일을 저장합니다 (구글 드라이브, USB, '나에게 보내기' 등 원하는 곳).\n" +
                    "② 새 폰에 Rotakey를 설치하고 [기존 데이터 가져오기]를 누릅니다.\n" +
                    "③ 그 파일을 고르고 마스터 비밀번호를 입력하면 끝. 지문은 새 폰에서 다시 등록합니다.",
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = { confirmFor = "transfer" }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("이전용 파일 만들기") }

            HorizontalDivider()
            Text("백업 파일 내보내기", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("원하는 위치에 지금 백업 파일을 한 개 저장합니다.", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { confirmFor = "export" }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("백업 파일 저장") }

            if (busy) CircularProgressIndicator()
        }
    }

    confirmFor?.let { kind ->
        MasterConfirmDialog(
            deps = deps,
            reason = "파일을 만들기 전에 마스터 비밀번호를 확인합니다.\n(새 폰에서는 이 비밀번호로 엽니다)",
            onConfirmed = { confirmFor = null; launchExport(transfer = kind == "transfer") },
            onDismiss = { confirmFor = null },
        )
    }
    if (showTransferDone) {
        AlertDialog(
            onDismissRequest = { showTransferDone = false },
            title = { Text("이전용 파일을 저장했습니다") },
            text = { Text("새 폰에 Rotakey를 설치한 뒤 [기존 데이터 가져오기]에서 이 파일을 고르고 마스터 비밀번호를 입력하세요.") },
            confirmButton = { TextButton(onClick = { showTransferDone = false }) { Text("확인") } },
        )
    }
}

/** 마스터 비밀번호 재확인 대화상자 */
@Composable
fun MasterConfirmDialog(deps: AppDeps, reason: String, onConfirmed: () -> Unit, onDismiss: () -> Unit) {
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("마스터 비밀번호 확인") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(reason)
                PasswordField(pw, { pw = it; error = false }, "마스터 비밀번호",
                    supportingText = if (error) "열 수 없습니다" else null)
                if (busy) CircularProgressIndicator(Modifier.size(24.dp))
            }
        },
        confirmButton = {
            TextButton(enabled = pw.isNotEmpty() && !busy, onClick = {
                busy = true
                val chars = pw.toCharArray()
                deps.scope.launch {
                    val ok = try { deps.session.verifyMaster(chars) } finally { chars.fill('\u0000') }
                    busy = false
                    if (ok) {
                        deps.prefs.lastMasterVerifiedAt = System.currentTimeMillis()
                        onConfirmed()
                    } else {
                        error = true; pw = ""
                    }
                }
            }) { Text("확인") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("취소") } },
    )
}

// ───────────────────────────── 마스터 비밀번호 변경 ─────────────────────────────

@Composable
fun ChangeMasterScreen(deps: AppDeps) {
    var current by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var wroteDown by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    var suggestion by remember { mutableStateOf<String?>(null) }

    val tooShort = pw.length < 10
    val can = current.isNotEmpty() && !tooShort && pw == pw2 && pw != current && wroteDown && !busy

    Scaffold(topBar = { BackTopBar("마스터 비밀번호 변경", deps.back) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("저장된 비밀번호들은 그대로이고, 금고를 여는 열쇠만 바뀝니다. 지문 잠금 해제도 그대로 쓸 수 있습니다.",
                style = MaterialTheme.typography.bodySmall)
            PasswordField(current, { current = it; error = false }, "현재 마스터 비밀번호",
                supportingText = if (error) "열 수 없습니다 — 현재 비밀번호를 다시 확인하세요" else null)
            HorizontalDivider()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { suggestion = deps.generator.masterSuggestion() }) { Text("외우기 쉬운 추천") }
                suggestion?.let { s -> TextButton(onClick = { pw = s; pw2 = "" }) { Text("이걸로 쓰기") } }
            }
            suggestion?.let { Text(it, fontFamily = FontFamily.Monospace, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            PasswordField(pw, { pw = it }, "새 마스터 비밀번호 (10자 이상)",
                supportingText = when {
                    pw.isNotEmpty() && tooShort -> "10자 이상으로 만들어 주세요"
                    pw.isNotEmpty() && pw == current -> "현재 비밀번호와 같습니다"
                    else -> null
                })
            PasswordField(pw2, { pw2 = it }, "새 비밀번호 한 번 더",
                supportingText = if (pw2.isNotEmpty() && pw != pw2) "위와 같지 않습니다" else null)
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(wroteDown, { wroteDown = it })
                    Text("새 비밀번호를 종이에 적어 두었습니다. (예전 백업 파일은 예전 비밀번호로 열립니다)",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            Button(
                onClick = {
                    busy = true; error = false
                    val c = current.toCharArray(); val n = pw.toCharArray()
                    deps.scope.launch {
                        val ok = try { deps.session.changeMaster(c, n) } finally { c.fill('\u0000'); n.fill('\u0000') }
                        busy = false
                        if (ok) {
                            deps.prefs.lastMasterVerifiedAt = System.currentTimeMillis()
                            // 새 비밀번호로 열리는 백업을 바로 하나 만들어 둔다(자동 백업이 켜져 있으면)
                            if (deps.prefs.backupFolderUri != null) AutoBackup.runNow(deps.activity)
                            done = true
                        } else {
                            error = true; current = ""
                        }
                    }
                },
                enabled = can,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { if (busy) CircularProgressIndicator(Modifier.size(24.dp)) else Text("변경하기") }
        }
    }
    if (done) {
        AlertDialog(
            onDismissRequest = { done = false; deps.back() },
            title = { Text("변경했습니다") },
            text = {
                Text(
                    "다음부터 새 마스터 비밀번호를 사용합니다." +
                        if (deps.prefs.backupFolderUri != null) "\n새 비밀번호로 열리는 백업도 지금 저장합니다." else
                            "\n[백업과 새 폰 이전]에서 새 백업을 만들어 두세요."
                )
            },
            confirmButton = { TextButton(onClick = { done = false; deps.back() }) { Text("확인") } },
        )
    }
}

// ───────────────────────────── 기존 데이터 가져오기 (최초 실행) ─────────────────────────────

@Composable
fun ImportScreen(deps: AppDeps, onBack: () -> Unit, onImported: (VaultSession.ImportSummary) -> Unit) {
    val ctx = deps.activity
    var bytes by remember { mutableStateOf<ByteArray?>(null) }
    var fileError by remember { mutableStateOf(false) }
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        deps.scope.launch {
            val b = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                        val data = input.readBytes()
                        if (data.size > 50 * 1024 * 1024) null else data
                    }
                }.getOrNull()
            }
            // 형식만 먼저 확인(복호화는 비밀번호 입력 후). 실패 사유는 구분하지 않는다.
            val okFormat = b != null && runCatching { VaultFile.parse(b) }.isSuccess
            bytes = if (okFormat) b else null
            fileError = !okFormat
        }
    }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("기존 데이터 가져오기", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("예전 폰에서 만든 Rotakey 백업(이전용) 파일을 고르고, 그때의 마스터 비밀번호를 입력하세요.")
        Button(onClick = { openLauncher.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth().height(52.dp)) {
            Text(if (bytes == null) "① 백업 파일 고르기" else "① 파일 선택됨 ✓ (다시 고르기)")
        }
        if (fileError) Text("열 수 없습니다", color = MaterialTheme.colorScheme.error)
        if (bytes != null) {
            PasswordField(pw, { pw = it; error = false }, "② 마스터 비밀번호",
                supportingText = if (error) "열 수 없습니다" else null)
            Button(
                onClick = {
                    busy = true; error = false
                    val chars = pw.toCharArray()
                    val b = bytes!!
                    deps.scope.launch {
                        val r = try { deps.session.importBackup(b, chars) } finally { chars.fill('\u0000') }
                        busy = false
                        if (r != null) {
                            deps.prefs.lastMasterVerifiedAt = System.currentTimeMillis()
                            onImported(r)
                        } else {
                            error = true; pw = ""
                        }
                    }
                },
                enabled = pw.isNotEmpty() && !busy,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { if (busy) CircularProgressIndicator(Modifier.size(24.dp)) else Text("③ 복원하기") }
        }
        TextButton(onClick = onBack, enabled = !busy) { Text("뒤로") }
    }
}

@Composable
fun ImportDoneDialog(summary: VaultSession.ImportSummary, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("복원했습니다") },
        text = {
            Text(
                "항목 ${summary.entryCount}개\n마지막 수정: ${formatDate(summary.lastModified)}\n\n" +
                    "이 폰에서도 [백업과 새 폰 이전]에서 자동 백업을 켜 두세요."
            )
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("확인") } },
    )
}
