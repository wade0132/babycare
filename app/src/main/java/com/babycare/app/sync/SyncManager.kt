package com.babycare.app.sync

import android.content.Context
import com.babycare.app.data.Prefs
import com.babycare.app.data.Repository
import com.babycare.app.data.SyncErrorKind
import com.babycare.app.data.SyncException
import com.babycare.app.data.BirthDateValue
import com.babycare.app.data.SyncLocalStore
import com.babycare.app.data.SyncRecord
import com.babycare.app.data.VaccineRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface SyncOutcome {
    data class Success(val result: SyncRunResult, val finishedAt: Long) : SyncOutcome
    data class Failure(val error: SyncException, val finishedAt: Long, val localChanged: Int = 0) : SyncOutcome
    data class Skipped(val reason: String) : SyncOutcome
}

/** 手动「清除云端记录」的结果。 */
sealed interface CloudWipeOutcome {
    /** [remoteExisted] 为 false 表示云端本来就没有同步文件（无需删除）。 */
    data class Cleared(val remoteExisted: Boolean, val finishedAt: Long) : CloudWipeOutcome
    data class Failure(val error: SyncException, val finishedAt: Long) : CloudWipeOutcome
}

/**
 * Android 侧的同步协调器：读取配置与加密的应用密码、构造 [WebDavClient] 并执行 [SyncEngine]，
 * 把成功/失败结果写入 [Prefs]。所有网络与数据库操作均在 IO 线程执行，并用 [Mutex] 串行化。
 *
 * 设计原则：同步失败绝不删除或回滚本机记录，也不会把配置错误/离线误报为「同步成功」。
 */
