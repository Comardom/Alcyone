package com.comardom.alcyone.ui.home

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.comardom.alcyone.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import android.content.SharedPreferences
import kotlinx.coroutines.flow.first
import java.util.GregorianCalendar

@Composable
internal fun ClockTransfers(records: List<Schedule>, scheduleId: String, close: () -> Unit) {
    val context = LocalContext.current
    val log = remember { ClockLog(context) }
    val clocks = remember { context.alarmClocks() }
    var history by remember { mutableStateOf(log.load()) }
    DisposableEffect(log) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, name ->
            if (name?.startsWith("batch-") == true) history = log.load()
        }
        log.prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { log.prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val active = remember(records) {
        records.flatMap { item -> item.clockPlans().map { it to item.label } }.toMap()
    }
    val batches = remember(active, history, scheduleId) {
        val pending = active.mapNotNull { (plan, title) ->
            if (history.any { it.plan == plan }) null
            else ClockBatch(plan, title, clocks.keys.firstOrNull().orEmpty())
        }
        (pending + history).filter { scheduleId.isEmpty() || it.plan.scheduleId == scheduleId }
            .sortedByDescending { it.plan in active }
    }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val batch = batches.find { it.plan.key == selected } ?: batches.singleOrNull()
    if (batch == null) {
        GlassDialog(onDismissRequest = close, title = { Text("系统时钟") }, text = {
            LazyColumn {
                if (batches.isEmpty()) item { Text("在日程中添加提醒，选择「连环闹钟」和「系统时钟」。") }
                items(batches, key = { it.token }) { entry ->
                    val state = if (entry.plan !in active) "旧批次，需核对" else if (entry.failed) "发送失败" else if (entry.automatic) "自动发送 · 已发 ${entry.sent.size}/${entry.plan.count}" else "已发 ${entry.sent.size}/${entry.plan.count}"
                    TextButton({ selected = entry.plan.key }, Modifier.fillMaxWidth()) {
                        Text("${entry.title} · ${clockText(entry.plan.minute)}\n$state")
                    }
                }
            }
        }, confirmButton = { TextButton(close) { Text("关闭") } })
    } else key(batch.plan.key, batch.token) {
        ClockTransfer(batch, batch.plan in active, clocks, log,
            back = { if (batches.size > 1) selected = null else close() },
            refresh = { history = log.load(); selected = null })
    }
}

private data class Transfer(val indices: List<Int>, val dismiss: Boolean = false)

