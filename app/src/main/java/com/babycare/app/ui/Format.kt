package com.babycare.app.ui

import com.babycare.app.data.Record
import com.babycare.app.data.RecordType
import com.babycare.app.data.TimeText
import com.babycare.app.data.sleepMinutes
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Period
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 界面上的时间与文案格式化。 */
object Fmt {
    private val zone: ZoneId get() = ZoneId.systemDefault()
    private val dateTimeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    fun time(ms: Long): String =
        Instant.ofEpochMilli(ms).atZone(zone).toLocalTime().format(timeFmt)

    fun date(date: LocalDate): String = date.format(dateTimeFmt)

    /** 「2026-12-25 03:20」样式的完整时间，用于同步状态等。 */
    fun dateTime(ms: Long): String =
        Instant.ofEpochMilli(ms).atZone(zone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))

    fun dateShort(date: LocalDate): String = "${date.monthValue}月${date.dayOfMonth}日"

    fun weekday(date: LocalDate): String = when (date.dayOfWeek) {
        DayOfWeek.MONDAY -> "周一"
        DayOfWeek.TUESDAY -> "周二"
        DayOfWeek.WEDNESDAY -> "周三"
        DayOfWeek.THURSDAY -> "周四"
        DayOfWeek.FRIDAY -> "周五"
        DayOfWeek.SATURDAY -> "周六"
        DayOfWeek.SUNDAY -> "周日"
    }

    /** 「今天」「昨天」「12月23日」。 */
    fun dateTitle(date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
        today -> "今天"
        today.minusDays(1) -> "昨天"
        else -> dateShort(date)
    }

    fun localDate(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    fun localTime(ms: Long): Pair<Int, Int> {
        val t = Instant.ofEpochMilli(ms).atZone(zone).toLocalTime()
        return t.hour to t.minute
    }

    fun combine(date: LocalDate, hour: Int, minute: Int): Long =
        LocalDateTime.of(date, java.time.LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59)))
            .atZone(zone).toInstant().toEpochMilli()

    /** 从现在回看已过多久：「刚刚」「5分钟」「1小时1分」「2天3小时」。 */
    fun elapsedSince(ms: Long, now: Long): String {
        val diff = now - ms
        if (diff < 60_000L) return "刚刚"
        val totalMinutes = diff / 60_000L
        if (totalMinutes < 60) return "${totalMinutes}分钟"
        val totalHours = totalMinutes / 60
        if (totalHours < 24) {
            val mins = totalMinutes % 60
            return if (mins > 0) "${totalHours}小时${mins}分" else "${totalHours}小时"
        }
        val days = totalHours / 24
        val hours = totalHours % 24
        return if (hours > 0) "${days}天${hours}小时" else "${days}天"
    }

    /** 从现在看还有多久：「不到 1 分钟」「约 1小时20分后」「已到时间」。 */
    fun untilText(target: Long, now: Long): String {
        val diff = target - now
        if (diff <= 0L) return "已到时间"
        val mins = diff / 60_000L
        if (mins < 1) return "不到 1 分钟后"
        if (mins < 60) return "约 ${mins} 分钟后"
        val hours = mins / 60
        val rem = mins % 60
        return if (rem > 0) "约 ${hours}小时${rem}分后" else "约 ${hours} 小时后"
    }

    /** 下次提醒的日期 + 时间：「今天 17:30」「明天 08:00」「12月25日 09:00」。 */
    fun reminderTimeLabel(target: Long, now: Long): String {
        val date = localDate(target)
        val today = localDate(now)
        val day = when (date) {
            today -> "今天"
            today.plusDays(1) -> "明天"
            else -> dateShort(date)
        }
        return "$day ${time(target)}"
    }

    /** 宝宝年龄：不满一个月显示天数，不满一岁显示月+天，满一岁显示岁+月。 */
    fun ageText(birth: LocalDate, today: LocalDate = LocalDate.now()): String {
        if (birth.isAfter(today)) return ""
        val period = Period.between(birth, today)
        return when {
            period.years > 0 -> if (period.months > 0) "${period.years}岁${period.months}个月" else "${period.years}岁"
            period.months > 0 -> if (period.days > 0) "${period.months}个月${period.days}天" else "${period.months}个月"
            else -> "${period.days}天"
        }
    }

    fun parseDate(text: String): LocalDate? =
        try {
            if (text.isBlank()) null else LocalDate.parse(text)
        } catch (_: Exception) {
            null
        }

    /** 记录标题，如「母乳瓶喂」。 */
    fun recordTitle(r: Record): String = r.type.label

    /** 记录详情，如「110 ml」「米粉 · 南瓜泥」「1小时30分（22:00 - 23:30）」。 */
    fun recordDetail(r: Record): String = when (r.type) {
        RecordType.BREAST -> listOfNotNull(
            r.durationMin?.takeIf { it > 0 }?.let { "$it 分钟" },
            r.subtype?.takeIf { it.isNotBlank() }
        ).joinToString(" · ").ifBlank { "母乳亲喂" }

        RecordType.BOTTLE_BREAST, RecordType.FORMULA ->
            r.amountMl?.let { "$it ml" } ?: "未填写奶量"

        RecordType.SOLID -> listOfNotNull(
            r.foodType?.takeIf { it.isNotBlank() },
            r.foodName?.takeIf { it.isNotBlank() }
        ).joinToString(" · ").ifBlank { "辅食" }

        RecordType.SLEEP -> {
            val range = if (r.endTime != null) "${time(r.startTime)} - ${time(r.endTime)}" else ""
            val duration = if (r.endTime != null) TimeText.durationFromMinutes(r.sleepMinutes().toLong()) else ""
            listOf(range, duration).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "睡眠" }
        }

        RecordType.DIAPER -> r.subtype?.takeIf { it.isNotBlank() } ?: "尿布"
        RecordType.BATH -> "洗香香"
        RecordType.GROWTH -> listOfNotNull(
            r.weightKg?.let { "体重 ${trimNumber(it)}kg" },
            r.heightCm?.let { "身高 ${trimNumber(it)}cm" }
        ).joinToString(" · ").ifBlank { "测量" }
        RecordType.NOTE -> r.note?.takeIf { it.isNotBlank() } ?: "随记"
    }

    fun trimNumber(v: Double): String =
        if (v == v.toLong().toDouble()) v.toLong().toString() else String.format("%.1f", v)
}
