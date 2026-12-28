package com.babycare.app.data

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** 疫苗接种记录的状态：已接种（DONE）或仅预约（PLANNED）。 */
enum class VaccineStatus(val label: String) {
    DONE("已接种"),
    PLANNED("已预约")
}

/**
 * 一条疫苗接种记录（纯 Kotlin，可直接用于多端同步）。
 *
 * 日期用 [dateEpochDay]（LocalDate.toEpochDay）保存而不是毫秒时间戳：
 * 接种日期是「日历上的某一天」，这样不同时区的设备同步时不会因为时差偏移一天。
 */
data class VaccineRecord(
    val id: Long = 0L,
    val uid: String = "",
    /** 稳定剂次键：规划内疫苗为 `系列ID#剂次序号`（如 `DTaP#1`），自定义疫苗为 `custom:<uid>`。 */
    val doseKey: String,
    val name: String,
    val doseLabel: String,
    /** 接种日期（DONE）或预约日期（PLANNED）。 */
    val dateEpochDay: Long,
    val status: VaccineStatus,
    val place: String? = null,
    val batchNo: String? = null,
    val reaction: String? = null,
    val note: String? = null,
    val selfPaid: Boolean = false,
    /** 是否用户自行添加的自费/非规划疫苗。 */
    val custom: Boolean = false,
    val updatedAt: Long = 0L,
    val deleted: Boolean = false
) {
    fun localDate(): LocalDate = LocalDate.ofEpochDay(dateEpochDay)

    /** 合并时同时间戳的确定性裁决指纹（与 SyncRecord.contentKey 思路一致）。 */
    fun contentKey(): String = listOf(
        doseKey,
        name,
        doseLabel,
        dateEpochDay.toString(),
        status.name,
        place,
        batchNo,
        reaction,
        note,
        selfPaid.toString(),
        custom.toString(),
        updatedAt.toString(),
        deleted.toString()
    ).joinToString("\u0001") { it ?: "\u0000" }
}

/** 一剂规划内疫苗。 */
data class VaccineDose(
    val key: String,
    val label: String,
    /** 起始月龄（国家免疫规划程序表所列的是最小接种年龄）。 */
    val ageMonths: Int,
    /** 在起始月龄基础上额外顺延的天数（例如乙脑灭活第 2 剂与第 1 剂间隔 7–10 天，这里按 10 天计）。 */
    val extraDays: Int = 0,
    val ageLabel: String
)

/** 一个疫苗系列（同一类疫苗的全部剂次）。 */
data class VaccineSeries(
    val id: String,
    val name: String,
    val shortName: String,
    /** 同组内为互斥的接种程序（如乙脑减毒 / 乙脑灭活），同一时间只按其中一种程序提醒。 */
    val groupId: String,
    /** 同组默认程序（未选择其他程序时按它生成日程与提醒）。 */
    val isDefault: Boolean,
    /** 默认不纳入提醒（例如仅 13 周岁女孩接种的 HPV 疫苗），等用户有记录后再追踪。 */
    val optionalByDefault: Boolean = false,
    val note: String = "",
    val doses: List<VaccineDose>
)

/** 国家免疫规划疫苗儿童免疫程序（2026 年版，2026 年 6 月）。 */
object VaccineProgram {

    val sourceNote: String = "依据《国家免疫规划疫苗儿童免疫程序及说明（2026 年版）》整理；各地接种门诊可能有自费替代疫苗或补种安排，具体以医生建议为准。"

    private data class DoseSeed(
        val label: String,
        val ageMonths: Int,
        val ageLabel: String,
        val extraDays: Int = 0
    )

    private fun series(
        id: String,
        name: String,
        shortName: String,
        note: String,
        seeds: List<DoseSeed>,
        groupId: String = id,
        isDefault: Boolean = true,
        optionalByDefault: Boolean = false
    ): VaccineSeries = VaccineSeries(
        id = id,
        name = name,
        shortName = shortName,
        groupId = groupId,
        isDefault = isDefault,
        optionalByDefault = optionalByDefault,
        note = note,
        doses = seeds.mapIndexed { index, seed ->
            VaccineDose(
                key = "$id#${index + 1}",
                label = seed.label,
                ageMonths = seed.ageMonths,
                extraDays = seed.extraDays,
                ageLabel = seed.ageLabel
            )
        }
    )

