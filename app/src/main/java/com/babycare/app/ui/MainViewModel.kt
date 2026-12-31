package com.babycare.app.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.babycare.app.data.AppSettings
import com.babycare.app.data.BirthDateRules
import com.babycare.app.data.BirthDateValue
import com.babycare.app.data.CloudClearPasswordPolicy
import com.babycare.app.data.Prefs
import com.babycare.app.data.Record
import com.babycare.app.data.Repository
import com.babycare.app.data.SyncErrorKind
import com.babycare.app.data.SyncException
import com.babycare.app.data.VaccineLogic
import com.babycare.app.data.VaccineProgram
import com.babycare.app.data.VaccineRecord
import com.babycare.app.data.VaccineStatus
import com.babycare.app.reminder.ReminderScheduler
import com.babycare.app.reminder.VaccineScheduler
import com.babycare.app.sync.CloudWipeOutcome
import com.babycare.app.sync.SyncManager
import com.babycare.app.sync.SyncOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID

/** 设置页展示的同步状态（运行态 + 上次结果）。 */
data class SyncUiState(
    val syncing: Boolean = false,
    val lastSuccessAt: Long = 0L,
    val lastAttemptAt: Long = 0L,
    val lastError: String = "",
    val lastErrorAt: Long = 0L,
    val lastLocalChanged: Int = 0,
    val lastUploaded: Boolean = false,
    /** 配置校验失败（未填写账号/应用密码或密码无法安全保存）时的提示。 */
    val configError: String = "",
    /** 手动操作（清除本地/云端、下载、上传等）的结果提示，显示在同步卡片里。 */
    val actionMessage: String = "",
    val actionIsError: Boolean = false
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Repository(app)
    private val prefs = Prefs(app)
    private val syncManager = SyncManager(app)

    var records by mutableStateOf<List<Record>>(emptyList())
        private set
    var vaccines by mutableStateOf<List<VaccineRecord>>(emptyList())
        private set
    var settings by mutableStateOf(prefs.load())
        private set
    var selectedDate by mutableStateOf(LocalDate.now())
        private set
    var now by mutableStateOf(System.currentTimeMillis())
        private set
    var syncState by mutableStateOf(SyncUiState())
        private set

    private var syncJob: Job? = null
    private var pendingSyncJob: Job? = null
    private var rerunRequested = false
    private var lastSyncRequestAt = 0L

    init {
        refresh()
    }

    fun refresh() {
        records = repo.getAll()
        vaccines = repo.getAllVaccines()
        settings = prefs.load()
        now = System.currentTimeMillis()
        val meta = prefs.loadSyncMeta()
        syncState = syncState.copy(
            lastSuccessAt = meta.lastSuccessAt,
            lastAttemptAt = meta.lastAttemptAt,
            lastError = meta.lastError,
            lastErrorAt = meta.lastErrorAt
        )
        val today = LocalDate.now()
        if (selectedDate.isAfter(today)) selectedDate = today
    }

    fun tick() {
        now = System.currentTimeMillis()
    }

    fun selectDate(date: LocalDate) {
        val today = LocalDate.now()
        selectedDate = if (date.isAfter(today)) today else date
        tick()
    }

    fun moveDate(days: Long) = selectDate(selectedDate.plusDays(days))

    fun saveRecord(record: Record) {
        if (record.id == 0L) {
            repo.insert(record)
        } else {
            repo.update(record)
        }
        ReminderScheduler.refreshFromData(getApplication())
        refresh()
        requestSync()
    }

    fun deleteRecord(id: Long) {
        repo.delete(id)
        ReminderScheduler.refreshFromData(getApplication())
        refresh()
        requestSync()
    }

    fun clearAllRecords() {
        repo.deleteAll()
        ReminderScheduler.refreshFromData(getApplication())
        refresh()
        requestSync()
    }

    // ---------------------------------------------------------------- 疫苗接种记录

    /**
     * 保存一条疫苗记录（新增 / 编辑）。规划内同一剂次只保留一条有效记录：
     * 若本机已有该剂次的预约或接种记录，新增时会更新它而不是再插一条重复记录。
     * 删除一律走软删除（[deleteVaccine]），不会物理丢数据，并随同步传播。
     */
    fun saveVaccine(record: VaccineRecord) {
        if (record.id == 0L) {
            val existing = if (VaccineProgram.isProgramDoseKey(record.doseKey)) {
                VaccineLogic.preferredRecord(vaccines, record.doseKey)
                    ?: vaccines.firstOrNull { !it.deleted && it.doseKey == record.doseKey }
            } else {
                null
            }
            if (existing != null) {
                repo.updateVaccine(record.copy(id = existing.id, uid = existing.uid))
            } else {
                val uid = record.uid.ifBlank { UUID.randomUUID().toString() }
                val doseKey = record.doseKey.ifBlank {
                    if (record.custom) "custom:$uid" else record.doseKey
                }
                repo.insertVaccine(record.copy(uid = uid, doseKey = doseKey))
            }
        } else {
            repo.updateVaccine(record)
        }
        VaccineScheduler.refreshFromData(
            getApplication(),
            clearNotification = record.status == VaccineStatus.DONE
        )
        refresh()
        requestSync()
    }

    fun deleteVaccine(id: Long) {
        repo.deleteVaccine(id)
        VaccineScheduler.refreshFromData(getApplication())
        refresh()
        requestSync()
    }

    /**
     * 保存设置。只有提醒开关或间隔发生变化时才重新计算下一次喂奶提醒；
     * 改昵称等操作不会打乱已经稍后提醒的时间。出生日期或疫苗提醒设置变化时重算疫苗提醒。
     */
    fun updateSettings(newSettings: AppSettings) {
        val old = settings
        val reminderChanged = newSettings.reminderEnabled != old.reminderEnabled ||
            newSettings.intervalMinutes != old.intervalMinutes
        val vaccineChanged = newSettings.birthDate != old.birthDate ||
            newSettings.vaccineReminderEnabled != old.vaccineReminderEnabled ||
            newSettings.vaccineReminderDays != old.vaccineReminderDays
        prefs.save(newSettings)
        settings = newSettings
        if (reminderChanged) {
            ReminderScheduler.refreshFromData(getApplication())
            settings = prefs.load()
        }
        if (vaccineChanged) {
            VaccineScheduler.refreshFromData(getApplication())
        }
    }

    fun setVaccineReminderEnabled(enabled: Boolean) =
        updateSettings(settings.copy(vaccineReminderEnabled = enabled))

    fun setVaccineReminderDays(days: Int) {
        val clamped = days.coerceIn(
            AppSettings.MIN_VACCINE_REMINDER_DAYS,
            AppSettings.MAX_VACCINE_REMINDER_DAYS
        )
        updateSettings(settings.copy(vaccineReminderDays = clamped))
    }

    fun setReminderEnabled(enabled: Boolean) =
        updateSettings(settings.copy(reminderEnabled = enabled))

    fun setIntervalMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(AppSettings.MIN_INTERVAL, AppSettings.MAX_INTERVAL)
        updateSettings(settings.copy(intervalMinutes = clamped))
    }

    fun setBabyName(name: String) =
        updateSettings(settings.copy(babyName = name.take(12)))

    /**
     * 设置宝宝出生日期（同步到云端供云提醒推算未登记疫苗）。
     * 只有值确实变化时才刷新修改时间，空字符串表示清除；同步写回本机时走
     * [Prefs.saveBirthDate]，保留云端记录的修改时间，不会再次触发上传。
     */
    fun setBirthDate(date: String) {
        val normalized = BirthDateRules.normalize(date).orEmpty()
        val old = BirthDateRules.normalize(settings.birthDate).orEmpty()
        if (normalized == old) return
        val updated = settings.copy(
            birthDate = normalized,
            birthDateUpdatedAt = if (normalized.isEmpty()) 0L else System.currentTimeMillis()
        )
        updateSettings(updated)
        requestSync()
    }

    fun setCaregiver(name: String) =
        updateSettings(settings.copy(caregiver = name.take(10)))

    fun toggleAdDone() {
        val today = LocalDate.now().toString()
        val newDate = if (settings.adDoneDate == today) "" else today
        updateSettings(settings.copy(adDoneDate = newDate))
    }

    fun snoozeReminder() {
        ReminderScheduler.snooze(getApplication())
        refresh()
    }

    fun sendTestNotification() {
        ReminderScheduler.sendTestNotification(getApplication())
    }

    fun markAskedNotification() {
        prefs.setAskedNotification()
    }

    // ---------------------------------------------------------------- 坚果云同步

    /**
     * 保存同步配置。只有账号和应用密码都可用时才允许开启；[andSync] 为 true 时
     * 表示用户点击了「立即同步」：先保存并启用，再马上执行一次同步。
     */
    fun updateSyncConfig(username: String, newPassword: String?, enabled: Boolean, andSync: Boolean = false) {
        val trimmed = username.trim()
        var configError = ""
        if (!newPassword.isNullOrBlank()) {
            if (!prefs.saveSyncPassword(newPassword)) {
                configError = "无法使用系统安全存储保存应用密码，请重试"
            }
        }
        val current = prefs.load()
        val wantEnabled = enabled || andSync
        if (configError.isEmpty() && wantEnabled) {
            when {
                trimmed.isEmpty() -> configError = "请填写坚果云账号（常用邮箱）"
                !current.syncHasPassword ->
                    configError = "请填写坚果云应用密码（在坚果云「安全选项」中生成，不是登录密码）"
            }
        }
        val effectiveEnabled = if (configError.isEmpty()) wantEnabled else false
        prefs.saveSyncConfig(username = trimmed, enabled = effectiveEnabled)
        settings = prefs.load()
        syncState = syncState.copy(
            configError = configError,
            lastLocalChanged = 0,
            lastUploaded = false,
            actionMessage = "",
            actionIsError = false
        )
        if (effectiveEnabled) {
            if (andSync) {
                pendingSyncJob?.cancel()
                launchSyncJob()
            } else {
                requestSync(delayMs = 300L)
            }
        } else if (!wantEnabled) {
            pendingSyncJob?.cancel()
        }
    }

    /**
     * 在应用回到前台 / 周期轮询时调用：开启同步且当前没有任务时才触发，
     * [throttleMs] 用来避免 ON_RESUME 与首次启动重复请求。
     */
    fun syncIfEnabled(throttleMs: Long = 8_000L) {
        if (!settings.syncEnabled) return
        if (syncState.syncing || syncJob?.isActive == true) return
        val nowMs = System.currentTimeMillis()
        if (throttleMs > 0L && nowMs - lastSyncRequestAt < throttleMs) return
        lastSyncRequestAt = nowMs
        requestSync(delayMs = 0L)
    }

    /** 请求一次同步（本地记录变更后稍作合并去抖，避免连续编辑产生多次上传）。 */
    fun requestSync(delayMs: Long = 800L) {
        if (!settings.syncEnabled) return
        pendingSyncJob?.cancel()
        pendingSyncJob = viewModelScope.launch {
            if (delayMs > 0L) delay(delayMs)
            launchSyncJob()
        }
    }

    private fun launchSyncJob() {
        if (!settings.syncEnabled) return
        if (syncJob?.isActive == true) {
            // 正在同步时又有新变更：本轮结束后补跑一轮，确保最新修改被上传。
            rerunRequested = true
            return
        }
        rerunRequested = false
        lastSyncRequestAt = System.currentTimeMillis()
        syncJob = viewModelScope.launch {
            runSyncOnce()
            if (rerunRequested && settings.syncEnabled) {
                rerunRequested = false
                launchSyncJob()
            }
        }
    }

    private suspend fun runSyncOnce() {
        if (!settings.syncEnabled) return
        syncState = syncState.copy(
            syncing = true,
            configError = "",
            actionMessage = "",
            actionIsError = false
        )
        val outcome = try {
            syncManager.syncNow()
        } catch (e: CancellationException) {
            syncState = syncState.copy(syncing = false)
            throw e
        } catch (e: Exception) {
            SyncOutcome.Failure(
                SyncException(SyncErrorKind.SERVER, "同步出现异常：${e.message ?: e.javaClass.simpleName}", false, e),
                System.currentTimeMillis(),
                localChanged = 0
            )
        }

        val localChanged = when (outcome) {
            is SyncOutcome.Success -> outcome.result.localChanged
            is SyncOutcome.Failure -> outcome.localChanged
            is SyncOutcome.Skipped -> 0
        }
        val birthDateChanged = outcome is SyncOutcome.Success && outcome.result.birthDateChanged
        val uploaded = (outcome as? SyncOutcome.Success)?.result?.uploaded ?: false
        val meta = prefs.loadSyncMeta()
        settings = prefs.load()
        records = repo.getAll()
        vaccines = repo.getAllVaccines()
        if (localChanged > 0 || birthDateChanged) {
            // 拉取到了其他设备的新记录/出生日期：按最新数据重新安排喂奶提醒与疫苗提醒。
            ReminderScheduler.refreshFromData(getApplication())
            VaccineScheduler.refreshFromData(getApplication())
            settings = prefs.load()
            now = System.currentTimeMillis()
            val today = LocalDate.now()
            if (selectedDate.isAfter(today)) selectedDate = today
        }
        val outcomeError = (outcome as? SyncOutcome.Failure)?.error?.userMessage ?: ""
        syncState = syncState.copy(
            syncing = false,
            lastSuccessAt = meta.lastSuccessAt,
            lastAttemptAt = meta.lastAttemptAt,
            lastError = meta.lastError.ifBlank { outcomeError },
            lastErrorAt = meta.lastErrorAt.takeIf { it > 0L } ?: if (outcomeError.isNotBlank()) System.currentTimeMillis() else 0L,
            lastLocalChanged = localChanged,
            lastUploaded = uploaded
        )
    }

    // ---------------------------------------------------------------- 同步手动操作

    /**
     * 保存手动同步操作（下载 / 上传 / 清除云端）输入的账号与应用密码，但不改变「多端同步」开关状态。
     * 返回错误文案；空字符串表示配置可用。
     */
    private fun saveManualSyncCredentials(username: String, newPassword: String?): String {
        val trimmed = username.trim()
        var error = ""
        if (!newPassword.isNullOrBlank() && !prefs.saveSyncPassword(newPassword)) {
            error = "无法使用系统安全存储保存应用密码，请重试"
        }
        val current = prefs.load()
        prefs.saveSyncConfig(username = trimmed, enabled = current.syncEnabled)
        val updated = prefs.load()
        if (error.isEmpty() && trimmed.isEmpty()) error = "请填写坚果云账号（常用邮箱）"
        if (error.isEmpty() && !updated.syncHasPassword) {
            error = "请填写坚果云应用密码（在坚果云「安全选项」中生成，不是登录密码）"
        }
        settings = updated
        return error
    }

    /**
     * 仅清除本机全部记录（日常记录 + 疫苗记录），不影响云端；需先通过清除确认密码。
     * 同时暂停「多端同步」开关（账号与应用密码保留），避免云端记录在下次自动同步时立刻又被拉回本机。
     * 清空在 IO 线程且与同步互斥执行，避免和正在运行的同步互相覆盖。
     */
    fun clearLocalAllRecords(clearPassword: String) {
        if (!verifyCloudClearPassword(clearPassword)) {
            syncState = syncState.copy(actionMessage = "清除密码不正确，未清除本机记录", actionIsError = true)
            return
        }
        pendingSyncJob?.cancel()
        rerunRequested = false
        prefs.saveSyncConfig(settings.syncUsername, false)
        settings = prefs.load()
        launchManualOp {
            val deleted = try {
                syncManager.clearLocalAll()
            } catch (e: Exception) {
                return@launchManualOp ManualResult.Failed("清除本机记录失败：${e.message ?: e.javaClass.simpleName}")
            }
            if (deleted <= 0) {
                ManualResult.Done(
                    "本机本来就没有记录；已暂停自动同步。",
                    localChanged = 0,
                    refreshReminders = true,
                    clearVaccineNotification = true
                )
            } else {
                ManualResult.Done(
                    "已清除本机全部记录（日常记录与疫苗记录，共 $deleted 行），云端记录未受影响；已暂停自动同步。可点「从云端下载并合并」恢复云端记录，或重新打开多端同步开关。",
                    localChanged = deleted,
                    refreshReminders = true,
                    clearVaccineNotification = true
                )
            }
        }
    }

    fun verifyCloudClearPassword(password: String): Boolean =
        CloudClearPasswordPolicy.matches(prefs.loadCloudClearPassword(), password)

    /** 修改清除本地/云端记录的 4 位数字确认密码；不是恰好 4 位数字时返回 false 且不保存。 */
    fun changeCloudClearPassword(newPassword: String): Boolean = prefs.saveCloudClearPassword(newPassword)

    /**
     * 清除云端记录（界面已做二次弹窗与密码确认，这里再校验一次密码）：
     * 删除坚果云上的同步文件；本机记录不动；操作前自动暂停「多端同步」开关，避免本机记录立刻又被自动上传。
     */
    fun clearCloudRecords(username: String, newPassword: String?, clearPassword: String) {
        if (!verifyCloudClearPassword(clearPassword)) {
            syncState = syncState.copy(actionMessage = "清除密码不正确，未清除云端记录", actionIsError = true)
            return
        }
        val error = saveManualSyncCredentials(username, newPassword)
        if (error.isNotEmpty()) {
            syncState = syncState.copy(configError = error, actionMessage = "", actionIsError = false)
            return
        }
        pendingSyncJob?.cancel()
        rerunRequested = false
        prefs.saveSyncConfig(username.trim(), false)
        settings = prefs.load()
        launchManualOp {
            when (val out = syncManager.clearCloud()) {
                is CloudWipeOutcome.Cleared -> ManualResult.Done(
                    if (out.remoteExisted) {
                        "已清除云端记录（坚果云上的同步文件已删除）；本机记录未受影响；已暂停自动同步。若其他手机仍开启自动同步，可能把各自的本机记录重新上传到云端。"
                    } else {
                        "云端本来就没有同步记录；已暂停自动同步。"
                    }
                )

                is CloudWipeOutcome.Failure -> ManualResult.Failed(
                    "${out.error.userMessage}（已暂停自动同步；本机记录未受影响）"
                )
            }
        }
    }

    /** 从云端下载记录并合并到本地：只拉取、合并、写本机，不上传，也不删除本机记录。 */
    fun downloadAndMergeFromCloud(username: String, newPassword: String?) {
        val error = saveManualSyncCredentials(username, newPassword)
        if (error.isNotEmpty()) {
            syncState = syncState.copy(configError = error, actionMessage = "", actionIsError = false)
            return
        }
        pendingSyncJob?.cancel()
        launchManualOp {
            when (val out = syncManager.pullNow()) {
                is SyncOutcome.Success -> {
                    val r = out.result
                    if (!r.remoteExisted) {
                        ManualResult.Done("云端还没有同步记录（同步文件不存在），本机记录未改动。")
                    } else {
                        val changed = r.localChanged + if (r.birthDateChanged) 1 else 0
                        ManualResult.Done(
                            "已从云端下载并合并：本机新增/更新 ${r.localChanged} 条，现有 ${r.activeRecordCount} 条日常记录、${r.activeVaccineCount} 条疫苗记录。" +
                                if (r.birthDateChanged) "出生日期已同步更新。" else "",
                            changed
                        )
                    }
                }

                is SyncOutcome.Failure -> ManualResult.Failed(out.error.userMessage, out.localChanged)
                is SyncOutcome.Skipped -> ManualResult.Failed(out.reason)
            }
        }
    }

    /** 上传本地记录到云端并合并：拉取云端 → 并集合并（较新者胜出）→ 写本机 → 需要时上传。 */
    fun uploadAndMergeToCloud(username: String, newPassword: String?) {
        val error = saveManualSyncCredentials(username, newPassword)
        if (error.isNotEmpty()) {
            syncState = syncState.copy(configError = error, actionMessage = "", actionIsError = false)
            return
        }
        pendingSyncJob?.cancel()
        launchManualOp {
            when (val out = syncManager.pushNow()) {
                is SyncOutcome.Success -> {
                    val r = out.result
                    val prefix = if (r.uploaded) "已上传并合并到云端" else "合并完成（云端已是最新，无需重复上传）"
                    val changed = r.localChanged + if (r.birthDateChanged) 1 else 0
                    ManualResult.Done(
                        "$prefix：云端现有 ${r.activeRecordCount} 条日常记录、${r.activeVaccineCount} 条疫苗记录；本机合并更新 ${r.localChanged} 条。" +
                            if (r.birthDateChanged) "出生日期已同步更新。" else "",
                        changed
                    )
                }

                is SyncOutcome.Failure -> ManualResult.Failed(out.error.userMessage, out.localChanged)
                is SyncOutcome.Skipped -> ManualResult.Failed(out.reason)
            }
        }
    }

    private sealed interface ManualResult {
        data class Done(
            val message: String,
            val localChanged: Int = 0,
            val refreshReminders: Boolean = localChanged > 0,
            val clearVaccineNotification: Boolean = false
        ) : ManualResult

        data class Failed(val message: String, val localChanged: Int = 0) : ManualResult
    }

    /** 执行一次手动同步操作：串行更新 UI 状态、刷新数据，并在本地数据变化后重排提醒。 */
    private fun launchManualOp(block: suspend () -> ManualResult) {
        syncState = syncState.copy(
            syncing = true,
            configError = "",
            actionMessage = "",
            actionIsError = false
        )
        viewModelScope.launch {
            val result = try {
                block()
            } catch (e: CancellationException) {
                syncState = syncState.copy(syncing = false)
                throw e
            } catch (e: Exception) {
                ManualResult.Failed("操作出现异常：${e.message ?: e.javaClass.simpleName}")
            }
            val message = when (result) {
                is ManualResult.Done -> result.message
                is ManualResult.Failed -> result.message
            }
            val isError = result is ManualResult.Failed
            val localChanged = when (result) {
                is ManualResult.Done -> result.localChanged
                is ManualResult.Failed -> result.localChanged
            }
            val refreshReminders = when (result) {
                is ManualResult.Done -> result.refreshReminders
                is ManualResult.Failed -> result.localChanged > 0
            }
            val meta = prefs.loadSyncMeta()
            settings = prefs.load()
            records = repo.getAll()
            vaccines = repo.getAllVaccines()
            if (refreshReminders) {
                ReminderScheduler.refreshFromData(getApplication())
                val clearNotification = (result as? ManualResult.Done)?.clearVaccineNotification == true
                VaccineScheduler.refreshFromData(getApplication(), clearNotification = clearNotification)
                settings = prefs.load()
                now = System.currentTimeMillis()
                val today = LocalDate.now()
                if (selectedDate.isAfter(today)) selectedDate = today
            }
            syncState = syncState.copy(
                syncing = false,
                lastSuccessAt = meta.lastSuccessAt,
                lastAttemptAt = meta.lastAttemptAt,
                lastError = meta.lastError.ifBlank { if (isError) message else "" },
                lastErrorAt = meta.lastErrorAt.takeIf { it > 0L }
                    ?: if (isError) System.currentTimeMillis() else 0L,
                lastLocalChanged = localChanged,
                lastUploaded = false,
                actionMessage = message,
                actionIsError = isError
            )
        }
    }
}
