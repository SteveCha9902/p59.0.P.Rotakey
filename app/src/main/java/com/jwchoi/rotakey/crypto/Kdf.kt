package com.jwchoi.rotakey.crypto

import java.nio.ByteBuffer
import java.nio.CharBuffer

/** Argon2id 파라미터. 파일 헤더에 기록되어, 나중에 값을 올려도 예전 파일을 읽을 수 있다. */
data class KdfParams(
    val memoryKiB: Int,
    val iterations: Int,
    val parallelism: Int,
) {
    companion object {
        /** 명세 값: 메모리 64MB, 반복 3, 병렬 4 */
        val DEFAULT = KdfParams(memoryKiB = 64 * 1024, iterations = 3, parallelism = 4)

        // 조작된 파일이 과도한 메모리를 요구해 앱을 멈추게 하는 것을 막기 위한 상한/하한.
        const val MAX_MEMORY_KIB = 1024 * 1024
        const val MIN_MEMORY_KIB = 8 * 1024
    }

    fun isSane(): Boolean =
        memoryKiB in MIN_MEMORY_KIB..MAX_MEMORY_KIB && iterations in 1..20 && parallelism in 1..16
}

/**
 * 키 유도 함수. 앱에서는 Argon2Kt(네이티브), PC 단위 테스트에서는 BouncyCastle 구현을 쓴다.
 * 알고리즘을 직접 구현하지 않고 검증된 라이브러리만 감싼다.
 */
interface Kdf {
    /** 32바이트 KEK를 돌려준다. 호출자는 사용 후 결과 배열을 0으로 지워야 한다. */
    fun deriveKey(password: ByteArray, salt: ByteArray, params: KdfParams): ByteArray
}

object PasswordBytes {
    /**
     * CharArray → UTF-8 바이트. String을 거치지 않아 평문이 불변 문자열로 메모리에 남지 않게 한다.
     * 중간 버퍼는 0으로 지운다.
     */
    fun encode(password: CharArray): ByteArray {
        val buf: ByteBuffer = Charsets.UTF_8.newEncoder().encode(CharBuffer.wrap(password))
        val out = ByteArray(buf.remaining())
        buf.get(out)
        if (buf.hasArray()) buf.array().fill(0)
        return out
    }
}
