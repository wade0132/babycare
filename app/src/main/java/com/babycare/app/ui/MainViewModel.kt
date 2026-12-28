package com.babycare.app.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.babycare.app.data.AppSettings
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
    val configError: String = ""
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

    fun setBirthDate(date: String) =
        updateSettings(settings.copy(birthDate = date))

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
        syncState = syncState.copy(configError = configError, lastLocalChanged = 0, lastUploaded = false)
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
        syncState = syncState.copy(syncing = true, configError = "")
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
        val uploaded = (outcome as? SyncOutcome.Success)?.result?.uploaded ?: false
        val meta = prefs.loadSyncMeta()
        settings = prefs.load()
        records = repo.getAll()
        vaccines = repo.getAllVaccines()
        if (localChanged > 0) {
            // 拉取到了其他设备的新记录：按最新数据重新安排喂奶提醒与疫苗提醒。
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
}
