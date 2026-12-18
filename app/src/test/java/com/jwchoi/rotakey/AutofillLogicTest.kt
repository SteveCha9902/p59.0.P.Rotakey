package com.jwchoi.rotakey

import com.jwchoi.rotakey.autofill.AutoCategorizer
import com.jwchoi.rotakey.autofill.DomainUtils
import com.jwchoi.rotakey.autofill.EntryMatcher
import com.jwchoi.rotakey.autofill.FieldInfo
import com.jwchoi.rotakey.autofill.FormClassifier
import com.jwchoi.rotakey.autofill.FormKind
import com.jwchoi.rotakey.autofill.SaveLogic
import com.jwchoi.rotakey.model.Entry
import com.jwchoi.rotakey.model.EntryOps
import com.jwchoi.rotakey.model.VaultData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 3단계: 폼 분류, 도메인 매칭(피싱 방지), 자동 분류, 저장 판단 */
class AutofillLogicTest {
    private val TEXT = 1
    private val PW = 1 or 0x80
    private val WEB_PW = 1 or 0xe0
    private val EMAIL = 1 or 0x20

    private fun e(id: String, url: String = "", pkg: String = "", user: String = "", pw: String = "Old#Pw11!") =
        Entry(id = id, title = id, username = user, password = pw, url = url, packageName = pkg,
            createdAt = 0, updatedAt = 0, passwordChangedAt = 0)

    @Test fun login_form() {
        val f = FormClassifier.classify(listOf(FieldInfo("u", inputType = EMAIL), FieldInfo("p", inputType = PW)))!!
        assertEquals(FormKind.LOGIN, f.kind)
        assertEquals("u", f.username?.id)
        assertEquals(listOf("p"), f.currentPassword.map { it.id })
    }

    @Test fun change_form_by_hints() {
        val f = FormClassifier.classify(listOf(
            FieldInfo("cur", autofillHints = listOf("password")),
            FieldInfo("new", autofillHints = listOf("newPassword")),
            FieldInfo("conf", autofillHints = listOf("newPassword")),
        ))!!
        assertEquals(FormKind.CHANGE, f.kind)
        assertEquals(listOf("cur"), f.currentPassword.map { it.id })
        assertEquals(listOf("new", "conf"), f.newPasswords.map { it.id })
    }

    @Test fun change_form_by_count_3_and_web_autocomplete() {
        val byCount = FormClassifier.classify(listOf(FieldInfo("a", inputType = PW), FieldInfo("b", inputType = PW), FieldInfo("c", inputType = PW)))!!
        assertEquals(FormKind.CHANGE, byCount.kind)
        assertEquals(listOf("a"), byCount.currentPassword.map { it.id })

        val web = FormClassifier.classify(listOf(
            FieldInfo("id", htmlType = "text", htmlAutocomplete = "username"),
            FieldInfo("cur", htmlType = "password", htmlAutocomplete = "current-password"),
            FieldInfo("new", htmlType = "password", htmlAutocomplete = "new-password"),
        ))!!
        assertEquals(FormKind.CHANGE, web.kind)
        assertEquals("id", web.username?.id)
    }

    @Test fun signup_two_password_fields() {
        val f = FormClassifier.classify(listOf(FieldInfo("e", inputType = EMAIL), FieldInfo("p1", inputType = WEB_PW), FieldInfo("p2", inputType = WEB_PW)))!!
        assertEquals(FormKind.NEW_ONLY, f.kind)
        assertEquals(2, f.newPasswords.size)
    }

    @Test fun no_password_field_means_no_form() {
        assertNull(FormClassifier.classify(listOf(FieldInfo("q", inputType = TEXT))))
    }

    @Test fun domain_matching_blocks_lookalikes() {
        assertEquals("naver.com", DomainUtils.host("https://www.Naver.com:443/login?x=1"))
        assertTrue(DomainUtils.matches("nid.naver.com", "naver.com"))
        assertTrue(DomainUtils.matches("naver.com", "naver.com"))
        assertFalse(DomainUtils.matches("naver.com.evil.io", "naver.com"))
        assertFalse(DomainUtils.matches("fakenaver.com", "naver.com"))
        assertFalse(DomainUtils.matches("naver.com", "nid.naver.com"))
    }

    @Test fun matcher_web_uses_domain_not_browser_package() {
        val list = listOf(e("n", url = "naver.com"), e("c", pkg = "com.android.chrome"), e("app", pkg = "com.kakao.talk"))
        assertEquals(listOf("n"), EntryMatcher.find(list, "nid.naver.com", "com.android.chrome").map { it.id })
        assertEquals(listOf("app"), EntryMatcher.find(list, null, "com.kakao.talk").map { it.id })
        assertTrue(EntryMatcher.find(list, "evil.com", "com.android.chrome").isEmpty())
    }

    @Test fun autoCategory_builtin_and_learned() {
        val d = VaultData()
        assertEquals("금융", AutoCategorizer.categorize(d, "https://obank.kbstar.com", null))
        assertEquals("금융", AutoCategorizer.categorize(d, null, "viva.republica.toss"))
        assertEquals("개인", AutoCategorizer.categorize(d, "naver.com", null))
        val learned = AutoCategorizer.learn(d, "groupware.mycorp.co.kr", "회사")
        assertEquals("회사", AutoCategorizer.categorize(learned, "https://mail.groupware.mycorp.co.kr", null))
        // 다시 고치면 덮어쓴다(규칙 1개 유지)
        val relearned = AutoCategorizer.learn(learned, "groupware.mycorp.co.kr", "기타")
        assertEquals(1, relearned.settings.autoCategoryRules.size)
        assertEquals("기타", AutoCategorizer.categorize(relearned, "groupware.mycorp.co.kr", null))
    }

    @Test fun saveDecision_new_update_same_pending() {
        val base = VaultData(entries = listOf(e("n", url = "naver.com", user = "me")))
        assertTrue(SaveLogic.decide(base, "daum.net", "com.android.chrome", "me", "X#1aaa", null) is SaveLogic.Decision.New)
        assertEquals("daum.net", (SaveLogic.decide(base, "daum.net", null, "me", "X", null) as SaveLogic.Decision.New).title)
        assertTrue(SaveLogic.decide(base, "nid.naver.com", null, "me", "New#Pw22!", null) is SaveLogic.Decision.Update)
        assertTrue(SaveLogic.decide(base, "naver.com", null, "me", "Old#Pw11!", null) is SaveLogic.Decision.AlreadySaved)
        // 같은 사이트, 다른 아이디 → 새 항목(다른 계정)
        assertTrue(SaveLogic.decide(base, "naver.com", null, "other", "Old#Pw11!", null) is SaveLogic.Decision.New)

        val pending = VaultData(entries = listOf(EntryOps.startPending(e("n", url = "naver.com", user = "me"), "Pend#Pw33!", 1)))
        assertTrue(SaveLogic.decide(pending, "naver.com", null, "me", "Pend#Pw33!", null) is SaveLogic.Decision.CompletePending)
    }

    @Test fun saveDecision_signupEntryWithoutUsername_isMatched() {
        // 가입 시 앱이 만든 항목(아이디 없음) → 제출 후 저장 요청이 오면 같은 항목으로 인식
        val d = VaultData(entries = listOf(e("s", url = "shop.com", user = "", pw = "Gen#Pw44!")))
        assertTrue(SaveLogic.decide(d, "shop.com", null, "newuser", "Gen#Pw44!", null) is SaveLogic.Decision.AlreadySaved)
    }
}
