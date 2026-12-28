package com.babycare.app

import com.babycare.app.data.VaccineDoseStatus
import com.babycare.app.data.VaccineFilter
import com.babycare.app.data.VaccineLogic
import com.babycare.app.data.VaccineProgram
import com.babycare.app.data.VaccineQuery
import com.babycare.app.data.VaccineRecord
import com.babycare.app.data.VaccineReminderKind
import com.babycare.app.data.VaccineReminderLogic
import com.babycare.app.data.VaccineStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class VaccineTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val birth: LocalDate = LocalDate.of(2026, 1, 15)

    private fun due(seriesId: String, doseIndex: Int): LocalDate {
        val series = VaccineProgram.seriesById(seriesId)
        assertNotNull("未知疫苗系列 $seriesId", series)
        return VaccineProgram.dueDate(birth, series!!.doses[doseIndex])
    }

    private fun rec(
        uid: String,
        doseKey: String,
        name: String,
        doseLabel: String = "第1剂",
        date: LocalDate = LocalDate.of(2026, 3, 15),
        status: VaccineStatus = VaccineStatus.DONE,
        updatedAt: Long = 100L,
        deleted: Boolean = false,
        selfPaid: Boolean = false,
        custom: Boolean = false,
        note: String? = null
    ) = VaccineRecord(
        uid = uid,
        doseKey = doseKey,
        name = name,
        doseLabel = doseLabel,
        dateEpochDay = date.toEpochDay(),
        status = status,
        note = note,
        selfPaid = selfPaid,
        custom = custom,
        updatedAt = updatedAt,
        deleted = deleted
    )

    private fun ms(year: Int, month: Int, day: Int, hour: Int = 9, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    // ------------------------------------------------------------------ 2026 版免疫程序

    @Test
    fun program_matches2026NationalImmunizationSchedule() {
        assertEquals(
            listOf(
                "HepB", "BCG", "IPV", "bOPV", "DTaP", "MMR", "JE-L", "JE-I",
                "MPSV-A", "MPSV-AC", "HepA-L", "HepA-I", "2vHPV"
            ),
            VaccineProgram.series.map { it.id }
        )

        // 乙肝：出生、1 月龄、6 月龄（3 剂）
        assertEquals(listOf(0, 1, 6), VaccineProgram.seriesById("HepB")!!.doses.map { it.ageMonths })
        assertEquals(LocalDate.of(2026, 1, 15), due("HepB", 0))
        assertEquals(LocalDate.of(2026, 2, 15), due("HepB", 1))
        assertEquals(LocalDate.of(2026, 7, 15), due("HepB", 2))

        // 卡介苗：出生 1 剂
        assertEquals(listOf(0), VaccineProgram.seriesById("BCG")!!.doses.map { it.ageMonths })
        assertEquals(LocalDate.of(2026, 1, 15), due("BCG", 0))

        // 脊灰：IPV 2、3 月龄；bOPV 4 月龄、4 周岁（第 3、4 剂）
        assertEquals(listOf(2, 3), VaccineProgram.seriesById("IPV")!!.doses.map { it.ageMonths })
        assertEquals(listOf(4, 48), VaccineProgram.seriesById("bOPV")!!.doses.map { it.ageMonths })
        assertEquals(LocalDate.of(2026, 3, 15), due("IPV", 0))
        assertEquals(LocalDate.of(2026, 4, 15), due("IPV", 1))
        assertEquals(LocalDate.of(2026, 5, 15), due("bOPV", 0))

        // 百白破：2026 年版为 2、4、6、18 月龄及 6 周岁共 5 剂（不再是 3/4/5 月龄）
        assertEquals(listOf(2, 4, 6, 18, 72), VaccineProgram.seriesById("DTaP")!!.doses.map { it.ageMonths })
        assertEquals(5, VaccineProgram.seriesById("DTaP")!!.doses.size)
        assertEquals(LocalDate.of(2026, 3, 15), due("DTaP", 0))
        assertEquals(LocalDate.of(2026, 5, 15), due("DTaP", 1))
        assertEquals(LocalDate.of(2026, 7, 15), due("DTaP", 2))
        assertEquals(LocalDate.of(2027, 7, 15), due("DTaP", 3))
        assertEquals(LocalDate.of(2032, 1, 15), due("DTaP", 4))

        // 麻腮风：8、18 月龄
        assertEquals(listOf(8, 18), VaccineProgram.seriesById("MMR")!!.doses.map { it.ageMonths })
        assertEquals(LocalDate.of(2026, 9, 15), due("MMR", 0))
        assertEquals(LocalDate.of(2027, 7, 15), due("MMR", 1))

        // 乙脑：减毒 8 月龄、2 周岁；灭活 8 月龄 2 剂（间隔 7–10 天）、2 周岁、6 周岁
        assertEquals(listOf(8, 24), VaccineProgram.seriesById("JE-L")!!.doses.map { it.ageMonths })
        assertEquals(listOf(8, 8, 24, 72), VaccineProgram.seriesById("JE-I")!!.doses.map { it.ageMonths })
        assertEquals(LocalDate.of(2026, 9, 15), due("JE-L", 0))
        assertEquals(LocalDate.of(2028, 1, 15), due("JE-L", 1))
        assertEquals(LocalDate.of(2026, 9, 15), due("JE-I", 0))
        assertEquals(LocalDate.of(2026, 9, 25), due("JE-I", 1))
        assertEquals(LocalDate.of(2028, 1, 15), due("JE-I", 2))
        assertEquals(LocalDate.of(2032, 1, 15), due("JE-I", 3))

        // 流脑：A 群 6、9 月龄；A+C 群 3、6 周岁
        assertEquals(listOf(6, 9), VaccineProgram.seriesById("MPSV-A")!!.doses.map { it.ageMonths })
        assertEquals(listOf(36, 72), VaccineProgram.seriesById("MPSV-AC")!!.doses.map { it.ageMonths })
        assertEquals(LocalDate.of(2026, 7, 15), due("MPSV-A", 0))
        assertEquals(LocalDate.of(2026, 10, 15), due("MPSV-A", 1))
        assertEquals(LocalDate.of(2029, 1, 15), due("MPSV-AC", 0))

        // 甲肝：减毒 18 月龄 1 剂；灭活 18 月龄、2 周岁 2 剂
        assertEquals(listOf(18), VaccineProgram.seriesById("HepA-L")!!.doses.map { it.ageMonths })
        assertEquals(listOf(18, 24), VaccineProgram.seriesById("HepA-I")!!.doses.map { it.ageMonths })
        assertEquals(LocalDate.of(2027, 7, 15), due("HepA-L", 0))
        assertEquals(LocalDate.of(2028, 1, 15), due("HepA-I", 1))

        // 2vHPV：13 周岁女孩 2 剂、间隔 6 个月（2026 年版新增）
        assertEquals(listOf(156, 162), VaccineProgram.seriesById("2vHPV")!!.doses.map { it.ageMonths })
        assertEquals(LocalDate.of(2039, 1, 15), due("2vHPV", 0))
        assertEquals(LocalDate.of(2039, 7, 15), due("2vHPV", 1))

        // 全部 30 剂
        assertEquals(30, VaccineProgram.series.sumOf { it.doses.size })
        assertTrue(VaccineProgram.isProgramDoseKey("DTaP#5"))
        assertFalse(VaccineProgram.isProgramDoseKey("DT#1"))
    }

    // ------------------------------------------------------------------ 日程生成与状态

    @Test
    fun schedule_defaultProgram_hasAllRoutineDoses_andOptionalAlternativesOnly() {
        val today = LocalDate.of(2026, 3, 20)
        val schedule = VaccineLogic.buildSchedule(emptyList(), birth, today)

        // 规划内默认程序：22 剂
        assertEquals(22, schedule.items.size)
        assertEquals(22, schedule.items.map { it.doseKey }.distinct().size)
        val mainSeries = schedule.items.map { it.seriesId }.toSet()
        assertEquals(
            setOf("HepB", "BCG", "IPV", "bOPV", "DTaP", "MMR", "JE-L", "MPSV-A", "MPSV-AC", "HepA-L"),
            mainSeries
        )
        // 可选程序不进入主日程与提醒：乙脑灭活 4 + 甲肝灭活 2 + HPV 2
        assertEquals(
            listOf(
                "JE-I#1", "JE-I#2", "JE-I#3", "JE-I#4",
                "HepA-I#1", "HepA-I#2",
                "2vHPV#1", "2vHPV#2"
            ).toSet(),
            schedule.optionalItems.map { it.doseKey }.toSet()
        )
        assertTrue(schedule.optionalItems.all { it.status == VaccineDoseStatus.OPTIONAL })

        // 未完成的剂次在前并按日期升序，已接种在后
        val pendingDates = schedule.pending.map { it.dueDate }
        assertEquals(pendingDates.sorted(), pendingDates)
        assertTrue(schedule.done.isEmpty())
    }

    @Test
    fun schedule_statuses_overdue_dueToday_dueSoon_upcoming() {
        // 2 月龄当天：DTaP#1、IPV#1 今天；HepB#1、BCG、HepB#2 已逾期
        val today = LocalDate.of(2026, 3, 15)
        val schedule = VaccineLogic.buildSchedule(emptyList(), birth, today)
        val byKey = schedule.items.associateBy { it.doseKey }

        assertEquals(VaccineDoseStatus.DUE_TODAY, byKey.getValue("DTaP#1").status)
        assertEquals(VaccineDoseStatus.DUE_TODAY, byKey.getValue("IPV#1").status)
        assertEquals(VaccineDoseStatus.OVERDUE, byKey.getValue("HepB#1").status)
        assertEquals(VaccineDoseStatus.OVERDUE, byKey.getValue("HepB#2").status)
        assertEquals(VaccineDoseStatus.OVERDUE, byKey.getValue("BCG#1").status)
        assertEquals(VaccineDoseStatus.UPCOMING, byKey.getValue("DTaP#2").status)
        assertEquals(3, schedule.overdue.size)
        // 已到期的在前（按日期升序），今天的紧随其后
        assertEquals(3, schedule.items.take(3).count { it.status == VaccineDoseStatus.OVERDUE })

        // 提前 5 天：即将到期
        val earlier = VaccineLogic.buildSchedule(emptyList(), birth, LocalDate.of(2026, 3, 10))
        val soon = earlier.items.first { it.doseKey == "DTaP#1" }
        assertEquals(VaccineDoseStatus.DUE_SOON, soon.status)
        assertEquals(2, earlier.dueSoon.size) // DTaP#1 与 IPV#1 都在 5 天后
        assertEquals(3, earlier.overdue.size)

        // 超过 14 天：仍为待接种
        val far = VaccineLogic.buildSchedule(emptyList(), birth, LocalDate.of(2026, 2, 25))
        assertEquals(VaccineDoseStatus.UPCOMING, far.items.first { it.doseKey == "DTaP#1" }.status)
        // 2 月 25 日时 1 月 15 日、2 月 15 日的剂次已逾期
        assertEquals(3, far.overdue.size)
    }

    @Test
    fun schedule_doneRecord_removesFromPending_andKeepsDetails() {
        val today = LocalDate.of(2026, 3, 20)
        val done = rec(
            uid = "v1", doseKey = "DTaP#1", name = "百白破疫苗",
            date = LocalDate.of(2026, 3, 14), status = VaccineStatus.DONE
        )
        val schedule = VaccineLogic.buildSchedule(listOf(done), birth, today)
        val item = schedule.items.first { it.doseKey == "DTaP#1" }

        assertEquals(VaccineDoseStatus.DONE, item.status)
        assertTrue(item.isDone)
        assertFalse(item.isPending)
        assertEquals(done, item.record)
        assertEquals(LocalDate.of(2026, 3, 14), item.dueDate)
        // 已接种的剂次不再出现在待接种与逾期中
        assertTrue(schedule.pending.none { it.doseKey == "DTaP#1" })
        assertTrue(schedule.overdue.none { it.doseKey == "DTaP#1" })
        assertEquals(21, schedule.pending.size)
        assertEquals(1, schedule.done.size)
        // 已接种的排在列表末尾
        assertEquals("DTaP#1", schedule.items.last().doseKey)
    }

    @Test
    fun schedule_plannedRecord_usesAppointmentDateForStatusAndReminder() {
        val today = LocalDate.of(2026, 3, 15)
        val planned = rec(
            uid = "p1", doseKey = "DTaP#1", name = "百白破疫苗",
            date = LocalDate.of(2026, 3, 25), status = VaccineStatus.PLANNED
        )
        val schedule = VaccineLogic.buildSchedule(listOf(planned), birth, today)
        val item = schedule.items.first { it.doseKey == "DTaP#1" }

        // 原建议 3 月 15 日，但预约改到 3 月 25 日：不再算今天到期，而是 10 天后即将到期
        assertEquals(LocalDate.of(2026, 3, 25), item.dueDate)
        assertEquals(VaccineDoseStatus.DUE_SOON, item.status)
        assertTrue(item.isPlanned)
        assertFalse(item.isDone)

        // 预约日期已过：按预约日期算逾期
        val overduePlanned = VaccineLogic.buildSchedule(
            listOf(planned.copy(dateEpochDay = LocalDate.of(2026, 3, 10).toEpochDay())),
            birth,
            today
        ).items.first { it.doseKey == "DTaP#1" }
        assertEquals(VaccineDoseStatus.OVERDUE, overduePlanned.status)
        assertEquals(LocalDate.of(2026, 3, 10), overduePlanned.dueDate)
    }

    @Test
    fun logic_preferredRecord_prefersDoneThenLatestUpdatedAt_ignoresDeleted() {
        val today = LocalDate.of(2026, 3, 20)
        val plannedNewer = rec("p", "DTaP#1", "百白破疫苗", date = LocalDate.of(2026, 3, 25), status = VaccineStatus.PLANNED, updatedAt = 300)
        val doneOlder = rec("d1", "DTaP#1", "百白破疫苗", date = LocalDate.of(2026, 3, 14), status = VaccineStatus.DONE, updatedAt = 100)
        val doneNewer = rec("d2", "DTaP#1", "百白破疫苗", date = LocalDate.of(2026, 3, 15), status = VaccineStatus.DONE, updatedAt = 200)
        val deletedDone = rec("d3", "DTaP#1", "百白破疫苗", date = LocalDate.of(2026, 3, 16), status = VaccineStatus.DONE, updatedAt = 400, deleted = true)

        assertEquals(doneNewer, VaccineLogic.preferredRecord(listOf(plannedNewer, doneOlder, doneNewer, deletedDone), "DTaP#1"))
        assertEquals(doneOlder, VaccineLogic.preferredRecord(listOf(plannedNewer, doneOlder, deletedDone), "DTaP#1"))
        assertEquals(plannedNewer, VaccineLogic.preferredRecord(listOf(plannedNewer, deletedDone), "DTaP#1"))
        assertNull(VaccineLogic.preferredRecord(listOf(deletedDone), "DTaP#1"))
        // 已删除的接种记录不参与日程
        val schedule = VaccineLogic.buildSchedule(listOf(deletedDone), birth, today)
        assertEquals(VaccineDoseStatus.OVERDUE, schedule.items.first { it.doseKey == "DTaP#1" }.status)
    }

    @Test
    fun schedule_alternativeProgramWithRecord_replacesDefault_andHpvTrackedOnceRecorded() {
        // 记录了一剂乙脑灭活 → 主日程改用乙脑灭活（4 剂），乙脑减毒转入可选程序
        val jeRecord = rec(
            "je1", "JE-I#1", "乙脑灭活疫苗", date = LocalDate.of(2026, 9, 15), status = VaccineStatus.DONE, updatedAt = 10
        )
        val today = LocalDate.of(2026, 9, 20)
        val schedule = VaccineLogic.buildSchedule(listOf(jeRecord), birth, today)

        val mainJe = schedule.items.filter { it.groupId == "JE" }
        assertEquals(setOf("JE-I"), mainJe.map { it.seriesId }.toSet())
        assertEquals(4, mainJe.size)
        assertEquals(VaccineDoseStatus.DONE, mainJe.first { it.doseKey == "JE-I#1" }.status)
        assertEquals(LocalDate.of(2026, 9, 25), mainJe.first { it.doseKey == "JE-I#2" }.dueDate)
        assertEquals(VaccineDoseStatus.DUE_SOON, mainJe.first { it.doseKey == "JE-I#2" }.status)
        val optionalJe = schedule.optionalItems.filter { it.groupId == "JE" }
        assertEquals(setOf("JE-L#1", "JE-L#2"), optionalJe.map { it.doseKey }.toSet())
        // 甲肝仍按默认减毒程序
        assertEquals(1, schedule.items.count { it.groupId == "HepA" })
        assertEquals("HepA-L", schedule.items.first { it.groupId == "HepA" }.seriesId)
    }

    @Test
    fun schedule_hpvNotTrackedUntilRecorded_thenBothDosesTrackedAndReminded() {
        val girlBirth = LocalDate.of(2013, 6, 1)
        val today = LocalDate.of(2026, 6, 10)

        // 未记录时 2vHPV 只在可选程序里，不提醒
        val without = VaccineLogic.buildSchedule(emptyList(), girlBirth, today)
        assertTrue(without.items.none { it.seriesId == "2vHPV" })
        assertEquals(2, without.optionalItems.count { it.seriesId == "2vHPV" })
        val reminderKeys = VaccineReminderLogic.upcomingReminders(without, ms(2026, 6, 10, 8), 7, zone)
            .flatMap { it.entries }.map { it.doseKey }.toSet()
        assertTrue(reminderKeys.none { it.startsWith("2vHPV#") })

        // 预约第一剂后进入主日程并开始提醒；第二剂按 13 周岁 6 个月推算
        val planned = rec(
            "hpv1", "2vHPV#1", "双价HPV疫苗（13岁女孩）", doseLabel = "第1剂",
            date = LocalDate.of(2026, 7, 1), status = VaccineStatus.PLANNED, updatedAt = 10
        )
        val with = VaccineLogic.buildSchedule(listOf(planned), girlBirth, today)
        val doses = with.items.filter { it.seriesId == "2vHPV" }.associateBy { it.doseKey }
        assertEquals(setOf("2vHPV#1", "2vHPV#2"), doses.keys)
        assertEquals(VaccineDoseStatus.UPCOMING, doses.getValue("2vHPV#1").status)
        assertEquals(LocalDate.of(2026, 7, 1), doses.getValue("2vHPV#1").dueDate)
        assertEquals(LocalDate.of(2026, 12, 1), doses.getValue("2vHPV#2").dueDate)
        assertEquals(VaccineDoseStatus.UPCOMING, doses.getValue("2vHPV#2").status)
        assertTrue(with.optionalItems.none { it.seriesId == "2vHPV" })

        // 提前 7 天：6 月 24 日 09:00 提醒第一剂，当天 7 月 1 日 09:00 再提醒一次
        val events = VaccineReminderLogic.upcomingReminders(with, ms(2026, 6, 20, 8), 7, zone)
        val first = events.first()
        assertEquals(ms(2026, 6, 24, 9), first.triggerAt)
        assertEquals(listOf("2vHPV#1"), first.entries.map { it.doseKey })
        assertEquals(VaccineReminderKind.ADVANCE, first.entries.single().kind)
        val dueEvent = events.first { it.triggerAt == ms(2026, 7, 1, 9) }
        assertEquals(VaccineReminderKind.DUE_DAY, dueEvent.entries.single().kind)
    }

    @Test
    fun schedule_customAndSelfPaidRecords_appearIndependently_andRemind() {
        val today = LocalDate.of(2026, 3, 10)
        val customDone = rec(
            "c1", "custom:c1", "13价肺炎球菌疫苗", doseLabel = "第1剂",
            date = LocalDate.of(2026, 2, 1), status = VaccineStatus.DONE, selfPaid = true, custom = true, updatedAt = 10
        )
        val customPlanned = rec(
            "c2", "custom:c2", "五联疫苗", doseLabel = "第2剂",
            date = LocalDate.of(2026, 3, 20), status = VaccineStatus.PLANNED, selfPaid = true, custom = true, updatedAt = 20
        )
        val schedule = VaccineLogic.buildSchedule(listOf(customDone, customPlanned), birth, today)
        val c1 = schedule.items.first { it.doseKey == "custom:c1" }
        val c2 = schedule.items.first { it.doseKey == "custom:c2" }
        assertTrue(c1.custom && c1.selfPaid && c1.isDone)
        assertEquals(VaccineDoseStatus.DONE, c1.status)
        assertTrue(c2.custom && c2.selfPaid && !c2.isDone)
        assertEquals(VaccineDoseStatus.DUE_SOON, c2.status)
        assertTrue(c2.isPlanned)
        // 主日程里除规划 22 剂外还有 2 条自定义记录
        assertEquals(24, schedule.items.size)

        val events = VaccineReminderLogic.upcomingReminders(schedule, ms(2026, 3, 10, 8), 3, zone)
        val advance = events.first { it.triggerAt == ms(2026, 3, 17, 9) }
        assertEquals(listOf("custom:c2"), advance.entries.map { it.doseKey })
        assertEquals(LocalDate.of(2026, 3, 20), advance.entries.single().dueDate)
    }

    @Test
    fun schedule_withoutBirthDate_stillShowsCustomRecords() {
        val today = LocalDate.of(2026, 3, 10)
        val empty = VaccineLogic.buildSchedule(emptyList(), null, today)
        assertTrue(empty.items.isEmpty())
        assertTrue(empty.optionalItems.isEmpty())
        assertNull(VaccineLogic.summaryText(empty, today))

        val custom = rec(
            "c1", "custom:c1", "水痘疫苗", date = LocalDate.of(2026, 3, 12),
            status = VaccineStatus.PLANNED, selfPaid = true, custom = true
        )
        val schedule = VaccineLogic.buildSchedule(listOf(custom), null, today)
        assertEquals(listOf("custom:c1"), schedule.items.map { it.doseKey })
        assertEquals(VaccineDoseStatus.DUE_SOON, schedule.items.single().status)
        assertNotNull(VaccineLogic.summaryText(schedule, today))
    }

    // ------------------------------------------------------------------ 提醒时间

    @Test
    fun reminders_fireAt9am_advanceAndDueDay_mergeSameDayDoses() {
        val today = LocalDate.of(2026, 3, 10)
        val schedule = VaccineLogic.buildSchedule(emptyList(), birth, today)
        val now = ms(2026, 3, 10, 8)

        val events = VaccineReminderLogic.upcomingReminders(schedule, now, aheadDays = 3, zone = zone)

        // 第一次提醒：3 月 12 日 09:00 提前 3 天提醒 3 月 15 日的两剂（DTaP#1、IPV#1 合并为一条）
        val first = events.first()
        assertEquals(ms(2026, 3, 12, 9), first.triggerAt)
        assertEquals(listOf("DTaP#1", "IPV#1"), first.entries.map { it.doseKey })
        assertTrue(first.entries.all { it.kind == VaccineReminderKind.ADVANCE })
        assertTrue(first.entries.all { it.dueDate == LocalDate.of(2026, 3, 15) })

        // 第二次提醒：3 月 15 日当天 09:00
        val second = events[1]
        assertEquals(ms(2026, 3, 15, 9), second.triggerAt)
        assertEquals(listOf("DTaP#1", "IPV#1"), second.entries.map { it.doseKey })
        assertTrue(second.entries.all { it.kind == VaccineReminderKind.DUE_DAY })

        // 第三次：下一剂 IPV#2（3 月龄，4 月 15 日）提前 3 天 → 4 月 12 日 09:00
        val third = events[2]
        assertEquals(ms(2026, 4, 12, 9), third.triggerAt)
        assertEquals(listOf("IPV#2"), third.entries.map { it.doseKey })

        // nextReminder 就是第一个事件
        assertEquals(first, VaccineReminderLogic.nextReminder(schedule, now, aheadDays = 3, zone = zone))

        // 已过期的剂次（HepB#1、BCG、HepB#2）不会产生新的提醒
        val allKeys = events.flatMap { it.entries }.map { it.doseKey }.toSet()
        assertTrue(allKeys.none { it in setOf("HepB#1", "HepB#2", "BCG#1") })
        // 所有待接种且未到期的剂次都有提前 + 当天两次提醒
        val futurePending = schedule.pending.filter { !it.dueDate.isBefore(today) }
        // 同一天到期的多剂会合并到同一个触发时刻，因此按提醒条目数校验
        assertEquals(futurePending.size * 2, events.sumOf { it.entries.size })
        for (item in futurePending) {
            val advance = events.filter { ev -> ev.entries.any { it.doseKey == item.doseKey && it.kind == VaccineReminderKind.ADVANCE } }
            val dueDay = events.filter { ev -> ev.entries.any { it.doseKey == item.doseKey && it.kind == VaccineReminderKind.DUE_DAY } }
            assertEquals(1, advance.size)
            assertEquals(1, dueDay.size)
            assertEquals(ms(item.dueDate.year, item.dueDate.monthValue, item.dueDate.dayOfMonth, 9), dueDay.single().triggerAt)
            val expectedAdvance = item.dueDate.minusDays(3)
            assertEquals(ms(expectedAdvance.year, expectedAdvance.monthValue, expectedAdvance.dayOfMonth, 9), advance.single().triggerAt)
        }
    }

    @Test
    fun reminders_afterTriggeredTime_skipPastEvents_andRespectDoneRecords() {
        val schedule = VaccineLogic.buildSchedule(emptyList(), birth, LocalDate.of(2026, 3, 15))
        // 3 月 15 日 09:30 已过当天 09:00 的提醒 → 下一次是 4 月 12 日 09:00 提醒 IPV#2（4 月 15 日）
        val now = ms(2026, 3, 15, 9, 30)
        val next = VaccineReminderLogic.nextReminder(schedule, now, aheadDays = 3, zone = zone)
        assertNotNull(next)
        assertEquals(ms(2026, 4, 12, 9), next!!.triggerAt)
        assertEquals(listOf("IPV#2"), next.entries.map { it.doseKey })
        // 4 月 15 日的当天提醒也还在；再往后是 5 月 12 日提前提醒 DTaP#2 与 bOPV#1（同为 5 月 15 日）
        val after = VaccineReminderLogic.upcomingReminders(schedule, now, aheadDays = 3, zone = zone)
        assertEquals(ms(2026, 4, 15, 9), after[1].triggerAt)
        assertEquals(VaccineReminderKind.DUE_DAY, after[1].entries.single().kind)
        assertEquals(ms(2026, 5, 12, 9), after[2].triggerAt)
        assertEquals(listOf("DTaP#2", "bOPV#1"), after[2].entries.map { it.doseKey })
        assertEquals(
            listOf(VaccineDoseStatus.DUE_TODAY, VaccineDoseStatus.DUE_TODAY),
            VaccineLogic.buildSchedule(emptyList(), birth, LocalDate.of(2026, 5, 15)).let { s ->
                listOf("DTaP#2", "bOPV#1").map { key -> s.items.first { it.doseKey == key }.status }
            }
        )

        // 把 DTaP#1 标记为已接种后，不再出现它的提醒
        val done = rec("d1", "DTaP#1", "百白破疫苗", date = LocalDate.of(2026, 3, 14), status = VaccineStatus.DONE)
        val afterDone = VaccineLogic.buildSchedule(listOf(done), birth, LocalDate.of(2026, 3, 10))
        val entries = VaccineReminderLogic.upcomingReminders(afterDone, ms(2026, 3, 10, 8), 3, zone)
            .flatMap { it.entries }
        assertTrue(entries.none { it.doseKey == "DTaP#1" })
        assertTrue(entries.any { it.doseKey == "IPV#1" })

        // 提前天数可配置：提前 1 天时，3 月 14 日 09:00 才提醒 3 月 15 日
        val oneDay = VaccineReminderLogic.nextReminder(
            VaccineLogic.buildSchedule(emptyList(), birth, LocalDate.of(2026, 3, 10)),
            ms(2026, 3, 10, 8), aheadDays = 1, zone = zone
        )
        assertEquals(ms(2026, 3, 14, 9), oneDay!!.triggerAt)
        // aheadDays 至少按 1 天处理（0 或负数不会变成当天重复提醒）
        val coerced = VaccineReminderLogic.nextReminder(
            VaccineLogic.buildSchedule(emptyList(), birth, LocalDate.of(2026, 3, 10)),
            ms(2026, 3, 10, 8), aheadDays = 0, zone = zone
        )
        assertEquals(ms(2026, 3, 14, 9), coerced!!.triggerAt)
    }

    @Test
    fun reminders_areInFuture_andNoReminderWhenNothingPending() {
        val today = LocalDate.of(2026, 3, 10)
        val schedule = VaccineLogic.buildSchedule(emptyList(), birth, today)
        // now 为 2035 年：所有剂次都已过期，没有未来提醒
        val farFuture = ms(2035, 1, 1)
        val events = VaccineReminderLogic.upcomingReminders(schedule, farFuture, 3, zone)
        assertTrue(events.isEmpty())
        assertNull(VaccineReminderLogic.nextReminder(schedule, farFuture, 3, zone))

        // 全部规划内疫苗接种完成后，也没有提醒
        val allDone = schedule.items
            .filter { !it.custom }
            .mapIndexed { index, item ->
                rec(
                    uid = "done-$index", doseKey = item.doseKey, name = item.vaccineName,
                    doseLabel = item.doseLabel, date = item.dueDate, status = VaccineStatus.DONE,
                    updatedAt = 100L + index
                )
            }
        val completed = VaccineLogic.buildSchedule(allDone, birth, today)
        assertTrue(completed.pending.isEmpty())
        assertEquals(22, completed.done.size)
        assertTrue(VaccineReminderLogic.upcomingReminders(completed, ms(2026, 3, 10, 8), 3, zone).isEmpty())
        assertEquals("国家免疫规划疫苗已全部完成接种", VaccineLogic.summaryText(completed, today))
    }

    // ------------------------------------------------------------------ 摘要文案

    @Test
    fun summaryText_prioritizesOverdue_thenNextDose_thenAllDone() {
        val today = LocalDate.of(2026, 3, 20)
        val schedule = VaccineLogic.buildSchedule(emptyList(), birth, today)
        // 3 月 20 日时：HepB#1、BCG#1、HepB#2、IPV#1、DTaP#1 共 5 剂已超过建议日期
        assertEquals("有 5 剂疫苗已超过建议接种日期", VaccineLogic.summaryText(schedule, today))

        // 把 3 个早期逾期剂次记为已接种后，显示下一剂（3 月 10 日看 3 月 15 日的 DTaP#1：还有 5 天）
        val fixedOverdue = listOf(
            rec("a", "HepB#1", "乙肝疫苗", date = LocalDate.of(2026, 1, 15)),
            rec("b", "BCG#1", "卡介苗", date = LocalDate.of(2026, 1, 15)),
            rec("c", "HepB#2", "乙肝疫苗", doseLabel = "第2剂", date = LocalDate.of(2026, 2, 15))
        )
        val tenMarch = VaccineLogic.buildSchedule(fixedOverdue, birth, LocalDate.of(2026, 3, 10))
        assertEquals("下一剂：百白破疫苗第1剂 · 5 天后（3月15日）", VaccineLogic.summaryText(tenMarch, LocalDate.of(2026, 3, 10)))

        // 当天
        val fifteenMarch = VaccineLogic.buildSchedule(fixedOverdue, birth, LocalDate.of(2026, 3, 15))
        assertEquals("下一剂：百白破疫苗第1剂 · 今天", VaccineLogic.summaryText(fifteenMarch, LocalDate.of(2026, 3, 15)))

        // 再把 3 月 15 日的两剂记为已接种，下一剂是 4 月 15 日的 IPV#2
        val fiveDone = fixedOverdue + listOf(
            rec("d", "IPV#1", "脊灰灭活疫苗（IPV）", date = LocalDate.of(2026, 3, 15)),
            rec("e", "DTaP#1", "百白破疫苗", date = LocalDate.of(2026, 3, 15))
        )
        val twentyMarch = VaccineLogic.buildSchedule(fiveDone, birth, LocalDate.of(2026, 3, 20))
        assertTrue(twentyMarch.overdue.isEmpty())
        assertEquals(
            "下一剂：脊灰灭活疫苗（IPV）第2剂 · 26 天后（4月15日）",
            VaccineLogic.summaryText(twentyMarch, LocalDate.of(2026, 3, 20))
        )
    }

    // ------------------------------------------------------------------ 搜索与精细筛选

    @Test
    fun vaccineQuery_matchesVaccineName_caseInsensitiveAndMultiKeyword() {
        val today = LocalDate.of(2026, 3, 20)
        val schedule = VaccineLogic.buildSchedule(emptyList(), birth, today)
        val dtap1 = schedule.items.first { it.doseKey == "DTaP#1" }
        val hpv1 = schedule.optionalItems.first { it.doseKey == "2vHPV#1" }

        assertTrue(VaccineQuery.matchesName(dtap1, ""))
        assertTrue(VaccineQuery.matchesName(dtap1, "   "))
        assertTrue(VaccineQuery.matchesName(dtap1, "百白破"))
        assertTrue(VaccineQuery.matchesName(dtap1, "白破"))
        assertTrue(VaccineQuery.matchesName(dtap1, "百白破 第1剂"))
        assertFalse(VaccineQuery.matchesName(dtap1, "百白破 第2剂"))
        assertFalse(VaccineQuery.matchesName(dtap1, "乙肝"))

        // 英文缩写大小写不敏感，首尾空格忽略
        assertTrue(VaccineQuery.matchesName(hpv1, "hpv"))
        assertTrue(VaccineQuery.matchesName(hpv1, " HPV "))
        assertTrue(VaccineQuery.matchesName(schedule.items.first { it.doseKey == "IPV#1" }, "ipv"))
        assertFalse(VaccineQuery.matchesName(hpv1, "水痘"))
    }

    @Test
    fun vaccineQuery_filterDoneAndNotDone_separatesVaccinatedFromUnvaccinated() {
        val today = LocalDate.of(2026, 3, 20)
        val records = listOf(
            rec("h1", "HepB#1", "乙肝疫苗", date = LocalDate.of(2026, 1, 15)),
            rec("c1", "custom:c1", "五联疫苗", date = LocalDate.of(2026, 2, 20), custom = true)
        )
        val schedule = VaccineLogic.buildSchedule(records, birth, today)

        val done = VaccineQuery.filterMain(schedule.items, VaccineFilter.DONE, "")
        val notDone = VaccineQuery.filterMain(schedule.items, VaccineFilter.NOT_DONE, "")
        val pending = VaccineQuery.filterMain(schedule.items, VaccineFilter.PENDING, "")
        val all = VaccineQuery.filterMain(schedule.items, VaccineFilter.ALL, "")

        assertEquals(setOf("HepB#1", "custom:c1"), done.map { it.doseKey }.toSet())
        assertTrue(done.all { it.isDone })
        assertTrue(notDone.none { it.isDone })
        assertEquals(schedule.items.count { !it.isDone }, notDone.size)
        assertEquals(notDone, pending)
        assertEquals(schedule.items.size, all.size)
        assertEquals(done.size + notDone.size, all.size)
        // 「未接种」含尚未到期的乙肝后续剂次
        assertTrue(notDone.any { it.doseKey == "HepB#2" })
        assertFalse(notDone.any { it.doseKey == "HepB#1" })
    }

    @Test
    fun vaccineQuery_matchesOptionalPrograms_andRespectsStatusFilter() {
        val today = LocalDate.of(2026, 3, 20)
        val schedule = VaccineLogic.buildSchedule(emptyList(), birth, today)

        // 可选程序：乙脑灭活 4 剂 + 甲肝灭活 2 剂 + 2vHPV 2 剂
        assertTrue(schedule.optionalItems.isNotEmpty())
        assertEquals(schedule.optionalItems.size, VaccineQuery.filterOptional(schedule.optionalItems, VaccineFilter.ALL, "").size)
        assertEquals(
            schedule.optionalItems.size,
            VaccineQuery.filterOptional(schedule.optionalItems, VaccineFilter.NOT_DONE, "").size
        )
        assertEquals(
            schedule.optionalItems.size,
            VaccineQuery.filterOptional(schedule.optionalItems, VaccineFilter.OPTIONAL, "").size
        )
        assertTrue(VaccineQuery.filterOptional(schedule.optionalItems, VaccineFilter.DONE, "").isEmpty())
        assertTrue(VaccineQuery.filterOptional(schedule.optionalItems, VaccineFilter.PENDING, "").isEmpty())

        val hpv = VaccineQuery.filterOptional(schedule.optionalItems, VaccineFilter.NOT_DONE, "HPV")
        assertEquals(listOf("2vHPV#1", "2vHPV#2"), hpv.map { it.doseKey })
        assertTrue(VaccineQuery.filterOptional(schedule.optionalItems, VaccineFilter.ALL, "水痘").isEmpty())
    }

    @Test
    fun vaccineQuery_searchCombinesWithDoneAndNotDoneFilters() {
        val today = LocalDate.of(2026, 3, 20)
        val records = listOf(
            rec("h1", "HepB#1", "乙肝疫苗", date = LocalDate.of(2026, 1, 15)),
            rec("h2", "HepB#2", "乙肝疫苗", doseLabel = "第2剂", date = LocalDate.of(2026, 2, 15))
        )
        val schedule = VaccineLogic.buildSchedule(records, birth, today)

        val doneHepB = VaccineQuery.filterMain(schedule.items, VaccineFilter.DONE, "乙肝")
        assertEquals(setOf("HepB#1", "HepB#2"), doneHepB.map { it.doseKey }.toSet())

        val notDoneHepB = VaccineQuery.filterMain(schedule.items, VaccineFilter.NOT_DONE, "乙肝")
        assertEquals(listOf("HepB#3"), notDoneHepB.map { it.doseKey })
        assertTrue(notDoneHepB.none { it.isDone })

        // 已接种的搜索列表不含乙肝以外的疫苗；未接种的搜索列表也不受其它剂次干扰
        assertTrue(VaccineQuery.filterMain(schedule.items, VaccineFilter.DONE, "百白破").isEmpty())
        assertTrue(VaccineQuery.filterMain(schedule.items, VaccineFilter.NOT_DONE, "不存在的疫苗").isEmpty())

        // 「已接种」筛选不会把可选程序算进去
        assertTrue(VaccineQuery.filterMain(schedule.items, VaccineFilter.OPTIONAL, "乙肝").isEmpty())
    }
}
