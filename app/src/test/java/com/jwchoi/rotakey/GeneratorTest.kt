package com.jwchoi.rotakey

import com.jwchoi.rotakey.generator.PasswordGenerator
import com.jwchoi.rotakey.generator.RuleChecker
import com.jwchoi.rotakey.generator.WordList
import com.jwchoi.rotakey.model.PasswordRule
import com.jwchoi.rotakey.model.PasswordStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 명세 "생성기 (1단계)" 항목 */
class GeneratorTest {
    private val words: List<String> = File("src/main/assets/words.txt").inputStream().use { WordList.load(it) }
    private val gen = PasswordGenerator(words)

    private val rules = listOf(
        PasswordRule("m", "기억형 기본"),
        PasswordRule("r", "무작위 기본", PasswordStyle.RANDOM),
        PasswordRule("m2", "기억형 12~14 특수 #만", minLength = 12, maxLength = 14, allowedSpecials = "#"),
        PasswordRule("r2", "무작위 24 특수없음", PasswordStyle.RANDOM, requireSpecial = false, allowedSpecials = "", randomLength = 24),
        PasswordRule("r3", "무작위 금지문자", PasswordStyle.RANDOM, forbiddenChars = "aeiouAEIOU", randomLength = 16),
        PasswordRule("m3", "기억형인데 최소 20자 → 무작위 대체", minLength = 20, maxLength = 32),
        PasswordRule("m4", "기억형 금지문자", forbiddenChars = "s\$"),
    )

    @Test fun wordList_hasEnoughWords() {
        assertTrue("단어 ${words.size}개", words.size >= 1000)
        assertTrue(words.all { it.matches(Regex("[a-z]{3,6}")) })
    }

    @Test fun memorable_hasSpecFormat() {
        val rx = Regex("^[A-Z][a-z]{2,5}[!@#$%&*?][A-Z][a-z]{1,4}[A-Z][0-9]{2}[!@#$%&*?]$")
        repeat(500) {
            val pw = gen.generate(PasswordRule("m", "m")).password
            assertTrue(pw, rx.matches(pw))
        }
    }

    @Test fun every_rule_satisfied_1000_times() {
        for (rule in rules) {
            repeat(1000) {
                val r = gen.generate(rule)
                assertTrue("${rule.name}: ${r.password} ${RuleChecker.violations(r.password, rule)}",
                    RuleChecker.satisfies(r.password, rule))
            }
        }
    }

    @Test fun impossibleMemorable_fallsBackToRandom() {
        val r = gen.generate(rules.first { it.id == "m3" })
        assertTrue(r.fellBackToRandom)
        assertTrue(r.password.length >= 20)
    }

    @Test fun avoids_recent5_and_previousWords() {
        val rule = PasswordRule("m", "m")
        repeat(1000) {
            val recent = List(5) { gen.generate(rule).password }
            val previous = recent.first()
            val pw = gen.generate(rule, recent, previous).password
            assertFalse(pw in recent)
            assertFalse("$pw vs $previous", RuleChecker.sharesWord(pw, previous))
        }
    }

    @Test fun ruleChecker_detects() {
        val rule = PasswordRule("x", "x", minLength = 8, maxLength = 12)
        assertTrue(RuleChecker.violations("aaa", rule).isNotEmpty())
        assertTrue(RuleChecker.hasTripleRepeat("abccc1"))
        assertFalse(RuleChecker.hasTripleRepeat("abcc1"))
        assertTrue("허용되지 않은 특수문자" in RuleChecker.violations("Abcdef1^", rule))
        assertEquals(emptyList<String>(), RuleChecker.violations("Abcdef1!", rule))
    }

    @Test fun masterSuggestion_format() {
        val s = gen.masterSuggestion()
        assertTrue(s, s.matches(Regex("^([A-Z][a-z]{2,5}-){4}[0-9]{2}$")))
    }
}
