package com.comardom.alcyone.ui

import androidx.compose.ui.Modifier
import androidx.compose.runtime.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import com.comardom.alcyone.render.glassPerspective
import com.comardom.alcyone.render.GlassSolid
import com.comardom.alcyone.render.Quad
import com.comardom.alcyone.render.Point
import com.comardom.alcyone.render.Vertex
import com.comardom.alcyone.render.screenLight
import com.comardom.alcyone.render.Side
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.comardom.alcyone.calendar.calendarCellHeight
import kotlin.math.roundToInt

internal data class RaisedPane(
    val id: String, val bounds: Rect, val viewport: IntSize, val lift: Float, val perspective: Float,
)

internal data class GlassFrame(
    val origin: Offset, val pageWidth: Int, val scale: Float,
    val panes: List<Rect>, val raised: RaisedPane? = null,
)

// Keep separate hit areas for gestures, but give a flush calendar/agenda pair one outline.
// Either half can be culled when panning; in that case its seam is outside the viewport.
internal fun glassPanes(visible: List<Pair<String, Rect>>, joined: Map<String, String>): List<Rect> {
    if (joined.isEmpty()) return visible.map { it.second }
    val panes = visible.toMap().toMutableMap()
    for ((child, parent) in joined) {
        val calendar = panes[parent] ?: continue
        val agenda = panes.remove(child) ?: continue
        panes[parent] = Rect(calendar.topLeft, agenda.bottomRight)
    }
    return panes.values.toList()
}

private val Cut = Color(0x44203242)
internal fun Density.gridStroke(): Float = .5.dp.toPx().coerceAtLeast(1f)

internal fun IntSize.lightAt(position: Offset) =
    screenLight(width.toFloat(), height.toFloat(), Point(position.x, position.y))

private fun cellFinish(top: Float, bottom: Float) = Brush.verticalGradient(
    listOf(Color.White.copy(.057f), Color.White.copy(.014f)),
    startY = top, endY = bottom, tileMode = TileMode.Repeated,
)
internal fun DrawScope.drawGlassGrid(
    origin: Offset,
    pageWidth: Int,
    scale: Float,
    panes: List<Rect> = emptyList(),
) {
    if (size.isEmpty() || pageWidth <= 0 || scale <= 0f) return
    val dx = pageWidth * scale / 7f
    val dy = calendarCellHeight(pageWidth) * scale
    val line = gridStroke() * scale
    val strength = (dx / 22.dp.toPx()).coerceIn(.1f, 1f)
    val x0 = origin.x % dx
    val y0 = origin.y % dy
    val canvas = drawContext.canvas
    canvas.save()
    try {
        // Cut out the actual visible footprints before drawing. Glass stays transparent
        // without letting empty-cell seams run through titles, task rows or tiles.
        for (pane in panes) canvas.clipRect(pane, ClipOp.Difference)
        drawRect(cellFinish(y0, y0 + dy), alpha = strength)
        var x = x0
        while (x < size.width) {
            drawLine(Cut, Offset(x, 0f), Offset(x, size.height), line, alpha = strength)
            x += dx
        }
        var y = y0
        while (y < size.height) {
            drawLine(Cut, Offset(0f, y), Offset(size.width, y), line, alpha = strength)
            y += dy
        }
    } finally {
        canvas.restore()
    }
}

internal fun DrawScope.drawGlassOutline(bounds: Rect, scale: Float = 1f) {
    val line = (.45.dp.toPx() * scale.coerceIn(.7f, 1.6f)).coerceAtLeast(1f)
    if (bounds.width <= 3 * line || bounds.height <= 3 * line) return
    val outer = bounds.deflate(line / 2)
    drawRect(Cut, outer.topLeft, outer.size, style = Stroke(line))
}

internal fun Modifier.panoramaGlass() = drawWithCache {
    val bounds = Rect(Offset.Zero, size)
    onDrawWithContent {
        drawContent()
        drawGlassOutline(bounds)
    }
}

internal fun Modifier.panoramaGrid(pageHeight: () -> Int) = drawWithCache {
    val width = size.width.roundToInt()
    onDrawBehind {
        // Every page shares the bottom edge of the viewport. Component height
        // changes must never move the phase of the exposed background grid.
        val bottom = pageHeight().takeIf { it > 0 }?.toFloat() ?: size.height
        drawGlassGrid(Offset(0f, bottom), width, 1f)
    }
}

internal val DialProtrusion = 0.dp
internal val DialDiameter = 56.dp
internal val DialStripHeight = 64.dp

internal fun Density.dialCircle(width: Float): Rect {
    val radius = DialDiameter.toPx() / 2
    return Rect(Offset(width / 2, DialStripHeight.toPx() / 2), radius)
}

internal fun Modifier.glassBar(solid: Color, frosted: Boolean) = drawWithCache {
    val top = DialProtrusion.toPx()
    val seam = gridStroke()
    onDrawBehind {
        clipRect(top = top) { drawBarTint(solid, frosted) }
        drawLine(Cut, Offset(0f, top), Offset(size.width, top), seam)
    }
}

