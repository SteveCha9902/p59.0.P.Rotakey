package com.jwchoi.rotakey.generator

import com.jwchoi.rotakey.model.PasswordRule
import com.jwchoi.rotakey.model.PasswordStyle
import java.io.InputStream
import java.security.SecureRandom

/** 내장 단어 목록 (EFF Short Wordlist 1, CC BY 3.0, https://www.eff.org/dice) */
object WordList {
    fun load(input: InputStream): List<String> =
        input.bufferedReader(Charsets.UTF_8).readLines()
            .map { it.trim().lowercase() }
            .filter { it.matches(Regex("[a-z]{3,6}")) }
            .distinct()
}

/** 규칙 검사기. 생성 결과와 사용자가 직접 입력한 비밀번호 모두에 쓴다. */
object RuleChecker {
    fun violations(pw: String, rule: PasswordRule): List<String> {
        val v = mutableListOf<String>()
        if (pw.length < rule.minLength) v += "최소 ${rule.minLength}자"
        if (pw.length > rule.maxLength) v += "최대 ${rule.maxLength}자"
        if (rule.requireUpper && pw.none { it in 'A'..'Z' }) v += "대문자 필요"
        if (rule.requireLower && pw.none { it in 'a'..'z' }) v += "소문자 필요"
        if (rule.requireDigit && pw.none { it in '0'..'9' }) v += "숫자 필요"
        val specials = pw.filter { !it.isLetterOrDigit() }
        if (rule.requireSpecial && specials.isEmpty()) v += "특수문자 필요"
        if (specials.any { it !in rule.allowedSpecials }) v += "허용되지 않은 특수문자"
        if (pw.any { it in rule.forbiddenChars }) v += "금지 문자 포함"
        if (rule.noTripleRepeat && hasTripleRepeat(pw)) v += "같은 문자 3회 연속"
        return v
    }

    fun satisfies(pw: String, rule: PasswordRule) = violations(pw, rule).isEmpty()

    fun hasTripleRepeat(pw: String): Boolean =
        (2 until pw.length).any { pw[it] == pw[it - 1] && pw[it] == pw[it - 2] }

    /** "단어" = 영문자 3자 이상 연속(대소문자 무시) */
    fun words(pw: String): Set<String> =
        Regex("[A-Za-z]{3,}").findAll(pw).map { it.value.lowercase() }.toSet()

    fun sharesWord(a: String, b: String): Boolean = words(a).intersect(words(b)).isNotEmpty()
}

/**
 * 비밀번호 생성기. 난수는 SecureRandom만 쓴다.
 * 규칙을 만족하지 않거나 최근 비밀번호와 겹치는 결과는 보여 주지 않고 내부에서 다시 만든다.
 */
class PasswordGenerator(
    private val words: List<String>,
    private val random: SecureRandom = SecureRandom(),
) {
    /**
     * @param recent 현재 + 이전 비밀번호(최근 5개). 이 값들과 같으면 안 된다.
     * @param previous 직전 비밀번호. 단어가 겹치면 안 된다.
     */
    data class Result(
        val password: String,
        /** 기억형 규칙이 이 사이트 조건과 맞지 않아 무작위형으로 만들었는지 */
        val fellBackToRandom: Boolean,
    )

    fun generate(
        rule: PasswordRule,
        recent: List<String> = emptyList(),
        previous: String? = null,
        style: PasswordStyle = rule.style,
    ): Result {
        val useMemorable = style == PasswordStyle.MEMORABLE && memorableFeasible(rule)
        repeat(MAX_ATTEMPTS) {
            val pw = if (useMemorable) memorable(rule) else randomPw(rule)
            if (pw != null &&
                RuleChecker.satisfies(pw, rule) &&
                pw !in recent &&
                (previous == null || !RuleChecker.sharesWord(pw, previous))
            ) {
                return Result(pw, fellBackToRandom = style == PasswordStyle.MEMORABLE && !useMemorable)
            }
        }
        throw IllegalArgumentException("규칙을 만족하는 비밀번호를 만들 수 없습니다. 규칙을 확인해 주세요.")
    }

    /** 기억형 마스터 비밀번호 추천: 단어 4개 + 숫자 2자리 (예: Acorn-Bless-Crisp-Delta-47) */
    fun masterSuggestion(): String {
        val parts = List(4) { cap(words[random.nextInt(words.size)]) }
        return parts.joinToString("-") + "-" + (10 + random.nextInt(90))
    }

    private fun specialsOf(rule: PasswordRule) =
        rule.allowedSpecials.filter { it !in rule.forbiddenChars && !it.isLetterOrDigit() }

    /** 기억형 형식(단어+특수+단어+숫자2+특수)으로 이 규칙을 만족할 수 있는지 */
    fun memorableFeasible(rule: PasswordRule): Boolean {
        if (specialsOf(rule).isEmpty()) return false
        val lens = words.filter { w -> w.none { it in rule.forbiddenChars || it.uppercaseChar() in rule.forbiddenChars } }
            .map { it.length }
        if (lens.isEmpty()) return false
        val min = lens.min() * 2 + 4
        val max = lens.max() * 2 + 4
        return rule.maxLength >= min && rule.minLength <= max
    }

    /** 예) Storm$JunglE97! — 결정 D5: 단어2는 첫 글자·끝 글자만 대문자(따라 치기 쉬움) */
    private fun memorable(rule: PasswordRule): String? {
        val specials = specialsOf(rule)
        val w1 = cap(words[random.nextInt(words.size)])
        var w2 = words[random.nextInt(words.size)]
        if (w1.equals(w2, ignoreCase = true)) return null
        w2 = w2.first().uppercaseChar() + w2.substring(1, w2.length - 1) + w2.last().uppercaseChar()
        val s1 = specials[random.nextInt(specials.length)]
        val s2 = specials[random.nextInt(specials.length)]
        val digits = "%02d".format(random.nextInt(100))
        return "$w1$s1$w2$digits$s2"
    }

    private fun randomPw(rule: PasswordRule): String? {
        val ambiguous = "0Ol1I"
        fun clean(s: String) = s.filter { it !in rule.forbiddenChars && !(rule.excludeAmbiguous && it in ambiguous) }
        val upper = clean("ABCDEFGHIJKLMNOPQRSTUVWXYZ")
        val lower = clean("abcdefghijklmnopqrstuvwxyz")
        val digit = clean("0123456789")
        val special = clean(specialsOf(rule))
        val pools = buildList {
            if (rule.requireUpper) add(upper)
            if (rule.requireLower) add(lower)
            if (rule.requireDigit) add(digit)
            if (rule.requireSpecial) add(special)
        }.ifEmpty { listOf(lower, digit) }
        if (pools.any { it.isEmpty() }) return null
        val all = pools.joinToString("")
        val len = rule.randomLength.coerceIn(16, 32).coerceIn(rule.minLength, rule.maxLength.coerceAtLeast(rule.minLength))
        if (len < pools.size) return null
        // 필수 종류를 1자씩 넣고 나머지를 채운 뒤 섞는다(Fisher–Yates, SecureRandom).
        val chars = pools.map { it[random.nextInt(it.length)] }.toMutableList()
        while (chars.size < len) chars += all[random.nextInt(all.length)]
        for (i in chars.indices.reversed()) {
            val j = random.nextInt(i + 1)
            val t = chars[i]; chars[i] = chars[j]; chars[j] = t
        }
        return chars.joinToString("")
    }

    private fun cap(w: String) = w.replaceFirstChar { it.uppercaseChar() }

    companion object {
        const val MAX_ATTEMPTS = 2000
    }
}
