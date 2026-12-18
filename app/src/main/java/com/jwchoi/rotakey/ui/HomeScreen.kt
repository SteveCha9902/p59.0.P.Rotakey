package com.jwchoi.rotakey.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jwchoi.rotakey.model.Entry
import com.jwchoi.rotakey.model.SecurityAudit
import com.jwchoi.rotakey.model.VaultOps
import com.jwchoi.rotakey.security.ClipboardHelper

private const val FILTER_ALL = "__all"
private const val FILTER_FAV = "__fav"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(deps: AppDeps) {
    val data by deps.session.data.collectAsState()
    val d = data ?: return
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(FILTER_ALL) }
    val focus = remember { FocusRequester() }

    // 잠금 해제 직후 검색창에 바로 포커스
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val now = System.currentTimeMillis()
    val summary = remember(d.entries) { SecurityAudit.summarize(d.entries, now) }
    val list = remember(d.entries, query, filter) {
        val q = query.trim()
        d.entries
            .filter {
                when (filter) {
                    FILTER_ALL -> true
                    FILTER_FAV -> it.favorite
                    else -> it.category == filter
                }
            }
            .filter {
                q.isEmpty() || listOf(it.title, it.username, it.url, it.category).any { f -> f.contains(q, ignoreCase = true) }
            }
            // 정렬: 변경 진행 중 → 즐겨찾기 → 최근 사용 → 제목
            .sortedWith(
                compareByDescending<Entry> { it.pendingPassword != null }
                    .thenByDescending { it.favorite }
                    .thenByDescending { it.lastUsedAt }
                    .thenBy { it.title.lowercase() }
            )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Rotakey") },
                actions = {
                    IconButton(onClick = { deps.navigate(Screen.Generator) }) { Icon(Icons.Filled.Password, "비밀번호 생성기") }
                    IconButton(onClick = { deps.navigate(Screen.Settings) }) { Icon(Icons.Filled.Settings, "설정") }
                    IconButton(onClick = { deps.session.lock() }) { Icon(Icons.Filled.Lock, "지금 잠그기") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { deps.navigate(Screen.Edit(null)) },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("추가") },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("검색 (사이트, 아이디, 분류)") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, "지우기") }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(focus),
            )
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(filter == FILTER_ALL, { filter = FILTER_ALL }, { Text("전체 ${d.entries.size}") })
                FilterChip(filter == FILTER_FAV, { filter = FILTER_FAV }, { Text("★ 즐겨찾기") })
                d.categories.forEach { c -> FilterChip(filter == c, { filter = c }, { Text(c) }) }
            }
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (d.entries.isNotEmpty()) item { BackupBanner(deps) }
                item { AutofillHint(deps) }
                item { SecurityCard(summary.total, summary.weak, summary.reused, summary.overdue, summary.stalePending) }
                if (d.entries.isEmpty()) {
                    item {
                        Text(
                            "아직 저장된 항목이 없습니다.\n아래 [추가] 버튼을 누르면 비밀번호가 자동으로 만들어집니다.",
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                } else if (list.isEmpty()) {
                    item { Text("찾는 항목이 없습니다.", Modifier.padding(24.dp)) }
                }
                items(list, key = { it.id }) { e -> EntryCard(deps, e, d.settings.clipboardClearSeconds) }
            }
        }
    }
}

/** 자동완성이 꺼져 있으면 한 번 켜도록 안내(닫으면 다시 보이지 않음) */
@Composable
private fun AutofillHint(deps: AppDeps) {
    var hidden by rememberSaveable { mutableStateOf(isAutofillEnabled(deps.activity) || deps.prefs.autofillHintDismissed) }
    if (hidden) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("자동완성을 켜 보세요", fontWeight = FontWeight.Bold)
            Text("로그인 칸에서 지문 한 번으로 입력되고, 새 비밀번호는 알아서 저장됩니다.", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { deps.app.expectExternalActivity(); openAutofillSettings(deps.activity) }) { Text("켜기") }
                androidx.compose.material3.TextButton(onClick = { deps.prefs.autofillHintDismissed = true; hidden = true }) { Text("다음에") }
            }
        }
    }
}