    val series: List<VaccineSeries> = listOf(
        series(
            id = "HepB", name = "乙肝疫苗", shortName = "乙肝",
            note = "共 3 剂：出生后 24 小时内、1 月龄、6 月龄",
            seeds = listOf(
                DoseSeed("第1剂", 0, "出生时（24小时内）"),
                DoseSeed("第2剂", 1, "1月龄"),
                DoseSeed("第3剂", 6, "6月龄")
            )
        ),
        series(
            id = "BCG", name = "卡介苗", shortName = "卡介苗",
            note = "出生时接种 1 剂",
            seeds = listOf(DoseSeed("第1剂", 0, "出生时"))
        ),
        series(
            id = "IPV", name = "脊灰灭活疫苗（IPV）", shortName = "脊灰灭活",
            note = "2 月龄、3 月龄各 1 剂",
            seeds = listOf(
                DoseSeed("第1剂", 2, "2月龄"),
                DoseSeed("第2剂", 3, "3月龄")
            )
        ),
        series(
            id = "bOPV", name = "脊灰减毒活疫苗（bOPV）", shortName = "脊灰减毒",
            note = "4 月龄、4 周岁各 1 剂（脊灰程序第 3、4 剂）",
            seeds = listOf(
                DoseSeed("第3剂", 4, "4月龄"),
                DoseSeed("第4剂", 48, "4周岁")
            )
        ),
        series(
            id = "DTaP", name = "百白破疫苗", shortName = "百白破",
            note = "共 5 剂：2、4、6、18 月龄及 6 周岁（2026 年版调整为 2 月龄起始）",
            seeds = listOf(
                DoseSeed("第1剂", 2, "2月龄"),
                DoseSeed("第2剂", 4, "4月龄"),
                DoseSeed("第3剂", 6, "6月龄"),
                DoseSeed("第4剂", 18, "18月龄"),
                DoseSeed("第5剂", 72, "6周岁")
            )
        ),
        series(
            id = "MMR", name = "麻腮风疫苗", shortName = "麻腮风",
            note = "8 月龄、18 月龄各 1 剂",
            seeds = listOf(
                DoseSeed("第1剂", 8, "8月龄"),
                DoseSeed("第2剂", 18, "18月龄")
            )
        ),
        series(
            id = "JE-L", name = "乙脑减毒活疫苗", shortName = "乙脑减毒",
            groupId = "JE", isDefault = true,
            note = "与乙脑灭活疫苗二选一：8 月龄、2 周岁各 1 剂",
            seeds = listOf(
                DoseSeed("第1剂", 8, "8月龄"),
                DoseSeed("第2剂", 24, "2周岁")
            )
        ),
        series(
            id = "JE-I", name = "乙脑灭活疫苗", shortName = "乙脑灭活",
            groupId = "JE", isDefault = false,
            note = "与乙脑减毒活疫苗二选一：共 4 剂，8 月龄 2 剂（间隔 7–10 天）、2 周岁、6 周岁",
            seeds = listOf(
                DoseSeed("第1剂", 8, "8月龄"),
                DoseSeed("第2剂", 8, "8月龄（第1剂后7–10天）", extraDays = 10),
                DoseSeed("第3剂", 24, "2周岁"),
                DoseSeed("第4剂", 72, "6周岁")
            )
        ),
        series(
            id = "MPSV-A", name = "A群流脑多糖疫苗", shortName = "A群流脑",
            note = "6 月龄、9 月龄各 1 剂",
            seeds = listOf(
                DoseSeed("第1剂", 6, "6月龄"),
                DoseSeed("第2剂", 9, "9月龄")
            )
        ),
        series(
            id = "MPSV-AC", name = "A群C群流脑多糖疫苗", shortName = "A+C群流脑",
            note = "3 周岁、6 周岁各 1 剂",
            seeds = listOf(
                DoseSeed("第1剂", 36, "3周岁"),
                DoseSeed("第2剂", 72, "6周岁")
            )
        ),
        series(
            id = "HepA-L", name = "甲肝减毒活疫苗", shortName = "甲肝减毒",
            groupId = "HepA", isDefault = true,
            note = "与甲肝灭活疫苗二选一：18 月龄接种 1 剂",
            seeds = listOf(DoseSeed("第1剂", 18, "18月龄"))
        ),
        series(
            id = "HepA-I", name = "甲肝灭活疫苗", shortName = "甲肝灭活",
            groupId = "HepA", isDefault = false,
            note = "与甲肝减毒活疫苗二选一：18 月龄、2 周岁各 1 剂",
            seeds = listOf(
                DoseSeed("第1剂", 18, "18月龄"),
                DoseSeed("第2剂", 24, "2周岁")
            )
        ),
        series(
            id = "2vHPV", name = "双价HPV疫苗（13岁女孩）", shortName = "HPV(13岁女孩)",
            optionalByDefault = true,
            note = "国家免疫规划：13 周岁女孩共 2 剂，间隔 6 个月；有接种或预约记录后会自动纳入提醒",
            seeds = listOf(
                DoseSeed("第1剂", 156, "13周岁"),
                DoseSeed("第2剂", 162, "13周岁6个月（间隔6个月）")
            )
        )
    )

