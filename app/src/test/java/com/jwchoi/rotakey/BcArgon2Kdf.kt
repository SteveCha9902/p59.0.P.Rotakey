package com.jwchoi.rotakey

import com.jwchoi.rotakey.crypto.Kdf
import com.jwchoi.rotakey.crypto.KdfParams
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

/** PC(JVM) 테스트용 Argon2id: BouncyCastle 구현. 앱의 Argon2Kt와 같은 알고리즘·버전(0x13). */
class BcArgon2Kdf : Kdf {
    override fun deriveKey(password: ByteArray, salt: ByteArray, params: KdfParams): ByteArray {
        val p = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withIterations(params.iterations)
            .withMemoryAsKB(params.memoryKiB)
            .withParallelism(params.parallelism)
            .withSalt(salt)
            .build()
        val gen = Argon2BytesGenerator()
        gen.init(p)
        val out = ByteArray(32)
        gen.generateBytes(password, out)
        return out
    }
}
