package com.babycare.app

import android.app.Application
import com.babycare.app.reminder.ReminderScheduler
import com.babycare.app.reminder.VaccineScheduler

class BabyCareApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ReminderScheduler.ensureChannel(this)
        VaccineScheduler.ensureChannel(this)
    }
}
