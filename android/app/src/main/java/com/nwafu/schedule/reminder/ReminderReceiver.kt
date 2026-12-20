package com.nwafu.schedule.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ReminderScheduler.ACTION_FIRE_REMINDER -> {
                val title = intent.getStringExtra(ReminderScheduler.EXTRA_TITLE) ?: return
                val body = intent.getStringExtra(ReminderScheduler.EXTRA_BODY).orEmpty()
                val id = intent.getIntExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, 1001)
                val isTest = intent.getBooleanExtra(ReminderScheduler.EXTRA_IS_TEST, false)
                ReminderScheduler.postNotification(context, id, title, body)
                if (!isTest) {
                    ReminderScheduler.reschedule(context)
                }
            }
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                ReminderScheduler.reschedule(context)
            }
        }
    }
}
