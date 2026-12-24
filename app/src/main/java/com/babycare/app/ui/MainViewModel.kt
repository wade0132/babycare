package com.babycare.app.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.babycare.app.data.AppSettings
import com.babycare.app.data.Prefs
import com.babycare.app.data.Record
import com.babycare.app.data.Repository
import com.babycare.app.reminder.ReminderScheduler
import java.time.LocalDate

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Repository(app)
    private val prefs = Prefs(app)

    var records by mutableStateOf<List<Record>>(emptyList())
        private set
    var settings by mutableStateOf(prefs.load())
        private set
    var selectedDate by mutableStateOf(LocalDate.now())
        private set
    var now by mutableStateOf(System.currentTimeMillis())
        private set

    init {
        refresh()
    }

    fun refresh() {
        records = repo.getAll()
        settings = prefs.load()
        now = System.currentTimeMillis()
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
    }

    fun deleteRecord(id: Long) {
        repo.delete(id)
        ReminderScheduler.refreshFromData(getApplication())
        refresh()
    }

    fun clearAllRecords() {
        repo.deleteAll()
        ReminderScheduler.refreshFromData(getApplication())
        refresh()
    }

    /**
     * 保存设置。只有提醒开关或间隔发生变化时才重新计算下一次提醒；
     * 改昵称等操作不会打乱已经稍后提醒的时间。
     */
    fun updateSettings(newSettings: AppSettings) {
        val old = settings
        val reminderChanged = newSettings.reminderEnabled != old.reminderEnabled ||
            newSettings.intervalMinutes != old.intervalMinutes
        prefs.save(newSettings)
        settings = newSettings
        if (reminderChanged) {
            ReminderScheduler.refreshFromData(getApplication())
            settings = prefs.load()
        }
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
}
