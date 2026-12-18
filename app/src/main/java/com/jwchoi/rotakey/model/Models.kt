package com.jwchoi.rotakey.model

import kotlinx.serialization.Serializable

/** 기본 분류. 사용자가 추가할 수 있다. */
object Categories {
    const val COMPANY = "회사"
    const val PERSONAL = "개인"
    const val FINANCE = "금융"
    const val EQUIPMENT = "장비·시스템"
    const val OTHER = "기타"
    val DEFAULTS = listOf(COMPANY, PERSONAL, FINANCE, EQUIPMENT, OTHER)
}

const val DEFAULT_SPECIALS = "!@#$%&*?"

@Serializable
enum class PasswordStyle { MEMORABLE, RANDOM }

/** 비밀번호 규칙(프리셋). 사이트 요구사항에 맞춰 생성 결과를 제한한다. */
@Serializable
data class PasswordRule(
    val id: String,
    val name: String,
    val style: PasswordStyle = PasswordStyle.MEMORABLE,
    val minLength: Int = 8,
    val maxLength: Int = 64,
    val allowedSpecials: String = DEFAULT_SPECIALS,
    val requireUpper: Boolean = true,
    val requireLower: Boolean = true,
    val requireDigit: Boolean = true,
    val requireSpecial: Boolean = true,
    val forbiddenChars: String = "",
    val noTripleRepeat: Boolean = true,
    /** 무작위형 길이(16~32) */
    val randomLength: Int = 20,
    /** 무작위형: 헷갈리는 문자(0 O l 1 I) 제외 */
    val excludeAmbiguous: Boolean = true,
) {
    companion object {
        const val ID_MEMORABLE = "default-memorable"
        const val ID_RANDOM = "default-random"
        fun defaults(specials: String = DEFAULT_SPECIALS) = listOf(
            PasswordRule(ID_MEMORABLE, "기본 (기억형)", PasswordStyle.MEMORABLE, allowedSpecials = specials),
            PasswordRule(ID_RANDOM, "기본 (무작위형)", PasswordStyle.RANDOM, allowedSpecials = specials),
        )
    }
}

@Serializable
data class PasswordHistoryItem(val password: String, val changedAt: Long)

@Serializable
data class Entry(
    val id: String,
    val title: String,
    val username: String = "",
    val password: String = "",
    val url: String = "",
    val packageName: String = "",
    val changePasswordUrl: String = "",
    val category: String = Categories.PERSONAL,
    val memo: String = "",
    val favorite: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    val lastUsedAt: Long = 0,
    /** 변경 주기(일). null = 없음(유출 의심 시만) */
    val changeIntervalDays: Int? = null,
    val passwordChangedAt: Long,
    /** 이전 비밀번호(최신순, 최대 5개) */
    val history: List<PasswordHistoryItem> = emptyList(),
    val pendingPassword: String? = null,
    val pendingCreatedAt: Long? = null,
    val ruleId: String? = null,
    val customRule: PasswordRule? = null,
    val groupId: String? = null,
) {
    companion object {
        const val HISTORY_MAX = 5
    }
}

/** 같은 비밀번호를 공유하는 항목 묶음 (4단계에서 사용) */
@Serializable
data class LinkGroup(val id: String, val name: String, val entryIds: List<String> = emptyList())

/** 도메인/패키지 → 분류 자동 지정 규칙 (3단계에서 사용) */
@Serializable
data class AutoCategoryRule(val pattern: String, val category: String)

@Serializable
data class Settings(
    val masterRecheckDays: Int = 14,
    val autoLockGraceSeconds: Int = 60,
    val clipboardClearSeconds: Int = 60,
    /** 분류별 기본 변경 주기(일). 값이 null이면 "유출 의심 시만" */
    val categoryIntervals: Map<String, Int?> = mapOf(
        Categories.COMPANY to 90,
        Categories.FINANCE to 180,
        Categories.PERSONAL to null,
        Categories.EQUIPMENT to null,
        Categories.OTHER to null,
    ),
    /** 묶음 알림: 매월 n번째 주의 요일(1=월요일)·시각 (4단계) */
    val notifyWeekOfMonth: Int = 1,
    val notifyDayOfWeek: Int = 1,
    val notifyHour: Int = 9,
    val backupFolderUri: String? = null,
    val defaultSpecials: String = DEFAULT_SPECIALS,
    val autoCategoryRules: List<AutoCategoryRule> = emptyList(),
    val lastBackupAt: Long? = null,
)

/** 금고에 암호화되어 저장되는 전체 데이터 */
@Serializable
data class VaultData(
    val entries: List<Entry> = emptyList(),
    val rules: List<PasswordRule> = PasswordRule.defaults(),
    val groups: List<LinkGroup> = emptyList(),
    val categories: List<String> = Categories.DEFAULTS,
    val settings: Settings = Settings(),
) {
    fun ruleFor(entry: Entry?): PasswordRule =
        entry?.customRule
            ?: rules.firstOrNull { it.id == entry?.ruleId }
            ?: rules.firstOrNull { it.id == PasswordRule.ID_MEMORABLE }
            ?: PasswordRule.defaults(settings.defaultSpecials).first()
}
