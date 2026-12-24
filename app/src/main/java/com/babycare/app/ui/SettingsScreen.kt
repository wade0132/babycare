package com.babycare.app.ui

import android.app.DatePickerDialog
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
    notificationGranted: Boolean,
    onUpdateName: (String) -> Unit,
    onUpdateBirthDate: (String) -> Unit,
    onUpdateCaregiver: (String) -> Unit,
    onSetReminderEnabled: (Boolean) -> Unit,
    onSetInterval: (Int) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onSendTestNotification: () -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showClearDialog by remember { mutableStateOf(false) }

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
                        text = "共 $recordsCount 条记录，仅保存在本机",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary
                    )
                }
                TextButton(onClick = { showClearDialog = true }, enabled = recordsCount > 0) {
                    Text(
                        text = "清空记录",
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
                text = "一个简单、离线的宝宝喂养与睡眠记录工具：喂奶提醒、亲喂 / 母乳瓶喂 / 配方奶 / 辅食（含辅食类型）、睡眠、尿布、洗澡、测量与随记，以及近 7 / 14 天趋势。",
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.TextSecondary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "不需要联网，不收集任何个人信息。卸载应用或清空记录后数据无法恢复。",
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
            title = { Text("清空所有记录？", color = AppColors.TextPrimary) },
            text = {
                Text(
                    text = "将删除全部 $recordsCount 条喂养、睡眠等记录，清空后无法恢复。",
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
