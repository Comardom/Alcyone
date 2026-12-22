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
import androidx.core.app.NotificationCompat
import com.comardom.alcyone.MainActivity
import com.comardom.alcyone.R
import com.comardom.alcyone.calendar.dateKey
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import java.util.GregorianCalendar

internal data class CourseSession(val date: Int, val lessons: List<ActualLesson>, val end: Int) {
    val name get() = lessons.first().lesson.name
    val key get() = lessons.map { actual ->
        val change = actual.change
        if (change == null) "${actual.lesson.id}@${actual.date}"
        else if (change.sourceId != null) "${change.sourceId}@${change.sourceDate}"
        else change.id
    }.sorted().joinToString("|")
    val endAt: Long get() = GregorianCalendar(date / 10000, date / 100 % 100 - 1, date % 100, end / 60, end % 60).timeInMillis
}

internal fun Timetable.sessions(date: Int): List<CourseSession> {
    if (!inTerm(date)) return emptyList()
    val week = week(date)
    val day = daysBetween(this.date(week, 1), date).toInt() + 1
    val groups = mutableListOf<MutableList<ActualLesson>>()
    for (actual in actual(week, day)) {
        val previous = groups.lastOrNull()?.lastOrNull()?.lesson
        if (previous != null && previous.last + 1 == actual.lesson.first &&
            previous.name == actual.lesson.name && previous.teacher == actual.lesson.teacher) {
            groups.last().add(actual)
        } else groups.add(mutableListOf(actual))
    }
    return groups.map { CourseSession(date, it.toList(), periods[it.last().lesson.last - 1].end) }
}

internal val courseActions = listOf("听课", "睡觉", "写代码", "写作业", "其他")
internal data class CourseActivity(
    @SerializedName("plan") val plan: String = "",
    @SerializedName("actual") val actual: String = "",
    @SerializedName("answered_at") val answeredAt: Long = 0,
)

internal class CourseActivityStore(private val context: Context) {
    val prefs = context.getSharedPreferences("course_activity", Context.MODE_PRIVATE)
    private val gson = Gson()
    fun entry(key: String): CourseActivity = runCatching {
        gson.fromJson(prefs.getString("activity:$key", null), CourseActivity::class.java)
    }.getOrNull() ?: CourseActivity()
    fun save(key: String, value: CourseActivity) {
        prefs.edit().putString("activity:$key", gson.toJson(value)).apply()
        if (value.actual.isNotBlank()) context.getSystemService(NotificationManager::class.java)
            ?.cancel("course:$key", 0)
    }
    val enabled get() = prefs.getBoolean("enabled", true)
    val present get() = prefs.getBoolean("present", false)
    fun enable(value: Boolean) {
        prefs.edit().putBoolean("enabled", value).apply()
        CourseReceiptScheduler(context).schedule()
    }
    fun present(value: Boolean) {
        if (present == value) return
        prefs.edit().putBoolean("present", value).apply()
        CourseReceiptScheduler(context).schedule()
    }
    fun notified(key: String) = prefs.getBoolean("notified:$key", false)
    fun markNotified(key: String) { prefs.edit().putBoolean("notified:$key", true).apply() }
}

private const val COURSE_END = "com.comardom.alcyone.COURSE_END"
private const val COURSE_ANSWER = "com.comardom.alcyone.COURSE_ANSWER"
private const val CHANNEL = "course_receipts"

internal class CourseReceiptScheduler(private val context: Context) {
    private val alarms = requireNotNull(context.getSystemService(AlarmManager::class.java))
    private val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
    private val store = CourseActivityStore(context)

    private fun alarm(at: Long = 0L) = PendingIntent.getBroadcast(context, 0,
        Intent(context, CourseReceiptReceiver::class.java).setAction(COURSE_END).putExtra("at", at),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun schedule() {
        alarms.cancel(alarm())
        if ((!store.enabled || !store.present) && !AssistantJobs.active(context)) return
        val terms = TimetableStore.readAll(context)
        val now = System.currentTimeMillis()
        val today = GregorianCalendar().dateKey()
        for (table in terms) {
            var date = maxOf(today, table.start)
            val last = table.date(table.weeks, 7)
            while (date <= last) {
                val next = table.sessions(date).firstOrNull {
                    it.endAt > now && (AssistantJobs.active(context) || (!store.notified(it.key) && store.entry(it.key).actual.isBlank()))
                }
                if (next != null) {
                    val pending = alarm(next.endAt)
                    if (context.canScheduleAlarms()) {
                        try {
                            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.endAt, pending)
                            return
                        } catch (_: SecurityException) {
                            // Permission may be revoked between the check and registration.
                        }
                    }
                    alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.endAt, pending)
                    return
                }
                date = shiftDay(date, 1)
            }
        }
    }

    fun receive(intent: Intent) {
        val terms = TimetableStore.readAll(context)
        when (intent.action) {
            COURSE_ANSWER -> {
                val key = intent.getStringExtra("key") ?: return
                val date = intent.getIntExtra("date", 0)
                val answer = intent.getStringExtra("answer") ?: return
                if (answer !in courseActions || terms.none { table -> table.sessions(date).any { it.key == key } }) return
                val value = store.entry(key)
                store.save(key, value.copy(actual = answer, answeredAt = System.currentTimeMillis()))
            }
            COURSE_END -> {
                if ((!store.enabled || !store.present) && !AssistantJobs.active(context)) return
                val due = intent.getLongExtra("at", 0)
                val now = System.currentTimeMillis()
                val day = GregorianCalendar().dateKey()
                if (due > 0 && due <= now) {
                    val ended = terms.flatMap { it.sessions(day) }.filter { it.endAt in due..now }
                    if (ended.isNotEmpty() && AssistantJobs.active(context)) AssistantJobs.request(context, "课后")
                    if (store.present && store.enabled) for (session in ended) {
                        if (!store.notified(session.key) && store.entry(session.key).actual.isBlank()) notify(session)
                    }
                }
            }
        }
        schedule()
    }

    private fun notify(session: CourseSession) {
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "课后行为回执", NotificationManager.IMPORTANCE_HIGH))
        if (!manager.areNotificationsEnabled() || (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)) return
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        val plan = store.entry(session.key).plan
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_schedule_notification)
            .setContentTitle("${session.name} · 下课了")
            .setContentText(if (plan.isBlank()) "这节课做了什么？" else "计划：$plan · 实际做了什么？")
            .setContentIntent(open).setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
        for (answer in courseActions.take(3)) {
            val request = Intent(context, CourseReceiptReceiver::class.java).setAction(COURSE_ANSWER)
                .setData(Uri.Builder().scheme("alcyone").authority("course-receipt").appendPath(session.key).appendPath(answer).build())
                .putExtra("key", session.key).putExtra("date", session.date).putExtra("answer", answer)
            notification.addAction(0, answer, PendingIntent.getBroadcast(context, 0, request,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }
        manager.notify("course:${session.key}", 0, notification.build())
        store.markNotified(session.key)
    }
}

class CourseReceiptReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        CourseReceiptScheduler(context).receive(intent)
    }
}
