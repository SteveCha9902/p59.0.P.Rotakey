package com.jwchoi.rotakey.autofill

import com.jwchoi.rotakey.model.AutoCategoryRule
import com.jwchoi.rotakey.model.Categories
import com.jwchoi.rotakey.model.Entry
import com.jwchoi.rotakey.model.VaultData

/**
 * 자동완성 순수 로직(안드로이드 의존 없음 → 단위 테스트 대상).
 * 안드로이드 화면 구조(AssistStructure)는 StructureParser가 [FieldInfo] 목록으로 바꿔서 넘긴다.
 */

/** 입력칸 하나의 정보 */
data class FieldInfo<T>(
    val id: T,
    val autofillHints: List<String> = emptyList(),
    val htmlType: String? = null,
    val htmlAutocomplete: String? = null,
    val inputType: Int = 0,
    /** 아이디·이름·힌트 문구 등(소문자로 비교) */
    val idEntry: String? = null,
    val hintText: String? = null,
    val value: String? = null,
)

enum class FormKind {
    /** 로그인: 아이디 + 비밀번호 1칸 */
    LOGIN,
    /** 변경: 현재 비밀번호 + 새 비밀번호(·확인) */
    CHANGE,
    /** 새 비밀번호만(가입 또는 현재 칸 없는 변경) */
    NEW_ONLY,
}

data class ParsedForm<T>(
    val username: FieldInfo<T>?,
    val currentPassword: List<FieldInfo<T>>,
    val newPasswords: List<FieldInfo<T>>,
    val kind: FormKind,
) {
    val allIds: List<T> get() = listOfNotNull(username?.id) + currentPassword.map { it.id } + newPasswords.map { it.id }
    val passwordIds: List<T> get() = currentPassword.map { it.id } + newPasswords.map { it.id }
}

object FormClassifier {
    // android.text.InputType 상수(안드로이드 의존 없이 쓰기 위해 값으로 둔다)
    private const val CLASS_MASK = 0x0000000f
    private const val VARIATION_MASK = 0x00000ff0
    private const val TYPE_CLASS_TEXT = 1
    private const val TYPE_CLASS_NUMBER = 2
    private const val TEXT_PASSWORD = 0x80
    private const val TEXT_VISIBLE_PASSWORD = 0x90
    private const val TEXT_WEB_PASSWORD = 0xe0
    private const val TEXT_EMAIL = 0x20
    private const val TEXT_WEB_EMAIL = 0xd0
    private const val NUMBER_PASSWORD = 0x10

    private fun hints(f: FieldInfo<*>) = f.autofillHints.map { it.lowercase() }

    fun isNewPassword(f: FieldInfo<*>): Boolean =
        hints(f).any { it == "newpassword" || it == "new-password" } ||
            f.htmlAutocomplete?.lowercase()?.contains("new-password") == true

    fun isPassword(f: FieldInfo<*>): Boolean {
        if (isNewPassword(f)) return true
        if (hints(f).any { it == "password" || it == "current-password" || it.contains("password") }) return true
        if (f.htmlType?.lowercase() == "password") return true
        if (f.htmlAutocomplete?.lowercase()?.contains("current-password") == true) return true
        val cls = f.inputType and CLASS_MASK
        val variation = f.inputType and VARIATION_MASK
        if (cls == TYPE_CLASS_TEXT && variation in setOf(TEXT_PASSWORD, TEXT_VISIBLE_PASSWORD, TEXT_WEB_PASSWORD)) return true
        if (cls == TYPE_CLASS_NUMBER && variation == NUMBER_PASSWORD) return true
        return false
    }

    fun isUsername(f: FieldInfo<*>): Boolean {
        val h = hints(f)
        if (h.any { it == "username" || it == "emailaddress" || it == "email" || it == "phone" || it.contains("username") }) return true
        val ac = f.htmlAutocomplete?.lowercase() ?: ""
        if (ac.contains("username") || ac.contains("email")) return true
        if (f.htmlType?.lowercase() == "email") return true
        val cls = f.inputType and CLASS_MASK
        val variation = f.inputType and VARIATION_MASK
        if (cls == TYPE_CLASS_TEXT && (variation == TEXT_EMAIL || variation == TEXT_WEB_EMAIL)) return true
        val words = listOfNotNull(f.idEntry, f.hintText).joinToString(" ").lowercase()
        return listOf("user", "login", "email", "account", "아이디", "계정").any { words.contains(it) } && !words.contains("password")
    }

    /** 칸 목록(화면 순서) → 폼 분류. 비밀번호 칸이 없으면 null. */
    fun <T> classify(fields: List<FieldInfo<T>>): ParsedForm<T>? {
        val pw = fields.filter { isPassword(it) }
        if (pw.isEmpty() || pw.size > 3) return null
        val firstPwIndex = fields.indexOf(pw.first())
        val username = fields.take(firstPwIndex).lastOrNull { !isPassword(it) && isUsername(it) }
            ?: fields.take(firstPwIndex).lastOrNull { !isPassword(it) }
            ?: fields.firstOrNull { !isPassword(it) && isUsername(it) }

        val hinted = pw.filter { isNewPassword(it) }
        val (current, new) = when {
            // 힌트가 있으면 힌트를 따른다
            hinted.isNotEmpty() -> pw.filter { it !in hinted } to hinted
            pw.size == 1 -> pw to emptyList()
            // 2칸: 새 비밀번호 + 확인(가입 또는 현재 칸 없는 변경)
            pw.size == 2 -> emptyList<FieldInfo<T>>() to pw
            // 3칸: 현재 + 새 + 확인
            else -> listOf(pw[0]) to pw.drop(1)
        }
        val kind = when {
            new.isEmpty() -> FormKind.LOGIN
            current.isEmpty() -> FormKind.NEW_ONLY
            else -> FormKind.CHANGE
        }
        return ParsedForm(username, current, new, kind)
    }
}

