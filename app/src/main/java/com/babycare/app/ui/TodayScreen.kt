package com.babycare.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.babycare.app.data.AppSettings
import com.babycare.app.data.Record
import com.babycare.app.data.RecordType
import com.babycare.app.data.Stats
import com.babycare.app.data.TimeText
import java.time.LocalDate

@Composable
fun TodayScreen(
    records: List<Record>,
    settings: AppSettings,
    selectedDate: LocalDate,
    now: Long,
    onPrevDate: () -> Unit,
    onNextDate: () -> Unit,
    onOpenAdd: (RecordType) -> Unit,
    onEditRecord: (Record) -> Unit,
    onOpenSchedule: () -> Unit,
    onOpenTrends: () -> Unit,
    onToggleReminder: (Boolean) -> Unit,
    onToggleAd: () -> Unit,
    onOpenReminderSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val today = Fmt.localDate(now)
    val dayRecords = remember(records, selectedDate) { Stats.recordsOnDate(records, selectedDate) }
    val lastFeed = remember(records, now) { Stats.lastFeedBefore(records, now) }
    val birthDate = Fmt.parseDate(settings.birthDate)
    val age = birthDate?.let { Fmt.ageText(it, today) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(Modifier.height(2.dp))

        // 顶部横幅
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.horizontalGradient(listOf(AppColors.BannerStart, AppColors.BannerEnd)))
                .clickable(onClick = onOpenSchedule)
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (age != null) "${settings.babyName} · $age" else "宝宝的一天，一目了然",
                        style = MaterialTheme.typography.titleMedium,
                        color = AppColors.RoseDark
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "喂养、睡眠和提醒，都在这里",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.RoseDark.copy(alpha = 0.75f)
                    )
                    Spacer(Modifier.height(12.dp))
                    Surface(
                        onClick = onOpenSchedule,
                        shape = RoundedCornerShape(50),
                        color = Color.White,
                        shadowElevation = 1.dp
                    ) {
                        Text(
                            text = "查看日程",
                            style = MaterialTheme.typography.labelLarge,
                            color = AppColors.RoseDark,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                        )
                    }
                }
                Text(text = "🧸", fontSize = 46.sp)
            }
        }

        // 上次喂养
        SectionCard(
            onClick = { onOpenAdd(RecordType.BOTTLE_BREAST) },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "上次喂养 ›",
                    style = MaterialTheme.typography.titleMedium,
                    color = AppColors.TextPrimary
                )
                Spacer(Modifier.weight(1f))
                if (lastFeed != null) {
                    Text(
                        text = if (now - lastFeed.startTime < 60_000L) "刚刚"
                        else "距今 ${Fmt.elapsedSince(lastFeed.startTime, now)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AppColors.TextSecondary
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            if (lastFeed != null) {
                Text(
                    text = "${Fmt.time(lastFeed.startTime)} ${Fmt.recordTitle(lastFeed)} · ${Fmt.recordDetail(lastFeed)}",
                    style = MaterialTheme.typography.titleLarge,
                    color = AppColors.TextPrimary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "负责人 · ${lastFeed.caregiver?.takeIf { it.isNotBlank() } ?: settings.caregiver}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AppColors.TextSecondary
                )
            } else {
                Text(
                    text = "还没有喂养记录",
                    style = MaterialTheme.typography.titleLarge,
                    color = AppColors.TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "点这里记录宝宝的第一次喂养吧",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AppColors.TextSecondary
                )
            }
        }

        // 日期切换
        DateSwitcher(
            date = selectedDate,
            today = today,
            onPrevious = onPrevDate,
            onNext = onNextDate
        )

        // 快捷记录
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PastelTile(
                    emoji = "🍼",
                    title = "喂养",
                    tone = toneFor(RecordType.BOTTLE_BREAST),
                    onClick = { onOpenAdd(RecordType.BOTTLE_BREAST) },
                    modifier = Modifier.weight(1f)
                )
                PastelTile(
                    emoji = "🌙",
                    title = "睡眠",
                    tone = toneFor(RecordType.SLEEP),
                    onClick = { onOpenAdd(RecordType.SLEEP) },
                    modifier = Modifier.weight(1f)
                )
                PastelTile(
                    emoji = "🧷",
                    title = "尿布",
                    tone = toneFor(RecordType.DIAPER),
                    onClick = { onOpenAdd(RecordType.DIAPER) },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PastelTile(
                    emoji = "🛁",
                    title = "洗澡",
                    tone = toneFor(RecordType.BATH),
                    onClick = { onOpenAdd(RecordType.BATH) },
                    modifier = Modifier.weight(1f)
                )
                PastelTile(
                    emoji = "📏",
                    title = "测量",
                    tone = toneFor(RecordType.GROWTH),
                    onClick = { onOpenAdd(RecordType.GROWTH) },
                    modifier = Modifier.weight(1f)
                )
                PastelTile(
                    emoji = "📝",
                    title = "随记",
                    tone = toneFor(RecordType.NOTE),
                    onClick = { onOpenAdd(RecordType.NOTE) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 今日待办（仅今天显示）
        if (selectedDate == today) {
            TodayTodoCard(
                settings = settings,
                now = now,
                onToggleReminder = onToggleReminder,
                onToggleAd = onToggleAd,
                onOpenReminderSettings = onOpenReminderSettings
            )
        }

        // 当日概览
        OverviewCard(
            records = records,
            date = selectedDate,
            onOpenTrends = onOpenTrends
        )

        // 当日记录
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "当日记录",
                    style = MaterialTheme.typography.titleLarge,
                    color = AppColors.TextPrimary
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (dayRecords.isEmpty()) "暂无记录" else "共 ${dayRecords.size} 条",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary
                )
            }
            if (dayRecords.isEmpty()) {
                EmptyState(
                    emoji = "🍼",
                    title = "这一天还没有记录",
                    subtitle = "点击上面的快捷入口，或右下角的 + 添加一条"
                )
            } else {
                Spacer(Modifier.height(4.dp))
                dayRecords.forEachIndexed { index, record ->
                    RecordTimelineItem(record = record, onClick = { onEditRecord(record) })
                    if (index != dayRecords.lastIndex) {
                        HorizontalDivider(color = Color(0xFFF7EFEA), thickness = 1.dp)
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun TodayTodoCard(
    settings: AppSettings,
    now: Long,
    onToggleReminder: (Boolean) -> Unit,
    onToggleAd: () -> Unit,
    onOpenReminderSettings: () -> Unit
) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "今日待办",
                style = MaterialTheme.typography.titleLarge,
                color = AppColors.TextPrimary
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onOpenReminderSettings) {
                Text(
                    text = "管理",
                    style = MaterialTheme.typography.labelLarge,
                    color = AppColors.Rose
                )
            }
        }
        Spacer(Modifier.height(2.dp))

        // 喂奶提醒
        Row(verticalAlignment = Alignment.CenterVertically) {
            TodoIconBox(emoji = "🔔", highlighted = settings.reminderEnabled)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "喂奶提醒",
                    style = MaterialTheme.typography.titleMedium,
                    color = AppColors.TextPrimary
                )
                Text(
                    text = reminderSubtitle(settings, now),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (settings.reminderEnabled) AppColors.RoseDark else AppColors.TextSecondary
                )
            }
            Spacer(Modifier.width(8.dp))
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

        Spacer(Modifier.height(6.dp))

        // 补充维生素 AD
        val adDone = settings.adDoneDate == Fmt.localDate(now).toString()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onToggleAd)
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (adDone) AppColors.Rose else Color(0xFFF4ECE7)),
                contentAlignment = Alignment.Center
            ) {
                if (adDone) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "已完成",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "补充维生素 AD",
                    style = MaterialTheme.typography.titleMedium,
                    color = AppColors.TextPrimary
                )
                Text(
                    text = if (adDone) "完成 · 今日已打卡" else "每天一粒 · 点击打卡",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary
                )
            }
        }
    }
}

