package com.comardom.alcyone.board

internal const val BOARD_COLUMNS = 7

internal fun boardCellPx(width: Int) = width.coerceAtLeast(1).toDouble() / BOARD_COLUMNS

internal data class WorldPoint(val x: Double, val y: Double) {
    companion object {
        val Origin = WorldPoint(0.0, 0.0)
    }
}

internal data class GridRect(val x: Long, val y: Long, val width: Int, val height: Int)

internal data class Viewport(val center: WorldPoint = WorldPoint.Origin, val scale: Double = 1.0) {
    fun panBy(screenDeltaX: Double, screenDeltaY: Double, cellSize: Double): Viewport =
        copy(center = screenToWorld(-screenDeltaX, -screenDeltaY, cellSize))

    fun screenToWorld(xFromCenter: Double, yFromCenter: Double, cellSize: Double): WorldPoint =
        WorldPoint(center.x + xFromCenter / (cellSize * scale), center.y + yFromCenter / (cellSize * scale))

    fun worldToScreen(point: WorldPoint, cellSize: Double): WorldPoint =
        WorldPoint((point.x - center.x) * cellSize * scale, (point.y - center.y) * cellSize * scale)
}

internal fun testCardBounds(calendar: GridRect, index: Int): GridRect {
    val stepX = calendar.width + 1L
    val stepY = calendar.height + 1L
    val (column, row) = when (index) {
        0 -> 0 to 1
        1 -> -1 to 0
        2 -> 1 to 0
        3 -> 0 to -1
        else -> 1 to (index - 3)
    }
    return calendar.copy(x = calendar.x + column * stepX, y = calendar.y + row * stepY)
}

internal val GridRect.center: WorldPoint
    get() = WorldPoint(x + width / 2.0, y + height / 2.0)