    private val seriesIndex: Map<String, VaccineSeries> = series.associateBy { it.id }
    private val doseKeys: Set<String> = series.flatMap { s -> s.doses.map { it.key } }.toSet()

    fun seriesById(id: String): VaccineSeries? = seriesIndex[id]

    fun isProgramDoseKey(key: String): Boolean = key in doseKeys

    /** 按出生日期计算某剂次的国家免疫规划建议接种日期（最小起始年龄）。 */
    fun dueDate(birthDate: LocalDate, dose: VaccineDose): LocalDate =
        birthDate.plusMonths(dose.ageMonths.toLong()).plusDays(dose.extraDays.toLong())

    /** 自费 / 非免疫规划常见疫苗名称建议（仅用于快速填入名称，不生成固定程序）。 */
    val customNameSuggestions: List<String> = listOf(
        "13价肺炎球菌疫苗",
        "五联疫苗",
        "五价轮状病毒疫苗",
        "手足口（EV71）疫苗",
        "水痘疫苗",
        "流感疫苗",
        "Hib疫苗",
        "23价肺炎球菌疫苗"
    )
}

enum class VaccineDoseStatus(val label: String) {
    DONE("已接种"),
    OVERDUE("已逾期"),
    DUE_TODAY("今天接种"),
    DUE_SOON("即将到期"),
    UPCOMING("待接种"),
    OPTIONAL("可选")
}

/** 界面展示的一剂疫苗日程（规划内某剂，或一条自定义疫苗记录）。 */
data class VaccineScheduleItem(
    val doseKey: String,
    val seriesId: String,
    val groupId: String,
    val vaccineName: String,
    val doseLabel: String,
    /** 规划程序的月龄文案，如「2月龄」；自定义疫苗为「自费/自定义」。 */
    val ageLabel: String,
    /** 实际用于判断状态的日期：有预约时取预约日期，已接种时取实际接种日期，否则按出生日期计算。 */
    val dueDate: LocalDate,
    val status: VaccineDoseStatus,
    val record: VaccineRecord?,
    val selfPaid: Boolean,
    val custom: Boolean,
    val note: String
) {
    val isDone: Boolean get() = status == VaccineDoseStatus.DONE
    val isPending: Boolean get() = !isDone && status != VaccineDoseStatus.OPTIONAL
    val isPlanned: Boolean get() = record?.status == VaccineStatus.PLANNED
}

