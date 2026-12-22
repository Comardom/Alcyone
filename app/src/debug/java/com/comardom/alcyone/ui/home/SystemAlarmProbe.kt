package com.comardom.alcyone.ui.home

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.AlarmClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar

private fun nowMinute() = Calendar.getInstance().let { it[Calendar.HOUR_OF_DAY] * 60 + it[Calendar.MINUTE] }

private fun SharedPreferences.loadBatch(defaultTarget: String): AlarmProbeBatch {
    val token = getString("token", null) ?: return AlarmProbeBatch(defaultTarget, (nowMinute() + 15) % 1440)
    return AlarmProbeBatch(getString("target", null).orEmpty(), getInt("first", 0), token,
        getInt("created", 0), getInt("dismissed", 0))
}

private fun SharedPreferences.saveBatch(batch: AlarmProbeBatch) = edit {
    putString("token", batch.token)
    putString("target", batch.target)
    putInt("first", batch.first)
    putInt("created", batch.created)
    putInt("dismissed", batch.dismissed)
}

private data class Operation(val dismiss: Boolean, val single: Int? = null)

private fun AlarmProbeBatch.request(index: Int, dismiss: Boolean): Intent {
    val intent = if (dismiss) {
        Intent(AlarmClock.ACTION_DISMISS_ALARM)
            .putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_LABEL)
    } else {
        Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, minute(index) / 60)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute(index) % 60)
    }
    return intent.setPackage(target)
        .putExtra(AlarmClock.EXTRA_MESSAGE, label(index))
        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
}

private fun Context.sendToClock(intent: Intent): String? = try {
    startActivity(intent)
    null
} catch (_: ActivityNotFoundException) {
    if (intent.action == AlarmClock.ACTION_DISMISS_ALARM)
        "该时钟没有可调用的 DISMISS_ALARM 入口，请手动删除测试闹钟。"
    else "该时钟没有提供此操作，请手动打开时钟核对。"
} catch (_: SecurityException) {
    "系统拒绝了请求，请检查时钟权限。"
}

