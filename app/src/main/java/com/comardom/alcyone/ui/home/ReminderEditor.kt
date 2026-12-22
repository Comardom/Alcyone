package com.comardom.alcyone.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import com.comardom.alcyone.data.*
import com.comardom.alcyone.ui.CalendarGlass
import java.util.Calendar
import java.util.GregorianCalendar

private val dayLabels = listOf("一", "二", "三", "四", "五", "六", "日")

internal fun Reminder.repeatLabel() = when (weekdays) {
    0 -> "单次"
    EVERY_DAY -> "每天"
    WEEKEND -> "周末"
    WORKDAYS -> "周一至周五"
    else -> "周" + dayLabels.filterIndexed { i, _ -> weekdays and (1 shl i) != 0 }.joinToString("、")
}

@Composable
internal fun ReminderList(
    draft: Schedule, glass: CalendarGlass, suggestions: List<Reminder>,
    ignore: (Reminder) -> Unit, update: (Schedule) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf<Reminder?>(null) }
    Column(Modifier.fillMaxWidth()) {
        for (rule in draft.reminders.sortedBy { it.minute ?: -1 }) {
            Row(Modifier.scheduleRow(glass).clickable { editing = rule }
                .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(rule.minute?.let(::clockText) ?: "仅确认", color = glass.ink, modifier = Modifier.width(76.dp))
                Column(Modifier.weight(1f)) {
                    Text(rule.repeatLabel(), color = glass.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (rule.alarm != null) Text(rule.alarmLabel(), style = MaterialTheme.typography.bodySmall,
                        color = glass.mutedInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(if (rule.confirm) "需确认  ›" else "仅提醒  ›", color = glass.mutedInk)
            }
        }
        for (proposal in suggestions) key(proposal.id) {
            if (draft.reminders.none(proposal::sameSlot)) {
                val dismiss by rememberUpdatedState(ignore)
                var drag by remember { mutableFloatStateOf(0f) }
                Row(Modifier.scheduleRow(glass).graphicsLayer { translationX = drag }
                    .background(Color(0x236666DF))
                    .pointerInput(proposal.id) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                if (kotlin.math.abs(drag) > size.width * .25f) dismiss(proposal)
                                drag = 0f
                            },
                            onDragCancel = { drag = 0f },
                        ) { change, distance -> change.consume(); drag += distance }
                    }.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { editing = proposal }) {
                        Text("建议 · " + (proposal.minute?.let(::clockText) ?: "仅回执") + " · " + proposal.repeatLabel(),
                            color = glass.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val action = if (proposal.alarm != null) proposal.alarmLabel() else if (proposal.minute != null) "通知" else ""
                        Text(action + if (proposal.confirm) "  需确认" else "  仅提醒", maxLines = 1,
                            style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
                    }
                    IconButton({
                        update(draft.withReminder(proposal))
                        ignore(proposal)
                    }, Modifier.semantics { contentDescription = "采纳建议" }) { Text("＋", style = MaterialTheme.typography.titleLarge) }
                }
            }
        }
        if (draft.reminders.any { it.alarm != null && (!it.systemClock || it.backupRing) && it.enabled }) AlarmAccess()
        TextButton(onClick = {
            val cal = GregorianCalendar().apply { add(Calendar.MINUTE, 10) }
            editing = Reminder(minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE), confirm = false)
        }, modifier = Modifier.scheduleRow(glass)) { Text("＋  添加提醒") }
    }
    editing?.let { initial ->
        var rule by rememberSaveable(initial.id) { mutableStateOf(initial) }
        var custom by rememberSaveable { mutableStateOf(initial.weekdays !in listOf(0, EVERY_DAY, WEEKEND)) }
        var alarmMode by rememberSaveable(initial.id) { mutableStateOf(initial.alarm != null) }
        var useClock by rememberSaveable(initial.id) { mutableStateOf(initial.alarm == null || initial.systemClock) }
        val previous = initial.alarm ?: AlarmSeries()
        var interval by rememberSaveable(initial.id) { mutableStateOf(previous.interval.toString()) }
        var count by rememberSaveable(initial.id) { mutableStateOf(previous.count.toString()) }
        var byEnd by rememberSaveable(initial.id) { mutableStateOf(false) }
        var last by rememberSaveable(initial.id) {
            mutableIntStateOf(((initial.minute ?: 540) + (previous.count - 1) * previous.interval) % 1440)
        }
        val alarm = if (alarmMode && rule.minute != null)
            parseSeries(requireNotNull(rule.minute), interval, count, last.takeIf { byEnd }) else null
        val changed = rule.copy(alarm = alarm, enabled = !alarmMode || useClock || rule.enabled, systemClock = alarmMode && useClock,
            backupRing = alarmMode && useClock && rule.backupRing)
        val configured = if (initial.minute != changed.minute || initial.weekdays != changed.weekdays ||
            initial.alarm != changed.alarm || initial.systemClock != changed.systemClock) changed.copy(stoppedDay = null) else changed
        val existing = draft.reminders.any { it.id == initial.id }
        val conflict = draft.reminders.any {
            it.id != rule.id && it.weekdays == rule.weekdays && it.minute == rule.minute
        }
        val past = !alarmMode && rule.minute != null && rule.once && rule.next(draft.date, System.currentTimeMillis()) == null &&
            draft.date !in rule.confirmations
        GlassDialog(
            onDismissRequest = { editing = null },
            title = { Text(if (existing) "编辑提醒" else "添加提醒") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (alarmMode) "首响" else "时间", Modifier.weight(1f))
                        TimeButton(rule.minute) { rule = rule.copy(minute = it) }
                        if (rule.minute != null) TextButton({
                            alarmMode = false
                            rule = rule.copy(minute = null, confirm = true, enabled = true)
                        }) { Text("仅确认") }
                    }
                    if (rule.minute != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(!alarmMode, { alarmMode = false }, { Text("通知") })
                            FilterChip(alarmMode, { alarmMode = true }, { Text("连环闹钟") })
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        for ((days, label) in listOf(0 to "单次", EVERY_DAY to "每天", WEEKEND to "周末")) {
                            FilterChip(!custom && rule.weekdays == days,
                                { custom = false; rule = rule.copy(weekdays = days) }, { Text(label) })
                        }
                    }
                    TextButton({ custom = !custom }) { Text("自选星期  " + if (custom) "⌃" else "⌄") }
                    if (custom) {
                        dayLabels.chunked(4).forEachIndexed { row, labels ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                labels.forEachIndexed { index, label ->
                                    val bit = 1 shl (row * 4 + index)
                                    FilterChip(rule.weekdays and bit != 0,
                                        { rule = rule.copy(weekdays = rule.weekdays xor bit) }, { Text(label) })
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("需要手动确认", Modifier.weight(1f))
                        Switch(rule.confirm, { rule = rule.copy(confirm = it) }, enabled = rule.minute != null)
                    }
                    if (alarmMode) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(useClock, { useClock = true }, { Text("系统时钟") })
                            FilterChip(!useClock, { useClock = false }, { Text("应用内响铃") })
                        }
                        if (useClock) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("同时用应用内闹钟兜底", Modifier.weight(1f))
                                Switch(rule.backupRing, { rule = rule.copy(backupRing = it) })
                            }
                            if (rule.backupRing) Text("手机时钟也设好时可能双响。核对后可在这里关闭兜底。")
                        }
                        if (existing && !useClock) Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("启用响铃", Modifier.weight(1f))
                            Switch(rule.enabled, { rule = rule.copy(enabled = it) })
                        }
                        AlarmEditor(configured, draft.date, interval, count, byEnd, last,
                            { interval = it }, { count = it }, { useEnd ->
                                if (useEnd != byEnd && alarm != null) {
                                    if (useEnd) {
                                        last = (requireNotNull(rule.minute) + alarm.interval * (alarm.count - 1)) % 1440
                                    } else count = alarm.count.toString()
                                }
                                byEnd = useEnd
                            }, { last = it })
                    }
                    if (configured.systemClock && alarm != null) {
                        val plan = draft.copy(reminders = listOf(configured)).clockPlans().single()
                        val now = GregorianCalendar()
                        if ((0 until plan.count).any { plan.timing(it, now) == ClockTiming.Later }) {
                            Text("手机时钟目前无法指定这组日期。保存后可开启后台自动发送，或现在选择应用内响铃。",
                                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    val hint = when {
                        conflict -> "已有相同时间和重复方式的提醒。"
                        custom && rule.weekdays == 0 -> "请至少选择一天。"
                        alarmMode && useClock -> "保存日程后，确认发送到手机时钟。删除日程会尝试解除单次闹钟。回执和修改不会关闭已发闹钟。"
                        alarmMode -> if (rule.confirm) "确认完成会停止本轮剩余响铃。" else "每次最多响 55 秒。"
                        past -> "该时刻已过，保存后只在时间线显示。"
                        rule.minute == null -> "只在时间线勾选，不发送通知。"
                        else -> "${rule.repeatLabel()} ${clockText(requireNotNull(rule.minute))}，按系统通知方式提醒。"
                    }
                    Text(hint, style = MaterialTheme.typography.bodySmall)
                    if (existing) TextButton({
                        update(draft.copy(reminders = draft.reminders.filterNot { it.id == rule.id }))
                        editing = null
                    }) { Text("移除这条提醒", color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton({
                    update(draft.withReminder(configured))
                    if (!existing) ignore(initial)
                    editing = null
                }, enabled = !conflict && (!alarmMode || alarm != null) && (!custom || rule.weekdays != 0)) { Text("确定") }
            },
            dismissButton = { TextButton({ editing = null }) { Text("取消") } },
        )
    }
}
