package com.jwchoi.rotakey.vault

import com.jwchoi.rotakey.crypto.VaultOpenException
import com.jwchoi.rotakey.model.VaultData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

enum class LockState { NO_VAULT, LOCKED, UNLOCKED }

/**
 * 열린 금고의 메모리 상태. DEK와 복호화된 데이터는 잠금 해제 중에만 메모리에 있다.
 * 잠그면 DEK를 0으로 지우고 데이터 참조를 버린다.
 */
class VaultSession(
    private val store: VaultStore,
    private val crypto: VaultCrypto,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val saveMutex = Mutex()

    private var dek: ByteArray? = null
    /** 마지막 저장 작업(백업·비밀번호 변경 전에 끝날 때까지 기다린다) */
    private var lastSave: Job? = null
    private var file: VaultFile? = null

    private val _state = MutableStateFlow(if (store.exists()) LockState.LOCKED else LockState.NO_VAULT)
    val state: StateFlow<LockState> = _state.asStateFlow()

    private val _data = MutableStateFlow<VaultData?>(null)
    val data: StateFlow<VaultData?> = _data.asStateFlow()

    /** 잠긴 상태에서 파일 헤더만 읽는다(열쇠B 존재 여부 확인용, 복호화 없음) */
    private fun loadFileHeader(): VaultFile? =
        file ?: runCatching { VaultFile.parse(store.read()) }.getOrNull()?.also { file = it }

    fun keyB(): ByteArray? = loadFileHeader()?.keyB

    suspend fun createNew(password: CharArray, initial: VaultData = VaultData()) = withContext(Dispatchers.Default) {
        val plain = json.encodeToString(VaultData.serializer(), initial).toByteArray(Charsets.UTF_8)
        val (f, k) = crypto.create(password, plain)
        plain.fill(0)
        saveMutex.withLock { store.write(f.toBytes()) }
        file = f
        dek = k
        _data.value = initial
        _state.value = LockState.UNLOCKED
    }

    /** @return 성공 여부. 실패 원인은 구분하지 않는다. */
    suspend fun unlockWithPassword(password: CharArray): Boolean = withContext(Dispatchers.Default) {
        try {
            val f = VaultFile.parse(store.read())
            val k = crypto.unlockWithPassword(f, password)
            openWith(f, k)
            true
        } catch (e: VaultOpenException) {
            false
        } catch (e: Exception) {
            false
        }
    }

    /** 생체인증으로 풀어낸 DEK로 열기 */
    suspend fun unlockWithDek(k: ByteArray): Boolean = withContext(Dispatchers.Default) {
        try {
            val f = VaultFile.parse(store.read())
            openWith(f, k)
            true
        } catch (e: Exception) {
            k.fill(0)
            false
        }
    }

    private fun openWith(f: VaultFile, k: ByteArray) {
        val plain = crypto.decrypt(f, k)
        try {
            val d = json.decodeFromString(VaultData.serializer(), String(plain, Charsets.UTF_8))
            file = f
            dek = k
            _data.value = d
            _state.value = LockState.UNLOCKED
        } finally {
            plain.fill(0)
        }
    }

    /** 잠금 해제 중에만 DEK 사용(열쇠B 생성 등). 복사본을 넘기므로 사용 후 0으로 지울 것. */
    fun copyDek(): ByteArray? = dek?.copyOf()

    /** 열쇠B 교체/제거 후 저장. 열쇠B는 AAD 밖이라 DEK 없이도 가능(무효화된 키 정리용). */
    suspend fun setKeyB(keyB: ByteArray?) = withContext(Dispatchers.IO) {
        saveMutex.withLock {
            val f = loadFileHeader() ?: return@withLock
            val nf = crypto.withKeyB(f, keyB)
            store.write(nf.toBytes())
            file = nf
        }
    }

    /** 데이터 변경 → 메모리 즉시 반영 + 암호화 저장(순서 보장) */
    fun update(transform: (VaultData) -> VaultData) {
        val current = _data.value ?: return
        val next = transform(current)
        _data.value = next
        // 직후 잠금이 걸려도 변경이 유실되지 않도록 DEK 사본을 넘기고, 저장 후 사본을 지운다.
        val k = dek?.copyOf() ?: return
        lastSave = scope.launch { persist(next, k) }
    }

    private suspend fun persist(d: VaultData, k: ByteArray) = saveMutex.withLock {
        val plain = json.encodeToString(VaultData.serializer(), d).toByteArray(Charsets.UTF_8)
        try {
            val f = file ?: return@withLock
            val nf = crypto.seal(f, k, plain)
            store.write(nf.toBytes())
            file = nf
        } finally {
            plain.fill(0)
            k.fill(0)
        }
    }

    /** 진행 중인 저장이 디스크에 기록될 때까지 대기 */
    suspend fun flush() {
        lastSave?.join()
    }

    /** 마스터 비밀번호 재확인(백업 내보내기 등). 성공 여부만 알려 준다. */
    suspend fun verifyMaster(password: CharArray): Boolean = withContext(Dispatchers.Default) {
        try {
            val f = VaultFile.parse(store.read())
            crypto.unlockWithPassword(f, password).fill(0)
            true
        } catch (e: Exception) {
            false
        }
    }

    /** 현재 금고를 백업 형식(열쇠B 제외)으로. 최신 변경까지 저장된 뒤의 내용이다. */
    suspend fun backupBytes(): ByteArray {
        flush()
        return withContext(Dispatchers.IO) {
            saveMutex.withLock { crypto.toBackup(VaultFile.parse(store.read())).toBytes() }
        }
    }

    /**
     * 마스터 비밀번호 변경: 현재 비밀번호 확인 → DEK는 그대로 두고 열쇠A만 새로 만든다.
     * 열쇠B(지문)는 같은 DEK를 감싸고 있으므로 그대로 유효하다.
     */
    suspend fun changeMaster(current: CharArray, newPassword: CharArray): Boolean {
        flush()
        return withContext(Dispatchers.Default) {
            saveMutex.withLock {
                try {
                    val f = VaultFile.parse(store.read())
                    val k = crypto.unlockWithPassword(f, current)
                    try {
                        val nf = crypto.changePassword(f, k, newPassword)
                        store.write(nf.toBytes())
                        file = nf
                    } finally {
                        k.fill(0)
                    }
                    true
                } catch (e: Exception) {
                    false
                }
            }
        }
    }

    data class ImportSummary(val entryCount: Int, val lastModified: Long)

    /**
     * 백업 파일 가져오기(최초 실행 화면). 마스터 비밀번호로 열쇠A를 풀고 데이터 무결성(GCM)까지 검증한 뒤
     * 이 기기의 금고로 저장한다. 실패 원인은 구분하지 않는다(null).
     */
    suspend fun importBackup(bytes: ByteArray, password: CharArray): ImportSummary? = withContext(Dispatchers.Default) {
        try {
            val f = crypto.toBackup(VaultFile.parse(bytes)) // 혹시 열쇠B가 있어도 다른 기기 것이므로 제거
            val k = crypto.unlockWithPassword(f, password)
            val plain = crypto.decrypt(f, k)
            val d = try {
                json.decodeFromString(VaultData.serializer(), String(plain, Charsets.UTF_8))
            } finally {
                plain.fill(0)
            }
            saveMutex.withLock { store.write(f.toBytes()) }
            file = f
            dek = k
            _data.value = d
            _state.value = LockState.UNLOCKED
            ImportSummary(d.entries.size, d.entries.maxOfOrNull { it.updatedAt } ?: 0L)
        } catch (e: Exception) {
            null
        }
    }

    /** 잠금: DEK 0으로 지우고 메모리 데이터 제거 */
    fun lock() {
        if (_state.value != LockState.UNLOCKED) return
        dek?.fill(0)
        dek = null
        _data.value = null
        _state.value = LockState.LOCKED
    }
}
