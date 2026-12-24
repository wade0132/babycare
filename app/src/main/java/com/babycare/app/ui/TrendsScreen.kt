package com.babycare.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.babycare.app.data.DaySummary
import com.babycare.app.data.Record
import com.babycare.app.data.Stats
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrendsScreen(
    records: List<Record>,
    now: Long,
    modifier: Modifier = Modifier
) {
    var days by rememberSaveable { mutableIntStateOf(7) }
    val today = Fmt.localDate(now)
    val summaries = remember(records, today, days) { Stats.daySummaries(records, today, days) }

    val rangeStart = remember(summaries) {
        summaries.first().date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }
    val rangeEnd = remember(today) {
        today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }
    val rangeRecords = remember(records, rangeStart, rangeEnd) {
        records.filter { it.startTime in rangeStart until rangeEnd }
    }
    val solidTypeCounts = remember(rangeRecords) { Stats.solidTypeCounts(rangeRecords) }

    val totalMilk = summaries.sumOf { it.milkMl }
    val avgMilk = if (days > 0) totalMilk / days else 0
    val totalSleep = summaries.sumOf { it.sleepMinutes }
    val avgSleep = if (days > 0) totalSleep / days else 0
    val totalFeedings = summaries.sumOf { it.feedingCount }
    val totalSolids = summaries.sumOf { it.solidCount }

    val labels = summaries.map { s ->
        if (s.date == today) "今天" else "${s.date.monthValue}/${s.date.dayOfMonth}"
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(Modifier.height(2.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "成长趋势",
                style = MaterialTheme.typography.titleLarge,
                color = AppColors.TextPrimary
            )
            Spacer(Modifier.weight(1f))
            listOf(7, 14).forEach { option ->
                FilterChip(
                    selected = days == option,
                    onClick = { days = option },
                    label = { Text("近${option}天") },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.padding(start = 6.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = Color.White,
                        labelColor = AppColors.TextSecondary,
                        selectedContainerColor = AppColors.Rose,
                        selectedLabelColor = Color.White
                    )
                )
            }
        }

        // 汇总卡片
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PastelStatCard(
                title = "日均奶量",
                value = "$avgMilk ml",
                subtitle = "共 $totalMilk ml",
                bg = AppColors.PeachBg,
                contentColor = AppColors.PeachText,
                modifier = Modifier.weight(1f)
            )
            PastelStatCard(
                title = "日均睡眠",
                value = com.babycare.app.data.TimeText.durationFromMinutes(avgSleep.toLong()),
                subtitle = "共 ${com.babycare.app.data.TimeText.durationFromMinutes(totalSleep.toLong())}",
                bg = AppColors.LavenderBg,
                contentColor = AppColors.LavenderText,
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PastelStatCard(
                title = "喂养次数",
                value = "$totalFeedings 次",
                subtitle = "日均 ${"%.1f".format(totalFeedings.toDouble() / days)} 次",
                bg = AppColors.MintBg,
                contentColor = AppColors.MintText,
                modifier = Modifier.weight(1f)
            )
            PastelStatCard(
                title = "辅食次数",
                value = "$totalSolids 次",
                subtitle = if (totalSolids > 0) "尝试 ${solidTypeCounts.size} 种类型" else "还没有添加辅食",
                bg = AppColors.BlueBg,
                contentColor = AppColors.BlueText,
                modifier = Modifier.weight(1f)
            )
        }

        // 奶量柱状图
        SectionCard {
            ChartHeader(
                title = "每日奶量（ml）",
                subtitle = "只统计有奶量的母乳瓶喂与配方奶"
            )
            Spacer(Modifier.height(12.dp))
            SimpleBarChart(
                values = summaries.map { it.milkMl.toFloat() },
                labels = labels,
                barColor = AppColors.PeachAccent,
                trackColor = AppColors.PeachBg,
                valueText = { v -> if (v <= 0f) "0" else v.roundToInt().toString() },
                fontSize = if (days > 10) 9 else 11
            )
        }

        // 睡眠柱状图
        SectionCard {
            ChartHeader(
                title = "每日睡眠（小时）",
                subtitle = "跨午夜的睡眠会按小时切分到两天"
            )
            Spacer(Modifier.height(12.dp))
            SimpleBarChart(
                values = summaries.map { it.sleepMinutes / 60f },
                labels = labels,
                barColor = AppColors.LavenderAccent,
                trackColor = AppColors.LavenderBg,
                valueText = { v -> if (v <= 0f) "0" else "%.1f".format(v) },
                fontSize = if (days > 10) 9 else 11
            )
        }

        // 辅食类型分布
        SectionCard {
            ChartHeader(
                title = "辅食类型分布",
                subtitle = if (totalSolids > 0) "近${days}天共 $totalSolids 次辅食" else "记录辅食后这里会显示类型分布"
            )
            Spacer(Modifier.height(10.dp))
            if (solidTypeCounts.isEmpty()) {
                EmptyState(
                    emoji = "🥣",
                    title = "还没有辅食记录",
                    subtitle = "在首页点「喂养」，类型选择「辅食」即可记录"
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    solidTypeCounts.forEachIndexed { index, (type, count) ->
                        val bg = if (index % 2 == 0) AppColors.MintBg else AppColors.PeachBg
                        val fg = if (index % 2 == 0) AppColors.MintText else AppColors.PeachText
                        Text(
                            text = "$type · $count 次",
                            style = MaterialTheme.typography.labelLarge,
                            color = fg,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(bg)
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        Text(
            text = "所有记录只保存在本机，不会上传到网络。",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(start = 4.dp, bottom = 16.dp)
        )
    }
}

@Composable
private fun ChartHeader(title: String, subtitle: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = AppColors.TextPrimary
    )
    Spacer(Modifier.height(2.dp))
    Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = AppColors.TextSecondary
    )
}

@Composable
private fun SimpleBarChart(
    values: List<Float>,
    labels: List<String>,
    barColor: Color,
    trackColor: Color,
    valueText: (Float) -> String,
    fontSize: Int
) {
    val max = values.maxOrNull() ?: 0f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(172.dp),
        horizontalArrangement = Arrangement.spacedBy(if (values.size > 10) 3.dp else 6.dp)
    ) {
        values.forEachIndexed { index, value ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = valueText(value),
                    fontSize = fontSize.sp,
                    color = AppColors.TextSecondary,
                    maxLines = 1
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    val fraction = if (max <= 0f) 0f else (value / max).coerceIn(0f, 1f)
                    if (fraction > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.62f)
                                .fillMaxHeight(fraction)
                                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                .background(barColor)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.62f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(trackColor)
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = labels.getOrElse(index) { "" },
                    fontSize = fontSize.sp,
                    color = AppColors.TextSecondary,
                    maxLines = 1
                )
            }
        }
    }
}
