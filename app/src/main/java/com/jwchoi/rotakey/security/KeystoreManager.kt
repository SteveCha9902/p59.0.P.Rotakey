package com.jwchoi.rotakey.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 열쇠B용 Android Keystore 키 관리.
 * - 키는 하드웨어(StrongBox → 없으면 TEE) 안에 있고 앱도 키 값을 꺼낼 수 없다.
 * - setUserAuthenticationRequired(true): 매번 생체인증(BIOMETRIC_STRONG)을 통과해야 사용 가능.
 * - setInvalidatedByBiometricEnrollment(true): 새 지문이 등록되면 키가 무효화 → 마스터 비밀번호 요구.
 * - 기기 밖으로 나가지 않으므로 새 폰에서는 존재하지 않는다(그때는 열쇠A=마스터 비밀번호로 연다).
 */
object KeystoreManager {
    private const val ALIAS = "rotakey_key_b"
    private const val PROVIDER = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_LEN = 12

    /** 키가 없거나 무효화되어 열쇠B를 쓸 수 없음 */
    class KeyUnavailableException : Exception()

    private fun keyStore(): KeyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }

    fun deleteKey() {
        runCatching { keyStore().deleteEntry(ALIAS) }
    }

    private fun createKey(): SecretKey {
        deleteKey()
        fun spec(strongBox: Boolean): KeyGenParameterSpec {
            val b = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(true)
                .setInvalidatedByBiometricEnrollment(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // 0초 = 매 사용마다 인증(CryptoObject와 함께 사용)
                b.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
            }
            if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) b.setIsStrongBoxBacked(true)
            return b.build()
        }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        return try {
            gen.init(spec(strongBox = true))
            gen.generateKey()
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && e is StrongBoxUnavailableException || e.cause is StrongBoxUnavailableException) {
                gen.init(spec(strongBox = false))
                gen.generateKey()
            } else {
                // 일부 기기는 다른 예외로 StrongBox 미지원을 알린다 → TEE로 한 번 더 시도
                gen.init(spec(strongBox = false))
                gen.generateKey()
            }
        }
    }

    /** 열쇠B 새로 만들기용 암호화 Cipher (생체인증 프롬프트에 넣어 인증받은 뒤 사용) */
    fun newEncryptCipher(): Cipher {
        val key = createKey()
        return Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key) }
    }

    /** 열쇠B로 열기용 복호화 Cipher. 키가 없거나 무효화되면 [KeyUnavailableException]. */
    fun decryptCipher(keyB: ByteArray): Cipher {
        try {
            val key = keyStore().getKey(ALIAS, null) as? SecretKey ?: throw KeyUnavailableException()
            val iv = keyB.copyOfRange(0, IV_LEN)
            return Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            }
        } catch (e: KeyPermanentlyInvalidatedException) {
            deleteKey()
            throw KeyUnavailableException()
        } catch (e: KeyUnavailableException) {
            throw e
        } catch (e: Exception) {
            throw KeyUnavailableException()
        }
    }

    /** 인증된 Cipher로 DEK 감싸기 → [IV 12B][암호문+태그] */
    fun wrap(authenticatedCipher: Cipher, dek: ByteArray): ByteArray =
        authenticatedCipher.iv + authenticatedCipher.doFinal(dek)

    fun unwrap(authenticatedCipher: Cipher, keyB: ByteArray): ByteArray =
        authenticatedCipher.doFinal(keyB.copyOfRange(IV_LEN, keyB.size))
}
