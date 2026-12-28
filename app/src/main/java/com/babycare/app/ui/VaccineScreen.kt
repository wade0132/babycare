package com.babycare.app.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.babycare.app.data.AppSettings
import com.babycare.app.data.VaccineDoseStatus
import com.babycare.app.data.VaccineFilter
import com.babycare.app.data.VaccineLogic
import com.babycare.app.data.VaccineProgram
import com.babycare.app.data.VaccineQuery
import com.babycare.app.data.VaccineRecord
import com.babycare.app.data.VaccineReminderLogic
import com.babycare.app.data.VaccineSchedule
import com.babycare.app.data.VaccineScheduleItem
import com.babycare.app.data.VaccineStatus
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 编辑面板的初始草稿：既可用于新增（record 为空），也可用于编辑已有记录。 */
private data class VaccineDraft(
    val editing: VaccineRecord? = null,
    val doseKey: String,
    val name: String,
    val doseLabel: String,
    val status: VaccineStatus,
    val date: LocalDate,
    val custom: Boolean,
    val selfPaid: Boolean = false,
    val hint: String = ""
)

private fun vaccineStatusTone(status: VaccineDoseStatus): Tone = when (status) {
    VaccineDoseStatus.DONE -> Tone(AppColors.MintBg, AppColors.MintText, AppColors.MintAccent)
    VaccineDoseStatus.OVERDUE -> Tone(Color(0xFFFFE6E3), Color(0xFFB3261E), Color(0xFFD9534F))
    VaccineDoseStatus.DUE_TODAY, VaccineDoseStatus.DUE_SOON ->
        Tone(AppColors.PeachBg, AppColors.PeachText, AppColors.PeachAccent)
    VaccineDoseStatus.UPCOMING -> Tone(AppColors.BlueBg, AppColors.BlueText, AppColors.BlueAccent)
    VaccineDoseStatus.OPTIONAL -> Tone(Color(0xFFF3EEEB), AppColors.TextSecondary, AppColors.TextHint)
}

private fun vaccineBadgeText(item: VaccineScheduleItem): String = when {
    item.status == VaccineDoseStatus.DONE -> "已接种"
    item.status == VaccineDoseStatus.OPTIONAL -> "可选"
    item.isPlanned -> when (item.status) {
        VaccineDoseStatus.OVERDUE -> "预约已逾期"
        VaccineDoseStatus.DUE_TODAY -> "预约今天"
        VaccineDoseStatus.DUE_SOON -> "已预约 · 快到了"
        else -> "已预约"
    }
    else -> item.status.label
}

private fun vaccineSubtitle(item: VaccineScheduleItem, today: LocalDate): String {
    val record = item.record
    if (item.status == VaccineDoseStatus.OPTIONAL) {
        return "建议 ${Fmt.date(item.dueDate)}（${item.ageLabel}）"
    }
    if (item.status == VaccineDoseStatus.DONE) {
        return if (item.custom) {
            "接种于 ${Fmt.date(item.dueDate)}"
        } else {
            "接种于 ${Fmt.date(item.dueDate)} · 建议 ${item.ageLabel}"
        }
    }
    val days = ChronoUnit.DAYS.between(today, item.dueDate)
    if (record?.status == VaccineStatus.PLANNED) {
        val tail = when {
            days > 0L -> "还有 $days 天"
            days == 0L -> "预约在今天"
            else -> "已过 ${-days} 天，可改期"
        }
        return if (item.custom) "已预约 ${Fmt.date(item.dueDate)} · $tail"
        else "已预约 ${Fmt.date(item.dueDate)}（原建议 ${item.ageLabel}）· $tail"
    }
    val tail = when {
        days > 0L -> "还有 $days 天"
        days == 0L -> "今天应接种"
        else -> "已超过 ${-days} 天"
    }
    return "建议 ${Fmt.date(item.dueDate)}（${item.ageLabel}）· $tail"
}

