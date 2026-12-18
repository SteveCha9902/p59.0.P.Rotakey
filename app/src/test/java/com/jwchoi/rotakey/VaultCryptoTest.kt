package com.jwchoi.rotakey

import com.jwchoi.rotakey.crypto.KdfParams
import com.jwchoi.rotakey.crypto.VaultOpenException
import com.jwchoi.rotakey.vault.VaultCrypto
import com.jwchoi.rotakey.vault.VaultFile
import com.jwchoi.rotakey.vault.VaultStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** 명세 "암호화·저장 (1~2단계, JUnit)" 항목 */
class VaultCryptoTest {
    @get:Rule val tmp = TemporaryFolder()

    // 실제 명세 파라미터(64MB/3/4)를 그대로 사용한다.
    private val crypto = VaultCrypto(BcArgon2Kdf(), kdfParams = KdfParams.DEFAULT)
    private val pw = "correct horse battery".toCharArray()
    private val plain = """{"entries":[{"title":"테스트","password":"Storm${'$'}JunglE97!"}]}""".toByteArray()

    private fun roundTrip(bytes: ByteArray, password: CharArray): ByteArray {
        val f = VaultFile.parse(bytes)
        val dek = crypto.unlockWithPassword(f, password)
        return crypto.decrypt(f, dek)
    }

    private fun assertOpenFails(block: () -> Unit) {
        try {
            block(); fail("열리면 안 됨")
        } catch (e: VaultOpenException) {
            assertEquals("열 수 없습니다", e.message)
        }
    }

    @Test fun correctPassword_roundTrip() {
        val (f, _) = crypto.create(pw.copyOf(), plain)
        assertArrayEquals(plain, roundTrip(f.toBytes(), pw.copyOf()))
    }

    @Test fun wrongPassword_fails() {
        val (f, _) = crypto.create(pw.copyOf(), plain)
        assertOpenFails { roundTrip(f.toBytes(), "wrong password!".toCharArray()) }
    }

    @Test fun tamperedCiphertextByte_fails() {
        val (f, _) = crypto.create(pw.copyOf(), plain)
        val b = f.toBytes(); b[b.size - 20] = (b[b.size - 20].toInt() xor 1).toByte()
        assertOpenFails { roundTrip(b, pw.copyOf()) }
    }

    @Test fun tamperedHeaderBytes_fail() {
        val (f, _) = crypto.create(pw.copyOf(), plain)
        val good = f.toBytes()
        val headerLen = f.protectedHeader().size
        // 보호 헤더의 모든 바이트를 하나씩 변조해 본다(매직·버전·파라미터·salt·열쇠A)
        for (i in 0 until headerLen) {
            val b = good.copyOf(); b[i] = (b[i].toInt() xor 0x01).toByte()
            assertOpenFails { roundTrip(b, pw.copyOf()) }
        }
        // 데이터 nonce 변조
        val nonceStart = headerLen + 2
        val b = good.copyOf(); b[nonceStart] = (b[nonceStart].toInt() xor 1).toByte()
        assertOpenFails { roundTrip(b, pw.copyOf()) }
    }

    @Test fun savingTwice_changesNonceAndBytes() {
        val (f, dek) = crypto.create(pw.copyOf(), plain)
        val a = crypto.seal(f, dek, plain)
        val b = crypto.seal(f, dek, plain)
        assertFalse(a.dataNonce.contentEquals(b.dataNonce))
        assertFalse(a.toBytes().contentEquals(b.toBytes()))
    }

    @Test fun backup_hasNoKeyB_andOpensOnNewDevice() {
        val (f, _) = crypto.create(pw.copyOf(), plain)
        val withB = crypto.withKeyB(f, ByteArray(60) { 7 }) // 이 기기 열쇠B(가짜)
        val reparsed = VaultFile.parse(withB.toBytes())
        assertNotNull(reparsed.keyB)

        val backup = crypto.toBackup(reparsed)
        val parsedBackup = VaultFile.parse(backup.toBytes())
        assertNull(parsedBackup.keyB)
        // "새 기기": Keystore 키 없음 → 마스터 비밀번호(열쇠A)만으로 복원
        assertArrayEquals(plain, roundTrip(backup.toBytes(), pw.copyOf()))
    }

