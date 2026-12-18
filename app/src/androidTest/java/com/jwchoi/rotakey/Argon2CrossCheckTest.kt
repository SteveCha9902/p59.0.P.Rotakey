package com.jwchoi.rotakey

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwchoi.rotakey.crypto.Argon2KtKdf
import com.jwchoi.rotakey.crypto.KdfParams
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 기기에서 실행: 앱의 Argon2Kt 결과가 BouncyCastle(PC 테스트에 쓰는 구현)과 같은지 확인(결정 D8).
 * → PC 단위 테스트의 암호화 검증이 실제 앱에도 그대로 성립함을 보장한다.
 */
@RunWith(AndroidJUnit4::class)
class Argon2CrossCheckTest {
    @Test fun argon2kt_matches_bouncycastle() {
        val pw = "correct horse battery".toByteArray()
        val salt = ByteArray(16) { it.toByte() }
        val params = KdfParams.DEFAULT
        val a = Argon2KtKdf().deriveKey(pw, salt, params)

        val p = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withIterations(params.iterations).withMemoryAsKB(params.memoryKiB)
            .withParallelism(params.parallelism).withSalt(salt).build()
        val b = ByteArray(32)
        Argon2BytesGenerator().apply { init(p) }.generateBytes(pw, b)
        assertArrayEquals(b, a)
    }
}
