package com.babycare.app.sync

import com.babycare.app.data.RemoteFile
import com.babycare.app.data.RemoteStore
import com.babycare.app.data.SyncCodec
import com.babycare.app.data.SyncErrorKind
import com.babycare.app.data.SyncException
import com.babycare.app.data.SyncFormatException
import com.babycare.app.data.SyncLocalStore
import com.babycare.app.data.SyncMerge
import com.babycare.app.data.SyncRecord

data class SyncRunResult(
    /** 本机被插入/更新的行数（含 tombstone）。 */
    val localChanged: Int,
    /** 本次是否向云端上传了合并后的文件。 */
    val uploaded: Boolean,
    /** 合并后仍然有效的记录数（不含 tombstone）。 */
    val activeRecordCount: Int,
    /** 本次开始/结束时云端是否已有同步文件。 */
    val remoteExisted: Boolean,
    /** 实际进行了几次上传尝试（含冲突重试）。 */
    val uploadAttempts: Int,
    /** 合并后同步文件中的记录总数（含 tombstone）。 */
    val totalRecordCount: Int
)

/**
 * 一次完整的双向同步（纯 JVM 逻辑，便于单元测试）：
 *
 * 1. 拉取云端同步文件（404 视为云端为空，不是错误）；
 * 2. 解析失败 / 版本不兼容 / 未知类型直接中止，**绝不覆盖云端**；
 * 3. 本机（含 tombstone）与云端按 uid 做并集，同 uid 取 `updatedAt` 更新者；
 * 4. 把并集写回本机（只插入/更新，不物理删除），远端没有的本机记录原样保留；
 * 5. 若并集比云端多/新，则上传并集；上传带 ETag 条件，冲突（412）时重新拉取合并再试，
 *    最多 [maxConflictRetries] 次，避免多设备同时写入时互相覆盖。
 *
 * 任何网络/HTTP 异常都会以 [SyncException] 抛出；此时本机数据已安全保存在 SQLite 中，
 * 合并结果（若已拉取成功）也已经写入本机，下次同步会继续上传。
 */
class SyncEngine(
    private val local: SyncLocalStore,
    private val remote: RemoteStore,
    private val maxConflictRetries: Int = 3,
    private val now: () -> Long = { System.currentTimeMillis() }
) {

    fun run(): SyncRunResult {
        var localChangedTotal = 0
        var lastConflict: SyncException? = null
        val maxAttempts = maxConflictRetries + 1
        for (attempt in 1..maxAttempts) {
            val remoteFile = remote.fetch()
            val remoteRecords = if (remoteFile == null) emptyList() else decode(remoteFile)
            val localRecords = local.loadAllForSync()
            val merged = SyncMerge.merge(localRecords, remoteRecords)

            localChangedTotal += local.applyMergedForSync(merged)

            val remoteSorted = remoteRecords.sortedBy { it.uid }
            val needUpload = remoteFile == null || remoteSorted != merged
            if (!needUpload) {
                return SyncRunResult(
                    localChanged = localChangedTotal,
                    uploaded = false,
                    activeRecordCount = merged.count { !it.deleted },
                    remoteExisted = true,
                    uploadAttempts = attempt - 1,
                    totalRecordCount = merged.size
                )
            }

            val payload = SyncCodec.encode(merged, now()).toByteArray(Charsets.UTF_8)
            try {
                remote.upload(payload, remoteFile?.etag, ifMissing = remoteFile == null)
                return SyncRunResult(
                    localChanged = localChangedTotal,
                    uploaded = true,
                    activeRecordCount = merged.count { !it.deleted },
                    remoteExisted = remoteFile != null,
                    uploadAttempts = attempt,
                    totalRecordCount = merged.size
                )
            } catch (e: SyncException) {
                if (e.kind == SyncErrorKind.CONFLICT && e.retryable && attempt <= maxConflictRetries) {
                    // 云端在拉取与上传之间被其他设备改写：回到循环顶部重新拉取、重新合并再上传。
                    lastConflict = e
                } else {
                    throw e
                }
            }
        }
        throw lastConflict ?: SyncException(
            SyncErrorKind.CONFLICT,
            "云端同步文件在多台设备上同时修改，暂时无法完成同步，稍后会自动重试",
            true
        )
    }

    private fun decode(file: RemoteFile): List<SyncRecord> {
        val text = String(file.content, Charsets.UTF_8).removePrefix("\uFEFF")
        return try {
            SyncCodec.decode(text)
        } catch (e: SyncFormatException) {
            throw SyncException(
                SyncErrorKind.FORMAT,
                e.message ?: "云端同步文件格式不受支持，已停止同步以保护数据",
                false,
                e
            )
        }
    }
}