class SyncManager(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = Prefs(appContext)
    private val repo = Repository(appContext)
    private val mutex = Mutex()

    /** 自动同步（要求「多端同步」开关已开启）：拉取 → 合并 → 写本机 → 必要时上传。 */
    suspend fun syncNow(): SyncOutcome = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!prefs.load().syncEnabled) return@withLock SyncOutcome.Skipped("同步未开启")
            runEngineLocked()
        }
    }

    /**
     * 手动「上传本地记录到云端并合并」：与 [syncNow] 使用同一套「拉取 → 并集合并 → 写本机 → 上传」流程，
     * 但**不要求**「多端同步」开关处于开启状态（例如清除本地/云端后开关会被暂停）。
     */
    suspend fun pushNow(): SyncOutcome = withContext(Dispatchers.IO) {
        mutex.withLock { runEngineLocked() }
    }

    /** 手动「从云端下载记录并合并到本地」：只拉取、合并、写本机，绝不上传也不删除本机记录。 */
    suspend fun pullNow(): SyncOutcome = withContext(Dispatchers.IO) {
        mutex.withLock {
            val (creds, failure) = loadCredentials()
            if (creds == null) return@withLock failure!!
            val (username, password) = creds
            val counting = CountingLocalStore(repo)
            val engine = SyncEngine(
                local = counting,
                remote = WebDavClient(username = username, password = password)
            )
            try {
                val result = engine.pullOnly()
                val finishedAt = System.currentTimeMillis()
                prefs.recordSyncSuccess(finishedAt)
                SyncOutcome.Success(result, finishedAt)
            } catch (e: SyncException) {
                recordFailure(e, counting.changed)
            } catch (e: Exception) {
                recordUnexpectedFailure(e, counting.changed)
            }
        }
    }

    /**
     * 手动「清除云端记录」：删除坚果云上的 `babycare/babycare-sync.json`。
     * 只影响云端，不改动本机记录；需要账号与应用密码可用。
     */
    suspend fun clearCloud(): CloudWipeOutcome = withContext(Dispatchers.IO) {
        mutex.withLock {
            val (creds, failure) = loadCredentials()
            if (creds == null) return@withLock CloudWipeOutcome.Failure(failure!!.error, failure.finishedAt)
            val (username, password) = creds
            try {
                val existed = WebDavClient(username = username, password = password).deleteFile()
                val finishedAt = System.currentTimeMillis()
                prefs.recordSyncSuccess(finishedAt)
                CloudWipeOutcome.Cleared(existed, finishedAt)
            } catch (e: SyncException) {
                val finishedAt = System.currentTimeMillis()
                prefs.recordSyncFailure(finishedAt, e.userMessage)
                CloudWipeOutcome.Failure(e, finishedAt)
            } catch (e: Exception) {
                val finishedAt = System.currentTimeMillis()
                val message = "清除云端记录时出现异常：${e.message ?: e.javaClass.simpleName}"
                prefs.recordSyncFailure(finishedAt, message)
                CloudWipeOutcome.Failure(
                    SyncException(SyncErrorKind.SERVER, message, false, e),
                    finishedAt
                )
            }
        }
    }

    /**
     * 手动「清除本地所有记录」：与自动/手动同步共用 [Mutex]，等正在进行的同步结束后再物理清空
     * 日常记录与疫苗记录两张表（不写 tombstone、不触碰云端）。返回删除的总行数。
     */
    suspend fun clearLocalAll(): Int = withContext(Dispatchers.IO) {
        mutex.withLock { repo.clearLocalAll() }
    }

    // ---------------------------------------------------------------- 内部实现

    /** 读取已保存的账号与应用密码；缺失时记录失败并返回可直接返回给调用方的 [SyncOutcome.Failure]。 */
    private fun loadCredentials(): Pair<Pair<String, String>?, SyncOutcome.Failure?> {
        val settings = prefs.load()
        val username = settings.syncUsername.trim()
        val password = prefs.loadSyncPassword()
        if (username.isEmpty() || password.isNullOrEmpty()) {
            val at = System.currentTimeMillis()
            val message = if (username.isEmpty()) {
                "请填写坚果云账号（常用邮箱）"
            } else {
                "已保存的应用密码无法读取，请重新填写应用密码"
            }
            prefs.recordSyncFailure(at, message)
            return null to SyncOutcome.Failure(
                SyncException(SyncErrorKind.CONFIG, message, false),
                at,
                localChanged = 0
            )
        }
        return (username to password) to null
    }

    private fun runEngineLocked(): SyncOutcome {
        val (creds, failure) = loadCredentials()
        if (creds == null) return failure!!
        val (username, password) = creds
        val counting = CountingLocalStore(repo)
        val engine = SyncEngine(
            local = counting,
            remote = WebDavClient(username = username, password = password)
        )
        return try {
            val result = engine.run()
            val finishedAt = System.currentTimeMillis()
            prefs.recordSyncSuccess(finishedAt)
            SyncOutcome.Success(result, finishedAt)
        } catch (e: SyncException) {
            recordFailure(e, counting.changed)
        } catch (e: Exception) {
            recordUnexpectedFailure(e, counting.changed)
        }
    }

    private fun recordFailure(e: SyncException, localChanged: Int): SyncOutcome.Failure {
        val finishedAt = System.currentTimeMillis()
        prefs.recordSyncFailure(finishedAt, e.userMessage)
        return SyncOutcome.Failure(e, finishedAt, localChanged)
    }

    private fun recordUnexpectedFailure(e: Exception, localChanged: Int): SyncOutcome.Failure {
        val finishedAt = System.currentTimeMillis()
        val message = "同步出现异常：${e.message ?: e.javaClass.simpleName}"
        prefs.recordSyncFailure(finishedAt, message)
        return SyncOutcome.Failure(
            SyncException(SyncErrorKind.SERVER, message, false, e),
            finishedAt,
            localChanged
        )
    }

    private class CountingLocalStore(private val delegate: SyncLocalStore) : SyncLocalStore {
        var changed: Int = 0
            private set

        override fun loadAllForSync(): List<SyncRecord> = delegate.loadAllForSync()

        override fun applyMergedForSync(records: List<SyncRecord>): Int =
            delegate.applyMergedForSync(records).also { changed += it }

        override fun loadVaccinesForSync(): List<VaccineRecord> =
            delegate.loadVaccinesForSync()

        override fun applyMergedVaccinesForSync(vaccines: List<VaccineRecord>): Int =
            delegate.applyMergedVaccinesForSync(vaccines).also { changed += it }

        override fun loadBirthDateForSync(): BirthDateValue = delegate.loadBirthDateForSync()

        override fun applyMergedBirthDateForSync(value: BirthDateValue): Int =
            delegate.applyMergedBirthDateForSync(value).also { changed += it }
    }
}
