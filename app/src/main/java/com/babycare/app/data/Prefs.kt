package com.babycare.app.data

import android.content.Context

data class AppSettings(
    val babyName: String = DEFAULT_BABY_NAME,
    val birthDate: String = "",
    /** 出生日期最近一次修改时间（毫秒时间戳），用于云端/多端「最新者胜出」同步；0 表示从未设置。 */
    val birthDateUpdatedAt: Long = 0L,
    val caregiver: String = "妈妈",
    val reminderEnabled: Boolean = true,
    val intervalMinutes: Int = 180,
    val nextReminderAt: Long = 0L,
    val adDoneDate: String = "",
    /** 是否开启坚果云 WebDAV 多端同步。 */
    val syncEnabled: Boolean = false,
    /** 坚果云账号（邮箱）。 */
    val syncUsername: String = "",
    /** 本机是否已有可解密的应用密码（密文由 Android Keystore 保护，不暴露明文）。 */
    val syncHasPassword: Boolean = false,
    /** 疫苗接种日期提醒开关（按出生日期生成日程，提前 N 天与当天 09:00 通知）。 */
    val vaccineReminderEnabled: Boolean = true,
    /** 疫苗提醒提前天数。 */
    val vaccineReminderDays: Int = 3
) {
    companion object {
        const val DEFAULT_BABY_NAME = "小芽"
        const val MIN_INTERVAL = 30
        const val MAX_INTERVAL = 720
        const val MIN_VACCINE_REMINDER_DAYS = 1
        const val MAX_VACCINE_REMINDER_DAYS = 14
    }
}

/** 上次同步的结果信息（与宝宝信息分开存储，避免同步状态刷新覆盖设置）。 */
data class SyncMeta(
    val lastSuccessAt: Long = 0L,
    val lastAttemptAt: Long = 0L,
    val lastError: String = "",
    val lastErrorAt: Long = 0L
)

class Prefs(context: Context) {
    private val appContext = context.applicationContext
    private val sp = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val secrets = SecretStore(appContext)

    fun load(): AppSettings = AppSettings(
        babyName = sp.getString(KEY_BABY_NAME, AppSettings.DEFAULT_BABY_NAME)?.takeIf { it.isNotBlank() }
            ?: AppSettings.DEFAULT_BABY_NAME,
        birthDate = sp.getString(KEY_BIRTH_DATE, "") ?: "",
        birthDateUpdatedAt = sp.getLong(KEY_BIRTH_DATE_UPDATED_AT, 0L),
        caregiver = sp.getString(KEY_CAREGIVER, "妈妈")?.takeIf { it.isNotBlank() } ?: "妈妈",
        reminderEnabled = sp.getBoolean(KEY_REMINDER_ENABLED, true),
        intervalMinutes = sp.getInt(KEY_INTERVAL, 180)
            .coerceIn(AppSettings.MIN_INTERVAL, AppSettings.MAX_INTERVAL),
        nextReminderAt = sp.getLong(KEY_NEXT_REMINDER, 0L),
        adDoneDate = sp.getString(KEY_AD_DONE_DATE, "") ?: "",
        syncEnabled = sp.getBoolean(KEY_SYNC_ENABLED, false),
        syncUsername = sp.getString(KEY_SYNC_USERNAME, "") ?: "",
        syncHasPassword = secrets.hasUsablePassword(),
        vaccineReminderEnabled = sp.getBoolean(KEY_VACCINE_REMINDER_ENABLED, true),
        vaccineReminderDays = sp.getInt(KEY_VACCINE_REMINDER_DAYS, 3)
            .coerceIn(AppSettings.MIN_VACCINE_REMINDER_DAYS, AppSettings.MAX_VACCINE_REMINDER_DAYS)
    )

    fun save(settings: AppSettings) {
        sp.edit()
            .putString(KEY_BABY_NAME, settings.babyName)
            .putString(KEY_BIRTH_DATE, settings.birthDate)
            .putLong(KEY_BIRTH_DATE_UPDATED_AT, settings.birthDateUpdatedAt)
            .putString(KEY_CAREGIVER, settings.caregiver)
            .putBoolean(KEY_REMINDER_ENABLED, settings.reminderEnabled)
            .putInt(KEY_INTERVAL, settings.intervalMinutes)
            .putLong(KEY_NEXT_REMINDER, settings.nextReminderAt)
            .putString(KEY_AD_DONE_DATE, settings.adDoneDate)
            .putBoolean(KEY_SYNC_ENABLED, settings.syncEnabled)
            .putString(KEY_SYNC_USERNAME, settings.syncUsername)
            .putBoolean(KEY_VACCINE_REMINDER_ENABLED, settings.vaccineReminderEnabled)
            .putInt(KEY_VACCINE_REMINDER_DAYS, settings.vaccineReminderDays)
            .apply()
    }

