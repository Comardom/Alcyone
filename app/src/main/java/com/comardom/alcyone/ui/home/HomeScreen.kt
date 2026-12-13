package com.comardom.alcyone.ui.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.comardom.alcyone.data.ZoomPreferencesStore
import com.comardom.alcyone.ui.BoardWallpaper
import com.comardom.alcyone.ui.CalendarBody
import com.comardom.alcyone.ui.DialBar
import com.comardom.alcyone.ui.DialSide
import com.comardom.alcyone.ui.ScalableWidget
import com.comardom.alcyone.ui.boardBackdrop

@Composable
internal fun HomeScreen(
    dark: Boolean,
    wallpapers: List<BoardWallpaper>,
    themeButton: @Composable () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val preferences = remember(context) { ZoomPreferencesStore(context) }
    val settings by preferences.settings.collectAsState(initial = null)
    var sessionScale by rememberSaveable { mutableStateOf<Float?>(null) }
    var side by rememberSaveable { mutableStateOf(DialSide.Left) }
    var frosted by rememberSaveable { mutableStateOf(true) }
    var selectedWallpaper by rememberSaveable { mutableStateOf<BoardWallpaper?>(null) }
    var animate by remember { mutableStateOf(false) }
    val animation = if (animate) tween<Float>(220) else snap()
    val targetScale = sessionScale ?: 1f
    val targetEdge = if (side == DialSide.Left) 0f else 1f
    val animatedScale by animateFloatAsState(targetScale, animation, label = "组件倍率")
    val animatedEdge by animateFloatAsState(
        targetEdge,
        animation,
        label = "组件贴边方向",
    )
    val displayedScale = if (animate) animatedScale else targetScale
    val edgeFraction = if (animate) animatedEdge else targetEdge
    val availableSelection = selectedWallpaper?.takeIf { it in wallpapers }
    val wallpaper = availableSelection ?: if (dark) BoardWallpaper.Dusk else BoardWallpaper.Dawn

    LaunchedEffect(settings) {
        val saved = settings ?: return@LaunchedEffect
        // 已恢复的会话优先，只有新会话才读取上次退出时的位置。
        if (sessionScale == null) {
            if (saved.enabled) {
                side = DialSide.entries.firstOrNull { it.name == saved.side } ?: DialSide.Left
            }
            sessionScale = saved.scale?.takeIf { saved.enabled && it.isFinite() }
                ?.coerceIn(0.5f, 1f) ?: 1f
        }
    }

    Column(
        Modifier.fillMaxSize()
            .boardBackdrop(dark, wallpaper, frosted, MaterialTheme.colorScheme.surfaceVariant)
            .safeDrawingPadding(),
    ) {
        ScalableWidget(scalable = false, scale = displayedScale, edgeFraction = edgeFraction) {
            BoardToolbar(
                frosted = frosted,
                onFrostedChange = { frosted = it },
                wallpapers = wallpapers,
                selectedWallpaper = availableSelection,
                onWallpaperChange = { selectedWallpaper = it },
                rememberZoom = settings?.enabled,
                onRememberZoomChange = { enabled ->
                    preferences.setEnabled(enabled, sessionScale ?: 1f, side.name)
                },
                themeButton = themeButton,
            )
        }
        ScalableWidget(
            scalable = true,
            scale = displayedScale,
            edgeFraction = edgeFraction,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            if (sessionScale != null) CalendarBody(dark = dark)
        }
        DialBar(
            onTap = { tappedSide ->
                sessionScale?.let { current ->
                    animate = true
                    side = tappedSide
                    val target = if (current == 1f) 0.7f else current
                    sessionScale = target
                    preferences.savePosition(target, tappedSide.name)
                }
            },
            onDrag = { draggedSide, delta, firstDelta ->
                sessionScale?.let { current ->
                    val start = if (firstDelta) displayedScale else current
                    animate = false
                    side = draggedSide
                    sessionScale = (start + delta).coerceIn(0.5f, 1f)
                }
            },
            onDragFinished = {
                sessionScale?.let { preferences.savePosition(it, side.name) }
            },
        )
    }
}
