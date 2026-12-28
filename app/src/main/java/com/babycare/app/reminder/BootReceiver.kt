package com.babycare.app.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 重启手机或应用更新后重新安排提醒（AlarmManager 的闹钟在重启后会丢失）。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                ReminderScheduler.ensureScheduledOnLaunch(context)
                VaccineScheduler.ensureScheduledOnLaunch(context)
            }
        }
    }
}