data class VaccineSchedule(
    /** 当前需要追踪的规划内剂次 + 全部自定义疫苗记录。 */
    val items: List<VaccineScheduleItem>,
    /** 可选的替代程序（如未选择的乙脑灭活 / 甲肝灭活）以及尚未启用的可选疫苗（如 HPV）。 */
    val optionalItems: List<VaccineScheduleItem>
) {
    val pending: List<VaccineScheduleItem> get() = items.filter { it.isPending }
    val done: List<VaccineScheduleItem> get() = items.filter { it.isDone }
    val overdue: List<VaccineScheduleItem> get() = items.filter { it.status == VaccineDoseStatus.OVERDUE }
    val dueSoon: List<VaccineScheduleItem> get() =
        items.filter { it.status == VaccineDoseStatus.DUE_TODAY || it.status == VaccineDoseStatus.DUE_SOON }
}

/** 疫苗页的筛选类别：全部 / 待接种（规划内未完成）/ 未接种（含可选程序）/ 已接种 / 可选程序。 */
enum class VaccineFilter(val label: String) {
    ALL("全部"),
    PENDING("待接种"),
    NOT_DONE("未接种"),
    DONE("已接种"),
    OPTIONAL("可选程序")
}

/** 疫苗名称搜索与状态筛选的纯逻辑（供界面与 JVM 单元测试共用）。 */
object VaccineQuery {

    /**
     * 按关键词搜索疫苗名称（同时匹配剂次标签，如「百白破 第1剂」）。
     * 不区分大小写、忽略首尾空格；多个空格分隔的关键词需全部命中；空关键词匹配所有条目。
     */
    fun matchesName(item: VaccineScheduleItem, query: String): Boolean {
        val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return true
        val haystack = "${item.vaccineName} ${item.doseLabel}".lowercase()
        return tokens.all { haystack.contains(it) }
    }

    /** 过滤主日程条目（全部 / 待接种 / 未接种 / 已接种）；「可选程序」筛选下主日程为空。 */
    fun filterMain(items: List<VaccineScheduleItem>, filter: VaccineFilter, query: String): List<VaccineScheduleItem> =
        items.filter { item ->
            matchesName(item, query) && when (filter) {
                VaccineFilter.ALL -> true
                VaccineFilter.PENDING, VaccineFilter.NOT_DONE -> item.isPending
                VaccineFilter.DONE -> item.isDone
                VaccineFilter.OPTIONAL -> false
            }
        }

    /** 过滤可选程序条目：仅在「全部 / 未接种 / 可选程序」筛选下展示。 */
    fun filterOptional(
        optionalItems: List<VaccineScheduleItem>,
        filter: VaccineFilter,
        query: String
    ): List<VaccineScheduleItem> = optionalItems.filter { item ->
        matchesName(item, query) && when (filter) {
            VaccineFilter.ALL, VaccineFilter.NOT_DONE, VaccineFilter.OPTIONAL -> true
            VaccineFilter.PENDING, VaccineFilter.DONE -> false
        }
    }
}

/** 疫苗接种日程的纯逻辑计算（不依赖 Android，可在 JVM 单元测试中验证）。 */
object VaccineLogic {

    /** 「即将到期」窗口：距离接种日期 14 天内。 */
    const val DUE_SOON_DAYS = 14L

    fun pendingStatus(dueDate: LocalDate, today: LocalDate): VaccineDoseStatus {
        val days = ChronoUnit.DAYS.between(today, dueDate)
        return when {
            days < 0L -> VaccineDoseStatus.OVERDUE
            days == 0L -> VaccineDoseStatus.DUE_TODAY
            days <= DUE_SOON_DAYS -> VaccineDoseStatus.DUE_SOON
            else -> VaccineDoseStatus.UPCOMING
        }
    }

    /** 同一天可能有多个剂次记录：优先取最新的已接种记录，其次取最新的预约记录。 */
    fun preferredRecord(records: List<VaccineRecord>, doseKey: String): VaccineRecord? {
        val active = records.filter { !it.deleted && it.doseKey == doseKey }
        if (active.isEmpty()) return null
        return active.filter { it.status == VaccineStatus.DONE }.maxByOrNull { it.updatedAt }
            ?: active.filter { it.status == VaccineStatus.PLANNED }.maxByOrNull { it.updatedAt }
    }

