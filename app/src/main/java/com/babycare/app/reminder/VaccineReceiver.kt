package com.babycare.app.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class VaccineReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        VaccineScheduler.onAlarmFired(context, intent)
    }
}
