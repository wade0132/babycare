package com.babycare.app.ui

import android.Manifest
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.babycare.app.data.Prefs
import com.babycare.app.data.Record
import com.babycare.app.data.RecordType
import kotlinx.coroutines.delay

enum class AppTab(val label: String, val icon: ImageVector) {
    TODAY("今天", Icons.Rounded.Home),
    TRENDS("趋势", Icons.Rounded.ShowChart),
    SCHEDULE("日程", Icons.Rounded.CalendarMonth),
    SETTINGS("设置", Icons.Rounded.Settings)
}

private fun hasNotificationPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED
}

@Composable
fun AppRoot(
    vm: MainViewModel,
    openAddRequested: Boolean,
    onOpenAddHandled: () -> Unit,
    openVaccinesRequested: Boolean = false,
    onOpenVaccinesHandled: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var tab by rememberSaveable { mutableStateOf(AppTab.TODAY) }
    var showVaccines by rememberSaveable { mutableStateOf(false) }
    var sheetType by remember { mutableStateOf<RecordType?>(null) }
    var editingRecord by remember { mutableStateOf<Record?>(null) }
    var notificationGranted by remember { mutableStateOf(hasNotificationPermission(context)) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        notificationGranted = hasNotificationPermission(context)
        vm.refresh()
    }

    val requestNotificationPermission: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (hasNotificationPermission(context)) {
                notificationGranted = true
            } else {
                try {
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } catch (_: Exception) {
                    // 忽略：个别环境无法弹出权限框，可到系统设置里手动开启。
                }
            }
        } else {
            notificationGranted = true
        }
    }

    // 回到前台时刷新数据与通知权限状态（例如从系统设置返回，或在通知里点了稍后提醒）
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.refresh()
                vm.syncIfEnabled()
                notificationGranted = hasNotificationPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 首次启动时请求一次通知权限（提醒默认开启）
    LaunchedEffect(Unit) {
        val prefs = Prefs(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            vm.settings.reminderEnabled &&
            !hasNotificationPermission(context) &&
            !prefs.hasAskedNotification()
        ) {
            prefs.setAskedNotification()
            try {
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } catch (_: Exception) {
            }
        }
    }

    // 让「距今 / 还有多久」定时刷新
    LaunchedEffect(Unit) {
        while (true) {
            delay(20_000L)
            vm.tick()
        }
    }

    // 启动后立即同步一次；在前台期间每 30 秒检查一次云端，及时拿到其他设备的新记录
    LaunchedEffect(Unit) {
        vm.syncIfEnabled(throttleMs = 0L)
        while (true) {
            delay(30_000L)
            vm.syncIfEnabled(throttleMs = 20_000L)
        }
    }

    // 通知里点「记录喂养」打开添加面板
    LaunchedEffect(openAddRequested) {
        if (openAddRequested) {
            editingRecord = null
            sheetType = RecordType.BOTTLE_BREAST
            onOpenAddHandled()
        }
    }

    // 点击疫苗提醒通知：跳到日程 Tab 并直接打开疫苗页
    LaunchedEffect(openVaccinesRequested) {
        if (openVaccinesRequested) {
            tab = AppTab.SCHEDULE
            showVaccines = true
            onOpenVaccinesHandled()
        }
    }

    BackHandler(enabled = showVaccines) {
        showVaccines = false
    }

    fun openAdd(type: RecordType) {
        editingRecord = null
        sheetType = type
    }

    fun openEdit(record: Record) {
        editingRecord = record
        sheetType = record.type
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = AppColors.Background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { AppTopBar("${vm.settings.babyName}育儿手记") },
        bottomBar = {
            Column {
                HorizontalDivider(color = AppColors.CardBorder, thickness = 1.dp)
                NavigationBar(
                    containerColor = Color.White,
                    tonalElevation = 0.dp
                ) {
                    AppTab.entries.forEach { item ->
                        NavigationBarItem(
                            selected = tab == item,
                            onClick = {
                                tab = item
                                showVaccines = false
                            },
                            icon = { Icon(imageVector = item.icon, contentDescription = item.label) },
                            label = {
                                Text(
                                    text = item.label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (tab == item) FontWeight.Bold else FontWeight.Medium
                                    )
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = AppColors.Rose,
                                selectedTextColor = AppColors.Rose,
                                indicatorColor = AppColors.RoseSoft,
                                unselectedIconColor = Color(0xFFB4A8A2),
                                unselectedTextColor = Color(0xFF9C908A)
                            )
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (!showVaccines && (tab == AppTab.TODAY || tab == AppTab.SCHEDULE)) {
                FloatingActionButton(
                    onClick = { openAdd(RecordType.BOTTLE_BREAST) },
                    containerColor = AppColors.Rose,
                    contentColor = Color.White,
                    shape = CircleShape
                ) {
                    Icon(imageVector = Icons.Rounded.Add, contentDescription = "添加记录")
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (showVaccines) {
                VaccineScreen(
                    vaccines = vm.vaccines,
                    settings = vm.settings,
                    now = vm.now,
                    onBack = { showVaccines = false },
                    onOpenSettings = {
                        showVaccines = false
                        tab = AppTab.SETTINGS
                    },
                    onSave = { record ->
                        vm.saveVaccine(record)
                        Toast.makeText(context, "已保存疫苗记录", Toast.LENGTH_SHORT).show()
                    },
                    onDelete = { id ->
                        vm.deleteVaccine(id)
                        Toast.makeText(context, "已删除疫苗记录", Toast.LENGTH_SHORT).show()
                    }
                )
            } else when (tab) {
                AppTab.TODAY -> TodayScreen(
                    records = vm.records,
                    settings = vm.settings,
                    selectedDate = vm.selectedDate,
                    now = vm.now,
                    onPrevDate = { vm.moveDate(-1) },
                    onNextDate = { vm.moveDate(1) },
                    onOpenAdd = { type -> openAdd(type) },
                    onEditRecord = { record -> openEdit(record) },
                    onOpenSchedule = { tab = AppTab.SCHEDULE },
                    onOpenTrends = { tab = AppTab.TRENDS },
                    onToggleReminder = { enabled ->
                        vm.setReminderEnabled(enabled)
                        if (enabled) requestNotificationPermission()
                    },
                    onToggleAd = { vm.toggleAdDone() },
                    onOpenReminderSettings = { tab = AppTab.SETTINGS }
                )

                AppTab.TRENDS -> TrendsScreen(
                    records = vm.records,
                    now = vm.now
                )

                AppTab.SCHEDULE -> ScheduleScreen(
                    records = vm.records,
                    vaccines = vm.vaccines,
                    settings = vm.settings,
                    selectedDate = vm.selectedDate,
                    now = vm.now,
                    onPrevDate = { vm.moveDate(-1) },
                    onNextDate = { vm.moveDate(1) },
                    onEditRecord = { record -> openEdit(record) },
                    onToggleReminder = { enabled ->
                        vm.setReminderEnabled(enabled)
                        if (enabled) requestNotificationPermission()
                    },
                    onSetInterval = { minutes -> vm.setIntervalMinutes(minutes) },
                    onOpenVaccines = { showVaccines = true },
                    onOpenSettings = { tab = AppTab.SETTINGS }
                )

                AppTab.SETTINGS -> SettingsScreen(
                    settings = vm.settings,
                    recordsCount = vm.records.size,
                    vaccinesCount = vm.vaccines.count { !it.deleted },
                    notificationGranted = notificationGranted,
                    onUpdateName = { vm.setBabyName(it) },
                    onUpdateBirthDate = { vm.setBirthDate(it) },
                    onUpdateCaregiver = { vm.setCaregiver(it) },
                    onSetReminderEnabled = { enabled ->
                        vm.setReminderEnabled(enabled)
                        if (enabled) requestNotificationPermission()
                    },
                    onSetInterval = { minutes -> vm.setIntervalMinutes(minutes) },
                    onSetVaccineReminderEnabled = { enabled ->
                        vm.setVaccineReminderEnabled(enabled)
                        if (enabled) requestNotificationPermission()
                    },
                    onSetVaccineReminderDays = { days -> vm.setVaccineReminderDays(days) },
                    onRequestNotificationPermission = requestNotificationPermission,
                    onSendTestNotification = { vm.sendTestNotification() },
                    onClearAll = { vm.clearAllRecords() },
                    syncState = vm.syncState,
                    onSaveSyncConfig = { username, password, enabled ->
                        vm.updateSyncConfig(username, password, enabled)
                    },
                    onSyncNow = { username, password ->
                        vm.updateSyncConfig(username, password, enabled = true, andSync = true)
                    },
                    onClearLocalAll = { clearPassword -> vm.clearLocalAllRecords(clearPassword) },
                    onClearCloud = { username, password, clearPassword ->
                        vm.clearCloudRecords(username, password, clearPassword)
                    },
                    onDownloadAndMerge = { username, password ->
                        vm.downloadAndMergeFromCloud(username, password)
                    },
                    onUploadAndMerge = { username, password ->
                        vm.uploadAndMergeToCloud(username, password)
                    },
                    onVerifyClearPassword = { input -> vm.verifyCloudClearPassword(input) },
                    onChangeClearPassword = { newPassword -> vm.changeCloudClearPassword(newPassword) }
                )
            }
        }
    }

    val currentSheetType = sheetType
    if (currentSheetType != null) {
        val editing = editingRecord
        AddRecordSheet(
            initialType = editing?.type ?: currentSheetType,
            editing = editing,
            selectedDate = vm.selectedDate,
            defaultCaregiver = vm.settings.caregiver,
            onDismiss = {
                sheetType = null
                editingRecord = null
            },
            onSave = { record ->
                vm.saveRecord(record)
                sheetType = null
                editingRecord = null
                Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
            },
            onDelete = if (editing != null) {
                { id ->
                    vm.deleteRecord(id)
                    sheetType = null
                    editingRecord = null
                    Toast.makeText(context, "已删除", Toast.LENGTH_SHORT).show()
                }
            } else {
                null
            }
        )
    }
}

@Composable
private fun AppTopBar(title: String) {
    Surface(color = AppColors.Background) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "🌿 $title",
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp, fontWeight = FontWeight.Bold),
                color = AppColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
