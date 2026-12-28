package com.babycare.app.ui

import android.app.DatePickerDialog
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.babycare.app.data.AppSettings
import com.babycare.app.data.CAREGIVERS
import com.babycare.app.data.TimeText
import java.time.LocalDate

private val QUICK_INTERVALS = listOf(120 to "2小时", 150 to "2.5小时", 180 to "3小时", 240 to "4小时")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    recordsCount: Int,
    vaccinesCount: Int,
    notificationGranted: Boolean,
    onUpdateName: (String) -> Unit,
    onUpdateBirthDate: (String) -> Unit,
    onUpdateCaregiver: (String) -> Unit,
    onSetReminderEnabled: (Boolean) -> Unit,
    onSetInterval: (Int) -> Unit,
    onSetVaccineReminderEnabled: (Boolean) -> Unit,
    onSetVaccineReminderDays: (Int) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onSendTestNotification: () -> Unit,
    onClearAll: () -> Unit,
    syncState: SyncUiState,
    onSaveSyncConfig: (username: String, password: String?, enabled: Boolean) -> Unit,
    onSyncNow: (username: String, password: String?) -> Unit,
    onClearLocalAll: (clearPassword: String) -> Unit,
    onClearCloud: (username: String, password: String?, clearPassword: String) -> Unit,
    onDownloadAndMerge: (username: String, password: String?) -> Unit,
    onUploadAndMerge: (username: String, password: String?) -> Unit,
    onVerifyClearPassword: (String) -> Boolean,
    onChangeClearPassword: (String) -> Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showClearDialog by remember { mutableStateOf(false) }
    var clearTarget by remember { mutableStateOf("") } // "" 无 / "local" 清除本机 / "cloud" 清除云端
    var showChangePasswordDialog by remember { mutableStateOf(false) }
    var syncUsername by rememberSaveable(settings.syncUsername) { mutableStateOf(settings.syncUsername) }
    var syncPassword by remember { mutableStateOf("") }

    @Composable
    fun syncSwitchColors() = SwitchDefaults.colors(
        checkedThumbColor = Color.White,
        checkedTrackColor = AppColors.Rose,
        uncheckedThumbColor = Color.White,
        uncheckedTrackColor = Color(0xFFE5DAD4),
        uncheckedBorderColor = Color.Transparent
    )

    fun openBirthDatePicker() {
        val current = Fmt.parseDate(settings.birthDate) ?: LocalDate.now()
        DatePickerDialog(
            context,
            { _, year, month, day -> onUpdateBirthDate(LocalDate.of(year, month + 1, day).toString()) },
            current.year,
            current.monthValue - 1,
            current.dayOfMonth
        ).apply {
            datePicker.maxDate = System.currentTimeMillis()
        }.show()
    }

    fun openSystemNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            // 个别系统没有该设置页，忽略。
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(Modifier.height(2.dp))
        Text(
            text = "设置",
            style = MaterialTheme.typography.titleLarge,
            color = AppColors.TextPrimary
        )

        // 宝宝信息
        SectionCard {
            CardTitle("宝宝信息")
            OutlinedTextField(
                value = settings.babyName,
                onValueChange = onUpdateName,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("宝宝昵称") },
                placeholder = { Text("小芽") },
                shape = RoundedCornerShape(16.dp),
                colors = settingsFieldColors()
            )
            Spacer(Modifier.height(10.dp))

            Surface(
                onClick = { openBirthDatePicker() },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = Color.White,
                border = BorderStroke(1.dp, AppColors.CardBorder),
                shadowElevation = 0.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "出生日期",
                            style = MaterialTheme.typography.bodySmall,
                            color = AppColors.TextSecondary
                        )
                        Spacer(Modifier.height(2.dp))
                        val birth = Fmt.parseDate(settings.birthDate)
                        Text(
                            text = if (birth != null) "${Fmt.date(birth)} · ${Fmt.ageText(birth)}" else "点击选择",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (birth != null) AppColors.TextPrimary else AppColors.TextHint
                        )
                    }
                    Text(text = "📅", style = MaterialTheme.typography.bodyLarge)
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                text = "主要照护人",
                style = MaterialTheme.typography.titleMedium,
                color = AppColors.TextPrimary
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                CAREGIVERS.forEach { who ->
                    FilterChip(
                        selected = settings.caregiver == who,
                        onClick = { onUpdateCaregiver(who) },
                        label = { Text(who) },
                        shape = RoundedCornerShape(50),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = Color(0xFFFAF4F0),
                            labelColor = AppColors.TextSecondary,
                            selectedContainerColor = AppColors.Rose,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }
        }

        // 喂奶提醒
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "喂奶提醒",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = AppColors.TextPrimary
                    )
                    Text(
                        text = "记录喂养后自动重新计时",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary
                    )
                }
                Switch(
                    checked = settings.reminderEnabled,
                    onCheckedChange = onSetReminderEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = AppColors.Rose,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = Color(0xFFE5DAD4),
                        uncheckedBorderColor = Color.Transparent
                    )
                )
            }

            if (!notificationGranted) {
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = AppColors.PeachBg,
                        border = BorderStroke(1.dp, AppColors.CardBorder),
                        shadowElevation = 0.dp
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "通知权限未开启",
                                style = MaterialTheme.typography.titleMedium,
                                color = AppColors.PeachText
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "没有通知权限时，到点提醒不会显示。",
                                style = MaterialTheme.typography.bodySmall,
                                color = AppColors.PeachText
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(onClick = onRequestNotificationPermission) {
                                    Text("开启通知", color = AppColors.Rose, fontWeight = FontWeight.Bold)
                                }
                                TextButton(onClick = { openSystemNotificationSettings() }) {
                                    Text("系统设置", color = AppColors.RoseDark)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                text = "提醒间隔",
                style = MaterialTheme.typography.titleMedium,
                color = AppColors.TextPrimary
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                QUICK_INTERVALS.forEach { (minutes, label) ->
                    FilterChip(
                        selected = settings.intervalMinutes == minutes,
                        onClick = { onSetInterval(minutes) },
                        label = { Text(label) },
                        shape = RoundedCornerShape(50),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = Color(0xFFFAF4F0),
                            labelColor = AppColors.TextSecondary,
                            selectedContainerColor = AppColors.Rose,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StepChip("− 30分") {
                    onSetInterval(settings.intervalMinutes - 30)
                }
                Text(
                    text = "每 ${TimeText.intervalLabel(settings.intervalMinutes)}",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = AppColors.TextPrimary,
                    modifier = Modifier.width(110.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                StepChip("+ 30分") {
                    onSetInterval(settings.intervalMinutes + 30)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "下次提醒：${
                    if (!settings.reminderEnabled) "提醒已关闭"
                    else if (settings.nextReminderAt > 0L) Fmt.reminderTimeLabel(settings.nextReminderAt, System.currentTimeMillis())
                    else "等待安排"
                }",
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.RoseDark
            )

            Spacer(Modifier.height(12.dp))
            Surface(
                onClick = onSendTestNotification,
                shape = RoundedCornerShape(16.dp),
                color = AppColors.RoseSoft,
                shadowElevation = 0.dp
            ) {
                Text(
                    text = "🔔 发送测试提醒",
                    style = MaterialTheme.typography.labelLarge,
                    color = AppColors.RoseDark,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "点一下会立即收到一条测试通知，不会改变下次提醒时间。",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary
            )
        }

        // 疫苗提醒
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "疫苗接种提醒",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = AppColors.TextPrimary
                    )
                    Text(
                        text = "按出生日期与 2026 年版免疫规划自动排期",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary
                    )
                }
                Switch(
                    checked = settings.vaccineReminderEnabled,
                    onCheckedChange = onSetVaccineReminderEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = AppColors.Rose,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = Color(0xFFE5DAD4),
                        uncheckedBorderColor = Color.Transparent
                    )
                )
            }
            if (settings.vaccineReminderEnabled && !notificationGranted) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "⚠️ 通知权限未开启，疫苗提醒到点后不会显示。可在上方「喂奶提醒」卡片里开启通知权限。",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.PeachText
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = "提前提醒天数",
                style = MaterialTheme.typography.titleMedium,
                color = AppColors.TextPrimary
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                listOf(1, 3, 7).forEach { days ->
                    FilterChip(
                        selected = settings.vaccineReminderDays == days,
                        onClick = { onSetVaccineReminderDays(days) },
                        label = { Text("提前 $days 天") },
                        shape = RoundedCornerShape(50),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = Color(0xFFFAF4F0),
                            labelColor = AppColors.TextSecondary,
                            selectedContainerColor = AppColors.Rose,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StepChip("− 1天") {
                    onSetVaccineReminderDays(settings.vaccineReminderDays - 1)
                }
                Text(
                    text = "提前 ${settings.vaccineReminderDays} 天 + 当天",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (settings.vaccineReminderEnabled) AppColors.TextPrimary else AppColors.TextHint,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.width(132.dp)
                )
                StepChip("+ 1天") {
                    onSetVaccineReminderDays(settings.vaccineReminderDays + 1)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "每个待接种的疫苗会在建议接种日期前 ${settings.vaccineReminderDays} 天和当天上午 9:00 各提醒一次；同一天多种疫苗合并成一条通知。标记已接种、修改预约日期或更改出生日期后会自动重新安排。",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "疫苗日程依据《国家免疫规划疫苗儿童免疫程序（2026 年版）》整理（含 13 周岁女孩 2vHPV），可在「日程 → 疫苗接种」中查看、记录与添加自费 / 自定义疫苗；各地门诊可能有自费替代疫苗或补种安排，请以医生建议为准。",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextHint
            )
        }

        // 坚果云 WebDAV 多端同步
        SectionCard {
            CardTitle("坚果云多端同步")
            Text(
                text = "通过坚果云 WebDAV 在同一账户的多台手机之间自动合并喂养记录与疫苗接种记录：每条记录按最新修改时间合并，较新的修改覆盖较旧的修改；合并不会删除本机已有记录。断网时照常记录，联网后自动补传。",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = syncUsername,
                onValueChange = { syncUsername = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("坚果云账号（邮箱）") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                shape = RoundedCornerShape(16.dp),
                colors = settingsFieldColors()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = syncPassword,
                onValueChange = { syncPassword = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("应用密码") },
                placeholder = {
                    Text(
                        if (settings.syncHasPassword) "已安全保存，留空表示不修改"
                        else "坚果云「安全选项」中添加应用密码"
                    )
                },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                shape = RoundedCornerShape(16.dp),
                colors = settingsFieldColors()
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "应用密码在坚果云网页端「账户信息 → 安全选项 → 添加应用密码」中生成，不是登录密码；密码使用系统 Keystore 加密后保存在本机，不会上传到其他服务器。",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextHint
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (settings.syncEnabled) "已开启多端同步" else "多端同步未开启",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = AppColors.TextPrimary
                    )
                    Text(
                        text = if (settings.syncEnabled) "前台每 30 秒检查云端，记录变更后自动上传"
                        else "记录仅保存在本机",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary
                    )
                }
                Switch(
                    checked = settings.syncEnabled,
                    onCheckedChange = { checked ->
                        onSaveSyncConfig(syncUsername, syncPassword.takeIf { it.isNotBlank() }, checked)
                        if (checked) syncPassword = ""
                    },
                    colors = syncSwitchColors()
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    onClick = {
                        onSyncNow(syncUsername, syncPassword.takeIf { it.isNotBlank() })
                        syncPassword = ""
                    },
                    enabled = !syncState.syncing,
                    shape = RoundedCornerShape(16.dp),
                    color = AppColors.RoseSoft,
                    shadowElevation = 0.dp
                ) {
                    Text(
                        text = if (syncState.syncing) "正在同步…" else "☁️ 立即同步",
                        style = MaterialTheme.typography.labelLarge,
                        color = AppColors.RoseDark,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "点击后会先保存上面的账号和应用密码，再立即同步",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextHint,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = "更多操作",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = AppColors.TextPrimary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "以下操作同样使用上面的账号和应用密码（留空沿用已保存的密码），不需要打开同步开关。",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextHint
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SyncActionButton(
                    text = "🧹 清除本地所有记录",
                    enabled = !syncState.syncing,
                    danger = true,
                    onClick = { clearTarget = "local" }
                )
                SyncActionButton(
                    text = "🗑️ 清除云端记录",
                    enabled = !syncState.syncing,
                    danger = true,
                    onClick = { clearTarget = "cloud" }
                )
                SyncActionButton(
                    text = "⬇️ 从云端下载并合并",
                    enabled = !syncState.syncing,
                    onClick = {
                        onDownloadAndMerge(syncUsername, syncPassword.takeIf { it.isNotBlank() })
                        syncPassword = ""
                    }
                )
                SyncActionButton(
                    text = "⬆️ 上传本地记录并合并",
                    enabled = !syncState.syncing,
                    onClick = {
                        onUploadAndMerge(syncUsername, syncPassword.takeIf { it.isNotBlank() })
                        syncPassword = ""
                    }
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "清除本地：删除本机全部日常记录与疫苗记录，云端不受影响，同时暂停自动同步。清除云端：删除坚果云上的同步文件，本机不受影响，同时暂停自动同步；若其他手机仍开启自动同步，可能把各自记录重新上传。下载并合并：只从云端拉取并与本机按最新修改时间合并，不上传、不删除本机记录。上传并合并：先拉取合并，再把并集上传到云端。",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextHint
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "清除确认密码：4 位数字，默认 0000（仅作误操作保护，保存在本机）",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "修改密码",
                    style = MaterialTheme.typography.labelLarge,
                    color = AppColors.Rose,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showChangePasswordDialog = true }
                        .padding(horizontal = 6.dp, vertical = 6.dp)
                )
            }
            Spacer(Modifier.height(10.dp))
            val manualMessage = syncState.actionMessage
            val manualIsError = syncState.actionIsError
            val statusError = when {
                syncState.configError.isNotBlank() -> syncState.configError
                settings.syncEnabled && manualMessage.isBlank() && syncState.lastError.isNotBlank() -> syncState.lastError
                else -> ""
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = when {
                    syncState.syncing -> AppColors.RoseSoft
                    manualMessage.isNotBlank() -> if (manualIsError) Color(0xFFFFF1F0) else Color(0xFFEFF8F1)
                    statusError.isNotBlank() -> Color(0xFFFFF1F0)
                    settings.syncEnabled && syncState.lastSuccessAt > 0L -> Color(0xFFEFF8F1)
                    else -> Color(0xFFFAF4F0)
                },
                border = BorderStroke(1.dp, AppColors.CardBorder),
                shadowElevation = 0.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    when {
                        syncState.syncing -> Text(
                            text = "☁️ 正在与坚果云同步…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AppColors.RoseDark
                        )

                        manualMessage.isNotBlank() -> {
                            Text(
                                text = if (manualIsError) "⚠️ 操作未完成" else "✅ 操作完成",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (manualIsError) Color(0xFFB3261E) else Color(0xFF2E6B45)
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = manualMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (manualIsError) Color(0xFFB3261E) else AppColors.TextSecondary
                            )
                        }

                        statusError.isNotBlank() -> {
                            Text(
                                text = if (syncState.configError.isNotBlank()) "⚠️ 同步配置未完成" else "⚠️ 同步失败",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                color = Color(0xFFB3261E)
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = statusError,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFB3261E)
                            )
                            if (syncState.configError.isBlank()) {
                                Spacer(Modifier.height(4.dp))
                                val at = syncState.lastErrorAt
                                Text(
                                    text = buildString {
                                        if (at > 0L) append("最近尝试：${Fmt.dateTime(at)}。")
                                        append("本机记录不会丢失；离线或网络异常时保持同步开启，恢复后会自动重试，也可以点「立即同步」。")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF8C5A54)
                                )
                            }
                        }

                        !settings.syncEnabled -> Text(
                            text = "同步未开启：记录只保存在本机。填写坚果云账号和应用密码后打开开关即可开始多端同步。",
                            style = MaterialTheme.typography.bodySmall,
                            color = AppColors.TextSecondary
                        )

                        syncState.lastSuccessAt > 0L -> {
                            Text(
                                text = "✅ 上次同步成功：${Fmt.dateTime(syncState.lastSuccessAt)}",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                color = Color(0xFF2E6B45)
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = if (syncState.lastLocalChanged > 0) {
                                    "已合并其他设备的 ${syncState.lastLocalChanged} 条更新，本机原有记录没有被删除。"
                                } else {
                                    "本机与云端都已是最新，本机记录没有被删除。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = AppColors.TextSecondary
                            )
                        }

                        else -> Text(
                            text = "已开启同步，等待首次同步…",
                            style = MaterialTheme.typography.bodySmall,
                            color = AppColors.TextSecondary
                        )
                    }
                }
            }
        }

        // 数据管理
        SectionCard {
            CardTitle("数据管理")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "全部记录",
                        style = MaterialTheme.typography.titleMedium,
                        color = AppColors.TextPrimary
                    )
                    Text(
                        text = "日常记录 $recordsCount 条 · 疫苗记录 $vaccinesCount 条" +
                            if (settings.syncEnabled) " · 已开启坚果云同步" else "，仅保存在本机",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary
                    )
                }
                TextButton(onClick = { showClearDialog = true }, enabled = recordsCount > 0) {
                    Text(
                        text = "清空日常记录",
                        color = if (recordsCount > 0) MaterialTheme.colorScheme.error else AppColors.TextHint,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // 关于
        SectionCard {
            CardTitle("关于吃了没")
            Text(
                text = "版本 1.0.0",
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.TextSecondary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "一个简单、本地优先的宝宝喂养与睡眠记录工具：喂奶提醒、亲喂 / 母乳瓶喂 / 配方奶 / 辅食（含辅食类型）、睡眠、尿布、洗澡、测量与随记，近 7 / 14 天趋势，依据 2026 年版国家免疫规划的疫苗接种日程提醒与接种记录（含自费 / 自定义疫苗），以及可选的坚果云 WebDAV 多端同步（按最新修改时间合并记录，含疫苗记录）。",
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.TextSecondary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "记录优先保存在本机，无需注册账号；开启坚果云同步后，同步文件只在你自己的坚果云账户中读写，应用不收集任何个人信息。卸载应用或清空记录后数据无法恢复。",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary
            )
        }

        Spacer(Modifier.height(16.dp))
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            shape = RoundedCornerShape(24.dp),
            containerColor = Color.White,
            title = { Text("清空日常记录？", color = AppColors.TextPrimary) },
            text = {
                Text(
                    text = "将删除全部 $recordsCount 条喂养、睡眠等日常记录（疫苗记录不受影响；如需连同疫苗记录一起清除本机数据，请使用上方同步卡片的「清除本地所有记录」），清空后无法恢复。" +
                        if (settings.syncEnabled) {
                            "\n\n已开启坚果云同步：清空操作会同步到同一坚果云账户的其他设备。"
                        } else "",
                    color = AppColors.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearDialog = false
                    onClearAll()
                }) {
                    Text("清空", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("取消", color = AppColors.TextSecondary)
                }
            }
        )
    }

    if (clearTarget.isNotBlank()) {
        val target = clearTarget
        ClearRecordsConfirmDialog(
            target = target,
            recordsCount = recordsCount,
            vaccinesCount = vaccinesCount,
            onVerifyPassword = onVerifyClearPassword,
            onDismiss = { clearTarget = "" },
            onConfirm = { password ->
                clearTarget = ""
                if (target == "cloud") {
                    onClearCloud(syncUsername, syncPassword.takeIf { it.isNotBlank() }, password)
                    syncPassword = ""
                } else {
                    onClearLocalAll(password)
                }
            }
        )
    }

    if (showChangePasswordDialog) {
        ChangeClearPasswordDialog(
            onVerifyPassword = onVerifyClearPassword,
            onChangePassword = onChangeClearPassword,
            onDismiss = { showChangePasswordDialog = false }
        )
    }
}

