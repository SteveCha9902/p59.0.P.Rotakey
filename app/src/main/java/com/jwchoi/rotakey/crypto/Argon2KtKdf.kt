package com.jwchoi.rotakey.crypto

import com.lambdapioneer.argon2kt.Argon2Kt
import com.lambdapioneer.argon2kt.Argon2Mode

/** 앱용 Argon2id 구현: 검증된 libargon2 네이티브 라이브러리(Argon2Kt) 사용. */
class Argon2KtKdf : Kdf {
    private val argon2 by lazy { Argon2Kt() }

    override fun deriveKey(password: ByteArray, salt: ByteArray, params: KdfParams): ByteArray {
        val result = argon2.hash(
            mode = Argon2Mode.ARGON2_ID,
            password = password,
            salt = salt,
            tCostInIterations = params.iterations,
            mCostInKibibyte = params.memoryKiB,
            parallelism = params.parallelism,
            hashLengthInBytes = 32,
        )
        return result.rawHashAsByteArray()
    }
}
