package com.jwchoi.rotakey.backup

import com.jwchoi.rotakey.vault.VaultFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 백업 파일 규칙(순수 함수 → 단위 테스트 대상).
 * 백업 = 금고 파일과 같은 형식, 열쇠B(이 기기 전용 지문 열쇠)만 제외.
 * 결정 D2 덕분에 DEK 없이(=잠긴 상태, 백그라운드에서도) 만들 수 있고, 내용은 계속 암호화된 상태다.
 */
object BackupFiles {
    const val PREFIX = "Rotakey-backup-"
    const val EXT = ".myvt"
    const val KEEP = 5
    const val MIME = "application/octet-stream"

    /** 금고 파일 바이트 → 백업 바이트(열쇠B 제거). 형식이 이상하면 예외. */
    fun toBackupBytes(vaultBytes: ByteArray): ByteArray =
        VaultFile.parse(vaultBytes).copy(keyB = null).toBytes()

    /** 예) Rotakey-backup-20261218-153000.myvt (이름순 = 시간순) */
    fun fileName(now: Long): String =
        PREFIX + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(now)) + EXT

    fun isBackupName(name: String?): Boolean =
        name != null && name.startsWith(PREFIX) && name.endsWith(EXT)

    /** 최근 [keep]개만 남기고 지울 이름들(우리 백업 파일만 대상) */
    fun namesToDelete(names: List<String>, keep: Int = KEEP): List<String> =
        names.filter { isBackupName(it) }.sortedDescending().drop(keep)
}