    @Test fun keyB_tamperDoesNotAffectPasswordPath_butIsOutsideAad() {
        // 결정 D2: 열쇠B를 바꾸거나 빼도 데이터 검증은 유지되고 마스터 비밀번호로 열린다.
        val (f, _) = crypto.create(pw.copyOf(), plain)
        val a = crypto.withKeyB(f, ByteArray(60) { 1 })
        val b = crypto.withKeyB(a, ByteArray(60) { 2 })
        assertArrayEquals(plain, roundTrip(b.toBytes(), pw.copyOf()))
    }

    @Test fun changePassword_onlyNewWorks() {
        val (f, dek) = crypto.create(pw.copyOf(), plain)
        val newPw = "new master password".toCharArray()
        val changed = crypto.changePassword(f, dek, newPw.copyOf())
        assertArrayEquals(plain, roundTrip(changed.toBytes(), newPw.copyOf()))
        assertOpenFails { roundTrip(changed.toBytes(), pw.copyOf()) }
        // DEK는 그대로(열쇠A만 교체)
        assertArrayEquals(dek, crypto.unlockWithPassword(VaultFile.parse(changed.toBytes()), newPw.copyOf()))
    }

    @Test fun version1File_canBeRead() {
        val (f, _) = crypto.create(pw.copyOf(), plain)
        val bytes = f.toBytes()
        assertEquals('M'.code.toByte(), bytes[0]); assertEquals('T'.code.toByte(), bytes[3])
        assertEquals(1, bytes[4].toInt())
        val parsed = VaultFile.parse(bytes)
        assertEquals(VaultFile.VERSION_1, parsed.version)
        assertEquals(KdfParams.DEFAULT, parsed.kdfParams)
        assertArrayEquals(plain, roundTrip(bytes, pw.copyOf()))
    }

    @Test fun unknownVersion_fails() {
        val (f, _) = crypto.create(pw.copyOf(), plain)
        val b = f.toBytes(); b[4] = 99
        assertOpenFails { VaultFile.parse(b) }
    }

    @Test fun interruptedSave_keepsOldFileIntact() {
        val file = File(tmp.root, "vault.myvt")
        val store = VaultStore(file)
        val (f, dek) = crypto.create(pw.copyOf(), plain)
        store.write(f.toBytes())
        val before = file.readBytes()

        val newPlain = "changed".toByteArray()
        val next = crypto.seal(f, dek, newPlain)
        store.beforeCommitHook = { throw IOException("전원 꺼짐 흉내") }
        try {
            store.write(next.toBytes()); fail()
        } catch (e: IOException) { /* 예상 */ }

        assertArrayEquals(before, file.readBytes())
        assertArrayEquals(plain, roundTrip(store.read(), pw.copyOf()))

        // 남은 임시파일이 있어도 다음 저장은 정상
        store.beforeCommitHook = null
        store.write(next.toBytes())
        assertArrayEquals(newPlain, roundTrip(store.read(), pw.copyOf()))
    }

    @Test fun truncatedOrGarbageFile_fails() {
        val (f, _) = crypto.create(pw.copyOf(), plain)
        val b = f.toBytes()
        assertOpenFails { roundTrip(b.copyOf(30), pw.copyOf()) }
        assertOpenFails { roundTrip(ByteArray(200) { 5 }, pw.copyOf()) }
    }

    @Test fun absurdKdfParams_rejected() {
        val (f, _) = crypto.create(pw.copyOf(), plain)
        val b = f.toBytes()
        // 메모리 파라미터를 0x7FFFFFFF KiB로 조작 → 파싱 단계에서 거부(메모리 폭주 방지)
        b[5] = 0x7F; b[6] = 0xFF.toByte(); b[7] = 0xFF.toByte(); b[8] = 0xFF.toByte()
        assertOpenFails { VaultFile.parse(b) }
        assertTrue(true)
    }
}
