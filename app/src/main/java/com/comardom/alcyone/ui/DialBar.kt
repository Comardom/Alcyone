package com.comardom.alcyone.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

enum class DialSide(val direction: Float, val label: String) {
    Left(-1f, "画板贴左"),
    Right(1f, "画板贴右"),
}

@Composable
fun DialBar(
    onTap: (DialSide) -> Unit,
    onDrag: (DialSide, Float, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onDragFinished: () -> Unit = {},
) {
    Row(
        horizontalArrangement = Arrangement.Absolute.Left,
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp), // 整个拨轮区域都可触摸。
    ) {
        for (side in DialSide.entries) {
            DialFace(side, onTap, onDrag, onDragFinished, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun DialFace(
    side: DialSide,
    onTap: (DialSide) -> Unit,
    onDrag: (DialSide, Float, Boolean) -> Unit,
    onDragFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnDragFinished by rememberUpdatedState(onDragFinished)
    Box(
        modifier = modifier
            .clickable(role = Role.Button, onClickLabel = side.label) { onTap(side) }
            .pointerInput(side) {
                var firstDelta = true
                fun finishDrag() {
                    if (!firstDelta) {
                        firstDelta = true
                        currentOnDragFinished()
                    }
                }
                try {
                    detectHorizontalDragGestures(
                        onDragEnd = ::finishDrag,
                        onDragCancel = ::finishDrag,
                    ) { _, dragAmount ->
                        // 划过一整个拨轮对应 50 个百分点。
                        val delta = -side.direction * dragAmount / size.width.coerceAtLeast(1) * 0.5f
                        currentOnDrag(side, delta, firstDelta)
                        firstDelta = false
                    }
                } finally {
                    finishDrag()
                }
            }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp) // 可见轮面比外层预留区域矮。
                .background(colors.surfaceContainerHigh, RoundedCornerShape(8.dp)),
        ) {
            // 以中心为基准画七道对称刻度，中线更长、颜色更醒目。
            for (tick in -3..3) {
                val x = center.x + tick * size.width / 8f
                val halfLength = if (tick == 0) 10.dp.toPx() else 5.dp.toPx()
                drawLine(
                    color = if (tick == 0) colors.primary else colors.onSurfaceVariant,
                    start = Offset(x, center.y - halfLength),
                    end = Offset(x, center.y + halfLength),
                    strokeWidth = 2.dp.toPx(),
                )
            }
        }
    }
}