object DomainUtils {
    /** "https://www.Naver.com:443/login" → "naver.com" */
    fun host(url: String?): String {
        if (url.isNullOrBlank()) return ""
        var s = url.trim().lowercase()
        s = s.substringAfter("://", s)
        s = s.substringBefore('/').substringBefore('?').substringBefore('#')
        s = s.substringAfterLast('@')
        s = s.substringBefore(':')
        if (s.startsWith("www.")) s = s.removePrefix("www.")
        return s.trim('.')
    }

    /**
     * 요청 도메인이 저장된 도메인과 같거나 그 하위 도메인일 때만 일치(nid.naver.com ↔ naver.com).
     * 반대 방향(저장 nid.naver.com, 요청 naver.com)이나 비슷한 이름(naver.com.evil.io)은 불일치 → 피싱 방지.
     */
    fun matches(requestHost: String, entryHost: String): Boolean {
        if (requestHost.isEmpty() || entryHost.isEmpty()) return false
        return requestHost == entryHost || requestHost.endsWith(".$entryHost")
    }
}

object EntryMatcher {
    /**
     * 웹이면 도메인으로만, 앱이면 패키지명으로만 찾는다.
     * (브라우저 패키지명으로 찾으면 모든 사이트가 섞이므로 웹 도메인이 있으면 패키지는 보지 않는다)
     */
    fun find(entries: List<Entry>, webDomain: String?, packageName: String?): List<Entry> {
        val host = DomainUtils.host(webDomain)
        return if (host.isNotEmpty()) {
            entries.filter { DomainUtils.matches(host, DomainUtils.host(it.url)) }
        } else if (!packageName.isNullOrBlank()) {
            entries.filter { it.packageName == packageName }
        } else emptyList()
    }
}

/** 웹 도메인/패키지명 → 분류. 사용자가 고친 분류는 규칙으로 저장되어 이후 우선 적용된다. */
object AutoCategorizer {
    private val FINANCE_HINTS = listOf(
        "bank", "card", "pay", "stock", "securities", "invest", "insurance", "toss", "kbstar", "shinhan", "woori",
        "hana", "nonghyup", "nhbank", "ibk", "kakaobank", "kbank", "citi", "upbit", "bithumb", "kiwoom", "mirae",
        "samsungpop", "koreainvestment", "creon", "hyundaicard", "lottecard", "bccard", "samsungcard", "paypal",
    )

    fun keyFor(webDomain: String?, packageName: String?): String {
        val host = DomainUtils.host(webDomain)
        return host.ifEmpty { packageName.orEmpty() }
    }

    fun categorize(data: VaultData, webDomain: String?, packageName: String?): String {
        val host = DomainUtils.host(webDomain)
        val pkg = packageName.orEmpty()
        data.settings.autoCategoryRules.firstOrNull { r ->
            (host.isNotEmpty() && DomainUtils.matches(host, r.pattern)) || (pkg.isNotEmpty() && pkg == r.pattern)
        }?.let { r -> if (r.category in data.categories) return r.category }
        val text = "$host $pkg"
        if (text.isNotBlank() && FINANCE_HINTS.any { text.contains(it) } && Categories.FINANCE in data.categories) {
            return Categories.FINANCE
        }
        return if (Categories.PERSONAL in data.categories) Categories.PERSONAL else data.categories.first()
    }

    /** 사용자가 분류를 직접 고르면 그 사이트/앱의 규칙으로 기억(덮어쓰기) */
    fun learn(data: VaultData, key: String, category: String): VaultData {
        if (key.isBlank()) return data
        val rules = data.settings.autoCategoryRules.filter { it.pattern != key } + AutoCategoryRule(key, category)
        return data.copy(settings = data.settings.copy(autoCategoryRules = rules))
    }
}

/** 자동완성 저장 요청 판단 */
object SaveLogic {
    sealed interface Decision {
        data class New(val title: String) : Decision
        data class Update(val entryId: String) : Decision
        data class CompletePending(val entryId: String) : Decision
        data class AlreadySaved(val entryId: String) : Decision
    }

    fun titleFor(webDomain: String?, packageName: String?, appLabel: String?): String {
        val host = DomainUtils.host(webDomain)
        return when {
            host.isNotEmpty() -> host
            !appLabel.isNullOrBlank() -> appLabel
            else -> packageName.orEmpty().substringAfterLast('.').ifEmpty { "새 항목" }
        }
    }

    fun decide(data: VaultData, webDomain: String?, packageName: String?, username: String, password: String, appLabel: String?): Decision {
        val matches = EntryMatcher.find(data.entries, webDomain, packageName)
        val sameUser = matches.filter { it.username.equals(username, ignoreCase = true) }
        val target = sameUser.firstOrNull() ?: matches.singleOrNull()?.takeIf { username.isEmpty() || it.username.isEmpty() }
        return when {
            target == null -> Decision.New(titleFor(webDomain, packageName, appLabel))
            target.pendingPassword != null && target.pendingPassword == password -> Decision.CompletePending(target.id)
            target.password == password -> Decision.AlreadySaved(target.id)
            else -> Decision.Update(target.id)
        }
    }
}
