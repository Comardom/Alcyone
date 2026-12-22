package com.comardom.alcyone.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.util.GregorianCalendar

internal const val TRANSFER = "com.comardom.alcyone.TRANSFER_CLOCK"

// Keep only one pending wakeup per batch. The receiver validates both the
// current schedule and the next eligible time again after each wakeup.
internal class ClockQueue(private val context: Context) {
    private val manager = requireNotNull(context.getSystemService(AlarmManager::class.java))
    private val log = ClockLog(context)

    private fun wake(token: String): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction(TRANSFER).setData(Uri.parse("alcyone://clock/$token"))
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    fun arm(batch: ClockBatch) {
        val transfer = batch.nextTransfer(GregorianCalendar())?.second
        val check = batch.nextCheck(System.currentTimeMillis())?.minus(120_000L)
        val next = listOfNotNull(transfer, check).minOrNull()
        val intent = wake(batch.token)
        if (next == null) return manager.cancel(intent)
        val at = maxOf(next, System.currentTimeMillis() + log.spacing * 1000L)
        if (next == check && context.canScheduleAlarms()) {
            try {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
                return
            } catch (_: SecurityException) {
                // Permission may be revoked between the check and the call.
            }
        }
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
    }

    fun reconcile(records: List<Schedule>, only: String? = null) {
        val active = records.flatMap { it.clockPlans() }.toSet()
        for (batch in log.load()) {
            if (!batch.automatic || only != null && only != batch.plan.scheduleId) continue
            if (batch.plan in active) arm(batch)
            else {
                manager.cancel(wake(batch.token))
                if (batch.sent.isEmpty()) log.forget(batch) else log.save(batch.copy(automatic = false))
            }
        }
    }

    fun deliver(token: String?, records: List<Schedule>) {
        val batch = log.load().find { it.token == token && it.automatic } ?: return
        val item = records.find { it.id == batch.plan.scheduleId } ?: return
        if (batch.plan !in item.clockPlans()) return
        val now = GregorianCalendar()
        val check = batch.nextCheck(now.timeInMillis)
        if (check != null && check - 120_000L <= now.timeInMillis) {
            val upcoming = manager.nextAlarmClock
            val match = upcoming?.triggerTime == check && upcoming.showIntent?.creatorPackage == batch.target
            val result = batch.copy(checkedAt = check, matched = match)
            log.save(result)
            return arm(result)
        }
        val (index, at) = batch.nextTransfer(now) ?: return arm(batch)
        if (at > now.timeInMillis) return arm(batch)
        val error = context.dispatchClock(batch.request(index, false).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val updated = if (error == null) batch.dispatched(index, false)
            else batch.copy(automatic = false, failed = true)
        log.save(updated)
        arm(updated)
    }
}