    /** 只更新同步开关与账号，不触碰提醒等其他设置。 */
    fun saveSyncConfig(username: String, enabled: Boolean) {
        sp.edit()
            .putString(KEY_SYNC_USERNAME, username)
            .putBoolean(KEY_SYNC_ENABLED, enabled)
            .apply()
    }

    /**
     * 只更新出生日期及其修改时间，不触碰其他设置。
     * 用于同步把云端更新的出生日期写回本机（保留云端记录的修改时间）。
     */
    fun saveBirthDate(date: String, updatedAt: Long) {
        sp.edit()
            .putString(KEY_BIRTH_DATE, date)
            .putLong(KEY_BIRTH_DATE_UPDATED_AT, updatedAt.coerceAtLeast(0L))
            .apply()
    }

    /** 加密保存应用密码；失败返回 false（不会退化为明文）。 */
    fun saveSyncPassword(password: String): Boolean = secrets.savePassword(password)

    fun loadSyncPassword(): String? = secrets.loadPassword()

    fun loadSyncMeta(): SyncMeta = SyncMeta(
        lastSuccessAt = sp.getLong(KEY_SYNC_LAST_SUCCESS_AT, 0L),
        lastAttemptAt = sp.getLong(KEY_SYNC_LAST_ATTEMPT_AT, 0L),
        lastError = sp.getString(KEY_SYNC_LAST_ERROR, "") ?: "",
        lastErrorAt = sp.getLong(KEY_SYNC_LAST_ERROR_AT, 0L)
    )

    fun recordSyncSuccess(at: Long) {
        sp.edit()
            .putLong(KEY_SYNC_LAST_ATTEMPT_AT, at)
            .putLong(KEY_SYNC_LAST_SUCCESS_AT, at)
            .putString(KEY_SYNC_LAST_ERROR, "")
            .putLong(KEY_SYNC_LAST_ERROR_AT, 0L)
            .apply()
    }

    fun recordSyncFailure(at: Long, message: String) {
        sp.edit()
            .putLong(KEY_SYNC_LAST_ATTEMPT_AT, at)
            .putString(KEY_SYNC_LAST_ERROR, message)
            .putLong(KEY_SYNC_LAST_ERROR_AT, at)
            .apply()
    }

    /** 清除本地/云端记录时要求输入的 4 位数字密码（默认 0000，可在设置中修改）。仅作误操作保护，不是安全凭据。 */
    fun loadCloudClearPassword(): String =
        CloudClearPasswordPolicy.effective(sp.getString(KEY_CLOUD_CLEAR_PASSWORD, null))

    /** 修改清除确认密码；不是恰好 4 位数字时返回 false 且不保存。 */
    fun saveCloudClearPassword(password: String): Boolean {
        if (!CloudClearPasswordPolicy.isValid(password)) return false
        sp.edit().putString(KEY_CLOUD_CLEAR_PASSWORD, password).apply()
        return true
    }

    fun hasAskedNotification(): Boolean = sp.getBoolean(KEY_ASKED_NOTIFICATION, false)

    fun setAskedNotification() {
        sp.edit().putBoolean(KEY_ASKED_NOTIFICATION, true).apply()
    }

    companion object {
        const val PREFS_NAME = "babycare_prefs"
        const val KEY_BABY_NAME = "baby_name"
        const val KEY_BIRTH_DATE = "birth_date"
        const val KEY_BIRTH_DATE_UPDATED_AT = "birth_date_updated_at"
        const val KEY_CAREGIVER = "caregiver"
        const val KEY_REMINDER_ENABLED = "reminder_enabled"
        const val KEY_INTERVAL = "reminder_interval_min"
        const val KEY_NEXT_REMINDER = "next_reminder_at"
        const val KEY_AD_DONE_DATE = "ad_done_date"
        const val KEY_ASKED_NOTIFICATION = "asked_notification"
        const val KEY_SYNC_ENABLED = "sync_enabled"
        const val KEY_SYNC_USERNAME = "sync_username"
        const val KEY_SYNC_LAST_SUCCESS_AT = "sync_last_success_at"
        const val KEY_SYNC_LAST_ATTEMPT_AT = "sync_last_attempt_at"
        const val KEY_SYNC_LAST_ERROR = "sync_last_error"
        const val KEY_SYNC_LAST_ERROR_AT = "sync_last_error_at"
        const val KEY_VACCINE_REMINDER_ENABLED = "vaccine_reminder_enabled"
        const val KEY_VACCINE_REMINDER_DAYS = "vaccine_reminder_days"
        const val KEY_CLOUD_CLEAR_PASSWORD = "cloud_clear_password"
    }
}
