package com.babycare.app.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ReminderScheduler.ACTION_SNOOZE -> ReminderScheduler.snooze(context)
            else -> ReminderScheduler.onAlarmFired(context)
        }
    }
}
