package com.comardom.alcyone.calendar

import com.comardom.alcyone.board.CalendarMonth
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun CalendarDataSource.preloadMonths(center: CalendarMonth): List<CalendarGrid> =
    (-2..2).map { center.plusMonths(it) }.distinct().map(::grid)

internal fun CalendarDataSource.pagingMonths(center: CalendarMonth, returningToToday: Boolean): List<CalendarGrid> {
    val preloaded = preloadMonths(center)
    val current = preloaded.indexOfFirst { it.month == center }
    val neighbors = preloaded.subList(maxOf(0, current - 1), minOf(preloaded.size, current + 2))
    if (!returningToToday || center == currentMonth) return neighbors
    // Put today on the appropriate side without traversing every intervening month.
    return if (currentMonth.key < center.key) listOf(grid(null), grid(center))
    else listOf(grid(center), grid(null))
}

internal fun calendarCellHeight(widthPx: Int): Int = (widthPx / 7f).roundToInt().coerceAtLeast(1)

internal fun calendarHeight(widthPx: Int, rowCount: Int): Int = calendarCellHeight(widthPx) * rowCount

internal data class MonthFrame(val offset: Int, val height: Int, val targetHeight: Int)

/** Each month retains its own measured height while the current month starts at y = 0. */
internal class MonthStrip(private val heights: List<Int>, val currentIndex: Int) {
    val currentHeight get() = heights[currentIndex]

    fun clampOffset(offset: Float): Float {
        val up = if (currentIndex < heights.lastIndex) -currentHeight.toFloat() else 0f
        val down = heights.getOrNull(currentIndex - 1)?.toFloat() ?: 0f
        return offset.coerceIn(up, down)
    }

    fun frame(offset: Float): MonthFrame {
        val shift = clampOffset(offset)
        if (shift == 0f) return MonthFrame(0, currentHeight, currentHeight)
        val target = heights[if (shift < 0) currentIndex + 1 else currentIndex - 1]
        // Upward travel removes the current page. Downward travel reveals the previous page.
        val distance = if (shift < 0) currentHeight else target
        val progress = abs(shift) / distance
        val height = currentHeight + (target - currentHeight) * progress
        return MonthFrame(shift.roundToInt(), height.roundToInt(), target)
    }

    fun topOf(index: Int): Int = when {
        index < currentIndex -> -heights.subList(index, currentIndex).sum()
        index > currentIndex -> heights.subList(currentIndex, index).sum()
        else -> 0
    }

    fun offsetFor(index: Int): Float = clampOffset(-topOf(index).toFloat())

    fun targetIndex(offset: Float, velocity: Float, distanceThreshold: Float, velocityThreshold: Float, minimumFlick: Float): Int {
        val movedEnough = abs(offset) >= distanceThreshold
        val flick = abs(offset) >= minimumFlick && abs(velocity) >= velocityThreshold && offset * velocity > 0
        if (!movedEnough && !flick) return currentIndex
        return (currentIndex + if (offset < 0) 1 else -1).coerceIn(heights.indices)
    }
}
