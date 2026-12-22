package com.comardom.alcyone.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.comardom.alcyone.data.*
import kotlinx.coroutines.*

@Composable
internal fun BridgeSettings(table: TimetableStore, repository: ScheduleRepository, visible: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val storage = remember { AnalysisStore(context.applicationContext, "bridge") }
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf<AnalysisConfig?>(null) }
    var url by remember { mutableStateOf("https://comardom.top/alcyone") }
    var token by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("未连接") }
    var editing by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf("") }
    var lastResult by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(true) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(storage) {
        try {
            config = withContext(Dispatchers.IO) { storage.load() }
            config?.let { url = it.endpoint }
        } catch (_: Exception) { status = "请重新配置手机凭证" }
        finally { busy = false }
    }
    LaunchedEffect(config, retry, lifecycle) {
        val active = config ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            status = "正在检查连接…"
            while (isActive) {
                try {
                    val result = syncBridge(active, table, repository)
                    checked = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.CHINA).format(java.util.Date())
                    if (result != null) lastResult = result
                    status = "已连接"
                } catch (e: CancellationException) { throw e }
                catch (e: AnalysisError) { status = e.hint }
                catch (_: Exception) { status = "连接失败，稍后重试" }
                delay(15000)
            }
        }
    }
    LaunchedEffect(visible) {
        if (!visible) {
            editing = false
            token = ""
            config?.let { url = it.endpoint }
        }
    }
    if (!visible) return
    val showFields = config == null || editing
    GlassDialog(onDismissRequest = close, dismissButton = { TextButton(close) { Text("完成") } }, title = { Text("Muse 同步") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(status, style = MaterialTheme.typography.titleMedium)
                if (config != null) {
                    Text(if (checked.isEmpty()) "应用在前台时每 15 秒同步一次" else "上次检查 $checked · 前台每 15 秒同步")
                    if (lastResult.isNotBlank()) Text("最近操作 · $lastResult")
                }
                if (showFields) {
                    OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                        label = { Text("HTTPS 服务地址") })
                    OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), label = { Text("手机凭证") })
                    if (config != null) TextButton({
                        storage.clear()
                        config = null
                        token = ""
                        checked = ""
                        lastResult = ""
                        status = "已断开"
                    }, enabled = !busy) { Text("断开并清除凭证") }
                } else TextButton({ editing = true }) { Text("连接设置") }
            }
        }, confirmButton = {
            if (!showFields) TextButton({ retry++ }, enabled = !busy) { Text("立即同步") }
            else TextButton({
            val endpoint = runCatching { bridgeUrl(url) }.getOrNull()
            val key = token.trim()
            if (endpoint == null || !key.matches(Regex("[A-Za-z0-9_-]{32,128}"))) {
                status = "请检查 HTTPS 地址和手机凭证"
            } else {
                busy = true
                scope.launch {
                    try {
                        val next = AnalysisConfig(endpoint, "", key)
                        withContext(Dispatchers.IO) { storage.save(next) }
                        token = ""
                        editing = false
                        lastResult = ""
                        checked = ""
                        status = "正在连接"
                        config = next
                    } catch (_: Exception) { status = "凭证保存失败" }
                    finally { busy = false }
                }
            }
        }, enabled = !busy) { Text("保存并开启前台自动同步") } })
}
