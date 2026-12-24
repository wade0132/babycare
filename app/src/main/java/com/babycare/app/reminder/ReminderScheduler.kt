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
import com.babycare.app.data.ReminderLogic
import com.babycare.app.data.Repository
import com.babycare.app.data.TimeText

/**
 * 喂奶提醒的调度与通知。
 *
 * 规则：
 * - 开启提醒后，下一次提醒 = 最近一次喂养时间 + 间隔；没有喂养记录时 = 现在 + 间隔。
 * - 每次记录/修改/删除喂养记录都会重新计时，并清除已经弹出的提醒通知。
 * - 提醒响过而宝宝仍未记录喂养时，再隔一个完整间隔提醒一次。
 * - 通知上的「稍后 15 分钟」会把提醒顺延 15 分钟。
 */
object ReminderScheduler {

    const val CHANNEL_ID = "feeding_reminder"
    const val NOTIFICATION_ID = 1001
    const val ACTION_REMIND = "com.babycare.app.action.REMIND"
    const val ACTION_SNOOZE = "com.babycare.app.action.SNOOZE"
    private const val REQUEST_CODE_ALARM = 1001
    private const val REQUEST_CODE_OPEN = 2001
    private const val REQUEST_CODE_ADD = 2002
    private const val REQUEST_CODE_SNOOZE = 2003

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "喂奶提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "到了该喂奶的时间时提醒你"
        }
        nm.createNotificationChannel(channel)
    }

    private fun alarmIntent(context: Context): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(ACTION_REMIND)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_ALARM,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun scheduleAt(context: Context, triggerAt: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = alarmIntent(context)
        am.cancel(pi)
        // setAndAllowWhileIdle 不需要精确闹钟权限，Doze 下也能唤醒（可能延迟几分钟）。
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
    }

    private fun cancelAlarm(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        am.cancel(alarmIntent(context))
    }

    private fun cancelNotification(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    /**
     * 根据当前设置与最新喂养记录重新计算并安排下一次提醒。
     * 关闭提醒时取消闹钟和通知。
     */
    fun refreshFromData(context: Context) {
        val appContext = context.applicationContext
        val prefs = Prefs(appContext)
        val settings = prefs.load()
        cancelNotification(appContext)
        if (!settings.reminderEnabled) {
            cancelAlarm(appContext)
            if (settings.nextReminderAt != 0L) {
                prefs.save(settings.copy(nextReminderAt = 0L))
            }
            return
        }
        val now = System.currentTimeMillis()
        val lastFeed = Repository(appContext).latestFeedingStart()
        val next = ReminderLogic.nextWhenRescheduled(lastFeed, settings.intervalMinutes, now)
        prefs.save(settings.copy(nextReminderAt = next))
        scheduleAt(appContext, next)
    }

    /** App 启动时调用：已有合法的下次提醒就沿用，否则重新计算。 */
    fun ensureScheduledOnLaunch(context: Context) {
        val appContext = context.applicationContext
        val prefs = Prefs(appContext)
        val settings = prefs.load()
        if (!settings.reminderEnabled) {
            cancelAlarm(appContext)
            return
        }
        val now = System.currentTimeMillis()
        if (settings.nextReminderAt > now) {
            scheduleAt(appContext, settings.nextReminderAt)
        } else {
            refreshFromData(appContext)
        }
    }

    /** 闹钟到点：弹通知，并把下一次提醒安排在一个间隔之后。 */
    fun onAlarmFired(context: Context) {
        val appContext = context.applicationContext
        val prefs = Prefs(appContext)
        val settings = prefs.load()
        if (!settings.reminderEnabled) {
            cancelAlarm(appContext)
            return
        }
        val now = System.currentTimeMillis()
        val lastFeed = Repository(appContext).latestFeedingStart()
        val text = if (lastFeed != null && now > lastFeed) {
            val minutes = (now - lastFeed) / 60_000L
            "距离上次喂养已经 ${TimeText.durationFromMinutes(minutes)}，记得记录宝宝这次喂养哦。"
        } else {
            "到点啦，记得按时喂养宝宝并记录哦。"
        }
        showNotification(appContext, "该喂奶啦 🍼", text)
        val next = ReminderLogic.nextAfterAlarm(now, settings.intervalMinutes)
        prefs.save(settings.copy(nextReminderAt = next))
        scheduleAt(appContext, next)
    }

    /** 通知上的「稍后 15 分钟」。 */
    fun snooze(context: Context) {
        val appContext = context.applicationContext
        val prefs = Prefs(appContext)
        val settings = prefs.load()
        cancelNotification(appContext)
        if (!settings.reminderEnabled) {
            cancelAlarm(appContext)
            return
        }
        val next = ReminderLogic.nextAfterSnooze(System.currentTimeMillis())
        prefs.save(settings.copy(nextReminderAt = next))
        scheduleAt(appContext, next)
    }

    /** 设置页的「发送测试提醒」：立即弹一条同样的通知，不影响下次提醒时间。 */
    fun sendTestNotification(context: Context) {
        showNotification(
            context.applicationContext,
            "测试提醒 🔔",
            "通知正常，到点会在这里提醒你记录宝宝喂养。"
        )
    }

    private fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun showNotification(context: Context, title: String, text: String) {
        if (!canPostNotifications(context)) return
        ensureChannel(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_ADD, true)
        }
        val openPi = PendingIntent.getActivity(
            context,
            REQUEST_CODE_OPEN,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val addPi = PendingIntent.getActivity(
            context,
            REQUEST_CODE_ADD,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val snoozeIntent = Intent(context, ReminderReceiver::class.java).setAction(ACTION_SNOOZE)
        val snoozePi = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_SNOOZE,
            snoozeIntent,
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
            .addAction(0, "记录喂养", addPi)
            .addAction(0, "稍后 15 分钟", snoozePi)
            .build()

        try {
            nm.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // 用户在系统设置里关闭了通知权限，静默忽略。
        }
    }
}
