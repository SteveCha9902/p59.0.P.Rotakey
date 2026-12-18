package com.jwchoi.rotakey.vault

import com.jwchoi.rotakey.crypto.AesGcm
import com.jwchoi.rotakey.crypto.Kdf
import com.jwchoi.rotakey.crypto.KdfParams
import com.jwchoi.rotakey.crypto.PasswordBytes
import java.security.SecureRandom

/**
 * 봉투 암호화 조립부 (Keystore와 무관한 순수 로직 → PC 단위 테스트 가능).
 *
 * - DEK: 무작위 256비트. 데이터 전체를 이 키로 AES-256-GCM 암호화.
 * - 열쇠A: 마스터 비밀번호 → Argon2id → KEK → DEK 암호화 (새 폰 이전용, 이식 가능)
 * - 열쇠B: Keystore 키로 감싼 DEK. 이 클래스는 열쇠B를 불투명한 바이트로만 다룬다.
 * - 마스터 비밀번호는 저장하지 않는다. 열쇠A 복호화 성공 여부로만 검증한다.
 */
class VaultCrypto(
    private val kdf: Kdf,
    private val random: SecureRandom = SecureRandom(),
    private val kdfParams: KdfParams = KdfParams.DEFAULT,
) {
    /** 새 금고 생성. 반환된 DEK는 세션이 보관하고, 잠글 때 0으로 지운다. */
    fun create(password: CharArray, plaintext: ByteArray): Pair<VaultFile, ByteArray> {
        val dek = ByteArray(AesGcm.KEY_LEN).also { random.nextBytes(it) }
        val salt = ByteArray(VaultFile.SALT_LEN).also { random.nextBytes(it) }
        val skeleton = VaultFile(
            VaultFile.CURRENT_VERSION, kdfParams, salt,
            keyA = ByteArray(0), keyB = null, dataNonce = ByteArray(0), ciphertext = ByteArray(0),
        )
        val keyA = wrapKeyA(skeleton, password, dek)
        val file = seal(skeleton.copy(keyA = keyA), dek, plaintext)
        return file to dek
    }

    /** 마스터 비밀번호로 DEK 복원. 틀리면 [com.jwchoi.rotakey.crypto.VaultOpenException]. */
    fun unlockWithPassword(file: VaultFile, password: CharArray): ByteArray {
        val pw = PasswordBytes.encode(password)
        val kek = try {
            kdf.deriveKey(pw, file.salt, file.kdfParams)
        } finally {
            pw.fill(0)
        }
        try {
            val nonce = file.keyA.copyOfRange(0, AesGcm.NONCE_LEN)
            val ct = file.keyA.copyOfRange(AesGcm.NONCE_LEN, file.keyA.size)
            val dek = AesGcm.decrypt(kek, nonce, ct, file.keyAAad())
            // 열쇠A가 맞아도 데이터가 변조됐으면 여기서 실패해야 하므로 데이터까지 검증한다.
            try {
                decrypt(file, dek).fill(0)
            } catch (e: Exception) {
                dek.fill(0)
                throw e
            }
            return dek
        } finally {
            kek.fill(0)
        }
    }

    /** DEK로 데이터 복호화 (헤더 변조 시 실패) */
    fun decrypt(file: VaultFile, dek: ByteArray): ByteArray =
        AesGcm.decrypt(dek, file.dataNonce, file.ciphertext, file.dataAad())

    /** 같은 DEK로 데이터를 다시 암호화. 매번 새 nonce를 쓴다. */
    fun seal(file: VaultFile, dek: ByteArray, plaintext: ByteArray): VaultFile {
        // nonce를 먼저 새로 만들어야 AAD(보호 헤더+nonce)를 구성할 수 있다.
        val nonce = AesGcm.newNonce(random)
        val withNonce = file.copy(dataNonce = nonce)
        val sealed = AesGcm.encryptWithNonce(dek, nonce, plaintext, withNonce.dataAad())
        return withNonce.copy(ciphertext = sealed.ciphertext)
    }

    /**
     * 마스터 비밀번호 변경: DEK는 그대로 두고 열쇠A만 새 salt로 다시 만든다.
     * (열쇠A가 AAD에 포함되므로 데이터 암호문은 같은 DEK로 새 nonce를 써서 다시 봉인한다.)
     */
    fun changePassword(file: VaultFile, dek: ByteArray, newPassword: CharArray): VaultFile {
        val plaintext = decrypt(file, dek)
        try {
            val salt = ByteArray(VaultFile.SALT_LEN).also { random.nextBytes(it) }
            val base = file.copy(kdfParams = kdfParams, salt = salt, keyA = ByteArray(0))
            val keyA = wrapKeyA(base, newPassword, dek)
            return seal(base.copy(keyA = keyA), dek, plaintext)
        } finally {
            plaintext.fill(0)
        }
    }

    /** 열쇠B 교체/제거. 열쇠B는 AAD 밖이라 재암호화가 필요 없다(결정 D2). */
    fun withKeyB(file: VaultFile, keyB: ByteArray?): VaultFile = file.copy(keyB = keyB)

    /** 백업/이전 파일: 같은 형식, 열쇠B 제외 */
    fun toBackup(file: VaultFile): VaultFile = withKeyB(file, null)

    private fun wrapKeyA(fileWithSalt: VaultFile, password: CharArray, dek: ByteArray): ByteArray {
        val pw = PasswordBytes.encode(password)
        val kek = try {
            kdf.deriveKey(pw, fileWithSalt.salt, fileWithSalt.kdfParams)
        } finally {
            pw.fill(0)
        }
        try {
            val sealed = AesGcm.encrypt(kek, dek, fileWithSalt.keyAAad(), random)
            return sealed.nonce + sealed.ciphertext
        } finally {
            kek.fill(0)
        }
    }
}