    /**
     * 根据出生日期、接种记录生成完整疫苗日程。
     *
     * - 互斥程序（乙脑减毒/灭活、甲肝减毒/灭活）：有记录的那套程序进入主日程；完全没记录时按默认程序
     *   （减毒活疫苗）生成日程并把另一套放进「可选程序」。两套都有记录时两套都保留显示，不丢任何记录。
     * - 2vHPV 默认只放在可选程序，有接种/预约记录后自动纳入主日程与提醒。
     * - 自定义疫苗的每条未删除记录都直接成为一剂日程。
     */
    fun buildSchedule(
        records: List<VaccineRecord>,
        birthDate: LocalDate?,
        today: LocalDate
    ): VaccineSchedule {
        val active = records.filter { !it.deleted }
        val main = ArrayList<VaccineScheduleItem>()
        val optional = ArrayList<VaccineScheduleItem>()

        fun recordsFor(seriesId: String) = active.filter { it.doseKey.startsWith("$seriesId#") }

        for ((_, group) in VaccineProgram.series.groupBy { it.groupId }) {
            val withRecords = group.filter { recordsFor(it.id).isNotEmpty() }
            val visible = if (withRecords.isNotEmpty()) withRecords else group.filter { it.isDefault }
            for (s in group) {
                val shown = s in visible
                val tracked = !s.optionalByDefault || recordsFor(s.id).isNotEmpty()
                for (dose in s.doses) {
                    val preferred = preferredRecord(active, dose.key)
                    val computedDue = birthDate?.let { VaccineProgram.dueDate(it, dose) }
                    if (!shown || !tracked) {
                        if (computedDue != null) {
                            optional.add(
                                VaccineScheduleItem(
                                    doseKey = dose.key,
                                    seriesId = s.id,
                                    groupId = s.groupId,
                                    vaccineName = s.name,
                                    doseLabel = dose.label,
                                    ageLabel = dose.ageLabel,
                                    dueDate = computedDue,
                                    status = VaccineDoseStatus.OPTIONAL,
                                    record = null,
                                    selfPaid = false,
                                    custom = false,
                                    note = s.note
                                )
                            )
                        }
                        continue
                    }
                    if (computedDue == null && preferred == null) continue
                    val dueDate = preferred?.localDate() ?: computedDue!!
                    val status = when {
                        preferred?.status == VaccineStatus.DONE -> VaccineDoseStatus.DONE
                        else -> pendingStatus(dueDate, today)
                    }
                    main.add(
                        VaccineScheduleItem(
                            doseKey = dose.key,
                            seriesId = s.id,
                            groupId = s.groupId,
                            vaccineName = s.name,
                            doseLabel = dose.label,
                            ageLabel = dose.ageLabel,
                            dueDate = dueDate,
                            status = status,
                            record = preferred,
                            selfPaid = false,
                            custom = false,
                            note = s.note
                        )
                    )
                }
            }
        }

        // 自定义疫苗（或未来版本带来的非规划剂次）：每条有效记录独立展示。
        for (rec in active.filter { it.custom || !VaccineProgram.isProgramDoseKey(it.doseKey) }) {
            val date = rec.localDate()
            main.add(
                VaccineScheduleItem(
                    doseKey = rec.doseKey,
                    seriesId = "custom",
                    groupId = "custom",
                    vaccineName = rec.name,
                    doseLabel = rec.doseLabel,
                    ageLabel = if (rec.selfPaid) "自费/自定义" else "自定义",
                    dueDate = date,
                    status = if (rec.status == VaccineStatus.DONE) VaccineDoseStatus.DONE else pendingStatus(date, today),
                    record = rec,
                    selfPaid = rec.selfPaid,
                    custom = true,
                    note = rec.note.orEmpty()
                )
            )
        }

        val pendingSorted = main.filter { it.status != VaccineDoseStatus.DONE }
            .sortedWith(compareBy<VaccineScheduleItem> { it.dueDate }.thenBy { it.doseKey })
        val doneSorted = main.filter { it.status == VaccineDoseStatus.DONE }
            .sortedWith(compareByDescending<VaccineScheduleItem> { it.dueDate }.thenBy { it.doseKey })
        return VaccineSchedule(
            items = pendingSorted + doneSorted,
            optionalItems = optional.sortedWith(compareBy<VaccineScheduleItem> { it.seriesId }.thenBy { it.doseKey })
        )
    }

