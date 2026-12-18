package com.jwchoi.rotakey.crypto

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM 래퍼(javax.crypto 표준 구현 사용).
 * - nonce(12바이트)는 암호화할 때마다 SecureRandom으로 새로 만든다. (재사용 시 GCM 보안이 무너짐)
 * - 태그 128비트. 복호화 실패는 예외로만 알리고 원인은 구분하지 않는다.
 */
object AesGcm {
    const val NONCE_LEN = 12
    const val TAG_BITS = 128
    const val KEY_LEN = 32

    class Sealed(val nonce: ByteArray, val ciphertext: ByteArray)

    fun encrypt(key: ByteArray, plaintext: ByteArray, aad: ByteArray, random: SecureRandom): Sealed =
        encryptWithNonce(key, newNonce(random), plaintext, aad)

    /** 새 nonce 생성(암호화 1회당 1개, 재사용 금지) */
    fun newNonce(random: SecureRandom): ByteArray = ByteArray(NONCE_LEN).also { random.nextBytes(it) }

    /** nonce를 AAD에 포함해야 할 때 사용. 반드시 [newNonce]로 방금 만든 nonce만 넘긴다. */
    fun encryptWithNonce(key: ByteArray, nonce: ByteArray, plaintext: ByteArray, aad: ByteArray): Sealed {
        require(key.size == KEY_LEN && nonce.size == NONCE_LEN)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad)
        return Sealed(nonce, cipher.doFinal(plaintext))
    }

    /** @throws VaultOpenException 키 불일치, 변조 등 모든 실패 */
    fun decrypt(key: ByteArray, nonce: ByteArray, ciphertext: ByteArray, aad: ByteArray): ByteArray {
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            cipher.updateAAD(aad)
            return cipher.doFinal(ciphertext)
        } catch (e: Exception) {
            // 보안: 실패 원인(비밀번호 틀림/변조/손상)을 구분해 알리지 않는다.
            throw VaultOpenException()
        }
    }
}

/** 열기 실패. 메시지는 항상 동일하다. */
class VaultOpenException : Exception("열 수 없습니다")
