package com.babycare.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.babycare.app.data.AppSettings
import com.babycare.app.data.Record
import com.babycare.app.data.Stats
import com.babycare.app.data.TimeText
import com.babycare.app.data.VaccineLogic
import com.babycare.app.data.VaccineRecord
import com.babycare.app.data.VaccineReminderLogic
import java.time.LocalDate

private val QUICK_INTERVALS = listOf(120 to "2小时", 150 to "2.5小时", 180 to "3小时", 240 to "4小时")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduleScreen(
    records: List<Record>,
    vaccines: List<VaccineRecord>,
    settings: AppSettings,
    selectedDate: LocalDate,
    now: Long,
    onPrevDate: () -> Unit,
    onNextDate: () -> Unit,
    onEditRecord: (Record) -> Unit,
    onToggleReminder: (Boolean) -> Unit,
    onSetInterval: (Int) -> Unit,
    onOpenVaccines: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val today = Fmt.localDate(now)
    val dayRecords = remember(records, selectedDate) { Stats.recordsOnDate(records, selectedDate) }
    val next = settings.nextReminderAt
    val showReminderInDay = selectedDate == today && settings.reminderEnabled && next > 0L
    val vaccineSchedule = remember(vaccines, settings.birthDate, today) {
        VaccineLogic.buildSchedule(vaccines, Fmt.parseDate(settings.birthDate), today)
    }
    val vaccineSummary = VaccineLogic.summaryText(vaccineSchedule, today)
    val nextVaccineReminder = remember(vaccineSchedule, now, settings.vaccineReminderEnabled, settings.vaccineReminderDays) {
        if (settings.vaccineReminderEnabled) {
            VaccineReminderLogic.nextReminder(vaccineSchedule, now, settings.vaccineReminderDays)
        } else {
            null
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

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "日程",
                style = MaterialTheme.typography.titleLarge,
                color = AppColors.TextPrimary
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "提醒设置 ›",
                style = MaterialTheme.typography.labelLarge,
                color = AppColors.Rose,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenSettings)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }

        // 喂奶提醒卡片
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "下次喂奶提醒",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AppColors.TextSecondary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = when {
                            !settings.reminderEnabled -> "提醒已关闭"
                            next > 0L -> Fmt.reminderTimeLabel(next, now)
                            else -> "等待安排"
                        },
                        style = MaterialTheme.typography.headlineMedium,
                        color = if (settings.reminderEnabled) AppColors.RoseDark else AppColors.TextSecondary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (settings.reminderEnabled && next > 0L) {
                            "${Fmt.untilText(next, now)} · 每 ${TimeText.intervalLabel(settings.intervalMinutes)}提醒"
                        } else if (!settings.reminderEnabled) {
                            "打开后按间隔提醒喂奶"
                        } else {
                            "每 ${TimeText.intervalLabel(settings.intervalMinutes)}提醒"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = AppColors.TextSecondary
                    )
                }
                Switch(
                    checked = settings.reminderEnabled,
                    onCheckedChange = onToggleReminder,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = AppColors.Rose,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = Color(0xFFE5DAD4),
                        uncheckedBorderColor = Color.Transparent
                    )
                )
            }

            Spacer(Modifier.height(14.dp))
            Text(
                text = "提醒间隔",
                style = MaterialTheme.typography.titleMedium,
                color = AppColors.TextPrimary
            )
            Spacer(Modifier.height(8.dp))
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
            Spacer(Modifier.height(6.dp))
            Text(
                text = "记录喂养后会重新计时；到点未记录则每隔 ${TimeText.intervalLabel(settings.intervalMinutes)} 再提醒一次。",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary
            )
        }

        // 疫苗接种日程入口
        SectionCard(onClick = onOpenVaccines) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EmojiBadge(emoji = "💉", bg = AppColors.RoseSoft, size = 42.dp, emojiSize = 21.sp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "疫苗接种",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = AppColors.TextPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        if (vaccineSchedule.overdue.isNotEmpty()) {
                            Text(
                                text = "逾期 ${vaccineSchedule.overdue.size}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = Color(0xFFB3261E),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color(0xFFFFE6E3))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        } else if (vaccineSchedule.dueSoon.isNotEmpty()) {
                            Text(
                                text = "近 14 天 ${vaccineSchedule.dueSoon.size}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = AppColors.PeachText,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(AppColors.PeachBg)
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = vaccineSummary
                            ?: "设置宝宝出生日期后，按 2026 年版国家免疫规划生成接种日程",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (vaccineSchedule.overdue.isNotEmpty()) Color(0xFFB3261E) else AppColors.TextSecondary
                    )
                    if (nextVaccineReminder != null) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "🔔 下次疫苗提醒：${Fmt.reminderTimeLabel(nextVaccineReminder.triggerAt, now)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = AppColors.RoseDark
                        )
                    }
                    if (Fmt.parseDate(settings.birthDate) == null) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "还没有设置出生日期，点这里查看并去设置 ›",
                            style = MaterialTheme.typography.bodySmall,
                            color = AppColors.Rose
                        )
                    }
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "查看 ›",
                    style = MaterialTheme.typography.labelLarge,
                    color = AppColors.Rose
                )
            }
        }

        DateSwitcher(
            date = selectedDate,
            today = today,
            onPrevious = onPrevDate,
            onNext = onNextDate
        )

        // 当日日程时间线
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (selectedDate == today) "今日日程" else "${Fmt.dateShort(selectedDate)}日程",
                    style = MaterialTheme.typography.titleLarge,
                    color = AppColors.TextPrimary
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${Fmt.date(selectedDate)} ${Fmt.weekday(selectedDate)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary
                )
            }
            Spacer(Modifier.height(6.dp))

            if (dayRecords.isEmpty() && !showReminderInDay) {
                EmptyState(
                    emoji = "📅",
                    title = "这一天还没有安排",
                    subtitle = "记录喂养、睡眠后，会按时间顺序显示在这里"
                )
            } else {
                val reminderTime = remember(settings.nextReminderAt) { settings.nextReminderAt }
                val items = remember(dayRecords, showReminderInDay, reminderTime) {
                    val list = ArrayList<Pair<Long, Record?>>()
                    dayRecords.forEach { list.add(it.startTime to it) }
                    if (showReminderInDay) list.add(reminderTime to null)
                    list.sortedBy { it.first }
                }
                items.forEachIndexed { index, (time, record) ->
                    if (record == null) {
                        ReminderTimelineItem(time = time, now = now, intervalMinutes = settings.intervalMinutes)
                    } else {
                        RecordTimelineItem(record = record, onClick = { onEditRecord(record) })
                    }
                    if (index != items.lastIndex) {
                        HorizontalDivider(color = Color(0xFFF7EFEA), thickness = 1.dp)
                    }
                }
            }
        }

        Text(
            text = "提醒通过系统通知发出。请允许通知权限；手机重启后提醒会自动恢复。\n" +
                if (settings.syncEnabled) "数据保存在本机，并同步到你自己的坚果云。" else "所有数据仅保存在本机。",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(start = 4.dp, bottom = 16.dp)
        )
    }
}

@Composable
private fun ReminderTimelineItem(time: Long, now: Long, intervalMinutes: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = Fmt.time(time),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = AppColors.RoseDark,
            modifier = Modifier
                .width(50.dp)
                .padding(top = 9.dp)
        )
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(AppColors.RoseSoft),
            contentAlignment = Alignment.Center
        ) {
            Text(text = "🔔", fontSize = 18.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = buildString {
                    append("喂奶提醒")
                    append("  ")
                } + Fmt.untilText(time, now),
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                color = AppColors.RoseDark
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "每 ${TimeText.intervalLabel(intervalMinutes)} 提醒一次 · 到点会发送通知",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary
            )
        }
    }
}
