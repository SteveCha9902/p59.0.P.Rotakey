package com.jwchoi.rotakey.model

/**
 * 항목 비밀번호 변경 규칙(순수 함수 → 단위 테스트 대상).
 * 핵심: 새 비밀번호가 "확정"되기 전까지 현재 비밀번호를 절대 덮어쓰지 않는다(유실 방지).
 */
object EntryOps {

    /** 비밀번호 확정 변경: 기존 비밀번호 → 이전 기록(최신순, 최대 5개), 변경일 갱신, pending 제거 */
    fun commitPassword(entry: Entry, newPassword: String, now: Long): Entry {
        if (newPassword == entry.password) {
            return entry.copy(pendingPassword = null, pendingCreatedAt = null, updatedAt = now)
        }
        val history = if (entry.password.isEmpty()) entry.history
        else (listOf(PasswordHistoryItem(entry.password, now)) + entry.history).take(Entry.HISTORY_MAX)
        return entry.copy(
            password = newPassword,
            history = history,
            passwordChangedAt = now,
            updatedAt = now,
            pendingPassword = null,
            pendingCreatedAt = null,
        )
    }

    /** 변경 시작: 새 비밀번호를 pending에만 저장. 현재 비밀번호는 그대로. */
    fun startPending(entry: Entry, newPassword: String, now: Long): Entry =
        entry.copy(pendingPassword = newPassword, pendingCreatedAt = now, updatedAt = now)

    /** 변경 완료: pending → 현재 */
    fun completePending(entry: Entry, now: Long): Entry {
        val p = entry.pendingPassword ?: return entry
        return commitPassword(entry, p, now)
    }

    /** 변경 실패/취소: 현재 유지, pending 삭제 */
    fun cancelPending(entry: Entry, now: Long): Entry =
        entry.copy(pendingPassword = null, pendingCreatedAt = null, updatedAt = now)

    /** 현재 + 이전 기록 (생성기가 겹치지 않게 피할 목록) */
    fun recentPasswords(entry: Entry): List<String> =
        (listOf(entry.password) + entry.history.map { it.password }).filter { it.isNotEmpty() }

    /** 저장하려는 비밀번호가 이전 5개 중 하나와 같은지 */
    fun isReused(entry: Entry, candidate: String): Boolean =
        entry.history.any { it.password == candidate }
}

/** 금고 전체 단위 연산 (연결 그룹 포함) */
object VaultOps {
    fun replaceEntry(data: VaultData, entry: Entry): VaultData =
        data.copy(entries = data.entries.map { if (it.id == entry.id) entry else it })

    /**
     * 변경 확정을 같은 연결 그룹의 모든 항목에 반영한다.
     * (그룹이 없으면 그 항목만)
     */
    fun commitWithGroup(data: VaultData, entryId: String, newPassword: String, now: Long): VaultData {
        val target = data.entries.firstOrNull { it.id == entryId } ?: return data
        val ids = target.groupId?.let { gid -> data.groups.firstOrNull { it.id == gid }?.entryIds?.toSet() }
            ?.plus(entryId) ?: setOf(entryId)
        return data.copy(entries = data.entries.map {
            if (it.id in ids) EntryOps.commitPassword(it, newPassword, now) else it
        })
    }

    fun completePending(data: VaultData, entryId: String, now: Long): VaultData {
        val p = data.entries.firstOrNull { it.id == entryId }?.pendingPassword ?: return data
        return commitWithGroup(data, entryId, p, now)
    }

    /** 분류별 기본 변경 주기 */
    fun defaultIntervalFor(data: VaultData, category: String): Int? =
        data.settings.categoryIntervals[category]
}

/** 홈 상단 "보안 점검" 요약 (기기 안에서만 계산) */
data class SecuritySummary(val weak: Int, val reused: Int, val overdue: Int, val stalePending: Int) {
    val total get() = weak + reused + overdue + stalePending
}

object SecurityAudit {
    private const val DAY = 24L * 60 * 60 * 1000

    fun isWeak(pw: String): Boolean {
        if (pw.length < 10) return true
        val kinds = listOf(pw.any { it.isUpperCase() }, pw.any { it.isLowerCase() },
            pw.any { it.isDigit() }, pw.any { !it.isLetterOrDigit() }).count { it }
        return kinds < 3
    }

    fun summarize(entries: List<Entry>, now: Long): SecuritySummary {
        val withPw = entries.filter { it.password.isNotEmpty() }
        val counts = withPw.groupingBy { it.password }.eachCount()
        // 연결 그룹은 같은 비밀번호를 의도적으로 공유하므로 중복에서 제외
        val reused = withPw.count { e ->
            (counts[e.password] ?: 0) > 1 &&
                withPw.any { o -> o.id != e.id && o.password == e.password && (e.groupId == null || o.groupId != e.groupId) }
        }
        return SecuritySummary(
            weak = withPw.count { isWeak(it.password) },
            reused = reused,
            overdue = entries.count { e -> e.changeIntervalDays?.let { now - e.passwordChangedAt > it * DAY } ?: false },
            stalePending = entries.count { e -> e.pendingCreatedAt?.let { now - it > 7 * DAY } ?: false },
        )
    }
}
