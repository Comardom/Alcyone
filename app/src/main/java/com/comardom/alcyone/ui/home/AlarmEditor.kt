package com.comardom.alcyone.ui.home

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.comardom.alcyone.data.AlarmSeries
import com.comardom.alcyone.data.Reminder
import com.comardom.alcyone.data.canScheduleAlarms
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun Reminder.alarmLabel(): String {
    if (!enabled) return "已停用"
    val series = alarm ?: return ""
    val count = series.ringCount(minute ?: 0, confirm && !once)
    val prefix = if (systemClock) "系统时钟 · " else ""
    return prefix + if (count == 1) "闹钟" else "每 ${series.interval} 分钟 · ${count} 次"
}

@Composable
internal fun AlarmAccess() {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(context.canScheduleAlarms()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = context.canScheduleAlarms() }
    if (!allowed && Build.VERSION.SDK_INT >= 31) {
        Text("尚未允许精确闹钟。设置可以保存，授权前不会响铃。",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        TextButton({
            val access = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri())
            try {
                context.startActivity(access)
            } catch (_: android.content.ActivityNotFoundException) {
                context.startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        }) { Text("打开「闹钟和提醒」设置") }
    }
}

@Composable
internal fun AlarmEditor(
    rule: Reminder,
    firstDay: Int,
    interval: String,
    count: String,
    byEnd: Boolean,
    last: Int,
    onInterval: (String) -> Unit,
    onCount: (String) -> Unit,
    onByEnd: (Boolean) -> Unit,
    onLast: (Int) -> Unit,
) {
    val first = rule.minute ?: return
    val number = KeyboardOptions(keyboardType = KeyboardType.Number)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!byEnd, { onByEnd(false) }, { Text("按次数") })
        FilterChip(byEnd, { onByEnd(true) }, { Text("按末响时间") })
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(interval, { if (it.length <= 4 && it.all(Char::isDigit)) onInterval(it) },
            Modifier.weight(1f), singleLine = true, label = { Text("间隔（分）") }, keyboardOptions = number)
        if (byEnd) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (last < first) "次日末响" else "末响", style = MaterialTheme.typography.labelMedium)
                TimeButton(last, onLast)
            }
        } else {
            OutlinedTextField(count, { if (it.length <= 4 && it.all(Char::isDigit)) onCount(it) },
                Modifier.weight(1f), singleLine = true, label = { Text("总次数") }, keyboardOptions = number)
        }
    }
    val alarm = rule.alarm
    if (alarm == null) {
        Text("间隔和次数须大于零，一轮跨度需小于 24 小时。", color = MaterialTheme.colorScheme.error)
        return
    }
    val rings = alarm.ringCount(first, rule.confirm && !rule.once)
    val preview = remember(first, alarm, rings) {
        (0 until rings).joinToString("  ·  ") { i ->
            val minute = first + i * alarm.interval
            (if (minute >= 1440) "次日 " else "") + clockText(minute % 1440)
        }
    }
    Text("共 $rings 次，包含首响", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelLarge)
    Text(preview, Modifier.heightIn(max = 96.dp).verticalScroll(rememberScrollState()),
        style = MaterialTheme.typography.bodyMedium)
    if (rings < alarm.count) Text("每日回执到午夜过期，跨日响铃已截断。", color = MaterialTheme.colorScheme.error)
    if (rule.enabled) {
        val next = rule.next(firstDay, System.currentTimeMillis())
        if (next != null) {
            val time = SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(next.at))
            val label = if (rule.systemClock) "计划时间" else "下一响"
            Text("$label  $time  ·  第 ${next.number} 次", style = MaterialTheme.typography.bodySmall)
        } else Text("没有待响的时刻", color = MaterialTheme.colorScheme.error)
        if (!rule.systemClock || rule.backupRing) AlarmAccess()
    }
}

internal fun parseSeries(first: Int, interval: String, count: String, last: Int?): AlarmSeries? {
    val step = interval.toIntOrNull()?.takeIf { it in 1..1439 } ?: return null
    if (last != null) return AlarmSeries.until(first, last, step)
    val n = count.toIntOrNull()?.takeIf { it in 1..1440 } ?: return null
    return if ((n - 1) * step < 1440) AlarmSeries(step, n) else null
}