@Composable
internal fun SystemAlarmProbe(onClose: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val prefs = remember { context.getSharedPreferences("debug_clock_probe", Context.MODE_PRIVATE) }
    val clocks = remember {
        val pm = context.packageManager
        pm.queryIntentActivities(Intent(AlarmClock.ACTION_SET_ALARM), PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo.applicationInfo }
            .sortedByDescending { it.flags and ApplicationInfo.FLAG_SYSTEM != 0 }
            .associate { it.packageName to it.loadLabel(pm).toString() }
    }
    var batch by remember { mutableStateOf(prefs.loadBatch(clocks.keys.firstOrNull().orEmpty())) }
    var running by remember { mutableStateOf<Operation?>(null) }
    var retry by remember { mutableStateOf<Operation?>(null) }
    var spacing by remember { mutableIntStateOf(prefs.getInt("spacing", 3)) }
    var lastAction by remember { mutableLongStateOf(0L) }
    var status by remember { mutableStateOf("") }
    var verified by remember(batch.token, batch.created) { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    val hasTarget = batch.target in clocks
    val detectedDismiss = remember(batch.target) {
        Intent(AlarmClock.ACTION_DISMISS_ALARM).setPackage(batch.target)
            .resolveActivity(context.packageManager) != null
    }
    val idle = running == null

    // Even a skip-UI request can briefly launch the clock. Give it a full interval
    // after returning, including when the user switches from creation to dismissal.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (lastAction != 0L) lastAction = SystemClock.elapsedRealtime()
    }

    LaunchedEffect(running) {
        val operation = running ?: return@LaunchedEffect
        val dismiss = operation.dismiss
        val name = if (dismiss) "解除" else "创建"
        while (true) {
            val index = operation.single ?: batch.nextIndex(dismiss) ?: break
            val next = batch.dispatched(dismiss, index)
            if (lifecycle.currentState != Lifecycle.State.RESUMED &&
                withTimeoutOrNull(2500) { lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED } } == null) {
                status = "已暂停。请先核对上一次请求，再继续操作。"
                break
            }
            val remaining = lastAction + spacing * 1000L - SystemClock.elapsedRealtime()
            if (lastAction != 0L && remaining > 0) {
                status = "${(remaining + 999) / 1000} 秒后发送第 ${index + 1} 条$name 请求"
                delay(minOf(1000L, remaining))
                continue
            }
            if (!dismiss && !batch.canStartAt(nowMinute())) {
                status = "首响太近或已过，请换个时间，避免部分闹钟排到明天。"
                break
            }
            val error = context.sendToClock(batch.request(index, dismiss))
            if (error != null) {
                status = "第 ${index + 1} 条未发出。$error"
                break
            }
            lastAction = SystemClock.elapsedRealtime()
            batch = next
            prefs.saveBatch(batch)
            status = "第 ${index + 1} 条$name 请求已发出，请在时钟里核对结果。"
            if (operation.single != null) break
        }
        running = null
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("系统闹钟测试") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!hasTarget) Text("找不到可用的时钟应用。", color = MaterialTheme.colorScheme.error)
                for ((pkg, name) in clocks) {
                    if (batch.created != 0 && pkg != batch.target) continue
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (clocks.size > 1 && batch.created == 0) RadioButton(pkg == batch.target,
                            { batch = batch.copy(target = pkg) }, enabled = idle)
                        Text("$name · $pkg", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text("每 5 分钟一次，共 3 次。请求跳过时钟界面，闹钟到点会真实响铃。请避开已有闹钟。")
                Text("请求间隔", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (seconds in listOf(1, 3, 5)) {
                        FilterChip(spacing == seconds, {
                            spacing = seconds
                            prefs.edit { putInt("spacing", seconds) }
                        }, { Text("$seconds 秒") }, enabled = idle)
                    }
                }
                if (idle && batch.created == 0) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("首响时间")
                    TimeButton(batch.first) { batch = batch.copy(first = it) }
                }
                HorizontalDivider()
                repeat(PROBE_SIZE) { i ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(clockText(batch.minute(i)))
                        Text(batch.label(i))
                        val dismissed = batch.wasSent(true, i)
                        val sent = batch.wasSent(false, i)
                        if (dismissed || (sent && batch.dismissed == 0)) {
                            TextButton({ retry = Operation(dismissed, i) }, enabled = idle) {
                                Text(if (dismissed) "重试解除" else "重试创建")
                            }
                        } else Text(if (sent) "已发创建" else "待发送", style = MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider()
                if (status.isNotEmpty()) Text(status, color = MaterialTheme.colorScheme.primary)
                if (batch.nextIndex(false) != null) {
                    if (batch.created == 0) {
                        Text("首次可能要求打开时钟。建议先单发一条，核对后继续。")
                        OutlinedButton({ running = Operation(false, 0) }, Modifier.fillMaxWidth(), enabled = idle && hasTarget) {
                            Text("只创建第 1 条")
                        }
                    }
                    Button({ running = Operation(false) }, Modifier.fillMaxWidth(), enabled = idle && hasTarget) {
                        Text(if (batch.created == 0) "批量创建" else "继续创建剩余 ${PROBE_SIZE - batch.created} 条")
                    }
                }
                if (batch.target.isNotBlank()) OutlinedButton({
                    status = context.sendToClock(Intent(AlarmClock.ACTION_SHOW_ALARMS).setPackage(batch.target)).orEmpty()
                }, Modifier.fillMaxWidth(), enabled = idle) { Text("打开时钟核对") }
                if (!detectedDismiss && batch.target.isNotBlank()) {
                    Text("未检测到解除接口，仍可尝试按标签解除。失败时请手动删除。", color = MaterialTheme.colorScheme.error)
                }
                if (batch.nextIndex(true) != null) {
                    Text("仅解除已核对的测试标签。请检查记录是消失、仅关闭，还是没有变化。")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(verified, { verified = it }, enabled = idle)
                        Text("已在时钟核对本轮测试标签")
                    }
                    OutlinedButton({ running = Operation(true) }, Modifier.fillMaxWidth(), enabled = idle && verified) {
                        Text(if (batch.dismissed == 0) "批量解除测试闹钟" else "继续解除")
                    }
                } else if (batch.created == 0) {
                    OutlinedButton({}, Modifier.fillMaxWidth(), enabled = false) { Text("创建后可测试批量解除") }
                } else {
                    Text("解除请求已全部发出。若仍有闹钟开启，可单独重试解除。")
                }
                if (!idle) TextButton({ running = null; status = "已停止发送。" }) { Text("停止发送") }
                if (batch.created > 0) TextButton({ resetting = true }, enabled = idle) { Text("清空测试记录，开始新一轮") }
            }
        },
        confirmButton = { TextButton(onClose) { Text(if (idle) "关闭" else "停止并关闭") } },
    )
    retry?.let { action ->
        val index = requireNotNull(action.single)
        val label = batch.label(index)
        AlertDialog(
            onDismissRequest = { retry = null },
            title = { Text("核对 ${clockText(batch.minute(index))} · $label") },
            text = {
                Text(if (action.dismiss) "请确认该测试标签仍存在且闹钟处于开启状态。只会重新发送这一条解除请求。"
                    else "请确认时钟里没有该标签，避免重复创建。只会重新发送这一条创建请求。")
            },
            confirmButton = { TextButton({ retry = null; running = action }) { Text("已核对，重试") } },
            dismissButton = { TextButton({ retry = null }) { Text("取消") } },
        )
    }
    if (resetting) AlertDialog(
        onDismissRequest = { resetting = false },
        title = { Text("已清理测试闹钟？") },
        text = { Text("清空记录会丢失本轮标签，系统时钟里的闹钟仍会保留。请先确认没有残留。") },
        confirmButton = { TextButton({
            prefs.edit { clear(); putInt("spacing", spacing) }
            batch = prefs.loadBatch(clocks.keys.firstOrNull().orEmpty())
            status = ""
            resetting = false
        }) { Text("已核对，清空记录") } },
        dismissButton = { TextButton({ resetting = false }) { Text("取消") } },
    )
}
