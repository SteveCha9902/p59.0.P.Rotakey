package com.jwchoi.rotakey.vault

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 금고 파일 1개를 원자적으로 저장한다.
 * 임시파일에 전부 쓰고 디스크에 확실히 기록(fsync)한 뒤 이름 바꾸기로 교체 →
 * 저장 도중 전원이 꺼져도 기존 파일은 온전하거나 새 파일로 완전히 바뀐 상태 둘 중 하나다.
 * (임시파일에도 암호문만 쓰므로 평문이 디스크에 남지 않는다.)
 */
class VaultStore(private val file: File) {

    /** 테스트 전용: 커밋(이름 바꾸기) 직전에 강제로 실패시켜 "저장 중 중단"을 흉내 낸다. */
    internal var beforeCommitHook: (() -> Unit)? = null

    fun exists(): Boolean = file.exists()

    fun read(): ByteArray = file.readBytes()

    fun write(bytes: ByteArray) {
        val dir = file.absoluteFile.parentFile ?: throw IllegalStateException("no parent")
        dir.mkdirs()
        val tmp = File(dir, file.name + ".tmp")
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
        beforeCommitHook?.invoke()
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    fun delete() {
        file.delete()
        File(file.absoluteFile.parentFile, file.name + ".tmp").delete()
    }
}
