package com.babycare.app.data

import android.content.Context

data class AppSettings(
    val babyName: String = DEFAULT_BABY_NAME,
    val birthDate: String = "",
    val caregiver: String = "妈妈",
    val reminderEnabled: Boolean = true,
    val intervalMinutes: Int = 180,
    val nextReminderAt: Long = 0L,
    val adDoneDate: String = ""
) {
    companion object {
        const val DEFAULT_BABY_NAME = "小芽"
        const val MIN_INTERVAL = 30
        const val MAX_INTERVAL = 720
    }
}

class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): AppSettings = AppSettings(
        babyName = sp.getString(KEY_BABY_NAME, AppSettings.DEFAULT_BABY_NAME)?.takeIf { it.isNotBlank() }
            ?: AppSettings.DEFAULT_BABY_NAME,
        birthDate = sp.getString(KEY_BIRTH_DATE, "") ?: "",
        caregiver = sp.getString(KEY_CAREGIVER, "妈妈")?.takeIf { it.isNotBlank() } ?: "妈妈",
        reminderEnabled = sp.getBoolean(KEY_REMINDER_ENABLED, true),
        intervalMinutes = sp.getInt(KEY_INTERVAL, 180)
            .coerceIn(AppSettings.MIN_INTERVAL, AppSettings.MAX_INTERVAL),
        nextReminderAt = sp.getLong(KEY_NEXT_REMINDER, 0L),
        adDoneDate = sp.getString(KEY_AD_DONE_DATE, "") ?: ""
    )

    fun save(settings: AppSettings) {
        sp.edit()
            .putString(KEY_BABY_NAME, settings.babyName)
            .putString(KEY_BIRTH_DATE, settings.birthDate)
            .putString(KEY_CAREGIVER, settings.caregiver)
            .putBoolean(KEY_REMINDER_ENABLED, settings.reminderEnabled)
            .putInt(KEY_INTERVAL, settings.intervalMinutes)
            .putLong(KEY_NEXT_REMINDER, settings.nextReminderAt)
            .putString(KEY_AD_DONE_DATE, settings.adDoneDate)
            .apply()
    }

    fun hasAskedNotification(): Boolean = sp.getBoolean(KEY_ASKED_NOTIFICATION, false)

    fun setAskedNotification() {
        sp.edit().putBoolean(KEY_ASKED_NOTIFICATION, true).apply()
    }

    companion object {
        const val PREFS_NAME = "babycare_prefs"
        const val KEY_BABY_NAME = "baby_name"
        const val KEY_BIRTH_DATE = "birth_date"
        const val KEY_CAREGIVER = "caregiver"
        const val KEY_REMINDER_ENABLED = "reminder_enabled"
        const val KEY_INTERVAL = "reminder_interval_min"
        const val KEY_NEXT_REMINDER = "next_reminder_at"
        const val KEY_AD_DONE_DATE = "ad_done_date"
        const val KEY_ASKED_NOTIFICATION = "asked_notification"
    }
}
