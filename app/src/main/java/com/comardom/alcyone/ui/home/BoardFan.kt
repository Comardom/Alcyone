package com.comardom.alcyone.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalDensity
import com.comardom.alcyone.ui.BoardBackdropStyle
import com.comardom.alcyone.ui.glassDisc
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.*

internal enum class FanAction(val label: String) {
    Settings("设置"), Panorama("全景模式"), Free("自由模式"), Components("组件管理"),
    Calendar("回到月历"), Create("新建日程"), Earlier("向前移"), Later("向后移"),
}

// Centres relative to the middle of the strip's top edge, in dp. Keep the
// two optional page-order controls inside the arc, clear of the central disk.
internal fun fanCentre(index: Int, width: Float, height: Float): Offset {
    val radius = (width / 2f - 32f).coerceIn(0f, 172f)
    val rise = minOf(maxOf(158f, radius + 26f), height - 38f).coerceAtLeast(0f)
    if (index >= 5) return Offset(if (index == 5) -51f else 51f, -rise * .28f)
    val angle = (index - 2) * PI / 5.4
    return Offset(radius * sin(angle).toFloat(), -rise * cos(angle).toFloat())
}

@Composable
internal fun BoardFan(
    backdrop: BoardBackdropStyle, expanded: Boolean, barHeight: Int, panorama: Boolean, canLocate: Boolean,
    canMoveEarlier: Boolean, canMoveLater: Boolean, dismiss: () -> Unit,
    choose: (FanAction) -> Unit,
) {
    val progress by animateFloatAsState(if (expanded) 1f else 0f,
        tween(if (expanded) 245 else 155), label = "画板菜单")
    if (!expanded && progress == 0f) return
    BackHandler(enabled = expanded, onBack = dismiss)
    val surface = MaterialTheme.colorScheme.surface
    fun available(action: FanAction) = when (action) {
        FanAction.Calendar -> canLocate
        FanAction.Earlier -> canMoveEarlier
        FanAction.Later -> canMoveLater
        else -> true
    }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.matchParentSize().background(surface.copy(alpha = .55f * progress))
            .clickable(interactionSource = remember { MutableInteractionSource() },
                indication = null, onClickLabel = "收起菜单", onClick = dismiss))
        val actions = buildList {
            add(FanAction.Settings)
            add(if (panorama) FanAction.Free else FanAction.Panorama)
            add(FanAction.Components)
            add(FanAction.Calendar)
            add(FanAction.Create)
            if (panorama) { add(FanAction.Earlier); add(FanAction.Later) }
        }
        BoxWithConstraints(Modifier.fillMaxSize()
            .padding(bottom = with(LocalDensity.current) { barHeight.toDp() })
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
            val width = maxWidth.value
            val height = maxHeight.value
            // In narrow or short split windows use scrollable rows instead of
            // allowing the arc to overlap itself or extend past the status bar.
            if (width < 316f || height < 196f) {
                val count = (width / 64).toInt().coerceIn(1, actions.size)
                Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
                    .graphicsLayer { alpha = progress }.verticalScroll(rememberScrollState())) {
                    for (line in actions.chunked(count)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            for (action in line) {
                                FanButton(backdrop, action, available(action), Modifier.padding(vertical = 3.dp)) {
                                    if (expanded) choose(action)
                                }
                            }
                        }
                    }
                }
                return@BoxWithConstraints
            }
            for ((index, action) in actions.withIndex()) {
                val enabled = available(action)
                val at = fanCentre(index, width, height)
                FanButton(backdrop, action, enabled, Modifier.align(Alignment.BottomCenter)
                    .graphicsLayer {
                        val t = progress
                        translationX = at.x.dp.toPx() * t
                        translationY = 60.dp.toPx() + (at.y - 26f).dp.toPx() * t
                        scaleX = .45f + .55f * t
                        scaleY = scaleX
                        alpha = t
                    }) {
                    if (expanded) choose(action)
                }
            }
        }
    }
}

@Composable
private fun FanButton(backdrop: BoardBackdropStyle, action: FanAction, enabled: Boolean, modifier: Modifier, click: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    val glyph = ink
    Column(modifier.width(62.dp).height(68.dp)
        .graphicsLayer { alpha = if (enabled) 1f else .38f }
        .clickable(enabled = enabled, role = Role.Button, onClick = click),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(48.dp).glassDisc(backdrop)) {
            translate(size.width / 4, size.height / 4) {
                scale(size.width / 48f, pivot = Offset.Zero) { drawMenuGlyph(action, glyph) }
            }
        }
        Text(action.label, color = ink, fontWeight = FontWeight.Medium, fontSize = 12.sp,
            lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// All glyphs share a 24-unit drawing grid.
private fun DrawScope.drawMenuGlyph(action: FanAction, ink: Color) {
    val outline = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun line(x: Float, y: Float, x2: Float, y2: Float) =
        drawLine(ink, Offset(x, y), Offset(x2, y2), 1.8f, StrokeCap.Round)
    fun frame(x: Float, y: Float, w: Float, h: Float) =
        drawRoundRect(ink, Offset(x, y), Size(w, h), CornerRadius(1.6f), style = outline)
    when (action) {
        FanAction.Settings -> {
            for ((y, knob) in listOf(5f to 8f, 12f to 16f, 19f to 10f)) {
                line(2f, y, knob - 2.5f, y)
                line(knob + 2.5f, y, 22f, y)
                drawCircle(ink, 2.5f, Offset(knob, y), style = outline)
            }
        }
        FanAction.Panorama -> {
            frame(2f, 4f, 13f, 16f)
            frame(18f, 4f, 4f, 16f)
        }
        FanAction.Free -> {
            frame(2f, 3f, 13f, 10f)
            frame(9f, 16f, 13f, 5f)
        }
        FanAction.Components -> {
            for (x in listOf(3f, 14f)) for (y in listOf(3f, 14f)) frame(x, y, 7f, 7f)
        }
        FanAction.Calendar -> {
            frame(3f, 5f, 18f, 16f)
            line(3f, 10f, 21f, 10f)
            for (x in listOf(8f, 16f)) line(x, 3f, x, 7f)
            drawCircle(ink, 2f, Offset(12f, 15.5f))
        }
        FanAction.Create -> {
            line(3f, 12f, 21f, 12f)
            line(12f, 3f, 12f, 21f)
        }
        FanAction.Earlier, FanAction.Later -> {
            val d = if (action == FanAction.Earlier) -1f else 1f
            line(3f, 12f, 21f, 12f)
            for (y in listOf(5f, 19f)) line(12f + 9f * d, 12f, 12f + 2f * d, y)
        }
    }
}
