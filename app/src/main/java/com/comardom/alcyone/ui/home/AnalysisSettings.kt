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
import com.comardom.alcyone.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun AnalysisSettings(close: () -> Unit) {
    val context = LocalContext.current
    val store = remember { AnalysisStore(context) }
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf<AnalysisConfig?>(null) }
    var address by remember { mutableStateOf("https://api.openai.com/v1") }
    var model by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(store) {
        val result = withContext(Dispatchers.IO) { runCatching { store.load() } }
        current = result.getOrNull()
        current?.let { address = it.endpoint; model = it.model }
        if (result.isFailure) error = "无法读取旧配置，请重新填写。"
        busy = false
    }
    fun persist(clear: Boolean) {
        val config = if (clear) null else {
            val url = runCatching { chatEndpoint(address) }.getOrNull()
            val saved = current?.takeIf { chatEndpoint(it.endpoint) == url }
            val token = key.trim().ifBlank { saved?.key.orEmpty() }
            if (url == null || model.isBlank() || token.isEmpty() || token.any { it.code !in 33..126 }) {
                error = "请填写 HTTPS 地址、模型和密钥。更换地址需要重新输入密钥。"
                return
            }
            AnalysisConfig(address.trim(), model.trim(), token)
        }
        busy = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { if (config == null) store.clear() else store.save(config) }.isSuccess
            }
            if (ok) close() else { busy = false; error = "无法保存配置，请检查设备密钥库。" }
        }
    }
    GlassDialog(onDismissRequest = { if (!busy) close() }, title = { Text("AI 服务配置") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("使用兼容 OpenAI Chat Completions 的服务。日程分析与课程表导入共用此配置。主动分析时会将对应的输入数据发送到下方地址，可能产生费用。", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(address, { address = it }, enabled = !busy, label = { Text("接口地址") },
                    supportingText = { Text("填写包含版本的基础地址或完整接口地址") }, singleLine = true)
                OutlinedTextField(model, { model = it }, enabled = !busy, label = { Text("模型名称") }, singleLine = true)
                OutlinedTextField(key, { key = it }, enabled = !busy, label = { Text("API Key") },
                    placeholder = { if (current != null) Text("已保存，留空沿用") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true)
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                if (current != null) TextButton({ persist(true) }, enabled = !busy) { Text("清除本机配置") }
            }
        }, confirmButton = { TextButton({ persist(false) }, enabled = !busy) { Text("保存") } },
        dismissButton = { TextButton(close, enabled = !busy) { Text("取消") } })
}
