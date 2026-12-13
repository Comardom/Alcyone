package com.comardom.alcyone

import android.content.pm.ApplicationInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.comardom.alcyone.ui.acrylicSurface
import com.comardom.alcyone.ui.BoardWallpaper
import com.comardom.alcyone.ui.boardBackdrop
import com.comardom.alcyone.ui.CalendarBody
import com.comardom.alcyone.ui.DialBar
import com.comardom.alcyone.ui.DialSide
import com.comardom.alcyone.ui.DebugThemeButton
import com.comardom.alcyone.ui.LOCAL_WALLPAPER_DIR
import com.comardom.alcyone.ui.ScalableBoardFillScreen
import com.comardom.alcyone.ui.theme.AlcyoneTheme
import kotlin.math.roundToInt

private enum class DebugTheme(val label: String) {
    System("系统"),
    Light("浅色"),
    Dark("深色"),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val isDebuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val localFiles = if (isDebuggable) assets.list(LOCAL_WALLPAPER_DIR).orEmpty().toSet() else emptySet()
        val wallpapers = BoardWallpaper.entries.filter { it.isAvailable(localFiles) }
        val systemBars = WindowCompat.getInsetsController(window, window.decorView)
        setContent {
            var debugTheme by rememberSaveable { mutableStateOf(DebugTheme.System) }
            val systemDark = isSystemInDarkTheme()
            val dark = when (debugTheme) {
                DebugTheme.System -> systemDark
                DebugTheme.Light -> false
                DebugTheme.Dark -> true
            }
            // 从跟随系统开始时，第一下就能看到深浅变化。
            val nextTheme = when (debugTheme) {
                DebugTheme.System -> if (systemDark) DebugTheme.Light else DebugTheme.Dark
                DebugTheme.Light -> if (systemDark) DebugTheme.Dark else DebugTheme.System
                DebugTheme.Dark -> if (systemDark) DebugTheme.System else DebugTheme.Light
            }
            SideEffect {
                systemBars.isAppearanceLightStatusBars = !dark
                systemBars.isAppearanceLightNavigationBars = !dark
            }
            AlcyoneTheme(darkTheme = dark, dynamicColor = false) {
                var boardScale by rememberSaveable { mutableStateOf(1f) }
                var boardSide by rememberSaveable { mutableStateOf(DialSide.Left) }
                var frostedBoard by rememberSaveable { mutableStateOf(true) }
                var selectedWallpaper by rememberSaveable { mutableStateOf<BoardWallpaper?>(null) }
                var toolbarHeight by remember { mutableStateOf(0) }
                val availableSelection = selectedWallpaper?.takeIf { it in wallpapers }
                val wallpaper = availableSelection ?: if (dark) BoardWallpaper.Dusk else BoardWallpaper.Dawn
                val colors = MaterialTheme.colorScheme
                var animateBoard by remember { mutableStateOf(false) }
                val animation = if (animateBoard) tween<Float>(220) else snap()
                val displayedScale by animateFloatAsState(boardScale, animation, label = "画板倍率")
                val edgeFraction by animateFloatAsState(
                    if (boardSide == DialSide.Left) 0f else 1f,
                    animation,
                    label = "画板贴边位置",
                )
                val boardAlignment = Alignment { size, space, _ ->
                    IntOffset(
                        x = ((space.width - size.width) * edgeFraction).roundToInt(),
                        y = space.height - size.height,
                    )
                }
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = colors.background,
                ) { innerPadding ->
                    Column(
                        modifier = Modifier.fillMaxSize().padding(innerPadding),
                    ) {
                        ScalableBoardFillScreen(
                            modifier = Modifier.weight(1f)
                                .boardBackdrop(dark, wallpaper, frostedBoard, displayedScale, boardAlignment),
                            scale = displayedScale,
                            alignment = boardAlignment,
                        ) {
                            // 只让画板底色透出背景，文字和控件仍保持清晰。
                            val boardSurface = if (frostedBoard) {
                                Modifier.acrylicSurface(colors.surfaceVariant, dark)
                            } else {
                                Modifier.background(colors.surfaceVariant)
                            }
                            Column(Modifier.fillMaxSize().then(boardSurface)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .onSizeChanged { toolbarHeight = it.height }
                                        .padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                            .toggleable(frostedBoard, role = Role.Switch) { frostedBoard = it }
                                            .padding(horizontal = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text("磨砂画板", color = colors.onSurface)
                                        Switch(checked = frostedBoard, onCheckedChange = null)
                                    }
                                    WallpaperMenu(wallpapers, availableSelection) { selectedWallpaper = it }
                                    if (isDebuggable) {
                                        DebugThemeButton(
                                            dark = dark,
                                            currentMode = debugTheme.label,
                                            actionLabel = if (nextTheme == DebugTheme.System) {
                                                "恢复跟随系统"
                                            } else {
                                                "切换到${nextTheme.label}模式"
                                            },
                                            onClick = { debugTheme = nextTheme },
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    contentAlignment = Alignment { size, space, _ ->
                                        // 以整块画板为居中基准，空间不足时从工具栏下方开始。
                                        IntOffset(0, ((space.height - size.height - toolbarHeight) / 2).coerceAtLeast(0))
                                    },
                                ) {
                                    CalendarBody(dark = dark)
                                }
                            }
                        }
                        DialBar(
                            onTap = { side ->
                                animateBoard = true
                                boardSide = side
                                if (boardScale == 1f) boardScale = 0.7f
                            },
                            onDrag = { side, delta, firstDelta ->
                                val startScale = if (firstDelta) displayedScale else boardScale
                                animateBoard = false
                                boardSide = side
                                boardScale = (startScale + delta).coerceIn(0.5f, 1f)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WallpaperMenu(
    wallpapers: List<BoardWallpaper>,
    selected: BoardWallpaper?,
    onSelect: (BoardWallpaper?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) { Text("背景") }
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
