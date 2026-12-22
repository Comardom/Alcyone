package com.comardom.alcyone.ui.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.comardom.alcyone.data.*
import kotlinx.coroutines.*

@Composable
internal fun TimetableImportDialog(store: TimetableStore, source: Timetable, dismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val originalTerms = remember { store.terms }
    var text by remember { mutableStateOf("") }
    var image by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<TimetableImport?>(null) }
    var replace by remember { mutableStateOf(false) }
    var confirmReplace by remember { mutableStateOf(false) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try { text = withContext(Dispatchers.IO) { timetableFile(context, uri) }; error = "" }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "无法读取文件。" }
            finally { busy = false }
        }
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try { image = withContext(Dispatchers.IO) { timetableImage(context, uri) }; error = "" }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "无法读取课表截图。" }
            finally { busy = false }
        }
    }
    val proposal = result?.table
    val baseline = originalTerms.find { it.start == proposal?.start }
    val hasExisting = baseline != null
    val overlap = proposal != null && originalTerms.overlapsTerm(proposal)
    val sameTerm = proposal != null && baseline != null && proposal.start == baseline.start && proposal.weeks == baseline.weeks &&
        proposal.periods == baseline.periods
    val merged = remember(proposal, replace) {
        if (proposal == null) null else if (baseline == null || replace) proposal else if (sameTerm) {
            val combined = (baseline.lessons + proposal.lessons).distinctBy { it.copy(id = "") }
            baseline.copy(lessons = combined, holidays = (baseline.holidays.orEmpty() + proposal.holidays.orEmpty()).distinct())
        } else null
    }
    val canSave = merged?.valid() == true && !overlap && store.terms == originalTerms
    fun save() { if (canSave) { store.save(requireNotNull(merged)); dismiss() } }
    GlassDialog(onDismissRequest = { if (!busy) dismiss() }, title = { Text("AI 导入课程表") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (proposal == null) {
                    Text("粘贴 Excel 单元格、选取 XLSX/CSV 文件或课表截图。可补充学期首周、节次时间等信息。")
                    Row {
                        TextButton({ filePicker.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "text/*", "application/octet-stream")) }, enabled = !busy) { Text("选取表格") }
                        TextButton({ imagePicker.launch("image/*") }, enabled = !busy) { Text(if (image == null) "选取截图" else "更换截图") }
                    }
                    if (image != null) TextButton({ image = null }) { Text("移除已选截图") }
                    OutlinedTextField(text, { text = it; error = "" }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = { Text("课表原文 / 表格 / 补充说明") }, minLines = 5, maxLines = 10)
                    Text("分析会把所选资料发送给已配置的 AI 服务。截图需要模型支持图片输入。", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("识别到 ${proposal.lessons.size} 条课程安排 · ${proposal.weeks} 周 · ${proposal.periods.size} 节")
                    DateButton("第一周周一 · ", proposal.start) { date ->
                        result = result?.copy(table = proposal.copy(start = monday(date)))
                    }
                    Text("节次时间")
                    Text(proposal.periods.mapIndexed { i, p -> "${i + 1}. ${clockText(p.start)}–${clockText(p.end)}" }.joinToString("  ·  "),
                        style = MaterialTheme.typography.bodySmall)
                    result?.warnings.orEmpty().forEach { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (overlap) Text("与其他学期重叠，请核对日期。", color = MaterialTheme.colorScheme.error)
                    if (hasExisting) {
                        SettingSwitch("替换目标学期（含临时变动和假期）", replace) { replace = it }
                        if (!replace && !sameTerm) Text("学期或节次与当前课表不同，请修正资料或选择替换。", color = MaterialTheme.colorScheme.error)
                        else if (!replace && !canSave) Text("合并后存在课程冲突，请修改资料或选择替换。", color = MaterialTheme.colorScheme.error)
                    }
                    if (!proposal.valid()) Text("请核对学期和假期范围。", color = MaterialTheme.colorScheme.error)
                    if (store.terms != originalTerms) Text("课程表已发生变化，请关闭后重新导入。", color = MaterialTheme.colorScheme.error)
                    proposal.lessons.sortedWith(compareBy({ it.day }, { it.first }, { it.from })).forEach { lesson ->
                        HorizontalDivider()
                        Text(lesson.name, style = MaterialTheme.typography.titleMedium)
                        Text("周${"一二三四五六日"[lesson.day-1]} · 第${lesson.first}–${lesson.last}节 · 第${lesson.from}–${lesson.until}周 ${listOf("每周","单周","双周")[lesson.parity]}")
                        Text(listOf(lesson.room, lesson.teacher).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    }
                    proposal.holidays.orEmpty().forEach { Text("${it.name} · ${it.from}–${it.until}") }
                    TextButton({ result = null; replace = false }) { Text("返回修改资料") }
                }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton({
                if (proposal != null) {
                    if (hasExisting && replace) confirmReplace = true else save()
                } else scope.launch {
                    busy = true
                    error = ""
                    try { result = AnalysisStore(context).importTimetable(source, text, image) }
                    catch (e: CancellationException) { throw e }
                    catch (e: AnalysisError) { error = e.hint }
                    catch (_: Exception) { error = "分析失败，请检查网络和模型配置。" }
                    finally { busy = false }
                }
            }, enabled = !busy && if (proposal == null) (text.isNotBlank() || image != null) && text.length <= 64_000 else canSave) {
                Text(if (busy) "正在分析…" else if (proposal == null) "开始分析" else if (replace) "确认替换" else "保存课程")
            }
        }, dismissButton = { TextButton(dismiss, enabled = !busy) { Text("取消") } })
    if (confirmReplace) GlassDialog(onDismissRequest = { confirmReplace = false },
        title = { Text("替换 ${proposal?.start} 学期？") },
        text = { Text("仅此学期的固定课程、临时变动和假期将被替换。") },
        confirmButton = { TextButton({ confirmReplace = false; save() }, enabled = canSave) { Text("替换") } },
        dismissButton = { TextButton({ confirmReplace = false }) { Text("取消") } })
}