/** 백업 권장 배너: 마지막 백업 후 30일 경과 또는 자동 백업 실패 시에만 표시 */
@Composable
private fun BackupBanner(deps: AppDeps) {
    val failed = remember { deps.prefs.backupFailed }
    val overdue = remember { deps.prefs.isBackupOverdue() }
    val never = remember { deps.prefs.lastBackupAt == 0L }
    if (!failed && !overdue) return
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth().clickable { deps.navigate(Screen.Backup) },
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                when {
                    failed -> "자동 백업이 실패했습니다"
                    never -> "아직 백업이 없습니다"
                    else -> "백업한 지 30일이 넘었습니다"
                },
                fontWeight = FontWeight.Bold,
            )
            Text(
                if (failed) "눌러서 백업 폴더를 다시 지정하세요." else "폰을 잃어버려도 복원할 수 있게, 눌러서 백업하세요.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun SecurityCard(total: Int, weak: Int, reused: Int, overdue: Int, stale: Int) {
    val ok = total == 0
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (ok) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.tertiaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("보안 점검", fontWeight = FontWeight.Bold)
            if (ok) {
                Text("문제 없음", style = MaterialTheme.typography.bodySmall)
            } else {
                val parts = buildList {
                    if (weak > 0) add("약한 비밀번호 $weak")
                    if (reused > 0) add("중복 사용 $reused")
                    if (overdue > 0) add("변경 주기 지남 $overdue")
                    if (stale > 0) add("변경 대기 방치 $stale")
                }
                Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** 마지막 사용 시각 기록(목록 정렬용) */
fun markUsed(deps: AppDeps, e: Entry) {
    deps.session.update { VaultOps.replaceEntry(it, e.copy(lastUsedAt = System.currentTimeMillis())) }
}

fun copyUsername(deps: AppDeps, e: Entry, seconds: Int) {
    ClipboardHelper.copy(deps.activity, e.username, sensitive = true, clearAfterSeconds = seconds, what = "아이디")
    markUsed(deps, e)
}

fun copyPassword(deps: AppDeps, e: Entry, seconds: Int, value: String = e.password) {
    ClipboardHelper.copy(deps.activity, value, sensitive = true, clearAfterSeconds = seconds, what = "비밀번호")
    markUsed(deps, e)
}

@Composable
private fun EntryCard(deps: AppDeps, e: Entry, clipSeconds: Int) {
    var menu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().clickable { deps.navigate(Screen.Detail(e.id)) }) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (e.favorite) Icon(Icons.Filled.Star, "즐겨찾기", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f).padding(start = if (e.favorite) 6.dp else 0.dp)) {
                    Text(e.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = listOf(e.username, e.url).filter { it.isNotBlank() }.joinToString(" · ")
                    if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "더보기") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("크게 보기 (따라 치기)") }, onClick = { menu = false; deps.navigate(Screen.Typing(e.id)) })
                        DropdownMenuItem(text = { Text("PC에서 바꾸기") }, onClick = { menu = false; deps.navigate(Screen.PcChange(e.id)) })
                        DropdownMenuItem(text = { Text("이미 바꿨어요 (새 비밀번호 등록)") }, onClick = { menu = false; deps.navigate(Screen.AlreadyChanged(e.id)) })
                    }
                }
            }
            if (e.pendingPassword != null) {
                AssistChip(onClick = { deps.navigate(Screen.PcChange(e.id)) }, label = { Text("변경 진행 중 · 눌러서 이어하기") })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { copyUsername(deps, e, clipSeconds) }, enabled = e.username.isNotEmpty()) { Text("아이디 복사") }
                FilledTonalButton(onClick = { copyPassword(deps, e, clipSeconds) }, enabled = e.password.isNotEmpty()) { Text("비밀번호 복사") }
            }
            Spacer(Modifier.size(4.dp))
        }
    }
}
