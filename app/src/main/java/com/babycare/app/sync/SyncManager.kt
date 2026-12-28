package com.babycare.app.sync

import android.content.Context
import com.babycare.app.data.Prefs
import com.babycare.app.data.Repository
import com.babycare.app.data.SyncErrorKind
import com.babycare.app.data.SyncException
import com.babycare.app.data.SyncLocalStore
import com.babycare.app.data.SyncRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface SyncOutcome {
    data class Success(val result: SyncRunResult, val finishedAt: Long) : SyncOutcome
    data class Failure(val error: SyncException, val finishedAt: Long, val localChanged: Int = 0) : SyncOutcome
    data class Skipped(val reason: String) : SyncOutcome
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

    suspend fun syncNow(): SyncOutcome = withContext(Dispatchers.IO) {
        mutex.withLock {
            val settings = prefs.load()
            if (!settings.syncEnabled) {
                return@withLock SyncOutcome.Skipped("同步未开启")
            }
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
                return@withLock SyncOutcome.Failure(
                    SyncException(SyncErrorKind.CONFIG, message, false),
                    at,
                    localChanged = 0
                )
            }

            val counting = CountingLocalStore(repo)
            val engine = SyncEngine(
                local = counting,
                remote = WebDavClient(username = username, password = password)
            )
            try {
                val result = engine.run()
                val finishedAt = System.currentTimeMillis()
                prefs.recordSyncSuccess(finishedAt)
                SyncOutcome.Success(result, finishedAt)
            } catch (e: SyncException) {
                val finishedAt = System.currentTimeMillis()
                prefs.recordSyncFailure(finishedAt, e.userMessage)
                SyncOutcome.Failure(e, finishedAt, counting.changed)
            } catch (e: Exception) {
                val finishedAt = System.currentTimeMillis()
                val message = "同步出现异常：${e.message ?: e.javaClass.simpleName}"
                prefs.recordSyncFailure(finishedAt, message)
                SyncOutcome.Failure(
                    SyncException(SyncErrorKind.SERVER, message, false, e),
                    finishedAt,
                    counting.changed
                )
            }
        }
    }

    private class CountingLocalStore(private val delegate: SyncLocalStore) : SyncLocalStore {
        var changed: Int = 0
            private set

        override fun loadAllForSync(): List<SyncRecord> = delegate.loadAllForSync()

        override fun applyMergedForSync(records: List<SyncRecord>): Int =
            delegate.applyMergedForSync(records).also { changed += it }

        override fun loadVaccinesForSync(): List<com.babycare.app.data.VaccineRecord> =
            delegate.loadVaccinesForSync()

        override fun applyMergedVaccinesForSync(vaccines: List<com.babycare.app.data.VaccineRecord>): Int =
            delegate.applyMergedVaccinesForSync(vaccines).also { changed += it }
    }
}
