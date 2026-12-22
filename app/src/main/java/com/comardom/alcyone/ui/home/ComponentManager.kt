package com.comardom.alcyone.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.comardom.alcyone.board.BoardComponent
import com.comardom.alcyone.board.CalendarMonth
import com.comardom.alcyone.board.ComponentConfiguration
import com.comardom.alcyone.calendar.CalendarDataSource

@Composable
internal fun ComponentManager(
    components: List<BoardComponent>,
    currentMonth: CalendarMonth,
    onAddAgenda: (String?) -> Unit,
    onAddAssistant: () -> Unit,
    onAddTimetable: () -> Unit,
    onAddCalendar: () -> Unit,
    onLocate: (String) -> Unit,
    onConfigure: (String) -> Unit,
    onVisibility: (String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var consenting by remember { mutableStateOf(false) }
    if (consenting) {
        GlassDialog(
            onDismissRequest = { consenting = false },
            title = { Text("启用 AI 助手？") },
            text = { Text("添加后将首次分析，随后约每小时和下课后自动向设置中的 AI 服务发送今明两天的日程标题、时间、提醒和完成状态，以及课程名称、时间、计划和实际行为。可能产生 API 费用。后台仅生成建议。隐藏或删除最后一个助手即可暂停，重新显示会恢复。") },
            confirmButton = { TextButton(onAddAssistant) { Text("同意并添加") } },
            dismissButton = { TextButton({ consenting = false }) { Text("取消") } },
        )
        return
    }
    GlassDialog(
        onDismissRequest = onDismiss,
        title = { Text("组件管理") },
        text = {
            Column {
                Row {
                    TextButton(onClick = onAddCalendar) { Text("＋ 添加月历") }
                    TextButton({ onAddAgenda(null) }) { Text("＋ 独立日程") }
                }
                Row {
                    TextButton(onClick = onAddTimetable) { Text("＋ 添加课程表") }
                    TextButton({ consenting = true }) { Text("＋ AI 助手") }
                }
                if (components.isEmpty()) {
                    Text("暂无组件")
                } else {
                    LazyColumn(Modifier.heightIn(max = 400.dp)) {
                        items(components, key = { it.id }) { component ->
                            val config = component.configuration
                            val description = when (config) {
                                ComponentConfiguration.Assistant -> "共享建议 · 每小时及课后"
                                is ComponentConfiguration.Timetable -> config.week?.let { "课程表 · 第${it}周" } ?: "课程表 · 跟随本周"
                                is ComponentConfiguration.Calendar -> (config.month ?: currentMonth).let { "${it.year}年${it.month}月" }
                                is ComponentConfiguration.Agenda -> components.find { it.id == config.calendarId }
                                    ?.let { "跟随 ${it.title}" } ?: "独立日程"
                            }
                            Column(Modifier.padding(vertical = 6.dp)) {
                                Text(component.title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    description + if (component.hidden) " · 已隐藏" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    TextButton(onClick = { onLocate(component.id) }, enabled = !component.hidden) { Text("定位") }
                                    if (config is ComponentConfiguration.Calendar) {
                                        TextButton({ onAddAgenda(component.id) }) { Text("＋ 配套日程") }
                                    }
                                    if (config != ComponentConfiguration.Assistant) TextButton(onClick = { onConfigure(component.id) }) { Text("配置") }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    TextButton(onClick = { onVisibility(component.id) }) { Text(if (component.hidden) "显示" else "隐藏") }
                                    TextButton(onClick = { onDelete(component.id) }) { Text("删除") }
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } },
    )
}

@Composable
internal fun CalendarConfigurationDialog(
    component: BoardComponent,
    calendarData: CalendarDataSource,
    onSave: (BoardComponent) -> Unit,
    onDismiss: () -> Unit,
) {
    val config = component.configuration as ComponentConfiguration.Calendar
    var title by remember(component.id) { mutableStateOf(component.title) }
    var month by remember(component.id) { mutableStateOf(config.month) }
    val displayed = month ?: calendarData.currentMonth
    GlassDialog(
        onDismissRequest = onDismiss,
        title = { Text("月历配置") },
        text = {
            Column {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("组件名称") },
                    singleLine = true,
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { month = displayed.plusMonths(-1) }) { Text("‹") }
                    Text("${displayed.year}年${displayed.month}月")
                    TextButton(onClick = { month = displayed.plusMonths(1) }) { Text("›") }
                }
                TextButton(onClick = { month = null }) { Text(if (month == null) "正在跟随本月" else "跟随本月") }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(component.copy(
                    title = title.trim().ifEmpty { "月历" },
                    configuration = if (month == config.month) config else calendarData.changeMonth(config, month),
                ))
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
