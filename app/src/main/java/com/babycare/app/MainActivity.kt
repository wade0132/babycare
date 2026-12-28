package com.babycare.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateOf
import com.babycare.app.reminder.ReminderScheduler
import com.babycare.app.reminder.VaccineScheduler
import com.babycare.app.ui.AppRoot
import com.babycare.app.ui.BabyCareTheme
import com.babycare.app.ui.MainViewModel

class MainActivity : ComponentActivity() {

    private val openAdd = mutableStateOf(false)
    private val openVaccines = mutableStateOf(false)
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        openAdd.value = intent?.getBooleanExtra(EXTRA_OPEN_ADD, false) == true
        openVaccines.value = intent?.getBooleanExtra(EXTRA_OPEN_VACCINES, false) == true
        ReminderScheduler.ensureScheduledOnLaunch(this)
        VaccineScheduler.ensureScheduledOnLaunch(this)
        vm.refresh()

        setContent {
            BabyCareTheme {
                AppRoot(
                    vm = vm,
                    openAddRequested = openAdd.value,
                    onOpenAddHandled = { openAdd.value = false },
                    openVaccinesRequested = openVaccines.value,
                    onOpenVaccinesHandled = { openVaccines.value = false }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_ADD, false)) {
            openAdd.value = true
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_VACCINES, false)) {
            openVaccines.value = true
        }
    }

    companion object {
        const val EXTRA_OPEN_ADD = "open_add"
        const val EXTRA_OPEN_VACCINES = "open_vaccines"
    }
}
