package com.comardom.alcyone.board

import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal data class GlassAppearance(val rgb: Int, val opacity: Int? = null) {
    fun opacityPercent(dark: Boolean, agenda: Boolean): Int =
        opacity ?: if (dark) { if (agenda) 8 else 9 } else { if (agenda) 18 else 20 }

    companion object {
        val Calendar = GlassAppearance(0xEAF4FF)
        val Agenda = GlassAppearance(0xFFF5EF)
    }
}

internal data class FreeBoardSnapshot(
    val viewport: Viewport? = null,
    val rememberViewport: Boolean = true,
    val layout: Map<String, GridRect> = emptyMap(),
    val dragEnabled: Boolean = true,
    val viewportSnapEnabled: Boolean = false,
    val selectedDate: Int? = null,
    val frosted: Boolean = true,
    val wallpaper: String? = null,
    val showTestCards: Boolean = true,
    val testCardCount: Int = 5,
    val testHeightDeltas: Map<String, Int> = emptyMap(),
    val calendarGlass: GlassAppearance = GlassAppearance.Calendar,
    val agendaGlass: GlassAppearance = GlassAppearance.Agenda,
) {
    fun withViewport(current: Viewport): FreeBoardSnapshot =
        copy(viewport = current.takeIf { rememberViewport })
}

/** Recalculate measured dimensions while keeping restored coordinates and existing contacts. */
internal fun restoreLayout(
    measured: Map<String, GridRect>,
    saved: Map<String, GridRect>,
    below: Map<String, String> = emptyMap(),
): Map<String, GridRect> {
    val existing = measured.keys.mapNotNull { id -> saved[id]?.let { id to it } }.toMap()
    var resized = existing
    // Existing rectangles describe previous contacts, including across a month height change.
    for ((id, rect) in existing) {
        val size = measured.getValue(id)
        if (rect.height != size.height && rect.width == size.width) {
            resized = resizeCard(resized, id, size.height)
        }
    }

    val resolved = linkedMapOf<String, GridRect>()
    val pending = below.filter { (id, parent) -> id !in saved && parent in measured }
    val ordered = measured.entries.sortedBy {
        when (it.key) {
            in pending.values -> 0
            in pending.keys -> 1
            in saved -> 2
            else -> 3
        }
    }
    for ((id, rect) in ordered) {
        val previous = resized[id]
        val parent = pending[id]?.let { resolved[it] }
        val proposed = when {
            parent != null -> rect.copy(x = parent.x, y = parent.bottom)
            previous != null -> rect.copy(x = previous.x, y = previous.y)
            else -> rect
        }
        resolved[id] = if (resolved.values.none(proposed::overlaps)) proposed else {
            nearestVacant(proposed, resolved.values)
        }
    }
    return resolved
}

// Old 4 dp coordinates were relative to the device on which the layout was saved.
// Convert shared boundaries once, rather than rounding each card's height separately.
internal fun FreeBoardSnapshot.toCalendarGrid(): FreeBoardSnapshot {
    val anchor = layout["calendar"] ?: layout.values.firstOrNull()
    val factor = BOARD_COLUMNS.toDouble() / (anchor?.width ?: BOARD_COLUMNS)
    // Quantising a seven-column card can move its centre by half a cell. Apply the
    // same translation to the camera so a centred calendar still fits on screen.
    fun shift(value: Long): Double = (value * factor).roundToLong() - value * factor
    val dx = shift(anchor?.x ?: 0L)
    val dy = shift(anchor?.y ?: 0L)
    val converted = layout.mapValues { (_, rect) ->
        val top = (rect.y * factor + dy).roundToLong()
        val bottom = (rect.bottom * factor + dy).roundToLong()
        GridRect((rect.x * factor + dx).roundToLong(), top, BOARD_COLUMNS,
            (bottom - top).coerceIn(1, Int.MAX_VALUE.toLong()).toInt())
    }
    return copy(
        layout = converted,
        viewport = viewport?.let { it.copy(center = WorldPoint(it.center.x * factor + dx, it.center.y * factor + dy)) },
        testHeightDeltas = testHeightDeltas.mapValues { (_, old) -> (old / 12.0).roundToInt() },
    )
}