    /**
     * 给界面/提醒用的一句话摘要：优先显示逾期数量，其次 14 天内到期的剂次，否则显示下一剂。
     * 没有出生日期且没有自定义记录时返回 null。
     */
    fun summaryText(schedule: VaccineSchedule, today: LocalDate): String? {
        val overdue = schedule.overdue
        if (overdue.isNotEmpty()) {
            return "有 ${overdue.size} 剂疫苗已超过建议接种日期"
        }
        val next = schedule.pending.firstOrNull() ?: return if (schedule.done.isNotEmpty()) "国家免疫规划疫苗已全部完成接种" else null
        val days = ChronoUnit.DAYS.between(today, next.dueDate)
        val whenText = when {
            days == 0L -> "今天"
            days > 0L -> "$days 天后（${next.dueDate.monthValue}月${next.dueDate.dayOfMonth}日）"
            else -> "${-days} 天前"
        }
        return "下一剂：${next.vaccineName}${next.doseLabel} · $whenText"
    }
}

enum class VaccineReminderKind { ADVANCE, DUE_DAY }

data class VaccineReminderEntry(
    val doseKey: String,
    val vaccineName: String,
    val doseLabel: String,
    val dueDate: LocalDate,
    val kind: VaccineReminderKind
)

/** 同一触发时刻需要提醒的所有剂次（例如 2 月龄同一天要打乙肝、脊灰灭活、百白破）。 */
data class VaccineReminderEvent(
    val triggerAt: Long,
    val entries: List<VaccineReminderEntry>
)

/** 疫苗提醒时间的纯逻辑：提前 N 天 + 当天，均在当地时间 09:00 触发；只提醒待接种且正在追踪的剂次。 */
object VaccineReminderLogic {

    private const val REMINDER_HOUR = 9

    fun upcomingReminders(
        schedule: VaccineSchedule,
        now: Long,
        aheadDays: Int,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<VaccineReminderEvent> {
        val daysAhead = aheadDays.coerceAtLeast(1)
        val grouped = HashMap<Long, MutableList<VaccineReminderEntry>>()

        fun addIfFuture(triggerAt: Long, entry: VaccineReminderEntry) {
            if (triggerAt > now) grouped.getOrPut(triggerAt) { ArrayList() }.add(entry)
        }

        for (item in schedule.items) {
            if (!item.isPending) continue
            val due = item.dueDate
            val advanceDate = due.minusDays(daysAhead.toLong())
            val advanceAt = advanceDate.atTime(LocalTime.of(REMINDER_HOUR, 0))
                .atZone(zone).toInstant().toEpochMilli()
            val dueAt = due.atTime(LocalTime.of(REMINDER_HOUR, 0))
                .atZone(zone).toInstant().toEpochMilli()
            if (advanceDate.isBefore(due)) {
                addIfFuture(
                    advanceAt,
                    VaccineReminderEntry(item.doseKey, item.vaccineName, item.doseLabel, due, VaccineReminderKind.ADVANCE)
                )
            }
            addIfFuture(
                dueAt,
                VaccineReminderEntry(item.doseKey, item.vaccineName, item.doseLabel, due, VaccineReminderKind.DUE_DAY)
            )
        }

        return grouped.entries
            .sortedBy { it.key }
            .map { (triggerAt, entries) ->
                VaccineReminderEvent(
                    triggerAt = triggerAt,
                    entries = entries.sortedWith(compareBy<VaccineReminderEntry> { it.dueDate }.thenBy { it.doseKey })
                )
            }
    }

    fun nextReminder(
        schedule: VaccineSchedule,
        now: Long,
        aheadDays: Int,
        zone: ZoneId = ZoneId.systemDefault()
    ): VaccineReminderEvent? = upcomingReminders(schedule, now, aheadDays, zone).firstOrNull()
}
