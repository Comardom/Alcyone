package com.comardom.alcyone.board

import kotlin.math.ceil

internal enum class BoardMode { Free, Panorama }
internal enum class PanoramaSide { Left, Right }
internal enum class DialSide { Left, Right }

internal data class PanoramaSnapshot(
    val order: List<String> = emptyList(),
    val currentId: String? = null,
    val slot: Long = 0L,
    val side: PanoramaSide = PanoramaSide.Left,
    val scale: Double = 1.0,
    val scrollOffsets: Map<String, Int> = emptyMap(),
) {
    fun activeOrder(available: List<String>): List<String> =
        (order + available).distinct().filter { it in available }

    fun reconcile(available: List<String>): PanoramaSnapshot {
        val fullOrder = (order + available).distinct()
        val active = activeOrder(available)
        if (active.isEmpty()) return copy(order = fullOrder, currentId = null, slot = 0)
        val id = currentId?.takeIf { it in active } ?: active.first()
        val index = active.indexOf(id)
        val cycleStart = slot - Math.floorMod(slot, active.size.toLong())
        return copy(order = fullOrder, currentId = id, slot = cycleStart + index)
    }

    fun jumpTo(target: Long, available: List<String>): PanoramaSnapshot {
        val active = activeOrder(available)
        if (active.isEmpty()) return reconcile(available)
        val index = Math.floorMod(target, active.size.toLong()).toInt()
        return copy(currentId = active[index], slot = target)
    }

    fun zoom(travel: Double): PanoramaSnapshot =
        copy(scale = DialAxis.Panorama.scale(scale, travel).coerceIn(0.4, 1.0))

    fun reorderCurrent(direction: Int, available: List<String>): PanoramaSnapshot {
        val active = activeOrder(available)
        val index = active.indexOf(currentId)
        val other = active.getOrNull(index + direction) ?: return this
        val id = currentId ?: return this
        val full = (order + available).distinct().toMutableList()
        val a = full.indexOf(id)
        val b = full.indexOf(other)
        full[a] = other
        full[b] = id
        return copy(order = full).reconcile(available)
    }
}

internal data class PanoramaPage(val id: String, val slot: Long, val left: Double, val width: Double)

internal fun panoramaPages(state: PanoramaSnapshot, available: List<String>, screenWidth: Double): List<PanoramaPage> {
    val active = state.activeOrder(available)
    if (active.isEmpty() || screenWidth <= 0) return emptyList()
    val pageWidth = screenWidth * 0.95 * state.scale
    val count = ceil(screenWidth / pageWidth).toInt()
    val leftAnchor = if (state.side == PanoramaSide.Left) 0.0 else screenWidth - pageWidth
    return List(count) { index ->
        val offset = if (state.side == PanoramaSide.Left) index else index - count + 1
        val slot = state.slot + offset
        val id = active[Math.floorMod(slot, active.size.toLong()).toInt()]
        PanoramaPage(id, slot, leftAnchor + offset * pageWidth, pageWidth)
    }
}

/** One occurrence in the looping strip, including cards that are only partially visible. */
internal data class PanoramaPageTransition(
    val page: PanoramaPage,
    val startLeft: Double,
    val endLeft: Double,
    val leaving: Boolean,
) {
    // The two eased phases run from 0 to 1 (exit), then 1 to 2 (move into place).
    fun leftAt(progress: Float): Double {
        val fraction = if (leaving) progress.coerceIn(0f, 1f) else (progress - 1f).coerceIn(0f, 1f)
        return startLeft + (endLeft - startLeft) * fraction
    }
}

internal fun panoramaTransitions(
    before: List<PanoramaPage>,
    after: List<PanoramaPage>,
): List<PanoramaPageTransition> {
    if (before.isEmpty() || after.isEmpty()) return emptyList()
    // Both layouts use the same scale and anchor. Cap distant jumps at one visible strip.
    val count = before.size.toLong()
    val steps = (after.first().slot - before.first().slot).coerceIn(-count, count)
    val distance = steps * before.first().width
    val origin = before.associateBy { it.slot }
    val destination = after.associateBy { it.slot }
    return buildList {
        for (page in before) {
            if (page.slot !in destination) {
                add(PanoramaPageTransition(page, page.left, page.left - distance, leaving = true))
            }
        }
        for (page in after) {
            val start = origin[page.slot]?.left ?: (page.left + distance)
            add(PanoramaPageTransition(page, start, page.left, leaving = false))
        }
    }
}

internal data class BoardSnapshot(
    val free: FreeBoardSnapshot = FreeBoardSnapshot(),
    val panorama: PanoramaSnapshot = PanoramaSnapshot(),
    val mode: BoardMode = BoardMode.Free,
    val components: List<BoardComponent> = defaultComponents(free.selectedDate),
    val lastDialSide: DialSide = if (mode == BoardMode.Panorama && panorama.side == PanoramaSide.Left)
        DialSide.Left else DialSide.Right,
)

/** Each visible calendar hosts its first visible agenda. Extra views keep their own pages. */
internal fun panoramaHosts(components: List<BoardComponent>): Map<String, String> {
    val visible = components.filterNot { it.hidden }
    val calendars = visible.filter { it.type == ComponentType.Calendar }.map { it.id }.toSet()
    val used = mutableSetOf<String>()
    return buildMap {
        for (component in visible) {
            val parent = (component.configuration as? ComponentConfiguration.Agenda)?.calendarId ?: continue
            if (parent in calendars && used.add(parent)) put(component.id, parent)
        }
    }
}
