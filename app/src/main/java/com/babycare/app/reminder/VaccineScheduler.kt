package com.babycare.app.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.babycare.app.MainActivity
import com.babycare.app.R
import com.babycare.app.data.Prefs
import com.babycare.app.data.Repository
import com.babycare.app.data.VaccineLogic
import com.babycare.app.data.VaccineReminderEvent
import com.babycare.app.data.VaccineReminderKind
import com.babycare.app.data.VaccineReminderLogic
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * 疫苗接种日期提醒的调度与通知。
 *
 * 规则（日期计算全部来自纯逻辑 [VaccineReminderLogic]）：
 * - 只提醒「待接种」且正在追踪的剂次（国家免疫规划默认程序 + 有记录的自定义/可选疫苗）；
 * - 每个待接种剂次会在「提前 N 天」与「当天」的当地时间 09:00 各提醒一次（N 可在设置里调整 1–14 天）；
 * - 同一天需要接种多剂时合并成一条通知，例如 2 月龄的乙肝、脊灰灭活、百白破；
 * - 提醒只安排最近的一次触发时刻，触发后自动重新安排下一次；重启手机 / 覆盖安装后恢复。
 */
object VaccineScheduler {

    const val CHANNEL_ID = "vaccine_reminder"
    const val NOTIFICATION_ID = 1002
    const val ACTION_REMIND = "com.babycare.app.action.VACCINE_REMIND"
    private const val REQUEST_CODE_ALARM = 3001
    private const val REQUEST_CODE_OPEN = 3002
    private const val EXTRA_TRIGGER_AT = "vaccine_trigger_at"

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "疫苗提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "按宝宝出生日期提醒常见疫苗的接种日期（提前几天与当天）"
        }
        nm.createNotificationChannel(channel)
    }

    private fun alarmIntent(context: Context, triggerAt: Long): PendingIntent {
        val intent = Intent(context, VaccineReceiver::class.java)
            .setAction(ACTION_REMIND)
            .putExtra(EXTRA_TRIGGER_AT, triggerAt)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_ALARM,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun cancelAlarm(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        am.cancel(alarmIntent(context, 0L))
    }

    private fun cancelNotification(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    private fun parseBirthDate(text: String): LocalDate? =
        if (text.isBlank()) null else try {
            LocalDate.parse(text)
        } catch (_: Exception) {
            null
        }

    private fun scheduleNext(context: Context, now: Long) {
        val appContext = context.applicationContext
        val prefs = Prefs(appContext)
        val settings = prefs.load()
        val schedule = VaccineLogic.buildSchedule(
            records = Repository(appContext).getAllVaccines(),
            birthDate = parseBirthDate(settings.birthDate),
            today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
        )
        val event = VaccineReminderLogic.nextReminder(schedule, now, settings.vaccineReminderDays)
        if (event == null) {
            cancelAlarm(appContext)
            return
        }
        val am = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = alarmIntent(appContext, event.triggerAt)
        am.cancel(pi)
        // setAndAllowWhileIdle 不需要精确闹钟权限，Doze 下也能唤醒（可能延迟几分钟）。
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, event.triggerAt, pi)
    }

    /**
     * 设置、出生日期、接种记录或同步数据变化后重新计算并安排下一次疫苗提醒。
     * [clearNotification] 为 true 时先清掉已弹出的疫苗通知（例如刚把该剂标记为已接种）。
     */
    fun refreshFromData(context: Context, clearNotification: Boolean = false) {
        val appContext = context.applicationContext
        if (clearNotification) cancelNotification(appContext)
        val settings = Prefs(appContext).load()
        if (!settings.vaccineReminderEnabled) {
            cancelAlarm(appContext)
            cancelNotification(appContext)
            return
        }
        scheduleNext(appContext, System.currentTimeMillis())
    }

    /** App 启动 / 开机 / 覆盖安装后调用：按当前数据重新安排下一次疫苗提醒。 */
    fun ensureScheduledOnLaunch(context: Context) {
        val appContext = context.applicationContext
        val settings = Prefs(appContext).load()
        if (!settings.vaccineReminderEnabled) {
            cancelAlarm(appContext)
            return
        }
        scheduleNext(appContext, System.currentTimeMillis())
    }

    /** 闹钟到点：校验该提醒仍然有效后弹通知，并安排下一次。 */
    fun onAlarmFired(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val settings = Prefs(appContext).load()
        if (!settings.vaccineReminderEnabled) {
            cancelAlarm(appContext)
            return
        }
        val triggerAt = intent.getLongExtra(EXTRA_TRIGGER_AT, Long.MIN_VALUE)
        if (triggerAt == Long.MIN_VALUE) {
            refreshFromData(appContext)
            return
        }
        val schedule = VaccineLogic.buildSchedule(
            records = Repository(appContext).getAllVaccines(),
            birthDate = parseBirthDate(settings.birthDate),
            today = Instant.ofEpochMilli(triggerAt).atZone(ZoneId.systemDefault()).toLocalDate()
        )
        // 以触发时刻前一毫秒为「现在」重新计算：若该提醒因接种记录/设置改变已失效，则不会命中，不弹旧通知。
        val event = VaccineReminderLogic.nextReminder(schedule, triggerAt - 1L, settings.vaccineReminderDays)
        if (event != null && event.triggerAt == triggerAt) {
            showNotification(appContext, event, triggerAt)
        }
        refreshFromData(appContext, clearNotification = false)
    }

    private fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun dateLabel(date: LocalDate): String = "${date.monthValue}月${date.dayOfMonth}日"

    private fun showNotification(context: Context, event: VaccineReminderEvent, triggerAt: Long) {
        if (!canPostNotifications(context)) return
        ensureChannel(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val today = Instant.ofEpochMilli(triggerAt).atZone(ZoneId.systemDefault()).toLocalDate()
        val entries = event.entries
        val names = if (entries.size <= 3) {
            entries.joinToString("、") { "${it.vaccineName}${it.doseLabel}" }
        } else {
            entries.take(3).joinToString("、") { "${it.vaccineName}${it.doseLabel}" } + " 等 ${entries.size} 项"
        }
        val allAdvance = entries.all { it.kind == VaccineReminderKind.ADVANCE }
        val allDue = entries.all { it.kind == VaccineReminderKind.DUE_DAY }
        val distinctDates = entries.map { it.dueDate }.distinct()
        val title: String
        val text: String
        when {
            allAdvance -> {
                val due = entries.first().dueDate
                val daysLeft = ChronoUnit.DAYS.between(today, due)
                if (daysLeft > 0L) {
                    title = "💉 疫苗提醒：还有 $daysLeft 天"
                    text = "还有 $daysLeft 天（${dateLabel(due)}）需要接种：$names。记得提前预约并带好预防接种证。"
                } else {
                    title = "💉 今天记得接种疫苗"
                    text = "今天（${dateLabel(due)}）需要接种：$names。接种后记得在 App 里记录。"
                }
            }

            allDue -> {
                val due = distinctDates.first()
                val daysLeft = ChronoUnit.DAYS.between(today, due)
                if (daysLeft < 0L) {
                    title = "💉 疫苗接种提醒"
                    text = "原定 ${dateLabel(due)} 接种：$names。如已接种请及时在 App 里记录。"
                } else {
                    title = "💉 今天记得接种疫苗"
                    text = "今天（${dateLabel(due)}）应接种：$names。接种后记得在 App 里记录。"
                }
            }

            else -> {
                title = "💉 疫苗接种提醒"
                text = entries.joinToString("\n") { e ->
                    val due = e.dueDate
                    val daysLeft = ChronoUnit.DAYS.between(today, due)
                    val whenText = when {
                        e.kind == VaccineReminderKind.DUE_DAY -> "今天"
                        daysLeft > 0L -> "还有 $daysLeft 天"
                        daysLeft == 0L -> "今天"
                        else -> "已到接种日期"
                    }
                    "${e.vaccineName}${e.doseLabel}：$whenText（${dateLabel(due)}）"
                }
            }
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_VACCINES, true)
        }
        val openPi = PendingIntent.getActivity(
            context,
            REQUEST_CODE_OPEN,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .build()
        try {
            nm.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // 用户在系统设置里关闭了通知权限，静默忽略。
        }
    }
}
