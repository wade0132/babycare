package com.babycare.app.sync

import com.babycare.app.data.RemoteFile
import com.babycare.app.data.RemoteStore
import com.babycare.app.data.BirthDateRules
import com.babycare.app.data.BirthDateValue
import com.babycare.app.data.SyncCodec
import com.babycare.app.data.SyncErrorKind
import com.babycare.app.data.SyncException
import com.babycare.app.data.SyncFormatException
import com.babycare.app.data.SyncLocalStore
import com.babycare.app.data.SyncMerge
import com.babycare.app.data.SYNC_SCHEMA_VERSION
import com.babycare.app.data.SyncRecord
import com.babycare.app.data.SyncSnapshot
import com.babycare.app.data.VaccineMerge
import com.babycare.app.data.VaccineRecord

data class SyncRunResult(
    /** 本机被插入/更新的行数（含 tombstone，日常记录 + 疫苗记录）。 */
    val localChanged: Int,
    /** 本次是否向云端上传了合并后的文件。 */
    val uploaded: Boolean,
    /** 合并后仍然有效的日常记录数（不含 tombstone）。 */
    val activeRecordCount: Int,
    /** 本次开始/结束时云端是否已有同步文件。 */
    val remoteExisted: Boolean,
    /** 实际进行了几次上传尝试（含冲突重试）。 */
    val uploadAttempts: Int,
    /** 合并后同步文件中的日常记录总数（含 tombstone）。 */
    val totalRecordCount: Int,
    /** 合并后仍然有效的疫苗记录数（不含 tombstone）。 */
    val activeVaccineCount: Int = 0,
    /** 合并后同步文件中的疫苗记录总数（含 tombstone）。 */
    val totalVaccineCount: Int = 0,
    /** 本次是否把云端更新的出生日期写回了本机设置。 */
    val birthDateChanged: Boolean = false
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
            val remoteSnapshot = if (remoteFile == null) SyncSnapshot() else decode(remoteFile)
            val localRecords = local.loadAllForSync()
            val localVaccines = local.loadVaccinesForSync()
            val merged = SyncMerge.merge(localRecords, remoteSnapshot.records)
            val mergedVaccines = VaccineMerge.merge(localVaccines, remoteSnapshot.vaccines)
            val mergedBirth = BirthDateRules.winner(
                local.loadBirthDateForSync(),
                BirthDateValue(remoteSnapshot.birthDate, remoteSnapshot.birthDateUpdatedAt)
            )

            localChangedTotal += local.applyMergedForSync(merged)
            localChangedTotal += local.applyMergedVaccinesForSync(mergedVaccines)
            val birthDateChanged = local.applyMergedBirthDateForSync(mergedBirth) > 0

            val remoteSorted = remoteSnapshot.records.sortedBy { it.uid }
            val remoteVaccinesSorted = remoteSnapshot.vaccines.sortedBy { it.uid }
            val remoteBirth = BirthDateValue(remoteSnapshot.birthDate, remoteSnapshot.birthDateUpdatedAt)
            val needUpload = remoteFile == null ||
                remoteSnapshot.schemaVersion < SYNC_SCHEMA_VERSION ||
                remoteSorted != merged ||
                remoteVaccinesSorted != mergedVaccines ||
                remoteBirth != mergedBirth
            if (!needUpload) {
                return SyncRunResult(
                    localChanged = localChangedTotal,
                    uploaded = false,
                    activeRecordCount = merged.count { !it.deleted },
                    remoteExisted = true,
                    uploadAttempts = attempt - 1,
                    totalRecordCount = merged.size,
                    activeVaccineCount = mergedVaccines.count { !it.deleted },
                    totalVaccineCount = mergedVaccines.size,
                    birthDateChanged = birthDateChanged
                )
            }

            val payload = SyncCodec.encodeSnapshot(
                SyncSnapshot(
                    records = merged,
                    vaccines = mergedVaccines,
                    birthDate = mergedBirth.date,
                    birthDateUpdatedAt = mergedBirth.updatedAt
                ),
                now()
            ).toByteArray(Charsets.UTF_8)
            try {
                remote.upload(payload, remoteFile?.etag, ifMissing = remoteFile == null)
                return SyncRunResult(
                    localChanged = localChangedTotal,
                    uploaded = true,
                    activeRecordCount = merged.count { !it.deleted },
                    remoteExisted = remoteFile != null,
                    uploadAttempts = attempt,
                    totalRecordCount = merged.size,
                    activeVaccineCount = mergedVaccines.count { !it.deleted },
                    totalVaccineCount = mergedVaccines.size,
                    birthDateChanged = birthDateChanged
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

    /**
     * 仅「从云端下载并合并到本机」：拉取云端文件 → 与本机并集合并（最新者胜出、tombstone 保护）→ 写回本机，
     * **不上传**、不删除本机任何记录。云端文件不存在时不做任何改动。
     * 解析失败 / 版本不兼容同样抛异常中止，绝不污染本机。
     */
    fun pullOnly(): SyncRunResult {
        val remoteFile = remote.fetch()
        val remoteSnapshot = if (remoteFile == null) SyncSnapshot() else decode(remoteFile)
        val localRecords = local.loadAllForSync()
        val localVaccines = local.loadVaccinesForSync()
        val merged = SyncMerge.merge(localRecords, remoteSnapshot.records)
        val mergedVaccines = VaccineMerge.merge(localVaccines, remoteSnapshot.vaccines)
        val mergedBirth = BirthDateRules.winner(
            local.loadBirthDateForSync(),
            BirthDateValue(remoteSnapshot.birthDate, remoteSnapshot.birthDateUpdatedAt)
        )
        val birthDateChanged = if (remoteFile == null) {
            false
        } else {
            local.applyMergedBirthDateForSync(mergedBirth) > 0
        }
        val localChanged = if (remoteFile == null) {
            0
        } else {
            local.applyMergedForSync(merged) + local.applyMergedVaccinesForSync(mergedVaccines)
        }
        return SyncRunResult(
            localChanged = localChanged,
            uploaded = false,
            activeRecordCount = merged.count { !it.deleted },
            remoteExisted = remoteFile != null,
            uploadAttempts = 0,
            totalRecordCount = merged.size,
            activeVaccineCount = mergedVaccines.count { !it.deleted },
            totalVaccineCount = mergedVaccines.size,
            birthDateChanged = birthDateChanged
        )
    }

    private fun decode(file: RemoteFile): SyncSnapshot {
        val text = String(file.content, Charsets.UTF_8).removePrefix("\uFEFF")
        return try {
            SyncCodec.decodeSnapshot(text)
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
