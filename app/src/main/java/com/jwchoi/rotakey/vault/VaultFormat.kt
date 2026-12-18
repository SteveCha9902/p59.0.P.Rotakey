package com.jwchoi.rotakey.vault

import com.jwchoi.rotakey.crypto.AesGcm
import com.jwchoi.rotakey.crypto.KdfParams
import com.jwchoi.rotakey.crypto.VaultOpenException
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer

/**
 * 금고 파일 형식 (버전 1)
 *
 *  [매직 "MYVT" 4B][버전 1B]
 *  [Argon2 메모리KiB 4B][반복 4B][병렬 4B]
 *  [salt 길이 1B][salt]
 *  [열쇠A 길이 2B][열쇠A = nonce 12B + 암호화된 DEK 32B + 태그 16B]
 *  ── 여기까지가 "보호 헤더"(AAD에 포함)
 *  [열쇠B 길이 2B][열쇠B = Keystore IV + 암호화된 DEK + 태그]   ← 없으면 길이 0
 *  [데이터 nonce 12B][암호문+태그]
 *
 * AAD = 보호 헤더 + 데이터 nonce.
 * 결정 D2: 열쇠B 구역만 AAD에서 제외한다. 그래야 생체인증 없이도(백그라운드 자동 백업 등)
 * 열쇠B만 떼어 낸 백업 파일을 만들 수 있다. 열쇠B는 그 자체가 GCM으로 감싼 값이라 변조되면 풀리지 않는다.
 */
class VaultFile(
    val version: Int,
    val kdfParams: KdfParams,
    val salt: ByteArray,
    val keyA: ByteArray,
    val keyB: ByteArray?,
    val dataNonce: ByteArray,
    val ciphertext: ByteArray,
) {
    /** 열쇠A를 감쌀 때 쓰는 AAD: 매직~salt. (Argon2 파라미터/salt 변조 감지) */
    fun keyAAad(): ByteArray = prefixBeforeKeyA()

    /** 데이터 암호문의 AAD: 보호 헤더 전체 + 데이터 nonce */
    fun dataAad(): ByteArray = protectedHeader() + dataNonce

    fun protectedHeader(): ByteArray {
        val out = ByteArrayOutputStream()
        val d = DataOutputStream(out)
        d.write(prefixBeforeKeyA())
        d.writeShort(keyA.size)
        d.write(keyA)
        return out.toByteArray()
    }

    private fun prefixBeforeKeyA(): ByteArray {
        val out = ByteArrayOutputStream()
        val d = DataOutputStream(out)
        d.write(MAGIC)
        d.writeByte(version)
        d.writeInt(kdfParams.memoryKiB)
        d.writeInt(kdfParams.iterations)
        d.writeInt(kdfParams.parallelism)
        d.writeByte(salt.size)
        d.write(salt)
        return out.toByteArray()
    }

    fun toBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        val d = DataOutputStream(out)
        d.write(protectedHeader())
        val b = keyB
        d.writeShort(b?.size ?: 0)
        if (b != null) d.write(b)
        d.write(dataNonce)
        d.write(ciphertext)
        return out.toByteArray()
    }

    fun copy(
        kdfParams: KdfParams = this.kdfParams,
        salt: ByteArray = this.salt,
        keyA: ByteArray = this.keyA,
        keyB: ByteArray? = this.keyB,
        dataNonce: ByteArray = this.dataNonce,
        ciphertext: ByteArray = this.ciphertext,
    ) = VaultFile(version, kdfParams, salt, keyA, keyB, dataNonce, ciphertext)

    companion object {
        val MAGIC = byteArrayOf('M'.code.toByte(), 'Y'.code.toByte(), 'V'.code.toByte(), 'T'.code.toByte())
        const val VERSION_1 = 1
        const val CURRENT_VERSION = VERSION_1
        const val SALT_LEN = 16

        /**
         * 파일 바이트 해석. 형식 오류는 모두 [VaultOpenException]으로 통일(원인 비공개).
         * 버전별 분기를 두어 이후 형식이 바뀌어도 구 파일을 읽을 수 있게 한다.
         */
        fun parse(bytes: ByteArray): VaultFile {
            try {
                val buf = ByteBuffer.wrap(bytes)
                val magic = ByteArray(4).also { buf.get(it) }
                if (!magic.contentEquals(MAGIC)) throw VaultOpenException()
                return when (val version = buf.get().toInt() and 0xFF) {
                    VERSION_1 -> parseV1(buf, version)
                    else -> throw VaultOpenException()
                }
            } catch (e: VaultOpenException) {
                throw e
            } catch (e: Exception) {
                throw VaultOpenException()
            }
        }

        private fun parseV1(buf: ByteBuffer, version: Int): VaultFile {
            val params = KdfParams(buf.int, buf.int, buf.int)
            if (!params.isSane()) throw VaultOpenException()
            val saltLen = buf.get().toInt() and 0xFF
            if (saltLen < 16) throw VaultOpenException()
            val salt = ByteArray(saltLen).also { buf.get(it) }
            val keyALen = buf.short.toInt() and 0xFFFF
            if (keyALen != AesGcm.NONCE_LEN + AesGcm.KEY_LEN + 16) throw VaultOpenException()
            val keyA = ByteArray(keyALen).also { buf.get(it) }
            val keyBLen = buf.short.toInt() and 0xFFFF
            val keyB = if (keyBLen == 0) null else ByteArray(keyBLen).also { buf.get(it) }
            val nonce = ByteArray(AesGcm.NONCE_LEN).also { buf.get(it) }
            if (buf.remaining() < 16) throw VaultOpenException()
            val ct = ByteArray(buf.remaining()).also { buf.get(it) }
            return VaultFile(version, params, salt, keyA, keyB, nonce, ct)
        }
    }
}
