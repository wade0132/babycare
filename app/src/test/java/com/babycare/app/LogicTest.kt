package com.babycare.app

import com.babycare.app.data.Record
import com.babycare.app.data.RecordType
import com.babycare.app.data.ReminderLogic
import com.babycare.app.data.Stats
import com.babycare.app.data.TimeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LogicTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun at(date: String, hour: Int, minute: Int = 0): Long =
        LocalDate.parse(date).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun milk(id: Long, date: String, hour: Int, minute: Int, ml: Int, type: RecordType = RecordType.FORMULA) =
        Record(id = id, type = type, startTime = at(date, hour, minute), amountMl = ml)

    @Test
    fun nextAfterFeed_usesFeedTimeWhenInFuture() {
        val feed = at("2026-12-23", 10, 0)
        val now = at("2026-12-23", 10, 30)
        // 10:00 + 3h = 13:00，仍在未来
        assertEquals(at("2026-12-23", 13, 0), ReminderLogic.nextAfterFeed(feed, 180, now))
    }

    @Test
    fun nextAfterFeed_countsFromNowWhenOverdue() {
        val feed = at("2026-12-23", 6, 0)
        val now = at("2026-12-23", 10, 0)
        // 已超过 3 小时间隔：从当前时间起算完整间隔
        assertEquals(at("2026-12-23", 13, 0), ReminderLogic.nextAfterFeed(feed, 180, now))
    }

    @Test
    fun nextWhenRescheduled_withoutFeedingUsesNow() {
        val now = at("2026-12-23", 9, 15)
        assertEquals(at("2026-12-23", 11, 15), ReminderLogic.nextWhenRescheduled(null, 120, now))
    }

    @Test
    fun nextAfterAlarm_addsInterval() {
        val now = at("2026-12-23", 13, 0)
        assertEquals(at("2026-12-23", 15, 30), ReminderLogic.nextAfterAlarm(now, 150))
    }

    @Test
    fun snooze_isFifteenMinutes() {
        val now = at("2026-12-23", 13, 0)
        assertEquals(at("2026-12-23", 13, 15), ReminderLogic.nextAfterSnooze(now))
    }

    @Test
    fun milkTotal_onlyCountsKnownBottleAndFormula() {
        val records = listOf(
            milk(1, "2026-12-23", 8, 0, 120, RecordType.BOTTLE_BREAST),
            milk(2, "2026-12-23", 11, 0, 150, RecordType.FORMULA),
            Record(3, RecordType.BREAST, at("2026-12-23", 9, 0), durationMin = 20),
            Record(4, RecordType.SOLID, at("2026-12-23", 12, 0), foodType = "米粉"),
            Record(5, RecordType.FORMULA, at("2026-12-24", 0, 10), amountMl = 90)
        )
        val day = Stats.recordsOnDate(records, LocalDate.parse("2026-12-23"), zone)
        assertEquals(270, Stats.milkTotalMl(day))
        assertEquals(4, Stats.feedingCount(day))
        assertEquals(1, Stats.solidCount(day))
    }

    @Test
    fun averageInterval_betweenFeedings() {
        val records = listOf(
            Record(1, RecordType.FORMULA, at("2026-12-23", 8, 0), amountMl = 100),
            Record(2, RecordType.FORMULA, at("2026-12-23", 11, 0), amountMl = 100),
            Record(3, RecordType.SOLID, at("2026-12-23", 14, 0), foodType = "米粉"),
            Record(4, RecordType.SLEEP, at("2026-12-23", 15, 0), endTime = at("2026-12-23", 16, 0))
        )
        // 8:00 -> 11:00 -> 14:00，共两段 180 分钟
        assertEquals(180, Stats.averageIntervalMinutes(records))
        assertNull(Stats.averageIntervalMinutes(records.take(1)))
    }

    @Test
    fun sleepMinutes_splitAcrossMidnight() {
        val records = listOf(
            Record(
                id = 1,
                type = RecordType.SLEEP,
                startTime = at("2026-12-22", 23, 0),
                endTime = at("2026-12-23", 1, 30)
            ),
            Record(
                id = 2,
                type = RecordType.SLEEP,
                startTime = at("2026-12-23", 13, 0),
                endTime = at("2026-12-23", 14, 30)
            )
        )
        assertEquals(180, Stats.sleepMinutesOnDate(records, LocalDate.parse("2026-12-23"), zone))
        assertEquals(60, Stats.sleepMinutesOnDate(records, LocalDate.parse("2026-12-22"), zone))
        assertEquals(0, Stats.sleepMinutesOnDate(records, LocalDate.parse("2026-12-24"), zone))
    }

    @Test
    fun solidTypeCounts_sortedByCountThenFixedOrder() {
        val records = listOf(
            Record(1, RecordType.SOLID, at("2026-12-20", 12, 0), foodType = "水果"),
            Record(2, RecordType.SOLID, at("2026-12-21", 12, 0), foodType = "米粉"),
            Record(3, RecordType.SOLID, at("2026-12-22", 12, 0), foodType = "水果"),
            Record(4, RecordType.SOLID, at("2026-12-22", 18, 0), foodType = "蔬菜"),
            Record(5, RecordType.SOLID, at("2026-12-23", 12, 0), foodType = "米粉"),
            Record(6, RecordType.FORMULA, at("2026-12-23", 9, 0), amountMl = 100)
        )
        val counts = Stats.solidTypeCounts(records)
        assertEquals(listOf("米粉" to 2, "水果" to 2, "蔬菜" to 1), counts)
    }

    @Test
    fun daySummaries_returnsRequestedDaysInOrder() {
        val today = LocalDate.parse("2026-12-23")
        val records = listOf(
            milk(1, "2026-12-23", 9, 0, 120),
            milk(2, "2026-12-23", 12, 0, 100, RecordType.BOTTLE_BREAST),
            Record(3, RecordType.SLEEP, at("2026-12-23", 1, 0), endTime = at("2026-12-23", 3, 0)),
            milk(4, "2026-12-17", 9, 0, 80)
        )
        val summaries = Stats.daySummaries(records, today, 7, zone)
        assertEquals(7, summaries.size)
        assertEquals(LocalDate.parse("2026-12-17"), summaries.first().date)
        assertEquals(today, summaries.last().date)
        assertEquals(80, summaries.first().milkMl)
        assertEquals(220, summaries.last().milkMl)
        assertEquals(120, summaries.last().sleepMinutes)
        assertEquals(2, summaries.last().feedingCount)
        assertEquals(0, summaries[1].feedingCount)
    }

    @Test
    fun lastFeedBefore_ignoresFutureAndNonFeeding() {
        val now = at("2026-12-23", 12, 0)
        val records = listOf(
            Record(1, RecordType.FORMULA, at("2026-12-23", 9, 0), amountMl = 100),
            Record(2, RecordType.SLEEP, at("2026-12-23", 10, 0), endTime = at("2026-12-23", 11, 0)),
            Record(3, RecordType.SOLID, at("2026-12-23", 11, 30), foodType = "米粉"),
            Record(4, RecordType.FORMULA, at("2026-12-23", 13, 0), amountMl = 100)
        )
        assertEquals(3L, Stats.lastFeedBefore(records, now)?.id)
        // 只有睡眠记录时没有「上次喂养」
        assertNull(Stats.lastFeedBefore(listOf(records[1]), now))
    }

    @Test
    fun timeText_formatsDurations() {
        assertEquals("45分钟", TimeText.durationFromMinutes(45))
        assertEquals("1小时", TimeText.durationFromMinutes(60))
        assertEquals("1小时1分", TimeText.durationFromMinutes(61))
        assertEquals("2小时47分", TimeText.durationFromMinutes(167))
        assertEquals("1天3小时", TimeText.durationFromMinutes(27 * 60))
        assertTrue(TimeText.signed(0, "ml") == "持平")
    }
}