@Composable
private fun ClockTransfer(
    initial: ClockBatch, active: Boolean, clocks: Map<String, String>, log: ClockLog,
    back: () -> Unit, refresh: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var batch by remember { mutableStateOf(initial) }
    val scope = rememberCoroutineScope()
    val queue = remember { ClockQueue(context) }
    LaunchedEffect(initial) { batch = initial }
    val plan = batch.plan
    var operation by remember { mutableStateOf<Transfer?>(null) }
    var confirm by remember { mutableStateOf<Transfer?>(null) }
    var forgetting by remember { mutableStateOf(false) }
    var spacing by remember { mutableIntStateOf(log.spacing) }
    var lastAction by rememberSaveable { mutableLongStateOf(0L) }
    var status by remember { mutableStateOf("") }
    var now by remember { mutableStateOf(GregorianCalendar()) }
    val idle = operation == null
    val canDismiss = remember(batch.target) { context.supportsDismiss(batch.target) }
    val pending = remember(batch, now) { batch.pending(false, now) }
    val waiting = remember(pending, now) { pending.any { plan.timing(it, now) == ClockTiming.Later } }
    val canCreate = active && !batch.automatic && !waiting && batch.target in clocks && batch.dismissed.isEmpty()
    val currentActive by rememberUpdatedState(active)

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        now = GregorianCalendar()
        if (lastAction != 0L) lastAction = SystemClock.elapsedRealtime()
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            now = GregorianCalendar()
        }
    }
    // Never launch a clock activity in the background. If a vendor ignores
    // SKIP_UI, continue only after returning to this screen and waiting again.
    LaunchedEffect(operation) {
        val op = operation ?: return@LaunchedEffect
        for (index in op.indices) {
            while (true) {
                lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED }
                val wait = lastAction + spacing * 1000L - SystemClock.elapsedRealtime()
                if (lastAction == 0L || wait <= 0) break
                status = "${(wait + 999) / 1000} 秒后发送第 ${index + 1} 条"
                delay(minOf(wait, 1000L))
            }
            if (!op.dismiss && (!currentActive || plan.timing(index, GregorianCalendar()) != ClockTiming.Ready)) {
                now = GregorianCalendar()
                status = "发送已暂停，时间或日程已变化，请核对剩余闹钟。"
                break
            }
            val error = context.dispatchClock(batch.request(index, op.dismiss))
            if (error != null) {
                status = "第 ${index + 1} 条未发出。$error"
                break
            }
            lastAction = SystemClock.elapsedRealtime()
            batch = batch.dispatched(index, op.dismiss)
            log.save(batch)
            status = "第 ${index + 1} 条${if (op.dismiss) "解除" else "创建"}请求已发出，请在时钟中核对。"
        }
        operation = null
    }
    fun leave() { operation = null; refresh(); back() }

    GlassDialog(
        onDismissRequest = ::leave,
        title = { Text("系统时钟 · ${batch.title}", maxLines = 2) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${plan.date / 10000}年${plan.date / 100 % 100}月${plan.date % 100}日 · " +
                    Reminder(weekdays = plan.weekdays).repeatLabel() + " · 共 ${plan.count} 次")
                if (!active) Text("日程已修改或删除。旧闹钟仍可能响铃，请核对并清理。", color = MaterialTheme.colorScheme.error)
                if (batch.target !in clocks) Text("找不到可用的时钟应用。", color = MaterialTheme.colorScheme.error)
                if (clocks.size > 1 && batch.sent.isEmpty() && !batch.automatic) {
                    clocks.forEach { (pkg, name) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(batch.target == pkg, { batch = batch.copy(target = pkg) }, enabled = idle)
                            Text("$name · $pkg", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else Text(clocks[batch.target] ?: batch.target, style = MaterialTheme.typography.labelMedium)
                Text("已发创建 ${batch.sent.size} 条，解除 ${batch.dismissed.size} 条。发送记录不代表时钟已执行。",
                    style = MaterialTheme.typography.bodySmall)
                if (batch.checkedAt > 0) {
                    val time = java.text.SimpleDateFormat("M月d日 HH:mm", java.util.Locale.CHINA)
                        .format(java.util.Date(batch.checkedAt))
                    Text("最近核对 $time · " + if (batch.matched) "时钟与时间吻合，无法核对标签" else "无法确认，建议打开时钟检查")
                }
                if (batch.failed) Text("上次后台发送失败，请手动核对。", color = MaterialTheme.colorScheme.error)
                if (idle && active && batch.dismissed.isEmpty() && (batch.automatic || pending.isNotEmpty() && batch.target in clocks)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("后台自动发送", Modifier.weight(1f))
                        Switch(batch.automatic, { enabled ->
                            scope.launch {
                                reminderLock.withLock {
                                    val latest = log.load().find { it.token == batch.token } ?: batch
                                    val changed = latest.copy(automatic = enabled, failed = false, target = batch.target)
                                    queue.arm(changed)
                                    batch = changed
                                    log.save(changed)
                                }
                            }
                        })
                    }
                    Text("进入可设时段后逐条尝试，可能打开时钟或被系统拦截。响铃前约两分钟尝试核对下一响，结果仅供参考。", style = MaterialTheme.typography.bodySmall)
                    if (batch.automatic) {
                        val next = batch.nextTransfer(now)
                        if (next != null) {
                            val time = java.text.SimpleDateFormat("M月d日 HH:mm", java.util.Locale.CHINA)
                                .format(java.util.Date(next.second))
                            Text("预计发送第 ${next.first + 1} 条 · $time 起")
                        }
                        Text("可直接关闭此页。手动发送或解除前请先关闭自动发送。")
                    }
                }
                if (active && waiting && !batch.automatic) Text("目前无法整批发送。可以打开后台自动发送，或稍后在设置中手动发送。",
                    color = MaterialTheme.colorScheme.error)
                if (batch.sent.isEmpty() && pending.isEmpty()) Text("本轮时间已过，未创建闹钟。")
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 166.dp)) {
                    items(plan.count) { i ->
                        val sent = i in batch.sent
                        val dismissed = i in batch.dismissed
                        val timing = plan.timing(i, now)
                        val retry = idle && sent && if (dismissed) canDismiss else canCreate && timing == ClockTiming.Ready
                        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text((if (plan.dateOffset(i) == 1) "次日 " else "") + clockText(plan.time(i)))
                                Text(batch.tag(i), style = MaterialTheme.typography.labelSmall)
                            }
                            val label = when {
                                dismissed -> "已发解除"
                                sent -> "已发创建"
                                !active || batch.dismissed.isNotEmpty() -> "未发送"
                                timing == ClockTiming.Passed -> "已过"
                                timing == ClockTiming.Later -> "未到可设时间"
                                else -> "待发送"
                            }
                            if (retry) TextButton({ confirm = Transfer(listOf(i), dismissed) }) {
                                Text("$label · 重试")
                            } else Text(label, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (status.isNotEmpty()) Text(status, color = MaterialTheme.colorScheme.primary)
                if (!idle) Text("请保持本页打开。若跳转至时钟，返回后继续。")
                if (idle && batch.target.isNotBlank()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (seconds in listOf(1, 3, 5)) FilterChip(spacing == seconds, {
                            spacing = seconds
                            log.spacing = seconds
                        }, { Text("间隔 $seconds 秒") })
                    }
                    if (active && !batch.automatic && pending.isNotEmpty()) {
                        if (batch.sent.isEmpty() && pending.size > 1) OutlinedButton({
                            operation = Transfer(pending.take(1))
                        }, Modifier.fillMaxWidth(), enabled = canCreate) { Text("先发送一条核对") }
                        Button({ operation = Transfer(pending) }, Modifier.fillMaxWidth(), enabled = canCreate) {
                            Text("发送 ${pending.size} 条到时钟")
                        }
                    }
                    OutlinedButton({
                        status = context.openClock(batch.target).orEmpty()
                    }, Modifier.fillMaxWidth()) { Text("打开时钟核对") }
                    if (!batch.automatic && batch.sent.isNotEmpty()) {
                        if (canDismiss && batch.sent != batch.dismissed) {
                            TextButton({ confirm = Transfer(batch.pending(true), true) }) { Text("按标签批量解除") }
                        } else if (!canDismiss) Text("时钟未提供解除接口，请在时钟里手动处理。")
                        TextButton({ forgetting = true }) { Text("清除本地发送记录") }
                    }
                }
            }
        },
        confirmButton = {
            if (idle) TextButton(::leave) { Text("完成") }
            else TextButton({ operation = null; status = "已停止发送，之前发出的请求仍有效。" }) { Text("停止发送") }
        },
    )
    confirm?.let { op ->
        GlassDialog(onDismissRequest = { confirm = null },
            title = { Text(if (op.dismiss) "解除 ${op.indices.size} 条闹钟？" else "重新发送？") },
            text = { Text(if (op.dismiss) "请确认手机时钟里的标签与本批次一致。解除不一定会删除重复闹钟，请在时钟中核对。"
                else "请确认时钟中没有 ${batch.tag(op.indices.single())}，以免重复创建。") },
            confirmButton = { TextButton({ confirm = null; operation = op }) { Text("已核对，继续") } },
            dismissButton = { TextButton({ confirm = null }) { Text("取消") } })
    }
    if (forgetting) GlassDialog(onDismissRequest = { forgetting = false },
        title = { Text("清除发送记录？") },
        text = { Text("这不会关闭手机时钟里的闹钟。请先核对并清理，避免下次重复发送。") },
        confirmButton = { TextButton({ log.forget(batch); forgetting = false; refresh() }) { Text("已核对，清除") } },
        dismissButton = { TextButton({ forgetting = false }) { Text("取消") } })
}