@Composable
private fun SyncActionButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    danger: Boolean = false
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        color = if (danger) Color(0xFFFFF1F0) else Color(0xFFFAF4F0),
        border = BorderStroke(1.dp, if (danger) Color(0xFFFFD6D2) else AppColors.CardBorder),
        shadowElevation = 0.dp
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = when {
                !enabled -> AppColors.TextHint
                danger -> Color(0xFFB3261E)
                else -> AppColors.RoseDark
            },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun ClearRecordsConfirmDialog(
    target: String,
    recordsCount: Int,
    vaccinesCount: Int,
    onVerifyPassword: (String) -> Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val isCloud = target == "cloud"
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = Color.White,
        title = {
            Text(
                text = if (isCloud) "清除云端记录？" else "清除本地所有记录？",
                color = AppColors.TextPrimary
            )
        },
        text = {
            Column {
                Text(
                    text = if (isCloud) {
                        "将删除坚果云上的同步文件（日常记录与疫苗记录都会从云端移除），本机记录不受影响；操作前会自动暂停本机的自动同步。\n\n" +
                            "注意：若其他手机仍开启自动同步，它们下次同步时可能把各自的本机记录重新上传到云端。\n\n" +
                            "请输入 4 位清除确认密码以继续（默认 0000，可在同步卡片中修改）。"
                    } else {
                        "将删除本机全部 $recordsCount 条日常记录和 $vaccinesCount 条疫苗记录（本机无法恢复），云端记录不受影响；操作前会自动暂停本机的自动同步。\n\n" +
                            "之后可通过「从云端下载并合并」把云端记录恢复到本机。\n\n" +
                            "请输入 4 位清除确认密码以继续（默认 0000，可在同步卡片中修改）。"
                    },
                    color = AppColors.TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { input ->
                        password = input.filter { it.isDigit() }.take(4)
                        error = ""
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("清除确认密码") },
                    placeholder = { Text("4 位数字") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    shape = RoundedCornerShape(16.dp),
                    colors = settingsFieldColors()
                )
                if (error.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFB3261E)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (password.length != 4 || !onVerifyPassword(password)) {
                    error = "清除确认密码不正确（默认为 0000，可在同步卡片中修改）"
                } else {
                    onConfirm(password)
                }
            }) {
                Text(
                    text = if (isCloud) "确认清除云端" else "确认清除本机",
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = AppColors.TextSecondary)
            }
        }
    )
}

