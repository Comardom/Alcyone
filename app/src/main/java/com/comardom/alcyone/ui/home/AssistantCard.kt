package com.comardom.alcyone.ui.home

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.comardom.alcyone.data.*
import com.comardom.alcyone.ui.CalendarGlass
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

internal const val ASSISTANT_ROWS = 7

@Composable
internal fun AssistantCard(glass: CalendarGlass, today: Int) {
    val app = LocalContext.current.applicationContext
    val prefs = remember(app) { AssistantJobs.prefs(app) }
    var values by remember { mutableStateOf(prefs.all) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { store, _ -> values = store.all }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        values = prefs.all
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val time = values["time"] as? Long
    val stamp = time?.let { SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(it)) }
    var creating by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var requested by remember(time) { mutableStateOf(false) }
    CompositionLocalProvider(LocalContentColor provides glass.ink) {
        Column {
            Row(Modifier.scheduleRow(glass).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("AI 助手", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton({
                    AssistantJobs.request(app, "手动")
                    requested = true
                }) { Text("立即分析", color = glass.ink) }
            }
            Column(Modifier.scheduleRow(glass, ASSISTANT_ROWS - 2).verticalScroll(rememberScrollState()).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (requested && values["error"] == null) Text("已请求分析，等待系统调度与网络")
                if (notice.isNotEmpty()) Text(notice)
                values["error"]?.let { Text(it.toString()) }
                if (stamp != null) Text("$stamp · ${values["reason"]}建议", style = MaterialTheme.typography.labelMedium)
                Text(values["result"]?.toString() ?: "每小时和下课后整理今明两天的安排。")
            }
            TextButton({ creating = true }, Modifier.scheduleRow(glass)) { Text("用一句话添加日程", color = glass.ink) }
        }
    }
    if (creating) {
        val scope = rememberCoroutineScope()
        var input by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf("") }
        GlassDialog(
            onDismissRequest = { if (!busy) creating = false },
            title = { Text("一句话添加日程") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(input, { input = it.take(1000) }, enabled = !busy,
                        placeholder = { Text("明天下午三点开会，提前十分钟提醒") })
                    if (error.isNotEmpty()) Text(error)
                }
            },
            confirmButton = {
                TextButton({
                    busy = true
                    error = ""
                    scope.launch {
                        try {
                            val result = AnalysisStore(app).analyze(Schedule(date = today), input.trim())
                            val event = result.draft.edited(result.input)
                            require(event.canSave)
                            val ok = ScheduleRepository(app).save(event, delete = false, fromEditor = true)
                            notice = "已添加 ${event.date} · ${event.label}" + if (ok) "" else "，请检查提醒权限"
                            creating = false
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = (e as? AnalysisError)?.hint ?: "未能添加，请检查 AI 配置或补充日期和内容。"
                        } finally { busy = false }
                    }
                }, enabled = !busy && input.isNotBlank()) { Text(if (busy) "正在添加…" else "分析并直接添加") }
            },
            dismissButton = { TextButton({ creating = false }, enabled = !busy) { Text("取消") } },
        )
    }
}
