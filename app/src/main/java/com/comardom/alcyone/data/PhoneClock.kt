package com.comardom.alcyone.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.AlarmClock
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

internal fun Context.alarmClocks(): Map<String, String> {
    val pm = packageManager
    return pm.queryIntentActivities(Intent(AlarmClock.ACTION_SET_ALARM), PackageManager.MATCH_DEFAULT_ONLY)
        .map { it.activityInfo.applicationInfo }
        .sortedByDescending { it.flags and ApplicationInfo.FLAG_SYSTEM != 0 }
        .associate { it.packageName to it.loadLabel(pm).toString() }
}

internal fun Context.supportsDismiss(target: String) = target.isNotBlank() &&
    Intent(AlarmClock.ACTION_DISMISS_ALARM).setPackage(target).resolveActivity(packageManager) != null

internal fun ClockBatch.request(index: Int, dismiss: Boolean): Intent {
    require(target.isNotBlank() && index in 0 until plan.count)
    val intent = if (dismiss) {
        require(index in sent)
        Intent(AlarmClock.ACTION_DISMISS_ALARM)
            .putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_LABEL)
            .putExtra(AlarmClock.EXTRA_MESSAGE, tag(index))
    } else {
        val time = plan.time(index)
        Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, time / 60)
            .putExtra(AlarmClock.EXTRA_MINUTES, time % 60)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label(index))
            .apply {
                if (plan.weekdays != 0) putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, ArrayList(plan.days(index)))
            }
    }
    return intent.setPackage(target).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
}

internal fun Context.dispatchClock(intent: Intent): String? = try {
    startActivity(intent)
    null
} catch (_: ActivityNotFoundException) {
    "此时钟不支持该操作，请打开手机时钟核对。"
} catch (_: SecurityException) {
    "系统拒绝了操作，请检查时钟权限。"
}

internal fun Context.openClock(target: String): String? {
    val show = Intent(AlarmClock.ACTION_SHOW_ALARMS).setPackage(target)
    return dispatchClock(if (show.resolveActivity(packageManager) != null) show
        else packageManager.getLaunchIntentForPackage(target) ?: show)
}

// Keep old labels after the source is edited or deleted. They can be used to
// find just the alarms sent by this app, including after a partial transfer.
internal class ClockLog(context: Context) {
    val prefs = context.getSharedPreferences("phone_clock_batches", Context.MODE_PRIVATE)
    var spacing: Int
        get() = prefs.getInt("spacing", 3)
        set(value) = prefs.edit { putInt("spacing", value) }

    fun save(batch: ClockBatch) {
        val p = batch.plan
        val json = JSONObject().put("schedule", p.scheduleId).put("rule", p.ruleId)
            .put("date", p.date).put("minute", p.minute).put("days", p.weekdays)
            .put("interval", p.interval).put("count", p.count)
            .put("title", batch.title).put("target", batch.target)
            .put("automatic", batch.automatic).put("failed", batch.failed)
            .put("checkedAt", batch.checkedAt).put("matched", batch.matched)
            .put("sent", JSONArray(batch.sent)).put("dismissed", JSONArray(batch.dismissed))
        prefs.edit { putString("batch-" + batch.token, json.toString()) }
    }

    fun forget(batch: ClockBatch) = prefs.edit { remove("batch-" + batch.token) }

    fun load(): List<ClockBatch> = prefs.all.mapNotNull { (key, raw) ->
        if (!key.startsWith("batch-") || raw !is String) return@mapNotNull null
        runCatching {
            val o = JSONObject(raw)
            fun indices(name: String) = o.getJSONArray(name).let { list ->
                (0 until list.length()).map { list.getInt(it) }.toSet()
            }
            val plan = ClockPlan(o.getString("schedule"), o.getString("rule"), o.getInt("date"),
                o.getInt("minute"), o.getInt("days"), o.getInt("interval"), o.getInt("count"))
            ClockBatch(plan, o.getString("title"), o.getString("target"), key.removePrefix("batch-"),
                indices("sent"), indices("dismissed"), o.optBoolean("automatic"),
                o.optLong("checkedAt"), o.optBoolean("matched"), o.optBoolean("failed"))
        }.getOrNull()
    }
}