@Composable
private fun ChangeClearPasswordDialog(
    onVerifyPassword: (String) -> Boolean,
    onChangePassword: (String) -> Boolean,
    onDismiss: () -> Unit
) {
    var current by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var changed by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = Color.White,
        title = { Text("修改清除确认密码", color = AppColors.TextPrimary) },
        text = {
            Column {
                Text(
                    text = "清除确认密码用于清除本地/云端记录前的二次确认，必须是 4 位数字；默认 0000，仅作误操作保护，忘记后无法找回，请妥善记住。",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = current,
                    onValueChange = { current = it.filter { c -> c.isDigit() }.take(4); error = "" },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("当前密码") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    shape = RoundedCornerShape(16.dp),
                    colors = settingsFieldColors()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = newPassword,
                    onValueChange = { newPassword = it.filter { c -> c.isDigit() }.take(4); error = "" },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("新密码（4 位数字）") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    shape = RoundedCornerShape(16.dp),
                    colors = settingsFieldColors()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it.filter { c -> c.isDigit() }.take(4); error = "" },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("再次输入新密码") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    shape = RoundedCornerShape(16.dp),
                    colors = settingsFieldColors()
                )
                if (error.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFB3261E)
                    )
                }
                if (changed) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "✅ 清除确认密码已修改，下次清除时请使用新密码。",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF2E6B45)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when {
                    current.length != 4 || !onVerifyPassword(current) ->
                        error = "当前密码不正确"
                    newPassword.length != 4 ->
                        error = "新密码必须是 4 位数字"
                    newPassword != confirmPassword ->
                        error = "两次输入的新密码不一致"
                    !onChangePassword(newPassword) ->
                        error = "保存新密码失败，请重试"
                    else -> {
                        changed = true
                        current = ""
                        newPassword = ""
                        confirmPassword = ""
                        error = ""
                    }
                }
            }) {
                Text("保存新密码", color = AppColors.Rose, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (changed) "关闭" else "取消", color = AppColors.TextSecondary)
            }
        }
    )
}

@Composable
private fun CardTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = AppColors.TextPrimary,
        modifier = Modifier.padding(bottom = 10.dp)
    )
}

@Composable
private fun StepChip(text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = AppColors.RoseSoft,
        shadowElevation = 0.dp
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = AppColors.RoseDark,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
        )
    }
}

@Composable
private fun settingsFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = AppColors.Rose,
    unfocusedBorderColor = AppColors.CardBorder,
    focusedLabelColor = AppColors.Rose,
    cursorColor = AppColors.Rose,
    focusedContainerColor = Color.White,
    unfocusedContainerColor = Color.White
)
