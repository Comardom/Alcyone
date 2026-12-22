package com.comardom.alcyone.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.IntSize
import com.comardom.alcyone.render.*

internal data class DateFlip(
    val source: Plate, val label: TextLayoutResult?,
    val colors: List<Color>, val marked: Boolean, val scale: Float,
    val front: (DrawScope.(Float, Float) -> Unit)? = null,
    val lunar: TextLayoutResult? = null,
    val currentPlate: () -> Plate?,
)

internal class FlipPlayback(val slowdown: Int) {
    var progress by mutableFloatStateOf(0f)
    var paused by mutableStateOf(false)
    var skip by mutableStateOf(false)
}

@Composable
internal fun Modifier.dateFlip(
    flip: DateFlip?, closing: Boolean, tile: Boolean, backdrop: BoardBackdropStyle,
    playback: FlipPlayback, closed: () -> Unit,
): Modifier {
    var panelOrigin by remember { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val placed = onGloballyPositioned {
        panelOrigin = it.positionInWindow()
        viewport = it.findRootCoordinates().size
    }
    val focus = LocalFocusManager.current
    // The shared wheel may have moved the date or switched the calendar to a tile.
    val origin = remember(flip, closing, tile) {
        if (!closing) flip?.source else if (tile) null else flip?.currentPlate()
    }
    val finish by rememberUpdatedState(closed)
    val paused = playback.paused
    val skip = playback.skip
    LaunchedEffect(playback, closing, paused, skip) {
        if (flip == null || (paused && !skip)) return@LaunchedEffect
        if (closing) focus.clearFocus(force = true)
        val target = if (closing) 0f else 1f
        val duration = when {
            skip -> 0
            origin == null -> 180
            else -> flipDurationMs(closing, playback.slowdown, playback.progress)
        }
        if (duration > 0) {
            animate(playback.progress, target, animationSpec = tween(duration, easing = LinearEasing)) { value, _ ->
                if (!playback.paused) playback.progress = value
            }
        }
        if (playback.paused && !skip) return@LaunchedEffect
        playback.progress = target
        if (closing) finish()
    }
    val shield = placed.pointerInput(playback, closing) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (closing || (flip != null && playback.progress < 1f)) event.changes.forEach { it.consume() }
            }
        }
    }
    val panel = if (closing && origin == null) shield.graphicsLayer { alpha = playback.progress } else shield
    return panel.drawWithCache {
        val source = origin?.copy(x = origin.x - panelOrigin.x, y = origin.y - panelOrigin.y)
        val bounds = Rect(Offset.Zero, size)
        onDrawWithContent {
            if (size.isEmpty()) return@onDrawWithContent
            val t = flipTravel(playback.progress)
            if (t >= 1f || source == null || flip == null) {
                drawEditorGlass(backdrop, viewport, panelOrigin, bounds, Side.Front.light(viewport.lightAt(panelOrigin + bounds.center), false), editor = true)
                drawContent()
                drawGlassOutline(bounds)
                return@onDrawWithContent
            }
            val pose = source.turn(t, size.width, size.height)
            val face = pose.project()
            val labelScale = flip.scale * source.width / flip.source.width
            drawDateWall(face.wallLeft, face.top, face.wallWidth, face.height, pose.yaw,
                viewport.lightAt(panelOrigin + Offset(face.wallLeft + face.wallWidth / 2, pose.y)))
            if (face.width < .01f) return@onDrawWithContent
            val area = Rect(Offset(face.left, face.top), Size(face.width, face.height))
            if (face.back) {
                drawEditorGlass(backdrop, viewport, panelOrigin, area, Side.Back.light(viewport.lightAt(panelOrigin + area.center), false, pose.yaw), editor = true)
                val w = size.width
                val h = size.height
                withTransform({
                    translate(face.left, face.top)
                    scale(face.width / w, face.height / h, Offset.Zero)
                    clipRect(0f, 0f, w, h)
                }) { this@onDrawWithContent.drawContent() }
                drawGlassOutline(area)
            } else {
                val w = pose.width
                val h = pose.height
                val grow = pose.inscribedScale(source)
                withTransform({
                    translate(face.left, face.top)
                    scale(face.width / w, 1f, Offset.Zero)
                    clipRect(0f, 0f, w, h)
                }) {
                    val front = flip.front
                    if (front != null) {
                        front(w, h)
                    } else {
                        drawRect(Brush.verticalGradient(flip.colors, endY = h), size = Size(w, h))
                        val ink = Color(0xff101018)
                        flip.label?.let { label ->
                            scale(labelScale * grow, pivot = Offset(w / 2, h / 2)) {
                                flip.lunar?.let { drawLunar(it, ink, w / 2, h / 2, flip.source.height / flip.scale) }
                                drawText(label, ink, Offset((w - label.size.width) / 2, (h - label.size.height) / 2))
                            }
                        }
                        val unit = source.height * grow
                        if (flip.marked) drawCircle(ink, unit * .034f, Offset(w - unit * .14f, unit * .14f))
                    }
                }
            }
        }
    }
}

// The opening belongs to the board, so it remains visible when the editor
// reaches its resting position and stops drawing the turning date.
@Composable
internal fun DateOpening(flip: DateFlip, playback: FlipPlayback, backdrop: BoardBackdropStyle, modifier: Modifier) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    androidx.compose.foundation.layout.Box(modifier.onGloballyPositioned {
        origin = it.positionInWindow()
        viewport = it.findRootCoordinates().size
    }.drawWithCache {
        onDrawBehind {
            val plate = flip.currentPlate() ?: return@onDrawBehind
            val exposure = flipTravel((playback.progress * 4f).coerceIn(0f, 1f))
            val rect = Rect(Offset(plate.x - plate.width / 2 - origin.x, plate.y - plate.height / 2 - origin.y),
                Size(plate.width, plate.height))
            drawGlassSlot(rect, flip.scale * plate.width / flip.source.width, exposure, backdrop, viewport, origin)
        }
    })
}