/**
 * 疫苗日程页（从日程页进入，或点击疫苗通知后直接打开）。
 * 展示按 2026 年版国家免疫规划生成的接种日程、即将到期 / 逾期提醒、接种记录与自费疫苗。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VaccineScreen(
    vaccines: List<VaccineRecord>,
    settings: AppSettings,
    now: Long,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onSave: (VaccineRecord) -> Unit,
    onDelete: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val today = Fmt.localDate(now)
    val birthDate = Fmt.parseDate(settings.birthDate)
    val schedule = remember(vaccines, settings.birthDate, today) {
        VaccineLogic.buildSchedule(vaccines, birthDate, today)
    }
    val nextReminder = remember(schedule, now, settings.vaccineReminderEnabled, settings.vaccineReminderDays) {
        if (settings.vaccineReminderEnabled) {
            VaccineReminderLogic.nextReminder(schedule, now, settings.vaccineReminderDays)
        } else {
            null
        }
    }

    var filter by rememberSaveable { mutableStateOf(VaccineFilter.ALL) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showOptional by rememberSaveable { mutableStateOf(false) }
    var draft by remember { mutableStateOf<VaccineDraft?>(null) }

    fun openDone(item: VaccineScheduleItem) {
        val record = item.record
        draft = if (record != null && record.status == VaccineStatus.PLANNED) {
            // 已预约 → 实际接种：沿用这条记录，日期改成今天，仍可修改为实际接种日期。
            VaccineDraft(
                editing = record,
                doseKey = record.doseKey,
                name = record.name,
                doseLabel = record.doseLabel,
                status = VaccineStatus.DONE,
                date = today,
                custom = record.custom,
                selfPaid = record.selfPaid,
                hint = item.note
            )
        } else if (record != null) {
            VaccineDraft(
                editing = record,
                doseKey = record.doseKey,
                name = record.name,
                doseLabel = record.doseLabel,
                status = record.status,
                date = record.localDate(),
                custom = record.custom,
                selfPaid = record.selfPaid,
                hint = item.note
            )
        } else {
            VaccineDraft(
                editing = null,
                doseKey = item.doseKey,
                name = item.vaccineName,
                doseLabel = item.doseLabel,
                status = VaccineStatus.DONE,
                date = today,
                custom = false,
                selfPaid = item.selfPaid,
                hint = item.note
            )
        }
    }

    fun openPlan(item: VaccineScheduleItem) {
        val record = item.record
        draft = if (record != null) {
            VaccineDraft(
                editing = record,
                doseKey = record.doseKey,
                name = record.name,
                doseLabel = record.doseLabel,
                status = VaccineStatus.PLANNED,
                date = record.localDate(),
                custom = record.custom,
                selfPaid = record.selfPaid,
                hint = item.note
            )
        } else {
            val suggested = if (item.dueDate.isBefore(today)) today else item.dueDate
            VaccineDraft(
                editing = null,
                doseKey = item.doseKey,
                name = item.vaccineName,
                doseLabel = item.doseLabel,
                status = VaccineStatus.PLANNED,
                date = suggested,
                custom = false,
                selfPaid = item.selfPaid,
                hint = item.note
            )
        }
    }

    fun openEdit(item: VaccineScheduleItem) {
        val record = item.record ?: return
        draft = VaccineDraft(
            editing = record,
            doseKey = record.doseKey,
            name = record.name,
            doseLabel = record.doseLabel,
            status = record.status,
            date = record.localDate(),
            custom = record.custom,
            selfPaid = record.selfPaid,
            hint = item.note
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(Modifier.height(2.dp))

        // 标题栏
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回日程",
                    tint = AppColors.TextPrimary
                )
            }
            Spacer(Modifier.width(2.dp))
            Text(
                text = "疫苗接种",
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
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            )
        }

        if (birthDate == null) {
            SectionCard {
                Text(
                    text = "还没有设置宝宝出生日期",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = AppColors.TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "填写出生日期后，会自动按《国家免疫规划疫苗儿童免疫程序（2026 年版）》推算出每一种疫苗的建议接种日期，并提前提醒你。",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                Surface(
                    onClick = onOpenSettings,
                    shape = RoundedCornerShape(14.dp),
                    color = AppColors.RoseSoft,
                    shadowElevation = 0.dp
                ) {
                    Text(
                        text = "去设置出生日期",
                        style = MaterialTheme.typography.labelLarge,
                        color = AppColors.RoseDark,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                    )
                }
            }
        }

        // 概览卡片
        val programItems = schedule.items.filter { !it.custom }
        val programDone = programItems.count { it.isDone }
        val pendingCount = schedule.items.count { it.isPending }
        val overdueCount = schedule.overdue.size
        val summary = VaccineLogic.summaryText(schedule, today)
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EmojiBadge(emoji = "💉", bg = AppColors.RoseSoft, size = 42.dp, emojiSize = 21.sp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "接种日程",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = AppColors.TextPrimary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = summary ?: "设置出生日期后生成接种日程",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (overdueCount > 0) Color(0xFFB3261E) else AppColors.TextSecondary
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VaccineStat(
                    label = "规划内已接种",
                    value = if (programItems.isEmpty()) "—" else "$programDone / ${programItems.size}",
                    color = AppColors.MintText,
                    modifier = Modifier.weight(1f)
                )
                VaccineStat(
                    label = "待接种",
                    value = pendingCount.toString(),
                    color = AppColors.BlueText,
                    modifier = Modifier.weight(1f)
                )
                VaccineStat(
                    label = "已逾期",
                    value = overdueCount.toString(),
                    color = if (overdueCount > 0) Color(0xFFB3261E) else AppColors.TextSecondary,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(10.dp))
            val reminderLine = when {
                !settings.vaccineReminderEnabled -> "疫苗提醒已关闭，可在「提醒设置」中开启"
                nextReminder != null ->
                    "下次提醒：${Fmt.reminderTimeLabel(nextReminder.triggerAt, now)}（提前 ${settings.vaccineReminderDays} 天与当天 09:00）"
                else -> "暂无待接种的疫苗提醒"
            }
            Text(
                text = "🔔 $reminderLine",
                style = MaterialTheme.typography.bodySmall,
                color = if (settings.vaccineReminderEnabled && nextReminder != null) AppColors.RoseDark else AppColors.TextSecondary
            )

            Spacer(Modifier.height(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = {
                        draft = VaccineDraft(
                            editing = null,
                            doseKey = "",
                            name = "",
                            doseLabel = "第1剂",
                            status = VaccineStatus.DONE,
                            date = today,
                            custom = true,
                            selfPaid = true
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = AppColors.Rose,
                    shadowElevation = 0.dp
                ) {
                    Text(
                        text = "＋ 添加自费 / 自定义疫苗",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }
        }

        // 搜索疫苗名称
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("搜索疫苗名称，如 乙肝、百白破、HPV") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = AppColors.TextHint
                )
            },
            trailingIcon = if (searchQuery.isNotEmpty()) {
                {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "清除搜索",
                            tint = AppColors.TextSecondary
                        )
                    }
                }
            } else {
                null
            },
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = AppColors.Rose,
                unfocusedBorderColor = AppColors.CardBorder,
                focusedLabelColor = AppColors.Rose,
                cursorColor = AppColors.Rose,
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color.White
            ),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
        )

        // 状态筛选（与名称搜索组合生效）
        val query = searchQuery.trim()
        val searching = query.isNotEmpty()
        val matchedMain = schedule.items.filter { VaccineQuery.matchesName(it, query) }
        val matchedOptional = schedule.optionalItems.filter { VaccineQuery.matchesName(it, query) }
        val matchedPending = matchedMain.count { it.isPending }
        val matchedDone = matchedMain.count { it.isDone }
        val counts = mapOf(
            VaccineFilter.ALL to matchedMain.size + matchedOptional.size,
            VaccineFilter.PENDING to matchedPending,
            VaccineFilter.NOT_DONE to matchedPending + matchedOptional.size,
            VaccineFilter.DONE to matchedDone,
            VaccineFilter.OPTIONAL to matchedOptional.size
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            VaccineFilter.entries.forEach { f ->
                FilterChip(
                    selected = filter == f,
                    onClick = { filter = f },
                    label = { Text("${f.label} ${counts[f] ?: 0}") },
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

        val mainFiltered = VaccineQuery.filterMain(schedule.items, filter, query)
        val optionalFiltered = VaccineQuery.filterOptional(schedule.optionalItems, filter, query)
        val optionalAllowed = filter == VaccineFilter.ALL ||
            filter == VaccineFilter.NOT_DONE ||
            filter == VaccineFilter.OPTIONAL
        val showOptionalCard = optionalAllowed && optionalFiltered.isNotEmpty()

        if (searching) {
            val total = mainFiltered.size + (if (optionalAllowed) optionalFiltered.size else 0)
            val doneCount = mainFiltered.count { it.isDone }
            Text(
                text = "搜索「$query」· 筛选「${filter.label}」：共 $total 剂（已接种 $doneCount · 未接种 ${total - doneCount}）",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary
            )
        }

        // 主日程分组
        val sections: List<Pair<String, List<VaccineScheduleItem>>> = when (filter) {
            VaccineFilter.ALL, VaccineFilter.PENDING, VaccineFilter.NOT_DONE -> listOf(
                "已逾期" to mainFiltered.filter { it.status == VaccineDoseStatus.OVERDUE },
                "14 天内到期" to mainFiltered.filter {
                    it.status == VaccineDoseStatus.DUE_TODAY || it.status == VaccineDoseStatus.DUE_SOON
                },
                "待接种" to mainFiltered.filter { it.status == VaccineDoseStatus.UPCOMING },
                "已接种" to mainFiltered.filter { it.status == VaccineDoseStatus.DONE }
            )

            VaccineFilter.DONE -> listOf("已接种" to mainFiltered)
            VaccineFilter.OPTIONAL -> emptyList()
        }.filter { it.second.isNotEmpty() }

        if (sections.isEmpty() && !showOptionalCard) {
            SectionCard {
                EmptyState(
                    emoji = if (searching) {
                        "🔍"
                    } else {
                        when (filter) {
                            VaccineFilter.DONE -> "🩹"
                            VaccineFilter.PENDING, VaccineFilter.NOT_DONE -> "🎉"
                            else -> "💉"
                        }
                    },
                    title = if (searching) {
                        "没有找到匹配的疫苗"
                    } else {
                        when {
                            filter == VaccineFilter.DONE -> "还没有接种记录"
                            filter == VaccineFilter.PENDING -> "没有待接种的疫苗"
                            filter == VaccineFilter.NOT_DONE -> "没有未接种的疫苗"
                            filter == VaccineFilter.OPTIONAL -> "暂无可选程序"
                            birthDate == null -> "还没有接种日程"
                            else -> "还没有疫苗记录"
                        }
                    },
                    subtitle = if (searching) {
                        "没有名称包含「$query」且符合「${filter.label}」的疫苗；试试更换关键词或切换筛选条件。"
                    } else {
                        when {
                            filter == VaccineFilter.DONE -> "接种后点「标记已接种」，就能在这里看到记录"
                            filter == VaccineFilter.PENDING ->
                                if (birthDate == null && schedule.items.isEmpty()) "设置出生日期后会自动生成，也可以先添加自费 / 自定义疫苗记录"
                                else "所有纳入追踪的疫苗都已完成，真棒！"
                            filter == VaccineFilter.NOT_DONE ->
                                if (birthDate == null && schedule.items.isEmpty()) "设置出生日期后会自动生成，也可以先添加自费 / 自定义疫苗记录"
                                else "当前没有未接种的疫苗"
                            filter == VaccineFilter.OPTIONAL ->
                                if (birthDate == null) "设置出生日期后会自动生成可选程序" else "当前没有可选程序"
                            birthDate == null -> "设置出生日期后会自动生成，也可以先添加自费 / 自定义疫苗记录"
                            else -> "所有规划内疫苗都已完成，真棒！"
                        }
                    }
                )
            }
        } else {
            sections.forEach { (title, items) ->
                SectionCard {
                    Text(
                        text = "$title · ${items.size}",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = AppColors.TextPrimary
                    )
                    Spacer(Modifier.height(2.dp))
                    items.forEachIndexed { index, item ->
                        if (index > 0) HorizontalDivider(color = Color(0xFFF7EFEA), thickness = 1.dp)
                        VaccineItemRow(
                            item = item,
                            today = today,
                            onQuickDone = { openDone(item) },
                            onQuickPlan = { openPlan(item) },
                            onEdit = { openEdit(item) }
                        )
                    }
                }
            }
        }

        // 可选程序（未选择的乙脑/甲肝替代程序，以及尚未启用的 HPV）
        if (showOptionalCard) {
            val optionalLocked = filter == VaccineFilter.OPTIONAL ||
                filter == VaccineFilter.NOT_DONE ||
                searching
            val expanded = optionalLocked || showOptional
            SectionCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !optionalLocked) { showOptional = !showOptional }
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (filter == VaccineFilter.NOT_DONE) {
                                "可选程序（未接种）· ${optionalFiltered.size}"
                            } else {
                                "可选接种程序 · ${optionalFiltered.size}"
                            },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = AppColors.TextPrimary
                        )
                        Text(
                            text = "乙脑 / 甲肝可二选一；2vHPV 为 13 周岁女孩国家免疫规划疫苗。记录或预约其中一剂后会自动纳入日程与提醒。",
                            style = MaterialTheme.typography.bodySmall,
                            color = AppColors.TextSecondary
                        )
                    }
                    if (!optionalLocked) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (showOptional) "收起" else "展开",
                            style = MaterialTheme.typography.labelLarge,
                            color = AppColors.Rose
                        )
                    }
                }
                if (expanded) {
                    Spacer(Modifier.height(6.dp))
                    optionalFiltered.forEachIndexed { index, item ->
                        if (index > 0) HorizontalDivider(color = Color(0xFFF7EFEA), thickness = 1.dp)
                        VaccineItemRow(
                            item = item,
                            today = today,
                            onQuickDone = { openDone(item) },
                            onQuickPlan = { openPlan(item) },
                            onEdit = {}
                        )
                    }
                }
            }
        }

        // 说明
        Text(
            text = "${VaccineProgram.sourceNote}\n\n" +
                "疫苗提醒：每个待接种的剂次会在建议接种日期前 ${settings.vaccineReminderDays} 天和当天 09:00 各通知一次（同一天多剂合并为一条通知）。已接种的剂次不再提醒；修改预约日期后按预约日期提醒。",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 20.dp)
        )
    }

    val currentDraft = draft
    if (currentDraft != null) {
        key(currentDraft) {
            VaccineEditSheet(
                initial = currentDraft,
                onDismiss = { draft = null },
                onSave = { record ->
                    onSave(record)
                    draft = null
                },
                onDelete = if (currentDraft.editing?.id?.let { it != 0L } == true) {
                    { id ->
                        onDelete(id)
                        draft = null
                    }
                } else {
                    null
                }
            )
        }
    }
}

@Composable
private fun VaccineStat(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFFFAF4F0))
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextSecondary,
            maxLines = 1
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = color
        )
    }
}

@Composable
private fun StatusPill(text: String, tone: Tone) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(tone.bg)
            .padding(horizontal = 9.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = tone.content
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VaccineItemRow(
    item: VaccineScheduleItem,
    today: LocalDate,
    onQuickDone: () -> Unit,
    onQuickPlan: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tone = vaccineStatusTone(item.status)
    val record = item.record
    val details = buildList {
        record?.place?.takeIf { it.isNotBlank() }?.let { add("🏥 $it") }
        record?.batchNo?.takeIf { it.isNotBlank() }?.let { add("批号 $it") }
        record?.reaction?.takeIf { it.isNotBlank() }?.let { add("接种后反应：$it") }
        record?.note?.takeIf { it.isNotBlank() }?.let { add("备注：$it") }
    }
    val rowModifier = if (record != null) {
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onEdit)
    } else {
        modifier.fillMaxWidth()
    }

    Column(modifier = rowModifier.padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusPill(text = vaccineBadgeText(item), tone = tone)
            Spacer(Modifier.width(8.dp))
            Text(
                text = item.vaccineName,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = AppColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = item.doseLabel,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = AppColors.TextSecondary
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = vaccineSubtitle(item, today),
            style = MaterialTheme.typography.bodySmall,
            color = if (item.status == VaccineDoseStatus.OVERDUE) Color(0xFFB3261E) else AppColors.TextSecondary
        )
        if (item.custom || item.selfPaid) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = if (item.selfPaid) "自费 · 非免疫规划" else "自定义记录",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.PeachText
            )
        }
        if (details.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = details.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary,
                maxLines = 3
            )
        }
        val planned = record?.status == VaccineStatus.PLANNED
        when {
            item.status == VaccineDoseStatus.DONE -> {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "点击可编辑接种信息",
                    style = MaterialTheme.typography.labelMedium,
                    color = AppColors.TextHint
                )
            }

            planned -> {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MiniAction(text = "✓ 标记已接种", primary = true, onClick = onQuickDone)
                    MiniAction(text = "修改预约 / 编辑", primary = false, onClick = onEdit)
                }
            }

            else -> {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MiniAction(text = "✓ 标记已接种", primary = true, onClick = onQuickDone)
                    MiniAction(text = "预约接种日期", primary = false, onClick = onQuickPlan)
                }
            }
        }
    }
}

@Composable
private fun MiniAction(
    text: String,
    primary: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (primary) AppColors.Rose else Color.White,
        border = if (primary) null else BorderStroke(1.dp, AppColors.CardBorder),
        shadowElevation = 0.dp
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = if (primary) Color.White else AppColors.RoseDark,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun VaccineEditSheet(
    initial: VaccineDraft,
    onDismiss: () -> Unit,
    onSave: (VaccineRecord) -> Unit,
    onDelete: ((Long) -> Unit)?
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val editing = initial.editing
    val editableName = initial.custom

    var name by remember { mutableStateOf(initial.name) }
    var doseLabel by remember { mutableStateOf(initial.doseLabel) }
    var status by remember { mutableStateOf(initial.status) }
    var date by remember { mutableStateOf(initial.date) }
    var place by remember { mutableStateOf(editing?.place ?: "") }
    var batchNo by remember { mutableStateOf(editing?.batchNo ?: "") }
    var reaction by remember { mutableStateOf(editing?.reaction ?: "") }
    var note by remember { mutableStateOf(editing?.note ?: "") }
    var selfPaid by remember { mutableStateOf(initial.selfPaid) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun openDatePicker() {
        DatePickerDialog(
            context,
            { _, year, month, day ->
                date = LocalDate.of(year, month + 1, day)
                error = null
            },
            date.year,
            date.monthValue - 1,
            date.dayOfMonth
        ).apply {
            if (status == VaccineStatus.DONE) datePicker.maxDate = System.currentTimeMillis()
        }.show()
    }

    fun buildRecord(): VaccineRecord = VaccineRecord(
        id = editing?.id ?: 0L,
        uid = editing?.uid ?: "",
        doseKey = editing?.doseKey ?: initial.doseKey,
        name = name.trim(),
        doseLabel = doseLabel.trim().ifBlank { "第1剂" },
        dateEpochDay = date.toEpochDay(),
        status = status,
        place = place.trim().takeIf { it.isNotBlank() },
        batchNo = batchNo.trim().takeIf { it.isNotBlank() },
        reaction = reaction.trim().takeIf { it.isNotBlank() && status == VaccineStatus.DONE },
        note = note.trim().takeIf { it.isNotBlank() },
        selfPaid = selfPaid,
        custom = initial.custom,
        updatedAt = editing?.updatedAt ?: 0L,
        deleted = false
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.White,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = when {
                        editing != null -> "编辑疫苗记录"
                        initial.custom -> "添加自费 / 自定义疫苗"
                        else -> "记录疫苗接种"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    color = AppColors.TextPrimary
                )
                Spacer(Modifier.weight(1f))
                if (editing != null && onDelete != null && editing.id != 0L) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            if (!initial.custom) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = AppColors.RoseLight,
                    border = BorderStroke(1.dp, AppColors.CardBorder),
                    shadowElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
                        Text(
                            text = "💉 $name · $doseLabel",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = AppColors.TextPrimary
                        )
                        if (initial.hint.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = initial.hint,
                                style = MaterialTheme.typography.bodySmall,
                                color = AppColors.TextSecondary
                            )
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(10.dp))
                VaccineFormLabel("疫苗名称")
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(24); error = null },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("疫苗名称") },
                    placeholder = { Text("例如：13价肺炎球菌疫苗") },
                    shape = RoundedCornerShape(16.dp),
                    colors = vaccineFieldColors()
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    VaccineProgram.customNameSuggestions.forEach { suggestion ->
                        VaccineChoiceChip(
                            text = suggestion,
                            selected = name == suggestion
                        ) {
                            name = suggestion
                            error = null
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                VaccineFormLabel("剂次")
                OutlinedTextField(
                    value = doseLabel,
                    onValueChange = { doseLabel = it.take(12) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("剂次 / 针次") },
                    placeholder = { Text("例如：第1剂、加强剂") },
                    shape = RoundedCornerShape(16.dp),
                    colors = vaccineFieldColors()
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    listOf("第1剂", "第2剂", "第3剂", "第4剂", "加强剂").forEach { label ->
                        VaccineChoiceChip(text = label, selected = doseLabel == label) {
                            doseLabel = label
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "自费疫苗（非免疫规划）",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AppColors.TextPrimary
                        )
                        Text(
                            text = "如 13 价肺炎、五联、轮状病毒、手足口、水痘、流感等",
                            style = MaterialTheme.typography.bodySmall,
                            color = AppColors.TextSecondary
                        )
                    }
                    Switch(
                        checked = selfPaid,
                        onCheckedChange = { selfPaid = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = AppColors.Rose,
                            uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = Color(0xFFE5DAD4),
                            uncheckedBorderColor = Color.Transparent
                        )
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            VaccineFormLabel("接种状态")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                VaccineChoiceChip(text = "已接种", selected = status == VaccineStatus.DONE) {
                    status = VaccineStatus.DONE
                    if (date.isAfter(LocalDate.now())) date = LocalDate.now()
                    error = null
                }
                VaccineChoiceChip(text = "仅预约（还没接种）", selected = status == VaccineStatus.PLANNED) {
                    status = VaccineStatus.PLANNED
                    error = null
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (status == VaccineStatus.DONE) {
                    "选择「仅预约」可以先把计划接种的日期记下来，到日期前同样会收到提醒；实际接种后再改成「已接种」。"
                } else {
                    "预约日期会作为提醒依据：到预约日期前若干天和当天 09:00 会收到提醒（提前天数可在设置中调整）。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary
            )

            Spacer(Modifier.height(12.dp))
            VaccineFormLabel(if (status == VaccineStatus.DONE) "接种日期" else "预约日期")
            Surface(
                onClick = { openDatePicker() },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFFFAF4F0),
                border = BorderStroke(1.dp, AppColors.CardBorder),
                shadowElevation = 0.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "点击修改日期",
                            style = MaterialTheme.typography.bodySmall,
                            color = AppColors.TextSecondary
                        )
                        Spacer(Modifier.height(2.dp))
                        val today = LocalDate.now()
                        Text(
                            text = when (date) {
                                today -> "${Fmt.date(date)}（今天）"
                                today.minusDays(1) -> "${Fmt.date(date)}（昨天）"
                                else -> "${Fmt.date(date)} ${Fmt.weekday(date)}"
                            },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = AppColors.TextPrimary
                        )
                    }
                    Text(text = "📅", style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (status == VaccineStatus.DONE) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0L to "今天", 1L to "昨天", 2L to "前天").forEach { (daysAgo, label) ->
                        val target = LocalDate.now().minusDays(daysAgo)
                        VaccineChoiceChip(text = label, selected = date == target) {
                            date = target
                            error = null
                        }
                    }
                }
            }

            if (status == VaccineStatus.DONE) {
                Spacer(Modifier.height(14.dp))
                VaccineFormLabel("接种信息（选填）")
                OutlinedTextField(
                    value = place,
                    onValueChange = { place = it.take(40) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("接种地点 / 门诊") },
                    placeholder = { Text("例如：社区卫生服务中心") },
                    shape = RoundedCornerShape(16.dp),
                    colors = vaccineFieldColors()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = batchNo,
                        onValueChange = { batchNo = it.take(30) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("疫苗批号") },
                        shape = RoundedCornerShape(16.dp),
                        colors = vaccineFieldColors()
                    )
                    OutlinedTextField(
                        value = reaction,
                        onValueChange = { reaction = it.take(40) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("接种后反应") },
                        placeholder = { Text("如无不适可留空") },
                        shape = RoundedCornerShape(16.dp),
                        colors = vaccineFieldColors()
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            VaccineFormLabel("备注（选填）")
            OutlinedTextField(
                value = note,
                onValueChange = { note = it.take(150) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("选填：接种部位、医生建议、下次提醒事项…") },
                minLines = 2,
                maxLines = 3,
                shape = RoundedCornerShape(16.dp),
                colors = vaccineFieldColors()
            )

            error?.let { message ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(Modifier.height(18.dp))
            Button(
                onClick = {
                    val problem = when {
                        editableName && name.isBlank() -> "请填写疫苗名称"
                        status == VaccineStatus.DONE && date.isAfter(LocalDate.now()) -> "接种日期不能晚于今天"
                        else -> null
                    }
                    if (problem != null) {
                        error = problem
                    } else {
                        onSave(buildRecord())
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.Rose,
                    contentColor = Color.White
                )
            ) {
                Text(
                    text = if (editing == null) "保存记录" else "保存修改",
                    style = MaterialTheme.typography.titleMedium
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "接种记录会保存在本机；开启坚果云同步后会与其他设备自动合并。",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextHint,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }

    if (confirmDelete && editing != null && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            shape = RoundedCornerShape(24.dp),
            containerColor = Color.White,
            title = { Text("删除这条疫苗记录？", color = AppColors.TextPrimary) },
            text = {
                Text(
                    text = "删除「${editing.name} ${editing.doseLabel}」后，" +
                        (if (editing.custom) "这条自费 / 自定义疫苗记录将不再显示。" else "该剂次会恢复为按出生日期推算的待接种日程。") +
                        "已开启坚果云同步时，其他设备也会同步这次删除。",
                    color = AppColors.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete(editing.id)
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text("取消", color = AppColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun VaccineFormLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        color = AppColors.TextPrimary,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

@Composable
private fun VaccineChoiceChip(text: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text) },
        shape = RoundedCornerShape(50),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color(0xFFFAF4F0),
            labelColor = AppColors.TextSecondary,
            selectedContainerColor = AppColors.Rose,
            selectedLabelColor = Color.White
        )
    )
}

@Composable
private fun vaccineFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = AppColors.Rose,
    unfocusedBorderColor = AppColors.CardBorder,
    focusedLabelColor = AppColors.Rose,
    cursorColor = AppColors.Rose,
    focusedContainerColor = Color.White,
    unfocusedContainerColor = Color.White
)
