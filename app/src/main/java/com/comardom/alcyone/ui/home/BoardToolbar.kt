package com.comardom.alcyone.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.comardom.alcyone.ui.boardBackdrop
import kotlin.math.roundToInt
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.comardom.alcyone.ui.BoardWallpaper

@Composable
internal fun BoardSettings(
    onClose: () -> Unit,
    appearance: @Composable () -> Unit,
    gestures: @Composable () -> Unit,
    tools: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("设置", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    TextButton(onClick = onClose) { Text("完成") }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                    SettingsGroup("外观", appearance)
                    SettingsGroup("自由画板", gestures)
                    tools()
                }
            }
        }
    }
}

@Composable
internal fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    Text(title, Modifier.padding(start = 12.dp, top = 16.dp, bottom = 8.dp),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) { content() }
    }
}

@Composable
internal fun SettingRow(label: String, modifier: Modifier = Modifier, control: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        control()
    }
}

@Composable
internal fun SettingSwitch(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    SettingRow(label, Modifier.toggleable(checked, role = Role.Switch, onValueChange = change)) {
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
internal fun WallpaperSetting(
    wallpapers: List<BoardWallpaper>,
    selected: BoardWallpaper?,
    onSelect: (BoardWallpaper?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    SettingRow("壁纸") {
        Box {
            TextButton(onClick = { expanded = true }) { Text(selected?.label ?: "跟随主题") }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                for (option in listOf(null) + wallpapers) {
                    val label = option?.label ?: "跟随主题"
                    DropdownMenuItem(
                        text = { Text(if (option == selected) "✓ $label" else label) },
                        onClick = {
                            onSelect(option)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

// Keep progress reads local so slow playback never recomposes the entire board.
@Composable
internal fun FlipControls(
    playback: com.comardom.alcyone.ui.FlipPlayback, closing: Boolean, modifier: Modifier,
) {
    val progress = playback.progress
    if (!closing && progress >= 1f && !playback.paused) return
    Surface(modifier.statusBarsPadding().padding(horizontal = 8.dp), shape = MaterialTheme.shapes.medium) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { playback.paused = !playback.paused }) {
                Text(if (playback.paused) "继续" else "暂停")
            }
            Slider(
                value = progress,
                onValueChange = {
                    playback.paused = true
                    playback.progress = it
                },
                modifier = Modifier.weight(1f),
            )
            Text("${(progress * 100).toInt()}%", Modifier.width(48.dp))
            TextButton(onClick = {
                playback.paused = false
                playback.skip = true
            }) { Text("跳过") }
        }
    }
}

@Composable
internal fun GlassAppearanceSetting(
    label: String,
    appearance: com.comardom.alcyone.board.GlassAppearance,
    dark: Boolean,
    agenda: Boolean,
    backdrop: com.comardom.alcyone.ui.BoardBackdropStyle,
    change: (com.comardom.alcyone.board.GlassAppearance) -> Unit,
) {
    val defaults = if (agenda) com.comardom.alcyone.board.GlassAppearance.Agenda
        else com.comardom.alcyone.board.GlassAppearance.Calendar
    fun hex(rgb: Int) = rgb.toString(16).uppercase().padStart(6, '0')
    var expanded by remember { mutableStateOf(false) }
    SettingRow(label) {
        TextButton({ expanded = !expanded }) { Text(if (expanded) "收起" else "调整") }
    }
    if (!expanded) return
    var colorText by remember(appearance.rgb) { mutableStateOf(hex(appearance.rgb)) }
    var opacity by remember(appearance.opacity, dark) { mutableFloatStateOf(appearance.opacityPercent(dark, agenda).toFloat()) }
    val color = colorText.toIntOrNull(16)?.takeIf { colorText.length == 6 && it in 0..0xFFFFFF }
    val preview = appearance.copy(rgb = color ?: appearance.rgb, opacity = opacity.roundToInt())
    val glass = com.comardom.alcyone.ui.CalendarGlass(dark, agenda, preview)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().height(76.dp)
            .clip(MaterialTheme.shapes.small).boardBackdrop(backdrop)) {
            Row(Modifier.fillMaxSize()) {
                repeat(2) {
                    Box(Modifier.weight(1f).fillMaxHeight().background(Brush.verticalGradient(glass.cellColors)),
                        contentAlignment = Alignment.Center) {
                        Text(if (agenda) "日程" else "月历", color = glass.ink)
                    }
                }
            }
        }
        val palette = listOf("白色" to 0xFFFFFF, "冷蓝" to 0xA8CFFF, "暖粉" to 0xFFB9B9,
            "暖黄" to 0xFFE3B0, "浅绿" to 0xB4E3D0, "淡紫" to 0xC8BBF1)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            palette.forEach { (name, rgb) ->
                Box(Modifier.size(34.dp).clip(CircleShape)
                    .background(Color(0xFF000000.toInt() or rgb))
                    .border(if (preview.rgb == rgb) 2.dp else 1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                    .semantics { contentDescription = name }
                    .clickable { change(appearance.copy(rgb = rgb)) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = colorText,
                onValueChange = { value ->
                    val cleaned = value.trim().removePrefix("#").uppercase()
                    if (cleaned.length <= 6 && cleaned.all { it in "0123456789ABCDEF" }) {
                        colorText = cleaned
                        if (cleaned.length == 6) cleaned.toIntOrNull(16)?.let { change(appearance.copy(rgb = it)) }
                    }
                },
                label = { Text("玻璃颜色（HEX）") },
                prefix = { Text("#") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Box(Modifier.size(36.dp).clip(MaterialTheme.shapes.small)
                .background(Color(0xFF000000.toInt() or preview.rgb)))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("着色不透明度")
            Text("${opacity.roundToInt()}%")
        }
        Slider(value = opacity, onValueChange = { opacity = it },
            onValueChangeFinished = { change(appearance.copy(opacity = opacity.roundToInt())) },
            valueRange = 0f..100f)
        TextButton({ change(defaults); colorText = hex(defaults.rgb); opacity = defaults.opacityPercent(dark, agenda).toFloat() }) {
            Text("恢复默认")
        }
    }
}