// A separate glass pane sits above the uninterrupted strip. The menu buttons
// sample the same wallpaper and use the same finish as the board grid.
@Composable
internal fun Modifier.glassDisc(style: BoardBackdropStyle): Modifier {
    var origin by remember { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    return clip(CircleShape).onGloballyPositioned {
        origin = it.positionInWindow()
        viewport = it.findRootCoordinates().size
    }.drawWithCache {
        val finish = cellFinish(0f, size.height.coerceAtLeast(1f))
        val seam = gridStroke()
        val radius = size.minDimension / 2f
        val rim = Brush.verticalGradient(listOf(
            Color.White.copy(.16f), Color.White.copy(.025f), Color(0x22405469),
        ))
        onDrawBehind {
            if (radius <= seam * 2) return@onDrawBehind
            val face = Rect(Offset.Zero, size)
            drawEditorGlass(style, viewport, origin, face, Side.Front.light(viewport.lightAt(origin + center), false))
            drawRect(finish, alpha = .32f)
            drawCircle(Cut.copy(alpha = Cut.alpha * .55f), radius - seam / 2, style = Stroke(seam))
            drawCircle(rim, radius - seam * 2, style = Stroke(seam * 2))
        }
    }
}

private fun DrawScope.drawWall(face: Quad, direction: Vertex, inside: Boolean, alpha: Float, yaw: Float = 0f) {
    val outline = Path().apply {
        moveTo(face.a.x, face.a.y)
        lineTo(face.b.x, face.b.y)
        lineTo(face.c.x, face.c.y)
        lineTo(face.d.x, face.d.y)
        close()
    }
    val light = face.side.light(direction, inside, yaw)
    val body = lerp(Color(0xff263745), Color(0xff91afbd), light)
    val start = Offset(face.a.x, face.a.y)
    // Gradient runs across the thickness, never along the length of a wall.
    val axis = if (face.side.nx == 0) Offset(start.x, face.c.y) else Offset(face.c.x, start.y)
    if (start == axis) return
    val edge = lerp(body, Color(0xffc3d7df), .32f)
    val deep = lerp(body, Color(0xff102030), if (inside) .48f else .24f)
    drawPath(outline, Brush.linearGradient(
        0f to edge, .14f to body, .82f to deep, 1f to body, start = start, end = axis,
    ), alpha = alpha)
}

internal fun DrawScope.drawGlassSlot(
    rect: Rect, zoom: Float, opacity: Float, backdrop: BoardBackdropStyle,
    viewport: IntSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
    origin: Offset = Offset.Zero,
) {
    if (rect.isEmpty || opacity <= 0f || viewport.width <= 0 || viewport.height <= 0) return
    val eye = Point(viewport.width / 2f - origin.x - rect.left, viewport.height / 2f - origin.y - rect.top)
    val solid = GlassSolid(rect.width, rect.height, eye, glassPerspective(zoom))
    translate(rect.left, rect.top) {
        clipRect(0f, 0f, rect.width, rect.height) {
            // The opening reveals the original, unfiltered wallpaper in window coordinates.
            // Paint under the walls as well to prevent seams along the shared edges.
            val (offset, extent) = wallpaperCrop(viewport, backdrop.originalSize)
            translate(-origin.x - rect.left, -origin.y - rect.top) {
                drawImage(backdrop.originalImage, dstOffset = offset, dstSize = extent, alpha = opacity)
            }
            solid.innerWalls.forEach { wall ->
                val midpoint = Offset((wall.a.x + wall.c.x) / 2, (wall.a.y + wall.c.y) / 2)
                drawWall(wall, viewport.lightAt(origin + rect.topLeft + midpoint), inside = true, alpha = opacity)
            }
        }
    }
}

internal fun Modifier.liftedGlass(style: BoardBackdropStyle, pane: () -> RaisedPane?) = drawWithCache {
    onDrawWithContent {
        val raised = pane()
        if (raised == null || raised.lift <= 0f || raised.bounds.isEmpty) {
            drawContent()
        } else {
            val eye = Point(
                (raised.viewport.width / 2f - raised.bounds.left) * size.width / raised.bounds.width,
                (raised.viewport.height / 2f - raised.bounds.top) * size.height / raised.bounds.height,
            )
            val solid = GlassSolid(size.width, size.height, eye, raised.perspective)
            solid.outerWalls.forEach { wall ->
                val midpoint = Offset((wall.a.x + wall.c.x) * raised.bounds.width / (2 * size.width),
                    (wall.a.y + wall.c.y) * raised.bounds.height / (2 * size.height))
                drawWall(wall, raised.viewport.lightAt(raised.bounds.topLeft + midpoint),
                    inside = false, alpha = raised.lift)
            }
            drawLiftedBackdrop(style, raised)
            drawContent()
            drawGlassOutline(Rect(Offset.Zero, size))
        }
    }
}

// The turning date exposes a vertical cross-section of the same material.
internal fun DrawScope.drawDateWall(left: Float, top: Float, width: Float, height: Float, yaw: Float, direction: Vertex) {
    if (width < .01f) return
    val right = left + width
    val bottom = top + height
    drawWall(Quad(Side.Left, Point(left, top), Point(right, top),
        Point(right, bottom), Point(left, bottom)), direction, inside = false, alpha = 1f, yaw = yaw)
}
