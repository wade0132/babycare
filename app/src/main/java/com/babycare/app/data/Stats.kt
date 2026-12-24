package com.babycare.app.data

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

data class DaySummary(
    val date: LocalDate,
    val milkMl: Int,
    val feedingCount: Int,
    val solidCount: Int,
    val sleepMinutes: Int,
    val avgIntervalMinutes: Int?
)

/** 纯计算的统计逻辑，方便单元测试。 */
object Stats {

    fun dayRange(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Pair<Long, Long> {
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return start to end
    }

    /** 开始时间落在这一天内的记录，按开始时间升序。 */
    fun recordsOnDate(
        records: List<Record>,
        date: LocalDate,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<Record> {
        val (start, end) = dayRange(date, zone)
        return records
            .filter { it.startTime >= start && it.startTime < end }
            .sortedWith(compareBy<Record> { it.startTime }.thenBy { it.id })
    }

    /** 已知奶量：只累加带有 ml 的瓶喂母乳与配方奶。 */
    fun milkTotalMl(records: List<Record>): Int =
        records.filter { it.type.isMilkAmountKnown }.sumOf { it.amountMl ?: 0 }

    fun feedingCount(records: List<Record>): Int = records.count { it.isFeeding }

    fun solidCount(records: List<Record>): Int = records.count { it.type == RecordType.SOLID }

    /** 两次喂养之间的平均间隔（分钟）。不足两次喂养时返回 null。 */
    fun averageIntervalMinutes(records: List<Record>): Int? {
        val times = records.filter { it.isFeeding }.map { it.startTime }.sorted()
        if (times.size < 2) return null
        var total = 0L
        for (i in 1 until times.size) total += (times[i] - times[i - 1]).coerceAtLeast(0L)
        return (total.toDouble() / (times.size - 1) / 60_000.0).roundToInt()
    }

    /** 某一天内的睡眠总分钟数；跨午夜的睡眠会按两天分别切分。 */
    fun sleepMinutesOnDate(
        records: List<Record>,
        date: LocalDate,
        zone: ZoneId = ZoneId.systemDefault()
    ): Int {
        val (dayStart, dayEnd) = dayRange(date, zone)
        var totalMs = 0L
        for (r in records) {
            if (r.type != RecordType.SLEEP || r.endTime == null) continue
            if (r.endTime <= dayStart || r.startTime >= dayEnd) continue
            val overlapStart = maxOf(r.startTime, dayStart)
            val overlapEnd = minOf(r.endTime, dayEnd)
            if (overlapEnd > overlapStart) totalMs += overlapEnd - overlapStart
        }
        return (totalMs / 60_000.0).roundToInt()
    }

    /** 区间内辅食类型的次数分布，按次数从多到少排序。 */
    fun solidTypeCounts(records: List<Record>): List<Pair<String, Int>> {
        val counts = LinkedHashMap<String, Int>()
        records.filter { it.type == RecordType.SOLID }.forEach { r ->
            val key = r.foodType?.takeIf { it.isNotBlank() } ?: "其他"
            counts[key] = (counts[key] ?: 0) + 1
        }
        return counts.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Int>> { it.value }
                    .thenBy { entry -> FOOD_TYPES.indexOf(entry.key).let { if (it < 0) Int.MAX_VALUE else it } }
            )
            .map { it.key to it.value }
    }

    /** 截止到 [endDate]（含）的最近 [days] 天，按日期升序返回。 */
    fun daySummaries(
        records: List<Record>,
        endDate: LocalDate,
        days: Int,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<DaySummary> {
        val n = days.coerceAtLeast(1)
        return (n - 1 downTo 0).map { offset ->
            val date = endDate.minusDays(offset.toLong())
            val dayRecords = recordsOnDate(records, date, zone)
            DaySummary(
                date = date,
                milkMl = milkTotalMl(dayRecords),
                feedingCount = feedingCount(dayRecords),
                solidCount = solidCount(dayRecords),
                sleepMinutes = sleepMinutesOnDate(records, date, zone),
                avgIntervalMinutes = averageIntervalMinutes(dayRecords)
            )
        }
    }

    /** 距离 [now] 最近的一次已发生喂养记录。 */
    fun lastFeedBefore(records: List<Record>, now: Long): Record? =
        records.filter { it.isFeeding && it.startTime <= now }.maxByOrNull { it.startTime }
}

/** 提醒时间的纯计算逻辑。 */
object ReminderLogic {
    const val SNOOZE_MINUTES = 15
    private const val MINUTE_MS = 60_000L

    /**
     * 记录一次喂养后计算下次提醒：
     * 优先在「这次喂养 + 间隔」时提醒；如果该时间已经过去（例如补录了较早的记录），
     * 则从当前时间起算一个完整间隔，避免立刻打扰或反复触发。
     */
    fun nextAfterFeed(feedAt: Long, intervalMin: Int, now: Long): Long {
        val interval = intervalMin.coerceAtLeast(1) * MINUTE_MS
        val candidate = feedAt + interval
        return if (candidate > now) candidate else now + interval
    }

    /**
     * 计算下一次提醒时间：有喂养记录时以最近一次喂养为基准；没有记录时从当前时间起算。
     * 如果基准时间已经过去，同样从当前时间起算一个完整间隔。
     */
    fun nextWhenRescheduled(lastFeedAt: Long?, intervalMin: Int, now: Long): Long {
        val interval = intervalMin.coerceAtLeast(1) * MINUTE_MS
        return if (lastFeedAt != null) nextAfterFeed(lastFeedAt, intervalMin, now) else now + interval
    }

    /** 提醒已经响过（且宝宝还没被记录喂养）时，隔一个完整间隔再提醒。 */
    fun nextAfterAlarm(now: Long, intervalMin: Int): Long =
        now + intervalMin.coerceAtLeast(1) * MINUTE_MS

    /** 点击「稍后提醒」后的下一次提醒时间。 */
    fun nextAfterSnooze(now: Long): Long = now + SNOOZE_MINUTES * MINUTE_MS
}