@Composable
private fun TodoIconBox(emoji: String, highlighted: Boolean) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (highlighted) AppColors.RoseSoft else Color(0xFFF4ECE7)),
        contentAlignment = Alignment.Center
    ) {
        Text(text = emoji, fontSize = 17.sp)
    }
}

private fun reminderSubtitle(settings: AppSettings, now: Long): String {
    if (!settings.reminderEnabled) return "已关闭，打开后按间隔提醒喂奶"
    val next = settings.nextReminderAt
    return if (next > now) {
        "下次提醒 · ${Fmt.reminderTimeLabel(next, now)}（${Fmt.untilText(next, now)}）"
    } else if (next > 0L) {
        "即将提醒 · 每 ${TimeText.intervalLabel(settings.intervalMinutes)}"
    } else {
        "已开启 · 每 ${TimeText.intervalLabel(settings.intervalMinutes)}提醒"
    }
}

@Composable
private fun OverviewCard(
    records: List<Record>,
    date: LocalDate,
    onOpenTrends: () -> Unit
) {
    val dayRecords = remember(records, date) { Stats.recordsOnDate(records, date) }
    val prevRecords = remember(records, date) { Stats.recordsOnDate(records, date.minusDays(1)) }

    val milk = Stats.milkTotalMl(dayRecords)
    val prevMilk = Stats.milkTotalMl(prevRecords)
    val avg = Stats.averageIntervalMinutes(dayRecords)
    val prevAvg = Stats.averageIntervalMinutes(prevRecords)
    val sleep = Stats.sleepMinutesOnDate(records, date)
    val prevSleep = Stats.sleepMinutesOnDate(records, date.minusDays(1))
    val feedingCount = Stats.feedingCount(dayRecords)
    val prevFeedingCount = Stats.feedingCount(prevRecords)
    val solidCount = Stats.solidCount(dayRecords)

    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "当日概览",
                style = MaterialTheme.typography.titleLarge,
                color = AppColors.TextPrimary
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "查看趋势",
                style = MaterialTheme.typography.labelLarge,
                color = AppColors.Rose,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenTrends)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PastelStatCard(
                title = "已知奶量",
                value = "$milk ml",
                subtitle = "较前日 ${TimeText.signed(milk - prevMilk, "ml")}",
                bg = AppColors.PeachBg,
                contentColor = AppColors.PeachText,
                modifier = Modifier.weight(1f)
            )
            PastelStatCard(
                title = "平均间隔",
                value = avg?.let { TimeText.durationFromMinutes(it.toLong()) } ?: "—",
                subtitle = when {
                    avg == null -> "需至少 2 次喂养"
                    prevAvg == null -> "前日暂无数据"
                    else -> "较前日 ${TimeText.signed(avg - prevAvg, "分")}"
                },
                bg = AppColors.LavenderBg,
                contentColor = AppColors.LavenderText,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PastelStatCard(
                title = "睡眠时长",
                value = TimeText.durationFromMinutes(sleep.toLong()),
                subtitle = "较前日 ${TimeText.signed(sleep - prevSleep, "分钟")}",
                bg = AppColors.BlueBg,
                contentColor = AppColors.BlueText,
                modifier = Modifier.weight(1f)
            )
            PastelStatCard(
                title = "喂养次数",
                value = "$feedingCount 次",
                subtitle = if (solidCount > 0) "其中辅食 $solidCount 次" else "较前日 ${TimeText.signed(feedingCount - prevFeedingCount, "次")}",
                bg = AppColors.MintBg,
                contentColor = AppColors.MintText,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
