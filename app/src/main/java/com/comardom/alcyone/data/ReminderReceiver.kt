package com.comardom.alcyone.data

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.comardom.alcyone.MainActivity
import com.comardom.alcyone.R
import com.comardom.alcyone.calendar.dateKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.GregorianCalendar

private const val CHANNEL = "schedule_reminders"
private const val ALARM_CHANNEL = "alarm_series"
private const val STOP = "com.comardom.alcyone.STOP_RING"
private const val END = "com.comardom.alcyone.END_ROUND"
private const val FIRE = "com.comardom.alcyone.REMIND"
private const val CONFIRM = "com.comardom.alcyone.CONFIRM"
internal val reminderLock = Mutex()

internal fun Context.canScheduleAlarms() = Build.VERSION.SDK_INT < 31 ||
    getSystemService(AlarmManager::class.java)!!.canScheduleExactAlarms()

internal class ReminderScheduler(private val context: Context) {
    private val alarms = requireNotNull(context.getSystemService(AlarmManager::class.java))
    private val notifications = requireNotNull(context.getSystemService(NotificationManager::class.java))

    fun enabled(alarm: Boolean = false): Boolean {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = if (alarm) {
                NotificationChannel(ALARM_CHANNEL, "闹钟响铃", NotificationManager.IMPORTANCE_HIGH).apply {
                    // Audio comes from the alarm stream, independently of notification sounds.
                    setSound(null, null)
                }
            } else NotificationChannel(CHANNEL, "日程提醒", NotificationManager.IMPORTANCE_HIGH)
            notifications.createNotificationChannel(channel)
            if (notifications.getNotificationChannel(channel.id)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        }
        return notifications.areNotificationsEnabled()
    }

    private fun intent(item: Schedule, rule: Reminder, event: Occurrence?, action: String = FIRE): PendingIntent {
        val key = Uri.Builder().scheme("alcyone").authority("reminders")
            .appendPath(item.id).appendPath(rule.id)
        if (action != FIRE) key.appendPath(event?.at.toString())
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction(action).setData(key.build())
            .putExtra("day", event?.date ?: 0).putExtra("time", event?.at ?: 0L)
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun tag(item: Schedule, rule: Reminder) = "${item.id}/${rule.id}"

    fun update(old: Schedule?, new: Schedule?) {
        if (old != null && old.clockPlans() != new?.clockPlans()) {
            ClockQueue(context).reconcile(listOfNotNull(new), old.id)
        }
        for (rule in old?.reminders.orEmpty()) {
            val replacement = new?.reminders?.find { it.id == rule.id }
            if (replacement == rule && old?.date == new?.date) continue
            val item = requireNotNull(old)
            alarms.cancel(intent(item, rule, null))
            notifications.cancel(tag(item, rule), 0)
            if (rule.alarm != null) AlarmSoundService.silence(tag(item, rule))
        }
        if (new != null) for (rule in new.reminders) {
            if (old?.date == new.date && rule in old.reminders) continue
            schedule(new, rule)
        }
    }

    private fun openApp() = PendingIntent.getActivity(context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE)

    fun available(rule: Reminder): Boolean = rule.systemClock && !rule.backupRing || !rule.enabled || rule.minute == null ||
        (enabled(rule.alarm != null) && (rule.alarm == null || context.canScheduleAlarms()))

    private fun schedule(item: Schedule, rule: Reminder) {
        if (rule.systemClock && !rule.backupRing) return
        val event = rule.next(item.date, System.currentTimeMillis()) ?: return
        if (rule.alarm == null) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, event.at, intent(item, rule, event))
        } else if (context.canScheduleAlarms()) {
            // Each exact trigger schedules its successor from the original start, never from dismissal.
            alarms.setAlarmClock(AlarmManager.AlarmClockInfo(event.at, openApp()), intent(item, rule, event))
        }
    }

    suspend fun receive(repository: ScheduleRepository, request: Intent) {
        val records = repository.records.first()
        val action = request.action
        if (action == TRANSFER) return ClockQueue(context).deliver(request.data?.lastPathSegment, records)
        if (action !in listOf(FIRE, CONFIRM, STOP, END)) {
            ClockQueue(context).reconcile(records)
            for (item in records) for (rule in item.reminders) {
                if (action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED && rule.alarm == null) continue
                alarms.cancel(intent(item, rule, null))
                schedule(item, rule)
            }
            return
        }
        val path = request.data?.pathSegments ?: return
        val item = records.find { it.id == path.getOrNull(0) } ?: return
        val rule = item.reminders.find { it.id == path.getOrNull(1) } ?: return
        if (rule.systemClock && !rule.backupRing) return
        val day = request.getIntExtra("day", 0)
        val at = request.getLongExtra("time", 0L)
        val now = System.currentTimeMillis()
        if (at <= 0 || at > now) return
        val event = rule.next(item.date, at - 1) ?: return
        if (event.at != at || event.date != day) return
        val today = GregorianCalendar().dateKey()
        val key = tag(item, rule)
        if (action != FIRE) {
            AlarmSoundService.silence(key, at)
            val changed = when {
                action == END && rule.alarm != null -> rule.copy(stoppedDay = day)
                action == CONFIRM && rule.confirm && (rule.once || today == day) -> rule.toggle(day, now)
                else -> return
            }
            val updated = item.withReminder(changed)
            repository.storeItem(updated, false)
            update(item, updated)
            return
        }

        schedule(item, rule)
        val alarm = rule.alarm != null
        if ((!rule.once && day != today && (!alarm || rule.confirm)) || !enabled(alarm)) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val notification = NotificationCompat.Builder(context, if (alarm) ALARM_CHANNEL else CHANNEL)
            .setSmallIcon(R.drawable.ic_schedule_notification)
            .setContentTitle(item.label)
            .setContentText(when {
                alarm -> "闹钟 · 第 ${event.number} / ${event.count} 次"
                rule.confirm -> "日程提醒 · 待确认"
                else -> "日程提醒"
            })
            .setContentIntent(openApp()).setAutoCancel(!alarm)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(if (alarm) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
        if (alarm) {
            notification.setOngoing(true)
                .setDeleteIntent(intent(item, rule, event, STOP))
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .addAction(0, "停这次", intent(item, rule, event, STOP))
            if (event.number < event.count) notification.addAction(0, "结束本轮", intent(item, rule, event, END))
        }
        if (rule.confirm) notification.addAction(0, "确认完成", intent(item, rule, event, CONFIRM))
        if (alarm) {
            AlarmSoundService.ring(context, key, at, notification.build())
        } else notifications.notify(key, 0, notification.build())
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            FIRE, STOP, END, CONFIRM, TRANSFER,
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> Unit
            else -> return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                reminderLock.withLock {
                    ReminderScheduler(context).receive(ScheduleRepository(context), intent)
                }
            } catch (error: Exception) {
                Log.e("ReminderReceiver", "Could not process reminder", error)
            } finally {
                pending.finish()
            }
        }
    }
}
