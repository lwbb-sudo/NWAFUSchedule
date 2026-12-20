package com.nwafu.schedule.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.nwafu.schedule.MainActivity
import com.nwafu.schedule.R
import com.nwafu.schedule.model.*
import com.nwafu.schedule.store.Occurrence
import com.nwafu.schedule.store.ScheduleEngine
import com.nwafu.schedule.store.ScheduleStore
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 锁屏上课提醒：采用自接力 AlarmManager，每次只预约最近的一条提醒，
 * 触发时展示锁屏通知并立即预约下一条；按每天的冬/夏令作息计算时间。
 */
object ReminderScheduler {
    const val CHANNEL_ID = "nwafu_course_reminders"
    const val ACTION_FIRE_REMINDER = "com.nwafu.schedule.ACTION_FIRE_REMINDER"
    const val EXTRA_TITLE = "title"
    const val EXTRA_BODY = "body"
    const val EXTRA_NOTIFICATION_ID = "notification_id"
    const val EXTRA_IS_TEST = "is_test"

    private const val ALARM_REQUEST_CODE = 1001
    private const val TEST_REQUEST_CODE = 1002
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "上课与作息提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "每节课开始前的锁屏通知，以及冬令/夏令作息切换提醒"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            enableVibration(true)
            setShowBadge(true)
        }
        nm.createNotificationChannel(channel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun reschedule(context: Context) {
        val snap = ScheduleStore.loadSnapshot(context)
        reschedule(context, snap.courses, snap.settings)
    }

    fun reschedule(context: Context, courses: List<Course>, settings: AppSettings) {
        ensureChannel(context)
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        cancelPending(context, am, ALARM_REQUEST_CODE)

        if (!settings.remindersEnabled && !settings.seasonSwitchNotice) return
        if (!hasNotificationPermission(context)) return

        val now = LocalDateTime.now()
        val next = findNextReminder(courses, settings, now) ?: return

        val triggerAtMillis = next.fireAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_FIRE_REMINDER
            putExtra(EXTRA_TITLE, next.title)
            putExtra(EXTRA_BODY, next.body)
            putExtra(EXTRA_NOTIFICATION_ID, next.notificationId)
            putExtra(EXTRA_IS_TEST, false)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        scheduleAlarm(am, triggerAtMillis, pi)
    }

    /** 5 秒后发送测试通知，方便锁屏查看效果 */
    fun sendTest(context: Context, courses: List<Course>, settings: AppSettings): Boolean {
        if (!hasNotificationPermission(context)) return false
        ensureChannel(context)
        val now = LocalDateTime.now()
        val sample = ScheduleEngine.occurrences(courses, settings, now.toLocalDate(), 7)
            .firstOrNull { it.start.isAfter(now) }
        val (title, body) = if (sample != null) {
            formatCourseNotification(sample, settings.reminderMinutesBefore)
        } else {
            "📚 高等数学A2 · ${settings.reminderMinutesBefore}分钟后上课" to
                "08:00-09:40 · 教三南403\n第1-2节（示例）"
        }
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_FIRE_REMINDER
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_BODY, body)
            putExtra(EXTRA_NOTIFICATION_ID, (System.currentTimeMillis() % 100000).toInt() + 2000)
            putExtra(EXTRA_IS_TEST, true)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            TEST_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        scheduleAlarm(am, System.currentTimeMillis() + 5_000L, pi)
        return true
    }

    fun postNotification(context: Context, id: Int, title: String, body: String) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body.lineSequence().firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(id, notification)
    }

    private data class ScheduledEvent(
        val fireAt: LocalDateTime,
        val title: String,
        val body: String,
        val notificationId: Int
    )

    private fun findNextReminder(
        courses: List<Course>,
        settings: AppSettings,
        now: LocalDateTime
    ): ScheduledEvent? {
        val candidates = mutableListOf<ScheduledEvent>()

        // 1. 作息切换当天早上 07:00 提醒
        if (settings.seasonSwitchNotice) {
            val today = now.toLocalDate()
            val todaySwitch = SeasonResolver.nextSwitch(today.minusDays(1), settings)
            val switchInfo = if (todaySwitch != null && todaySwitch.date == today && today.atTime(7, 0).isAfter(now)) {
                todaySwitch
            } else {
                SeasonResolver.nextSwitch(today, settings)
            }
            if (switchInfo != null) {
                val fire = switchInfo.date.atTime(7, 0)
                if (fire.isAfter(now)) {
                    val s5 = NWAFUTimetable.section(5, switchInfo.season)?.startText.orEmpty()
                    val s9 = NWAFUTimetable.section(9, switchInfo.season)?.startText.orEmpty()
                    candidates.add(
                        ScheduledEvent(
                            fireAt = fire,
                            title = "今日起执行${switchInfo.season.title}",
                            body = "下午第5节 $s5 上课，晚上第9节 $s9 上课，课表时间已自动调整。",
                            notificationId = 9001
                        )
                    )
                }
            }
        }

        // 2. 未来 60 天内最近的一节上课提醒
        if (settings.remindersEnabled && courses.isNotEmpty()) {
            val leadMinutes = settings.reminderMinutesBefore.toLong()
            val upcoming = ScheduleEngine.occurrences(courses, settings, now.toLocalDate(), 60)
                .map { occ -> occ to occ.start.minusMinutes(leadMinutes) }
                .filter { (_, fire) -> fire.isAfter(now) }
                .minByOrNull { (_, fire) -> fire }
            if (upcoming != null) {
                val (occ, fire) = upcoming
                val (title, body) = formatCourseNotification(occ, settings.reminderMinutesBefore)
                candidates.add(
                    ScheduledEvent(
                        fireAt = fire,
                        title = title,
                        body = body,
                        notificationId = occ.id.hashCode() and 0x7FFFFFFF
                    )
                )
            }
        }

        return candidates.minByOrNull { it.fireAt }
    }

    private fun formatCourseNotification(o: Occurrence, minutes: Int): Pair<String, String> {
        val c = o.course
        val title = "📚 ${c.name} · ${minutes}分钟后上课"
        val parts = mutableListOf("${o.start.format(timeFmt)}-${o.end.format(timeFmt)}")
        if (c.location.isNotBlank()) parts.add(c.location)
        if (c.teacher.isNotBlank()) parts.add(c.teacher)
        val body = parts.joinToString(" · ") + "\n${c.sectionText}（${o.season.title}）"
        return title to body
    }

    private fun scheduleAlarm(am: AlarmManager, triggerAtMillis: Long, pi: PendingIntent) {
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.canScheduleExactAlarms() else true
        runCatching {
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            }
        }.onFailure {
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi) }
        }
    }

    private fun cancelPending(context: Context, am: AlarmManager, requestCode: Int) {
        val intent = Intent(context, ReminderReceiver::class.java).apply { action = ACTION_FIRE_REMINDER }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }
}
