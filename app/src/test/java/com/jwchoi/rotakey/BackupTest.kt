package com.jwchoi.rotakey

import com.jwchoi.rotakey.backup.BackupFiles
import com.jwchoi.rotakey.model.Entry
import com.jwchoi.rotakey.model.VaultData
import com.jwchoi.rotakey.vault.LockState
import com.jwchoi.rotakey.vault.VaultCrypto
import com.jwchoi.rotakey.vault.VaultFile
import com.jwchoi.rotakey.vault.VaultSession
import com.jwchoi.rotakey.vault.VaultStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 명세 "암호화·저장 (2단계)" + 백업 파일 규칙 */
class BackupTest {
    @get:Rule val tmp = TemporaryFolder()

    private val crypto = VaultCrypto(BcArgon2Kdf())
    private val master = "old master password 1".toCharArray()

    private fun sampleData(n: Int) = VaultData(entries = List(n) { i ->
        Entry(id = "$i", title = "사이트$i", password = "Pw#$i-Abc12!", createdAt = 1, updatedAt = 1000L + i, passwordChangedAt = 1)
    })

    private fun newSession(dir: String) = VaultSession(VaultStore(File(tmp.newFolder(dir), "vault.myvt")), crypto)

    @Test fun backupBytes_fromDisk_stripsKeyB_withoutDek() {
        val (f, _) = crypto.create(master.copyOf(), "{}".toByteArray())
        val onDisk = crypto.withKeyB(f, ByteArray(60) { 9 }).toBytes()
        val backup = BackupFiles.toBackupBytes(onDisk) // DEK 없이(=잠긴 상태) 만들 수 있어야 한다
        assertNull(VaultFile.parse(backup).keyB)
        // 마스터 비밀번호로 열림
        val dek = crypto.unlockWithPassword(VaultFile.parse(backup), master.copyOf())
        assertEquals("{}", String(crypto.decrypt(VaultFile.parse(backup), dek)))
    }

    @Test fun fileNames_sortByTime_andKeepLatest5() {
        val names = (1..8).map { BackupFiles.fileName(1_700_000_000_000L + it * 86_400_000L) } +
            listOf("다른파일.txt", "Rotakey-backup-x.txt")
        val del = BackupFiles.namesToDelete(names)
        assertEquals(3, del.size)
        assertTrue(del.all { BackupFiles.isBackupName(it) })
        val kept = names.filter { BackupFiles.isBackupName(it) } - del.toSet()
        assertEquals(5, kept.size)
        assertTrue(kept.min() > del.max()) // 남은 것이 모두 더 최신
        assertFalse("다른파일.txt" in del)
    }

    @Test fun session_export_then_import_onNewDevice() = runBlocking {
        // 예전 폰
        val oldPhone = newSession("old")
        oldPhone.createNew(master.copyOf(), sampleData(3))
        oldPhone.update { it.copy(entries = it.entries + sampleData(4).entries.last()) } // 저장 직후 백업해도 반영돼야 함
        val backup = oldPhone.backupBytes()
        assertNull(VaultFile.parse(backup).keyB)

        // 새 폰: 금고 없음 → 가져오기
        val newPhone = newSession("new")
        assertEquals(LockState.NO_VAULT, newPhone.state.value)
        assertNull(newPhone.importBackup(backup, "wrong password!!".toCharArray()))
        val summary = newPhone.importBackup(backup, master.copyOf())
        assertNotNull(summary)
        assertEquals(4, summary!!.entryCount)
        assertEquals(1003L, summary.lastModified)
        assertEquals(LockState.UNLOCKED, newPhone.state.value)
        assertNull(newPhone.keyB()) // 지문은 새 폰에서 다시 등록

        // 잠갔다가 마스터 비밀번호로 다시 열림
        newPhone.lock()
        assertTrue(newPhone.unlockWithPassword(master.copyOf()))
    }

    @Test fun session_changeMaster_keepsData_andKeyB() = runBlocking {
        val s = newSession("chg")
        s.createNew(master.copyOf(), sampleData(2))
        s.setKeyB(ByteArray(60) { 3 })
        val newPw = "brand new master 22".toCharArray()

        assertFalse(s.changeMaster("not the master".toCharArray(), newPw.copyOf()))
        assertTrue(s.changeMaster(master.copyOf(), newPw.copyOf()))
        assertNotNull(s.keyB()) // 지문 열쇠는 그대로

        // 변경 후 저장도 새 비밀번호 기준으로 유지되는지
        s.update { it.copy(entries = it.entries.drop(1)) }
        s.flush()
        s.lock()
        assertFalse(s.unlockWithPassword(master.copyOf()))
        assertTrue(s.unlockWithPassword(newPw.copyOf()))
        assertEquals(1, s.data.value!!.entries.size)
        assertTrue(s.verifyMaster(newPw.copyOf()))
        assertFalse(s.verifyMaster(master.copyOf()))
    }

    @Test fun oldBackup_stillOpensWithOldPassword_afterChange() = runBlocking {
        val s = newSession("old-backup")
        s.createNew(master.copyOf(), sampleData(1))
        val before = s.backupBytes()
        assertTrue(s.changeMaster(master.copyOf(), "another master 333".toCharArray()))
        val restored = newSession("restore").importBackup(before, master.copyOf())
        assertEquals(1, restored!!.entryCount)
    }
}