// Deletion is confirmed in the editor. Only send while this screen is in
// front, pausing between requests if a vendor clock opens its own activity.
@Composable
internal fun DeletedClockCleanup(scheduleId: String, close: () -> Unit, review: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val log = remember { ClockLog(context) }
    val batches = remember(scheduleId) {
        log.load().filter { it.plan.scheduleId == scheduleId && it.sent.isNotEmpty() }
    }
    if (batches.isEmpty()) {
        LaunchedEffect(scheduleId) { close() }
        return
    }
    val requests = remember(batches) {
        batches.filter { context.supportsDismiss(it.target) }.flatMap { batch ->
            batch.autoDismissIndices(scheduleId).map { batch.token to it }
        }
    }
    var sent by remember { mutableIntStateOf(0) }
    var done by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var last by rememberSaveable { mutableLongStateOf(0L) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (last != 0L) last = SystemClock.elapsedRealtime()
    }
    LaunchedEffect(scheduleId) {
        for ((token, index) in requests) {
            while (true) {
                lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED }
                val wait = last + log.spacing * 1000L - SystemClock.elapsedRealtime()
                if (last == 0L || wait <= 0) break
                delay(wait)
            }
            val batch = log.load().find { it.token == token } ?: continue
            if (index !in batch.autoDismissIndices(scheduleId)) continue
            error = context.dispatchClock(batch.request(index, true))
            if (error != null) break
            log.save(batch.dispatched(index, true))
            last = SystemClock.elapsedRealtime()
            sent++
        }
        done = true
    }
    GlassDialog(
        onDismissRequest = close,
        title = { Text(if (done) "日程已删除" else "正在解除单次闹钟") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (requests.isNotEmpty()) Text("本次已发解除请求 $sent / ${requests.size}。")
                if (!done) Text("请保持本页打开。若跳转至时钟，返回后继续。")
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (batches.any { it.plan.weekdays != 0 }) Text("重复闹钟仍可能响铃，请在手机时钟中关闭。")
                if (batches.any { it.plan.weekdays == 0 && !context.supportsDismiss(it.target) })
                    Text("有时钟不支持自动解除，请手动关闭。")
                if (done) Text("手机时钟不回报解除结果，请核对。")
            }
        },
        confirmButton = { TextButton(close) { Text(if (done) "完成" else "停止发送") } },
        dismissButton = { if (done) TextButton(review) { Text("查看批次") } },
    )
}
